package WebServer;

import ForecastCollector.BrightSkyClient;
import ForecastCollector.DwdStation;
import ForecastCollector.ForecastEvaluation;
import ForecastCollector.IForecastCollector;
import ForecastCollector.LocalForecast;
import ForecastCollector.StationFinder;
import ForecastCollector.TerrainProfile;
import ForecastCollector.TerrainService;
import ForecastCollector.Variable;
import ForecastCollector.WeatherForecast;
import ForecastCollector.WeatherRecord;
import Repository.ForecastRepository;
import Repository.ForecastRepository.Site;
import Repository.Viewer;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Local forecast per device (scenario A). Nothing is stored except the
 * device's position, terrain and station ids: Bright Sky data is streamed and
 * kept in memory. Station measurements and device history are refreshed once
 * a day, the forecast and the result once an hour.
 */
public class ForecastService {

    public static final int STATIONS = 3;
    static final Duration TRAINING = Duration.ofDays(30);
    static final Duration DAILY = Duration.ofHours(24);
    static final Duration HOURLY = Duration.ofHours(1);
    /** Measured hours sent along, so the chart can start a little in the past. */
    static final Duration LOOKBACK = Duration.ofHours(24);
    public static final String ATTRIBUTION = "Deutscher Wetterdienst, via Bright Sky";

    public enum Status { OK, NOT_FOUND, NO_LOCATION, NO_STATIONS }

    public record Result(Status status, Map<String, Object> body) {}

    private record Cached<T>(T value, long at) {
        boolean fresh(Duration ttl, long now) {
            return now - at < ttl.toMillis();
        }
    }

    private final ForecastRepository repo;
    private final IForecastCollector client;
    private final TerrainService terrain;
    private final StationFinder finder;

    private final Map<Integer, Cached<WeatherForecast>> history = new HashMap<>();
    private final Map<Integer, Cached<WeatherForecast>> forecasts = new HashMap<>();
    private final Map<Integer, Cached<List<DwdStation>>> stationMeta = new HashMap<>();
    private final Map<Integer, Cached<Map<Variable, Map<Long, Double>>>> deviceSeries = new HashMap<>();
    private final Map<Integer, Cached<Map<String, Object>>> results = new HashMap<>();

    public ForecastService(ForecastRepository repo) {
        this(repo, new BrightSkyClient(), new TerrainService());
    }

    public ForecastService(ForecastRepository repo, IForecastCollector client, TerrainService terrain) {
        this.repo = repo;
        this.client = client;
        this.terrain = terrain;
        this.finder = new StationFinder(client);
    }

