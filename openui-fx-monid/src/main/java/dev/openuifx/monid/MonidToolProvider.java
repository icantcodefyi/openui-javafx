package dev.openuifx.monid;

import dev.openuifx.api.ToolProvider;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link ToolProvider} backed by the <a href="https://monid.ai">Monid</a> tool gateway
 * ({@code POST /v1/run}).
 *
 * <p>Maps a curated set of OpenUI Lang tool names onto Monid's free {@code sft} endpoints,
 * normalizes provider payloads into flat table- and chart-friendly maps, caches successful
 * responses in memory, enforces a per-call {@code maxCost} cap and request timeout, and maps
 * HTTP/provider failures (including {@code 429} rate limits) to clear {@link MonidException}s.
 *
 * <p>API keys are supplied via {@code MONID_API_KEY} ({@link #fromEnv()}) or constructor
 * arguments and are never logged or included in string representations or error messages.
 */
public final class MonidToolProvider implements ToolProvider {
    public static final String ENV_API_KEY = "MONID_API_KEY";
    public static final String DEFAULT_BASE_URL = "https://api.monid.ai";
    public static final double DEFAULT_MAX_COST = 0.002;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(45);
    public static final Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(15);
    public static final int DEFAULT_MAX_CACHE_ENTRIES = 128;

    private static final String PROVIDER_SFT = "sft";
    private static final Set<String> VALID_SORTS = Set.of("hot", "new", "top");
    private static final Set<String> VALID_WINDOWS = Set.of(
            "yesterday", "this-week", "this-month", "this-year", "all-time");

    private record ToolSpec(String name, String provider, String endpoint) {}

    private static final Map<String, ToolSpec> TOOLS;
    static {
        Map<String, ToolSpec> map = new LinkedHashMap<>();
        map.put("reddit_top", new ToolSpec("reddit_top", PROVIDER_SFT, "/free/reddit/subreddit-posts"));
        map.put("reddit_post", new ToolSpec("reddit_post", PROVIDER_SFT, "/free/reddit/post"));
        map.put("reddit_comments", new ToolSpec("reddit_comments", PROVIDER_SFT, "/free/reddit/comments"));
        map.put("reddit_search", new ToolSpec("reddit_search", PROVIDER_SFT, "/free/reddit/search"));
        map.put("youtube_search", new ToolSpec("youtube_search", PROVIDER_SFT, "/free/youtube/search"));
        map.put("youtube_video", new ToolSpec("youtube_video", PROVIDER_SFT, "/free/youtube/video"));
        TOOLS = Collections.unmodifiableMap(map);
    }

    private record CacheEntry(Map<String, Object> value, Instant expiresAt) {
        boolean isValid(Instant now) { return now.isBefore(expiresAt); }
    }

    private final String apiKey;
    private final URI runUri;
    private final double maxCost;
    private final Duration timeout;
    private final Duration cacheTtl;
    private final int maxCacheEntries;
    private final HttpClient http;
    private final Clock clock;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();

    /** Create a provider with the given Monid API key and default settings. */
    public MonidToolProvider(String apiKey) {
        this(builder(apiKey));
    }

    private MonidToolProvider(Builder b) {
        this.apiKey = b.apiKey;
        String base = b.baseUrl.endsWith("/") ? b.baseUrl.substring(0, b.baseUrl.length() - 1) : b.baseUrl;
        this.runUri = URI.create(base.endsWith("/v1/run") ? base : base + "/v1/run");
        this.maxCost = b.maxCost;
        this.timeout = b.timeout;
        this.cacheTtl = b.cacheTtl;
        this.maxCacheEntries = b.maxCacheEntries;
        this.clock = b.clock;
        this.http = b.httpClient != null
                ? b.httpClient
                : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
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

    /** Ordered, unmodifiable set of curated OpenUI tool names handled by this provider. */
    public static Set<String> supportedTools() {
        return TOOLS.keySet();
    }

    /** The curated tool names, listed in the {@code tool-not-found} hint. Same as {@link #supportedTools()}. */
    @Override
    public Set<String> toolNames() {
        return TOOLS.keySet();
    }

    /**
     * System-prompt addendum describing the curated Monid tools so an LLM emits
     * {@code Query(...)} statements bound to native tables and charts.
     */
    public static String systemPromptSnippet() {
        return """

                ## Live Data Tools (Monid)
                You have live read-only data tools available via OpenUI Lang `Query(toolName, args, defaultValue)`.
                Always pass a default object with `rows: []` (or empty fields for single-item tools) so the UI renders immediately while live data loads, then updates in place.
                Available tools:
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
        validateEnvelope(tool, 200, envelope, DEFAULT_MAX_COST);
        return MonidNormalizer.normalize(tool, envelope.get("output"), requestBody);
    }

    /** Clear all cached responses. */
    public void clearCache() {
        cache.clear();
    }

    /** Number of currently stored cache entries (including entries awaiting expiry eviction). */
    public int cacheSize() {
        return cache.size();
    }

    @Override
    public CompletableFuture<?> call(String tool, Map<String, Object> args) {
        ToolSpec spec = TOOLS.get(tool);
        if (spec == null) return null;

        Map<String, Object> safeArgs = args != null ? args : Map.of();
        Map<String, Object> inputBody;
        try {
            inputBody = buildInputBody(tool, safeArgs);
        } catch (MonidException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }

        String cacheKey = tool + ":" + MonidJson.encode(inputBody);
        if (!cacheTtl.isZero() && !cacheTtl.isNegative()) {
            Instant now = clock.instant();
            CacheEntry hit = cache.get(cacheKey);
            if (hit != null && hit.isValid(now)) {
                return CompletableFuture.completedFuture(hit.value());
            }
            if (hit != null) {
                cache.remove(cacheKey, hit);
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", spec.provider());
        payload.put("endpoint", spec.endpoint());
        payload.put("input", Map.of("body", inputBody));
        payload.put("maxCost", maxCost);

        String requestJson = MonidJson.encode(payload);
        HttpRequest request = HttpRequest.newBuilder(runUri)
                .timeout(timeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, failure) -> {
                    if (failure != null) {
                        Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
                        if (cause instanceof HttpTimeoutException) {
                            throw new MonidException(0, "TIMEOUT",
                                    "Monid request timed out after " + timeout.toSeconds() + "s for " + tool + ".", cause);
                        }
                        if (cause instanceof MonidException me) throw me;
                        throw new MonidException(0, "TRANSPORT_ERROR",
                                "Could not reach Monid for " + tool + ": "
                                        + sanitizeMessage(cause != null ? cause.getMessage() : "network error"), cause);
                    }
                    int httpStatus = response.statusCode();
                    String body = response.body();
                    Map<String, Object> envelope = tryParseEnvelope(body);
                    validateEnvelope(tool, httpStatus, envelope, maxCost);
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
        switch (tool) {
            case "reddit_top" -> {
                String subreddit = cleanSubreddit(requireString(tool, args, "subreddit"));
                String sort = optionalEnum(tool, args, "sort", "top", VALID_SORTS);
                int limit = optionalInt(tool, args, "limit", 8, 1, 25);
                String window = optionalEnum(tool, args, "postedWithin", null, VALID_WINDOWS);
                body.put("subreddit", subreddit);
                body.put("sort", sort);
                body.put("limit", limit);
                if (window != null && "top".equals(sort)) {
                    body.put("postedWithin", window);
                }
            }
            case "reddit_post" -> {
                String post = requireAnyString(tool, args, "url", "post", "id");
                body.put("post", post);
            }
            case "reddit_comments" -> {
                String post = requireAnyString(tool, args, "url", "post", "id");
                int limit = optionalInt(tool, args, "limit", 10, 1, 25);
                body.put("post", post);
                body.put("limit", limit);
            }
            case "reddit_search" -> {
                String query = requireString(tool, args, "query");
                int limit = optionalInt(tool, args, "limit", 8, 1, 10);
                String window = optionalEnum(tool, args, "postedWithin", null, VALID_WINDOWS);
                body.put("query", query);
                body.put("limit", limit);
                if (window != null) body.put("postedWithin", window);
            }
            case "youtube_search" -> {
                String query = requireString(tool, args, "query");
                int limit = optionalInt(tool, args, "limit", 8, 1, 10);
                body.put("query", query);
                body.put("limit", limit);
            }
            case "youtube_video" -> {
                String video = requireAnyString(tool, args, "id", "video", "url");
                body.put("video", video);
            }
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

    private static String requireString(String tool, Map<String, Object> args, String key) {
        Object val = args.get(key);
        if (val == null || String.valueOf(val).isBlank()) {
            throw new MonidException(0, "INVALID_ARGS", tool + " requires a non-empty '" + key + "' argument.");
        }
        return String.valueOf(val).strip();
    }

    private static String requireAnyString(String tool, Map<String, Object> args, String... keys) {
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
                    "Monid blocked " + tool + " due to per-call maxCost ($" + maxCost + ") or workspace balance.");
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
        return "MonidToolProvider{endpoint=" + runUri + ", maxCost=" + maxCost + ", timeout=" + timeout + "}";
    }

    /** Fluent builder for {@link MonidToolProvider}. */
    public static final class Builder {
        private final String apiKey;
        private String baseUrl = DEFAULT_BASE_URL;
        private double maxCost = DEFAULT_MAX_COST;
        private Duration timeout = DEFAULT_TIMEOUT;
        private Duration cacheTtl = DEFAULT_CACHE_TTL;
        private int maxCacheEntries = DEFAULT_MAX_CACHE_ENTRIES;
        private HttpClient httpClient;
        private Clock clock = Clock.systemUTC();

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

        public Builder maxCost(double maxCost) {
            if (!Double.isFinite(maxCost) || maxCost < 0) {
                throw new IllegalArgumentException("maxCost must be finite and non-negative");
            }
            this.maxCost = maxCost;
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

        public MonidToolProvider build() {
            return new MonidToolProvider(this);
        }
    }
}
