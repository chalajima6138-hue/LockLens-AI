package com.locklensai.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantContextFormatterTest {
    private final AssistantContextFormatter formatter = new AssistantContextFormatter();

    @Test
    void keepsCurrentThreadCountsAndStatesDistinctInAssistantEvidence() {
        MonitoringSnapshot snapshot = new MonitoringSnapshot(
                Instant.parse("2026-12-11T12:00:00Z"),
                10,
                3,
                2,
                1,
                3,
                0,
                5000,
                List.of(new ThreadSnapshot(
                        42, "blocked-worker", "BLOCKED", "lock-1", 7,
                        "owner-worker", List.of("example.Worker.run(Worker.java:12)"))),
                List.of());

        String evidence = formatter.snapshotEvidence(snapshot, 50);

        assertTrue(evidence.contains("Total threads: 10"));
        assertTrue(evidence.contains("RUNNABLE threads: 3"));
        assertTrue(evidence.contains("BLOCKED threads: 2"));
        assertTrue(evidence.contains("WAITING threads: 1"));
        assertTrue(evidence.contains("TIMED_WAITING threads: 3"));
        assertTrue(evidence.contains("blocked-worker (#42), state BLOCKED"));
        assertTrue(evidence.contains("owner owner-worker (#7)"));
    }

    @Test
    void boundsThreadDetailsAndIncludesConfirmedDeadlockEvidence() {
        ThreadSnapshot deadlocked = new ThreadSnapshot(
                42, "deadlocked-worker", "BLOCKED", "lock-1", 7, "other-worker", List.of());
        MonitoringSnapshot snapshot = new MonitoringSnapshot(
                Instant.parse("2026-12-11T12:00:00Z"),
                2,
                0,
                2,
                0,
                0,
                1,
                5000,
                List.of(
                        deadlocked,
                        new ThreadSnapshot(7, "other-worker", "BLOCKED",
                                "lock-2", 42, "deadlocked-worker", List.of())),
                List.of(deadlocked));

        String evidence = formatter.snapshotEvidence(snapshot, 1);

        assertTrue(evidence.contains("Additional thread details omitted: 1"));
        assertTrue(evidence.contains("Confirmed deadlock thread details:"));
        assertTrue(evidence.contains("deadlocked-worker (#42), state BLOCKED, waiting on lock-1"));
    }
}
