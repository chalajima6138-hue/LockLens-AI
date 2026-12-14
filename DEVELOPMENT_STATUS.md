# Development Status

## Implemented

- JavaFX dashboard with Overview, Monitoring, Threads, Lock Analysis, Deadlock Analysis,
  AI Assistant, Reports, and Settings pages.
- Periodic thread snapshots from the LockLens JVM or a Java JAR launched through the application
  and monitored over local JMX.
- Thread-state counts, lock ownership, stack details, observed lock relationships, and confirmed
  JVM deadlock reporting.
- Pause, resume, manual refresh, and in-memory activity events.
- Local SQLite monitoring sessions and snapshots, plus recent-session browsing and latest
  snapshot retrieval.
- PDF and JSON snapshot export.
- OpenAI-backed conversational assistance with recent-turn context, current and historical
  monitoring context, per-request user approval, and surfaced provider errors.
- Tests for monitoring, persistence, and AI request behavior.

## Not implemented

- Attaching to arbitrary already-running JVMs.
- Java-agent lock-event instrumentation, lock-order risk analysis, contention-duration
  measurement, or deadlock prediction.
- Persistent alert history; the visible activity list is in memory only.
- Source-code inspection or automatic modification of monitored applications.
- Automated JavaFX UI tests.

## Verification

Run `.\mvnw.cmd test` from Windows PowerShell to execute the test suite.
