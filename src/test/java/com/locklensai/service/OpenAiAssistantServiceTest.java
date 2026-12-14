package com.locklensai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class OpenAiAssistantServiceTest {
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsQuestionAndEvidenceAndReturnsTheActualResponse() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        startServer(exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200,
                    "{\"choices\":[{\"message\":{\"content\":\"Use a thread dump.\"}}]}");
        });

        String answer = service().explain(
                "Why is worker-1 blocked?", "Blocked: 1\nworker-1 waits on monitor-7");

        assertEquals("Use a thread dump.", answer);
        assertEquals("Bearer test-key", authorization.get());
        assertTrue(requestBody.get().contains("Why is worker-1 blocked?"));
        assertTrue(requestBody.get().contains("worker-1 waits on monitor-7"));
    }

    @Test
    void includesRelevantConversationHistoryInTheApiRequest() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        startServer(exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            respond(exchange, 200,
                    "{\"choices\":[{\"message\":{\"content\":\"The same thread is still blocked.\"}}]}");
        });

        String answer = service().explain(
                "Why did it become blocked?",
                "Latest snapshot: 1 BLOCKED thread",
                java.util.List.of(
                        new OpenAiAssistantService.ConversationTurn("user", "What is worker-1?"),
                        new OpenAiAssistantService.ConversationTurn(
                                "assistant", "worker-1 is a named application thread.")));

        assertEquals("The same thread is still blocked.", answer);
        assertTrue(requestBody.get().contains("worker-1"));
        assertTrue(requestBody.get().contains("Why did it become blocked?"));
    }

    @Test
    void sendsTheMostRecentConversationTurnsRatherThanTheOldestOnes() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        startServer(exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            respond(exchange, 200,
                    "{\"choices\":[{\"message\":{\"content\":\"Recent context received.\"}}]}");
        });

        var history = java.util.stream.IntStream.range(0, 12)
                .mapToObj(index -> new OpenAiAssistantService.ConversationTurn(
                        "user", "history-message-" + index))
                .toList();

        service().explain("Follow up", "Current evidence", history);

        assertFalse(requestBody.get().contains("history-message-0"));
        assertFalse(requestBody.get().contains("history-message-1\""));
        assertTrue(requestBody.get().contains("history-message-2"));
        assertTrue(requestBody.get().contains("history-message-11"));
    }

    @Test
    void reportsExhaustedCreditsWithoutRetryingOrExposingRawResponse() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        startServer(exchange -> {
            requests.incrementAndGet();
            respond(exchange, 429,
                    "{\"error\":{\"code\":\"insufficient_quota\","
                            + "\"message\":\"credit_balance_exhausted\"}}");
        });

        OpenAiAssistantService.AiAssistantException error = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> service().explain("What happened?", ""));

        assertEquals(
                "AI assistance is temporarily unavailable because your OpenAI API credits "
                        + "are exhausted. Add API credits to continue.",
                error.getMessage());
        assertEquals(1, requests.get());
    }

    @Test
    void retriesOneTemporaryRateLimitAndMapsAuthenticationErrors() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        startServer(exchange -> {
            if (requests.incrementAndGet() == 1) {
                exchange.getResponseHeaders().set("Retry-After", "0");
                respond(exchange, 429,
                        "{\"error\":{\"code\":\"rate_limit_exceeded\","
                                + "\"type\":\"rate_limit_error\"}}");
            } else {
                respond(exchange, 200,
                        "{\"choices\":[{\"message\":{\"content\":\"Recovered.\"}}]}");
            }
        });

        assertEquals("Recovered.", service().explain("Retry test", ""));
        assertEquals(2, requests.get());

        stopServer();
        startServer(exchange -> {
            respond(exchange, 401, "{\"error\":{\"message\":\"invalid_api_key\"}}");
        });
        OpenAiAssistantService.AiAssistantException error = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> service().explain("Auth test", ""));
        assertTrue(error.getMessage().contains("authentication failed"));
        assertFalse(error.getMessage().contains("invalid_api_key"));
    }

    @Test
    void mapsPermissionAndMissingModelErrorsWithoutDisplayingProviderBodies() throws Exception {
        startServer(exchange ->
                respond(exchange, 403, "{\"error\":{\"message\":\"private permission detail\"}}"));
        OpenAiAssistantService.AiAssistantException permission = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> service().explain("Permission test", ""));
        assertTrue(permission.getMessage().contains("does not have permission"));
        assertFalse(permission.getMessage().contains("private permission detail"));

        stopServer();
        startServer(exchange ->
                respond(exchange, 404, "{\"error\":{\"message\":\"private model detail\"}}"));
        OpenAiAssistantService.AiAssistantException missingModel = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> service().explain("Model test", ""));
        assertTrue(missingModel.getMessage().contains("could not be found"));
        assertFalse(missingModel.getMessage().contains("private model detail"));
    }

    @Test
    void reportsMissingCredentialsMalformedResponsesAndConnectionFailures() throws Exception {
        URI unusedEndpoint = URI.create("http://127.0.0.1:1/v1/chat/completions");
        OpenAiAssistantService missingKey =
                new OpenAiAssistantService(() -> " ", unusedEndpoint, true);
        assertFalse(missingKey.isConfigured());
        OpenAiAssistantService.AiAssistantException missing = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> missingKey.explain("Question", ""));
        assertTrue(missing.getMessage().contains("OPENAI_API_KEY"));

        startServer(exchange -> respond(exchange, 200, "{\"choices\":[]}"));
        OpenAiAssistantService.AiAssistantException malformed = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> service().explain("Malformed test", ""));
        assertTrue(malformed.getMessage().contains("empty or unexpected"));

        OpenAiAssistantService connectionFailure =
                new OpenAiAssistantService(() -> "test-key", unusedEndpoint, true);
        OpenAiAssistantService.AiAssistantException network = assertThrows(
                OpenAiAssistantService.AiAssistantException.class,
                () -> connectionFailure.explain("Network test", ""));
        assertTrue(network.getMessage().contains("Could not connect"));
    }

    private OpenAiAssistantService service() {
        URI endpoint = URI.create("http://127.0.0.1:"
                + server.getAddress().getPort() + "/v1/chat/completions");
        return new OpenAiAssistantService(() -> "test-key", endpoint, true);
    }

    private void startServer(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", handler::handle);
        server.start();
    }

    private static void respond(HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, response.length);
        try (var output = exchange.getResponseBody()) {
            output.write(response);
        }
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
