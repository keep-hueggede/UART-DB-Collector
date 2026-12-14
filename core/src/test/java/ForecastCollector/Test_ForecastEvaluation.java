package ForecastCollector;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class Test_ForecastEvaluation {

    private static final long HOUR = 3_600_000L;
    private static final long NOW = Instant.parse("2026-12-14T12:00:00Z").toEpochMilli();
    private static final double DEVICE_HEIGHT = 200.0;

    private static WeatherRecord rec(long t, boolean fc, double temp, double wind, double dir) {
        return new WeatherRecord(t, fc, temp, 1015.0, 80.0, wind, wind * 1.6, dir, 0.0);
    }

    /** 30 days of station data; the device is 2 K colder at night and gets half the wind from the south. */
    private static ForecastEvaluation setup(Random noiseB) {
        DwdStation a = new DwdStation(1, "A", 0, 0, 100.0, 5_000);
        DwdStation b = new DwdStation(2, "B", 0, 0, 300.0, 10_000);
        Map<Variable, Map<Long, Double>> dev = new EnumMap<>(Variable.class);
        dev.put(Variable.TEMPERATURE, new HashMap<>());
        dev.put(Variable.WIND, new HashMap<>());
        List<WeatherRecord> ra = new ArrayList<>(), rb = new ArrayList<>();
        Random rnd = new Random(1);
        for (long t = NOW - 30 * 24 * HOUR; t < NOW; t += HOUR) {
            double base = 5 + 4 * Math.sin(t / (double) HOUR / 24 * 2 * Math.PI) + rnd.nextGaussian();
            double dir = rnd.nextBoolean() ? 180 : 0;
            double wind = 3 + 3 * rnd.nextDouble();
            int hour = (int) ((t / HOUR) % 24);
            double atDevice = base + ForecastEvaluation.LAPSE_RATE * (100.0 - DEVICE_HEIGHT);
            dev.get(Variable.TEMPERATURE).put(t, atDevice + (hour < 6 ? -2.0 : 0.5));
            dev.get(Variable.WIND).put(t, dir == 180 ? wind * 0.5 : wind);
            ra.add(rec(t, false, base, wind, dir));
            double baseB = base - ForecastEvaluation.LAPSE_RATE * 200 + 1.5 * noiseB.nextGaussian();
            rb.add(rec(t, false, baseB, wind, dir));
        }
        long night = (NOW / (24 * HOUR) + 1) * 24 * HOUR + 3 * HOUR;
        ra.add(rec(night, true, 5.0, 10.0, 180));
        rb.add(rec(night, true, 5.0 - 1.3, 10.0, 180));
        ForecastEvaluation e = new ForecastEvaluation(DEVICE_HEIGHT, dev);
        e.addWeatherForecast(a, new WeatherForecast(1, Instant.EPOCH, Instant.EPOCH, ra));
        e.addWeatherForecast(b, new WeatherForecast(2, Instant.EPOCH, Instant.EPOCH, rb));
        return e;
    }

    @Test
    public void learnsNightOffsetShelterAndWeights() {
        LocalForecast f = setup(new Random(2)).evaluate(NOW);

        var a = f.stations().get(0).scores();
        var b = f.stations().get(1).scores();
        assertTrue(a.get(Variable.TEMPERATURE).holdout());
        assertTrue(a.get(Variable.TEMPERATURE).weight() > b.get(Variable.TEMPERATURE).weight());
        assertEquals(1.0, a.get(Variable.TEMPERATURE).weight() + b.get(Variable.TEMPERATURE).weight(), 0.01);
        assertTrue(a.get(Variable.TEMPERATURE).rmseCorrected() < a.get(Variable.TEMPERATURE).rmseRaw());

        assertEquals(1, f.hours().size());
        LocalForecast.Hour h = f.hours().get(0);
        // published 5 °C at 100 m; device at 200 m and in a cold pocket at night
        double heightOnly = 5.0 + ForecastEvaluation.LAPSE_RATE * (100.0 - DEVICE_HEIGHT);
        assertTrue(h.local().get(Variable.TEMPERATURE) < heightOnly - 1.0, "night offset applied");
        // south wind is halved at the device
        assertEquals(5.0, h.local().get(Variable.WIND), 0.8);
        assertEquals(10.0, h.dwd().get(Variable.WIND), 0.01);
        assertEquals(180.0, h.local().get(Variable.WIND_DIRECTION), 0.5);
    }

    @Test
    public void withoutHistoryOnlyHeightIsCorrected() {
        DwdStation a = new DwdStation(1, "A", 0, 0, 100.0, 5_000);
        ForecastEvaluation e = new ForecastEvaluation(DEVICE_HEIGHT, Map.of());
        e.addWeatherForecast(a, new WeatherForecast(1, Instant.EPOCH, Instant.EPOCH,
                List.of(rec(NOW + HOUR, true, 5.0, 4.0, 90))));
        LocalForecast.Hour h = e.evaluate(NOW).hours().get(0);
        assertEquals(4.4, h.local().get(Variable.TEMPERATURE), 0.01);
        assertEquals(4.0, h.local().get(Variable.WIND), 0.01);
        // sea-level pressure becomes station pressure at 200 m
        assertEquals(991.0, h.local().get(Variable.PRESSURE), 1.5);
    }

    @Test
    public void terrainFromElevations() {
        double[] z = new double[21];
        java.util.Arrays.fill(z, 130.0);
        z[0] = 100; z[1] = 110; z[2] = 100; z[3] = 90; z[4] = 100;
        TerrainProfile t = TerrainService.fromElevations(z);
        assertEquals(100.0, t.elevation());
        assertEquals(TerrainProfile.Position.VALLEY, t.position());
        assertEquals(-30.0, t.tpi(), 0.01);
        assertEquals(180.0, t.aspect(), 0.5);   // falls to the south
        assertEquals(3.8, t.slope(), 0.1);
        assertEquals(21, TerrainService.samplePoints(50, 8).size());
    }

    @Test
    public void parsesBrightSkyJson() throws Exception {
        ObjectMapper m = new ObjectMapper();
        String sources = """
                {"sources":[
                 {"id":1,"dwd_station_id":null,"observation_type":"forecast","station_name":"X","lat":1,"lon":1,"height":5,"distance":100},
                 {"id":2,"dwd_station_id":"00399","observation_type":"forecast","station_name":"FC NAME","lat":1,"lon":1,"height":5,"distance":900},
                 {"id":3,"dwd_station_id":"00399","observation_type":"historical","station_name":"Name","lat":1.5,"lon":2.5,"height":42,"distance":950,
                  "last_record":"2026-12-13T23:00:00+00:00"},
                 {"id":4,"dwd_station_id":"05213","observation_type":"historical","station_name":"Old","lat":1,"lon":1,"height":5,"distance":200,
                  "last_record":"2023-05-03T06:00:00+00:00"}]}""";
        List<DwdStation> st = BrightSkyClient.parseStations(m.readTree(sources), Instant.parse("2026-12-14T12:00:00Z"));
        assertEquals(1, st.size());
        assertEquals(new DwdStation(399, "Name", 1.5, 2.5, 42, 950), st.get(0));

        String weather = """
                {"weather":[
                 {"timestamp":"2026-12-14T13:00:00+01:00","source_id":7,"temperature":7.5,"pressure_msl":1020.5,
                  "relative_humidity":null,"wind_speed":36.0,"wind_gust_speed":null,"wind_direction":220,"precipitation":0.1}],
                 "sources":[{"id":7,"observation_type":"forecast"}]}""";
        WeatherRecord r = BrightSkyClient.parseWeather(m.readTree(weather)).get(0);
        assertEquals(Instant.parse("2026-12-14T12:00:00Z").toEpochMilli(), r.time());
        assertTrue(r.forecast());
        assertEquals(10.0, r.windSpeed());
        assertNull(r.humidity());
    }
}
