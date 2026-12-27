# UML

Klassendiagramme des gesamten Projekts: gemeinsame Bibliothek `core` und die
beiden lauffaehigen Module `collector` (Raspberry Pi) und `webserver`. Die
Diagramme sind Mermaid und werden von GitHub und der IntelliJ-Markdown-Vorschau
direkt gerendert.

Abschnitt 2 zeigt alle Klassen ohne Attribute auf einen Blick, die folgenden
Abschnitte die Details je Modul. Bewusst weggelassen: Getter/Setter der
Entities und private Hilfsmethoden.

## 1. Module und Verteilung

```mermaid
flowchart LR
    subgraph Funk["Sensorknoten"]
        BME["ESP32 BME280<br/>Thread"]
        H2["ESP32-H2<br/>Regen + CC1101 Wind"]
    end
    subgraph Pi["Raspberry Pi"]
        C6["ESP32-C6<br/>ThreadReceiver"] -- "UART<br/>JSON-Zeilen" --> COL["uart-db-collector.jar<br/>(collector + core)"]
        COL -. "DB nicht erreichbar" .-> SPOOL[("spool/pending.log")]
    end
    subgraph Server["Webserver (Internet)"]
        APACHE["Apache<br/>HTTPS Reverse-Proxy"] --> WEB["uart-db-webserver.jar<br/>(webserver + core)"]
        WEB --> DB[("MariaDB<br/>127.0.0.1:3306")]
    end
    BME -- "Thread" --> C6
    H2 -- "Thread" --> C6
    COL -- "SSH-Tunnel" --> DB
    COL -. "Firmware-Releases" .-> GH["GitHub Releases"]
    Browser["Browser / PWA"] -- "HTTPS" --> APACHE
    WEB -. "OAuth" .-> Google["Google Login"]
    WEB -. "SMTP" .-> Mail["Mailserver"]
```

| Modul | Abhaengigkeiten | Inhalt |
|---|---|---|
| `core` | Hibernate, MariaDB Connector/J | Entities, `ORMapper`, `DatabaseSetup`, `AppVersion` |
| `collector` | core, jSerialComm, Jackson, H2, JSch | UART-Empfang, Speichern, Puffer, SSH-Tunnel, Firmware-OTA |
| `webserver` | core, Jackson, Angus Mail | REST-API, Google-Login, Rollen, Einstellungen, Mails, PWA |

## 2. Gesamtuebersicht

Alle Klassen des Projekts, gruppiert nach Paket. Pfeile zwischen den Modulen
zeigen, wo `collector` und `webserver` auf `core` zugreifen.

