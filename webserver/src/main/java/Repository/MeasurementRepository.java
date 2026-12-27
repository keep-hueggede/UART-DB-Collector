package Repository;

import Model.Measurement;
import Model.Sensor;
import ORMUtil.ORMapper;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Measurement values of the sensors a user has linked. */
public class MeasurementRepository {

    /** How far back public devices can be read by people they are not assigned to. */
    static final long PUBLIC_HISTORY_MS = 31L * 24 * 60 * 60 * 1000;

    private final ORMapper mapper;

    public MeasurementRepository(ORMapper mapper) {
        this.mapper = mapper;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    /**
     * At most 'limit' points over the whole range: equal time buckets, each
     * with its mean time and the mean value (rain: sum, gusts and flags: max,
     * direction: circular mean). Fewer points than the limit pass unchanged.
     */
    static List<double[]> downsample(long[] t, double[] v, int limit, Sensor.SensorType type) {
        List<double[]> out = new ArrayList<>();
        int n = t.length;
        if (n <= limit) {
            for (int i = 0; i < n; i++) out.add(new double[]{t[i], v[i]});
            return out;
        }
        double width = (double) (t[n - 1] - t[0] + 1) / limit;
        int i = 0;
        while (i < n) {
            int bucket = (int) ((t[i] - t[0]) / width);
            double st = 0, sv = 0, sx = 0, sy = 0, max = Double.NEGATIVE_INFINITY;
            int c = 0;
            for (; i < n && (int) ((t[i] - t[0]) / width) == bucket; i++, c++) {
                st += t[i];
                sv += v[i];
                max = Math.max(max, v[i]);
                sx += Math.sin(Math.toRadians(v[i]));
                sy += Math.cos(Math.toRadians(v[i]));
            }
            double value = switch (type == null ? Sensor.SensorType.CUSTOM : type) {
                case RAIN -> sv;
                case WIND_GUST, BATTERY_LOW -> max;
                case WIND_DIRECTION -> (Math.toDegrees(Math.atan2(sx, sy)) + 360.0) % 360.0;
                default -> sv / c;
            };
            out.add(new double[]{Math.round(st / c), value});
        }
        return out;
    }

    /** Battery flag of one sensor: latest value low, and whether any low value came in since a given time. */
    public record BatteryState(int sensorId, int deviceId, String deviceName, boolean low, boolean lowSince) {}

    /** All BATTERY_LOW sensors with a reading (not user-scoped; for notifications). */
    public List<BatteryState> batteryStates(Date since) {
        return mapper.readInSession(session -> {
            List<BatteryState> out = new ArrayList<>();
            List<Sensor> sensors = session.createQuery("FROM Sensor s JOIN FETCH s.device WHERE s.sensorType = :t",
                    Sensor.class).setParameter("t", Sensor.SensorType.BATTERY_LOW).getResultList();
            for (Sensor s : sensors) {
                Double latest = session.createQuery("SELECT m.value FROM Measurement m WHERE m.sensor.id = :sid "
                                + "ORDER BY m.timestamp DESC, m.id DESC", Double.class)
                        .setParameter("sid", s.getId()).setMaxResults(1).uniqueResult();
                if (latest == null) continue;
                long lowCount = session.createQuery("SELECT COUNT(m) FROM Measurement m WHERE m.sensor.id = :sid "
                                + "AND m.value >= 0.5 AND m.timestamp >= :since", Long.class)
                        .setParameter("sid", s.getId()).setParameter("since", since).getSingleResult();
                out.add(new BatteryState(s.getId(), s.getDevice().getId(), s.getDevice().getName(),
                        latest >= 0.5, lowCount > 0));
            }
            return out;
        });
    }

    /** Latest measurement per visible sensor, including sensor + device metadata. */
    public List<Map<String, Object>> latest(Viewer viewer) {
        return mapper.readInSession(session -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Sensor s : Ownership.visibleSensors(session, viewer)) {
                Measurement latest = session.createQuery(
                                "FROM Measurement m WHERE m.sensor.id = :sid "
                                        + "ORDER BY m.timestamp DESC, m.id DESC",
                                Measurement.class)
                        .setParameter("sid", s.getId())
                        .setMaxResults(1)
                        .uniqueResult();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("sensorId", s.getId());
                m.put("sensorType", s.getSensorType() == null ? null : s.getSensorType().name());
                m.put("name", s.getName());
                m.put("unit", s.getUnit());
                m.put("deviceName", s.getDevice().getName());
                m.put("value", latest == null ? null : Ownership.corrected(s, latest.getValue()));
                m.put("rawValue", latest == null ? null : latest.getValue());
                m.put("timestamp", latest == null ? null : Ownership.toMillis(latest.getTimestamp()));
                out.add(m);
            }
            return out;
        });
    }

    /**
     * Time series + aggregate stats for one sensor of the user's device.
     * Returns null when the viewer may not see the sensor (caller maps
     * that to 404 so unowned ids cannot be enumerated). Public sensors that are
     * not assigned to the viewer only answer with the last 31 days.
     * from/to are epoch millis (nullable), limit caps the returned points
     * (longer ranges are averaged down, see {@link #downsample}).
     */
    public Map<String, Object> series(Viewer viewer, int sensorId, Long fromMs, Long to, int limit) {
        return mapper.readInSession(session -> {
            if (!Ownership.seesSensor(session, viewer, sensorId)) return null;
            long oldest = System.currentTimeMillis() - PUBLIC_HISTORY_MS;
            Long from = Ownership.ownsSensor(session, viewer, sensorId) ? fromMs
                    : Long.valueOf(fromMs == null ? oldest : Math.max(fromMs, oldest));
            Sensor sensor = session.get(Sensor.class, sensorId);
            if (sensor == null) return null;

            String range = "";
            if (from != null) range += " AND m.timestamp >= :from";
            if (to != null)   range += " AND m.timestamp <= :to";

            var statsQuery = session.createQuery(
                            "SELECT MIN(m.value), MAX(m.value), AVG(m.value), COUNT(m), SUM(m.value) "
                                    + "FROM Measurement m WHERE m.sensor.id = :sid" + range,
                            Object[].class)
                    .setParameter("sid", sensorId);
            if (from != null) statsQuery.setParameter("from", new Date(from));
            if (to != null) statsQuery.setParameter("to", new Date(to));
            Object[] stats = statsQuery.getSingleResult();

            // The correction is linear, so the raw statistics convert exactly;
            // a negative factor swaps min and max
            double f = sensor.getCalibrationFactor(), o = sensor.getCalibrationOffset();
            long count = stats[3] == null ? 0L : ((Number) stats[3]).longValue();
            Double lo = stats[0] == null ? null : ((Number) stats[0]).doubleValue() * f + o;
            Double hi = stats[1] == null ? null : ((Number) stats[1]).doubleValue() * f + o;
            Map<String, Object> statsMap = new LinkedHashMap<>();
            statsMap.put("count", count);
            statsMap.put("min", f < 0 ? hi : lo);
            statsMap.put("max", f < 0 ? lo : hi);
            statsMap.put("avg", stats[2] == null ? null : round3(((Number) stats[2]).doubleValue() * f + o));
            // Meaningful for per-interval values such as rain
            statsMap.put("sum", stats[4] == null ? 0.0 : round3(((Number) stats[4]).doubleValue() * f + o * count));

            // the whole range, so the newest values are never cut off; thinned out below
            var pointQuery = session.createQuery(
                            "SELECT m.timestamp, m.value FROM Measurement m WHERE m.sensor.id = :sid" + range
                                    + " ORDER BY m.timestamp ASC, m.id ASC",
                            Object[].class)
                    .setParameter("sid", sensorId);
            if (from != null) pointQuery.setParameter("from", new Date(from));
            if (to != null) pointQuery.setParameter("to", new Date(to));
            List<Object[]> rows = pointQuery.getResultList();
            long[] t = new long[rows.size()];
            double[] v = new double[rows.size()];
            for (int i = 0; i < t.length; i++) {
                t[i] = ((Date) rows.get(i)[0]).getTime();
                v[i] = ((Number) rows.get(i)[1]).doubleValue();
            }

            List<Map<String, Object>> points = new ArrayList<>();
            for (double[] p : downsample(t, v, limit, sensor.getSensorType())) {
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("t", (long) p[0]);
                pt.put("v", Ownership.corrected(sensor, p[1]));
                points.add(pt);
            }

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("stats", statsMap);
            out.put("points", points);
            return out;
        });
    }
}
