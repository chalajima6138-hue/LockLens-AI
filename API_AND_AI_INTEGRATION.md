# API and AI Integration

## Conversational assistant

The AI Assistant accepts natural-language questions and follow-ups. It sends the recent
conversation context, the current monitoring context, and recent completed monitoring-session
summaries to OpenAI so the model can answer both project questions and questions requiring
application data. The assistant retains up to 20 conversation messages in memory and sends the
most recent 10 with each approved request. Clearing the conversation removes that local context.

The model is instructed to distinguish observed evidence from explanations, preserve the
difference between `BLOCKED`, `WAITING`, and `TIMED_WAITING`, and avoid treating historical
sessions as the current session. It must not claim unimplemented capabilities or invent monitoring
data. AI-generated explanations remain distinct from JVM observations.

## Request data and privacy

Set `OPENAI_API_KEY` in the environment to enable requests. Before each request, the user sees an
approval dialog listing the exact current question, recent conversation messages, and application
context that will be sent. Nothing is sent if the dialog is cancelled.

The application context can include the current target name and process ID; the current snapshot's
timestamp, counts, thread names, lock owners, selected stack frames, and confirmed deadlock
details; up to eight recent completed session records and each session's latest snapshot; and the
short in-memory activity list. If the user has selected a stored session snapshot in the dashboard,
that selected snapshot and its session identity are also included. Thread names and stack frames
may contain application-specific details. The context does not include application source files.
Historical sessions are explicitly identified by session ID and kept separate from the current
snapshot.

The database and conversation history remain local unless the user approves an AI request.
Session history is read from the local SQLite database. The activity list is in-memory only; the
application does not maintain a separate alert-history store.

## Integration boundary

`OpenAiAssistantService` uses the Java HTTP Client and OpenAI Chat Completions endpoint. Provider
errors are surfaced without displaying raw provider response bodies. The service does not execute
model-generated actions or change the monitored application.
