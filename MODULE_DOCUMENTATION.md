# Module Documentation

## Implemented

- `com.locklensai.LockLensApplication`: JavaFX application lifecycle and stage setup.
- `com.locklensai.presentation.DashboardView`: dark dashboard, status, metrics, chart, recent session events, and monitoring controls.
- `com.locklensai.service.MonitoringService`: periodic sampling, manual refresh, pause/resume, error reporting, and scheduler lifecycle.
- `com.locklensai.monitoring.ThreadMonitor`: monitor abstraction.
- `com.locklensai.monitoring.JvmThreadMonitor`: current-process thread snapshots and confirmed deadlock count from `ThreadMXBean`.
- `com.locklensai.model.MonitoringSnapshot`: immutable monitoring result.

## Planned, not implemented

Lock instrumentation/agent, lock-order analysis, contention analysis, SQLite repositories, external AI integration, report export, thread inspector, graph/timeline replay, and isolated demo processes.
