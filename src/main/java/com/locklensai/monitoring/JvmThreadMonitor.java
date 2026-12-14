package com.locklensai.monitoring;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class JvmThreadMonitor implements ThreadMonitor {
    private final ThreadMXBean threadBean;
    private final long startedAtNanos;

    public JvmThreadMonitor() {
        threadBean = ManagementFactory.getThreadMXBean();
        startedAtNanos = System.nanoTime();
    }

    @Override
    public MonitoringSnapshot captureSnapshot() {
        long[] deadlockedIds = threadBean.findDeadlockedThreads();
        boolean monitors = threadBean.isObjectMonitorUsageSupported();
        boolean synchronizers = threadBean.isSynchronizerUsageSupported();
        ThreadInfo[] threads = threadBean.dumpAllThreads(monitors, synchronizers);
        int total = 0;
        int runnable = 0;
        int blocked = 0;
        int waiting = 0;
        int timedWaiting = 0;
        List<ThreadSnapshot> threadSnapshots = new ArrayList<>();

        for (ThreadInfo thread : threads) {
            if (thread == null) {
                continue;
            }

            total++;
            switch (thread.getThreadState()) {
                case RUNNABLE -> runnable++;
                case BLOCKED -> blocked++;
                case WAITING -> waiting++;
                case TIMED_WAITING -> timedWaiting++;
                case NEW, TERMINATED -> {
                }
            }
            threadSnapshots.add(toSnapshot(thread));
        }

        int deadlockedThreads = deadlockedIds == null ? 0 : deadlockedIds.length;
        Set<Long> deadlockedIdSet = deadlockedIds == null
                ? Set.of()
                : new HashSet<>(Arrays.stream(deadlockedIds).boxed().toList());
        List<ThreadSnapshot> deadlockedDetails = threadSnapshots.stream()
                .filter(thread -> deadlockedIdSet.contains(thread.threadId()))
                .toList();
        long uptimeMillis = (System.nanoTime() - startedAtNanos) / 1_000_000;

        return new MonitoringSnapshot(
                Instant.now(),
                total,
                runnable,
                blocked,
                waiting,
                timedWaiting,
                deadlockedThreads,
                uptimeMillis,
                threadSnapshots,
                deadlockedDetails);
    }

    private ThreadSnapshot toSnapshot(ThreadInfo thread) {
        List<String> stackTrace = Arrays.stream(thread.getStackTrace())
                .map(StackTraceElement::toString)
                .toList();
        Set<String> ownedLocks = new LinkedHashSet<>();
        Arrays.stream(thread.getLockedMonitors())
                .map(Object::toString)
                .forEach(ownedLocks::add);
        Arrays.stream(thread.getLockedSynchronizers())
                .map(Object::toString)
                .forEach(ownedLocks::add);
        return new ThreadSnapshot(
                thread.getThreadId(),
                thread.getThreadName(),
                thread.getThreadState().name(),
                thread.getLockInfo() == null ? null : thread.getLockInfo().toString(),
                thread.getLockOwnerId(),
                thread.getLockOwnerName(),
                stackTrace,
                List.copyOf(ownedLocks));
    }
}
