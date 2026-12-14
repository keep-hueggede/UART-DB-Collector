package ForecastCollector;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Picks the nearest DWD stations that measure temperature and have a MOSMIX
 * forecast. Many small stations only measure precipitation; those are skipped.
 */
public class StationFinder {

    static final int SEARCH_RADIUS_M = 60_000;
    static final int MAX_PROBES = 12;

    private final IForecastCollector client;

    public StationFinder(IForecastCollector client) {
        this.client = client;
    }

    public List<DwdStation> nearest(double lat, double lon, int count) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.HOURS);
        List<DwdStation> out = new ArrayList<>();
        int probes = 0;
        for (DwdStation s : client.nearbyStations(lat, lon, SEARCH_RADIUS_M)) {
            if (out.size() >= count || probes++ >= MAX_PROBES) break;
            WeatherForecast recent = client.fetch(s.id(), now.minus(Duration.ofDays(2)), now);
            if (recent.getObservations().stream().anyMatch(r -> r.temperature() != null)) {
                out.add(s);
            }
        }
        return out;
    }
}
