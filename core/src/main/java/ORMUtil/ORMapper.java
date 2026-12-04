package ORMUtil;

import DBConnector.CommonDbConnector;
import jakarta.persistence.Entity;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.Configuration;
import org.hibernate.cfg.Environment;
import org.hibernate.service.ServiceRegistry;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import java.util.function.Function;

public class ORMapper extends CommonDbConnector {

    private Session session;
    private volatile SessionFactory sessionFactory;
    private Configuration conf;
    private String driverClass;
    private String urlPrefix;

    public ORMapper(String _host, Integer _port, String _database, String _user, String _password,
                    String _driver, List<Class> _annotations) {
        this(_host, _port, _database, _user, _password, _driver, "", _annotations);
    }

    public ORMapper(String _host, Integer _port, String _database, String _user, String _password,
                    String _driver, String _params, List<Class> _annotations) {
        super(_host, _port, _database, _user, _password);

        this.conf = new Configuration();

        if (_driver != null && _driver.equalsIgnoreCase("h2")) {
            this.driverClass = "org.h2.Driver";
            String dbFile = (this.database == null || this.database.isEmpty()) ? "wetter" : this.database;
            this.urlPrefix = "jdbc:h2:file:./data/" + dbFile + ";MODE=MySQL;AUTO_SERVER=TRUE";
        } else {
            // MariaDB driver: mysql-connector-j fails on MariaDB 11+ (queries KEYWORDS.RESERVED)
            this.driverClass = "org.mariadb.jdbc.Driver";
            this.urlPrefix = "jdbc:mariadb://" + this.host + ":" + this.port
                    + (!this.database.isEmpty() ? "/" + this.database : "")
                    + normalizeParams(_params);
        }

        Properties settings = new Properties();
        settings.put(Environment.DRIVER, this.driverClass);
        settings.put(Environment.URL, this.urlPrefix);
        settings.put(Environment.USER, this.user);
        settings.put(Environment.PASS, this.password);
        settings.put(Environment.CURRENT_SESSION_CONTEXT_CLASS, "thread");
        settings.put(Environment.HBM2DDL_AUTO, "update");
        settings.put(Environment.SHOW_SQL, false);
        settings.put(Environment.LOG_JDBC_WARNINGS, false);
        // DATETIME columns hold UTC, whatever time zone the machine runs in (Pi: Europe/Berlin, server: UTC)
        settings.put(Environment.JDBC_TIME_ZONE, "UTC");

        conf.setProperties(settings);

        for (Class a : _annotations) {
            this.conf.addAnnotatedClass(a);
        }
    }

    public void connect() {
        ServiceRegistry reg = new StandardServiceRegistryBuilder()
                .applySettings(this.conf.getProperties())
                .build();
        try {
            this.sessionFactory = this.conf.buildSessionFactory(reg);
            this.session = sessionFactory.openSession();
            this.session.doWork(ORMapper::migrateSensorTypeColumn);
        } catch (RuntimeException e) {
            // a failed attempt must not leave its connection pool open
            disconnect();
            StandardServiceRegistryBuilder.destroy(reg);
            throw e;
        }
    }

    /**
     * Older schemas hold Sensors.SensorType as a native ENUM, which rejects
     * sensor types added later. Turn it into a VARCHAR once; values are kept.
     */
    static void migrateSensorTypeColumn(Connection c) throws SQLException {
        DatabaseMetaData md = c.getMetaData();
        for (String table : new String[]{"Sensors", "SENSORS"}) {
            for (String column : new String[]{"SensorType", "SENSORTYPE"}) {
                try (ResultSet r = md.getColumns(c.getCatalog(), null, table, column)) {
                    if (r.next() && "ENUM".equalsIgnoreCase(r.getString("TYPE_NAME"))) {
                        try (Statement st = c.createStatement()) {
                            st.executeUpdate("ALTER TABLE " + table + " MODIFY " + column + " VARCHAR(32)");
                        }
                        return;
                    }
                }
            }
        }
    }

    public void disconnect() {
        try {
            if (this.session != null) this.session.close();
        } catch (RuntimeException ignored) {
            // session of a dead connection
        }
        if (this.sessionFactory != null) this.sessionFactory.close();
        this.session = null;
        this.sessionFactory = null;
    }

