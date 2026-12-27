package WebServer.Handlers;

import Repository.Repositories;
import WebServer.Http.Handler;
import WebServer.Http.HttpCall;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** PUT /api/devices/{id}/public {"public": true|false} (admin) - shows a device to everybody without login. */
public class PublicDeviceHandler implements Handler {

    private final Repositories repos;

    public PublicDeviceHandler(Repositories repos) {
        this.repos = repos;
    }

    @Override
    public void handle(HttpCall call) throws IOException {
        Integer id = call.pathId();
        if (id == null) {
            call.error(404, "not found");
            return;
        }
        if (!HandlerSupport.requireJson(call)) return;
        JsonNode body = call.jsonBody();
        JsonNode flag = body == null ? null : body.get("public");
        if (flag == null || !flag.isBoolean()) {
            call.error(400, "missing field: public");
            return;
        }
        if (!repos.devices().setPublic(id, flag.asBoolean())) {
            call.error(404, "device not found");
            return;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("public", flag.asBoolean());
        call.json(200, out);
    }
}
