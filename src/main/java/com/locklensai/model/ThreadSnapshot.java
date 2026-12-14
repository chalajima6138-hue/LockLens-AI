package com.locklensai.model;

import java.util.List;

public record ThreadSnapshot(
        long threadId,
        String threadName,
        String state,
        String lockName,
        long lockOwnerId,
        String lockOwnerName,
        List<String> stackTrace,
        List<String> ownedLocks) {
    public ThreadSnapshot {
        stackTrace = List.copyOf(stackTrace);
        ownedLocks = ownedLocks == null ? List.of() : List.copyOf(ownedLocks);
    }

    public ThreadSnapshot(
            long threadId,
            String threadName,
            String state,
            String lockName,
            long lockOwnerId,
            String lockOwnerName,
            List<String> stackTrace) {
        this(threadId, threadName, state, lockName, lockOwnerId, lockOwnerName,
                stackTrace, List.of());
    }
}
