# Security and Privacy

- Monitoring is performed locally against the LockLens JVM or a Java JAR that the user launches
  through the application using local JMX.
- Monitoring sessions and snapshots are stored in the user's local SQLite database.
- No source files are included in AI requests. Thread names, lock details, stack frames, session
  metadata, recent activity, and recent conversation may contain application-specific information.
- Each AI request requires user approval. The dialog displays the question, recent conversation,
  and exact local application context that will be sent to OpenAI. Cancelling sends nothing.
- `OPENAI_API_KEY` is read from the environment; the application does not persist the API key.
- AI-generated code is not executed, and the assistant does not perform actions on the monitored
  application.
- The dashboard's activity list is in memory only and is not a persistent alert store.
