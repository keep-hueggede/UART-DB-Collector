import ForecastCollector.DwdStation;
import ForecastCollector.IForecastCollector;
import ForecastCollector.TerrainProfile;
import ForecastCollector.TerrainService;
import ForecastCollector.Variable;
import ForecastCollector.WeatherForecast;
import ForecastCollector.WeatherRecord;
import Model.Device;
import Model.Measurement;
import Model.Sensor;
import Model.UserAccount;
import Model.UserDevice;
import ORMUtil.DatabaseSetup;
import ORMUtil.ORMapper;
import Repository.ForecastRepository;
import Repository.Repositories;
import Repository.Viewer;
import WebServer.ForecastService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Hourly device values and the forecast service with a fake Bright Sky (no network). */
public class Test_Forecast {

    private static final long HOUR = 3_600_000L;
    private static final DwdStation STATION = new DwdStation(1766, "Station", 52.1, 7.7, 48.0, 8_000);

    private ORMapper mapper;
    private Repositories repos;
    private int deviceId;
    private Viewer owner;
    private Viewer stranger;

    /** Station measures 10 °C every hour, forecasts 10 °C; the device is always 2 K warmer. */
    private static final class FakeBrightSky implements IForecastCollector {
        int fetches;

        @Override
        public WeatherForecast fetchForecastData(int id) {
            long t = Instant.now().truncatedTo(ChronoUnit.HOURS).toEpochMilli();
            List<WeatherRecord> fc = new ArrayList<>();
            for (int i = 1; i <= 24; i++) fc.add(new WeatherRecord(t + i * HOUR, true, 10.0, 1013.0, 70.0, 4.0, 7.0, 270.0, 0.2));
            return new WeatherForecast(id, Instant.ofEpochMilli(t), Instant.ofEpochMilli(t + 24 * HOUR), fc);
        }

        @Override
        public WeatherForecast fetch(int id, Instant from, Instant to) {
            fetches++;
            List<WeatherRecord> obs = new ArrayList<>();
            for (long t = from.toEpochMilli(); t <= to.toEpochMilli(); t += HOUR) {
                obs.add(new WeatherRecord(t, false, 10.0, 1013.0, 70.0, 4.0, 7.0, 270.0, 0.0));
            }
            return new WeatherForecast(id, from, to, obs);
        }

        @Override
        public List<DwdStation> nearbyStations(double lat, double lon, int maxDistance) {
            return List.of(STATION);
        }
    }

    private static final class FakeTerrain extends TerrainService {
        @Override
        public TerrainProfile profile(double lat, double lon) {
            return new TerrainProfile(48.0, 2.0, 180.0, -12.0, TerrainProfile.Position.VALLEY);
        }
    }

    @BeforeEach
    public void setUp() {
        mapper = new ORMapper("localhost", 3306, "forecasttest", "sa", "", "h2", DatabaseSetup.ENTITIES);
        mapper.connect();
        for (String e : List.of("UserDevice", "Measurement", "Sensor", "Device", "UserAccount")) {
            mapper.executeHQL("DELETE FROM " + e);
        }
        UserAccount a = new UserAccount("sub-a", "a@example.org", "Alice", null);
        UserAccount b = new UserAccount("sub-b", "b@example.org", "Bob", null);
        mapper.persist(a);
        mapper.persist(b);
        Device device = new Device("garten", Device.DeviceType.SENSOR, "test");
        mapper.persist(device);
        mapper.persist(new UserDevice(a, device));

        Sensor temp = new Sensor(device, Sensor.SensorType.TEMPERATURE, "T");
        temp.setCalibration(1.0, 1.0);
        Sensor rain = new Sensor(device, Sensor.SensorType.RAIN, "R");
        Sensor gust = new Sensor(device, Sensor.SensorType.WIND_GUST, "G");
        mapper.persist(temp);
        mapper.persist(rain);
        mapper.persist(gust);
        // 48 hours: raw 11 °C (+1 calibration = 12), two rain tips, gusts 5 and 9 per hour
        long start = Instant.now().truncatedTo(ChronoUnit.HOURS).toEpochMilli() - 48 * HOUR;
        for (long h = start; h < start + 48 * HOUR; h += HOUR) {
            mapper.persist(new Measurement(temp, 10.5, new Date(h + 10 * 60_000)));
            mapper.persist(new Measurement(temp, 11.5, new Date(h + 40 * 60_000)));
            mapper.persist(new Measurement(rain, 0.3, new Date(h + 5 * 60_000)));
            mapper.persist(new Measurement(rain, 0.3, new Date(h + 35 * 60_000)));
            mapper.persist(new Measurement(gust, 5.0, new Date(h + 10 * 60_000)));
            mapper.persist(new Measurement(gust, 9.0, new Date(h + 50 * 60_000)));
        }
        mapper.clear();
        deviceId = device.getId();
        owner = new Viewer(a.getId(), false);
        stranger = new Viewer(b.getId(), false);
        repos = Repositories.of(mapper);
    }

