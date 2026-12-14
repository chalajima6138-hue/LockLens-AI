# Developer Guide

## Structure

Production code is under `src/main/java/com/locklensai`, grouped by presentation, service, monitoring, and model responsibilities. JavaFX styles are in `src/main/resources/styles.css`; tests are under `src/test/java`.

## Conventions

- Keep UI concerns in presentation classes and monitoring/analysis logic out of controllers.
- Publish immutable snapshots across the monitoring/UI boundary.
- Do not update JavaFX controls from worker threads.
- Keep evidence-based observations distinct from later AI-generated advice.
- Never send source or monitoring data externally without explicit user approval.

## Commands

```powershell
.\mvnw.cmd test
.\mvnw.cmd javafx:run
```
