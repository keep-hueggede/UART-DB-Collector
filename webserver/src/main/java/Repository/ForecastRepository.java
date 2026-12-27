package Repository;

import ForecastCollector.TerrainProfile;
import ForecastCollector.Variable;
import Model.Device;
import Model.Sensor;
import ORMUtil.ORMapper;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Device position, terrain and hourly device values for the local forecast. */
public class ForecastRepository {

    private static final long HOUR = 3_600_000L;

    /** Where a device stands. lat/lon are null until an admin sets them. */
    public record Site(int deviceId, String name, Double lat, Double lon, Double elevation, Double slope,
                       Double aspect, Double tpi, String position, List<Integer> stationIds) {}

    private final ORMapper mapper;

    public ForecastRepository(ORMapper mapper) {
        this.mapper = mapper;
    }

    /** The device's site, or null if the viewer may not see the device. */
    public Site site(Viewer viewer, int deviceId) {
        return mapper.readInSession(session -> {
            if (!Ownership.seesDevice(session, viewer, deviceId)) return null;
            Device d = session.get(Device.class, deviceId);
            if (d == null) return null;
            return new Site(d.getId(), d.getName(), d.getLocationLat(), d.getLocationLon(), d.getElevation(),
                    d.getTerrainSlope(), d.getTerrainAspect(), d.getTerrainTpi(), d.getTerrainPosition(),
                    d.getDwdStationIds());
        });
    }

    /** True if the viewer may see everything about the device, not just its public part. */
    public boolean owns(Viewer viewer, int deviceId) {
        return mapper.readInSession(session -> Ownership.ownsDevice(session, viewer, deviceId));
    }

    /** Stores position, terrain and stations (all null/empty clears them); false if the device is unknown. */
    public boolean saveSite(int deviceId, Double lat, Double lon, Double elevation, TerrainProfile terrain,
                            List<Integer> stationIds) {
        return mapper.writeInSession(session -> {
            Device d = session.get(Device.class, deviceId);
            if (d == null) return false;
            d.setLocation(lat, lon);
            d.setElevation(elevation);
            if (terrain == null) {
                d.setTerrain(null, null, null, null);
            } else {
                d.setTerrain(terrain.slope(), terrain.aspect(), terrain.tpi(), terrain.position().name());
            }
            d.setDwdStationIds(stationIds);
            return true;
        });
    }

    /**
     * Hourly values of the device since 'from', calibrated, keyed by the END of
     * the hour (Bright Sky's convention). Rain is summed, gusts take the
     * maximum, everything else the mean. Per variable the sensor with the
     * lowest id is used.
     */
    public Map<Variable, Map<Long, Double>> hourly(int deviceId, Date from) {
        return mapper.readInSession(session -> {
            Map<Integer, Sensor> sensors = new HashMap<>();
            Map<Variable, Integer> chosen = new EnumMap<>(Variable.class);
            for (Sensor s : session.createQuery("FROM Sensor s WHERE s.device.id = :did ORDER BY s.id", Sensor.class)
                    .setParameter("did", deviceId).getResultList()) {
                Variable v = Variable.of(s.getSensorType());
                if (v == null || v == Variable.WIND_DIRECTION || chosen.containsKey(v)) continue;
                chosen.put(v, s.getId());
                sensors.put(s.getId(), s);
            }
            Map<Variable, Map<Long, Double>> out = new EnumMap<>(Variable.class);
            if (sensors.isEmpty()) return out;

            List<Object[]> rows = session.createQuery(
                            "SELECT m.sensor.id, year(m.timestamp), month(m.timestamp), day(m.timestamp), hour(m.timestamp), "
                                    + "AVG(m.value), MAX(m.value), MIN(m.value), SUM(m.value), COUNT(m) "
                                    + "FROM Measurement m WHERE m.sensor.id IN :ids AND m.timestamp >= :from "
                                    + "GROUP BY m.sensor.id, year(m.timestamp), month(m.timestamp), day(m.timestamp), "
                                    + "hour(m.timestamp)", Object[].class)
                    .setParameter("ids", sensors.keySet())
                    .setParameter("from", from)
                    .getResultList();
            for (Object[] r : rows) {
                Sensor s = sensors.get(((Number) r[0]).intValue());
                Variable v = Variable.of(s.getSensorType());
                // DATETIME columns hold UTC (see ORMapper)
                long end = LocalDateTime.of(((Number) r[1]).intValue(), ((Number) r[2]).intValue(),
                        ((Number) r[3]).intValue(), ((Number) r[4]).intValue(), 0)
                        .toInstant(ZoneOffset.UTC).toEpochMilli() + HOUR;
                double f = s.getCalibrationFactor(), o = s.getCalibrationOffset();
                double value = switch (v) {
                    case RAIN -> f * ((Number) r[8]).doubleValue() + o * ((Number) r[9]).longValue();
                    case WIND_GUST -> f * ((Number) (f >= 0 ? r[6] : r[7])).doubleValue() + o;
                    default -> f * ((Number) r[5]).doubleValue() + o;
                };
                out.computeIfAbsent(v, k -> new TreeMap<>()).put(end, value);
            }
            return out;
        });
    }
}
