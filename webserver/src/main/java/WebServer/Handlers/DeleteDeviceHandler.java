package WebServer.Handlers;

import Repository.Repositories;
import WebServer.Http.Handler;
import WebServer.Http.HttpCall;

import java.io.IOException;
import java.util.Map;

/**
 * GET /api/admin/devices/{id} (admin) - the device with its number of sensors and measurements.
 * DELETE on the same path removes the device with its sensors, measurements and user links; it needs
 * application/json like every other write (CSRF).
 */
public class DeleteDeviceHandler implements Handler {

    private final Repositories repos;

    public DeleteDeviceHandler(Repositories repos) {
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
            Map<String, Object> preview = repos.devices().deletionPreview(id);
            if (preview == null) call.error(404, "not found");
            else call.json(200, preview);
            return;
        }
        if (!HandlerSupport.requireJson(call)) return;
        long deleted = repos.devices().deleteWithData(id);
        if (deleted < 0) {
            call.error(404, "not found");
            return;
        }
        call.json(200, Map.of("id", id, "deletedMeasurements", deleted));
    }
}