```mermaid
classDiagram
    direction TB

    namespace core_Model {
        class Device
        class Sensor
        class Measurement
        class Actuator
        class UserAccount
        class UserDevice
        class Collector
        class Setting
    }
    namespace core_ORMUtil {
        class ORMapper
        class DatabaseSetup
        class Tunnel
        class AppVersion
    }
    namespace core_DBConnector {
        class CommonDbConnector
        class IDatabase
        class MySQLConnector
    }
    namespace collector_Controller {
        class Main
        class Controller
        class Ingestor
        class Spool
        class ComStruct
        class DataPoint
    }
    namespace collector_UART {
        class UARTCom
        class Observer
        class IObserverListener
        class IListenerInterface
    }
    namespace collector_SSH_Firmware {
        class TunneledDatabase
        class SSHTunnel
        class SSHTunnelConfig
        class FirmwareUpdater
    }
    namespace webserver_WebServer {
        class WebMain
        class WebServer
        class SessionManager
        class GoogleAuth
        class OAuthStateStore
        class AppSettings
        class SetupService
        class AdminNotifier
        class BatteryWatcher
        class Mailer
        class SmtpMailer
    }
    namespace webserver_Http {
        class Router
        class Handler
        class HttpCall
        class BodyTooLargeException
    }
    namespace webserver_Repository {
        class Repositories
        class UserRepository
        class DeviceRepository
        class SensorRepository
        class MeasurementRepository
        class SettingsRepository
        class NetworkRepository
        class Viewer
        class Ownership
    }

    <<interface>> Tunnel
    <<interface>> IDatabase
    <<abstract>> CommonDbConnector
    <<abstract>> Observer
    <<interface>> IObserverListener
    <<interface>> IListenerInterface
    <<interface>> Mailer
    <<interface>> Handler
    <<record>> Repositories
    <<record>> Viewer

    %% core
    Device "1" *-- "0..*" Sensor
    Device "1" *-- "0..*" Actuator
    Sensor "1" *-- "0..*" Measurement
    UserAccount "1" -- "0..*" UserDevice
    Device "1" -- "0..*" UserDevice
    Device ..> Collector : collectorId
    CommonDbConnector <|-- ORMapper
    CommonDbConnector <|-- MySQLConnector
    IDatabase <|.. MySQLConnector
    DatabaseSetup --> ORMapper : creates
    DatabaseSetup o-- Tunnel

    %% collector
    Main --> Controller
    Controller ..|> IObserverListener
    Controller *-- UARTCom
    Controller *-- Ingestor
    Controller *-- FirmwareUpdater
    Controller --> DatabaseSetup
    Controller ..> TunneledDatabase
    Ingestor --> Spool
    Ingestor --> ORMapper
    Ingestor ..> Device : writes
    Ingestor ..> Collector : heartbeat
    UARTCom --|> Observer
    UARTCom ..|> IListenerInterface
    Observer o-- IObserverListener
    TunneledDatabase ..> SSHTunnel
    SSHTunnel ..|> Tunnel
    SSHTunnel --> SSHTunnelConfig
    FirmwareUpdater ..> AppVersion

    %% webserver
    WebMain --> WebServer
    WebMain ..> Repositories
    WebMain ..> DatabaseSetup
    WebServer *-- Router
    WebServer --> SessionManager
    WebServer *-- BatteryWatcher
    Router o-- Handler
    Handler ..> HttpCall
    HttpCall ..> BodyTooLargeException
    HttpCall ..> Viewer
    AppSettings --> SettingsRepository
    AppSettings --> GoogleAuth
    AppSettings --> SessionManager
    AppSettings *-- SmtpMailer
    SmtpMailer ..|> Mailer
    AdminNotifier ..> Mailer
    BatteryWatcher ..> Mailer
    BatteryWatcher --> MeasurementRepository
    SetupService --> UserRepository
    Repositories *-- UserRepository
    Repositories *-- DeviceRepository
    Repositories *-- SensorRepository
    Repositories *-- MeasurementRepository
    Repositories *-- SettingsRepository
    Repositories *-- NetworkRepository
    Repositories ..> ORMapper
    DeviceRepository ..> Ownership
    SensorRepository ..> Ownership
    MeasurementRepository ..> Ownership
    UserRepository ..> UserAccount
    SettingsRepository ..> Setting
    NetworkRepository ..> Collector
    SessionManager ..> UserAccount
```

Die 21 Endpunkt-Klassen in `WebServer.Handlers` implementieren alle `Handler`;
sie stehen in Abschnitt 5.4.

## 3. core

### 3.1 Domain-Modell (Entities)

