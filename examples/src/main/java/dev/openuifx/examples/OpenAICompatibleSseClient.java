package dev.openuifx.examples;

import com.openui.lang.OpenUIArray;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import javafx.application.Platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Zero-dependency OpenAI-compatible Chat Completions SSE streaming client using {@code java.net.http}.
 * Works with OpenAI, OpenUI Gateway, Nebius, Ollama, and any {@code /v1/chat/completions} server.
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code OPENAI_BASE_URL} (default: {@code https://api.openai.com/v1})</li>
 *   <li>{@code OPENAI_API_KEY} (optional for local Ollama)</li>
 *   <li>{@code OPENAI_MODEL} (default: {@code gpt-4o-mini})</li>
 * </ul>
 */
public final class OpenAICompatibleSseClient {

    public record Message(String role, String content) {}

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    public static String defaultBaseUrl() {
        String env = System.getenv("OPENAI_BASE_URL");
        return (env != null && !env.isBlank()) ? env.trim() : "https://api.openai.com/v1";
    }

    public static String defaultApiKey() {
        String env = System.getenv("OPENAI_API_KEY");
        return env != null ? env.trim() : "";
    }

    public static String defaultModel() {
        String env = System.getenv("OPENAI_MODEL");
        return (env != null && !env.isBlank()) ? env.trim() : "gpt-4o-mini";
    }

    /** The official OpenUI system prompt for the 82-component standard library. */
    public static String systemPrompt() {
        return systemPrompt("");
    }

    /** Official OpenUI system prompt with an optional tool-documentation addendum appended. */
    public static String systemPrompt(String addendum) {
        String base = dev.openuifx.StandardLibrary.prompt();
        return (addendum == null || addendum.isBlank()) ? base : base + addendum;
    }

    public CompletableFuture<Void> streamCompletion(
            String baseUrl,
            String apiKey,
            String model,
            List<Message> history,
            Consumer<String> onDeltaFx,
            Runnable onCompleteFx,
            Consumer<String> onErrorFx
    ) {
        return streamCompletion(baseUrl, apiKey, model, history, "", onDeltaFx, onCompleteFx, onErrorFx);
    }

    public CompletableFuture<Void> streamCompletion(
            String baseUrl,
            String apiKey,
            String model,
            List<Message> history,
            String systemPromptAddendum,
            Consumer<String> onDeltaFx,
            Runnable onCompleteFx,
            Consumer<String> onErrorFx
    ) {
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String endpoint = normalizedBase.endsWith("/chat/completions")
                ? normalizedBase
                : normalizedBase + "/chat/completions";

        String payload = buildRequestJson(model, history, systemPromptAddendum);
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        if (apiKey != null && !apiKey.isBlank()) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        }

        var responseFuture = http.sendAsync(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
        var stream = responseFuture.thenAcceptAsync(response -> {
                    if (response.statusCode() >= 300) {
                        try { response.body().close(); } catch (java.io.IOException ignored) {}
                        String hint = switch (response.statusCode()) {
                            case 401, 403 -> "Check the API key in Settings.";
                            case 404 -> "Check the base URL and model in Settings.";
                            case 429 -> "Rate limit reached. Try again later.";
                            default -> "Check the endpoint and model in Settings.";
                        };
                        Platform.runLater(() -> onErrorFx.accept("HTTP " + response.statusCode() + " · " + hint));
                        return;
                    }
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                        readEvents(reader, delta -> Platform.runLater(() -> onDeltaFx.accept(delta)));
                        Platform.runLater(onCompleteFx);
                    } catch (Exception e) {
                        Platform.runLater(() -> onErrorFx.accept("Stream interrupted. Check the connection and retry."));
                    }
                })
                .exceptionally(ex -> {
                    Platform.runLater(() -> onErrorFx.accept("Connection failed. Verify the base URL and server availability."));
                    return null;
                });
        stream.whenComplete((ignored, failure) -> {
            if (!stream.isCancelled()) return;
            // Cancelling a dependent future alone leaves a blocked SSE reader running.
            if (!responseFuture.cancel(true)) responseFuture.thenAcceptAsync(response -> {
                try { response.body().close(); } catch (java.io.IOException ignoredClose) {}
            });
        });
        return stream;
    }

    static String buildRequestJson(String model, List<Message> history, String systemPromptAddendum) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"model\":").append(jsonStr(model)).append(",\"stream\":true,\"messages\":[");
        // A history that starts with its own system message, such as a custom library's
        // prompt, replaces the standard one instead of following it.
        boolean ownPrompt = !history.isEmpty() && "system".equals(history.get(0).role());
        if (!ownPrompt) {
            sb.append("{\"role\":\"system\",\"content\":").append(jsonStr(systemPrompt(systemPromptAddendum))).append("},");
        }
        for (Message m : history) {
            sb.append("{\"role\":").append(jsonStr(m.role()))
                    .append(",\"content\":").append(jsonStr(m.content())).append("},");
        }
        if (sb.charAt(sb.length() - 1) == ',') sb.setLength(sb.length() - 1);
        sb.append("]}");
        return sb.toString();
    }

    private static String jsonStr(String s) {
        StringBuilder out = new StringBuilder("\"");
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> out.append("\\\"");
                    case '\\' -> out.append("\\\\");
                    case '\n' -> out.append("\\n");
                    case '\r' -> out.append("\\r");
                    case '\t' -> out.append("\\t");
                    default -> {
                        if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                        else out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    /** Reads SSE lines until {@code [DONE]} or the end of the body, passing on each content delta. */
    static void readEvents(BufferedReader reader, Consumer<String> onDelta) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5).trim();
            if (data.isEmpty()) continue;
            if ("[DONE]".equals(data)) break;
            String delta = extractDeltaContent(data);
            if (delta != null && !delta.isEmpty()) onDelta.accept(delta);
        }
    }

    /** The string at {@code choices[0].delta.content}, or null when the event carries none. */
    static String extractDeltaContent(String json) {
        try {
            // The parser OpenUI Lang already depends on reads JSON too, so the client needs no JSON library.
            if (OpenUIValue.Companion.fromJson(json) instanceof OpenUIObject event
                    && event.get("choices") instanceof OpenUIArray choices && choices.getSize() > 0
                    && choices.get(0) instanceof OpenUIObject choice
                    && choice.get("delta") instanceof OpenUIObject delta
                    && delta.get("content") instanceof OpenUIValue.Str content) return content.getValue();
        } catch (Exception malformed) {
            // A keep-alive or a truncated event carries no text.
        }
        return null;
    }
}
