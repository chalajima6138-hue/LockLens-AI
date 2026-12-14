package com.locklensai.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResourceAllocationGraphTest {
    @Test
    void buildsAccurateRequestsAssignmentsAndOnlyMarksEngineConfirmedCycles() {
        ThreadSnapshot first = thread(
                11, "worker-one", "BLOCKED", "Lock-B@b", 22,
                List.of("Lock-A@a"));
        ThreadSnapshot second = thread(
                22, "worker-two", "BLOCKED", "Lock-A@a", 11,
                List.of("Lock-B@b"));
        MonitoringSnapshot confirmed = snapshot(
                List.of(first, second), List.of(first, second));

        ResourceAllocationGraph graph = ResourceAllocationGraph.fromSnapshot(confirmed);

        assertEquals(2, graph.requests().size());
        assertTrue(graph.assignments().contains(
                new ResourceAllocationGraph.AssignmentEdge("Lock-A@a", 11)));
        assertTrue(graph.assignments().contains(
                new ResourceAllocationGraph.AssignmentEdge("Lock-B@b", 22)));
        assertEquals(4, graph.confirmedCycle().size());
        assertTrue(graph.hasConfirmedDeadlock());

        ResourceAllocationGraph possibleOnly = ResourceAllocationGraph.fromSnapshot(
                snapshot(List.of(first, second), List.of()));
        assertFalse(possibleOnly.hasConfirmedDeadlock());
        assertTrue(possibleOnly.confirmedCycle().isEmpty());
        assertEquals(4, possibleOnly.possibleCycle().size());
    }

    @Test
    void excludesWaitNotifyWithoutOwnerAndHandlesKnownBlockedWaitAndEmptyLocks() {
        ThreadSnapshot waitingOnCondition =
                thread(1, "condition-waiter", "WAITING", "ConditionObject@c", -1, List.of());
        ThreadSnapshot blockedUnknownOwner =
                thread(2, "blocked-without-owner", "BLOCKED", "Monitor@m", -1, List.of());
        ThreadSnapshot noLock = thread(3, "idle", "RUNNABLE", null, -1, List.of());

        ResourceAllocationGraph graph = ResourceAllocationGraph.fromSnapshot(
                snapshot(List.of(waitingOnCondition, blockedUnknownOwner, noLock), List.of()));

        assertEquals(1, graph.requests().size());
        assertEquals(2, graph.requests().get(0).threadId());
        assertEquals(-1, graph.requests().get(0).ownerThreadId());
        assertEquals("Monitor@m", graph.resources().get(0).id());
        assertTrue(graph.assignments().isEmpty());
    }

    @Test
    void showsRealOwnershipWithoutWaitersAndSupportsMultipleDistinctInstances() {
        ThreadSnapshot owner = thread(
                5, "resource-owner", "RUNNABLE", null, -1,
                List.of("Lock@instance-one", "Lock@instance-two"));
        ResourceAllocationGraph graph = ResourceAllocationGraph.fromSnapshot(
                snapshot(List.of(owner), List.of()));

        assertEquals(2, graph.resources().size());
        assertEquals(2, graph.assignments().size());
        assertTrue(graph.resources().stream()
                .allMatch(resource -> resource.instanceCount() == 1));
    }

    @Test
    void oldSnapshotsWithoutOwnedLockFieldRemainReadable() {
        ThreadSnapshot thread =
                thread(1, "old-data", "RUNNABLE", null, -1, List.of());
        assertTrue(thread.ownedLocks().isEmpty());
    }

    private static ThreadSnapshot thread(
            long id, String name, String state, String lockName,
            long ownerId, List<String> ownedLocks) {
        return new ThreadSnapshot(
                id, name, state, lockName, ownerId,
                ownerId < 0 ? null : "owner-" + ownerId,
                List.of(), ownedLocks);
    }

    private static MonitoringSnapshot snapshot(
            List<ThreadSnapshot> threads, List<ThreadSnapshot> deadlocked) {
        return new MonitoringSnapshot(
                Instant.now(), threads.size(), 0, threads.size(), 0, 0,
                deadlocked.size(), 0, threads, deadlocked);
    }
}
