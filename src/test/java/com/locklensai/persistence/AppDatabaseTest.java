package com.locklensai.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppDatabaseTest {
    @TempDir
    Path databaseDirectory;

    @Test
    void persistsSnapshotsAndClosesInterruptedSessionsOnNextStartup() throws Exception {
        MonitoringSnapshot snapshot = new MonitoringSnapshot(
                Instant.now(),
                1,
                1,
                0,
                0,
                0,
                0,
                100,
                List.of(new ThreadSnapshot(
                        42, "database-test-thread", "RUNNABLE", null, -1, null,
                        List.of(), List.of("java.lang.Object@a11"))),
                List.of());
        long sessionId;

        try (AppDatabase database = new AppDatabase(databaseDirectory)) {
            sessionId = database.startSession("Database test");
            database.saveSnapshot(sessionId, snapshot);
            assertEquals(1, database.snapshotCount(sessionId));
        }

        try (AppDatabase reopened = new AppDatabase(databaseDirectory)) {
            List<AppDatabase.MonitoringSessionRecord> sessions =
                    reopened.recentSessions(10);
            assertEquals(1, sessions.size());
            assertEquals("Database test", sessions.get(0).applicationName());
            assertNotNull(sessions.get(0).endedAt());
            assertEquals(1, sessions.get(0).snapshotCount());
            assertEquals(snapshot, reopened.latestSnapshot(sessionId).orElseThrow());
            assertEquals(List.of("java.lang.Object@a11"),
                    reopened.latestSnapshot(sessionId).orElseThrow()
                            .threads().get(0).ownedLocks());
            assertFalse(reopened.latestSnapshot(sessionId).isEmpty());
            assertTrue(sessions.get(0).startedAt().isBefore(sessions.get(0).endedAt())
                    || sessions.get(0).startedAt().equals(sessions.get(0).endedAt()));
        }
    }

    @Test
    void searchesSessionsWithValidatedStatusApplicationAndDateFilters() throws Exception {
        try (AppDatabase database = new AppDatabase(databaseDirectory)) {
            long activeId = database.startSession("Payments API");
            long stoppedId = database.startSession("Inventory Worker");
            database.endSession(stoppedId);

            var active = database.searchSessions(new AppDatabase.SessionFilter(
                    "Payments", "active", Instant.now().minusSeconds(3600),
                    null, "desc", 20, 0));
            assertEquals(1, active.size());
            assertEquals(activeId, active.get(0).id());
            assertEquals("Payments API", active.get(0).applicationName());

            var stopped = database.searchSessions(new AppDatabase.SessionFilter(
                    null, "stopped", null, null, "desc", 20, 0));
            assertEquals(1, stopped.size());
            assertEquals(stoppedId, stopped.get(0).id());

            var paged = database.searchSessions(new AppDatabase.SessionFilter(
                    null, null, null, null, "asc", 1, 1));
            assertEquals(1, paged.size());
        }
    }
}
