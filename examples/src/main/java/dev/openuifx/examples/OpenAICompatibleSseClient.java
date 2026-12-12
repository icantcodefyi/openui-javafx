package dev.openuifx.examples;

import javafx.application.Platform;

import java.io.BufferedReader;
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

    /**
     * TODO: Replace with {@code StandardLibrary.prompt()} once {@code openui-fx} core merges.
     */
    public static String systemPrompt() {
        return """
                You are a Generative UI assistant. Respond ONLY with valid OpenUI Lang (no markdown fences, no prose).
                Start with `root = Stack([...], "column", "l")` and define referenced variables below.
                Available components (positional args):
                - Layout: Stack(children, direction?, gap?, align?, justify?, wrap?), Tabs([TabItem(value, trigger, content)]),
                  Accordion([AccordionItem(value, trigger, content)]), Steps([StepsItem(title, details)]),
                  Carousel(slides, variant?), Separator(orientation?), Modal(title, $open, children, size?)
                - Content: Card(children, variant?, direction?, gap?), CardHeader(title?, subtitle?),
                  InlineHeader(heading, description?), TextContent(text, size?), MarkDownRenderer(textMarkdown, variant?),
                  Callout(variant, title, description, $visible?), TextCallout(variant?, title?, description?),
                  CodeBlock(language, codeString), Image(alt, src?), ImageBlock(src, alt?)
                - Tables: Table([Col(label, dataArray, type?)]), EditableTable(name, columns, data)
                - Charts: BarChart(labels, [Series(cat, vals)], variant?), LineChart(labels, [Series(cat, vals)], variant?),
                  AreaChart(labels, [Series(cat, vals)]), HorizontalBarChart(labels, [Series(cat, vals)]),
                  RadarChart(labels, [Series(cat, vals)]), PieChart(labels, values, "pie"|"donut"),
                  RadialChart(labels, values), SingleStackedBarChart(labels, values),
                  ScatterChart([ScatterSeries(name, [Point(x, y)])], xLabel?, yLabel?)
                - Forms: Form(name, Buttons([...]), [FormControl(label, input, hint?)]),
                  Input(name, placeholder?, type?, rules?, $value?), TextArea(name, placeholder?, rows?),
                  Select(name, [SelectItem(value, label)], placeholder?), DatePicker(name, "single"|"range"),
                  Slider(name, "continuous"|"discrete", min, max, step?, [default], label?),
                  CheckBoxGroup(name, [CheckBoxItem(label, desc, name, defaultChecked?)]),
                  RadioGroup(name, [RadioItem(label, desc, value)], defaultValue?),
                  SwitchGroup(name, [SwitchItem(label, desc, name, defaultChecked?)], variant?),
                  Chips(name, "single"|"multiple", [ChipItem(value, label, icon?)]),
                  OptionCards(name, "single"|"multiple", [OptionCard(value, title, subtitle?, topContent?)])
                - Buttons & Display: Button(label, @ToAssistant("...") | Action([...]), variant?, type?, size?),
                  Buttons([Button...], direction?), Icon(name, category?), Tag(text, icon?, size?, variant?),
                  TagBlock(tags, size?), EntityList(rows, size?, header?, footer?),
                  ListBlock([ListItem(title, subtitle?, image?, actionLabel?, action?)], variant?, size?)
                - Cards: OverviewCardBlock([OverviewCardItem(id, top, bottom)]),
                  SnippetCardBlock([SnippetCardItem(id, lhs, rhs)]), ContextCardBlock([ContextCardItem(id, title, body, bgColor?)]),
                  CompositeCardBlock([CompositeCardItem(id, header, body, footer)]), VisualCardBlock([VisualCardItem(body, id, src?, tag?)]),
                  IconText(Icon(name), iconVariant, iconSize, title, subtitle?, bold?), MetricIndicatorInline(value, subtext?, trend?)
                """;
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
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String endpoint = normalizedBase.endsWith("/chat/completions")
                ? normalizedBase
                : normalizedBase + "/chat/completions";

        String payload = buildRequestJson(model, history);
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        if (apiKey != null && !apiKey.isBlank()) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        }

        return http.sendAsync(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream())
                .thenAccept(response -> {
                    if (response.statusCode() >= 400) {
                        String errBody = "";
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                            StringBuilder sb = new StringBuilder();
                            String l;
                            while ((l = br.readLine()) != null) sb.append(l);
                            errBody = sb.toString();
                        } catch (Exception ignored) {}
                        String msg = "HTTP " + response.statusCode() + ": " + errBody;
                        Platform.runLater(() -> onErrorFx.accept(msg));
                        return;
                    }
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (!line.startsWith("data:")) continue;
                            String data = line.substring(5).trim();
                            if (data.isEmpty() || "[DONE]".equals(data)) break;
                            String delta = extractDeltaContent(data);
                            if (delta != null && !delta.isEmpty()) {
                                String cleaned = delta;
                                Platform.runLater(() -> onDeltaFx.accept(cleaned));
                            }
                        }
                        Platform.runLater(onCompleteFx);
                    } catch (Exception e) {
                        Platform.runLater(() -> onErrorFx.accept("Stream error: " + e.getMessage()));
                    }
                })
                .exceptionally(ex -> {
                    Platform.runLater(() -> onErrorFx.accept("Connection failed: " + ex.getMessage()));
                    return null;
                });
    }

    private static String buildRequestJson(String model, List<Message> history) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"model\":").append(jsonStr(model)).append(",\"stream\":true,\"messages\":[");
        sb.append("{\"role\":\"system\",\"content\":").append(jsonStr(systemPrompt())).append("}");
        for (Message m : history) {
            sb.append(",{\"role\":").append(jsonStr(m.role()))
                    .append(",\"content\":").append(jsonStr(m.content())).append("}");
        }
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

    /** Minimal dependency-free JSON extractor for OpenAI SSE `choices[0].delta.content`. */
    static String extractDeltaContent(String json) {
        int deltaIdx = json.indexOf("\"delta\"");
        if (deltaIdx < 0) return null;
        int contentIdx = json.indexOf("\"content\"", deltaIdx);
        if (contentIdx < 0) return null;
        int colon = json.indexOf(':', contentIdx + 9);
        if (colon < 0) return null;
        int p = colon + 1;
        while (p < json.length() && Character.isWhitespace(json.charAt(p))) p++;
        if (p >= json.length() || json.charAt(p) != '"') return null; // null content
        p++;
        StringBuilder out = new StringBuilder();
        while (p < json.length()) {
            char c = json.charAt(p++);
            if (c == '"') break;
            if (c == '\\' && p < json.length()) {
                char esc = json.charAt(p++);
                switch (esc) {
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case '/' -> out.append('/');
                    case 'u' -> {
                        if (p + 4 <= json.length()) {
                            int code = Integer.parseInt(json.substring(p, p + 4), 16);
                            out.append((char) code);
                            p += 4;
                        }
                    }
                    default -> out.append(esc);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
