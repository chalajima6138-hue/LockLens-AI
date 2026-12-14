package com.locklensai.model;

import java.time.Instant;
import java.util.List;

public record MonitoringSnapshot(
        Instant capturedAt,
        int totalThreads,
        int runnableThreads,
        int blockedThreads,
        int waitingThreads,
        int timedWaitingThreads,
        int deadlockedThreads,
        long uptimeMillis,
        List<ThreadSnapshot> threads,
        List<ThreadSnapshot> deadlockedThreadDetails) {
    public MonitoringSnapshot {
        threads = List.copyOf(threads);
        deadlockedThreadDetails = List.copyOf(deadlockedThreadDetails);
    }
}
