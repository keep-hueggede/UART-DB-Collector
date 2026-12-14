package WebServer.Handlers;

import WebServer.ForecastService;
import WebServer.Http.Handler;
import WebServer.Http.HttpCall;

import java.io.IOException;

/**
 * GET /api/devices/{id}/forecast - DWD forecast of the nearest stations,
 * corrected to the device by comparing its measurements with theirs.
 */
public class ForecastHandler implements Handler {

    private final ForecastService forecasts;

    public ForecastHandler(ForecastService forecasts) {
        this.forecasts = forecasts;
    }

    @Override
    public void handle(HttpCall call) throws IOException {
        Integer id = call.pathId();
        if (id == null) {
            call.error(404, "not found");
            return;
        }
        ForecastService.Result r;
        try {
            r = forecasts.forecast(call.viewer(), id);
        } catch (RuntimeException e) {
            System.err.println("Forecast: " + e.getMessage());
            call.error(502, "weather service unavailable");
            return;
        }
        switch (r.status()) {
            case NOT_FOUND -> call.error(404, "device not found");
            case NO_LOCATION -> call.error(409, "device has no location");
            case NO_STATIONS -> call.error(409, "no DWD station nearby");
            default -> call.json(200, r.body());
        }
    }
}
