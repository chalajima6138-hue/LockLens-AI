package com.locklensai.monitoring;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;

public final class JmxJvmMonitor implements ThreadMonitor, AutoCloseable {
    private final Process process;
    private final String applicationName;
    private final JMXConnector connector;
    private final ThreadMXBean threadBean;
    private final RuntimeMXBean runtimeBean;
    private final long startedAtNanos = System.nanoTime();

    private JmxJvmMonitor(Process process, String applicationName, JMXConnector connector,
                          ThreadMXBean threadBean, RuntimeMXBean runtimeBean) {
        this.process = process;
        this.applicationName = applicationName;
        this.connector = connector;
        this.threadBean = threadBean;
        this.runtimeBean = runtimeBean;
    }

    public static JmxJvmMonitor launch(java.io.File jarFile) throws Exception {
        if (!jarFile.isFile() || !jarFile.canRead() || jarFile.length() == 0) {
            throw new IllegalArgumentException("The selected JAR is not readable.");
        }
        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(jarFile)) {
            if (jar.getManifest() == null
                    || jar.getManifest().getMainAttributes()
                            .getValue(java.util.jar.Attributes.Name.MAIN_CLASS) == null
                    || jar.getManifest().getMainAttributes()
                            .getValue(java.util.jar.Attributes.Name.MAIN_CLASS).isBlank()) {
                throw new IllegalArgumentException(
                        "The selected JAR does not declare a Main-Class.");
            }
        }

        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }

        String javaExecutable = System.getProperty("java.home")
                + java.io.File.separator + "bin" + java.io.File.separator
                + (System.getProperty("os.name").toLowerCase().contains("win")
                        ? "java.exe" : "java");
        ProcessBuilder builder = new ProcessBuilder(
                javaExecutable,
                "-Dcom.sun.management.jmxremote",
                "-Dcom.sun.management.jmxremote.local.only=true",
                "-Dcom.sun.management.jmxremote.host=127.0.0.1",
                "-Dcom.sun.management.jmxremote.authenticate=false",
                "-Dcom.sun.management.jmxremote.ssl=false",
                "-Dcom.sun.management.jmxremote.port=" + port,
                "-Dcom.sun.management.jmxremote.rmi.port=" + port,
                "-Dcom.sun.management.jmxremote.registry.ssl=false",
                "-Djava.rmi.server.hostname=127.0.0.1",
                "-jar",
                jarFile.getAbsolutePath());
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        Process process = builder.start();

        JMXConnector connector = null;
        try {
            JMXServiceURL url = new JMXServiceURL(
                    "service:jmx:rmi:///jndi/rmi://127.0.0.1:" + port + "/jmxrmi");
            long deadline = System.nanoTime() + 20_000_000_000L;
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) {
                    throw new IllegalStateException(
                            "The Java application exited before JMX monitoring became available.");
                }
                try {
                    connector = JMXConnectorFactory.connect(url, null);
                    break;
                } catch (Exception exception) {
                    if (System.nanoTime() >= deadline) {
                        throw new IllegalStateException(
                                "The Java application started, but JMX monitoring did not become available.",
                                exception);
                    }
                }
                Thread.sleep(150);
            }
            if (connector == null) {
                throw new IllegalStateException(
                        "The Java application started, but JMX monitoring did not become available.");
            }

            ThreadMXBean threadBean = ManagementFactory.newPlatformMXBeanProxy(
                    connector.getMBeanServerConnection(),
                    ManagementFactory.THREAD_MXBEAN_NAME,
                    ThreadMXBean.class);
            RuntimeMXBean runtimeBean = ManagementFactory.newPlatformMXBeanProxy(
                    connector.getMBeanServerConnection(),
                    ManagementFactory.RUNTIME_MXBEAN_NAME,
                    RuntimeMXBean.class);
            JmxJvmMonitor monitor = new JmxJvmMonitor(
                    process, jarFile.getName(), connector, threadBean, runtimeBean);
            monitor.captureSnapshot();
            return monitor;
        } catch (Exception exception) {
            if (connector != null) {
                try {
                    connector.close();
                } catch (Exception closeError) {
                    exception.addSuppressed(closeError);
                }
            }
            if (process.isAlive()) {
                process.destroy();
                try {
                    if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                    }
                } catch (InterruptedException interrupted) {
                    process.destroyForcibly();
                    Thread.currentThread().interrupt();
                    exception.addSuppressed(interrupted);
                }
            }
            throw exception;
        }
    }

    public boolean isRunning() {
        return process.isAlive();
    }

    public long processId() {
        return process.pid();
    }

    public String applicationName() {
        return applicationName;
    }

    public void onExit(Runnable listener) {
        process.onExit().thenRun(listener);
    }

    @Override
    public MonitoringSnapshot captureSnapshot() {
        if (!process.isAlive()) {
            throw new IllegalStateException("The monitored Java application is no longer running.");
        }

        long[] deadlockedIds;
        try {
            deadlockedIds = threadBean.findDeadlockedThreads();
        } catch (UnsupportedOperationException exception) {
            deadlockedIds = null;
        }
        ThreadInfo[] infos = threadBean.dumpAllThreads(
                threadBean.isObjectMonitorUsageSupported(),
                threadBean.isSynchronizerUsageSupported());
        int runnable = 0;
        int blocked = 0;
        int waiting = 0;
        int timedWaiting = 0;
        List<ThreadSnapshot> threads = new ArrayList<>();
        for (ThreadInfo info : infos) {
            if (info == null) {
                continue;
            }
            switch (info.getThreadState()) {
                case RUNNABLE -> runnable++;
                case BLOCKED -> blocked++;
                case WAITING -> waiting++;
                case TIMED_WAITING -> timedWaiting++;
                case NEW, TERMINATED -> {
                }
            }
            threads.add(toSnapshot(info));
        }

        Set<Long> deadlockedIdSet = deadlockedIds == null
                ? Set.of()
                : new HashSet<>(Arrays.stream(deadlockedIds).boxed().toList());
        List<ThreadSnapshot> deadlockedDetails = threads.stream()
                .filter(thread -> deadlockedIdSet.contains(thread.threadId()))
                .toList();

        return new MonitoringSnapshot(
                Instant.now(),
                threads.size(),
                runnable,
                blocked,
                waiting,
                timedWaiting,
                deadlockedDetails.size(),
                runtimeBean.getUptime(),
                threads,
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
                thread.getLockName(),
                thread.getLockOwnerId(),
                thread.getLockOwnerName(),
                stackTrace,
                List.copyOf(ownedLocks));
    }

    @Override
    public void close() {
        try {
            connector.close();
        } catch (Exception ignored) {
        }
        if (process.isAlive()) {
            process.destroy();
            try {
                if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException interrupted) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
    }
}