    /**
     * Sets the device position, looks up the terrain and the nearest stations.
     * elevation overrides the elevation model (e.g. a roof-top sensor).
     * lat == null clears everything. Returns null if the device is unknown.
     */
    public Map<String, Object> setLocation(int deviceId, Double lat, Double lon, Double elevation) {
        TerrainProfile t = null;
        List<DwdStation> stations = List.of();
        if (lat != null) {
            try {
                t = terrain.profile(lat, lon);
            } catch (RuntimeException e) {
                System.err.println("Forecast: elevation lookup failed: " + e.getMessage());
            }
            stations = finder.nearest(lat, lon, STATIONS);
        }
        Double height = elevation != null ? elevation : t == null ? null : t.elevation();
        if (!repo.saveSite(deviceId, lat, lon, height, t, stations.stream().map(DwdStation::id).toList())) {
            return null;
        }
        synchronized (this) {
            results.remove(deviceId);
            deviceSeries.remove(deviceId);
            stationMeta.put(deviceId, new Cached<>(stations, System.currentTimeMillis()));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("lat", lat);
        out.put("lon", lon);
        out.put("elevation", height);
        out.put("terrain", t);
        out.put("stations", stations);
        return out;
    }

    /** The forecast; people the device is not assigned to get it without position hints. */
    public Result forecast(Viewer viewer, int deviceId) {
        Result r = load(viewer, deviceId);
        return r.status() != Status.OK || repo.owns(viewer, deviceId) ? r : new Result(Status.OK, publicBody(r.body()));
    }

    /**
     * Distances to three stations would give the exact position away, and height
     * and terrain narrow it down; only the rough position (about 10 km) stays.
     */
    private static Map<String, Object> publicBody(Map<String, Object> body) {
        Map<String, Object> out = new LinkedHashMap<>(body);
        Map<?, ?> full = (Map<?, ?>) body.get("device");
        Map<String, Object> dev = new LinkedHashMap<>();
        for (String key : List.of("id", "name", "latApprox", "lonApprox")) dev.put(key, full.get(key));
        out.put("device", dev);
        List<Map<String, Object>> stations = new ArrayList<>();
        for (Object o : (List<?>) body.get("stations")) {
            LocalForecast.StationScore s = (LocalForecast.StationScore) o;
            Map<String, Object> station = new LinkedHashMap<>();
            station.put("id", s.station().id());
            station.put("name", s.station().name());
            station.put("height", s.station().height());
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("station", station);
            entry.put("scores", s.scores());
            stations.add(entry);
        }
        out.put("stations", stations);
        return out;
    }

    private synchronized Result load(Viewer viewer, int deviceId) {
        Site site = repo.site(viewer, deviceId);
        if (site == null) return new Result(Status.NOT_FOUND, null);
        if (site.lat() == null || site.lon() == null) return new Result(Status.NO_LOCATION, null);
        if (site.stationIds().isEmpty()) return new Result(Status.NO_STATIONS, null);

        long now = System.currentTimeMillis();
        Cached<Map<String, Object>> hit = results.get(deviceId);
        if (hit != null && hit.fresh(HOURLY, now)) return new Result(Status.OK, hit.value());

        Instant hour = Instant.ofEpochMilli(now).truncatedTo(ChronoUnit.HOURS);
        List<DwdStation> stations = cached(stationMeta, deviceId, DAILY, now, () -> {
            List<DwdStation> near = client.nearbyStations(site.lat(), site.lon(), 100_000);
            List<DwdStation> picked = new ArrayList<>();
            for (int id : site.stationIds()) near.stream().filter(s -> s.id() == id).findFirst().ifPresent(picked::add);
            return picked;
        });
        if (stations.isEmpty()) return new Result(Status.NO_STATIONS, null);

        Map<Variable, Map<Long, Double>> series = cached(deviceSeries, deviceId, DAILY, now,
                () -> repo.hourly(deviceId, Date.from(hour.minus(TRAINING))));
        double elevation = site.elevation() != null ? site.elevation() : stations.get(0).height();
        ForecastEvaluation eval = new ForecastEvaluation(elevation, series);
        for (DwdStation s : stations) {
            WeatherForecast past = cached(history, s.id(), DAILY, now,
                    () -> client.fetch(s.id(), hour.minus(TRAINING), hour));
            WeatherForecast future = cached(forecasts, s.id(), HOURLY, now, () -> client.fetchForecastData(s.id()));
            List<WeatherRecord> all = new ArrayList<>(past.getObservations());
            all.addAll(future.getForecast());
            eval.addWeatherForecast(s, new WeatherForecast(s.id(), past.getDateFrom(), future.getDateTo(), all));
        }
        LocalForecast lf = eval.evaluate(now);

        Map<String, Object> dev = new LinkedHashMap<>();
        dev.put("id", site.deviceId());
        dev.put("name", site.name());
        dev.put("elevation", site.elevation());
        dev.put("slope", site.slope());
        dev.put("aspect", site.aspect());
        dev.put("tpi", site.tpi());
        dev.put("position", site.position());
        // rough position (about 10 km) for day/night shading; the exact one stays admin-only
        dev.put("latApprox", Math.round(site.lat() * 10) / 10.0);
        dev.put("lonApprox", Math.round(site.lon() * 10) / 10.0);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("device", dev);
        body.put("generatedAt", lf.generatedAt());
        body.put("trainingDays", TRAINING.toDays());
        body.put("measuredHours", series.values().stream().mapToInt(Map::size).max().orElse(0));
        body.put("stations", lf.stations());
        body.put("hours", lf.hours());
        body.put("measured", recent(deviceId, hour, now));
        body.put("attribution", ATTRIBUTION);
        results.put(deviceId, new Cached<>(body, now));
        return new Result(Status.OK, body);
    }

    /** Completed hours of the device's own measurements in the last day, oldest first. */
    private List<Map<String, Object>> recent(int deviceId, Instant hour, long now) {
        Map<Long, Map<Variable, Double>> byTime = new java.util.TreeMap<>();
        repo.hourly(deviceId, Date.from(hour.minus(LOOKBACK))).forEach((v, m) -> m.forEach((t, val) -> {
            if (t <= now) byTime.computeIfAbsent(t, k -> new java.util.EnumMap<>(Variable.class)).put(v, val);
        }));
        List<Map<String, Object>> out = new ArrayList<>();
        byTime.forEach((t, vals) -> {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("time", t);
            h.put("values", vals);
            out.add(h);
        });
        return out;
    }

    private static <K, T> T cached(Map<K, Cached<T>> cache, K key, Duration ttl, long now, Supplier<T> load) {
        Cached<T> c = cache.get(key);
        if (c != null && c.fresh(ttl, now)) return c.value();
        T v = load.get();
        cache.put(key, new Cached<>(v, now));
        return v;
    }
}
