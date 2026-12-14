package com.locklensai.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.locklensai.model.MonitoringSnapshot;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public final class AppDatabase implements AutoCloseable {
    private final Connection connection;
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    public AppDatabase() throws SQLException {
        this(Path.of(System.getProperty("user.home"), ".locklensai"));
    }

    AppDatabase(Path directory) throws SQLException {
        try {
            Files.createDirectories(directory);
        } catch (Exception exception) {
            throw new SQLException("Unable to create the LockLens data directory.", exception);
        }
        connection = DriverManager.getConnection(
                "jdbc:sqlite:" + directory.resolve("locklens.db").toAbsolutePath());
        createTables();
        closeUnfinishedSessions();
    }

    private synchronized void createTables() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS monitoring_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        application_name TEXT NOT NULL,
                        started_at TEXT NOT NULL,
                        ended_at TEXT
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS thread_snapshots (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        session_id INTEGER NOT NULL,
                        captured_at TEXT NOT NULL,
                        payload TEXT NOT NULL,
                        FOREIGN KEY(session_id) REFERENCES monitoring_sessions(id)
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS user_settings (
                        key TEXT PRIMARY KEY,
                        value TEXT NOT NULL
                    )
                    """);
        }
    }

    private synchronized void closeUnfinishedSessions() throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE monitoring_sessions SET ended_at = ? WHERE ended_at IS NULL")) {
            statement.setString(1, Instant.now().toString());
            statement.executeUpdate();
        }
    }

    public synchronized long startSession(String applicationName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO monitoring_sessions(application_name, started_at) VALUES (?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, applicationName);
            statement.setString(2, java.time.Instant.now().toString());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("Unable to create monitoring session.");
    }

    public synchronized void saveSnapshot(long sessionId, MonitoringSnapshot snapshot)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO thread_snapshots(session_id, captured_at, payload) VALUES (?, ?, ?)")) {
            statement.setLong(1, sessionId);
            statement.setString(2, snapshot.capturedAt().toString());
            statement.setString(3, mapper.writeValueAsString(snapshot));
            statement.executeUpdate();
        } catch (Exception exception) {
            throw new SQLException("Unable to store monitoring snapshot.", exception);
        }
    }

    public synchronized int snapshotCount(long sessionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM thread_snapshots WHERE session_id = ?")) {
            statement.setLong(1, sessionId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    public synchronized List<MonitoringSessionRecord> recentSessions(int limit)
            throws SQLException {
        if (limit < 1) {
            throw new IllegalArgumentException("The session limit must be positive.");
        }
        List<MonitoringSessionRecord> sessions = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT s.id, s.application_name, s.started_at, s.ended_at,
                       COUNT(t.id) AS snapshot_count
                FROM monitoring_sessions s
                LEFT JOIN thread_snapshots t ON t.session_id = s.id
                GROUP BY s.id
                ORDER BY s.id DESC
                LIMIT ?
                """)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    String endedAt = result.getString("ended_at");
                    sessions.add(new MonitoringSessionRecord(
                            result.getLong("id"),
                            result.getString("application_name"),
                            Instant.parse(result.getString("started_at")),
                            endedAt == null ? null : Instant.parse(endedAt),
                            result.getInt("snapshot_count")));
                }
            }
        }
        return List.copyOf(sessions);
    }

    public synchronized List<MonitoringSessionRecord> searchSessions(SessionFilter filter)
            throws SQLException {
        SessionFilter safeFilter = filter == null ? new SessionFilter() : filter;
        int limit = Math.max(1, Math.min(safeFilter.limit(), 100));
        int offset = Math.max(0, safeFilter.offset());

        StringBuilder sql = new StringBuilder("""
                SELECT s.id, s.application_name, s.started_at, s.ended_at,
                       COUNT(t.id) AS snapshot_count
                FROM monitoring_sessions s
                LEFT JOIN thread_snapshots t ON t.session_id = s.id
                WHERE 1 = 1
                """);
        List<Object> parameters = new ArrayList<>();
        if (safeFilter.applicationName() != null && !safeFilter.applicationName().isBlank()) {
            sql.append(" AND LOWER(s.application_name) LIKE LOWER(?)");
            parameters.add("%" + safeFilter.applicationName().trim() + "%");
        }
        if ("active".equalsIgnoreCase(safeFilter.status())) {
            sql.append(" AND s.ended_at IS NULL");
        } else if ("stopped".equalsIgnoreCase(safeFilter.status())
                || "historical".equalsIgnoreCase(safeFilter.status())) {
            sql.append(" AND s.ended_at IS NOT NULL");
        }
        if (safeFilter.from() != null) {
            sql.append(" AND s.started_at >= ?");
            parameters.add(safeFilter.from().toString());
        }
        if (safeFilter.to() != null) {
            sql.append(" AND s.started_at <= ?");
            parameters.add(safeFilter.to().toString());
        }
        sql.append(" GROUP BY s.id ");
        sql.append("asc".equalsIgnoreCase(safeFilter.sortDirection())
                ? "ORDER BY s.started_at ASC, s.id ASC "
                : "ORDER BY s.started_at DESC, s.id DESC ");
        sql.append("LIMIT ? OFFSET ?");

        List<MonitoringSessionRecord> sessions = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            int index = 1;
            for (Object parameter : parameters) {
                statement.setObject(index++, parameter);
            }
            statement.setInt(index++, limit);
            statement.setInt(index, offset);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    String endedAt = result.getString("ended_at");
                    sessions.add(new MonitoringSessionRecord(
                            result.getLong("id"),
                            result.getString("application_name"),
                            Instant.parse(result.getString("started_at")),
                            endedAt == null ? null : Instant.parse(endedAt),
                            result.getInt("snapshot_count")));
                }
            }
        }
        return List.copyOf(sessions);
    }

    public record SessionFilter(
            String applicationName,
            String status,
            Instant from,
            Instant to,
            String sortDirection,
            int limit,
            int offset) {
        public SessionFilter() {
            this(null, null, null, null, "desc", 20, 0);
        }
    }

    public synchronized Optional<MonitoringSnapshot> latestSnapshot(long sessionId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT payload FROM thread_snapshots "
                        + "WHERE session_id = ? ORDER BY id DESC LIMIT 1")) {
            statement.setLong(1, sessionId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }
                try {
                    return Optional.of(mapper.readValue(
                            result.getString("payload"), MonitoringSnapshot.class));
                } catch (IOException exception) {
                    throw new SQLException("Unable to read the stored monitoring snapshot.",
                            exception);
                }
            }
        }
    }

    public synchronized void endSession(long sessionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE monitoring_sessions SET ended_at = ? WHERE id = ?")) {
            statement.setString(1, java.time.Instant.now().toString());
            statement.setLong(2, sessionId);
            statement.executeUpdate();
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        connection.close();
    }

    public record MonitoringSessionRecord(
            long id,
            String applicationName,
            Instant startedAt,
            Instant endedAt,
            int snapshotCount) {
    }
}
