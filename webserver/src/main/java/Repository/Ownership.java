package Repository;

import Model.Device;
import Model.Sensor;
import org.hibernate.Session;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Queries and mappings shared by the repositories. Admins see every device;
 * a user sees devices an admin assigned to them (UserDevice relation) and
 * public ones. "owns" = assigned or admin: full details; "sees" also covers
 * public devices, whose private details are left out.
 */
final class Ownership {

    private Ownership() {}

    static final String OWNS_SENSOR =
            "SELECT COUNT(ud) FROM UserDevice ud WHERE ud.user.id = :uid "
                    + "AND ud.device.id = (SELECT s.device.id FROM Sensor s WHERE s.id = :sid)";

    static final String OWNS_DEVICE =
            "SELECT COUNT(ud) FROM UserDevice ud WHERE ud.user.id = :uid AND ud.device.id = :did";

    static final String SEES_DEVICE =
            "(d.publicVisible = TRUE OR EXISTS (SELECT ud.id FROM UserDevice ud "
                    + "WHERE ud.user.id = :uid AND ud.device = d))";

    static boolean seesSensor(Session session, Viewer viewer, int sensorId) {
        Sensor s = session.get(Sensor.class, sensorId);
        return s != null && (s.getDevice().isPublicVisible() || ownsSensor(session, viewer, sensorId));
    }

    static boolean seesDevice(Session session, Viewer viewer, int deviceId) {
        Device d = session.get(Device.class, deviceId);
        return d != null && (d.isPublicVisible() || ownsDevice(session, viewer, deviceId));
    }

    static boolean ownsSensor(Session session, Viewer viewer, int sensorId) {
        if (viewer.admin()) return true;
        return session.createQuery(OWNS_SENSOR, Long.class)
                .setParameter("uid", viewer.userId())
                .setParameter("sid", sensorId)
                .getSingleResult() > 0L;
    }

    static boolean ownsDevice(Session session, Viewer viewer, int deviceId) {
        return viewer.admin() || isAssigned(session, viewer.userId(), deviceId);
    }

    /** The actual UserDevice relation, regardless of role. */
    static boolean isAssigned(Session session, int userId, int deviceId) {
        return session.createQuery(OWNS_DEVICE, Long.class)
                .setParameter("uid", userId)
                .setParameter("did", deviceId)
                .getSingleResult() > 0L;
    }

    static List<Sensor> visibleSensors(Session session, Viewer viewer) {
        if (viewer.admin()) {
            return session.createQuery("SELECT s FROM Sensor s JOIN FETCH s.device d ORDER BY d.name, s.sensorType",
                    Sensor.class).getResultList();
        }
        return session.createQuery(
                        "SELECT s FROM Sensor s JOIN FETCH s.device d WHERE " + SEES_DEVICE
                                + " ORDER BY d.name, s.sensorType",
                        Sensor.class)
                .setParameter("uid", viewer.userId())
                .getResultList();
    }

    static Map<String, Object> sensorMap(Sensor s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("sensorType", s.getSensorType() == null ? null : s.getSensorType().name());
        m.put("name", s.getName());
        m.put("unit", s.getUnit());
        m.put("deviceId", s.getDevice().getId());
        m.put("deviceName", s.getDevice().getName());
        Map<String, Object> cal = new LinkedHashMap<>();
        cal.put("factor", s.getCalibrationFactor());
        cal.put("offset", s.getCalibrationOffset());
        m.put("calibration", cal);
        return m;
    }

    /** Value as displayed: raw * factor + offset (raw stays untouched in the database). */
    static Double corrected(Sensor s, Double raw) {
        return raw == null ? null : raw * s.getCalibrationFactor() + s.getCalibrationOffset();
    }

    static Long toMillis(Date date) {
        return date == null ? null : date.getTime();
    }
}
