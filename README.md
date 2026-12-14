# LockLens AI

LockLens AI is a local-first JavaFX desktop application for observing Java thread and lock
behavior, reviewing confirmed JVM deadlocks, and explaining monitoring evidence through an
optional conversational AI assistant.

## Features

- Monitor the LockLens JVM or launch and monitor a Java application JAR through local JMX.
- View thread-state counts, individual thread details, and JVM-confirmed deadlocks.
- Explore an interactive Resource Allocation Graph built from observed thread/lock data;
  inspect live or historical snapshots, select nodes, pan and zoom, and run a separate
  five-step simulated teaching example.
- Pause and resume monitoring; snapshots are sampled every two seconds while monitoring runs.
- Store monitoring sessions and snapshots in local SQLite; review recent sessions and their
  latest snapshots.
- Export the selected or latest snapshot as PDF or JSON.
- Ask natural-language questions about Java concurrency, LockLens AI, and available monitoring
  evidence. AI requests use OpenAI and require per-request approval.

The assistant requires an `OPENAI_API_KEY` environment variable. The approval dialog lists the
question, recent conversation, and local application context that will be sent externally. See
[API_AND_AI_INTEGRATION.md](API_AND_AI_INTEGRATION.md) for privacy details.

## Requirements

- JDK 25
- Maven 3.9.9 via the included Maven Wrapper

## Run

On Windows:

```powershell
.\mvnw.cmd javafx:run
```

Run the test suite:

```powershell
.\mvnw.cmd test
```

Lock-order risk prediction, contention-duration measurement, lock-event instrumentation,
arbitrary running-JVM attachment, and persistent alert history are not implemented. See
[DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md) for the verified implementation status.
