# Project Overview

LockLens AI is a local-first JavaFX desktop application for observing JVM thread and lock state.
It can monitor its own JVM or start a Java application JAR and connect to that process through
local JMX. The dashboard presents thread-state counts, thread and lock details, observed lock
relationships, and deadlocks confirmed by the JVM.

Monitoring sessions and snapshots are stored in local SQLite. The Reports page provides recent
session history and PDF/JSON snapshot exports. The optional AI Assistant answers natural-language
questions about Java concepts, the implementation, and monitoring evidence. It uses recent chat
context and local runtime/history data; each external OpenAI request requires user approval.

The application does not attach to arbitrary running JVMs, predict deadlocks, measure lock-order
risk or contention duration, or persist a separate alert history. See
[DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md) for implemented and unavailable capabilities.
