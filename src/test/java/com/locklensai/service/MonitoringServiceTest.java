package com.locklensai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.locklensai.model.MonitoringSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MonitoringServiceTest {
    @Test
    void samplesOffTheCallingThreadAndAllowsManualRefreshWhilePaused() throws InterruptedException {
        CountDownLatch firstSnapshot = new CountDownLatch(1);
        AtomicReference<CountDownLatch> nextSnapshot = new AtomicReference<>(firstSnapshot);
        AtomicReference<String> samplingThread = new AtomicReference<>();
        MonitoringSnapshot snapshot =
                new MonitoringSnapshot(Instant.now(), 1, 1, 0, 0, 0, 0, 0, List.of(), List.of());

        try (MonitoringService service = new MonitoringService(() -> snapshot)) {
            service.setSnapshotListener(ignored -> {
                samplingThread.compareAndSet(null, Thread.currentThread().getName());
                nextSnapshot.get().countDown();
            });

            service.start();
            assertTrue(firstSnapshot.await(2, TimeUnit.SECONDS));
            assertTrue(service.isRunning());
            assertEquals("locklens-monitor", samplingThread.get());

            service.pause();
            assertFalse(service.isRunning());
            CountDownLatch manualRefresh = new CountDownLatch(1);
            nextSnapshot.set(manualRefresh);
            service.refreshNow();

            assertTrue(manualRefresh.await(2, TimeUnit.SECONDS));
            assertFalse(service.isRunning());
        }
    }
}
