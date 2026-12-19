package dev.openuifx.monid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Finds the Monid endpoints for one request, live, so a model chooses from what Monid offers now
 * rather than from a list written into its prompt. {@link #find} works in three steps:
 *
 * <ol>
 *   <li>With a {@link MonidModel}, it asks the model for two to four short catalogue searches for
 *       the request, such as {@code daily weather forecast} and {@code news headlines}. Monid's
 *       search matches what an endpoint does, so a question asked as a person would ask it finds
 *       little. This is one model call, priced and receipted like any run. Without a model, or if
 *       the call fails, the request itself is the one search.</li>
 *   <li>It searches the catalogue with {@code /v1/discover} for each and takes the best match of
 *       each in turn, leaving out endpoints that answer with a language model.</li>
 *   <li>It reads each with {@code /v1/inspect} for its input fields and current price, and keeps
 *       those the provider may run and the budget can pay for.</li>
 * </ol>
 *
 * Searching and inspecting are free. {@link Found#promptSection()} describes the result for the
 * model that writes the answer. When discovery fails, or finds nothing the provider may run, the
 * finder falls back to a short list of endpoints that usually fit, and says so. Their prices are
 * read live too.
 *
 * <pre>{@code
 * var finder = new MonidToolFinder(monid, model);
 * finder.find("Should I visit Lisbon next week?").thenCompose(found ->
 *         model.ask(MonidModel.systemPrompt(found.promptSection()), null, question));
 * }</pre>
 */
public final class MonidToolFinder {
    /** How many endpoints to ask discover for, for each search. */
    public static final int DISCOVER_LIMIT = 8;
    /** How many endpoints to inspect and offer the model, at most. */
    public static final int MAX_TOOLS = 6;
    /** How many searches the model may ask for. */
    public static final int MAX_SEARCHES = 4;
    /** The heading of the request in the planning prompt, so a replay can tell that call from the answer's. */
    public static final String PLAN_HEADING = "## Question\n";
    private static final int MAX_FIELDS = 10;
    private static final int MAX_SUMMARY = 220;
    /** Words in a path that mean the endpoint answers with a language model's text rather than data. */
    private static final List<String> MODEL_WORDS = List.of("gemini", "chatgpt", "claude", "gpt", "llm", "/ai/", "perplexity");

    /** One entry of the short list: an endpoint, an input that works, and the row fields it returns. */
    private record Listed(String provider, String endpoint, String example, String rows) {}

    /** Endpoints that usually fit, for when discovery cannot be used. Their prices are read live. */
    private static final List<Listed> SHORT_LIST = List.of(
            new Listed("crawl4ai", "/google/maps-places", "{query: \"coffee\", location: \"Sydney NSW\", limit: 8}",
                    "name, rating, review_count, address, category, place_id"),
            new Listed("crawl4ai", "/google/news", "{query: \"JavaFX\", limit: 6}", "title, source, published, url"),
            new Listed("litescrape", "/google/search", "{queryParams: {q: \"javafx charts\", num: 6, fast_mode: true}}",
                    "position, title, link, snippet"),
            new Listed("litescrape", "/reddit/search", "{queryParams: {q: \"pixel 10\", limit: 8, sort: \"relevance\", time: \"month\"}}",
                    "title, subreddit, score, num_comments, published_at, link"),
            new Listed("litescrape", "/hackernews/stories", "{queryParams: {feed: \"top\", limit: 10}}",
                    "title, score, descendants (comments), by, url"),
            new Listed("crawl4ai", "/open-meteo/forecast", "{place: \"Sydney\", days: 7}",
                    "date, temp_max, temp_min, precipitation_chance, weather"),
            new Listed("crawl4ai", "/coingecko/markets", "{limit: 8}", "name, symbol, price, market_cap, change_24h"));

    /**
     * An endpoint offered to the model.
     *
     * @param summary   what it does, from Monid
     * @param price     its price as Monid states it now, such as {@code $0.00012 per call}
     * @param priceUsd  the base amount, for sorting
     * @param fields    its input fields, as {@code monid_inspect} gives them
     * @param shortList whether it came from the short list rather than from discovery
     */
    public record Tool(String provider, String endpoint, String summary, String price, double priceUsd,
                       List<Map<String, Object>> fields, boolean shortList) {
        public Tool {
            fields = List.copyOf(fields);
        }

        /** {@code provider endpoint}, as receipts name it. */
        public String label() {
            return provider + " " + endpoint;
        }

        /** An example with known row fields, even when discovery found this endpoint live. */
        String example() {
            return SHORT_LIST.stream().filter(l -> l.provider().equals(provider) && l.endpoint().equals(endpoint))
                    .map(l -> " Example input `" + l.example() + "` -> rows with " + l.rows() + ".").findFirst().orElse("");
        }

        /**
         * Learn the row shape without sending the question to every match. Skip tools that
         * would need a guessed identifier, URL or other required input.
         */
        Map<String, Object> sampleInput() {
            Map<String, Map<String, Object>> input = new LinkedHashMap<>();
            for (var field : fields) {
                String key = MonidGeneric.text(field.get("name"));
                String type = MonidGeneric.text(field.get("type"));
                if ("pathParams".equals(field.get("in"))) return null;
                Object value;
                if (Set.of("q", "query", "keyword", "search").contains(key) && type.equals("string")) {
                    if (!MonidGeneric.list(field.get("options")).isEmpty()) return null;
                    value = "coffee";
                } else if (BOUNDED.containsKey(key) && (type.equals("integer") || type.equals("number"))) {
                    int limit = MonidChatTools.ROWS;
                    if (field.get("maximum") instanceof Number max) limit = Math.min(limit, max.intValue());
                    if (limit < 1 || field.get("minimum") instanceof Number min && min.doubleValue() > limit) return null;
                    value = limit;
                } else {
                    if (Boolean.TRUE.equals(field.get("required"))) return null;
                    continue;
                }
                input.computeIfAbsent(MonidGeneric.text(field.get("in")), k -> new LinkedHashMap<>()).put(key, value);
            }
            if (input.isEmpty() && !fields.isEmpty()) return null;
            return new LinkedHashMap<>(input);
        }

        /** One line for the model: what the endpoint does, its price and the shape of its input. */
        String promptLine() {
            return "- `" + provider + "` `" + endpoint + "`: " + cut(summary, MAX_SUMMARY) + " Price now: " + price
                    + ". Input `" + signature(fields) + "`." + example();
        }
    }

    /**
     * What {@link #find} found.
     *
     * @param question what the endpoints were found for
     * @param searches what the catalogue was searched for
     * @param planned  whether a model chose the searches; otherwise the question was the search
     * @param tools    the endpoints, best match first
     * @param fallback whether these are the short list because discovery could not be used
     * @param reason   why discovery could not be used, or an empty string
     */
    public record Found(String question, List<String> searches, boolean planned, List<Tool> tools, boolean fallback, String reason) {
        public Found {
            searches = List.copyOf(searches);
            tools = List.copyOf(tools);
        }

        /** The endpoints for a system prompt, in place of the short list in {@link MonidToolProvider#systemPromptSnippet()}. */
        public String promptSection() {
            if (tools.isEmpty()) {
                return "No endpoints could be found for this request. Say so in a `Callout` instead of binding a `Query`.";
            }
            String intro = fallback
                    ? "Monid's search could not be used for this request (" + reason + "), so these are endpoints that usually fit."
                    + " Choose from them; each price is Monid's now, and each run is priced again before it is sent:"
                    : "Monid's search found these endpoints for this request. Choose from them; each price is Monid's now,"
                    + " and each run is priced again before it is sent:";
            return intro + "\n" + tools.stream().map(Tool::promptLine).collect(Collectors.joining("\n"));
        }

        /** The endpoints and their prices on one line, such as {@code crawl4ai /google/news $0.00012 per call}. */
        public String summary() {
            return tools.stream().map(t -> t.label() + " " + t.price()).collect(Collectors.joining(", "));
        }
    }

    private final MonidToolProvider monid;
    private final MonidModel planner;

    /** A finder that searches for the request as it is written. */
    public MonidToolFinder(MonidToolProvider monid) {
        this(monid, null);
    }

    /** A finder that asks {@code planner} what to search for first; {@code null} searches for the request as written. */
    public MonidToolFinder(MonidToolProvider monid, MonidModel planner) {
        this.monid = Objects.requireNonNull(monid, "monid");
        this.planner = planner;
    }

    /**
     * The short list as a prompt section, for a model that cannot call {@code monid_discover}: each
     * endpoint with an input that works and the row fields it returns. It names no prices, since
     * prices change; the provider checks each one before it runs.
     */
    public static String shortList() {
        return "Endpoints that usually fit (the provider checks each price before it runs):\n" + SHORT_LIST.stream()
                .map(l -> "- `" + l.provider() + "` `" + l.endpoint() + "` `" + l.example() + "` -> rows with " + l.rows() + ".")
                .collect(Collectors.joining("\n"));
    }

    /** The prompt that asks a model what to search the catalogue for. */
    public static String planPrompt(String question) {
        return """
                You choose searches for a catalogue of thousands of paid data APIs: weather, maps and places, reviews, news, \
                web search, Reddit and other forums, Hacker News, jobs, companies, prices, markets, trends and more. \
                The catalogue matches what an API does, not the question itself.
                Write 2 to %d short searches, one per line, each naming one kind of data that would help answer the question below, \
                such as "daily weather forecast" or "news headlines search". Write only the searches, with no numbering.

                %s%s
                """.formatted(MAX_SEARCHES, PLAN_HEADING, question.strip());
    }

    /** The searches in a model's reply: one a line, without numbering, quotes or bullets, at most {@link #MAX_SEARCHES}. */
    static List<String> searches(String reply) {
        List<String> out = new ArrayList<>();
        for (String line : reply.split("\\R")) {
            String s = line.strip().replaceFirst("^(?:[-*•]|\\d+[.)])\\s*", "").replaceAll("^[\"'`]+|[\"'`.]+$", "").strip();
            if (s.isEmpty() || s.length() > 60 || s.split("\\s+").length > 7 || s.endsWith(":") || s.contains("://")) continue;
            if (out.stream().noneMatch(s::equalsIgnoreCase)) out.add(s);
            if (out.size() == MAX_SEARCHES) break;
        }
        return out;
    }

    /**
     * Finds endpoints for {@code question}: chooses the searches, discovers each, and inspects the
     * best {@link #MAX_TOOLS} for their fields and price. Falls back to the short list when discovery
     * fails or leaves nothing. Never fails itself. Cancelling it cancels the planning call.
     */
    public CompletableFuture<Found> find(String question) {
        String q = Objects.requireNonNull(question, "question").strip();
        CompletableFuture<MonidModel.Reply> planning = planner == null
                ? CompletableFuture.failedFuture(new MonidException(0, "INVALID_ARGS", "no planner"))
                : planner.complete(planPrompt(q));
        CompletableFuture<Found> found = planning.handle((reply, failure) -> {
            List<String> planned = failure == null ? searches(reply.text()) : List.of();
            return planned.isEmpty() ? discover(q, List.of(q), false) : discover(q, planned, true);
        }).thenCompose(next -> next);
        found.whenComplete((v, e) -> { if (found.isCancelled()) planning.cancel(true); });
        return found;
    }

    private CompletableFuture<Found> discover(String question, List<String> searches, boolean planned) {
        List<CompletableFuture<Map<String, Object>>> results = searches.stream().map(s -> monid.discover(s, DISCOVER_LIMIT)).toList();
        return CompletableFuture.allOf(results.toArray(CompletableFuture[]::new)).handle((ignored, any) -> {
            List<List<String[]>> each = new ArrayList<>();
            String failed = null;
            for (CompletableFuture<Map<String, Object>> result : results) {
                if (result.isCompletedExceptionally()) {
                    failed = reason(result.handle((v, e) -> e).join());
                    continue;
                }
                each.add(best(result.join()));
            }
            if (each.isEmpty()) return shortList(question, searches, planned, failed);
            // Take from each search in turn, so every side of the question is represented.
            List<String[]> picks = new ArrayList<>();
            for (int i = 0; picks.size() < MAX_TOOLS && each.stream().anyMatch(list -> !list.isEmpty()); i++) {
                for (List<String[]> list : each) {
                    if (list.isEmpty() || picks.size() == MAX_TOOLS) continue;
                    String[] next = list.remove(0);
                    if (picks.stream().noneMatch(p -> p[0].equals(next[0]) && p[1].equals(next[1]))) picks.add(next);
                }
            }
            return inspectAll(picks, false).thenCompose(tools -> tools.isEmpty()
                    ? shortList(question, searches, planned, "it found no endpoint the provider may run")
                    : CompletableFuture.completedFuture(new Found(question, searches, planned, tools, false, "")));
        }).thenCompose(next -> next);
    }

    /**
     * One search's endpoints, best match first, without ones that answer with a language model and
     * without Monid's free {@code sft} endpoints, which the provider's presets already serve.
     */
    private static List<String[]> best(Map<String, Object> result) {
        List<String[]> rows = new ArrayList<>();
        for (Object row : MonidGeneric.list(result.get("rows"))) {
            Map<String, Object> r = MonidGeneric.map(row);
            String provider = MonidGeneric.text(r.get("provider"));
            String endpoint = MonidGeneric.text(r.get("endpoint"));
            if (provider.isEmpty() || endpoint.isEmpty() || provider.equals("sft") || answersWithAModel(endpoint)) continue;
            rows.add(new String[]{provider, endpoint});
        }
        return rows;
    }

    private CompletableFuture<Found> shortList(String question, List<String> searches, boolean planned, String reason) {
        List<String[]> picks = SHORT_LIST.stream().map(l -> new String[]{l.provider(), l.endpoint()}).toList();
        return inspectAll(picks, true).thenApply(tools -> new Found(question, searches, planned, tools, true,
                reason == null ? "it failed" : reason));
    }

    /**
     * Inspects each endpoint at once and keeps, in order, the ones that could be read, only read,
     * and whose cheapest call the budget can still pay for.
     */
    private CompletableFuture<List<Tool>> inspectAll(List<String[]> picks, boolean shortList) {
        List<CompletableFuture<Tool>> reads = picks.stream().map(p -> monid.inspect(p[0], p[1])
                .handle((inspection, failure) -> usable(inspection, failure) ? tool(p[0], p[1], inspection, shortList) : null)).toList();
        return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new)).thenApply(ignored -> {
            List<Tool> tools = new ArrayList<>();
            for (CompletableFuture<Tool> read : reads) if (read.join() != null) tools.add(read.join());
            return Collections.unmodifiableList(tools);
        });
    }

    private boolean usable(Map<String, Object> inspection, Throwable failure) {
        if (failure != null) return false;
        if (!Boolean.TRUE.equals(inspection.get("readOnly")) && !monid.allowsSideEffects()) return false;
        // A price no input can bound, such as a tier metered on the output, would be refused at run time.
        if (MonidPricing.quote(inspection.get("rawPrice"), BOUNDED, MonidGeneric.defaults(inspection)).usd() == null) return false;
        return MonidPricing.cheapestUsd(inspection.get("rawPrice")) <= monid.callLimitUsd() + 1e-12;
    }

    /** A small result count under each name endpoints use for one, to tell a price an input can bound from one it cannot. */
    private static final Map<String, Object> BOUNDED = Map.of("limit", 5, "maxResults", 5, "max_results", 5, "maxItems", 5,
            "max_items", 5, "count", 5, "num", 5, "results", 5);

    private static Tool tool(String provider, String endpoint, Map<String, Object> inspection, boolean shortList) {
        String summary = MonidGeneric.text(inspection.get("summary"));
        if (summary.isBlank()) summary = MonidGeneric.text(inspection.get("description"));
        List<Map<String, Object>> fields = MonidGeneric.list(inspection.get("fields")).stream().map(MonidGeneric::map).toList();
        return new Tool(provider, endpoint, summary, MonidGeneric.text(inspection.get("price")),
                inspection.get("priceUsd") instanceof Number n ? n.doubleValue() : Double.MAX_VALUE, fields, shortList);
    }

    private static boolean answersWithAModel(String endpoint) {
        String path = endpoint.toLowerCase(Locale.ROOT);
        return MODEL_WORDS.stream().anyMatch(path::contains);
    }

    private static String reason(Throwable failure) {
        Throwable cause = failure.getCause() != null && !(failure instanceof MonidException) ? failure.getCause() : failure;
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message.replaceAll("\\.$", "");
    }

    /** The input fields as a compact shape, such as {@code {query: string required, limit: integer 1..50 default 10}}. */
    static String signature(List<Map<String, Object>> fields) {
        List<Map<String, Object>> shown = new ArrayList<>(fields);
        // Required fields first, then the rest in schema order, up to a few.
        shown.sort((a, b) -> Boolean.compare(Boolean.TRUE.equals(b.get("required")), Boolean.TRUE.equals(a.get("required"))));
        if (shown.size() > MAX_FIELDS) shown = shown.subList(0, MAX_FIELDS);
        Map<String, List<String>> parts = new java.util.LinkedHashMap<>();
        for (Map<String, Object> f : shown) {
            parts.computeIfAbsent(MonidGeneric.text(f.get("in")), k -> new ArrayList<>()).add(field(f));
        }
        if (parts.isEmpty()) return "{}";
        if (parts.keySet().equals(java.util.Set.of("body"))) return "{" + String.join(", ", parts.get("body")) + "}";
        return "{" + parts.entrySet().stream().map(e -> e.getKey() + ": {" + String.join(", ", e.getValue()) + "}")
                .collect(Collectors.joining(", ")) + "}";
    }

    private static String field(Map<String, Object> f) {
        StringBuilder out = new StringBuilder(MonidGeneric.text(f.get("name"))).append(": ").append(MonidGeneric.text(f.get("type")));
        if (Boolean.TRUE.equals(f.get("required"))) {
            out.append(" required");
            String about = MonidGeneric.text(f.get("description")).strip();
            if (!about.isEmpty()) out.append(" (").append(cut(about, 70).replaceAll("\\.$", "")).append(")");
        }
        List<Object> options = MonidGeneric.list(f.get("options"));
        if (!options.isEmpty()) {
            out.append(" ").append(options.stream().limit(6).map(o -> o instanceof String s ? "\"" + s + "\"" : String.valueOf(o))
                    .collect(Collectors.joining("|")));
            if (options.size() > 6) out.append("|…");
        }
        if (f.get("minimum") instanceof Number lo && f.get("maximum") instanceof Number hi) {
            out.append(" ").append(number(lo)).append("..").append(number(hi));
        } else if (f.get("maximum") instanceof Number hi) {
            out.append(" up to ").append(number(hi));
        }
        if (f.containsKey("default") && f.get("default") != null && !(f.get("default") instanceof Map<?, ?>) && !(f.get("default") instanceof List<?>)) {
            Object d = f.get("default");
            out.append(" default ").append(d instanceof String s ? "\"" + cut(s, 30) + "\"" : d instanceof Number n ? number(n) : String.valueOf(d));
        }
        return out.toString();
    }

    private static String number(Number n) {
        double d = n.doubleValue();
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static String cut(String text, int max) {
        String flat = text.strip().replaceAll("\\s+", " ");
        if (flat.length() <= max) return flat.endsWith(".") ? flat : flat + ".";
        int end = flat.lastIndexOf(' ', max - 1);
        return flat.substring(0, end > max / 2 ? end : max - 1) + "…";
    }
}