```mermaid
classDiagram
    direction LR
    class Device {
        -int id
        -String name
        -String hardwareId
        -DeviceType deviceType
        -String location
        -boolean online
        -Date lastSeen
        -String firmware
        -Integer collectorId
        -Boolean publicVisible
        -Date createdAt
        +addSensor(Sensor)
        +addActuator(Actuator)
    }
    class Sensor {
        -int id
        -SensorType sensorType
        -String name
        -String unit
        -Double calibrationFactor
        -Double calibrationOffset
        -Date createdAt
        +setCalibration(double factor, double offset)
        +addMeasurement(Measurement)
    }
    class Measurement {
        -int id
        -Double value
        -Date timestamp
    }
    class Actuator {
        -int id
        -ActuatorType actuatorType
        -String name
        -Double state
        -Double targetState
        -Date createdAt
    }
    class Collector {
        -int id
        -String name
        -String version
        -String sensorFirmware
        -String uartPort
        -Date startedAt
        -Date lastSeen
    }
    class UserAccount {
        -int id
        -String googleSub
        -String email
        -String name
        -String pictureUrl
        -Role role
        -Date lastLoginAt
        -Date createdAt
        -boolean newAccount
    }
    class UserDevice {
        -int id
        -Date addedAt
    }
    class Setting {
        -String key
        -String value
    }
    class SensorType {
        <<enumeration>>
        TEMPERATURE
        PRESSURE
        HUMIDITY
        WIND
        WIND_GUST
        WIND_DIRECTION
        RAIN
        ALTITUDE
        VOLTAGE
        BATTERY_LOW
        CUSTOM
        -String defaultUnit
    }
    class DeviceType {
        <<enumeration>>
        SENSOR
        ACTUATOR
        GATEWAY
    }
    class ActuatorType {
        <<enumeration>>
        RELAY
        SERVO
        MOTOR
        VALVE
        LIGHT
        CUSTOM
    }
    class Role {
        <<enumeration>>
        ADMIN
        USER
    }

    Device "1" *-- "0..*" Sensor : sensors
    Device "1" *-- "0..*" Actuator : actuators
    Sensor "1" *-- "0..*" Measurement : measurements
    UserAccount "1" -- "0..*" UserDevice : user
    Device "1" -- "0..*" UserDevice : device
    Device "0..*" ..> "0..1" Collector : collectorId
    Sensor ..> SensorType
    Device ..> DeviceType
    Actuator ..> ActuatorType
    UserAccount ..> Role
```

`UserDevice` ist die Zuordnung, die ein Admin pflegt: ein normaler Benutzer sieht
nur die Geraete, die ihm zugewiesen sind. `Setting` ist ein Schluessel/Wert-Speicher
fuer die im Browser bearbeitbaren Einstellungen (Google-Client, Mail, Sitzungsdauer).

### 3.2 Datenbankzugriff

```mermaid
classDiagram
    direction LR
    class CommonDbConnector {
        <<abstract>>
        #String host
        #Integer port
        #String database
        #String user
        #String password
        #buildConnectionString(Boolean toDatabase)* String
    }
    class ORMapper {
        -Session session
        -SessionFactory sessionFactory
        +connect()
        +disconnect()
        +reconnect()
        +ping() boolean
        +isConnected() Boolean
        +persist(Object)
        +merge(Object)
        +clear()
        +get(Class~T~, int id) T
        +getAll(Class~T~) List~T~
        +findByName(Class~T~, String) T
        +findByHardwareId(Class~T~, String) T
        +findByNameAndDevice(Class~T~, String, Object) T
        +executeHQL(String, Object...)
        +readInSession(Function~Session,T~) T
        +writeInSession(Function~Session,T~) T
        ~migrateSensorTypeColumn(Connection)$
    }
    class DatabaseSetup {
        +List~Class~ ENTITIES$
        +loadConfig(String[] args)$ Properties
        +DatabaseSetup(Properties)
        +DatabaseSetup(Properties, Tunnel, int localPort, String description)
        +createMapper() ORMapper
        +connect()
        +reconnect()
        +ping() boolean
        +tunnelLost() boolean
        +describe() String
        +close()
    }
    class Tunnel {
        <<interface>>
        +start() int
        +stop()
        +isRunning() boolean
    }
    class AppVersion {
        +get()$ String
    }
    class IDatabase {
        <<interface>>
        +connect()
        +disconnect()
        +query(String) ResultSet
        +execute(String)
        +transaction(String)
        +isConnected() Boolean
    }
    class MySQLConnector {
        <<legacy>>
    }

    CommonDbConnector <|-- ORMapper
    CommonDbConnector <|-- MySQLConnector
    IDatabase <|.. MySQLConnector
    DatabaseSetup --> ORMapper : creates
    DatabaseSetup o-- "0..1" Tunnel
    DatabaseSetup .. Tunnel : nested interface
```

