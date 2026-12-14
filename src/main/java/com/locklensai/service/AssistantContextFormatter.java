package com.locklensai.service;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;

public final class AssistantContextFormatter {
    public String snapshotEvidence(MonitoringSnapshot snapshot, int threadDetailLimit) {
        if (snapshot == null) {
            throw new IllegalArgumentException("A monitoring snapshot is required.");
        }
        if (threadDetailLimit < 0) {
            throw new IllegalArgumentException("The thread detail limit cannot be negative.");
        }

        StringBuilder evidence = new StringBuilder();
        evidence.append("Snapshot captured at: ").append(snapshot.capturedAt()).append('\n')
                .append("Total threads: ").append(snapshot.totalThreads()).append('\n')
                .append("RUNNABLE threads: ").append(snapshot.runnableThreads()).append('\n')
                .append("BLOCKED threads: ").append(snapshot.blockedThreads()).append('\n')
                .append("WAITING threads: ").append(snapshot.waitingThreads()).append('\n')
                .append("TIMED_WAITING threads: ")
                .append(snapshot.timedWaitingThreads()).append('\n')
                .append("Confirmed deadlocked threads: ")
                .append(snapshot.deadlockedThreads()).append('\n')
                .append("JVM uptime (milliseconds): ").append(snapshot.uptimeMillis()).append('\n')
                .append("Thread details:\n");
        snapshot.threads().stream().limit(threadDetailLimit).forEach(thread ->
                appendThreadEvidence(evidence, thread));
        if (snapshot.threads().size() > threadDetailLimit) {
            evidence.append("Additional thread details omitted: ")
                    .append(snapshot.threads().size() - threadDetailLimit).append('\n');
        }
        if (!snapshot.deadlockedThreadDetails().isEmpty()) {
            evidence.append("Confirmed deadlock thread details:\n");
            snapshot.deadlockedThreadDetails().forEach(thread ->
                    evidence.append("- ").append(thread.threadName()).append(" (#")
                            .append(thread.threadId()).append("), state ")
                            .append(thread.state()).append(", waiting on ")
                            .append(displayValue(thread.lockName())).append('\n'));
        }
        return evidence.toString();
    }

    private void appendThreadEvidence(StringBuilder evidence, ThreadSnapshot thread) {
        evidence.append("- ").append(thread.threadName()).append(" (#")
                .append(thread.threadId()).append("), state ").append(thread.state());
        if (thread.lockName() != null) {
            evidence.append(", waiting on ").append(thread.lockName());
        }
        if (thread.lockOwnerId() >= 0) {
            evidence.append(", owner ").append(thread.lockOwnerName())
                    .append(" (#").append(thread.lockOwnerId()).append(')');
        }
        if (!thread.stackTrace().isEmpty()
                && ("BLOCKED".equals(thread.state())
                        || "WAITING".equals(thread.state())
                        || "TIMED_WAITING".equals(thread.state()))) {
            evidence.append(", top frame ").append(thread.stackTrace().get(0));
        }
        evidence.append('\n');
    }

    private String displayValue(String value) {
        return value == null || value.isBlank() ? "unavailable" : value;
    }
}
