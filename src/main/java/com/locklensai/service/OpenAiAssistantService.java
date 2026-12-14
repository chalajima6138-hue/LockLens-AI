package com.locklensai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Supplier;

public final class OpenAiAssistantService {
    private static final URI ENDPOINT =
            URI.create("https://api.openai.com/v1/chat/completions");
    private static final String MODEL = "gpt-4o-mini";
    private static final int MAX_RATE_LIMIT_RETRIES = 1;
    private static final Duration MAX_RETRY_DELAY = Duration.ofSeconds(5);

    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Supplier<String> apiKeySupplier;
    private final URI endpoint;

    public OpenAiAssistantService() {
        this(System::getenv, ENDPOINT);
    }

    OpenAiAssistantService(Supplier<Map<String, String>> environment, URI endpoint) {
        this(() -> environment.get().get("OPENAI_API_KEY"), endpoint, true);
    }

    OpenAiAssistantService(Supplier<String> apiKeySupplier, URI endpoint, boolean directKey) {
        this.apiKeySupplier = Objects.requireNonNull(apiKeySupplier, "apiKeySupplier");
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public boolean isConfigured() {
        String key = apiKeySupplier.get();
        return key != null && !key.isBlank();
    }

    public String explain(String question, String evidence) throws AiAssistantException {
        return explain(question, evidence, List.of());
    }

    public String explain(String question, String evidence, List<ConversationTurn> history)
            throws AiAssistantException {
        String apiKey = apiKeySupplier.get();
        if (apiKey == null || apiKey.isBlank()) {
            throw new AiAssistantException(
                    "Set the OPENAI_API_KEY environment variable before using AI assistance.");
        }

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content",
                "You are the conversational assistant built into LockLens AI, a JavaFX desktop "
                        + "application for observing Java concurrency. Understand the user's "
                        + "meaning, wording, references to earlier turns, and multiple requests; "
                        + "do not require command phrases or exact keywords. Use recent conversation "
                        + "to resolve follow-ups such as 'why is this happening?', 'the previous "
                        + "one', and requests to rephrase. Explain concepts and troubleshoot "
                        + "naturally, using clear beginner-friendly language when appropriate.\n\n"
                        + "Verified implementation facts: the dashboard samples either the "
                        + "LockLens JVM or a Java JAR that the user explicitly launches through "
                        + "the app; external monitoring uses local JMX. ThreadMXBean snapshots "
                        + "contain total, RUNNABLE, BLOCKED, WAITING, and TIMED_WAITING counts, "
                        + "thread/lock-owner details, stack traces, uptime, and JVM-confirmed "
                        + "deadlocks. Sampling normally runs every two seconds and can be paused. "
                        + "SQLite stores monitoring sessions and snapshots locally in the user's "
                        + "home directory under .locklensai/locklens.db. The database records "
                        + "session metadata and serialized snapshots associated with a session ID. "
                        + "The dashboard can show recent sessions and their latest stored "
                        + "snapshots. PDF and JSON snapshot reports are available. The Settings "
                        + "page displays AI and database availability. The AI request uses OpenAI "
                        + "only after the user approves that request.\n\n"
                        + "Important limitations: BLOCKED, WAITING, and TIMED_WAITING are distinct "
                        + "states. The dashboard's aggregate 'Waiting' display combines WAITING and "
                        + "TIMED_WAITING, but preserve their separate counts when answering. "
                        + "Deadlock detection reports cycles confirmed by the JVM; it does not "
                        + "predict deadlocks or measure lock-order risk, contention duration, or "
                        + "future behavior. The app does not attach to arbitrary running JVMs, "
                        + "instrument lock events, retain a separate alert-history store, or "
                        + "persist the short in-memory activity list. Do not claim planned or "
                        + "unavailable features are implemented.\n\n"
                        + "Grounding rules: use the supplied application context as the sole "
                        + "source for LockLens monitoring numbers, errors, alerts, and session "
                        + "history. For a requested count, use the matching explicitly named "
                        + "count; never substitute total threads for BLOCKED threads or combine "
                        + "states unless the user asks for the dashboard's aggregate WAITING "
                        + "value. Never invent or estimate monitoring values. Keep the current "
                        + "snapshot separate from each historical session and cite its timestamp "
                        + "and session identifier when available. If data is absent or unavailable, "
                        + "say so. Clearly distinguish observed facts from possible explanations "
                        + "and advice. You may answer general programming questions accurately; "
                        + "when something is outside LockLens, say it is general knowledge."));
        if (history != null) {
            List<ConversationTurn> validHistory = history.stream()
                    .filter(Objects::nonNull)
                    .filter(turn -> turn.content() != null && !turn.content().isBlank())
                    .toList();
            int firstRecentTurn = Math.max(0, validHistory.size() - 10);
            List<ConversationTurn> recentHistory =
                    validHistory.subList(firstRecentTurn, validHistory.size());
            for (ConversationTurn turn : recentHistory) {
                String role = "assistant".equalsIgnoreCase(turn.role()) ? "assistant" : "user";
                messages.add(Map.of("role", role, "content", turn.content()));
            }
        }
        messages.add(Map.of("role", "user", "content",
                "Question:\n" + question
                        + "\n\nCurrent monitoring evidence:\n"
                        + (evidence == null || evidence.isBlank()
                                ? "No monitoring snapshot is currently available."
                                : evidence)));
        Map<String, Object> body = Map.of(
                "model", MODEL,
                "messages", messages,
                "temperature", 0.3);
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(endpoint)
                    .timeout(Duration.ofSeconds(45))
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
        } catch (IOException exception) {
            throw new AiAssistantException("Unable to prepare the AI request.", exception);
        }

        HttpResponse<String> response = sendWithRateLimitRetry(request);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw responseException(response);
        }
        try {
            JsonNode content = mapper.readTree(response.body())
                    .path("choices").path(0).path("message").path("content");
            if (!content.isTextual() || content.asText().isBlank()) {
                throw new AiAssistantException(
                        "OpenAI returned an empty or unexpected response.");
            }
            return content.asText();
        } catch (IOException exception) {
            throw new AiAssistantException(
                    "OpenAI returned a response that could not be read.", exception);
        }
    }

    private HttpResponse<String> sendWithRateLimitRetry(HttpRequest request)
            throws AiAssistantException {
        for (int attempt = 0; ; attempt++) {
            HttpResponse<String> response;
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AiAssistantException("The AI request was interrupted.", exception);
            } catch (IOException exception) {
                throw new AiAssistantException(
                        "Could not connect to OpenAI. Check your network connection and retry.",
                        exception);
            }
            if (response.statusCode() != 429) {
                return response;
            }

            ApiError error = parseApiError(response.body());
            if (isExhaustedQuota(error)) {
                throw new AiAssistantException(
                        "AI assistance is temporarily unavailable because your OpenAI API "
                                + "credits are exhausted. Add API credits to continue.");
            }
            if (!isRateLimit(error)) {
                throw new AiAssistantException(
                        "OpenAI returned HTTP 429. Check the API quota and rate-limit status.");
            }
            if (attempt >= MAX_RATE_LIMIT_RETRIES) {
                throw new AiAssistantException(
                        "OpenAI is temporarily rate-limiting requests. Wait briefly and retry.");
            }
            pauseBeforeRetry(response);
        }
    }

    private AiAssistantException responseException(HttpResponse<String> response) {
        return switch (response.statusCode()) {
            case 401 -> new AiAssistantException(
                    "OpenAI authentication failed. The API key is missing, invalid, or unauthorized.");
            case 403 -> new AiAssistantException(
                    "This OpenAI account or API key does not have permission to use the requested resource.");
            case 404 -> new AiAssistantException(
                    "The configured OpenAI model or endpoint could not be found.");
            default -> new AiAssistantException(
                    "OpenAI request failed with HTTP " + response.statusCode() + ".");
        };
    }

    private ApiError parseApiError(String responseBody) {
        try {
            JsonNode error = mapper.readTree(responseBody).path("error");
            return new ApiError(
                    error.path("code").asText(""),
                    error.path("type").asText(""),
                    error.path("message").asText(""));
        } catch (IOException exception) {
            return new ApiError("", "", "");
        }
    }

    private boolean isExhaustedQuota(ApiError error) {
        String details = (error.code() + " " + error.type() + " " + error.message())
                .toLowerCase();
        return details.contains("insufficient_quota")
                || details.contains("credit_balance_exhausted")
                || details.contains("billing_hard_limit")
                || details.contains("credits are exhausted")
                || details.contains("credit balance is exhausted");
    }

    private boolean isRateLimit(ApiError error) {
        String details = (error.code() + " " + error.type() + " " + error.message())
                .toLowerCase();
        return details.contains("rate_limit") || details.contains("rate limit");
    }

    private void pauseBeforeRetry(HttpResponse<String> response) throws AiAssistantException {
        Duration delay = Duration.ofSeconds(1);
        String retryAfter = response.headers().firstValue("Retry-After").orElse("");
        try {
            long seconds = Long.parseLong(retryAfter);
            delay = Duration.ofSeconds(Math.max(0, Math.min(seconds, MAX_RETRY_DELAY.toSeconds())));
        } catch (NumberFormatException ignored) {
            // Use the bounded default delay when Retry-After is absent or not numeric.
        }
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AiAssistantException("The AI request was interrupted.", exception);
        }
    }

    private record ApiError(String code, String type, String message) {
    }

    public record ConversationTurn(String role, String content) {
    }

    public static final class AiAssistantException extends Exception {
        public AiAssistantException(String message) {
            super(message);
        }

        public AiAssistantException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
