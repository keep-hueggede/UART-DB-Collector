import ForecastCollector.WeatherForecast;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

public class Test_WeatherForecast {

    @Test
    public void Test_Constructor(){
        int stationId = 399;
        LocalDate today = LocalDate.now();
        LocalDate tomorrow = LocalDate.now().plusDays(1);

        WeatherForecast w = new WeatherForecast(stationId, today, tomorrow);
        assertEquals(stationId, w.getDwdStationId());
        assertEquals(today, w.getDateFrom());
        assertEquals(tomorrow, w.getDateTo());

        String res = w.getForecast();
        assertNotNull(w.getForecast());
        assertTrue(res.contains("weather"));
        assertTrue(res.contains("timestamp"));
        assertTrue(res.contains("temperature"));
        assertTrue(res.contains("wind_direction"));
        assertTrue(res.contains("wind_speed"));

        //test if result is valid json
        ObjectMapper objectMapper = new ObjectMapper();
        assertDoesNotThrow(()-> objectMapper.readTree(res));
    }
}
