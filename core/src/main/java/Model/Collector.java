package Model;

import jakarta.persistence.*;

import java.util.Date;

/** A collector (Pi + Thread receiver) that writes into the database; shown in the network map. */
@Entity
@Table(name = "Collectors")
public class Collector {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @Column(name = "Name", unique = true, nullable = false, length = 64)
    private String name;

    @Column(name = "Version", length = 32)
    private String version;

    // sensor firmware the receiver holds and offers (null = none yet)
    @Column(name = "SensorFirmware", length = 32)
    private String sensorFirmware;

    // set by an admin in the web app: run the firmware check now
    @Column(name = "FirmwareRequestedAt")
    private Date firmwareRequestedAt;

    // start of the last finished firmware check and its outcome
    @Column(name = "FirmwareCheckedAt")
    private Date firmwareCheckedAt;

    @Column(name = "FirmwareStatus", length = 160)
    private String firmwareStatus;

    @Column(name = "UartPort", length = 128)
    private String uartPort;

    @Column(name = "StartedAt")
    private Date startedAt;

    @Column(name = "LastSeen")
    private Date lastSeen;

    public Collector() {}

    public Collector(String name) {
        this.name = name;
    }

    public int getId() { return id; }
    public String getName() { return name; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getSensorFirmware() { return sensorFirmware; }
    public void setSensorFirmware(String sensorFirmware) { this.sensorFirmware = sensorFirmware; }
    public Date getFirmwareRequestedAt() { return firmwareRequestedAt; }
    public void setFirmwareRequestedAt(Date at) { this.firmwareRequestedAt = at; }
    public Date getFirmwareCheckedAt() { return firmwareCheckedAt; }
    public void setFirmwareCheckedAt(Date at) { this.firmwareCheckedAt = at; }
    public String getFirmwareStatus() { return firmwareStatus; }
    public void setFirmwareStatus(String status) { this.firmwareStatus = status; }

    /** An admin asked for a check that no finished check has covered yet. */
    public boolean firmwareCheckPending() {
        return firmwareRequestedAt != null
                && (firmwareCheckedAt == null || firmwareCheckedAt.before(firmwareRequestedAt));
    }
    public String getUartPort() { return uartPort; }
    public void setUartPort(String uartPort) { this.uartPort = uartPort; }
    public Date getStartedAt() { return startedAt; }
    public void setStartedAt(Date startedAt) { this.startedAt = startedAt; }
    public Date getLastSeen() { return lastSeen; }
    public void setLastSeen(Date lastSeen) { this.lastSeen = lastSeen; }
}
