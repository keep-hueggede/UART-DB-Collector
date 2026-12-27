package Repository;

import Model.Sensor;
import Model.Setting;
import ORMUtil.ORMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Sensors of the devices a user has linked. */
public class SensorRepository {

    private final ORMapper mapper;

    public SensorRepository(ORMapper mapper) {
        this.mapper = mapper;
    }

    /** All sensors the viewer may see (admin: all). */
    public List<Map<String, Object>> listVisible(Viewer viewer) {
        return mapper.readInSession(session -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Sensor s : Ownership.visibleSensors(session, viewer)) {
                out.add(Ownership.sensorMap(s));
            }
            return out;
        });
    }

    /** Stores the display correction; false when the viewer may not see the sensor. */
    public boolean setCalibration(Viewer viewer, int sensorId, double factor, double offset) {
        return mapper.writeInSession(session -> {
            if (!Ownership.ownsSensor(session, viewer, sensorId)) return false;
            Sensor s = session.get(Sensor.class, sensorId);
            if (s == null) return false;
            s.setCalibration(factor, offset);
            return true;
        });
    }

    /** Sensor with its total number of measurements (admin view), or null when unknown. */
    public Map<String, Object> deletionPreview(int sensorId) {
        return mapper.readInSession(session -> {
            Sensor s = session.get(Sensor.class, sensorId);
            if (s == null) return null;
            Map<String, Object> out = Ownership.sensorMap(s);
            out.put("measurementCount", session.createQuery(
                    "SELECT COUNT(m) FROM Measurement m WHERE m.sensor.id = :id", Long.class)
                    .setParameter("id", sensorId).getSingleResult());
            return out;
        });
    }

    /**
     * Deletes the sensor with all its measurements; returns the number of deleted
     * measurements, or -1 when the sensor does not exist. If the device keeps sending
     * this value, the collector creates the sensor again.
     */
    public long deleteWithData(int sensorId) {
        return mapper.writeInSession(session -> {
            Sensor s = session.get(Sensor.class, sensorId);
            if (s == null) return -1L;
            long deleted = session.createMutationQuery("DELETE FROM Measurement m WHERE m.sensor.id = :id")
                    .setParameter("id", sensorId).executeUpdate();
            // battery notice marker of BatteryWatcher
            Setting notice = session.get(Setting.class, "battery.notified." + sensorId);
            if (notice != null) session.remove(notice);
            s.getMeasurements().clear();
            if (s.getDevice() != null) s.getDevice().getSensors().remove(s);
            session.remove(s);
            return deleted;
        });
    }

    /** One sensor, or null when it does not exist / the viewer may not see it. */
    public Map<String, Object> findVisible(Viewer viewer, int sensorId) {
        return mapper.readInSession(session -> {
            if (!Ownership.seesSensor(session, viewer, sensorId)) return null;
            Sensor s = session.get(Sensor.class, sensorId);
            return s == null ? null : Ownership.sensorMap(s);
        });
    }
}
