import Model.Device;
import Model.Measurement;
import Model.Sensor;
import Model.UserAccount;
import ORMUtil.DatabaseSetup;
import ORMUtil.ORMapper;
import Repository.DeviceRepository;
import Repository.Repositories;
import Repository.UserRepository;
import Repository.Viewer;
import org.junit.jupiter.api.*;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Roles, device assignment and admin/user visibility on the repository level. */
public class Test_Repositories {

    private ORMapper mapper;
    private Repositories repos;
    private UserRepository users;
    private DeviceRepository devices;
    private int admin;
    private int user;
    private int d1;
    private int d2;

    @BeforeEach
    public void setUp() {
        mapper = new ORMapper("localhost", 3306, "repotest", "sa", "", "h2", DatabaseSetup.ENTITIES);
        mapper.connect();
        for (String e : List.of("UserDevice", "Measurement", "Sensor", "Device", "UserAccount", "Setting")) {
            mapper.executeHQL("DELETE FROM " + e);
        }
        repos = Repositories.of(mapper);
        users = repos.users();
        devices = repos.devices();

        admin = users.loginOrCreate("sub-admin", "admin@test.example", "Admin", "").getId();
        assertTrue(users.claimFirstAdmin(admin));
        user = users.loginOrCreate("sub-user", "user@test.example", "User", "").getId();

        Device a = new Device("dev1", Device.DeviceType.SENSOR, "");
        Device b = new Device("dev2", Device.DeviceType.SENSOR, "");
        mapper.persist(a);
        mapper.persist(b);
        mapper.persist(new Sensor(a, Sensor.SensorType.TEMPERATURE, "t"));
        mapper.persist(new Sensor(b, Sensor.SensorType.HUMIDITY, "h"));
        d1 = a.getId();
        d2 = b.getId();
        mapper.clear();
    }

    @AfterEach
    public void tearDown() {
        mapper.disconnect();
    }

    @Test
    public void loginRefreshesProfileWithoutChangingRole() {
        UserAccount again = users.loginOrCreate("sub-admin", "new@test.example", "Renamed", "pic");
        assertEquals(admin, again.getId());
        assertEquals("new@test.example", again.getEmail());
        assertTrue(users.isAdmin(admin));
        assertNotNull(again.getLastLoginAt());
    }

    @Test
    public void lastAdminCannotBeDemoted() {
        assertEquals(UserRepository.RoleResult.LAST_ADMIN, users.setRole(admin, UserAccount.Role.USER));
        assertEquals(UserRepository.RoleResult.OK, users.setRole(user, UserAccount.Role.ADMIN));
        assertEquals(2, users.adminCount());
        // with a second admin the first may step down
        assertEquals(UserRepository.RoleResult.OK, users.setRole(admin, UserAccount.Role.USER));
        assertFalse(users.isAdmin(admin));
        assertEquals(UserRepository.RoleResult.NOT_FOUND, users.setRole(999999, UserAccount.Role.ADMIN));
        assertFalse(users.isAdmin(999999));
    }

    @Test
    public void assignmentControlsVisibility() {
        Viewer asUser = new Viewer(user, false);
        Viewer asAdmin = new Viewer(admin, true);
        assertEquals(2, devices.listVisible(asAdmin).size());
        assertEquals(0, devices.listVisible(asUser).size());
        assertEquals(0, devices.countAssigned(user));

        assertEquals(DeviceRepository.AssignResult.OK, devices.assign(user, d1));
        assertEquals(DeviceRepository.AssignResult.OK, devices.assign(user, d1));
        assertEquals(1, devices.countAssigned(user));
        assertEquals(1, devices.listVisible(asUser).size());
        assertEquals(1, repos.sensors().listVisible(asUser).size());
        assertEquals(2, repos.sensors().listVisible(asAdmin).size());

        Map<String, Object> listed = users.listAll().stream()
                .filter(u -> u.get("id").equals(user)).findFirst().orElseThrow();
        assertEquals(List.of(d1), listed.get("deviceIds"));

        assertTrue(devices.unassign(user, d1));
        assertFalse(devices.unassign(user, d1));
        assertEquals(0, devices.listVisible(asUser).size());
    }

    @Test
    public void publicDevicesAreVisibleToEverybodyWithoutPrivateDetails() {
        Viewer asUser = new Viewer(user, false);
        assertEquals(0, devices.listVisible(Viewer.GUEST).size());
        assertFalse(devices.setPublic(999999, true));
        assertTrue(devices.setPublic(d1, true));

        for (Viewer v : List.of(Viewer.GUEST, asUser)) {
            List<Map<String, Object>> list = devices.listVisible(v);
            assertEquals(1, list.size());
            assertEquals("dev1", list.get(0).get("name"));
            assertEquals(1, list.get(0).get("sensorCount"));
            for (String key : List.of("hardwareId", "firmware", "location", "lat", "lon", "elevation")) {
                assertFalse(list.get(0).containsKey(key), key);
            }
            assertEquals(1, repos.sensors().listVisible(v).size());
            assertEquals(1, repos.measurements().latest(v).size());
        }
        // seeing is not owning: no changes, and no approval by accident
        assertEquals(DeviceRepository.RenameResult.NOT_FOUND, devices.rename(asUser, d1, "x"));
        assertEquals(0, devices.countAssigned(user));

        // an assigned device is listed once, with its details
        devices.assign(user, d1);
        assertEquals(1, devices.listVisible(asUser).size());
        assertTrue(devices.listVisible(asUser).get(0).containsKey("hardwareId"));
        assertEquals(true, devices.listVisible(new Viewer(admin, true)).get(0).get("public"));

        assertTrue(devices.setPublic(d1, false));
        assertEquals(0, devices.listVisible(Viewer.GUEST).size());
        assertEquals(1, devices.listVisible(asUser).size());
    }

