package dev.openuifx.monid;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The Monid tools as OpenAI-compatible function tools, for a chat loop in which the model finds,
 * reads and samples endpoints before it writes OpenUI Lang.
 *
 * <p>{@link #toolsJson()} is the {@code tools} array for a chat completions request. {@link #call}
 * runs one function call through the {@link MonidToolProvider}, so a model's {@code monid_run}
 * goes through the same price check, session budget, read-only check and receipts as a
 * {@code Query}. Each result is small JSON for the model, with at most {@link #ROWS} rows and long
 * text cut, and a one-line summary for a log.
 */
public final class MonidChatTools {
    /** The most rows a result shows the model. */
    public static final int ROWS = 5;
    private static final int TEXT = 160;
    private static final int CELL = 120;
    private static final int FIELDS = 25;
    private static final int OPTIONS = 12;
    private static final Set<String> NAMES = Set.of(MonidToolProvider.DISCOVER, MonidToolProvider.INSPECT, MonidToolProvider.RUN);

    /**
     * One function call's outcome: {@code content} for the {@code tool} message, {@code line} for
     * a log, and whether it worked.
     */
    public record Result(String name, String content, String line, boolean ok) {}

    private final MonidToolProvider monid;

    public MonidChatTools(MonidToolProvider monid) {
        this.monid = Objects.requireNonNull(monid, "monid");
    }

    /**
     * Row keys for a writing prompt. Reuse cached rows first, then try at most {@code limit}
     * unfamiliar endpoints, leaving {@code keepUsd} for the model. Never include cell values.
     */
    public CompletableFuture<String> sampleRows(MonidToolFinder.Found found, int limit, double keepUsd) {
        List<CompletableFuture<Result>> calls = new ArrayList<>();
        List<CompletableFuture<String>> lines = new ArrayList<>();
        for (var tool : found.tools()) {
            if (!tool.example().isEmpty()) continue;
            var cached = monid.cachedColumns(tool.provider(), tool.endpoint());
            if (!cached.isEmpty()) {
                lines.add(CompletableFuture.completedFuture(rowKeys(tool, cached)));
                continue;
            }
            if (calls.size() >= limit || monid.allowsSideEffects()) continue;
            var input = tool.sampleInput();
            if (input == null) continue;
            // The finder already cached the inspection. Skip if the quote is no longer available.
            var quote = monid.quote(tool.provider(), tool.endpoint(), input).exceptionally(e -> Map.of()).getNow(Map.of());
            if (!Boolean.TRUE.equals(quote.get("allowed")) || !(quote.get("usd") instanceof Number price)
                    || monid.capFor(price.doubleValue(), null) + keepUsd > monid.availableUsd()) continue;
            var run = call(MonidToolProvider.RUN, MonidJson.encode(Map.of(
                    "provider", tool.provider(), "endpoint", tool.endpoint(), "input", input)));
            calls.add(run);
            lines.add(run.thenApply(result -> result.ok()
                    ? rowKeys(tool, MonidGeneric.list(MonidJson.parseObject(result.content()).get("columns"))) : "")
                    .exceptionally(e -> ""));
        }
        var samples = CompletableFuture.allOf(lines.toArray(CompletableFuture[]::new))
                .thenApply(v -> String.join("", lines.stream().map(CompletableFuture::join).toList()));
        samples.whenComplete((v, e) -> { if (samples.isCancelled()) calls.forEach(call -> call.cancel(true)); });
        return samples;
    }

    private static String rowKeys(MonidToolFinder.Tool tool, Collection<?> columns) {
        var keys = columns.stream().map(MonidGeneric::text)
                .filter(key -> key.matches("[a-zA-Z_][a-zA-Z_0-9]{0,63}")).limit(FIELDS).toList();
        return keys.isEmpty() ? "" : "\n- " + tool.label() + " row keys: " + String.join(", ", keys);
    }

    /** The function names this class answers. */
    public static Set<String> names() {
        return NAMES;
    }

    /** The {@code tools} array for an OpenAI-compatible chat completions request, as JSON. */
    public static String toolsJson() {
        List<Object> tools = new ArrayList<>();
        tools.add(function(MonidToolProvider.DISCOVER,
                "Search the Monid catalogue for data endpoints that fit a task. Free. Returns provider, endpoint, description and price for each.",
                Map.of("query", Map.of("type", "string", "description", "The task in a few words, such as \"google maps places\" or \"reddit posts\"."),
                        "limit", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "How many endpoints, default 5.")),
                List.of("query")));
        tools.add(function(MonidToolProvider.INSPECT,
                "Read one endpoint's input fields and its price for a default call. Free. Do this before monid_run.",
                Map.of("provider", Map.of("type", "string"), "endpoint", Map.of("type", "string", "description", "The path, such as /google/maps-places.")),
                List.of("provider", "endpoint")));
        tools.add(function(MonidToolProvider.RUN,
                "Run an endpoint once with a small limit to see its real rows and field names. Costs real money and is checked against a per-call cap and a session budget. Read-only endpoints only.",
                Map.of("provider", Map.of("type", "string"), "endpoint", Map.of("type", "string"),
                        "input", Map.of("type", "object", "description", "The endpoint's body fields, such as {\"query\": \"coffee\", \"limit\": 5}.")),
                List.of("provider", "endpoint", "input")));
        return MonidJson.encode(tools);
    }

    private static Map<String, Object> function(String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", new java.util.TreeMap<>(properties));
        parameters.put("required", required);
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", name);
        fn.put("description", description);
        fn.put("parameters", parameters);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", fn);
        return tool;
    }

    /**
     * Runs one function call. {@code argumentsJson} is the call's arguments as the model sent
     * them. The future never fails: an error becomes {@code {"error": ...}} for the model.
     * Cancelling it cancels the call at the provider, so a run nobody waits for is not sent, or is
     * stopped at Monid.
     */
    public CompletableFuture<Result> call(String name, String argumentsJson) {
        Map<String, Object> args;
        try {
            args = argumentsJson == null || argumentsJson.isBlank() ? Map.of() : MonidJson.parseObject(argumentsJson);
        } catch (Exception malformed) {
            return CompletableFuture.completedFuture(failure(name, "", "The arguments are not a JSON object."));
        }
        String subject = subject(name, args);
        if (!NAMES.contains(name)) return CompletableFuture.completedFuture(failure(name, subject, "Unknown tool " + name + "."));
        Map<String, Object> callArgs = args;
        if (MonidToolProvider.DISCOVER.equals(name)) {
            callArgs = new LinkedHashMap<>(args);
            callArgs.putIfAbsent("limit", ROWS);
        }
        CompletableFuture<?> sent;
        CompletableFuture<Result> outcome;
        try {
            sent = monid.call(name, callArgs);
            outcome = switch (name) {
                case MonidToolProvider.DISCOVER -> future(sent).thenApply(r -> discovered(subject, r));
                case MonidToolProvider.INSPECT -> {
                    String provider = MonidGeneric.text(args.get("provider"));
                    String endpoint = MonidGeneric.text(args.get("endpoint"));
                    yield future(sent).thenCompose(inspection ->
                            monid.quote(provider, endpoint, Map.of()).thenApply(quote -> inspected(subject, inspection, quote)));
                }
                default -> future(sent).thenApply(r -> ran(subject, args.get("input"), r));
            };
        } catch (RuntimeException invalid) {
            return CompletableFuture.completedFuture(failure(name, subject, message(invalid)));
        }
        CompletableFuture<Result> answer = new CompletableFuture<>();
        outcome.whenComplete((result, failure) -> answer.complete(failure == null ? result : failure(name, subject, message(failure))));
        answer.whenComplete((result, failure) -> { if (answer.isCancelled()) sent.cancel(true); });
        return answer;
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Map<String, Object>> future(CompletableFuture<?> call) {
        return (CompletableFuture<Map<String, Object>>) call;
    }

    private static String subject(String name, Map<String, Object> args) {
        if (MonidToolProvider.DISCOVER.equals(name)) return "“" + MonidGeneric.text(args.get("query")).strip() + "”";
        return (MonidGeneric.text(args.get("provider")) + " " + MonidGeneric.text(args.get("endpoint"))).strip();
    }

    private static Result discovered(String subject, Map<String, Object> reply) {
        List<Object> rows = new ArrayList<>();
        for (Object entry : MonidGeneric.list(reply.get("rows"))) {
            if (rows.size() == ROWS) break;
            Map<String, Object> r = MonidGeneric.map(entry);
            Map<String, Object> row = new LinkedHashMap<>();
            for (String key : List.of("provider", "endpoint", "description", "price", "status")) row.put(key, cut(r.get(key), TEXT));
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", rows.size());
        int hidden = reply.get("hidden") instanceof Number n ? n.intValue() : 0;
        if (hidden > 0) out.put("hidden", hidden);
        out.put("rows", rows);
        String line = "discover " + subject + " · " + rows.size()
                + (rows.size() == 1 ? " endpoint" : " endpoints") + (hidden > 0 ? " · " + hidden + " hidden" : "");
        return new Result(MonidToolProvider.DISCOVER, MonidJson.encode(out), line, true);
    }

    private static Result inspected(String subject, Map<String, Object> inspection, Map<String, Object> quote) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : List.of("provider", "endpoint", "description", "price")) out.put(key, cut(inspection.get(key), TEXT));
        out.put("defaultCall", quote.get("text"));
        out.put("readOnly", inspection.get("readOnly"));
        if (Boolean.FALSE.equals(quote.get("allowed"))) out.put("refused", quote.get("reason"));
        List<Object> fields = new ArrayList<>();
        for (Object f : MonidGeneric.list(inspection.get("fields"))) {
            if (fields.size() == FIELDS) break;
            Map<String, Object> field = MonidGeneric.map(f);
            Map<String, Object> slim = new LinkedHashMap<>();
            slim.put("name", field.get("name"));
            if (!"body".equals(field.get("in"))) slim.put("in", field.get("in"));
            slim.put("type", field.get("type"));
            if (Boolean.TRUE.equals(field.get("required"))) slim.put("required", true);
            String description = MonidGeneric.text(field.get("description"));
            if (!description.isBlank()) slim.put("description", cut(description, TEXT));
            List<Object> options = MonidGeneric.list(field.get("options"));
            if (!options.isEmpty()) slim.put("options", options.subList(0, Math.min(OPTIONS, options.size())));
            for (String key : List.of("default", "minimum", "maximum")) if (field.containsKey(key)) slim.put(key, field.get(key));
            fields.add(slim);
        }
        out.put("fields", fields);
        String price = MonidGeneric.text(quote.get("text"));
        String line = "inspect " + subject + " · " + (Boolean.FALSE.equals(quote.get("allowed"))
                ? "refused, " + shorten(MonidGeneric.text(quote.get("reason"))) : price);
        return new Result(MonidToolProvider.INSPECT, MonidJson.encode(out), line, true);
    }

    private static Result ran(String subject, Object input, Map<String, Object> reply) {
        List<Object> rows = new ArrayList<>();
        List<Object> all = MonidGeneric.list(reply.get("rows"));
        for (Object entry : all) {
            if (rows.size() == ROWS) break;
            rows.add(slimRow(MonidGeneric.map(entry)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", reply.get("status"));
        out.put("count", all.size());
        out.put("cost", reply.get("cost"));
        if (input != null) out.put("input", input);
        if (!all.isEmpty()) out.put("columns", new ArrayList<>(MonidGeneric.map(all.get(0)).keySet()));
        out.put("rows", rows);
        if (reply.get("item") instanceof Map<?, ?> item) out.put("item", slimRow(MonidGeneric.map(item)));
        out.put("note", "Bind this with Query(\"monid_run\", {provider, endpoint, input}, default) using the same input; the repeat is served from cache.");
        Map<String, Object> receipt = MonidGeneric.map(reply.get("receipt"));
        boolean cached = Boolean.TRUE.equals(receipt.get("cached"));
        String line = "run " + subject + " · " + all.size() + (all.size() == 1 ? " row" : " rows")
                + " · " + (cached ? "cached, " : "") + "billed " + MonidGeneric.text(reply.get("cost"));
        return new Result(MonidToolProvider.RUN, MonidJson.encode(out), line, true);
    }

    private static Map<String, Object> slimRow(Map<String, Object> row) {
        Map<String, Object> slim = new LinkedHashMap<>();
        for (var entry : row.entrySet()) {
            if (slim.size() == 16) break;
            Object value = entry.getValue();
            slim.put(entry.getKey(), value instanceof String ? cut(value, CELL) : value);
        }
        return slim;
    }

    private static Result failure(String name, String subject, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("error", message);
        String verb = NAMES.contains(name) ? name.substring(6) : name;
        String line = (verb + " " + subject).strip() + " · failed, " + shorten(message);
        return new Result(name, MonidJson.encode(out), line, false);
    }

    private static String message(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
        String text = cause.getMessage();
        return text == null || text.isBlank() ? cause.getClass().getSimpleName() : text;
    }

    /** The first sentence of a message, lower-cased at the start, for a log line. */
    private static String shorten(String message) {
        String first = message.strip();
        int stop = first.indexOf(". ");
        if (stop > 0) first = first.substring(0, stop);
        if (first.endsWith(".")) first = first.substring(0, first.length() - 1);
        if (first.length() > 1 && Character.isUpperCase(first.charAt(0)) && !Character.isUpperCase(first.charAt(1))) {
            first = first.substring(0, 1).toLowerCase(Locale.ROOT) + first.substring(1);
        }
        return first;
    }

    private static Object cut(Object value, int max) {
        if (!(value instanceof String s)) return value;
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }

    @Override
    public String toString() {
        return "MonidChatTools{" + monid + "}";
    }
}
