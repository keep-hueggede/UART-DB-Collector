package ForecastCollector;

import java.util.List;
import java.util.Map;

/**
 * Result of a {@link ForecastEvaluation}: how well each DWD station matches the
 * device, and the hourly forecast corrected to the device location.
 */
public record LocalForecast(long generatedAt, double elevation, List<StationScore> stations, List<Hour> hours) {

    /**
     * Fit of one station for one variable over the training period.
     * correction: offset (°C, hPa, %) or factor (wind, rain), see kind.
     * rmseRaw / rmseCorrected: error against the device before / after the
     * correction, measured on the newest quarter of the data (holdout) when
     * there is enough of it, otherwise in-sample.
     */
    public record VariableScore(int pairs, String kind, double correction, Double rmseRaw, Double rmseCorrected,
                                boolean holdout, double weight) {}

    public record StationScore(DwdStation station, Map<Variable, VariableScore> scores) {}

    /** local: corrected forecast for the device; dwd: the stations' forecast as published (same weights). */
    public record Hour(long time, Map<Variable, Double> local, Map<Variable, Double> dwd) {}
}
