package dev.openuifx.monid;

import dev.openuifx.api.ToolProvider;
import javafx.application.Platform;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * {@link ToolProvider} backed by the <a href="https://monid.ai">Monid</a> tool gateway.
 *
 * <p>Four generic tools reach any Monid endpoint: {@code monid_discover} finds endpoints for a
 * task, {@code monid_inspect} reads an endpoint's input fields and price, {@code monid_run} runs
 * it, and {@code monid_wallet} reads the balance. Six presets map OpenUI tool names onto Monid's
 * free {@code sft} Reddit and YouTube endpoints and normalize their output.
 *
 * <p>Before a paid run the provider reads the endpoint's price and refuses the call when the price
 * is open-ended, when the run would take the session past its budget, or when one call could cost
 * more than a per-call cap, if the builder set one. It refuses endpoints that may send, write, buy
 * or delete unless the builder allows side effects. A run Monid answers with {@code 202} is polled
 * until it finishes. Every run produces a {@link MonidReceipt} with the cost from Monid's own
 * billing record, and {@link #addRunListener} reports each run as it is priced, sent and settled.
 *
 * <p>With {@link Builder#journal(Path)} the provider writes its runs in progress to disk, so after a
 * restart a run that may have started is found at Monid before anything is sent again, and a run
 * already counted is never counted twice. See {@link #reconcile()}.
 *
 * <p>API keys are supplied via {@code MONID_API_KEY} ({@link #fromEnv()}) or constructor
 * arguments and are never logged or included in string representations or error messages.
 */
public final class MonidToolProvider implements ToolProvider {
    public static final String ENV_API_KEY = "MONID_API_KEY";
    public static final String DEFAULT_BASE_URL = "https://api.monid.ai";
    public static final double DEFAULT_SESSION_BUDGET = 0.05;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(45);
    public static final Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(15);
    public static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(2);
    public static final Duration DEFAULT_RUN_TIMEOUT = Duration.ofMinutes(3);
    public static final int DEFAULT_MAX_CACHE_ENTRIES = 128;

    /** Finds endpoints for a task: {@code {query, limit?}}. */
    public static final String DISCOVER = "monid_discover";
    /** Reads an endpoint's fields and price: {@code {provider, endpoint}}. */
    public static final String INSPECT = "monid_inspect";
    /** Runs an endpoint: {@code {provider, endpoint, input}}. */
    public static final String RUN = "monid_run";
    /** Reads the wallet balance: {@code {}}. */
    public static final String WALLET = "monid_wallet";

    private static final String PROVIDER_SFT = "sft";
    /** How many recent runs to read, and how far from the lost POST a run may start, when looking for a lost run. */
    private static final int LOST_RUN_PAGE = 50;
    private static final long LOST_RUN_WINDOW_SECONDS = 60;
    /** The statuses a run ends in. */
    private static final Set<String> ENDED = Set.of("COMPLETED", "FAILED", "STOPPED", "TIMED_OUT", "BLOCKED");
    private static final Set<String> VALID_SORTS = Set.of("hot", "new", "top");
    private static final Set<String> VALID_WINDOWS = Set.of(
            "yesterday", "this-week", "this-month", "this-year", "all-time");

    /** Each preset tool name and its Monid {@code sft} endpoint, in prompt order. */
    private static final Map<String, String> TOOLS;
    private static final Set<String> TOOL_NAMES;
    static {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("reddit_top", "/free/reddit/subreddit-posts");
        map.put("reddit_post", "/free/reddit/post");
        map.put("reddit_comments", "/free/reddit/comments");
        map.put("reddit_search", "/free/reddit/search");
        map.put("youtube_search", "/free/youtube/search");
        map.put("youtube_video", "/free/youtube/video");
        TOOLS = Collections.unmodifiableMap(map);
        Set<String> names = new LinkedHashSet<>(List.of(DISCOVER, INSPECT, RUN, WALLET));
        names.addAll(map.keySet());
        TOOL_NAMES = Collections.unmodifiableSet(names);
    }

    private record CacheEntry(Map<String, Object> value, Instant expiresAt) {
        boolean isValid(Instant now) { return now.isBefore(expiresAt); }
    }

    private final String apiKey;
    private final String apiBase;
    /** The per-call cap, or {@code null} for none: a call may then use what is left of the budget. */
    private final Double callCap;
    private final double sessionBudget;
    private final Duration timeout;
    private final Duration cacheTtl;
    private final Duration pollInterval;
    private final int maxPolls;
    private final int maxCacheEntries;
    private final boolean allowSideEffects;
    private final HttpClient http;
    private final Clock clock;
    private final Executor receiptExecutor;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Map<String, Object>> inspections = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Flight> running = new ConcurrentHashMap<>();
    /** Runs Monid still holds after a timeout or cancel, by request, so a repeat call polls instead of paying again. */
    private final ConcurrentHashMap<String, String> unfinished = new ConcurrentHashMap<>();
    /** Calls whose POST failed in transit, with when it was sent: Monid may have started them. */
    private final ConcurrentHashMap<String, Instant> uncertain = new ConcurrentHashMap<>();
    /** Runs whose cost is counted, which a lost request is never matched to. */
    private final Set<String> countedRuns = ConcurrentHashMap.newKeySet();
    private final List<Consumer<MonidReceipt>> listeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<MonidRunEvent>> runListeners = new CopyOnWriteArrayList<>();
    private final AtomicLong runIds = new AtomicLong();
    /** The journal of runs in progress, or {@code null} when the builder set none. */
    private final MonidJournal journal;
    /** Requests a previous process left open, by key, until each is resolved. */
    private final ConcurrentHashMap<String, MonidJournal.Entry> restored = new ConcurrentHashMap<>();
    private final List<MonidReceipt> receipts = new CopyOnWriteArrayList<>();
    private final Map<String, Double> held = new LinkedHashMap<>();
    private double spent;

    /** Create a provider with the given Monid API key and default settings. */
    public MonidToolProvider(String apiKey) {
        this(builder(apiKey));
    }

    private MonidToolProvider(Builder b) {
        this.apiKey = b.apiKey;
        String base = b.baseUrl.endsWith("/") ? b.baseUrl.substring(0, b.baseUrl.length() - 1) : b.baseUrl;
        if (base.endsWith("/v1/run")) base = base.substring(0, base.length() - "/v1/run".length());
        this.apiBase = base;
        this.callCap = b.maxCost;
        this.sessionBudget = b.sessionBudget;
        this.timeout = b.timeout;
        this.cacheTtl = b.cacheTtl;
        this.pollInterval = b.pollInterval;
        this.maxPolls = (int) Math.max(1, Math.min(Integer.MAX_VALUE, b.runTimeout.toMillis() / Math.max(1, b.pollInterval.toMillis())));
        this.maxCacheEntries = b.maxCacheEntries;
        this.allowSideEffects = b.allowSideEffects;
        this.clock = b.clock;
        this.receiptExecutor = b.receiptExecutor != null ? b.receiptExecutor : MonidToolProvider::onFxThread;
        this.http = b.httpClient != null
                ? b.httpClient
                : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        this.journal = b.journalDir == null ? null : new MonidJournal(b.journalDir, b.clock);
        if (journal != null) {
            MonidJournal.State state = journal.load();
            countedRuns.addAll(state.counted().keySet());
            for (MonidJournal.Entry e : state.open().values()) {
                // What a run left open may still cost is held against this session's budget until it is resolved.
                held.put(e.key(), e.capUsd());
                if (e.runId() != null) unfinished.put(e.key(), e.runId());
                else uncertain.put(e.key(), e.sent());
                restored.put(e.key(), e);
            }
        }
    }

    /** Create a provider from {@code MONID_API_KEY} when present and non-blank. */
    public static Optional<MonidToolProvider> fromEnv() {
        String key = System.getenv(ENV_API_KEY);
        if (key == null || key.isBlank()) return Optional.empty();
        return Optional.of(new MonidToolProvider(key.trim()));
    }

    /** Start a builder with an explicit Monid API key. */
    public static Builder builder(String apiKey) {
        return new Builder(apiKey);
    }

    /** Ordered, unmodifiable set of the tool names this provider serves: the generic tools, then the presets. */
    public static Set<String> supportedTools() {
        return TOOL_NAMES;
    }

    /** The tool names, listed in the {@code tool-not-found} hint. Same as {@link #supportedTools()}. */
    @Override
    public Set<String> toolNames() {
        return TOOL_NAMES;
    }

    /**
     * System-prompt addendum describing the Monid tools so an LLM emits {@code Query(...)}
     * statements bound to native tables and charts. It ends with {@link MonidToolFinder#shortList()},
     * a few endpoints that usually fit, for a model that cannot call {@code monid_discover} itself.
     * An app that finds endpoints for each request should use {@link #systemPromptSnippet(String)}
     * with {@link MonidToolFinder.Found#promptSection()} instead.
     */
    public static String systemPromptSnippet() {
        return systemPromptSnippet(MonidToolFinder.shortList());
    }

    /**
     * The same addendum with {@code endpoints} in place of the short list: the endpoints the model
     * should choose from, such as the ones {@link MonidToolFinder} found for this request.
     */
    public static String systemPromptSnippet(String endpoints) {
        return """

                ## Live Data Tools (Monid)
                You have live data tools available via OpenUI Lang `Query(toolName, args, defaultValue)`.
                Always pass a default object with `rows: []` (or empty fields for single-item tools) so the UI renders immediately while live data loads, then updates in place.

                ### Any Monid endpoint: discover, inspect, run
                Monid offers thousands of data endpoints (maps, reviews, search, social, jobs, companies). Use them in three steps:
                - `monid_discover`: `{query: string, limit?: 1-20}` -> `{query, count, hidden, rows: [{provider, providerName, endpoint, description, price, priceUsd, priceType, status, p50Ms}]}`. Endpoints the budget cannot pay for or marked down are left out.
                - `monid_inspect`: `{provider: string, endpoint: string}` -> `{provider, endpoint, description, summary, price, priceUsd, docUrl, count, fields: [{name, in, type, required, description, options, default}]}`. Read the fields before you run.
                - `monid_run`: `{provider: string, endpoint: string, input: {...the endpoint's body fields...}}` -> `{status, runId, count, rows: [...], item, cost, receipt: {provider, endpoint, cost, costUsd, estimate, ms, runId, cached}}`. Nested fields are flattened with underscores, so `author: {name}` becomes `author_name`. Lists of plain values become comma-separated text. Fields an endpoint takes as `queryParams` go in `input: {queryParams: {...}}`.
                - `monid_wallet`: `{}` -> `{balance, held, available, currency, text}`.
                Runs cost real money. The provider checks each price before it sends a run and refuses one whose price is open-ended or that would take the session past its budget; the Query then fails with a clear message. Prefer the cheapest endpoint that fits, and ask for small result counts (a `limit` of 5 to 10). Only read-only endpoints run; ones that send, write, buy or delete are refused.
                If you can call `monid_discover`, `monid_inspect` and `monid_run` as functions, do that before you write any OpenUI: discover endpoints for the task, inspect the best one to learn its fields and price, and run it once with a small `limit` when you need the real row field names. Then write the program and bind `Query("monid_run", {provider, endpoint, input}, default)` with the same input and a default such as `{count: 0, rows: [], cost: ""}`. The same run within 15 minutes comes from the cache and costs nothing. Do not paste rows from a function result into the program; bind them with the Query.
                Without those functions: run an endpoint listed below. When none fits, show `monid_discover` results in a Table so the user can see the options and prices.
                """ + endpoints.strip() + """

                Use `HorizontalBarChart` when category labels are long, such as place names.
                Example: a places search with the cost from its receipt:
                ```
                places = Query("monid_run", {provider: "crawl4ai", endpoint: "/google/maps-places", input: {query: "coffee", location: "Sydney NSW", limit: 8}}, {count: 0, rows: [], cost: ""})
                tbl = Table([Col("Name", places.rows.name), Col("Rating", places.rows.rating, "number"), Col("Reviews", places.rows.review_count, "number"), Col("Address", places.rows.address)])
                chart = HorizontalBarChart(places.rows.name, [Series("Reviews", places.rows.review_count)], "grouped", "Reviews")
                spend = TextContent("Monid run " + places.receipt.runId + " cost " + places.cost, "small")
                ```

                ### Presets (free)
                - `reddit_top`: `{subreddit: string, sort?: "top"|"hot"|"new", limit?: 1-25, postedWithin?: "yesterday"|"this-week"|"this-month"|"this-year"|"all-time"}` -> `{subreddit, sort, count, rows: [{rank, id, title, shortTitle, subreddit, author, upvotes, comments, postedAt, date, url, text}]}`
                - `reddit_post`: `{url: string}` (Reddit URL or post id) -> `{id, title, subreddit, author, upvotes, upvoteRatio, comments, postedAt, date, url, text, thumbnailUrl}`
                - `reddit_comments`: `{url: string, limit?: 1-25}` -> `{count, rows: [{id, author, text, upvotes, replies, depth, postedAt, date}]}`
                - `reddit_search`: `{query: string, limit?: 1-10, postedWithin?: "yesterday"|"this-week"|"this-month"|"this-year"|"all-time"}` -> `{query, count, rows: [{rank, id, title, shortTitle, subreddit, author, upvotes, comments, postedAt, date, url, text}]}`
                - `youtube_search`: `{query: string, limit?: 1-10}` -> `{query, count, rows: [{rank, id, title, shortTitle, channel, author, views, likes, comments, durationSeconds, duration, postedAt, date, url, thumbnailUrl, text}]}`
                - `youtube_video`: `{id: string}` (11-char video id or YouTube URL) -> `{id, title, channel, author, views, likes, comments, durationSeconds, duration, postedAt, date, url, thumbnailUrl, text}`

                Example binding a live Monid query to a BarChart and Table:
                ```
                $sub = "java"
                posts = Query("reddit_top", {subreddit: $sub, limit: 8}, {subreddit: "java", count: 0, rows: []})
                chart = BarChart(posts.rows.shortTitle, [Series("Upvotes", posts.rows.upvotes)], "grouped", "Post", "Upvotes")
                tbl = Table([Col("Title", posts.rows.title), Col("Author", posts.rows.author), Col("Upvotes", posts.rows.upvotes, "number"), Col("Comments", posts.rows.comments, "number")])
                ```
                Prefer `shortTitle` for chart category labels and `title` for table rows. Bind a `Select` to `$sub` so switching options re-runs the `Query` automatically.
                """;
    }

    /**
     * Parse a recorded Monid {@code /v1/run} JSON envelope and normalize its output with the
     * exact same pipeline used for live calls. Useful for offline replay and deterministic tests.
     */
    public static Map<String, Object> parseAndNormalize(String tool, String responseJson) {
        return parseAndNormalize(tool, responseJson, Map.of());
    }

    static Map<String, Object> parseAndNormalize(String tool, String responseJson, Map<String, Object> requestBody) {
        if (!TOOLS.containsKey(tool)) {
            throw new MonidException(0, "UNKNOWN_TOOL", "Unknown Monid tool: " + tool);
        }
        Map<String, Object> envelope = parseEnvelope(tool, 200, responseJson);
        validateEnvelope(tool, 200, envelope, DEFAULT_SESSION_BUDGET);
        return MonidNormalizer.normalize(tool, envelope.get("output"), requestBody);
    }

    /** Clear all cached responses and endpoint inspections. */
    public void clearCache() {
        cache.clear();
        inspections.clear();
    }

    /** Number of currently stored cache entries (including entries awaiting expiry eviction). */
    public int cacheSize() {
        return cache.size();
    }

    /**
     * The most one call may cost, in USD: the per-call cap when the builder set one, otherwise the
     * session budget. Without a cap a call may use whatever the budget has left.
     */
    public double maxCost() {
        return callCap != null ? callCap : sessionBudget;
    }

    /** Whether the builder set a per-call cap below the session budget. */
    public boolean hasCallCap() {
        return callCap != null;
    }

    /** What the session budget has left for the next call, in USD: the budget less what is spent and reserved. */
    public synchronized double availableUsd() {
        return Math.max(0, sessionBudget - committed(null));
    }

    /** The most the next call may cost: the per-call cap, if there is one, within what the budget has left. */
    public double callLimitUsd() {
        return Math.min(maxCost(), availableUsd());
    }

    /** The most this provider will spend in its lifetime, in USD. */
    public double sessionBudget() {
        return sessionBudget;
    }

    /** Whether runs may reach endpoints that send, write, buy or delete. False unless the builder said so. */
    public boolean allowsSideEffects() {
        return allowSideEffects;
    }

    /** What runs have cost so far, in USD, from Monid's billing records. */
    public synchronized double spentUsd() {
        return spent;
    }

    /** Every receipt so far, oldest first. */
    public List<MonidReceipt> receipts() {
        return List.copyOf(receipts);
    }

    /**
     * Calls {@code listener} with each new receipt. Listeners run on the JavaFX application
     * thread when the toolkit is running, unless the builder set another executor.
     */
    public void addReceiptListener(Consumer<MonidReceipt> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeReceiptListener(Consumer<MonidReceipt> listener) {
        listeners.remove(listener);
    }

    /**
     * Calls {@code listener} with each step of each paid run: priced and about to be sent, refused,
     * finished with its receipt, or failed. Listeners run where receipt listeners do.
     */
    public void addRunListener(Consumer<MonidRunEvent> listener) {
        runListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeRunListener(Consumer<MonidRunEvent> listener) {
        runListeners.remove(listener);
    }

    /** Whether this provider keeps a journal of its runs on disk. */
    public boolean hasJournal() {
        return journal != null;
    }

    /** How many runs a previous process left open that are not resolved yet. */
    public int openFromBefore() {
        return restored.size();
    }

    @Override
    public CompletableFuture<?> call(String tool, Map<String, Object> args) {
        Map<String, Object> safeArgs = args != null ? args : Map.of();
        try {
            switch (tool) {
                case DISCOVER -> {
                    return discover(requireString(tool, safeArgs, "query"), optionalInt(tool, safeArgs, "limit", 10, 1, 20));
                }
                case INSPECT -> {
                    return inspect(requireString(tool, safeArgs, "provider"), requireString(tool, safeArgs, "endpoint"));
                }
                case RUN -> {
                    Object input = safeArgs.get("input");
                    if (input != null && !(input instanceof Map<?, ?>)) {
                        throw new MonidException(0, "INVALID_ARGS", "monid_run requires 'input' to be an object.");
                    }
                    return run(requireString(tool, safeArgs, "provider"), requireString(tool, safeArgs, "endpoint"),
                            MonidGeneric.map(input));
                }
                case WALLET -> {
                    return wallet();
                }
                default -> {
                    return TOOLS.containsKey(tool) ? callPreset(tool, safeArgs) : null;
                }
            }
        } catch (MonidException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
    }

    /** Endpoints for a task, as rows: provider, endpoint, description, price, priceUsd, status and p50Ms. */
    public CompletableFuture<Map<String, Object>> discover(String query, int limit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", Objects.requireNonNull(query, "query").strip());
        body.put("limit", Math.max(1, Math.min(20, limit)));
        // false would request only endpoints with side effects. Omit the filter to search all.
        if (!allowSideEffects) body.put("readonly", true);
        return send("discover", post("/v1/discover", body))
                .thenApply(r -> MonidGeneric.discover(checkJson("discover", r), query.strip(), callLimitUsd(), allowSideEffects));
    }

    /** An endpoint's input fields, price and documentation link. Free; kept until {@link #clearCache()}. */
    public CompletableFuture<Map<String, Object>> inspect(String provider, String endpoint) {
        String key = provider + " " + endpoint;
        Map<String, Object> known = inspections.get(key);
        if (known != null) return CompletableFuture.completedFuture(known);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("provider", provider);
        body.put("endpoint", endpoint);
        return send("inspect " + key, post("/v1/inspect", body)).thenApply(r -> {
            Map<String, Object> inspection = MonidGeneric.inspect(checkJson("inspect " + key, r));
            inspections.put(key, inspection);
            return inspection;
        });
    }

    /** The wallet balance: {@code balance}, {@code held}, {@code available}, {@code currency} and {@code text}. */
    public CompletableFuture<Map<String, Object>> wallet() {
        HttpRequest request = request("/v1/wallet/balance").GET().build();
        return send("wallet", request).thenApply(r -> MonidGeneric.wallet(checkJson("wallet", r)));
    }

    /**
     * The price check for an input, without running anything: what one call would cost, whether
     * that is exact, and why the run would be refused, if it would.
     */
    public CompletableFuture<Map<String, Object>> quote(String provider, String endpoint, Map<String, Object> input) {
        return inspect(provider, endpoint).thenApply(inspection -> {
            MonidPricing.Quote quote = quoteFor(inspection, shapeInput(input));
            Map<String, Object> result = new LinkedHashMap<>();
            if (quote.usd() != null) result.put("usd", quote.usd());
            result.put("exact", quote.exact());
            result.put("text", quote.label());
            String label = provider + " " + endpoint;
            String refusal = writeRefusal(label, inspection);
            if (refusal == null) refusal = refusal(label, quote);
            result.put("allowed", refusal == null);
            result.put("reason", refusal == null ? "" : refusal);
            return Collections.unmodifiableMap(result);
        });
    }

    /**
     * Runs any Monid endpoint. {@code input} is the endpoint's body, or a map with {@code body},
     * {@code queryParams} and {@code pathParams}. Checks the price first, polls a {@code 202} run,
     * and completes with {@code rows}, {@code item}, {@code output}, {@code cost} and
     * {@code receipt}. After a timeout the run id is kept, so the same call later resumes polling
     * instead of starting a second paid run.
     *
     * <p>Each call gets its own future. Identical calls at once share one paid run, and cancelling
     * one caller's future leaves the others waiting. When the last caller cancels, nothing is sent
     * if the run had not been sent yet; otherwise the run is stopped at Monid and its reservation
     * stays until Monid says what it cost. An identical call made meanwhile waits for that, then
     * starts again with the real cost counted, so it never pays twice past the budget.
     */
    public CompletableFuture<Map<String, Object>> run(String provider, String endpoint, Map<String, Object> input) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(endpoint, "endpoint");
        Map<String, Object> runInput = shapeInput(input);
        String key = keyOf(provider, endpoint, runInput);
        Map<String, Object> hit = cached(key);
        if (hit != null) return CompletableFuture.completedFuture(fromCache(provider, endpoint, hit));
        Flight flight = new Flight(provider, endpoint, runInput, key, MonidJournal.digest(comparable(runInput)), false);
        // Claim the key atomically, so two callers at once share one paid run.
        Flight active = running.putIfAbsent(key, flight);
        if (active != null) {
            CompletableFuture<Map<String, Object>> shared = active.join();
            return shared != null ? shared : after(active, provider, endpoint, input);
        }
        CompletableFuture<Map<String, Object>> mine = flight.join();
        // A run that finished between the cache check and the claim is in the cache now.
        hit = cached(key);
        if (hit != null) {
            flight.succeed(fromCache(provider, endpoint, hit));
            return mine;
        }
        inspect(provider, endpoint).whenComplete((inspection, failure) -> {
            if (failure != null) flight.fail(unwrap(failure));
            else prepare(flight, inspection);
        });
        return mine;
    }

    /** A request's key: provider, endpoint and a digest of the input, so the journal never holds the input itself. */
    private static String keyOf(String provider, String endpoint, Map<String, Object> runInput) {
        return provider + " " + endpoint + " " + MonidJournal.digest(MonidJson.canonical(runInput));
    }

    /**
     * Resolves the runs a previous process left open, as its journal recorded them. A run whose id
     * is known is read with {@code GET /v1/runs/:id}: if it ended, its cost is counted once, with a
     * receipt, and a completed result is cached, so asking the same again costs nothing. A request
     * that may or may not have started is looked for as a lost request is (see {@link #run}); when
     * Monid holds no such run it is cleared, and sending it again is safe. Nothing is ever sent
     * again from here. A run still going, or one that cannot be read now, stays open, and the same
     * call later resumes it. Completes at once without a journal.
     */
    public CompletableFuture<Recovery> reconcile() {
        List<Flight> flights = new ArrayList<>();
        for (MonidJournal.Entry e : List.copyOf(restored.values())) {
            Flight f = new Flight(e.provider(), e.endpoint(), Map.of(), e.key(), e.match(), true);
            // A call already working on this request resolves it itself.
            if (running.putIfAbsent(e.key(), f) != null) continue;
            synchronized (this) {
                f.cap = held.getOrDefault(e.key(), e.capUsd());
            }
            flights.add(f);
            String runId = unfinished.get(e.key());
            if (runId != null) {
                check(f, runId);
                continue;
            }
            Instant lost = uncertain.remove(e.key());
            if (lost == null) {
                f.end();
                continue;
            }
            findLostRun(f, lost).whenComplete((found, failure) -> {
                if (failure != null) {
                    uncertain.put(f.key, lost);
                    f.fail(unwrap(failure));
                } else if (found != null) {
                    adopt(f, found);
                    check(f, found);
                } else {
                    // Monid holds no run for it: nothing was charged, and nothing is held for it any more.
                    release(f.key);
                    cleared(f.key);
                    f.nothing = true;
                    f.end();
                }
            });
        }
        return CompletableFuture.allOf(flights.stream().map(f -> f.settled).toArray(CompletableFuture[]::new))
                .thenApply(ignored -> new Recovery(flights.size(),
                        (int) flights.stream().filter(f -> f.receipt != null).count(),
                        (int) flights.stream().filter(f -> f.nothing).count(),
                        (int) flights.stream().filter(f -> restored.containsKey(f.key)).count()));
    }

    /** Reads a run a previous process left open, once: counts it if it has ended, and leaves it open if not. */
    private void check(Flight f, String runId) {
        String path = "/v1/runs/" + URLEncoder.encode(runId, StandardCharsets.UTF_8);
        long started = System.nanoTime();
        send(f.label, request(path).GET().build()).whenComplete((response, failure) -> {
            Map<String, Object> envelope = failure != null ? Map.of() : tryParseEnvelope(response.body());
            String status = MonidGeneric.text(envelope.get("status")).toUpperCase(Locale.ROOT);
            if (failure != null || response.statusCode() >= 400 || !ENDED.contains(status)) {
                // Still running, or unreadable now: it stays open, and the same call later resumes it.
                f.end();
                return;
            }
            unfinished.remove(f.key, runId);
            double billed = MonidGeneric.billedUsd(envelope);
            if (f.claimCount() && settle(f.key, runId, billed)) {
                boolean completed = status.equals("COMPLETED");
                MonidReceipt receipt = new MonidReceipt(f.provider, f.endpoint,
                        completed ? "COMPLETED" : status.equals("STOPPED") ? "STOPPED" : "FAILED", billed, null,
                        (System.nanoTime() - started) / 1_000_000, runId, false, clock.instant());
                f.receipt = receipt;
                emit(receipt);
                if (completed) {
                    try {
                        validateEnvelope(f.label, response.statusCode(), envelope, maxCost());
                        putCache(f.key, MonidGeneric.run(envelope, receipt));
                    } catch (RuntimeException unusable) {
                        // Paid for, but nothing to keep.
                    }
                }
            }
            f.end();
        });
    }

    /** A call made while an identical run is being stopped or reconciled: it starts once that has settled. */
    private CompletableFuture<Map<String, Object>> after(Flight active, String provider, String endpoint, Map<String, Object> input) {
        CompletableFuture<Map<String, Object>> later = new CompletableFuture<>();
        active.settled.thenRun(() -> {
            if (later.isDone()) return;
            CompletableFuture<Map<String, Object>> next = run(provider, endpoint, input);
            later.whenComplete((v, e) -> { if (later.isCancelled()) next.cancel(true); });
            next.whenComplete((v, e) -> {
                if (e == null) later.complete(v);
                else later.completeExceptionally(e instanceof CompletionException && e.getCause() != null ? e.getCause() : e);
            });
        });
        return later;
    }

    /** Checks the endpoint and price, reserves the cost, then resumes, recovers or sends the run. */
    private void prepare(Flight f, Map<String, Object> inspection) {
        String unsafe = writeRefusal(f.label, inspection);
        if (unsafe != null) {
            refused(f, null, unsafe);
            f.fail(new MonidException(0, "SIDE_EFFECTS", unsafe));
            return;
        }
        MonidPricing.Quote quote = quoteFor(inspection, f.runInput);
        f.quote = quote;
        String refusal;
        synchronized (this) {
            // A reservation is kept only for a run that may already exist at Monid; that run is resumed, not paid again.
            boolean outstanding = held.containsKey(f.key) && (unfinished.containsKey(f.key) || uncertain.containsKey(f.key));
            if (!outstanding) held.remove(f.key);
            refusal = outstanding ? null : refusal(f.label, quote);
            if (refusal == null && !outstanding) held.put(f.key, capFor(quote.usd(), f.key));
            if (refusal == null) f.cap = held.getOrDefault(f.key, quote.usd());
        }
        if (refusal != null) {
            refused(f, quote, refusal);
            f.fail(new MonidException(0, "COST_LIMIT", refusal));
            return;
        }
        f.announce();
        String pending = unfinished.get(f.key);
        if (pending != null) {
            resume(f, pending, maxPolls);
            return;
        }
        Instant lost = uncertain.remove(f.key);
        if (lost != null) {
            // The last POST failed in transit, or a previous process stopped while sending it, and it may
            // have reached Monid: find that run before paying again.
            findLostRun(f, lost).whenComplete((runId, failure) -> {
                if (failure != null) {
                    uncertain.put(f.key, lost);
                    f.fail(unwrap(failure));
                } else if (runId != null) {
                    adopt(f, runId);
                    resume(f, runId, maxPolls);
                } else {
                    cleared(f.key);
                    submit(f);
                }
            });
            return;
        }
        submit(f);
    }

    /** Polls a run Monid already holds, or stops it when every caller has left. */
    private void resume(Flight f, String runId, int pollsLeft) {
        if (f.advance(Phase.POLLING)) poll(f, runId, pollsLeft);
        else stopRun(f);
    }

    private void submit(Flight f) {
        if (!f.advance(Phase.SENDING)) {
            // Every caller left before anything was sent: nothing runs at Monid, so nothing stays reserved.
            release(f.key);
            f.end();
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", f.provider);
        payload.put("endpoint", f.endpoint);
        payload.put("input", f.runInput);
        payload.put("maxCost", f.cap);
        Instant sent = clock.instant();
        if (journal != null) {
            try {
                // Written before the request leaves, so a crash while it is in transit is looked into after a restart.
                journal.sending(new MonidJournal.Entry(f.key, f.provider, f.endpoint, f.match, f.cap, sent, null));
            } catch (MonidException unwritten) {
                release(f.key);
                f.fail(unwritten);
                return;
            }
        }
        send(f.label, post("/v1/run", payload)).whenComplete((response, failure) -> {
            if (failure != null) {
                // Keep the reservation: the run may exist. The next identical call looks for it first.
                uncertain.put(f.key, sent);
                f.fail(unwrap(failure));
                return;
            }
            handle(f, response.statusCode(), response.body(), maxPolls);
        });
    }

    /** Monid holds the run: keep its id, in memory and in the journal, so a retry resumes it rather than paying again. */
    private void adopt(Flight f, String runId) {
        String before = unfinished.put(f.key, runId);
        if (journal == null || runId.equals(before)) return;
        try {
            journal.running(new MonidJournal.Entry(f.key, f.provider, f.endpoint, f.match, f.cap, clock.instant(), runId));
        } catch (MonidException unwritten) {
            // The send line is on disk, so after a restart this run is still looked for before anything is resent.
        }
    }

    /** Nothing runs at Monid for this request any more. */
    private void cleared(String key) {
        restored.remove(key);
        if (journal == null) return;
        try {
            journal.cleared(key);
        } catch (MonidException unwritten) {
            // A restart then looks for the run once more, finds none and clears it.
        }
    }

    /**
     * The id of the run a POST lost in transit started, or null when Monid holds no such run and
     * the call can be sent again. Runs of the same endpoint created within a minute of
     * {@code sent} are candidates, and each one's input is read with {@code GET /v1/runs/:id}: only
     * a run whose input equals this call's is adopted. A run whose cost was already counted, in this
     * process or one the journal remembers, is never a candidate. When a candidate's input cannot be
     * read, or the list may not reach back far enough, the call fails with {@code RUN_UNVERIFIED}
     * naming the candidates, and nothing is sent again.
     */
    private CompletableFuture<String> findLostRun(Flight f, Instant sent) {
        return send("runs", request("/v1/runs?limit=" + LOST_RUN_PAGE).GET().build()).thenCompose(response -> {
            List<Object> items = MonidGeneric.list(checkJson("runs", response).get("items"));
            List<String> candidates = new ArrayList<>();
            Instant oldest = null;
            for (Object item : items) {
                Map<String, Object> run = MonidGeneric.map(item);
                Instant created = instant(run.get("createdAt"));
                if (created != null && (oldest == null || created.isBefore(oldest))) oldest = created;
                if (!f.provider.equals(run.get("provider")) || !f.endpoint.equals(run.get("endpoint"))) continue;
                String runId = MonidGeneric.text(run.get("runId"));
                if (runId.isEmpty() || unfinished.containsValue(runId) || countedRuns.contains(runId)) continue;
                // A run without a readable time cannot be ruled out by it.
                if (created == null || Math.abs(Duration.between(sent, created).toSeconds()) <= LOST_RUN_WINDOW_SECONDS) {
                    candidates.add(runId);
                }
            }
            boolean reachesBack = items.size() < LOST_RUN_PAGE
                    || oldest != null && oldest.isBefore(sent.minusSeconds(LOST_RUN_WINDOW_SECONDS));
            List<CompletableFuture<Boolean>> checks = candidates.stream().map(id -> sameInput(f, id)).toList();
            return CompletableFuture.allOf(checks.toArray(CompletableFuture[]::new)).thenApply(ignored -> {
                List<String> unverified = new ArrayList<>();
                for (int i = 0; i < candidates.size(); i++) {
                    Boolean same = checks.get(i).join();
                    if (same == null) unverified.add(candidates.get(i));
                    else if (same) return candidates.get(i);
                }
                if (!unverified.isEmpty()) {
                    throw new MonidException(0, "RUN_UNVERIFIED", "The last request for " + f.label
                            + " was lost in transit, and Monid run " + String.join(", ", unverified)
                            + " may be it, but its input could not be read to confirm that. Nothing was sent again,"
                            + " so it is not paid for twice. Check the run at Monid, then try again.");
                }
                if (!reachesBack) {
                    throw new MonidException(0, "RUN_UNVERIFIED", "The last request for " + f.label
                            + " was lost in transit, and Monid lists too many recent runs to tell whether it started."
                            + " Nothing was sent again, so it is not paid for twice. Try again in a minute.");
                }
                return null;
            });
        });
    }

    /** Whether run {@code runId} was started with this call's input, or null when its input cannot be read. */
    private CompletableFuture<Boolean> sameInput(Flight f, String runId) {
        HttpRequest get = request("/v1/runs/" + URLEncoder.encode(runId, StandardCharsets.UTF_8)).GET().build();
        return send("runs", get).handle((response, failure) -> {
            if (failure != null || response.statusCode() >= 400) return null;
            Map<String, Object> run = tryParseEnvelope(response.body());
            if (!(run.get("input") instanceof Map<?, ?> theirs)) return null;
            return MonidJournal.digest(comparable(MonidGeneric.map(theirs))).equals(f.match);
        });
    }

    /** An input as canonical JSON, with empty parts left out, so a stored input compares with a sent one. */
    private static String comparable(Map<String, Object> input) {
        Map<String, Object> parts = new LinkedHashMap<>();
        input.forEach((part, value) -> {
            if (value != null && !(value instanceof Map<?, ?> m && m.isEmpty())) parts.put(part, value);
        });
        return MonidJson.canonical(MonidJson.parse(MonidJson.encode(parts)));
    }

    private static Instant instant(Object value) {
        try {
            return value == null ? null : Instant.parse(MonidGeneric.text(value));
        } catch (java.time.format.DateTimeParseException unreadable) {
            return null;
        }
    }

    /**
     * Stops a run every caller left with {@code POST /v1/runs/:id/stop}, then watches it until
     * Monid says how it ended and what it cost. Its reservation is kept until then. If Monid cannot
     * be reached, or the run does not end in time, the run id is kept, so the same call later
     * resumes it instead of starting a second paid run.
     */
    private void stopRun(Flight f) {
        if (!f.claimStop()) return;
        String runId = unfinished.remove(f.key);
        if (runId == null) {
            f.end();
            return;
        }
        String path = "/v1/runs/" + URLEncoder.encode(runId, StandardCharsets.UTF_8);
        HttpRequest stop = request(path + "/stop").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        long started = System.nanoTime();
        send(f.label, stop).whenComplete((response, failure) -> {
            // 409 means the run had already finished: read how.
            if (failure != null || response.statusCode() >= 300 && response.statusCode() != 409) {
                unfinished.putIfAbsent(f.key, runId);
                f.end();
                return;
            }
            awaitStop(f, runId, path, maxPolls, started);
        });
    }

    private void awaitStop(Flight f, String runId, String path, int pollsLeft, long started) {
        send(f.label, request(path).GET().build()).whenComplete((response, failure) -> {
            Map<String, Object> envelope = failure != null ? Map.of() : tryParseEnvelope(response.body());
            String status = MonidGeneric.text(envelope.get("status")).toUpperCase(Locale.ROOT);
            if (failure != null || response.statusCode() >= 400 || !ENDED.contains(status)) {
                if (failure == null && response.statusCode() < 400 && pollsLeft > 1) {
                    Executor later = CompletableFuture.delayedExecutor(pollInterval.toMillis(), TimeUnit.MILLISECONDS);
                    later.execute(() -> awaitStop(f, runId, path, pollsLeft - 1, started));
                    return;
                }
                unfinished.putIfAbsent(f.key, runId);
                f.end();
                return;
            }
            double billed = MonidGeneric.billedUsd(envelope);
            if (f.claimCount() && settle(f.key, runId, billed)) {
                boolean completed = status.equals("COMPLETED");
                MonidReceipt receipt = new MonidReceipt(f.provider, f.endpoint, completed ? "COMPLETED" : "STOPPED", billed,
                        f.quote == null ? null : f.quote.usd(), (System.nanoTime() - started) / 1_000_000, runId, false, clock.instant());
                f.receipt = receipt;
                emit(receipt);
                if (completed) {
                    // It finished before the stop: keep what was paid for, so the same call later costs nothing.
                    try {
                        validateEnvelope(f.label, response.statusCode(), envelope, maxCost());
                        putCache(f.key, MonidGeneric.run(envelope, receipt));
                    } catch (RuntimeException unusable) {
                        // Nothing to keep.
                    }
                }
            }
            f.end();
        });
    }

    /** A cached result with a receipt of its own, marked as cached and costing nothing. */
    private Map<String, Object> fromCache(String provider, String endpoint, Map<String, Object> hit) {
        Map<String, Object> receipt = MonidGeneric.map(hit.get("receipt"));
        Double estimate = receipt.get("estimateUsd") instanceof Number n ? n.doubleValue() : null;
        var copy = new MonidReceipt(provider, endpoint, "COMPLETED", 0, estimate, 0, "", true, clock.instant());
        emit(copy);
        event(new MonidRunEvent(runIds.incrementAndGet(), provider, endpoint, MonidRunEvent.Kind.FINISHED,
                0.0, true, 0, copy, ""));
        return MonidGeneric.withReceipt(hit, copy);
    }

    private void handle(Flight f, int httpStatus, String body, int pollsLeft) {
        String label = f.label;
        try {
            Map<String, Object> envelope = tryParseEnvelope(body);
            String status = MonidGeneric.text(envelope.get("status")).toUpperCase(Locale.ROOT);
            String runId = MonidGeneric.text(envelope.get("runId"));
            if ((httpStatus == 202 || status.equals("RUNNING") || status.equals("READY")) && !runId.isEmpty()) {
                adopt(f, runId);
                resume(f, runId, pollsLeft);
                return;
            }
            String pending = unfinished.get(f.key);
            if (pending != null && !status.equals("COMPLETED") && !status.equals("FAILED")) {
                // A status check failed, not the run: keep its id and reservation so a retry resumes it.
                f.fail(new MonidException(httpStatus, httpStatus == 429 ? "RATE_LIMITED" : "RUN_PENDING",
                        "Could not read Monid run " + pending + " for " + label + ". Run the same call again to keep waiting; it will not start a second run."));
                return;
            }
            unfinished.remove(f.key);
            double billed = MonidGeneric.billedUsd(envelope);
            // A stop racing the last status check, or a run counted by an earlier process, is not counted twice.
            boolean counted = f.claimCount() && settle(f.key, runId, billed);
            Object pr = envelope.get("providerResponse");
            int providerStatus = pr instanceof Map<?, ?> m && m.get("httpStatus") instanceof Number n ? n.intValue() : 0;
            boolean ok = status.equals("COMPLETED") && providerStatus < 400 && httpStatus < 400;
            MonidReceipt receipt = new MonidReceipt(f.provider, f.endpoint, ok ? "COMPLETED" : "FAILED", billed,
                    f.quote == null ? null : f.quote.usd(), (System.nanoTime() - f.started) / 1_000_000, runId, false, clock.instant());
            if (!runId.isEmpty() && counted) {
                f.receipt = receipt;
                emit(receipt);
            }
            try {
                validateEnvelope(label, httpStatus, envelope, f.cap);
            } catch (MonidException refused) {
                // Monid refused the cap: the price may have changed, so read it again next time.
                if (refused.errorCode().equals("COST_LIMIT")) inspections.remove(f.provider + " " + f.endpoint);
                throw refused;
            }
            if (runId.isEmpty()) {
                throw new MonidException(httpStatus, "INVALID_RESPONSE", "Monid returned no run id for " + label + ".");
            }
            Map<String, Object> normalized = MonidGeneric.run(envelope, receipt);
            putCache(f.key, normalized);
            f.succeed(normalized);
        } catch (MonidException failed) {
            f.fail(failed);
        } catch (RuntimeException unexpected) {
            f.fail(new MonidException(httpStatus, "INVALID_RESPONSE",
                    "Monid returned a reply that could not be read for " + label + ".", unexpected));
        }
    }

    private void poll(Flight f, String runId, int pollsLeft) {
        if (f.over()) return;
        if (pollsLeft <= 0) {
            f.fail(new MonidException(0, "TIMEOUT",
                    "Monid run " + runId + " for " + f.label + " is still running. Run the same call again to keep waiting; it will not start a second run."));
            return;
        }
        Executor later = CompletableFuture.delayedExecutor(pollInterval.toMillis(), TimeUnit.MILLISECONDS);
        CompletableFuture.runAsync(() -> { }, later).thenCompose(ignored -> {
            if (f.over()) return CompletableFuture.completedFuture(null);
            String path = "/v1/runs/" + URLEncoder.encode(runId, StandardCharsets.UTF_8);
            return send(f.label, request(path).GET().build());
        }).whenComplete((response, failure) -> {
            // A flight every caller left is stopped by stopRun, which also reads how it ended.
            if (f.over()) return;
            if (failure != null) {
                f.fail(unwrap(failure));
            } else if (response != null) {
                handle(f, response.statusCode(), response.body(), pollsLeft - 1);
            }
        });
    }

    private enum Phase { PREPARING, SENDING, POLLING }

    /**
     * One paid run in progress for a request key. Each caller gets a future of its own; the run
     * leaves {@link #running} only once it has a result or, after every caller left, once Monid
     * has said what the stopped run cost. A flight that {@link #reconcile()} started has no callers:
     * a call for the same request waits for it to settle, then starts afresh.
     */
    private final class Flight {
        final long id = runIds.incrementAndGet();
        final String provider;
        final String endpoint;
        final String label;
        final String key;
        /** A digest of the input as Monid stores it, to recognise this request's run. */
        final String match;
        final boolean reconciling;
        final Map<String, Object> runInput;
        final long started = System.nanoTime();
        /** The run's outcome, shared by every caller. */
        final CompletableFuture<Map<String, Object>> work = new CompletableFuture<>();
        /** Completes when the flight has left {@link #running}. */
        final CompletableFuture<Void> settled = new CompletableFuture<>();
        volatile MonidPricing.Quote quote;
        /** The most this run may cost, reserved against the session budget and sent as maxCost. */
        volatile double cap;
        /** The receipt this run produced, once it has one. */
        volatile MonidReceipt receipt;
        /** For a reconciling flight: Monid held no run for the request. */
        volatile boolean nothing;
        private volatile Throwable failure;
        private int callers;
        private boolean cancelled;
        private boolean stopClaimed;
        private boolean counted;
        private boolean announced;
        private boolean closed;
        private Phase phase = Phase.PREPARING;

        Flight(String provider, String endpoint, Map<String, Object> runInput, String key, String match, boolean reconciling) {
            this.provider = provider;
            this.endpoint = endpoint;
            this.label = provider + " " + endpoint;
            this.runInput = runInput;
            this.key = key;
            this.match = match;
            this.reconciling = reconciling;
        }

        /** A future of the caller's own for this run, or null when the run is over, winding down or reconciling. */
        synchronized CompletableFuture<Map<String, Object>> join() {
            if (cancelled || reconciling || work.isDone()) return null;
            callers++;
            CompletableFuture<Map<String, Object>> mine = new CompletableFuture<>();
            work.whenComplete((value, failure) -> {
                if (failure == null) mine.complete(value);
                else mine.completeExceptionally(failure);
            });
            mine.whenComplete((value, failure) -> { if (mine.isCancelled()) leave(); });
            return mine;
        }

        /** A caller cancelled. When it was the last one, the run is not sent, or is stopped. */
        private void leave() {
            boolean stop;
            synchronized (this) {
                if (--callers > 0 || cancelled || work.isDone()) return;
                cancelled = true;
                stop = phase == Phase.POLLING;
            }
            work.cancel(false);
            // A flight still preparing or sending winds down when that step returns.
            if (stop) stopRun(this);
        }

        /** Moves on to {@code next}, unless every caller has left. */
        synchronized boolean advance(Phase next) {
            if (cancelled) return false;
            phase = next;
            return true;
        }

        /** True once, for whoever counts the run's cost. */
        synchronized boolean claimCount() {
            if (counted) return false;
            counted = true;
            return true;
        }

        /** True once, for whoever stops the run at Monid. */
        synchronized boolean claimStop() {
            if (stopClaimed) return false;
            stopClaimed = true;
            return true;
        }

        synchronized boolean over() {
            return cancelled || work.isDone();
        }

        /** The price is checked and the cost reserved: tells run listeners before anything is sent. */
        void announce() {
            synchronized (this) {
                announced = true;
            }
            MonidPricing.Quote q = quote;
            event(new MonidRunEvent(id, provider, endpoint, MonidRunEvent.Kind.PRICED,
                    q == null ? null : q.usd(), q != null && q.exact(), cap, null, ""));
        }

        void succeed(Map<String, Object> value) {
            work.complete(value);
            end();
        }

        void fail(Throwable failure) {
            this.failure = failure;
            work.completeExceptionally(failure);
            end();
        }

        void end() {
            running.remove(key, this);
            boolean tell;
            boolean stopped;
            synchronized (this) {
                tell = (announced || receipt != null) && !closed;
                closed = true;
                stopped = cancelled;
            }
            if (tell) {
                MonidPricing.Quote q = quote;
                Throwable why = failure;
                String message = why != null ? String.valueOf(why.getMessage())
                        : receipt == null && stopped ? "Stopped before it finished." : "";
                event(new MonidRunEvent(id, provider, endpoint,
                        receipt != null ? MonidRunEvent.Kind.FINISHED : MonidRunEvent.Kind.FAILED,
                        q == null ? null : q.usd(), q != null && q.exact(), cap, receipt, message));
            }
            settled.complete(null);
        }
    }

    /**
     * What {@link #reconcile()} found.
     *
     * @param checked runs a previous process left open that were looked at
     * @param settled runs that had ended at Monid and are now counted, each with a receipt
     * @param cleared requests that never became a run at Monid, so sending them again is safe
     * @param open    runs still open, because they are running or cannot be read now; the same call resumes them
     */
    public record Recovery(int checked, int settled, int cleared, int open) {}

    private MonidPricing.Quote quoteFor(Map<String, Object> inspection, Map<String, Object> runInput) {
        return MonidPricing.quote(inspection.get("rawPrice"), MonidGeneric.priced(runInput), MonidGeneric.defaults(inspection));
    }

    /** Why a run of an endpoint that may change something is refused, or {@code null} when it only reads or side effects are allowed. */
    private String writeRefusal(String label, Map<String, Object> inspection) {
        String effect = MonidGeneric.text(inspection.get("sideEffect"));
        if (allowSideEffects || effect.isEmpty()) return null;
        return "Refused " + label + ": it may send, change, buy or delete something (" + effect
                + "). This provider runs read-only endpoints unless it is built with allowSideEffects(true).";
    }

    /** Why a run at this price is refused, or {@code null} when it may go ahead. */
    private synchronized String refusal(String label, MonidPricing.Quote quote) {
        if (quote.usd() == null) {
            return "Refused " + label + ": its price is open-ended, so one call has no upper bound. Pass a limit, or pick a per-call endpoint.";
        }
        if (callCap != null && quote.usd() > callCap) {
            return "Refused " + label + ": one call could cost " + MonidPricing.money(quote.usd())
                    + ", above the per-call cap of " + MonidPricing.money(callCap) + ".";
        }
        double after = spent + held.values().stream().mapToDouble(Double::doubleValue).sum() + quote.usd();
        if (after > sessionBudget + 1e-12) {
            return "Refused " + label + ": it would take this session to " + MonidPricing.money(after)
                    + ", past its budget of " + MonidPricing.money(sessionBudget) + ".";
        }
        return null;
    }

    /**
     * What a run is reserved against the budget and sent to Monid as {@code maxCost}: the quote with
     * a quarter added for headroom, within the per-call cap and what the budget has left. Monid
     * refuses the run if its price has risen past that since the price check, so the session can
     * never pass its budget, and calls made at once each hold only what they may cost.
     */
    synchronized double capFor(double quoteUsd, String exceptKey) {
        double room = Math.max(quoteUsd, sessionBudget - committed(exceptKey));
        double headroom = Math.max(ceilMicro(quoteUsd * 1.25), ceilMicro(quoteUsd + 0.00001));
        return Math.min(Math.min(maxCost(), room), headroom);
    }

    /** USD rounded up to the micro-dollar, as Monid counts. */
    private static double ceilMicro(double usd) {
        return Math.ceil(usd * 1_000_000 - 1e-6) / 1_000_000;
    }

    private synchronized double committed(String exceptKey) {
        double total = spent;
        for (var entry : held.entrySet()) if (!entry.getKey().equals(exceptKey)) total += entry.getValue();
        return total;
    }

    /**
     * Counts what a run cost and frees its reservation, then records both in the journal. False when
     * the run was already counted, here or by an earlier process: it is not counted again.
     */
    private boolean settle(String key, String runId, double billed) {
        boolean counted;
        synchronized (this) {
            held.remove(key);
            counted = runId.isEmpty() || countedRuns.add(runId);
            if (counted) spent += billed;
        }
        restored.remove(key);
        if (journal != null) {
            try {
                if (runId.isEmpty()) journal.cleared(key);
                else journal.settled(key, runId, billed);
            } catch (MonidException unwritten) {
                // The run is resolved here. A restart may read it again, and then finds it ended.
            }
        }
        return counted;
    }

    /** Counts what a free preset run cost: presets hold no reservation and are not journaled. */
    private synchronized void count(double billed) {
        spent += billed;
    }

    private synchronized void release(String key) {
        held.remove(key);
    }

    private void refused(Flight f, MonidPricing.Quote quote, String why) {
        event(new MonidRunEvent(f.id, f.provider, f.endpoint, MonidRunEvent.Kind.REFUSED,
                quote == null ? null : quote.usd(), quote != null && quote.exact(), 0, null, why));
    }

    private void emit(MonidReceipt receipt) {
        receipts.add(receipt);
        if (listeners.isEmpty()) return;
        receiptExecutor.execute(() -> listeners.forEach(l -> l.accept(receipt)));
    }

    private void event(MonidRunEvent e) {
        if (runListeners.isEmpty()) return;
        receiptExecutor.execute(() -> runListeners.forEach(l -> l.accept(e)));
    }

    private static void onFxThread(Runnable task) {
        try {
            Platform.runLater(task);
        } catch (IllegalStateException toolkitNotRunning) {
            task.run();
        }
    }

    /** Accepts the body itself, or a map that already holds {@code body}, {@code queryParams} or {@code pathParams}. */
    private static Map<String, Object> shapeInput(Map<String, Object> input) {
        Map<String, Object> safe = input != null ? input : Map.of();
        Set<String> parts = Set.of("body", "queryParams", "pathParams");
        if (!safe.isEmpty() && parts.containsAll(safe.keySet()) && safe.values().stream().allMatch(v -> v instanceof Map<?, ?>)) {
            Map<String, Object> shaped = new LinkedHashMap<>();
            safe.forEach((part, value) -> shaped.put(part, integral(MonidGeneric.map(value))));
            return shaped;
        }
        Map<String, Object> shaped = new LinkedHashMap<>();
        shaped.put("body", integral(safe));
        return shaped;
    }

    /** OpenUI numbers arrive as doubles; whole numbers are sent as JSON integers, as schemas expect. */
    private static Map<String, Object> integral(Map<String, Object> body) {
        Map<String, Object> out = new LinkedHashMap<>();
        body.forEach((k, v) -> out.put(k, v instanceof Double d && d == Math.rint(d) && Math.abs(d) < 1e15 ? (Object) d.longValue() : v));
        return out;
    }

    /** A previous run can tell us the row keys even when the new question needs different input. */
    Set<String> cachedColumns(String provider, String endpoint) {
        Instant now = clock.instant();
        for (CacheEntry entry : cache.values()) {
            var result = entry.value();
            if (!entry.isValid(now) || !provider.equals(result.get("provider")) || !endpoint.equals(result.get("endpoint"))) continue;
            var rows = MonidGeneric.list(result.get("rows"));
            if (!rows.isEmpty()) return MonidGeneric.map(rows.get(0)).keySet();
        }
        return Set.of();
    }

    private Map<String, Object> cached(String key) {
        if (cacheTtl.isZero() || cacheTtl.isNegative()) return null;
        CacheEntry hit = cache.get(key);
        if (hit == null) return null;
        if (hit.isValid(clock.instant())) return hit.value();
        cache.remove(key, hit);
        return null;
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(apiBase + path))
                .timeout(timeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Accept", "application/json");
    }

    private HttpRequest post(String path, Map<String, Object> body) {
        return request(path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(MonidJson.encode(body), StandardCharsets.UTF_8))
                .build();
    }

    private CompletableFuture<HttpResponse<String>> send(String label, HttpRequest request) {
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, failure) -> {
                    if (failure == null) return response;
                    Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
                    if (cause instanceof HttpTimeoutException) {
                        throw new MonidException(0, "TIMEOUT",
                                "Monid request timed out after " + timeout.toSeconds() + "s for " + label + ".", cause);
                    }
                    if (cause instanceof MonidException me) throw me;
                    throw new MonidException(0, "TRANSPORT_ERROR",
                            "Could not reach Monid for " + label + ": "
                                    + sanitizeMessage(cause != null ? cause.getMessage() : "network error"), cause);
                });
    }

    /** The parsed reply of discover, inspect or wallet, or the error its status stands for. */
    private Map<String, Object> checkJson(String label, HttpResponse<String> response) {
        int status = response.statusCode();
        Map<String, Object> reply = tryParseEnvelope(response.body());
        if (status >= 400) {
            String detail = sanitizeMessage(MonidGeneric.text(reply.get("message")));
            String suffix = detail.isBlank() || detail.equals("unexpected error") ? "" : ": " + detail;
            throw switch (status) {
                case 401, 403 -> new MonidException(status, "UNAUTHORIZED",
                        "Monid rejected the API key (HTTP " + status + "). Check MONID_API_KEY.");
                case 402 -> new MonidException(status, "COST_LIMIT", "Monid refused " + label + " for lack of balance.");
                case 404 -> new MonidException(status, "NOT_FOUND", "Monid found nothing for " + label + suffix + ".");
                case 429 -> new MonidException(status, "RATE_LIMITED",
                        "Monid rate limit reached for " + label + " (HTTP 429). Wait a moment and try again.");
                default -> new MonidException(status, "UPSTREAM_ERROR", "Monid call failed for " + label + " (HTTP " + status + ")" + suffix + ".");
            };
        }
        if (reply.isEmpty()) throw new MonidException(status, "INVALID_RESPONSE", "Monid returned invalid JSON for " + label + ".");
        return reply;
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        return cause instanceof MonidException ? cause
                : new MonidException(0, "TRANSPORT_ERROR", "Monid call failed: " + cause.getClass().getSimpleName(), cause);
    }

    private CompletableFuture<?> callPreset(String tool, Map<String, Object> safeArgs) {
        String endpoint = TOOLS.get(tool);
        Map<String, Object> inputBody = buildInputBody(tool, safeArgs);

        String cacheKey = tool + ":" + MonidJson.canonical(inputBody);
        Map<String, Object> hit = cached(cacheKey);
        if (hit != null) return CompletableFuture.completedFuture(hit);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", PROVIDER_SFT);
        payload.put("endpoint", endpoint);
        payload.put("input", Map.of("body", inputBody));
        // Presets are free, but they still go through the session budget and leave a receipt.
        double cap = Math.min(maxCost(), Math.max(0, sessionBudget - committed(cacheKey)));
        payload.put("maxCost", cap);
        long started = System.nanoTime();

        return send(tool, post("/v1/run", payload)).thenApply(response -> {
            Map<String, Object> envelope = tryParseEnvelope(response.body());
            double billed = MonidGeneric.billedUsd(envelope);
            String runId = MonidGeneric.text(envelope.get("runId"));
            count(billed);
            if (!runId.isEmpty()) {
                boolean ok = response.statusCode() < 400 && MonidGeneric.text(envelope.get("status")).equalsIgnoreCase("COMPLETED");
                emit(new MonidReceipt(PROVIDER_SFT, endpoint, ok ? "COMPLETED" : "FAILED", billed, 0.0,
                        (System.nanoTime() - started) / 1_000_000, runId, false, clock.instant()));
            }
            validateEnvelope(tool, response.statusCode(), envelope, cap);
            Map<String, Object> normalized = MonidNormalizer.normalize(tool, envelope.get("output"), inputBody);
            putCache(cacheKey, normalized);
            return normalized;
        });
    }

    private void putCache(String cacheKey, Map<String, Object> value) {
        if (cacheTtl.isZero() || cacheTtl.isNegative() || maxCacheEntries <= 0) return;
        Instant now = clock.instant();
        if (cache.size() >= maxCacheEntries) {
            cache.entrySet().removeIf(e -> !e.getValue().isValid(now));
            if (cache.size() >= maxCacheEntries) {
                String oldestKey = null;
                Instant oldestExpiry = null;
                for (var entry : cache.entrySet()) {
                    if (oldestExpiry == null || entry.getValue().expiresAt().isBefore(oldestExpiry)) {
                        oldestExpiry = entry.getValue().expiresAt();
                        oldestKey = entry.getKey();
                    }
                }
                if (oldestKey != null) cache.remove(oldestKey);
            }
        }
        cache.put(cacheKey, new CacheEntry(value, now.plus(cacheTtl)));
    }

    private static Map<String, Object> buildInputBody(String tool, Map<String, Object> args) {
        Map<String, Object> body = new LinkedHashMap<>();
        // Arguments are checked in the order they are put, so the first bad one is reported.
        switch (tool) {
            case "reddit_top" -> {
                body.put("subreddit", cleanSubreddit(requireString(tool, args, "subreddit")));
                String sort = optionalEnum(tool, args, "sort", "top", VALID_SORTS);
                body.put("sort", sort);
                body.put("limit", optionalInt(tool, args, "limit", 8, 1, 25));
                String window = optionalEnum(tool, args, "postedWithin", null, VALID_WINDOWS);
                if (window != null && "top".equals(sort)) body.put("postedWithin", window);
            }
            case "reddit_post" -> body.put("post", requireString(tool, args, "url", "post", "id"));
            case "reddit_comments" -> {
                body.put("post", requireString(tool, args, "url", "post", "id"));
                body.put("limit", optionalInt(tool, args, "limit", 10, 1, 25));
            }
            case "reddit_search" -> {
                body.put("query", requireString(tool, args, "query"));
                body.put("limit", optionalInt(tool, args, "limit", 8, 1, 10));
                String window = optionalEnum(tool, args, "postedWithin", null, VALID_WINDOWS);
                if (window != null) body.put("postedWithin", window);
            }
            case "youtube_search" -> {
                body.put("query", requireString(tool, args, "query"));
                body.put("limit", optionalInt(tool, args, "limit", 8, 1, 10));
            }
            case "youtube_video" -> body.put("video", requireString(tool, args, "id", "video", "url"));
            default -> throw new MonidException(0, "UNKNOWN_TOOL", "Unknown Monid tool: " + tool);
        }
        return body;
    }

    private static String cleanSubreddit(String raw) {
        String s = raw.strip();
        if (s.startsWith("/r/")) s = s.substring(3);
        else if (s.startsWith("r/")) s = s.substring(2);
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.length() < 2) {
            throw new MonidException(0, "INVALID_ARGS", "reddit_top requires a valid subreddit name.");
        }
        return s;
    }

    /** The first non-blank argument among {@code keys}, which are aliases for one parameter. */
    private static String requireString(String tool, Map<String, Object> args, String... keys) {
        for (String key : keys) {
            Object val = args.get(key);
            if (val != null && !String.valueOf(val).isBlank()) {
                return String.valueOf(val).strip();
            }
        }
        throw new MonidException(0, "INVALID_ARGS",
                tool + " requires a non-empty '" + keys[0] + "' argument.");
    }

    private static String optionalEnum(
            String tool, Map<String, Object> args, String key, String defaultValue, Set<String> allowed
    ) {
        Object val = args.get(key);
        if (val == null || String.valueOf(val).isBlank()) return defaultValue;
        String normalized = String.valueOf(val).strip().toLowerCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new MonidException(0, "INVALID_ARGS",
                    tool + " received unsupported '" + key + "' value: " + normalized);
        }
        return normalized;
    }

    private static int optionalInt(String tool, Map<String, Object> args, String key, int defaultValue, int min, int max) {
        Object val = args.get(key);
        if (val == null) return defaultValue;
        int parsed;
        if (val instanceof Number n) {
            parsed = (int) Math.round(n.doubleValue());
        } else {
            try {
                parsed = Integer.parseInt(String.valueOf(val).strip());
            } catch (NumberFormatException ex) {
                throw new MonidException(0, "INVALID_ARGS",
                        tool + " requires an integer '" + key + "' argument.");
            }
        }
        return Math.max(min, Math.min(max, parsed));
    }

    private static Map<String, Object> parseEnvelope(String tool, int httpStatus, String json) {
        try {
            return MonidJson.parseObject(json);
        } catch (Exception ex) {
            throw new MonidException(httpStatus, "INVALID_RESPONSE",
                    "Monid returned invalid JSON for " + tool + ".", ex);
        }
    }

    private static Map<String, Object> tryParseEnvelope(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return MonidJson.parseObject(json);
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    private static void validateEnvelope(String tool, int httpStatus, Map<String, Object> envelope, double maxCost) {
        int providerStatus = 0;
        Object pr = envelope.get("providerResponse");
        if (pr instanceof Map<?, ?> prMap && prMap.get("httpStatus") instanceof Number n) {
            providerStatus = n.intValue();
        }
        String status = envelope.get("status") instanceof String s ? s : "";
        String errorCode = envelope.get("errorCode") instanceof String s ? s : "";

        if (httpStatus == 429 || providerStatus == 429) {
            throw new MonidException(429, "RATE_LIMITED",
                    "Monid rate limit reached for " + tool + " (HTTP 429). Wait a moment and try again.");
        }
        if (httpStatus == 401 || httpStatus == 403) {
            throw new MonidException(httpStatus, "UNAUTHORIZED",
                    "Monid rejected the API key (HTTP " + httpStatus + "). Check MONID_API_KEY.");
        }
        if (httpStatus == 402 || "BLOCKED".equalsIgnoreCase(status) || "MAX_COST_EXCEEDED".equalsIgnoreCase(errorCode)) {
            throw new MonidException(httpStatus == 402 ? 402 : 400, "COST_LIMIT",
                    "Monid blocked " + tool + ": its price is above the " + MonidPricing.money(maxCost) + " sent as maxCost, or the wallet balance is too low.");
        }
        if (httpStatus == 404 || providerStatus == 404) {
            throw new MonidException(404, "NOT_FOUND",
                    "No public data found via Monid for " + tool + " (HTTP 404).");
        }
        if (httpStatus >= 400 || providerStatus >= 400) {
            int code = providerStatus >= 400 ? providerStatus : httpStatus;
            throw new MonidException(code, "UPSTREAM_ERROR",
                    "Monid call failed for " + tool + " (HTTP " + code + ").");
        }
        if (!"COMPLETED".equalsIgnoreCase(status) || !envelope.containsKey("output") || envelope.get("output") == null) {
            throw new MonidException(httpStatus, "INVALID_RESPONSE",
                    "Monid did not return a completed output for " + tool
                            + (status.isEmpty() ? "." : " (status: " + status + ")."));
        }
    }

    private String sanitizeMessage(String raw) {
        if (raw == null || raw.isBlank()) return "unexpected error";
        return raw.replace(apiKey, "[REDACTED]");
    }

    @Override
    public String toString() {
        return "MonidToolProvider{endpoint=" + apiBase + ", maxCost=" + (callCap == null ? "none" : callCap) + ", sessionBudget=" + sessionBudget
                + ", timeout=" + timeout + "}";
    }

    /** Fluent builder for {@link MonidToolProvider}. */
    public static final class Builder {
        private final String apiKey;
        private String baseUrl = DEFAULT_BASE_URL;
        private Double maxCost;
        private double sessionBudget = DEFAULT_SESSION_BUDGET;
        private Duration timeout = DEFAULT_TIMEOUT;
        private Duration cacheTtl = DEFAULT_CACHE_TTL;
        private Duration pollInterval = DEFAULT_POLL_INTERVAL;
        private Duration runTimeout = DEFAULT_RUN_TIMEOUT;
        private int maxCacheEntries = DEFAULT_MAX_CACHE_ENTRIES;
        private HttpClient httpClient;
        private Clock clock = Clock.systemUTC();
        private Executor receiptExecutor;
        private boolean allowSideEffects;
        private Path journalDir;

        private Builder(String apiKey) {
            if (apiKey == null || apiKey.isBlank()) {
                throw new IllegalArgumentException("Monid API key must not be blank");
            }
            this.apiKey = apiKey.trim();
        }

        public Builder baseUrl(String baseUrl) {
            Objects.requireNonNull(baseUrl, "baseUrl");
            if (baseUrl.isBlank()) throw new IllegalArgumentException("baseUrl must not be blank");
            this.baseUrl = baseUrl.trim();
            return this;
        }

        /**
         * A per-call cap: the most one call may cost, in USD, checked against the price before the
         * run is sent. There is none by default, so a call may use what the session budget has left.
         */
        public Builder maxCost(double maxCost) {
            if (!Double.isFinite(maxCost) || maxCost < 0) {
                throw new IllegalArgumentException("maxCost must be finite and non-negative");
            }
            this.maxCost = maxCost;
            return this;
        }

        /** The most all runs together may cost over this provider's life, in USD. */
        public Builder sessionBudget(double sessionBudget) {
            if (!Double.isFinite(sessionBudget) || sessionBudget < 0) {
                throw new IllegalArgumentException("sessionBudget must be finite and non-negative");
            }
            this.sessionBudget = sessionBudget;
            return this;
        }

        public Builder timeout(Duration timeout) {
            Objects.requireNonNull(timeout, "timeout");
            if (timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("timeout must be positive");
            }
            this.timeout = timeout;
            return this;
        }

        /** How often to ask about a run Monid answered with {@code 202}. */
        public Builder pollInterval(Duration pollInterval) {
            Objects.requireNonNull(pollInterval, "pollInterval");
            if (pollInterval.isNegative() || pollInterval.isZero()) {
                throw new IllegalArgumentException("pollInterval must be positive");
            }
            this.pollInterval = pollInterval;
            return this;
        }

        /** How long to keep polling one run before failing with {@code TIMEOUT}. The run id is kept. */
        public Builder runTimeout(Duration runTimeout) {
            Objects.requireNonNull(runTimeout, "runTimeout");
            if (runTimeout.isNegative() || runTimeout.isZero()) {
                throw new IllegalArgumentException("runTimeout must be positive");
            }
            this.runTimeout = runTimeout;
            return this;
        }

        public Builder cacheTtl(Duration cacheTtl) {
            Objects.requireNonNull(cacheTtl, "cacheTtl");
            if (cacheTtl.isNegative()) {
                throw new IllegalArgumentException("cacheTtl must not be negative");
            }
            this.cacheTtl = cacheTtl;
            return this;
        }

        public Builder maxCacheEntries(int maxCacheEntries) {
            if (maxCacheEntries < 0) {
                throw new IllegalArgumentException("maxCacheEntries must not be negative");
            }
            this.maxCacheEntries = maxCacheEntries;
            return this;
        }

        public Builder httpClient(HttpClient httpClient) {
            this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
            return this;
        }

        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        /** Where receipt listeners run. By default the JavaFX application thread, or the caller's thread without a toolkit. */
        public Builder receiptExecutor(Executor receiptExecutor) {
            this.receiptExecutor = Objects.requireNonNull(receiptExecutor, "receiptExecutor");
            return this;
        }

        /**
         * Whether runs may reach endpoints that send, write, buy or delete, such as a mail or a
         * payment endpoint. False by default: such runs are refused with {@code SIDE_EFFECTS}
         * and discover leaves those endpoints out.
         */
        public Builder allowSideEffects(boolean allowSideEffects) {
            this.allowSideEffects = allowSideEffects;
            return this;
        }

        /**
         * Keeps a journal of runs in progress in {@code dir}, as {@value MonidJournal#FILE}, so that
         * after a restart a run that may have started is found at Monid before anything is sent
         * again, and a run already counted is not counted twice. Off by default. The directory is
         * created when needed. The journal holds digests of inputs, never the inputs or the key.
         */
        public Builder journal(Path dir) {
            this.journalDir = Objects.requireNonNull(dir, "dir");
            return this;
        }

        public MonidToolProvider build() {
            return new MonidToolProvider(this);
        }
    }
}
