package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MonidToolProviderTest {

    private static final String REDDIT_TOP_RESPONSE = """
            {
              "provider": "sft",
              "endpoint": "/free/reddit/subreddit-posts",
              "status": "COMPLETED",
              "providerResponse": { "httpStatus": 200 },
              "output": {
                "subreddit": "java",
                "posts": [
                  {
                    "id": "abc123",
                    "url": "https://www.reddit.com/r/java/comments/abc123/virtual_threads/",
                    "author": { "handle": "duke", "displayName": null },
                    "title": "Virtual Threads in Production: Lessons from 100k Connections",
                    "subreddit": "java",
                    "text": "Here is our\\n\\nwriteup.",
                    "likes": 412,
                    "comments": 73,
                    "postedAt": "2026-12-01T14:22:00.000Z",
                    "thumbnailUrl": null
                  },
                  {
                    "id": "def456",
                    "url": "https://www.reddit.com/r/java/comments/def456/virtual_threads_2/",
                    "author": { "handle": null, "displayName": "JVM Engineer" },
                    "title": "Virtual Threads in Production: Benchmarks",
                    "subreddit": "java",
                    "text": null,
                    "likes": null,
                    "comments": 19,
                    "postedAt": "2026-12-02T09:00:00.000Z",
                    "thumbnailUrl": null
                  }
                ]
              }
            }
            """;

    private static final String YOUTUBE_SEARCH_RESPONSE = """
            {
              "provider": "sft",
              "endpoint": "/free/youtube/search",
              "status": "COMPLETED",
              "providerResponse": { "httpStatus": 200 },
              "output": {
                "query": "javafx",
                "videos": [
                  {
                    "id": "vid12345678",
                    "url": "https://www.youtube.com/watch?v=vid12345678",
                    "author": { "handle": "ByteMonk", "displayName": "ByteMonk" },
                    "title": "JavaFX Native Rendering Deep Dive",
                    "channel": { "id": "UC123", "name": "ByteMonk" },
                    "text": "Overview of JavaFX scene graph.",
                    "likes": 3004,
                    "comments": 82,
                    "views": 92028,
                    "durationSeconds": 482,
                    "postedAt": "2025-05-31T10:00:01.000Z",
                    "thumbnailUrl": "https://i.ytimg.com/vi/vid12345678/hq720.jpg"
                  }
                ]
              }
            }
            """;

    private static final String REDDIT_POST_RESPONSE = """
            {
              "provider": "sft",
              "endpoint": "/free/reddit/post",
              "status": "COMPLETED",
              "providerResponse": { "httpStatus": 200 },
              "output": {
                "id": "1xyvfyr",
                "url": "https://www.reddit.com/r/java/comments/1xyvfyr/post/",
                "author": { "handle": "philipwhiuk", "displayName": null },
                "title": "Java Security Advisory",
                "subreddit": "java",
                "text": "Details inside.",
                "likes": 277,
                "upvoteRatio": 0.98257,
                "comments": 89,
                "postedAt": "2026-11-17T20:34:05.261Z",
                "thumbnailUrl": null
              }
            }
            """;

    private static final String REDDIT_COMMENTS_RESPONSE = """
            {
              "provider": "sft",
              "endpoint": "/free/reddit/comments",
              "status": "COMPLETED",
              "providerResponse": { "httpStatus": 200 },
              "output": {
                "comments": [
                  {
                    "id": "c1",
                    "author": { "handle": "alice", "displayName": null },
                    "text": "Great writeup.",
                    "likes": 45,
                    "replies": 3,
                    "depth": 0,
                    "postedAt": "2026-11-17T21:00:00.000Z"
                  }
                ]
              }
            }
            """;

    private static final String YOUTUBE_VIDEO_RESPONSE = """
            {
              "provider": "sft",
              "endpoint": "/free/youtube/video",
              "status": "COMPLETED",
              "providerResponse": { "httpStatus": 200 },
              "output": {
                "id": "0NtIcbSsjBc",
                "url": "https://www.youtube.com/watch?v=0NtIcbSsjBc",
                "author": { "handle": "ByteMonk", "displayName": "ByteMonk" },
                "title": "Java Threads vs Virtual Threads",
                "channel": { "id": "UC1", "name": "ByteMonk" },
                "text": "Comparing threads.",
                "likes": 3004,
                "comments": 82,
                "views": 92025,
                "durationSeconds": 3665,
                "postedAt": "2025-05-31T10:00:01.000Z",
                "thumbnailUrl": "https://i.ytimg.com/vi/0NtIcbSsjBc/maxresdefault.jpg"
              }
            }
            """;

    @Test
    void presetsLeaveAReceiptAndStayWithinTheSessionBudget() {
        String reply = REDDIT_TOP_RESPONSE.replaceFirst("\\{", "{ \"runId\": \"RUNP\",");
        var fake = new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 200, reply));
        var provider = MonidToolProvider.builder("k").maxCost(0.002).sessionBudget(0.001)
                .receiptExecutor(Runnable::run).httpClient(fake).build();
        provider.call("reddit_top", Map.of("subreddit", "java")).join();

        assertEquals(0.001, ((Number) MonidJson.parseObject(fake.bodies.get(0)).get("maxCost")).doubleValue(), 1e-12);
        assertEquals(1, provider.receipts().size());
        MonidReceipt receipt = provider.receipts().get(0);
        assertEquals("RUNP", receipt.runId());
        assertEquals("/free/reddit/subreddit-posts", receipt.endpoint());
        assertEquals("COMPLETED", receipt.status());
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsExpectedRequestShapeAuthHeaderAndNormalizesRedditTop() {
        var fake = new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 200, REDDIT_TOP_RESPONSE));
        var provider = MonidToolProvider.builder("secret-monid-token-xyz")
                .baseUrl("https://api.monid.ai")
                .maxCost(0.0015)
                .timeout(Duration.ofSeconds(12))
                .httpClient(fake)
                .build();

        Map<String, Object> result = (Map<String, Object>) provider.call("reddit_top",
                Map.of("subreddit", "r/java", "limit", 5, "postedWithin", "this-month")).join();

        assertEquals(1, fake.requests.size());
        HttpRequest req = fake.requests.get(0);
        assertEquals("POST", req.method());
        assertEquals(URI.create("https://api.monid.ai/v1/run"), req.uri());
        assertEquals("Bearer secret-monid-token-xyz", req.headers().firstValue("Authorization").orElseThrow());
        assertEquals("application/json", req.headers().firstValue("Content-Type").orElseThrow());
        assertEquals(Optional.of(Duration.ofSeconds(12)), req.timeout());

        Map<String, Object> sent = MonidJson.parseObject(fake.bodies.get(0));
        assertEquals("sft", sent.get("provider"));
        assertEquals("/free/reddit/subreddit-posts", sent.get("endpoint"));
        assertEquals(0.0015, ((Number) sent.get("maxCost")).doubleValue(), 1e-9);
        Map<String, Object> input = (Map<String, Object>) sent.get("input");
        Map<String, Object> inputBody = (Map<String, Object>) input.get("body");
        assertEquals("java", inputBody.get("subreddit"));
        assertEquals("top", inputBody.get("sort"));
        assertEquals(5.0, ((Number) inputBody.get("limit")).doubleValue());
        assertEquals("this-month", inputBody.get("postedWithin"));
        assertTrue(fake.bodies.get(0).contains("\"limit\":5"), "limit must encode as JSON integer");

        assertEquals("java", result.get("subreddit"));
        assertEquals(2, result.get("count"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("duke", rows.get(0).get("author"));
        assertEquals(412, rows.get(0).get("upvotes"));
        assertEquals(73, rows.get(0).get("comments"));
        assertEquals("2026-12-01", rows.get(0).get("date"));
        assertEquals("Here is our writeup.", rows.get(0).get("text"));
        assertEquals("JVM Engineer", rows.get(1).get("author"));
        assertEquals(0, rows.get(1).get("upvotes"));
        // Distinct short labels even when titles share a long prefix
        assertNotEquals(rows.get(0).get("shortTitle"), rows.get(1).get("shortTitle"));
        assertFalse(provider.toString().contains("secret-monid-token-xyz"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void normalizesYouTubeAndRedditSingleItemTools() {
        var fake = new FakeHttpClient((req, body) -> {
            Map<String, Object> sent = MonidJson.parseObject(body);
            String endpoint = (String) sent.get("endpoint");
            return switch (endpoint) {
                case "/free/youtube/search" -> FakeHttpResponse.of(req, 200, YOUTUBE_SEARCH_RESPONSE);
                case "/free/youtube/video" -> FakeHttpResponse.of(req, 200, YOUTUBE_VIDEO_RESPONSE);
                case "/free/reddit/post" -> FakeHttpResponse.of(req, 200, REDDIT_POST_RESPONSE);
                case "/free/reddit/comments" -> FakeHttpResponse.of(req, 200, REDDIT_COMMENTS_RESPONSE);
                case "/free/reddit/search" -> FakeHttpResponse.of(req, 200, REDDIT_TOP_RESPONSE);
                default -> FakeHttpResponse.of(req, 404, "{}");
            };
        });
        var provider = MonidToolProvider.builder("k").httpClient(fake).build();

        Map<String, Object> ytSearch = (Map<String, Object>) provider.call("youtube_search", Map.of("query", "javafx")).join();
        List<Map<String, Object>> ytRows = (List<Map<String, Object>>) ytSearch.get("rows");
        assertEquals(1, ytRows.size());
        assertEquals("ByteMonk", ytRows.get(0).get("channel"));
        assertEquals(92028L, ytRows.get(0).get("views"));
        assertEquals("8:02", ytRows.get(0).get("duration"));

        Map<String, Object> ytVideo = (Map<String, Object>) provider.call("youtube_video", Map.of("id", "0NtIcbSsjBc")).join();
        assertEquals("1:01:05", ytVideo.get("duration"));
        assertEquals(92025L, ytVideo.get("views"));

        Map<String, Object> post = (Map<String, Object>) provider.call("reddit_post",
                Map.of("url", "https://www.reddit.com/r/java/comments/1xyvfyr/post/")).join();
        assertEquals("philipwhiuk", post.get("author"));
        assertEquals(277, post.get("upvotes"));
        assertEquals(0.983, (Double) post.get("upvoteRatio"), 1e-6);

        Map<String, Object> comments = (Map<String, Object>) provider.call("reddit_comments",
                Map.of("url", "1xyvfyr")).join();
        assertEquals(1, comments.get("count"));
        List<Map<String, Object>> commentRows = (List<Map<String, Object>>) comments.get("rows");
        assertEquals("alice", commentRows.get(0).get("author"));
        assertEquals(45, commentRows.get(0).get("upvotes"));

        Map<String, Object> search = (Map<String, Object>) provider.call("reddit_search", Map.of("query", "virtual threads")).join();
        assertEquals("virtual threads", search.get("query"));
        assertEquals(2, search.get("count"));
    }

    @Test
    void mapsRateLimitCostAuthNotFoundAndTimeoutErrorsCleanly() {
        String secret = "monid_live_do_not_leak_999";

        // 1. Direct HTTP 429
        var rateLimited = MonidToolProvider.builder(secret)
                .httpClient(new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 429, "{\"message\":\"slow down\"}")))
                .build();
        MonidException ex429 = expectMonidError(rateLimited.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals(429, ex429.httpStatus());
        assertEquals("RATE_LIMITED", ex429.errorCode());
        assertFalse(ex429.getMessage().contains(secret));

        // 2. Provider 429 inside HTTP 200 envelope
        var provider429 = MonidToolProvider.builder(secret)
                .httpClient(new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 200,
                        "{\"status\":\"FAILED\",\"providerResponse\":{\"httpStatus\":429}}")))
                .build();
        MonidException exProv429 = expectMonidError(provider429.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals(429, exProv429.httpStatus());
        assertEquals("RATE_LIMITED", exProv429.errorCode());

        // 3. Cost cap / blocked
        var blocked = MonidToolProvider.builder(secret)
                .maxCost(0.001)
                .httpClient(new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 402,
                        "{\"status\":\"BLOCKED\",\"errorCode\":\"MAX_COST_EXCEEDED\"}")))
                .build();
        MonidException exCost = expectMonidError(blocked.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals(402, exCost.httpStatus());
        assertEquals("COST_LIMIT", exCost.errorCode());

        // 4. Unauthorized 401
        var unauth = MonidToolProvider.builder(secret)
                .httpClient(new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 401, "{}")))
                .build();
        MonidException exAuth = expectMonidError(unauth.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals(401, exAuth.httpStatus());
        assertEquals("UNAUTHORIZED", exAuth.errorCode());
        assertFalse(exAuth.getMessage().contains(secret));

        // 5. Provider 404
        var notFound = MonidToolProvider.builder(secret)
                .httpClient(new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 200,
                        "{\"status\":\"FAILED\",\"providerResponse\":{\"httpStatus\":404}}")))
                .build();
        MonidException ex404 = expectMonidError(notFound.call("reddit_top", Map.of("subreddit", "no_such_sub")));
        assertEquals(404, ex404.httpStatus());
        assertEquals("NOT_FOUND", ex404.errorCode());

        // 6. Timeout
        var timedOut = MonidToolProvider.builder(secret)
                .timeout(Duration.ofSeconds(3))
                .httpClient(new FakeHttpClient((req, body) -> {
                    throw new HttpTimeoutException("request timed out");
                }))
                .build();
        MonidException exTimeout = expectMonidError(timedOut.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals("TIMEOUT", exTimeout.errorCode());
        assertTrue(exTimeout.getMessage().contains("3s"));

        // 7. Missing required argument
        MonidException exArgs = expectMonidError(rateLimited.call("reddit_top", Map.of()));
        assertEquals("INVALID_ARGS", exArgs.errorCode());

        // 8. Unknown tool returns null per ToolProvider contract
        assertNull(rateLimited.call("not_a_monid_tool", Map.of()));
    }

    @Test
    void cachesSuccessfulResponsesUntilTtlAndDoesNotCacheErrors() {
        var calls = new AtomicInteger();
        var now = new AtomicReference<>(Instant.parse("2026-12-17T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };

        var fake = new FakeHttpClient((req, body) -> {
            int n = calls.incrementAndGet();
            if (n == 1) return FakeHttpResponse.of(req, 429, "{}");
            return FakeHttpResponse.of(req, 200, REDDIT_TOP_RESPONSE);
        });

        var provider = MonidToolProvider.builder("k")
                .httpClient(fake)
                .clock(mutableClock)
                .cacheTtl(Duration.ofMinutes(5))
                .build();

        // First call fails (429) — must NOT be cached
        expectMonidError(provider.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals(0, provider.cacheSize());

        // Second call succeeds and populates cache
        assertNotNull(provider.call("reddit_top", Map.of("subreddit", "java")).join());
        assertEquals(2, calls.get());
        assertEquals(1, provider.cacheSize());

        // Third call with equivalent args ("r/java") hits cache without another HTTP request
        assertNotNull(provider.call("reddit_top", Map.of("subreddit", "r/java")).join());
        assertEquals(2, calls.get());

        // Different subreddit misses cache
        assertNotNull(provider.call("reddit_top", Map.of("subreddit", "kotlin")).join());
        assertEquals(3, calls.get());
        assertEquals(2, provider.cacheSize());

        // Advance past TTL -> re-fetches
        now.set(now.get().plus(Duration.ofMinutes(6)));
        assertNotNull(provider.call("reddit_top", Map.of("subreddit", "java")).join());
        assertEquals(4, calls.get());

        provider.clearCache();
        assertEquals(0, provider.cacheSize());
    }

    @Test
    void parseAndNormalizeAndPromptSnippet() {
        Map<String, Object> parsed = MonidToolProvider.parseAndNormalize("reddit_top", REDDIT_TOP_RESPONSE);
        assertEquals("java", parsed.get("subreddit"));
        assertEquals(2, parsed.get("count"));

        String prompt = MonidToolProvider.systemPromptSnippet();
        assertTrue(prompt.contains("Query("));
        assertTrue(prompt.contains("reddit_top"));
        assertTrue(prompt.contains("youtube_search"));
        assertTrue(prompt.contains("BarChart"));
        assertTrue(prompt.contains("Table"));
        assertEquals(10, MonidToolProvider.supportedTools().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictsOldestEntryAtCapacityAndHandlesInvalidJsonAndHotSort() {
        var calls = new AtomicInteger();
        var now = new AtomicReference<>(Instant.parse("2026-12-17T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };

        var fake = new FakeHttpClient((req, body) -> {
            calls.incrementAndGet();
            return FakeHttpResponse.of(req, 200, REDDIT_TOP_RESPONSE);
        });
        var provider = MonidToolProvider.builder("k")
                .httpClient(fake)
                .clock(mutableClock)
                .maxCacheEntries(2)
                .cacheTtl(Duration.ofMinutes(10))
                .build();

        // sort="hot" omits postedWithin even if provided
        provider.call("reddit_top", Map.of("subreddit", "java", "sort", "hot", "postedWithin", "this-week")).join();
        Map<String, Object> sent = MonidJson.parseObject(fake.bodies.get(0));
        Map<String, Object> inputBody = (Map<String, Object>) ((Map<String, Object>) sent.get("input")).get("body");
        assertEquals("hot", inputBody.get("sort"));
        assertFalse(inputBody.containsKey("postedWithin"));

        now.set(now.get().plusSeconds(10));
        provider.call("reddit_top", Map.of("subreddit", "kotlin")).join();
        now.set(now.get().plusSeconds(10));
        provider.call("reddit_top", Map.of("subreddit", "programming")).join();
        assertEquals(2, provider.cacheSize());

        // Invalid JSON response maps to INVALID_RESPONSE
        var badJson = MonidToolProvider.builder("k")
                .httpClient(new FakeHttpClient((req, body) -> FakeHttpResponse.of(req, 200, "not-json")))
                .build();
        MonidException ex = expectMonidError(badJson.call("reddit_top", Map.of("subreddit", "java")));
        assertEquals("INVALID_RESPONSE", ex.errorCode());
    }

    private static MonidException expectMonidError(CompletableFuture<?> future) {
        CompletionException ex = assertThrows(CompletionException.class, future::join);
        assertInstanceOf(MonidException.class, ex.getCause());
        return (MonidException) ex.getCause();
    }

    // ── Fake java.net.http.HttpClient ────────────────────────────────────────

    @FunctionalInterface
    private interface FakeHandler {
        HttpResponse<String> handle(HttpRequest request, String body) throws Exception;
    }

    private static final class FakeHttpClient extends HttpClient {
        private final FakeHandler handler;
        final List<HttpRequest> requests = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();

        FakeHttpClient(FakeHandler handler) {
            this.handler = handler;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            String body = readBody(request);
            requests.add(request);
            bodies.add(body);
            try {
                HttpResponse<String> response = this.handler.handle(request, body);
                return CompletableFuture.completedFuture((HttpResponse<T>) response);
            } catch (Exception ex) {
                return CompletableFuture.failedFuture(ex);
            }
        }

        private static String readBody(HttpRequest request) {
            if (request.bodyPublisher().isEmpty()) return "";
            var collector = new ArrayList<byte[]>();
            var done = new CompletableFuture<Void>();
            request.bodyPublisher().get().subscribe(new Flow.Subscriber<>() {
                @Override public void onSubscribe(Flow.Subscription s) { s.request(Long.MAX_VALUE); }
                @Override public void onNext(ByteBuffer item) {
                    byte[] bytes = new byte[item.remaining()];
                    item.get(bytes);
                    collector.add(bytes);
                }
                @Override public void onError(Throwable t) { done.completeExceptionally(t); }
                @Override public void onComplete() { done.complete(null); }
            });
            done.join();
            int total = collector.stream().mapToInt(a -> a.length).sum();
            byte[] all = new byte[total];
            int pos = 0;
            for (byte[] part : collector) {
                System.arraycopy(part, 0, all, pos, part.length);
                pos += part.length;
            }
            return new String(all, StandardCharsets.UTF_8);
        }

        @Override public <T> HttpResponse<T> send(HttpRequest req, HttpResponse.BodyHandler<T> h) {
            throw new UnsupportedOperationException();
        }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest req, HttpResponse.BodyHandler<T> h, HttpResponse.PushPromiseHandler<T> p) {
            return sendAsync(req, h);
        }
        @Override public Optional<CookieHandler> cookieHandler() { return Optional.empty(); }
        @Override public Optional<Duration> connectTimeout() { return Optional.empty(); }
        @Override public Redirect followRedirects() { return Redirect.NEVER; }
        @Override public Optional<ProxySelector> proxy() { return Optional.empty(); }
        @Override public SSLContext sslContext() { return null; }
        @Override public SSLParameters sslParameters() { return new SSLParameters(); }
        @Override public Optional<Authenticator> authenticator() { return Optional.empty(); }
        @Override public Version version() { return Version.HTTP_1_1; }
        @Override public Optional<Executor> executor() { return Optional.empty(); }
    }

    private record FakeHttpResponse(HttpRequest request, int statusCode, String body) implements HttpResponse<String> {
        static FakeHttpResponse of(HttpRequest req, int status, String body) {
            return new FakeHttpResponse(req, status, body);
        }
        @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
        @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
    }
}