    @AfterEach
    public void tearDown() {
        mapper.disconnect();
    }

    @Test
    public void hourlyValuesAreCalibratedAndEndLabelled() {
        long start = Instant.now().truncatedTo(ChronoUnit.HOURS).toEpochMilli() - 48 * HOUR;
        Map<Variable, Map<Long, Double>> h = repos.forecast().hourly(deviceId, new Date(start - HOUR));
        assertEquals(48, h.get(Variable.TEMPERATURE).size());
        assertEquals(12.0, h.get(Variable.TEMPERATURE).get(start + HOUR), 1e-9);
        assertNull(h.get(Variable.TEMPERATURE).get(start));
        assertEquals(0.6, h.get(Variable.RAIN).get(start + HOUR), 1e-9);
        assertEquals(9.0, h.get(Variable.WIND_GUST).get(start + HOUR), 1e-9);
        assertFalse(h.containsKey(Variable.WIND));
    }

    @Test
    public void locationThenCorrectedForecast() {
        FakeBrightSky bs = new FakeBrightSky();
        ForecastService svc = new ForecastService(repos.forecast(), bs, new FakeTerrain());

        assertEquals(ForecastService.Status.NO_LOCATION, svc.forecast(owner, deviceId).status());
        assertEquals(ForecastService.Status.NOT_FOUND, svc.forecast(stranger, deviceId).status());

        Map<String, Object> set = svc.setLocation(deviceId, 52.0, 7.6, null);
        assertEquals(48.0, set.get("elevation"));
        ForecastRepository.Site site = repos.forecast().site(owner, deviceId);
        assertEquals(List.of(1766), site.stationIds());
        assertEquals("VALLEY", site.position());

        ForecastService.Result r = svc.forecast(owner, deviceId);
        assertEquals(ForecastService.Status.OK, r.status());
        List<?> hours = (List<?>) r.body().get("hours");
        assertEquals(24, hours.size());
        var first = (ForecastCollector.LocalForecast.Hour) hours.get(0);
        assertEquals(12.0, first.local().get(Variable.TEMPERATURE), 0.05);   // learned +2 K
        assertEquals(10.0, first.dwd().get(Variable.TEMPERATURE), 1e-9);
        assertEquals(4.0, first.local().get(Variable.WIND), 1e-9);          // device has no wind sensor

        // the last day's completed hours of the device itself, calibrated like the training data
        List<?> measured = (List<?>) r.body().get("measured");
        assertEquals(24, measured.size());
        @SuppressWarnings("unchecked")
        var last = (Map<String, Object>) measured.get(measured.size() - 1);
        assertTrue((Long) last.get("time") <= System.currentTimeMillis());
        assertEquals(12.0, ((Map<?, ?>) last.get("values")).get(Variable.TEMPERATURE));

        int fetches = bs.fetches;
        svc.forecast(owner, deviceId);
        assertEquals(fetches, bs.fetches, "second call is served from the cache");
    }

    @Test
    public void publicForecastDoesNotGiveThePositionAway() throws Exception {
        ForecastService svc = new ForecastService(repos.forecast(), new FakeBrightSky(), new FakeTerrain());
        svc.setLocation(deviceId, 52.0, 7.6, null);
        repos.devices().setPublic(deviceId, true);

        ObjectMapper json = new ObjectMapper();
        for (Viewer v : List.of(Viewer.GUEST, stranger)) {
            ForecastService.Result r = svc.forecast(v, deviceId);
            assertEquals(ForecastService.Status.OK, r.status());
            assertEquals(24, ((List<?>) r.body().get("hours")).size());
            JsonNode body = json.readTree(json.writeValueAsBytes(r.body()));
            JsonNode station = body.get("stations").get(0).get("station");
            assertEquals("Station", station.get("name").asText());
            assertFalse(station.has("distance"));
            for (String key : List.of("elevation", "slope", "aspect", "tpi", "position")) {
                assertFalse(body.get("device").has(key), key);
            }
        }
        // the cached original stays complete for the owner
        JsonNode full = json.readTree(json.writeValueAsBytes(svc.forecast(owner, deviceId).body()));
        assertTrue(full.get("stations").get(0).get("station").has("distance"));
        assertTrue(full.get("device").has("elevation"));
    }
}
