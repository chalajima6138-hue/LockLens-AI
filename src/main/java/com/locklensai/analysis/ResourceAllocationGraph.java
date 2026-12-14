package com.locklensai.analysis;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record ResourceAllocationGraph(
        List<ThreadSnapshot> threads,
        List<Resource> resources,
        List<RequestEdge> requests,
        List<AssignmentEdge> assignments,
        Set<Long> confirmedDeadlockedThreadIds,
        List<NodeKey> confirmedCycle,
        List<NodeKey> possibleCycle,
        int omittedResourceCount) {
    private static final int MAX_RESOURCES = 24;
    private static final int MAX_IDLE_RESOURCES = 12;

    public ResourceAllocationGraph {
        threads = List.copyOf(threads);
        resources = List.copyOf(resources);
        requests = List.copyOf(requests);
        assignments = List.copyOf(assignments);
        confirmedDeadlockedThreadIds = Set.copyOf(confirmedDeadlockedThreadIds);
        confirmedCycle = List.copyOf(confirmedCycle);
        possibleCycle = List.copyOf(possibleCycle);
    }

    public static ResourceAllocationGraph fromSnapshot(MonitoringSnapshot snapshot) {
        Map<Long, ThreadSnapshot> threadsById = new LinkedHashMap<>();
        snapshot.threads().stream()
                .sorted(Comparator.comparingLong(ThreadSnapshot::threadId))
                .forEach(thread -> threadsById.put(thread.threadId(), thread));

        List<RequestEdge> observedRequests = snapshot.threads().stream()
                .filter(ResourceAllocationGraph::isResourceRequest)
                .filter(thread -> thread.lockName() != null && !thread.lockName().isBlank())
                .map(thread -> new RequestEdge(
                        thread.threadId(),
                        thread.lockName(),
                        thread.lockOwnerId(),
                        thread.state()))
                .sorted(Comparator.comparingLong(RequestEdge::threadId)
                        .thenComparing(RequestEdge::resourceId))
                .toList();

        Set<Long> requestedThreadIds = new LinkedHashSet<>();
        observedRequests.forEach(request -> {
            requestedThreadIds.add(request.threadId());
            if (request.ownerThreadId() >= 0
                    && threadsById.containsKey(request.ownerThreadId())) {
                requestedThreadIds.add(request.ownerThreadId());
            }
        });

        LinkedHashSet<String> observedResourceIds = new LinkedHashSet<>();
        observedRequests.forEach(request -> observedResourceIds.add(request.resourceId()));
        for (Long threadId : requestedThreadIds) {
            ThreadSnapshot thread = threadsById.get(threadId);
            if (thread != null) {
                thread.ownedLocks().forEach(observedResourceIds::add);
            }
        }

        if (observedRequests.isEmpty()) {
            for (ThreadSnapshot thread : threadsById.values()) {
                if (!thread.ownedLocks().isEmpty()) {
                    thread.ownedLocks().forEach(observedResourceIds::add);
                }
            }
        }

        int resourceLimit = observedRequests.isEmpty()
                ? MAX_IDLE_RESOURCES : MAX_RESOURCES;
        List<String> visibleResourceIds = observedResourceIds.stream()
                .limit(resourceLimit)
                .toList();
        Set<String> visibleResourceSet = Set.copyOf(visibleResourceIds);
        int omitted = Math.max(0, observedResourceIds.size() - visibleResourceIds.size());

        List<RequestEdge> requests = observedRequests.stream()
                .filter(request -> visibleResourceSet.contains(request.resourceId()))
                .toList();
        Set<Long> relevantThreads = new LinkedHashSet<>();
        requests.forEach(request -> {
            relevantThreads.add(request.threadId());
            if (request.ownerThreadId() >= 0
                    && threadsById.containsKey(request.ownerThreadId())) {
                relevantThreads.add(request.ownerThreadId());
            }
        });
        threadsById.values().stream()
                .filter(thread -> thread.ownedLocks().stream()
                        .anyMatch(visibleResourceSet::contains))
                .map(ThreadSnapshot::threadId)
                .forEach(relevantThreads::add);

        List<ThreadSnapshot> includedThreads = relevantThreads.stream()
                .map(threadsById::get)
                .filter(thread -> thread != null)
                .sorted(Comparator.comparingLong(ThreadSnapshot::threadId))
                .toList();
        List<Resource> resources = visibleResourceIds.stream()
                .map(id -> new Resource(id, id, hasConcreteInstanceId(id) ? 1 : 0))
                .toList();

        Set<AssignmentEdge> assignments = new LinkedHashSet<>();
        for (ThreadSnapshot thread : includedThreads) {
            for (String resourceId : thread.ownedLocks()) {
                if (visibleResourceSet.contains(resourceId)) {
                    assignments.add(new AssignmentEdge(resourceId, thread.threadId()));
                }
            }
        }
        for (RequestEdge request : requests) {
            if (request.ownerThreadId() >= 0
                    && threadsById.containsKey(request.ownerThreadId())) {
                assignments.add(new AssignmentEdge(
                        request.resourceId(), request.ownerThreadId()));
            }
        }

        Set<Long> deadlockedIds = snapshot.deadlockedThreadDetails().stream()
                .map(ThreadSnapshot::threadId)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
        List<NodeKey> cycle = findCycle(requests, deadlockedIds);
        List<NodeKey> possibleCycle = cycle.isEmpty()
                ? findCycle(requests, null) : List.of();
        return new ResourceAllocationGraph(
                includedThreads,
                resources,
                requests,
                List.copyOf(assignments),
                deadlockedIds,
                cycle,
                possibleCycle,
                omitted);
    }

    private static boolean isResourceRequest(ThreadSnapshot thread) {
        return "BLOCKED".equals(thread.state()) || thread.lockOwnerId() >= 0;
    }

    private static boolean hasConcreteInstanceId(String resourceId) {
        return resourceId.lastIndexOf('@') > 0;
    }

    private static List<NodeKey> findCycle(
            List<RequestEdge> requests, Set<Long> allowedThreadIds) {
        if (allowedThreadIds != null && allowedThreadIds.size() < 2) {
            return List.of();
        }
        Map<Long, RequestEdge> requestByThread = new LinkedHashMap<>();
        requests.forEach(request -> requestByThread.put(request.threadId(), request));
        Set<Long> starts = allowedThreadIds == null
                ? requestByThread.keySet() : allowedThreadIds;
        for (Long start : starts) {
            List<NodeKey> path = new ArrayList<>();
            Map<Long, Integer> seenThreads = new LinkedHashMap<>();
            long current = start;
            while (allowedThreadIds == null || allowedThreadIds.contains(current)) {
                Integer previousIndex = seenThreads.putIfAbsent(current, path.size());
                if (previousIndex != null) {
                    return List.copyOf(path.subList(previousIndex, path.size()));
                }
                path.add(NodeKey.thread(current));
                RequestEdge request = requestByThread.get(current);
                if (request == null || request.ownerThreadId() < 0
                        || (allowedThreadIds != null
                                && !allowedThreadIds.contains(request.ownerThreadId()))) {
                    break;
                }
                path.add(NodeKey.resource(request.resourceId()));
                current = request.ownerThreadId();
            }
        }
        return List.of();
    }

    public boolean hasConfirmedDeadlock() {
        return !confirmedDeadlockedThreadIds.isEmpty();
    }

    public record Resource(String id, String displayName, int instanceCount) {
    }

    public record RequestEdge(
            long threadId, String resourceId, long ownerThreadId, String threadState) {
    }

    public record AssignmentEdge(String resourceId, long threadId) {
    }

    public record NodeKey(NodeType type, String id) {
        public static NodeKey thread(long threadId) {
            return new NodeKey(NodeType.THREAD, Long.toString(threadId));
        }

        public static NodeKey resource(String resourceId) {
            return new NodeKey(NodeType.RESOURCE, resourceId);
        }
    }

    public enum NodeType {
        THREAD,
        RESOURCE
    }
}
