package com.locklensai.monitoring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.locklensai.analysis.ResourceAllocationGraph;
import com.locklensai.model.MonitoringSnapshot;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JmxJvmMonitorTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void launchesAndMonitorsARealChildJvmIncludingItsConfirmedDeadlock() throws Exception {
        Path jar = buildDeadlockingJar();
        JmxJvmMonitor monitor = JmxJvmMonitor.launch(jar.toFile());
        try {
            assertTrue(monitor.isRunning());
            assertTrue(monitor.processId() > 0);

            Thread.sleep(150);
            MonitoringSnapshot snapshot = monitor.captureSnapshot();

            assertNotNull(snapshot.capturedAt());
            assertTrue(snapshot.totalThreads() > 0);
            assertTrue(snapshot.threads().stream()
                    .anyMatch(thread -> thread.threadName().equals("external-deadlock-a")));
            assertTrue(snapshot.deadlockedThreads() >= 2);
            assertTrue(snapshot.deadlockedThreadDetails().stream()
                    .anyMatch(thread -> thread.threadName().equals("external-deadlock-b")));
            assertTrue(snapshot.deadlockedThreadDetails().stream()
                    .allMatch(thread -> !thread.ownedLocks().isEmpty()));
            ResourceAllocationGraph graph = ResourceAllocationGraph.fromSnapshot(snapshot);
            assertEquals(2, graph.confirmedDeadlockedThreadIds().size());
            assertEquals(4, graph.confirmedCycle().size());
        } finally {
            monitor.close();
        }
        assertFalse(monitor.isRunning());
    }

    private Path buildDeadlockingJar() throws Exception {
        Path source = temporaryDirectory.resolve("ExternalDeadlock.java");
        Path classes = Files.createDirectory(temporaryDirectory.resolve("classes"));
        Files.writeString(source, """
                import java.util.concurrent.CountDownLatch;

                public class ExternalDeadlock {
                    public static void main(String[] args) throws Exception {
                        Object first = new Object();
                        Object second = new Object();
                        CountDownLatch bothLocked = new CountDownLatch(2);
                        Thread a = new Thread(() -> {
                            synchronized (first) {
                                bothLocked.countDown();
                                await(bothLocked);
                                synchronized (second) { }
                            }
                        }, "external-deadlock-a");
                        Thread b = new Thread(() -> {
                            synchronized (second) {
                                bothLocked.countDown();
                                await(bothLocked);
                                synchronized (first) { }
                            }
                        }, "external-deadlock-b");
                        a.start();
                        b.start();
                        new CountDownLatch(1).await();
                    }

                    private static void await(CountDownLatch latch) {
                        try {
                            latch.await();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
                """);

        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Tests require a JDK with the Java compiler.");
        assertTrue(compiler.run(null, null, null,
                "-d", classes.toString(), source.toString()) == 0,
                "The external monitor fixture should compile.");

        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "ExternalDeadlock");
        Path jar = temporaryDirectory.resolve("external-deadlock.jar");
        try (OutputStream output = Files.newOutputStream(jar);
             JarOutputStream jarOutput = new JarOutputStream(output, manifest)) {
            jarOutput.putNextEntry(new JarEntry("ExternalDeadlock.class"));
            jarOutput.write(Files.readAllBytes(classes.resolve("ExternalDeadlock.class")));
            jarOutput.closeEntry();
        }
        return jar;
    }
}
