package com.locklensai.service;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.monitoring.ThreadMonitor;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MonitoringService implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(MonitoringService.class);
    private static final long REFRESH_INTERVAL_SECONDS = 2;

    private volatile ThreadMonitor monitor;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService monitorCloser;
    private ScheduledFuture<?> refreshTask;
    private Consumer<MonitoringSnapshot> snapshotListener = snapshot -> { };
    private BiConsumer<ThreadMonitor, MonitoringSnapshot> monitoredSnapshotListener =
            (monitor, snapshot) -> { };
    private Consumer<RuntimeException> errorListener = error -> { };
    private BiConsumer<ThreadMonitor, RuntimeException> monitoredErrorListener =
            (monitor, error) -> { };

    public MonitoringService(ThreadMonitor monitor) {
        this.monitor = Objects.requireNonNull(monitor, "monitor");
        scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "locklens-monitor");
            thread.setDaemon(true);
            return thread;
        });
        monitorCloser = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "locklens-monitor-cleanup");
            thread.setDaemon(true);
            return thread;
        });
    }

    public synchronized void setMonitor(ThreadMonitor monitor) {
        ThreadMonitor previous = this.monitor;
        this.monitor = Objects.requireNonNull(monitor, "monitor");
        if (previous instanceof AutoCloseable closeable) {
            monitorCloser.execute(() -> closeMonitor(closeable,
                    "Unable to close the previous monitor."));
        }
    }

    public void setSnapshotListener(Consumer<MonitoringSnapshot> listener) {
        snapshotListener = Objects.requireNonNull(listener, "listener");
    }

    public void setMonitoredSnapshotListener(
            BiConsumer<ThreadMonitor, MonitoringSnapshot> listener) {
        monitoredSnapshotListener = Objects.requireNonNull(listener, "listener");
    }

    public void setErrorListener(Consumer<RuntimeException> listener) {
        errorListener = Objects.requireNonNull(listener, "listener");
    }

    public void setMonitoredErrorListener(
            BiConsumer<ThreadMonitor, RuntimeException> listener) {
        monitoredErrorListener = Objects.requireNonNull(listener, "listener");
    }

    public boolean isCurrentMonitor(ThreadMonitor candidate) {
        return monitor == candidate;
    }

    public synchronized void start() {
        if (refreshTask != null && !refreshTask.isCancelled()) {
            return;
        }
        scheduler.execute(this::captureAndPublish);
        refreshTask = scheduler.scheduleWithFixedDelay(
                this::captureAndPublish,
                REFRESH_INTERVAL_SECONDS,
                REFRESH_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    public synchronized void pause() {
        if (refreshTask != null) {
            refreshTask.cancel(false);
            refreshTask = null;
        }
    }

    public void refreshNow() {
        scheduler.execute(this::captureAndPublish);
    }

    public synchronized boolean isRunning() {
        return refreshTask != null && !refreshTask.isCancelled();
    }

    public synchronized void stopAndCloseMonitor() {
        pause();
        if (monitor instanceof AutoCloseable closeable) {
            monitorCloser.execute(() -> closeMonitor(
                    closeable, "Unable to close monitor resources."));
        }
    }

    private void captureAndPublish() {
        ThreadMonitor source = monitor;
        MonitoringSnapshot snapshot;
        try {
            snapshot = source.captureSnapshot();
        } catch (RuntimeException error) {
            if (monitor != source) {
                return;
            }
            logger.error("Unable to capture JVM monitoring snapshot.", error);
            pause();
            errorListener.accept(error);
            monitoredErrorListener.accept(source, error);
            return;
        }
        if (monitor == source) {
            snapshotListener.accept(snapshot);
            monitoredSnapshotListener.accept(source, snapshot);
        }
    }

    @Override
    public void close() {
        pause();
        scheduler.shutdownNow();
        if (monitor instanceof AutoCloseable closeable) {
            closeMonitor(closeable, "Unable to close monitor resources during shutdown.");
        }
        monitorCloser.shutdown();
        try {
            if (!monitorCloser.awaitTermination(6, TimeUnit.SECONDS)) {
                monitorCloser.shutdownNow();
                logger.error("Timed out while closing previous monitor resources.");
            }
        } catch (InterruptedException interrupted) {
            monitorCloser.shutdownNow();
            Thread.currentThread().interrupt();
            logger.error("Interrupted while closing previous monitor resources.", interrupted);
        }
    }

    private void closeMonitor(AutoCloseable closeable, String message) {
        try {
            closeable.close();
        } catch (Exception exception) {
            logger.warn(message, exception);
        }
    }
}
