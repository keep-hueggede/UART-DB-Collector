package ForecastCollector;

/**
 * One hour of a DWD station from Bright Sky, in the units of our sensors
 * (°C, hPa, %, m/s, °, mm). Values are null when the station lacks them.
 * forecast = true for MOSMIX values, false for measured ones.
 */
public record WeatherRecord(long time, boolean forecast, Double temperature, Double pressureMsl,
                            Double humidity, Double windSpeed, Double windGust, Double windDirection,
                            Double precipitation) {

    public Double value(Variable v) {
        return switch (v) {
            case TEMPERATURE -> temperature;
            case PRESSURE -> pressureMsl;
            case HUMIDITY -> humidity;
            case WIND -> windSpeed;
            case WIND_GUST -> windGust;
            case WIND_DIRECTION -> windDirection;
            case RAIN -> precipitation;
        };
    }
}
