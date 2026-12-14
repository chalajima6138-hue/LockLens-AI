# Testing Documentation

The monitor test verifies that `JvmThreadMonitor` returns a timestamp, a non-empty live thread snapshot, consistent state counts, non-negative uptime, and a non-negative confirmed-deadlock count. The service test verifies sampling occurs on the dedicated worker and manual refresh remains available while periodic monitoring is paused.

Run tests with `.\mvnw.cmd test`. The UI has not yet been covered by automated JavaFX interaction tests. Broader service, persistence, analysis, demo-isolation, and reporting tests will be added with those modules.
