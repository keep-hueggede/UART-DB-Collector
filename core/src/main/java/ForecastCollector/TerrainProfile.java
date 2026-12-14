package ForecastCollector;

/**
 * Terrain around a device from a digital elevation model.
 * slope in degrees, aspect = compass direction the slope faces (null when flat),
 * tpi = height above (+) or below (-) the mean terrain within 1 km.
 */
public record TerrainProfile(double elevation, double slope, Double aspect, double tpi, Position position) {

    /** Rough landform: valleys collect cold air at night, ridges are windier. */
    public enum Position { VALLEY, FLAT, SLOPE, RIDGE }

    static final double TPI_THRESHOLD_M = 10.0;
    static final double SLOPE_THRESHOLD_DEG = 5.0;

    static Position classify(double slope, double tpi) {
        if (tpi <= -TPI_THRESHOLD_M) return Position.VALLEY;
        if (tpi >= TPI_THRESHOLD_M) return Position.RIDGE;
        return slope >= SLOPE_THRESHOLD_DEG ? Position.SLOPE : Position.FLAT;
    }
}