`ORMapper` spricht ueber den MariaDB-Treiber (`jdbc:mariadb://`) mit der Datenbank.
`MySQLConnector`/`IDatabase` sind Altklassen ohne produktive Nutzung (nur Tests).

## 4. Collector (Pi)

```mermaid
classDiagram
    direction TB
    class Main {
        +main(String[] args)$
    }
    class Controller {
        -UARTCom com
        -DatabaseSetup db
        -Ingestor ingestor
        -FirmwareUpdater firmware
        -ScheduledExecutorService worker
        -ScheduledExecutorService firmwareWorker
        +Controller(Properties)
        +startListening()
        +shutdown()
        +onSignaled(String line)
        +parseLine(JsonNode root)$ ParsedData
        -reconnect() boolean
        -maintain()
        -checkFirmware()
    }
    class ParsedData {
        +String src
        +Map~SensorType,Double~ values
        +String fw
    }
    class Ingestor {
        -ORMapper mapper
        -Spool spool
        -BooleanSupplier reconnect
        -boolean healthy
        +identify(Identity)
        +heartbeat()
        +ingest(String line, long receivedAt)
        +drain()
        +markUnhealthy()
        +isHealthy() boolean
    }
    class Identity {
        <<record>>
        String name
        String version
        String uartPort
        Date startedAt
        Supplier~String~ receiverFirmware
    }
    class Spool {
        -Path file
        +append(long receivedAt, String line) boolean
        +readAll() List~Entry~
        +removeFirst(int n)
        +isEmpty() boolean
        +size() int
        +getFile() Path
    }
    class Entry {
        <<record>>
        long receivedAt
        String line
    }
    class Observer {
        <<abstract>>
        #List~IObserverListener~ listeners
        +addListener(IObserverListener)
        +removeListener(IObserverListener)
        #fireSignal(String)
    }
    class IObserverListener {
        <<interface>>
        +onSignaled(String answer)
    }
    class IListenerInterface {
        <<interface>>
        +open()
        +close()
        +Send(String)
        +Listen()
        +isConnected() Boolean
    }
    class UARTCom {
        -SerialPort com
        +UARTCom(String port, int baud)
        +open()
        +Listen()
        +Send(String)
        +close()
    }
    class FirmwareUpdater {
        -Link link
        -String repo
        -String asset
        -BlockingQueue~JsonNode~ replies
        -String receiverFirmware
        +FirmwareUpdater(Properties, Link)
        +enabled(Properties)$ boolean
        +checkHours(Properties)$ long
        +receiverFirmware() String
        +onReply(String line)
        +check() Result
    }
    class Link {
        <<interface>>
        +send(String line)
    }
    class Result {
        <<enumeration>>
        UP_TO_DATE
        UPLOADED
        NO_RELEASE
        RECEIVER_UNAVAILABLE
    }
    class TunneledDatabase {
        +from(Properties)$ DatabaseSetup
    }
    class SSHTunnel {
        -SSHTunnelConfig config
        -int lastBoundPort
        +start() int
        +stop()
        +isRunning() boolean
        +getLocalPort() int
    }
    class SSHTunnelConfig {
        +boolean enabled
        +String host
        +int port
        +String user
        +AuthType authType
        +String knownHosts
        +boolean strictHostKeyChecking
        +String remoteHost
        +int remotePort
        +int localPort
        +from(Properties)$ SSHTunnelConfig
        +validate()
        +usesPasswordAuth() boolean
    }
    class AuthType {
        <<enumeration>>
        PASSWORD
        PUBLICKEY
    }
    class DatabaseSetup {
        <<core>>
    }
    class Tunnel {
        <<interface, core>>
    }
    class ORMapper {
        <<core>>
    }

    Main --> Controller : creates
    Controller ..|> IObserverListener
    Controller *-- Ingestor
    Controller *-- UARTCom
    Controller *-- "0..1" FirmwareUpdater
    Controller --> DatabaseSetup
    Controller ..> TunneledDatabase : DB setup
    Controller .. ParsedData : nested
    Ingestor .. Identity : nested
    Ingestor --> Spool
    Ingestor --> ORMapper
    Ingestor ..> ParsedData
    Spool .. Entry : nested
    UARTCom --|> Observer
    UARTCom ..|> IListenerInterface
    Observer o-- IObserverListener : notifies
    FirmwareUpdater --> Link
    FirmwareUpdater ..> Result
    Link <.. Controller : lambda to UARTCom.Send
    TunneledDatabase ..> SSHTunnel : creates
    TunneledDatabase ..> DatabaseSetup : creates
    SSHTunnel ..|> Tunnel
    SSHTunnel --> SSHTunnelConfig
    SSHTunnelConfig ..> AuthType
    DatabaseSetup --> ORMapper
```

