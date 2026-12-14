package ForecastCollector;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Date;

public class WeatherForecast {
    protected int dwdStationID;
    protected LocalDate dateFrom;
    protected  LocalDate dateTo;

    protected final String apiUrlBase = "https://api.brightsky.dev/weather?dwd_station_id=";
    protected String forecast;

    public WeatherForecast(int _dwdStationID, LocalDate from, LocalDate to){
        this.dwdStationID = _dwdStationID;
        this.dateFrom = from;
        this.dateTo = to;

        try {
            this.forecast = this.fetchData();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    protected String fetchData() throws Exception {
        try {
//            HttpClient client = HttpClient.newHttpClient();
//
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(this.apiUrlBase + String.format("%05d",this.dwdStationID) + "&date=" + this.dateFrom + "&last_date=" + this.dateTo))
                    .GET()
                    .build();

//            HttpResponse<String> res = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
            return HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString()).body();

        }catch (Exception ex){
            throw new Exception("Failed to fetch data from this.apiUrlBase + this.dwdStationID", ex);
        }
    }

    public String getForecast () {
        return this.forecast;
    }

    public Integer getDwdStationId(){
        return this.dwdStationID;
    }

    public LocalDate getDateFrom(){
        return this.dateFrom;
    }

    public LocalDate getDateTo(){
        return  this.dateTo;
    }
}
