package com.locklensai.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.locklensai.analysis.ResourceAllocationGraph;
import com.locklensai.model.MonitoringSnapshot;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class JvmThreadMonitorTest {
    @Test
    void capturesLiveThreadCountsAndTimestamp() {
        MonitoringSnapshot snapshot = new JvmThreadMonitor().captureSnapshot();

        assertNotNull(snapshot.capturedAt());
        assertTrue(snapshot.totalThreads() > 0);
        assertTrue(snapshot.uptimeMillis() >= 0);
        assertEquals(
                snapshot.totalThreads(),
                snapshot.runnableThreads()
                        + snapshot.blockedThreads()
                        + snapshot.waitingThreads()
                        + snapshot.timedWaitingThreads());
        assertTrue(snapshot.deadlockedThreads() >= 0);
        assertEquals(snapshot.totalThreads(), snapshot.threads().size());
        assertTrue(snapshot.threads().stream()
                .allMatch(thread -> thread.threadId() > 0 && !thread.threadName().isBlank()));
        assertEquals(snapshot.deadlockedThreads(), snapshot.deadlockedThreadDetails().size());
    }

    @Test
    void detectsAControlledDeadlockAndReturnsEvidence() throws InterruptedException {
        Object first = new Object();
        Object second = new Object();
        CountDownLatch bothLocked = new CountDownLatch(2);

        Thread firstThread = new Thread(() -> {
            synchronized (first) {
                bothLocked.countDown();
                await(bothLocked);
                synchronized (second) {
                }
            }
        }, "locklens-deadlock-a");
        Thread secondThread = new Thread(() -> {
            synchronized (second) {
                bothLocked.countDown();
                await(bothLocked);
                synchronized (first) {
                }
            }
        }, "locklens-deadlock-b");
        firstThread.setDaemon(true);
        secondThread.setDaemon(true);
        firstThread.start();
        secondThread.start();

        MonitoringSnapshot snapshot = null;
        JvmThreadMonitor monitor = new JvmThreadMonitor();
        for (int attempt = 0; attempt < 20; attempt++) {
            snapshot = monitor.captureSnapshot();
            if (snapshot.deadlockedThreads() > 0) {
                break;
            }
            Thread.sleep(100);
        }

        assertNotNull(snapshot);
        assertTrue(snapshot.deadlockedThreads() >= 2);
        assertTrue(snapshot.deadlockedThreadDetails().stream()
                .anyMatch(thread -> thread.threadName().equals("locklens-deadlock-a")));
        assertTrue(snapshot.deadlockedThreadDetails().stream()
                .anyMatch(thread -> thread.threadName().equals("locklens-deadlock-b")));
        assertTrue(snapshot.deadlockedThreadDetails().stream()
                .allMatch(thread -> !thread.ownedLocks().isEmpty()));
        ResourceAllocationGraph graph = ResourceAllocationGraph.fromSnapshot(snapshot);
        assertEquals(2, graph.confirmedDeadlockedThreadIds().size());
        assertEquals(4, graph.confirmedCycle().size());

        firstThread.interrupt();
        secondThread.interrupt();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
