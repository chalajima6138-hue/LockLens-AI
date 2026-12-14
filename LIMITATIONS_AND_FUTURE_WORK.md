# Limitations and Future Work

## Current limitations

- Monitoring is limited to the LockLens JVM or a Java JAR that LockLens launches; arbitrary
  already-running JVMs are not attached.
- Deadlock detection reports only cycles confirmed by the JVM. Future deadlocks are not predicted.
- Lock-order risk, contention duration, and lock acquisition/release events are not measured.
- The recent activity list is in-memory and is not a persistent alert history.
- The AI Assistant requires `OPENAI_API_KEY` and explicit approval for each external request.
- The AI Assistant receives bounded recent chat history, current thread evidence, and up to eight
  recent completed sessions with their latest snapshots; it does not search source files or the
  full database history.
- Automated JavaFX UI tests are not included.

## Possible future work

Potential additions include safe attachment to other JVMs, optional Java-agent instrumentation,
bounded lock-event capture, richer time-series analysis, database search across full history, and
automated UI tests. These capabilities are not implemented today.
