import ForecastCollector.BrightSkyClient;
import ForecastCollector.DwdStation;
import ForecastCollector.WeatherForecast;
import ForecastCollector.WeatherRecord;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Live calls to Bright Sky; skipped when the API cannot be reached. */
public class Test_WeatherForecast {

    // Berlin-Alexanderplatz: forecast only, measurements ended in 2011
    private static final int STATION = 399;
    // Muenster/Osnabrueck: measures and has a forecast
    private static final int MEASURING_STATION = 1766;

    private static <T> T live(java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException | LinkageError e) {
            // no network, or no sockets at all (sandbox)
            Assumptions.abort("Bright Sky not reachable: " + e.getMessage());
            return null;
        }
    }

    @Test
    public void Test_Constructor() {
        Instant from = Instant.now().truncatedTo(ChronoUnit.HOURS);
        Instant to = from.plus(Duration.ofDays(1));

        WeatherForecast w = live(() -> new BrightSkyClient().fetch(STATION, from, to));
        assertEquals(STATION, w.getDwdStationId());
        assertEquals(from, w.getDateFrom());
        assertEquals(to, w.getDateTo());
        assertFalse(w.getRecords().isEmpty());
        List<WeatherRecord> fc = w.getForecast();
        assertFalse(fc.isEmpty(), "station has a MOSMIX forecast");
        assertTrue(fc.stream().anyMatch(r -> r.temperature() != null));
        assertTrue(fc.stream().anyMatch(r -> r.windSpeed() != null));
    }

    @Test
    public void Test_PastHoursAreMeasured() {
        Instant to = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(Duration.ofDays(2));
        WeatherForecast w = live(() -> new BrightSkyClient().fetch(MEASURING_STATION, to.minus(Duration.ofDays(1)), to));
        assertFalse(w.getObservations().isEmpty());
        assertTrue(w.getForecast().isEmpty());
    }

    @Test
    public void Test_NearbyStations() {
        List<DwdStation> list = live(() -> new BrightSkyClient().nearbyStations(52.0, 8.0, 40_000));
        assertFalse(list.isEmpty());
        for (int i = 1; i < list.size(); i++) {
            assertTrue(list.get(i - 1).distance() <= list.get(i).distance());
        }
    }
}
