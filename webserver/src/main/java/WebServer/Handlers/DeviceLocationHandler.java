package WebServer.Handlers;

import WebServer.ForecastService;
import WebServer.Http.Handler;
import WebServer.Http.HttpCall;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.Map;

/**
 * PUT /api/devices/{id}/location {"lat": .., "lon": .., "elevation": ..?} (admin)
 * - stores the position, looks up terrain and the nearest DWD stations.
 * {"lat": null, "lon": null} removes the location.
 */
public class DeviceLocationHandler implements Handler {

    private final ForecastService forecasts;

    public DeviceLocationHandler(ForecastService forecasts) {
        this.forecasts = forecasts;
    }

    @Override
    public void handle(HttpCall call) throws IOException {
        Integer id = call.pathId();
        if (id == null) {
            call.error(404, "not found");
            return;
        }
        String ctype = call.header("Content-Type");
        if (ctype == null || !ctype.toLowerCase().startsWith("application/json")) {
            call.error(415, "content type must be application/json");
            return;
        }
        JsonNode body = call.jsonBody();
        if (body == null) {
            call.error(400, "missing body");
            return;
        }
        Double lat = number(body, "lat"), lon = number(body, "lon"), elevation = number(body, "elevation");
        if ((lat == null) != (lon == null)
                || (lat != null && (lat < -90 || lat > 90 || lon < -180 || lon > 180))
                || (elevation != null && (elevation < -500 || elevation > 9000))) {
            call.error(400, "lat/lon/elevation out of range");
            return;
        }
        Map<String, Object> out;
        try {
            out = forecasts.setLocation(id, lat, lon, lat == null ? null : elevation);
        } catch (RuntimeException e) {
            System.err.println("Forecast: station lookup failed: " + e.getMessage());
            call.error(502, "weather service unavailable");
            return;
        }
        if (out == null) {
            call.error(404, "device not found");
            return;
        }
        call.json(200, out);
    }

    private static Double number(JsonNode body, String field) {
        JsonNode n = body.get(field);
        if (n == null || n.isNull()) return null;
        if (!n.isNumber() || !Double.isFinite(n.asDouble())) throw new IllegalArgumentException(field);
        return n.asDouble();
    }
}
