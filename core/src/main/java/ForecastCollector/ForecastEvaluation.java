package ForecastCollector;

import ForecastCollector.LocalForecast.Hour;
import ForecastCollector.LocalForecast.StationScore;
import ForecastCollector.LocalForecast.VariableScore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Local forecast, scenario A: compare the device's own measurements with the
 * measurements of nearby DWD stations at the same hours, learn the systematic
 * difference per station and apply it to that station's MOSMIX forecast.
 *
 * Before comparing, every station value is moved to the device height
 * (temperature lapse rate, pressure from sea level to station level), so the
 * learned correction only contains what the terrain and the sensor add:
 * - temperature: offset per hour of day (cold-air pooling, sun, shading)
 * - wind and gusts: factor per wind direction sector (shelter)
 * - humidity, pressure: offset; rain: factor
 * The stations are then combined, weighted by how well they matched the device.
 */
public class ForecastEvaluation {

    public static final double LAPSE_RATE = 0.0065;   // K per m
    static final int MIN_PAIRS = 24;                  // hours needed before anything is corrected
    static final double SHRINK = 10.0;                // pulls thin buckets towards the overall value
    static final double HOLDOUT = 0.25;
    static final double MIN_WIND = 1.0;               // m/s; calmer hours say nothing about shelter
    static final double MIN_RAIN_SUM = 5.0;           // mm
    static final int SECTORS = 8;

    private final double deviceElevation;
    private final Map<Variable, Map<Long, Double>> device;
    protected List<WeatherForecast> weatherForecastList = new ArrayList<>();
    private final Map<Integer, DwdStation> stations = new HashMap<>();

    /**
     * @param deviceElevation height of the device in m
     * @param device hourly device values per variable, keyed by the end of the
     *               hour in epoch millis (Bright Sky labels hours the same way)
     */
    public ForecastEvaluation(double deviceElevation, Map<Variable, Map<Long, Double>> device) {
        this.deviceElevation = deviceElevation;
        this.device = device;
    }

    /** Station data: measured hours train the correction, forecast hours are corrected. */
    public void addWeatherForecast(DwdStation station, WeatherForecast w) {
        this.stations.put(station.id(), station);
        this.weatherForecastList.add(w);
    }

    // ------------------------------------------------------------ evaluate

