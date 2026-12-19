package WebServer.Handlers;

import Repository.Repositories;
import WebServer.Http.Handler;
import WebServer.Http.HttpCall;

import java.io.IOException;
import java.util.Map;

/**
 * GET /api/admin/sensors/{id} (admin) - the sensor with its total number of measurements.
 * DELETE on the same path removes the sensor with all its measurements; it needs
 * application/json like every other write (CSRF).
 */
public class DeleteSensorHandler implements Handler {

    private final Repositories repos;

    public DeleteSensorHandler(Repositories repos) {
        this.repos = repos;
    }

    @Override
    public void handle(HttpCall call) throws IOException {
        Integer id = call.pathId();
        if (id == null) {
            call.error(404, "not found");
            return;
        }
        if (!"DELETE".equals(call.method())) {
            Map<String, Object> preview = repos.sensors().deletionPreview(id);
            if (preview == null) call.error(404, "not found");
            else call.json(200, preview);
            return;
        }
        if (!HandlerSupport.requireJson(call)) return;
        long deleted = repos.sensors().deleteWithData(id);
        if (deleted < 0) {
            call.error(404, "not found");
            return;
        }
        call.json(200, Map.of("id", id, "deletedMeasurements", deleted));
    }
}