    /** Drop the (possibly dead) connection pool and session and build new ones. */
    public void reconnect() {
        disconnect();
        connect();
    }

    /** True if the database answers on a fresh connection. */
    public boolean ping() {
        try {
            return readInSession(s -> s.doReturningWork(c -> c.isValid(5)));
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public void persist(Object ent) {
        inTransaction(() -> this.session.persist(ent));
    }

    public void merge(Object ent) {
        inTransaction(() -> this.session.merge(ent));
    }

    // Roll back on failure, otherwise the long-lived session stays unusable.
    private void inTransaction(Runnable work) {
        Transaction tx = this.session.beginTransaction();
        try {
            work.run();
            tx.commit();
        } catch (RuntimeException ex) {
            if (tx.isActive()) tx.rollback();
            this.session.clear();
            throw ex;
        }
    }

    /**
     * Detach all cached entities. Call after each processed batch so the
     * first-level cache does not grow with every stored measurement.
     */
    public void clear() {
        this.session.clear();
    }

    public <T> T get(Class<T> type, int id) {
        return this.session.get(type, id);
    }

    public <T> List<T> getAll(Class<T> type) {
        return this.session.createQuery("FROM " + type.getSimpleName(), type).list();
    }

    public <T> T findByName(Class<T> type, String name) {
        return this.session.createQuery("FROM " + type.getSimpleName() + " WHERE name = :name", type)
                .setParameter("name", name)
                .uniqueResult();
    }

    public <T> T findByHardwareId(Class<T> type, String hardwareId) {
        return this.session.createQuery("FROM " + type.getSimpleName() + " WHERE hardwareId = :hw", type)
                .setParameter("hw", hardwareId)
                .uniqueResult();
    }

    public <T> T findByNameAndDevice(Class<T> type, String name, Object device) {
        return this.session.createQuery(
                "FROM " + type.getSimpleName() + " WHERE name = :name AND device = :device", type)
                .setParameter("name", name)
                .setParameter("device", device)
                .uniqueResult();
    }

    public void executeHQL(String hql, Object... params) {
        Transaction tx = this.session.beginTransaction();
        try {
            var query = this.session.createQuery(hql);
            if (params != null) {
                for (int i = 0; i < params.length; i++) {
                    query.setParameter(i, params[i]);
                }
            }
            query.executeUpdate();
            tx.commit();
        } catch (Exception ex) {
            tx.rollback();
            throw ex;
        }
    }

    public Session getSession() { return this.session; }

    public SessionFactory getSessionFactory() { return this.sessionFactory; }

    /**
     * Run a read operation in a fresh, short-lived session. The collector
     * writes through the long-lived session, which must not be shared with
     * other threads (e.g. the web server's HTTP request threads). The session
     * is closed (and its first-level cache freed) after the call.
     */
    public <T> T readInSession(Function<Session, T> work) {
        if (this.sessionFactory == null) {
            throw new IllegalStateException("ORMapper is not connected");
        }
        try (Session s = this.sessionFactory.openSession()) {
            return work.apply(s);
        }
    }

    /**
     * Run a write operation in a fresh, short-lived session with its own
     * transaction. Commits on success, rolls back on any RuntimeException so
     * a failed write never leaves a half-open transaction behind. Used by the
     * web server; the collector keeps writing through the long-lived session.
     */
    public <T> T writeInSession(Function<Session, T> work) {
        if (this.sessionFactory == null) {
            throw new IllegalStateException("ORMapper is not connected");
        }
        try (Session s = this.sessionFactory.openSession()) {
            Transaction tx = s.beginTransaction();
            try {
                T result = work.apply(s);
                tx.commit();
                return result;
            } catch (RuntimeException ex) {
                if (tx.isActive()) tx.rollback();
                throw ex;
            }
        }
    }

    @Override
    protected String buildConnectionString(Boolean toDatabase) {
        return this.urlPrefix;
    }

    private static String normalizeParams(String params) {
        if (params == null) return "";
        String p = params.trim();
        if (p.isEmpty()) return "";
        return p.startsWith("?") ? p : "?" + p;
    }

    public Boolean isConnected() {
        return this.session != null && this.session.isConnected();
    }
}