Ablauf einer UART-Zeile: `UARTCom` → `Controller.onSignaled` (Zeitstempel) →
Worker-Thread `db-writer` → `Ingestor.ingest` → Datenbank, bzw. bei Ausfall
`Spool.append`. Alle 30 s ruft `Controller.maintain` `Ingestor.drain` auf
(Tunnel/DB wiederverbinden, Puffer nachtragen) und `Ingestor.heartbeat`
(Eintrag in `Collector`). Antworten des Empfaengers auf Firmware-Kommandos gehen
an `FirmwareUpdater.onReply`; `check()` laedt bei neuer Version das Release von
GitHub und schickt es in Bloecken per UART an den ESP32-C6.

## 5. Webserver

### 5.1 HTTP-Infrastruktur und Start

```mermaid
classDiagram
    direction TB
    class WebMain {
        +main(String[] args)$
    }
    class WebServer {
        -Router api
        -Router auth
        -StaticFileHandler staticFiles
        -SessionManager sessions
        -GoogleAuth google
        -Repositories repos
        -BatteryWatcher batteries
        -HttpServer server
        +start()
        +stop()
        +getPort() int
        +isAuthConfigured() boolean
        -onApi(HttpExchange)
        -onAuth(HttpExchange)
        -onStatic(HttpExchange)
    }
    class Router {
        +get(String pattern, Handler) Router
        +post(String pattern, Handler) Router
        +put(String pattern, Handler) Router
        +delete(String pattern, Handler) Router
        +publicGet(String pattern, Handler) Router
        +publicRoute(String method, String pattern, Handler) Router
        +admin(String method, String pattern, Handler) Router
        +match(String method, String path) Match
    }
    class Access {
        <<enumeration>>
        PUBLIC
        USER
        ADMIN
    }
    class Match {
        <<record>>
        Handler handler
        Map params
        int status
        Access access
        +isPublic() boolean
        +isAdminOnly() boolean
        +dispatch(HttpCall, String notFoundMessage)
    }
    class Handler {
        <<interface>>
        +handle(HttpCall call)
    }
    class HttpCall {
        +HttpCall(HttpExchange)
        +method() String
        +path() String
        +header(String) String
        +param(String) String
        +pathId() Integer
        +pathInt(String) Integer
        +query() Map
        +user() Session
        +isAdmin() boolean
        +viewer() Viewer
        +scheme() String
        +jsonBody() JsonNode
        +addHeader(String, String)
        +json(int status, Object payload)
        +error(int status, String message)
        +redirect(String location)
    }
    class BodyTooLargeException
    class SessionManager {
        -long ttlMs
        +create(UserAccount) String
        +resolve(String cookie, String authorization) Session
        +invalidate(String cookie, String authorization)
        +setTtlMs(long)
        +buildCookie(String token, boolean secure, long maxAgeSec)$ String
        +clearCookie(boolean secure)$ String
        ~hash(String token)$ String
    }
    class Session {
        +int userId
        +String email
        +String name
        +String pictureUrl
        +long expiresAt
    }
    class GoogleAuth {
        +configure(String id, String secret, String redirectUri)
        +isConfigured() boolean
        +redirectUri(String scheme, String host) String
        +loginUrl(String redirectUri, String state) String
        +exchangeCode(String code, String redirectUri) GoogleUser
    }
    class GoogleUser {
        +String sub
        +String email
        +String name
        +String pictureUrl
    }
    class OAuthStateStore {
        +issue() String
        +consume(String state) boolean
    }
    class Viewer {
        <<record>>
        int userId
        boolean admin
        GUEST$ Viewer
    }

    WebMain --> WebServer : creates
    WebMain ..> SessionManager : creates
    WebMain ..> GoogleAuth : creates
    WebServer *-- "2" Router
    WebServer --> SessionManager
    WebServer --> GoogleAuth
    Router .. Match : nested
    Router .. Access : nested
    Router o-- "0..*" Handler
    Handler ..> HttpCall
    HttpCall ..> Session
    HttpCall ..> Viewer
    HttpCall ..> BodyTooLargeException : throws
    SessionManager .. Session : nested
    GoogleAuth .. GoogleUser : nested
```

