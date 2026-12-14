package ForecastCollector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bright Sky (https://brightsky.dev): free JSON API for DWD open data.
 * Past hours return station measurements, future hours the MOSMIX forecast.
 * Data: Deutscher Wetterdienst.
 */
public class BrightSkyClient implements IForecastCollector {

    public static final String DEFAULT_BASE = "https://api.brightsky.dev";
    static final int FORECAST_DAYS = 10;
    // a station counts as active if it measured within this time
    static final Duration MAX_OBSERVATION_AGE = Duration.ofDays(3);

    // created on first use, so parsing works where no sockets are available
    private static final class Http {
        static final HttpClient CLIENT = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String base;

    public BrightSkyClient() {
        this(DEFAULT_BASE);
    }

    public BrightSkyClient(String base) {
        this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    @Override
    public WeatherForecast fetchForecastData(int stationID) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.HOURS);
        return fetch(stationID, now, now.plus(Duration.ofDays(FORECAST_DAYS)));
    }

    @Override
    public WeatherForecast fetch(int stationID, Instant from, Instant to) {
        JsonNode root = get("/weather?dwd_station_id=" + stationId(stationID)
                + "&date=" + enc(from.toString()) + "&last_date=" + enc(to.toString()));
        return new WeatherForecast(stationID, from, to, parseWeather(root));
    }

    @Override
    public List<DwdStation> nearbyStations(double lat, double lon, int maxDistance) {
        JsonNode root = get(String.format(Locale.ROOT, "/sources?lat=%.5f&lon=%.5f&max_dist=%d", lat, lon, maxDistance));
        return parseStations(root, Instant.now());
    }

    static String stationId(int id) {
        return String.format("%05d", id);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private JsonNode get(String pathAndQuery) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + pathAndQuery))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("User-Agent", "UART-DB-Collector")
                .GET()
                .build();
        try {
            HttpResponse<String> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                throw new IOException("Bright Sky answered " + res.statusCode() + " for " + pathAndQuery);
            }
            return JSON.readTree(res.body());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    // ----------------------------------------------------------- parsing

    static List<WeatherRecord> parseWeather(JsonNode root) {
        Map<Long, String> types = new HashMap<>();
        for (JsonNode s : root.path("sources")) {
            types.put(s.path("id").asLong(), s.path("observation_type").asText());
        }
        List<WeatherRecord> out = new ArrayList<>();
        for (JsonNode w : root.path("weather")) {
            long t = OffsetDateTime.parse(w.path("timestamp").asText()).toInstant().toEpochMilli();
            boolean forecast = "forecast".equals(types.get(w.path("source_id").asLong()));
            out.add(new WeatherRecord(t, forecast,
                    num(w, "temperature"),
                    num(w, "pressure_msl"),
                    num(w, "relative_humidity"),
                    kmhToMs(num(w, "wind_speed")),
                    kmhToMs(num(w, "wind_gust_speed")),
                    num(w, "wind_direction"),
                    num(w, "precipitation")));
        }
        out.sort(Comparator.comparingLong(WeatherRecord::time));
        return out;
    }

    static List<DwdStation> parseStations(JsonNode root, Instant now) {
        record Acc(JsonNode best, boolean forecast, boolean active) {}
        Map<String, Acc> byId = new LinkedHashMap<>();
        for (JsonNode s : root.path("sources")) {
            String id = s.path("dwd_station_id").asText(null);
            if (id == null || id.isEmpty() || !id.chars().allMatch(Character::isDigit)) continue;
            boolean isForecast = "forecast".equals(s.path("observation_type").asText());
            boolean active = false;
            if (!isForecast && s.hasNonNull("last_record")) {
                Instant last = OffsetDateTime.parse(s.path("last_record").asText()).toInstant();
                active = last.isAfter(now.minus(MAX_OBSERVATION_AGE));
            }
            Acc prev = byId.get(id);
            // the measuring source carries the exact position and the readable name
            JsonNode best = prev == null || (prev.best.path("observation_type").asText().equals("forecast") && !isForecast)
                    ? s : prev.best;
            byId.put(id, new Acc(best, (prev != null && prev.forecast) || isForecast, (prev != null && prev.active) || active));
        }
        List<DwdStation> out = new ArrayList<>();
        for (Map.Entry<String, Acc> e : byId.entrySet()) {
            Acc a = e.getValue();
            if (!a.forecast || !a.active) continue;
            JsonNode s = a.best;
            out.add(new DwdStation(Integer.parseInt(e.getKey()), s.path("station_name").asText(),
                    s.path("lat").asDouble(), s.path("lon").asDouble(), s.path("height").asDouble(),
                    s.path("distance").asDouble()));
        }
        out.sort(Comparator.comparingDouble(DwdStation::distance));
        return out;
    }

    private static Double num(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asDouble();
    }

    private static Double kmhToMs(Double kmh) {
        return kmh == null ? null : Math.round(kmh / 3.6 * 100.0) / 100.0;
    }
}
