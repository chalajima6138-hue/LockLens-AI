# Requirements

## Product requirements

The target product requirements are listed in the master project brief: live thread monitoring; lock tracking; confirmed deadlock detection; cautious lock-order risk analysis; contention evidence; opt-in AI explanations; graph/timeline visualization; JSON/PDF reports; and isolated demo scenarios.

## Initial-phase acceptance

- Launch a JavaFX desktop window using Java 25 and JavaFX 25.
- Display actual counts sampled from the current JVM rather than demonstration values.
- Identify confirmed deadlocks using `ThreadMXBean.findDeadlockedThreads()`.
- Support pause, resume, and immediate refresh.
- Keep monitoring work off the JavaFX thread.
- Clearly disclose that external JVM monitoring and planned metrics are not yet available.

## Not yet satisfied

All target requirements outside the initial-phase acceptance criteria remain planned. See [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md).
