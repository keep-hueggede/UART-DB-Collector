package ForecastCollector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Terrain profile from the Open-Meteo elevation API (Copernicus DEM GLO-90,
 * free, no key). One request samples the device position, four points at
 * 150 m for slope and aspect, and two rings at 500 m / 1 km for the
 * topographic position.
 */
public class TerrainService {

    public static final String DEFAULT_BASE = "https://api.open-meteo.com/v1/elevation";
    static final double SLOPE_STEP_M = 150.0;
    static final double[] RINGS_M = {500.0, 1000.0};
    static final int RING_POINTS = 8;
    private static final double M_PER_DEG_LAT = 111_320.0;

    private static final class Http {
        static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String base;

    public TerrainService() {
        this(DEFAULT_BASE);
    }

    public TerrainService(String base) {
        this.base = base;
    }

    public TerrainProfile profile(double lat, double lon) {
        List<double[]> pts = samplePoints(lat, lon);
        StringBuilder lats = new StringBuilder(), lons = new StringBuilder();
        for (double[] p : pts) {
            if (lats.length() > 0) { lats.append(','); lons.append(','); }
            lats.append(String.format(Locale.ROOT, "%.5f", p[0]));
            lons.append(String.format(Locale.ROOT, "%.5f", p[1]));
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "?latitude=" + lats + "&longitude=" + lons))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "UART-DB-Collector")
                .GET().build();
        try {
            HttpResponse<String> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw new IOException("elevation API answered " + res.statusCode());
            JsonNode arr = JSON.readTree(res.body()).path("elevation");
            if (arr.size() != pts.size()) throw new IOException("elevation API returned " + arr.size() + " values");
            double[] z = new double[arr.size()];
            for (int i = 0; i < z.length; i++) z[i] = arr.get(i).asDouble();
            return fromElevations(z);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    /** Order: centre, N, E, S, W (slope step), then RING_POINTS per ring clockwise from north. */
    static List<double[]> samplePoints(double lat, double lon) {
        double mPerDegLon = M_PER_DEG_LAT * Math.cos(Math.toRadians(lat));
        List<double[]> pts = new ArrayList<>();
        pts.add(new double[]{lat, lon});
        for (int i = 0; i < 4; i++) pts.add(offset(lat, lon, mPerDegLon, SLOPE_STEP_M, i * 90.0));
        for (double r : RINGS_M) {
            for (int i = 0; i < RING_POINTS; i++) pts.add(offset(lat, lon, mPerDegLon, r, i * 360.0 / RING_POINTS));
        }
        return pts;
    }

    private static double[] offset(double lat, double lon, double mPerDegLon, double dist, double bearing) {
        double b = Math.toRadians(bearing);
        return new double[]{lat + dist * Math.cos(b) / M_PER_DEG_LAT, lon + dist * Math.sin(b) / mPerDegLon};
    }

    static TerrainProfile fromElevations(double[] z) {
        double centre = z[0];
        double dzdx = (z[2] - z[4]) / (2 * SLOPE_STEP_M);  // east - west
        double dzdy = (z[1] - z[3]) / (2 * SLOPE_STEP_M);  // north - south
        double grad = Math.hypot(dzdx, dzdy);
        double slope = Math.toDegrees(Math.atan(grad));
        Double aspect = null;
        if (slope >= 1.0) {
            // the slope faces downhill
            double a = Math.toDegrees(Math.atan2(-dzdx, -dzdy));
            aspect = (double) Math.round((a + 360.0) % 360.0);
        }
        double sum = 0;
        int n = 0;
        for (int i = 5; i < z.length; i++) { sum += z[i]; n++; }
        double tpi = centre - sum / n;
        return new TerrainProfile(centre, round1(slope), aspect, round1(tpi), TerrainProfile.classify(slope, tpi));
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
