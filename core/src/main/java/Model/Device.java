package Model;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Entity
@Table(name = "Devices")
// Only changed columns are written, so lastSeen updates never overwrite a renamed name
@org.hibernate.annotations.DynamicUpdate
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @Column(name = "Name", unique = true, nullable = false)
    private String name;

    // Unique id reported by the node ("src"); the name is assigned by the user
    @Column(name = "HardwareId", unique = true)
    private String hardwareId;

    @Column(name = "DeviceType")
    @Enumerated(EnumType.STRING)
    private DeviceType deviceType;

    @Column(name = "Location")
    private String location;

    // Exact position, set by an admin for the local forecast; never exposed to non-admins
    @Column(name = "LocationLat")
    private Double locationLat;

    @Column(name = "LocationLon")
    private Double locationLon;

    // Height (m) and terrain around the device, from the elevation model or set by hand
    @Column(name = "Elevation")
    private Double elevation;

    @Column(name = "TerrainSlope")
    private Double terrainSlope;

    @Column(name = "TerrainAspect")
    private Double terrainAspect;

    @Column(name = "TerrainTpi")
    private Double terrainTpi;

    @Column(name = "TerrainPosition", length = 16)
    private String terrainPosition;

    // Nearest DWD stations with measurements and forecast, nearest first

    @Column(name = "DWDStationId1")
    private Integer dwdStationId1;

    @Column(name = "DWDStationId2")
    private Integer dwdStationId2;

    @Column(name = "DWDStationId3")
    private Integer dwdStationId3;

    @Column(name = "Online")
    private boolean online;

    @Column(name = "LastSeen")
    private Date lastSeen;

    // Firmware version the device reported last (sensor updates)
    @Column(name = "Firmware", length = 32)
    private String firmware;

    // Collector that received the device's last report (network map)
    @Column(name = "CollectorId")
    private Integer collectorId;

    // Visible to everybody without login; nullable, so older collectors can still insert devices
    @Column(name = "PublicVisible")
    private Boolean publicVisible;

    @OneToMany(mappedBy = "device", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Sensor> sensors = new ArrayList<>();

    @OneToMany(mappedBy = "device", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Actuator> actuators = new ArrayList<>();

    @CreationTimestamp
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "CreatedAt")
    private Date createdAt;

    public enum DeviceType { SENSOR, ACTUATOR, GATEWAY }

    public Device() {}

    public Device(String name, DeviceType deviceType, String location) {
        this.name = name;
        this.deviceType = deviceType;
        this.location = location;
        this.online = false;
    }

    public int getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getHardwareId() { return hardwareId; }
    public void setHardwareId(String hardwareId) { this.hardwareId = hardwareId; }
    public DeviceType getDeviceType() { return deviceType; }
    public void setDeviceType(DeviceType deviceType) { this.deviceType = deviceType; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public boolean isOnline() { return online; }
    public void setOnline(boolean online) { this.online = online; }
    public Date getLastSeen() { return lastSeen; }
    public void setLastSeen(Date lastSeen) { this.lastSeen = lastSeen; }
    public String getFirmware() { return firmware; }
    public void setFirmware(String firmware) { this.firmware = firmware; }
    public Integer getCollectorId() { return collectorId; }
    public void setCollectorId(Integer collectorId) { this.collectorId = collectorId; }
    public boolean isPublicVisible() { return Boolean.TRUE.equals(publicVisible); }
    public void setPublicVisible(boolean publicVisible) { this.publicVisible = publicVisible; }
    public Double getLocationLat() { return locationLat; }
    public Double getLocationLon() { return locationLon; }
    public void setLocation(Double lat, Double lon) { this.locationLat = lat; this.locationLon = lon; }
    public Double getElevation() { return elevation; }
    public void setElevation(Double elevation) { this.elevation = elevation; }
    public Double getTerrainSlope() { return terrainSlope; }
    public Double getTerrainAspect() { return terrainAspect; }
    public Double getTerrainTpi() { return terrainTpi; }
    public String getTerrainPosition() { return terrainPosition; }
    public void setTerrain(Double slope, Double aspect, Double tpi, String position) {
        this.terrainSlope = slope;
        this.terrainAspect = aspect;
        this.terrainTpi = tpi;
        this.terrainPosition = position;
    }

    /** Up to three DWD station ids, nearest first. */
    public List<Integer> getDwdStationIds() {
        List<Integer> ids = new ArrayList<>();
        for (Integer id : new Integer[]{dwdStationId1, dwdStationId2, dwdStationId3}) if (id != null) ids.add(id);
        return ids;
    }

    public void setDwdStationIds(List<Integer> ids) {
        this.dwdStationId1 = ids.size() > 0 ? ids.get(0) : null;
        this.dwdStationId2 = ids.size() > 1 ? ids.get(1) : null;
        this.dwdStationId3 = ids.size() > 2 ? ids.get(2) : null;
    }
    public List<Sensor> getSensors() { return sensors; }
    public List<Actuator> getActuators() { return actuators; }
    public Date getCreatedAt() { return createdAt; }

    public void addSensor(Sensor sensor) {
        sensors.add(sensor);
        sensor.setDevice(this);
    }

    public void addActuator(Actuator actuator) {
        actuators.add(actuator);
        actuator.setDevice(this);
    }
}