Ablauf einer API-Anfrage: `WebServer.onApi` setzt Sicherheits-Header und CORS →
`Router.match` → fuer nicht-oeffentliche Routen Session pruefen (401), fuer
Admin-Routen die Rolle (403) → `Match.dispatch` (404/405 oder Handler) → Handler
nutzt `HttpCall` und die `Repositories`; Fehler werden auf 400/413/500 ohne
interne Details abgebildet.

### 5.2 Dienste: Einstellungen, Setup, Mails

```mermaid
classDiagram
    direction LR
    class AppSettings {
        -SettingsRepository repo
        -GoogleAuth google
        -SessionManager sessions
        -SmtpMailer smtp
        -Mailer mailer
        +mailer() Mailer
        +useMailer(Mailer)
        +importFromConfig(Properties)
        +apply()
        +view() Map
        +update(clientId, clientSecret, redirectUri, sessionTtlDays)
        +updateMail(host, port, security, user, password, from)
    }
    class SetupService {
        -UserRepository users
        -Path workDir
        +init()
        +isRequired() boolean
        +codeFile() Path
        +verify(String candidate) String
        +completeIfClaimed(String claimToken, int userId) boolean
    }
    class Mailer {
        <<interface>>
        +send(List~String~ to, String subject, String text)
    }
    class SmtpMailer {
        +configure(Config)
        +isConfigured() boolean
        +send(List~String~ to, String subject, String text)
    }
    class Config {
        <<record>>
        String host
        int port
        Security security
        String user
        String password
        String from
    }
    class Security {
        <<enumeration>>
        STARTTLS
        SSL
        NONE
    }
    class AdminNotifier {
        -UserRepository users
        -Supplier~Mailer~ mailer
        +newAccount(UserAccount, String baseUrl)
    }
    class BatteryWatcher {
        -MeasurementRepository measurements
        -UserRepository users
        -SettingsRepository settings
        -Supplier~Mailer~ mailer
        -ScheduledExecutorService scheduler
        +start()
        +stop()
    }
    class SettingsRepository
    class UserRepository
    class MeasurementRepository
    class GoogleAuth
    class SessionManager

    Mailer <|.. SmtpMailer
    SmtpMailer .. Config : nested
    Config ..> Security
    AppSettings *-- SmtpMailer
    AppSettings --> Mailer : current
    AppSettings --> SettingsRepository
    AppSettings --> GoogleAuth : configure
    AppSettings --> SessionManager : setTtlMs
    SetupService --> UserRepository : claimFirstAdmin
    AdminNotifier --> UserRepository : adminEmails
    AdminNotifier ..> Mailer
    BatteryWatcher --> MeasurementRepository : batteryStates
    BatteryWatcher --> UserRepository : emailsForDevice
    BatteryWatcher --> SettingsRepository : last state
    BatteryWatcher ..> Mailer
```

