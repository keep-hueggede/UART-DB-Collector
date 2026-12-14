package ForecastCollector;

import Model.Sensor.SensorType;

/** Weather quantities that both our sensors and the DWD stations provide. */
public enum Variable {
    TEMPERATURE, PRESSURE, HUMIDITY, WIND, WIND_GUST, WIND_DIRECTION, RAIN;

    /** The variable a sensor type measures, or null if the DWD has no counterpart. */
    public static Variable of(SensorType type) {
        if (type == null) return null;
        return switch (type) {
            case TEMPERATURE -> TEMPERATURE;
            case PRESSURE -> PRESSURE;
            case HUMIDITY -> HUMIDITY;
            case WIND -> WIND;
            case WIND_GUST -> WIND_GUST;
            case WIND_DIRECTION -> WIND_DIRECTION;
            case RAIN -> RAIN;
            default -> null;
        };
    }
}
