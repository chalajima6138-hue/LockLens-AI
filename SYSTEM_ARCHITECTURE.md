# System Architecture

## Implemented layers

1. **Presentation** — JavaFX dashboard, monitoring and analysis pages, session history, settings,
   reports, and AI Assistant.
2. **Monitoring** — `MonitoringService` samples a `ThreadMonitor` asynchronously; the built-in
   monitors use `ThreadMXBean` for the LockLens JVM or local JMX for a JAR launched by the user.
3. **Persistence** — `AppDatabase` stores monitoring sessions and serialized snapshots in local
   SQLite and retrieves recent sessions and their latest snapshots.
4. **AI integration** — `AssistantContextFormatter` formats explicit snapshot fields and bounded
   thread details; `OpenAiAssistantService` sends an approved natural-language question, recent
   conversation, and application context to OpenAI. The dashboard gathers current and historical
   evidence before showing a per-request consent dialog.
5. **Reporting** — PDF and JSON exports use a selected historical snapshot when available,
   otherwise the latest current snapshot.

## Monitoring flow

`DashboardView` -> `MonitoringService` -> `ThreadMonitor` -> `JvmThreadMonitor` or
`JmxJvmMonitor` -> immutable `MonitoringSnapshot`.

The scheduler captures the current monitor every two seconds. Snapshots contain total and
per-state thread counts, lock ownership details, stack traces, uptime, and JVM-confirmed
deadlocks. The dashboard updates on the JavaFX application thread and persists snapshots to the
active local database session.

## AI context and data boundaries

The assistant can use up to the latest 10 conversation messages, the current snapshot and
monitoring target, recent in-memory activity events, and up to eight recent completed database
sessions with their latest snapshots. Historical records are labeled by session ID and kept
separate from current measurements. If a data source is unavailable, the context marks it
unavailable rather than substituting fabricated values.

Every external request requires user approval. The assistant may explain general Java concepts,
but application-specific monitoring values must come from supplied local evidence. See
[API_AND_AI_INTEGRATION.md](API_AND_AI_INTEGRATION.md) for the transmitted data and consent
details.

## Implemented limitations

The application monitors its own JVM or a Java JAR that it launches; it does not attach to an
arbitrary running process. Deadlock reporting is based on JVM-confirmed deadlocks. Lock-order
risk prediction, contention-duration measurement, lock-event instrumentation, and a persistent
alert-history store are not implemented.