`AdminNotifier` und `BatteryWatcher` holen sich den Mailer jeweils ueber
`AppSettings::mailer`, damit eine im Browser geaenderte Mail-Konfiguration
sofort gilt. `SetupService` erzeugt beim ersten Start ohne Admin eine
Code-Datei; wer den Code im Browser eingibt und sich anmeldet, wird Admin.

### 5.3 Repositories

```mermaid
classDiagram
    direction LR
    class Repositories {
        <<record>>
        UserRepository users
        DeviceRepository devices
        SensorRepository sensors
        MeasurementRepository measurements
        SettingsRepository settings
        NetworkRepository network
        +of(ORMapper)$ Repositories
    }
    class Viewer {
        <<record>>
        int userId
        boolean admin
        GUEST$ Viewer
    }
    class UserRepository {
        +loginOrCreate(sub, email, name, picture) UserAccount
        +adminCount() long
        +adminEmails() List~String~
        +emailsForDevice(int deviceId) List~String~
        +isAdmin(int userId) boolean
        +claimFirstAdmin(int userId) boolean
        +listAll() List~Map~
        +setRole(int userId, Role) RoleResult
    }
    class DeviceRepository {
        +count() long
        +countAssigned(int userId) long
        +listVisible(Viewer) List~Map~
        +assign(int userId, int deviceId) AssignResult
        +unassign(int userId, int deviceId) boolean
        +rename(Viewer, int deviceId, String name) RenameResult
        +setPublic(int deviceId, boolean visible) boolean
    }
    class SensorRepository {
        +listVisible(Viewer) List~Map~
        +findVisible(Viewer, int sensorId) Map
        +setCalibration(Viewer, int sensorId, double factor, double offset) boolean
    }
    class MeasurementRepository {
        +batteryStates(Date since) List~BatteryState~
        +latest(Viewer) List~Map~
        +series(Viewer, int sensorId, Long from, Long to, int limit) Map
    }
    class BatteryState {
        <<record>>
        int sensorId
        int deviceId
        String deviceName
        boolean low
        boolean lowSince
    }
    class SettingsRepository {
        +all() Map~String,String~
        +putAll(Map~String,String~)
    }
    class NetworkRepository {
        +map(long now) Map
    }
    class Ownership {
        <<package-private>>
        seesSensor(Session, Viewer, int sensorId)$ boolean
        seesDevice(Session, Viewer, int deviceId)$ boolean
        ownsSensor(Session, Viewer, int sensorId)$ boolean
        ownsDevice(Session, Viewer, int deviceId)$ boolean
        isAssigned(Session, int userId, int deviceId)$ boolean
        visibleSensors(Session, Viewer)$ List~Sensor~
        sensorMap(Sensor)$ Map
        corrected(Sensor, Double raw)$ Double
    }
    class ORMapper {
        <<core>>
    }

    Repositories *-- UserRepository
    Repositories *-- DeviceRepository
    Repositories *-- SensorRepository
    Repositories *-- MeasurementRepository
    Repositories *-- SettingsRepository
    Repositories *-- NetworkRepository
    MeasurementRepository .. BatteryState : nested
    DeviceRepository ..> Viewer
    SensorRepository ..> Viewer
    MeasurementRepository ..> Viewer
    DeviceRepository ..> Ownership
    SensorRepository ..> Ownership
    MeasurementRepository ..> Ownership
    UserRepository --> ORMapper
    DeviceRepository --> ORMapper
    SensorRepository --> ORMapper
    MeasurementRepository --> ORMapper
    SettingsRepository --> ORMapper
    NetworkRepository --> ORMapper
```

