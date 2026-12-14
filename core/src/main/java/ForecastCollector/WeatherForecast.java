package ForecastCollector;

import java.time.Instant;
import java.util.List;

/** Hourly Bright Sky data of one DWD station: measured values and/or the MOSMIX forecast. */
public class WeatherForecast {
    protected int dwdStationID;
    protected Instant dateFrom;
    protected Instant dateTo;
    protected List<WeatherRecord> records;

    public WeatherForecast(int _dwdStationID, Instant from, Instant to, List<WeatherRecord> records) {
        this.dwdStationID = _dwdStationID;
        this.dateFrom = from;
        this.dateTo = to;
        this.records = List.copyOf(records);
    }

    public List<WeatherRecord> getRecords() {
        return this.records;
    }

    public List<WeatherRecord> getObservations() {
        return this.records.stream().filter(r -> !r.forecast()).toList();
    }

    public List<WeatherRecord> getForecast() {
        return this.records.stream().filter(WeatherRecord::forecast).toList();
    }

    public int getDwdStationId() {
        return this.dwdStationID;
    }

    public Instant getDateFrom() {
        return this.dateFrom;
    }

    public Instant getDateTo() {
        return this.dateTo;
    }
}
