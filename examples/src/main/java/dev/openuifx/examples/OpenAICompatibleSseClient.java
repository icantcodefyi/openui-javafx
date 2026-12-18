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
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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

    /**
     * Function tools the model may call before it answers. {@code json()} is the request's
     * {@code tools} array; {@code call} runs one call and never fails.
     */
    public interface Tools {
        String json();
        CompletableFuture<ToolOutcome> call(String name, String arguments);
    }

    /** One call's result: {@code content} goes back to the model, {@code line} to the log. */
    public record ToolOutcome(String content, String line, boolean ok) {}

    /** The most rounds of tool calls before the model must answer. */
    public static final int MAX_TOOL_ROUNDS = 4;
    private static final long TOOL_TIMEOUT_SECONDS = 240;

    private final HttpClient http;
    private final Executor fx;

    public OpenAICompatibleSseClient() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build(), Platform::runLater);
    }

    /** For tests: another HTTP client, and where callbacks run instead of the JavaFX thread. */
    OpenAICompatibleSseClient(HttpClient http, Executor callbacks) {
        this.http = http;
        this.fx = callbacks;
    }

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
        String endpoint = endpoint(baseUrl);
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
                        fx.execute(() -> onErrorFx.accept(httpError(response.statusCode())));
                        return;
                    }
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                        readEvents(reader, delta -> fx.execute(() -> onDeltaFx.accept(delta)));
                        fx.execute(onCompleteFx);
                    } catch (Exception e) {
                        fx.execute(() -> onErrorFx.accept("Stream interrupted. Check the connection and retry."));
                    }
                })
                .exceptionally(ex -> {
                    fx.execute(() -> onErrorFx.accept("Connection failed. Verify the base URL and server availability."));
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

    private static String httpError(int status) {
        String hint = switch (status) {
            case 401, 403 -> "Check the API key in Settings.";
            case 404 -> "Check the base URL and model in Settings.";
            case 429 -> "Rate limit reached. Try again later.";
            default -> "Check the endpoint and model in Settings.";
        };
        return "HTTP " + status + " · " + hint;
    }

    private static String endpoint(String baseUrl) {
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return normalizedBase.endsWith("/chat/completions") ? normalizedBase : normalizedBase + "/chat/completions";
    }

    /**
     * Streams a completion and lets the model call {@code tools} first. Each round sends the
     * tools; when the model calls some, they run off the JavaFX thread, their results go back as
     * {@code tool} messages, and the next round starts. After {@link #MAX_TOOL_ROUNDS} rounds of
     * calls the model is told to answer. Only the answer's text reaches {@code onDeltaFx}; each
     * call's log line reaches {@code onStepFx}. When the server rejects {@code tools} with a 400
     * that names them, the request is sent once more without them. With {@code tools} null this
     * is {@link #streamCompletion(String, String, String, List, String, Consumer, Runnable, Consumer)}.
     */
    public CompletableFuture<Void> streamCompletion(
            String baseUrl,
            String apiKey,
            String model,
            List<Message> history,
            String systemPromptAddendum,
            Tools tools,
            Consumer<ToolOutcome> onStepFx,
            Consumer<String> onDeltaFx,
            Runnable onCompleteFx,
            Consumer<String> onErrorFx
    ) {
        if (tools == null) {
            return streamCompletion(baseUrl, apiKey, model, history, systemPromptAddendum, onDeltaFx, onCompleteFx, onErrorFx);
        }
        String url = endpoint(baseUrl);
        URI uri = URI.create(url);
        List<String> messages = messagesJson(history, systemPromptAddendum);
        CompletableFuture<Void> result = new CompletableFuture<>();
        AtomicReference<InputStream> open = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                String error = converse(uri, apiKey, model, messages, tools, open, result,
                        step -> fx.execute(() -> onStepFx.accept(step)),
                        delta -> fx.execute(() -> onDeltaFx.accept(delta)));
                if (result.isDone()) return;
                if (error != null) fx.execute(() -> onErrorFx.accept(error));
                else fx.execute(onCompleteFx);
                result.complete(null);
            } catch (InterruptedException stopped) {
                result.cancel(false);
            } catch (Exception e) {
                if (result.isDone()) return;
                fx.execute(() -> onErrorFx.accept(e instanceof IOException
                        ? "Connection failed. Verify the base URL and server availability."
                        : "Stream interrupted. Check the connection and retry."));
                result.complete(null);
            }
        }, "openui-live-tools");
        worker.setDaemon(true);
        result.whenComplete((ignored, failure) -> {
            if (!result.isCancelled()) return;
            worker.interrupt();
            InputStream body = open.getAndSet(null);
            if (body != null) try { body.close(); } catch (IOException ignoredClose) {}
        });
        worker.start();
        return result;
    }

    /** The tool loop. Returns an error message for the user, or null when the answer streamed. */
    private String converse(URI uri, String apiKey, String model, List<String> messages, Tools tools,
                            AtomicReference<InputStream> open, CompletableFuture<Void> result,
                            Consumer<ToolOutcome> onStep, Consumer<String> onDelta) throws IOException, InterruptedException {
        boolean offer = true;
        for (int round = 0; ; round++) {
            if (result.isDone()) return null;
            boolean last = round >= MAX_TOOL_ROUNDS;
            String payload = toolRequestJson(model, messages, offer ? tools.json() : null, last);
            HttpRequest.Builder req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
            if (apiKey != null && !apiKey.isBlank()) req.header("Authorization", "Bearer " + apiKey);
            HttpResponse<InputStream> response = http.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() >= 300) {
                String body;
                try (InputStream in = response.body()) {
                    body = new String(in.readNBytes(16_384), StandardCharsets.UTF_8);
                }
                if (offer && round == 0 && (response.statusCode() == 400 || response.statusCode() == 422)
                        && body.toLowerCase(Locale.ROOT).contains("tool")) {
                    // The server takes no tools: ask once more as a plain completion.
                    offer = false;
                    round--;
                    onStep.accept(new ToolOutcome("", "tools not supported by this endpoint · plain completion", false));
                    continue;
                }
                return httpError(response.statusCode());
            }
            Round turn = new Round(onDelta);
            open.set(response.body());
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.isEmpty()) continue;
                    if ("[DONE]".equals(data)) break;
                    turn.read(data);
                }
            } finally {
                open.set(null);
            }
            if (result.isDone()) return null;
            if (turn.calls.isEmpty() || last || !offer) {
                turn.release();
                return null;
            }
            messages.add(turn.assistantJson());
            // The tools' own futures: cancelling one reaches the tool, cancelling a dependent does not.
            List<CompletableFuture<ToolOutcome>> started = new ArrayList<>();
            List<CompletableFuture<ToolOutcome>> pending = new ArrayList<>();
            for (Call call : turn.calls.values()) {
                CompletableFuture<ToolOutcome> outcome;
                try {
                    outcome = tools.call(call.name, call.arguments.toString());
                } catch (RuntimeException failed) {
                    outcome = CompletableFuture.completedFuture(new ToolOutcome(
                            "{\"error\":" + jsonStr(String.valueOf(failed.getMessage())) + "}", call.name + " · failed", false));
                }
                started.add(outcome);
                pending.add(outcome.whenComplete((done, failure) -> { if (done != null) onStep.accept(done); }));
            }
            try {
                CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).get(TOOL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                started.forEach(f -> f.cancel(true));
                throw stopped;
            } catch (Exception slowOrFailed) {
                // Each call that did not finish is stopped, and answers with an error below.
                started.forEach(f -> { if (!f.isDone()) f.cancel(true); });
            }
            int i = 0;
            for (Call call : turn.calls.values()) {
                CompletableFuture<ToolOutcome> f = pending.get(i++);
                ToolOutcome outcome = f.isDone() && !f.isCompletedExceptionally() ? f.join() : null;
                String content = outcome != null ? outcome.content() : "{\"error\":\"The tool did not answer in time.\"}";
                messages.add("{\"role\":\"tool\",\"tool_call_id\":" + jsonStr(call.id) + ",\"content\":" + jsonStr(content) + "}");
            }
        }
    }

    /** One function call as it streams in: an id, a name, and arguments that may come in pieces. */
    static final class Call {
        String id = "";
        String name = "";
        final StringBuilder arguments = new StringBuilder();
    }

    /**
     * One streamed reply. Text is held until a line of it starts an OpenUI Lang statement
     * ({@code name = ...}) or the reply ends without calls, so a preamble before tool calls, even
     * one with an {@code =} in it, never reaches the view.
     */
    static final class Round {
        /** A line that starts a statement: an identifier, or a {@code $} state name, then a single {@code =}. */
        private static final java.util.regex.Pattern STATEMENT =
                java.util.regex.Pattern.compile("(?m)^[ \\t]*\\$?[A-Za-z_][A-Za-z0-9_]*[ \\t]*=(?!=)");
        final TreeMap<Integer, Call> calls = new TreeMap<>();
        final StringBuilder content = new StringBuilder();
        private final StringBuilder held = new StringBuilder();
        private final Consumer<String> onDelta;
        private boolean released;
        private int lastIndex = -1;

        Round(Consumer<String> onDelta) {
            this.onDelta = onDelta;
        }

        @SuppressWarnings("unchecked")
        void read(String json) {
            Object parsed;
            try {
                parsed = dev.openuifx.OpenUIValues.toJava(dev.openuifx.OpenUIValues.fromJson(json));
            } catch (Exception malformed) {
                return;
            }
            if (!(parsed instanceof Map<?, ?> event) || !(event.get("choices") instanceof List<?> choices)
                    || choices.isEmpty() || !(choices.get(0) instanceof Map<?, ?> choice)
                    || !(choice.get("delta") instanceof Map<?, ?> delta)) return;
            if (delta.get("tool_calls") instanceof List<?> parts) {
                for (Object part : parts) if (part instanceof Map<?, ?> p) toolPart((Map<String, Object>) p);
            }
            if (delta.get("content") instanceof String text && !text.isEmpty()) text(text);
        }

        private void toolPart(Map<String, Object> part) {
            String id = part.get("id") instanceof String s ? s : "";
            int index;
            if (part.get("index") instanceof Number n) index = n.intValue();
            else if (!id.isEmpty() && (lastIndex < 0 || !id.equals(calls.get(lastIndex).id))) index = calls.isEmpty() ? 0 : calls.lastKey() + 1;
            else index = Math.max(0, lastIndex);
            lastIndex = index;
            Call call = calls.computeIfAbsent(index, k -> new Call());
            if (!id.isEmpty()) call.id = id;
            if (part.get("function") instanceof Map<?, ?> fn) {
                if (fn.get("name") instanceof String name && !name.isEmpty()) call.name = call.name.isEmpty() ? name : call.name;
                if (fn.get("arguments") instanceof String args) call.arguments.append(args);
            }
        }

        private void text(String text) {
            content.append(text);
            if (released) {
                onDelta.accept(text);
                return;
            }
            held.append(text);
            if (calls.isEmpty() && STATEMENT.matcher(held).find()) release();
        }

        /** Sends the held text on: the reply is the answer. */
        void release() {
            released = true;
            if (held.length() > 0) onDelta.accept(held.toString());
            held.setLength(0);
        }

        String assistantJson() {
            StringBuilder sb = new StringBuilder("{\"role\":\"assistant\",\"content\":");
            sb.append(content.length() == 0 ? "null" : jsonStr(content.toString())).append(",\"tool_calls\":[");
            int n = 0;
            for (var entry : calls.entrySet()) {
                Call call = entry.getValue();
                if (call.id.isEmpty()) call.id = "call_" + entry.getKey();
                if (n++ > 0) sb.append(',');
                String args = call.arguments.length() == 0 ? "{}" : call.arguments.toString();
                sb.append("{\"id\":").append(jsonStr(call.id)).append(",\"type\":\"function\",\"function\":{\"name\":")
                        .append(jsonStr(call.name)).append(",\"arguments\":").append(jsonStr(args)).append("}}");
            }
            return sb.append("]}").toString();
        }
    }

    static String toolRequestJson(String model, List<String> messages, String toolsJson, boolean answerNow) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"model\":").append(jsonStr(model)).append(",\"stream\":true,\"messages\":[")
                .append(String.join(",", messages)).append(']');
        if (toolsJson != null) {
            sb.append(",\"tools\":").append(toolsJson);
            if (answerNow) sb.append(",\"tool_choice\":\"none\"");
        }
        return sb.append('}').toString();
    }

    static String buildRequestJson(String model, List<Message> history, String systemPromptAddendum) {
        return "{\"model\":" + jsonStr(model) + ",\"stream\":true,\"messages\":["
                + String.join(",", messagesJson(history, systemPromptAddendum)) + "]}";
    }

    /** Each message of a request as its own JSON object, the system prompt first. */
    static List<String> messagesJson(List<Message> history, String systemPromptAddendum) {
        List<String> out = new ArrayList<>();
        // A history that starts with its own system message, such as a custom library's
        // prompt, replaces the standard one instead of following it.
        boolean ownPrompt = !history.isEmpty() && "system".equals(history.get(0).role());
        if (!ownPrompt) {
            out.add("{\"role\":\"system\",\"content\":" + jsonStr(systemPrompt(systemPromptAddendum)) + "}");
        }
        for (Message m : history) {
            out.add("{\"role\":" + jsonStr(m.role()) + ",\"content\":" + jsonStr(m.content()) + "}");
        }
        return out;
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
