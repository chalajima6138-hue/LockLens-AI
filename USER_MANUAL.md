# User Manual

## Start the application

On Windows, run `.\mvnw.cmd javafx:run` from the project directory. LockLens AI samples its own
JVM every two seconds by default.

## Monitor a Java application

Use the Monitoring page to pause or resume sampling and request a manual refresh. The application
can also validate, launch, and monitor a Java application JAR through local JMX. It does not
attach to arbitrary running Java processes. The scope indicator identifies the current target.

## Read the dashboard

- **Overview** shows thread-state counts, a chart, and recent in-memory activity.
- **Threads** lists the sampled threads and their lock/stack details.
- **Lock Analysis** displays observed thread-to-lock relationships; it is not lock-order risk
  analysis.
- **Deadlock Analysis** reports cycles confirmed by the JVM. Ordinary waiting is not a confirmed
  deadlock.
- **Reports** lists recent sessions and lets you view their latest stored snapshot or export a
  selected/latest snapshot as PDF or JSON.

`BLOCKED`, `WAITING`, and `TIMED_WAITING` are separate JVM states. The dashboard's aggregate
Waiting value combines `WAITING` and `TIMED_WAITING`; it does not include `BLOCKED`.

## Ask the AI Assistant

Set `OPENAI_API_KEY` before starting the application. Ask questions naturally, including
follow-ups about earlier answers. The assistant receives current monitoring context, bounded
recent conversation history, and recent completed session data. When available, it also receives
the selected stored snapshot.

Before each external request, review the consent dialog. It shows the exact question, recent
conversation, and application context being sent to OpenAI. Cancel to send nothing. Conversation
history remains in memory for the current chat and can be removed with **Clear**.

If a snapshot or local database is unavailable, the assistant is told that the corresponding data
is unavailable. AI explanations are not JVM observations; confirmed measurements come from the
displayed snapshot and session records.
