package ForecastCollector;

import java.time.Instant;
import java.util.List;

public interface IForecastCollector {
    /** Forecast of a DWD station for the coming days. */
    WeatherForecast fetchForecastData(int stationID);

    /** Measured values (past) and forecast (future) of a DWD station in [from, to]. */
    WeatherForecast fetch(int stationID, Instant from, Instant to);

    /** DWD stations within maxDistance metres that have both measurements and a forecast, nearest first. */
    List<DwdStation> nearbyStations(double lat, double lon, int maxDistance);
}
