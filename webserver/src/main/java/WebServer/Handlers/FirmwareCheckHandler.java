package WebServer.Handlers;

import Repository.Repositories;
import WebServer.Http.Handler;
import WebServer.Http.HttpCall;

import java.io.IOException;
import java.util.Date;
import java.util.Map;

/**
 * POST /api/admin/collectors/{id}/firmware (admin) - the collector checks for new
 * sensor firmware with the next incoming report instead of waiting for its schedule.
 */
public class FirmwareCheckHandler implements Handler {

    private final Repositories repos;

    public FirmwareCheckHandler(Repositories repos) {
        this.repos = repos;
    }

    @Override
    public void handle(HttpCall call) throws IOException {
        if (!HandlerSupport.requireJson(call)) return;
        Integer id = call.pathId();
        Date now = new Date();
        if (id == null || !repos.network().requestFirmwareCheck(id, now)) {
            call.error(404, "not found");
            return;
        }
        call.json(202, Map.of("requestedAt", now.getTime()));
    }
}