`Viewer` traegt Benutzer-ID und Admin-Flag: Admins sehen alle Geraete, normale
Benutzer die ihnen zugewiesenen (`UserDevice`) und oeffentliche, Gaeste
(`Viewer.GUEST`) nur oeffentliche. `NetworkRepository` liefert
Collector, Empfaenger und Sensorknoten fuer die Netzwerkkarte.

### 5.4 Handler (Command-Pattern)

Jeder Endpunkt ist eine eigene `Handler`-Klasse im Paket `WebServer.Handlers`.
`HandlerSupport` (package-private) prueft gemeinsam den JSON-Content-Type.

```mermaid
classDiagram
    direction LR
    class Handler {
        <<interface>>
        +handle(HttpCall call)
    }
    class HandlerSupport {
        <<package-private>>
        requireJson(HttpCall)$ boolean
    }

    Handler <|.. HealthHandler : GET /api/health (public)
    Handler <|.. SetupStatusHandler : GET /api/setup (public)
    Handler <|.. SetupHandler : POST /api/setup (public)
    Handler <|.. MeHandler : GET /api/auth/me
    Handler <|.. ListDevicesHandler : GET /api/devices
    Handler <|.. ListSensorsHandler : GET /api/sensors
    Handler <|.. GetSensorHandler : GET /api/sensors/ID
    Handler <|.. LatestMeasurementsHandler : GET /api/measurements/latest
    Handler <|.. MeasurementSeriesHandler : GET /api/measurements
    Handler <|.. RenameDeviceHandler : PUT /api/devices/ID (admin)
    Handler <|.. PublicDeviceHandler : PUT /api/devices/ID/public (admin)
    Handler <|.. SetCalibrationHandler : PUT /api/sensors/ID/calibration (admin)
    Handler <|.. AdminUsersHandler : GET /api/admin/users (admin)
    Handler <|.. SetRoleHandler : PUT /api/admin/users/ID/role (admin)
    Handler <|.. AssignDeviceHandler : PUT+DELETE /api/admin/users/ID/devices/ID (admin)
    Handler <|.. NetworkHandler : GET /api/admin/network (admin)
    Handler <|.. SettingsHandler : GET+PUT /api/admin/settings (admin)
    Handler <|.. TestMailHandler : POST /api/admin/settings/test-mail (admin)
    Handler <|.. LoginHandler : GET /auth/login
    Handler <|.. CallbackHandler : GET /auth/callback
    Handler <|.. LogoutHandler : POST /auth/logout
    Handler <|.. StaticFileHandler : GET / (PWA)
```

Abhaengigkeiten der Handler, die mehr als `Repositories` brauchen:

```mermaid
classDiagram
    direction LR
    class Repositories {
        <<record>>
    }
    LoginHandler --> GoogleAuth
    LoginHandler --> OAuthStateStore
    CallbackHandler --> GoogleAuth
    CallbackHandler --> OAuthStateStore
    CallbackHandler --> SessionManager
    CallbackHandler --> Repositories
    CallbackHandler --> SetupService
    CallbackHandler --> AdminNotifier
    LogoutHandler --> SessionManager
    SetupHandler --> SetupService
    SetupHandler --> AppSettings
    SetupHandler --> GoogleAuth
    SetupStatusHandler --> SetupService
    SetupStatusHandler --> AppSettings
    SetupStatusHandler --> GoogleAuth
    SettingsHandler --> AppSettings
    TestMailHandler --> AppSettings
    SetRoleHandler ..> HandlerSupport
    SettingsHandler ..> HandlerSupport
    SetupHandler ..> HandlerSupport
    TestMailHandler ..> HandlerSupport
```

Alle uebrigen Handler (`HealthHandler`, `MeHandler`, `List*`, `GetSensorHandler`,
`*Measurements*`, `RenameDeviceHandler`, `SetCalibrationHandler`,
`AdminUsersHandler`, `SetRoleHandler`, `AssignDeviceHandler`, `NetworkHandler`)
bekommen nur `Repositories`; `StaticFileHandler` nur das Web-Verzeichnis.