    public LocalForecast evaluate(long now) {
        List<DwdStation> order = new ArrayList<>();
        List<Map<Variable, Correction>> corrections = new ArrayList<>();
        List<Map<Variable, Fit>> fits = new ArrayList<>();

        for (WeatherForecast w : weatherForecastList) {
            DwdStation st = stations.get(w.getDwdStationId());
            Map<Variable, Correction> corr = new EnumMap<>(Variable.class);
            Map<Variable, Fit> fit = new EnumMap<>(Variable.class);
            for (Variable v : Variable.values()) {
                if (v == Variable.WIND_DIRECTION) continue;
                List<Pair> pairs = pairs(v, st, w.getObservations());
                Correction c = fit(v, pairs);
                corr.put(v, c);
                fit.put(v, score(v, pairs, c));
            }
            order.add(st);
            corrections.add(corr);
            fits.add(fit);
        }

        List<Map<Variable, Double>> weights = weights(order, fits);

        List<StationScore> scores = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            Map<Variable, VariableScore> vs = new EnumMap<>(Variable.class);
            for (Map.Entry<Variable, Fit> e : fits.get(i).entrySet()) {
                Fit f = e.getValue();
                Correction c = corrections.get(i).get(e.getKey());
                vs.put(e.getKey(), new VariableScore(f.pairs, c.multiplicative() ? "factor" : "offset",
                        round(c.overall, 3), round(f.rmseRaw, 2), round(f.rmseCorrected, 2), f.holdout,
                        round(weights.get(i).getOrDefault(e.getKey(), 0.0), 3)));
            }
            scores.add(new StationScore(order.get(i), vs));
        }
        return new LocalForecast(now, deviceElevation, scores, hours(now, order, corrections, weights));
    }

    private List<Hour> hours(long now, List<DwdStation> order, List<Map<Variable, Correction>> corrections,
                             List<Map<Variable, Double>> weights) {
        List<Map<Long, WeatherRecord>> byTime = new ArrayList<>();
        TreeSet<Long> times = new TreeSet<>();
        for (WeatherForecast w : weatherForecastList) {
            Map<Long, WeatherRecord> m = new HashMap<>();
            for (WeatherRecord r : w.getForecast()) {
                if (r.time() >= now - 3_600_000L) { m.put(r.time(), r); times.add(r.time()); }
            }
            byTime.add(m);
        }
        List<Hour> out = new ArrayList<>();
        for (long t : times) {
            Map<Variable, Double> local = new EnumMap<>(Variable.class);
            Map<Variable, Double> dwd = new EnumMap<>(Variable.class);
            for (Variable v : Variable.values()) {
                Variable wv = v == Variable.WIND_DIRECTION ? Variable.WIND : v;
                double sw = 0, sl = 0, sr = 0, sx = 0, sy = 0;
                for (int i = 0; i < order.size(); i++) {
                    WeatherRecord r = byTime.get(i).get(t);
                    if (r == null || r.value(v) == null) continue;
                    double w = weights.get(i).getOrDefault(wv, 0.0);
                    if (w <= 0) continue;
                    double raw = r.value(v);
                    sw += w;
                    if (v == Variable.WIND_DIRECTION) {
                        sx += w * Math.sin(Math.toRadians(raw));
                        sy += w * Math.cos(Math.toRadians(raw));
                    } else {
                        double adj = adjusted(v, r, order.get(i).height());
                        sl += w * corrections.get(i).get(v).apply(adj, r);
                        sr += w * raw;
                    }
                }
                if (sw <= 0) continue;
                if (v == Variable.WIND_DIRECTION) {
                    double dir = (Math.toDegrees(Math.atan2(sx, sy)) + 360.0) % 360.0;
                    local.put(v, (double) Math.round(dir));
                    dwd.put(v, (double) Math.round(dir));
                } else {
                    int digits = v == Variable.HUMIDITY ? 0 : 1;
                    local.put(v, round(sl / sw, digits));
                    dwd.put(v, round(sr / sw, digits));
                }
            }
            out.add(new Hour(t, local, dwd));
        }
        return out;
    }

    /**
     * Per variable: stations with a measured fit weigh 1/RMSE², the others
     * nothing. Without any fit (device lacks the sensor, or too little
     * history) the nearer station weighs more.
     */
    private static List<Map<Variable, Double>> weights(List<DwdStation> order, List<Map<Variable, Fit>> fits) {
        List<Map<Variable, Double>> out = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) out.add(new EnumMap<>(Variable.class));
        for (Variable v : Variable.values()) {
            if (v == Variable.WIND_DIRECTION) continue;
            boolean anyFit = false;
            for (Map<Variable, Fit> f : fits) anyFit |= f.get(v).rmseCorrected != null;
            double sum = 0;
            double[] w = new double[order.size()];
            for (int i = 0; i < order.size(); i++) {
                Fit f = fits.get(i).get(v);
                if (anyFit) {
                    w[i] = f.rmseCorrected == null ? 0 : 1.0 / (f.rmseCorrected * f.rmseCorrected + 0.01);
                } else {
                    w[i] = 1.0 / Math.max(order.get(i).distance(), 1000.0);
                }
                sum += w[i];
            }
            for (int i = 0; i < order.size(); i++) out.get(i).put(v, sum > 0 ? w[i] / sum : 0.0);
        }
        return out;
    }

    // ------------------------------------------------- station -> device

    /** Station value moved to the device height. NaN if the station has no value. */
    double adjusted(Variable v, WeatherRecord r, double stationHeight) {
        Double x = r.value(v);
        if (x == null) return Double.NaN;
        return switch (v) {
            case TEMPERATURE -> x + LAPSE_RATE * (stationHeight - deviceElevation);
            case PRESSURE -> {
                double t = r.temperature() == null ? 10.0 : r.temperature() + LAPSE_RATE * (stationHeight - deviceElevation);
                yield stationPressure(x, deviceElevation, t);
            }
            default -> x;
        };
    }

    /** Barometric formula: sea-level pressure to the pressure at height h (m) with temperature t (°C) there. */
    static double stationPressure(double msl, double h, double t) {
        return msl * Math.pow(1 - LAPSE_RATE * h / (t + LAPSE_RATE * h + 273.15), 5.257);
    }

    record Pair(WeatherRecord record, double station, double device) {}

    private List<Pair> pairs(Variable v, DwdStation st, List<WeatherRecord> observations) {
        Map<Long, Double> dev = device.get(v);
        List<Pair> out = new ArrayList<>();
        if (dev == null || dev.isEmpty()) return out;
        for (WeatherRecord r : observations) {
            Double d = dev.get(r.time());
            double s = adjusted(v, r, st.height());
            if (d != null && !Double.isNaN(s)) out.add(new Pair(r, s, d));
        }
        out.sort(Comparator.comparingLong(p -> p.record.time()));
        return out;
    }

    // -------------------------------------------------------- correction

    static final class Correction {
        final Variable v;
        final double overall;
        final double[] buckets;   // NaN = use overall

        Correction(Variable v, double overall, double[] buckets) {
            this.v = v;
            this.overall = overall;
            this.buckets = buckets;
        }

        static Correction none(Variable v) {
            return new Correction(v, multiplicative(v) ? 1.0 : 0.0, new double[0]);
        }

        boolean multiplicative() {
            return multiplicative(v);
        }

        static boolean multiplicative(Variable v) {
            return v == Variable.WIND || v == Variable.WIND_GUST || v == Variable.RAIN;
        }

        double apply(double x, WeatherRecord r) {
            int b = bucket(v, r);
            double c = b >= 0 && b < buckets.length && !Double.isNaN(buckets[b]) ? buckets[b] : overall;
            double y = multiplicative() ? x * c : x + c;
            if (v == Variable.HUMIDITY) y = Math.max(0, Math.min(100, y));
            if (multiplicative()) y = Math.max(0, y);
            return y;
        }
    }

    static int bucketCount(Variable v) {
        return switch (v) {
            case TEMPERATURE -> 24;
            case WIND, WIND_GUST -> SECTORS;
            default -> 0;
        };
    }

    /** Temperature: UTC hour of day; wind: direction sector of the station. -1 = none. */
    static int bucket(Variable v, WeatherRecord r) {
        return switch (v) {
            case TEMPERATURE -> (int) Math.floorMod(r.time() / 3_600_000L, 24L);
            case WIND, WIND_GUST -> r.windDirection() == null ? -1
                    : (int) Math.floorMod(Math.round(r.windDirection() / (360.0 / SECTORS)), (long) SECTORS);
            default -> -1;
        };
    }

    static Correction fit(Variable v, List<Pair> all) {
        boolean mult = Correction.multiplicative(v);
        List<Pair> pairs = (v == Variable.WIND || v == Variable.WIND_GUST)
                ? all.stream().filter(p -> p.station >= MIN_WIND).toList() : all;
        if (pairs.size() < MIN_PAIRS) return Correction.none(v);

        double overall;
        if (mult) {
            double sd = 0, ss = 0;
            for (Pair p : pairs) { sd += p.device; ss += p.station; }
            if (ss <= 0 || (v == Variable.RAIN && ss < MIN_RAIN_SUM)) return Correction.none(v);
            overall = clamp(v, sd / ss);
        } else {
            double s = 0;
            for (Pair p : pairs) s += p.device - p.station;
            overall = s / pairs.size();
        }

        int nb = bucketCount(v);
        double[] buckets = new double[nb];
        java.util.Arrays.fill(buckets, Double.NaN);
        if (nb > 0) {
            double[] sd = new double[nb], ss = new double[nb];
            int[] n = new int[nb];
            for (Pair p : pairs) {
                int b = bucket(v, p.record);
                if (b < 0) continue;
                n[b]++;
                if (mult) { sd[b] += p.device; ss[b] += p.station; }
                else sd[b] += p.device - p.station;
            }
            for (int b = 0; b < nb; b++) {
                if (n[b] == 0) continue;
                if (mult) {
                    // shrink both sums towards the overall factor
                    double meanSt = ss[b] / n[b];
                    double num = sd[b] + SHRINK * overall * meanSt, den = ss[b] + SHRINK * meanSt;
                    if (den > 0) buckets[b] = clamp(v, num / den);
                } else {
                    buckets[b] = (sd[b] + SHRINK * overall) / (n[b] + SHRINK);
                }
            }
        }
        return new Correction(v, overall, buckets);
    }

    private static double clamp(Variable v, double factor) {
        double lo = v == Variable.RAIN ? 0.2 : 0.1, hi = 3.0;
        return Math.max(lo, Math.min(hi, factor));
    }

    record Fit(int pairs, Double rmseRaw, Double rmseCorrected, boolean holdout) {}

    /** Error before/after correcting, on the newest quarter if there is enough data. */
    static Fit score(Variable v, List<Pair> pairs, Correction full) {
        if (pairs.size() < MIN_PAIRS) return new Fit(pairs.size(), null, null, false);
        Correction c = full;
        List<Pair> test = pairs;
        boolean holdout = false;
        int cut = (int) Math.round(pairs.size() * (1 - HOLDOUT));
        if (cut >= MIN_PAIRS && pairs.size() - cut >= MIN_PAIRS / 2) {
            c = fit(v, pairs.subList(0, cut));
            test = pairs.subList(cut, pairs.size());
            holdout = true;
        }
        double raw = 0, cor = 0;
        for (Pair p : test) {
            double dr = p.device - p.station, dc = p.device - c.apply(p.station, p.record);
            raw += dr * dr;
            cor += dc * dc;
        }
        return new Fit(pairs.size(), Math.sqrt(raw / test.size()), Math.sqrt(cor / test.size()), holdout);
    }

    private static Double round(Double v, int digits) {
        if (v == null) return null;
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