    @Test
    public void publicSeriesOnlyCoversTheLastMonth() {
        int sensor = (Integer) repos.sensors().listVisible(new Viewer(admin, true)).stream()
                .filter(s -> s.get("deviceId").equals(d1)).findFirst().orElseThrow().get("id");
        long now = System.currentTimeMillis();
        Sensor s = mapper.get(Sensor.class, sensor);
        mapper.persist(new Measurement(s, 1.0, new Date(now - 60L * 24 * 3600 * 1000)));
        mapper.persist(new Measurement(s, 2.0, new Date(now - 3600 * 1000)));
        mapper.clear();

        assertNull(repos.measurements().series(Viewer.GUEST, sensor, null, null, 100));
        devices.setPublic(d1, true);
        assertEquals(1, points(repos.measurements().series(Viewer.GUEST, sensor, null, null, 100)));
        assertEquals(1, points(repos.measurements().series(Viewer.GUEST, sensor, 0L, null, 100)));
        assertEquals(2, points(repos.measurements().series(new Viewer(admin, true), sensor, null, null, 100)));
    }

    private static int points(Map<String, Object> series) {
        return ((List<?>) series.get("points")).size();
    }

    @Test
    public void assignRejectsUnknownIds() {
        assertEquals(DeviceRepository.AssignResult.USER_NOT_FOUND, devices.assign(999999, d1));
        assertEquals(DeviceRepository.AssignResult.DEVICE_NOT_FOUND, devices.assign(user, 999999));
        assertEquals(2, devices.count());
    }

    @Test
    public void renameScopedByViewer() {
        assertEquals(DeviceRepository.RenameResult.NOT_FOUND, devices.rename(new Viewer(user, false), d2, "x"));
        assertEquals(DeviceRepository.RenameResult.OK, devices.rename(new Viewer(admin, true), d2, "x"));
        assertEquals(DeviceRepository.RenameResult.NAME_TAKEN, devices.rename(new Viewer(admin, true), d1, "x"));
    }

    @Test
    public void firmwareCheckRequestShowsAsPending() {
        mapper.executeHQL("DELETE FROM Collector");
        Model.Collector c = new Model.Collector("pi-test");
        mapper.persist(c);
        int id = c.getId();
        mapper.clear();

        assertFalse(repos.network().requestFirmwareCheck(id + 1000, new java.util.Date()));
        assertTrue(repos.network().requestFirmwareCheck(id, new java.util.Date()));

        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> collectors =
                (List<java.util.Map<String, Object>>) repos.network().map(System.currentTimeMillis()).get("collectors");
        assertEquals(Boolean.TRUE, collectors.get(0).get("firmwarePending"));
        assertNotNull(collectors.get(0).get("firmwareRequestedAt"));
    }

    @Test
    public void deletingASensorRemovesItsMeasurementsOnly() {
        Device d = mapper.readInSession(se -> se.get(Device.class, d1));
        Sensor keep = new Sensor(d, Sensor.SensorType.HUMIDITY, "keep");
        mapper.persist(keep);
        mapper.clear();
        int temp = repos.sensors().listVisible(new Viewer(admin, true)).stream()
                .filter(m -> "t".equals(m.get("name"))).map(m -> (Integer) m.get("id")).findFirst().orElseThrow();
        mapper.writeInSession(se -> {
            Sensor t = se.get(Sensor.class, temp);
            Sensor k = se.get(Sensor.class, keep.getId());
            for (int i = 0; i < 3; i++) se.persist(new Model.Measurement(t, 20.0 + i, new java.util.Date()));
            se.persist(new Model.Measurement(k, 50.0, new java.util.Date()));
            se.persist(new Model.Setting("battery.notified." + temp, "1"));
            return null;
        });

        assertEquals(3L, repos.sensors().deletionPreview(temp).get("measurementCount"));
        assertEquals(3L, repos.sensors().deleteWithData(temp));
        assertNull(repos.sensors().deletionPreview(temp));
        assertEquals(-1L, repos.sensors().deleteWithData(temp));
        assertNull(mapper.readInSession(se -> se.get(Model.Setting.class, "battery.notified." + temp)));
        assertEquals(1L, repos.sensors().deletionPreview(keep.getId()).get("measurementCount"));
    }

    @Test
    public void deletingADeviceRemovesEverythingOfItOnly() {
        assertEquals(DeviceRepository.AssignResult.OK, devices.assign(user, d1));
        mapper.writeInSession(se -> {
            Device d = se.get(Device.class, d1);
            Sensor t = d.getSensors().get(0);
            for (int i = 0; i < 2; i++) se.persist(new Model.Measurement(t, 20.0 + i, new java.util.Date()));
            se.persist(new Model.Setting("battery.notified." + t.getId(), "1"));
            Sensor h = se.get(Device.class, d2).getSensors().get(0);
            se.persist(new Model.Measurement(h, 50.0, new java.util.Date()));
            return null;
        });

        Map<String, Object> preview = devices.deletionPreview(d1);
        assertEquals(1, preview.get("sensorCount"));
        assertEquals(2L, preview.get("measurementCount"));
        assertEquals(2L, devices.deleteWithData(d1));
        assertNull(devices.deletionPreview(d1));
        assertEquals(-1L, devices.deleteWithData(d1));
        assertEquals(0L, devices.countAssigned(user));
        assertEquals(1L, devices.count());
        assertEquals(1L, devices.deletionPreview(d2).get("measurementCount"));
        assertEquals(0L, (long) mapper.readInSession(se -> se.createQuery(
                "SELECT COUNT(s) FROM Setting s", Long.class).getSingleResult()));
    }
}
