package dev.openuifx.monid;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.ByteArrayOutputStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An {@link HttpClient} that answers Monid requests from recorded JSON instead of the network.
 * Give it to {@link MonidToolProvider.Builder#httpClient(HttpClient)} to run the whole provider
 * offline, price checks, budget and receipts included:
 *
 * <pre>{@code
 * var monid = MonidToolProvider.builder("replay")
 *         .httpClient(new MonidReplay((method, path, body) -> switch (path) {
 *             case "/v1/discover" -> Files.readString(Path.of("discover.json"));
 *             default -> null;
 *         }))
 *         .build();
 * }</pre>
 *
 * A path the resolver answers with {@code null} gets a 404.
 */
public final class MonidReplay extends HttpClient {
    /** Answers one request with recorded JSON, or {@code null} when there is no recording. */
    @FunctionalInterface
    public interface Resolver {
        /**
         * @param method {@code GET} or {@code POST}
         * @param path   the request path, such as {@code /v1/run} or {@code /v1/runs/01MA5ATD}
         * @param body   the parsed JSON request body, empty for a GET
         * @return the response JSON, or {@code null} for a 404
         */
        String answer(String method, String path, Map<String, Object> body);
    }

    /**
     * One endpoint's recorded {@code /v1/inspect} and {@code /v1/run} replies.
     *
     * @param inspectJson the inspect reply
     * @param runJson     the run reply, given back for every run of the endpoint whatever its input,
     *                    each run after the first with a run id of its own, as Monid gives
     */
    public record Recording(String provider, String endpoint, String inspectJson, String runJson) {
        public Recording {
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(endpoint, "endpoint");
            Objects.requireNonNull(inspectJson, "inspectJson");
            Objects.requireNonNull(runJson, "runJson");
        }
    }

    private static final Set<String> STOP_WORDS = Set.of("the", "and", "for", "with", "from", "get", "list", "data", "api");

    /**
     * A resolver for a set of recordings. {@code /v1/inspect} and {@code /v1/run} answer for each
     * recorded endpoint. {@code /v1/discover} lists the recorded endpoints that share a word with the
     * query, in their provider, path, description, summary or categories, most shared words first;
     * when none does, it lists them all. Every other request, and every endpoint without a
     * recording, goes to {@code fallback}.
     */
    public static Resolver recordings(List<Recording> recordings, Resolver fallback) {
        List<Recording> all = List.copyOf(recordings);
        Objects.requireNonNull(fallback, "fallback");
        Map<String, Recording> byEndpoint = new LinkedHashMap<>();
        for (Recording r : all) byEndpoint.put(r.provider() + " " + r.endpoint(), r);
        Map<String, AtomicInteger> runs = new ConcurrentHashMap<>();
        return (method, path, body) -> {
            String endpoint = MonidGeneric.text(body.get("provider")) + " " + MonidGeneric.text(body.get("endpoint"));
            Recording recorded = byEndpoint.get(endpoint);
            return switch (path) {
                case "/v1/inspect" -> recorded != null ? recorded.inspectJson() : fallback.answer(method, path, body);
                case "/v1/run" -> recorded != null ? nth(recorded.runJson(), runs.computeIfAbsent(endpoint, k -> new AtomicInteger()).incrementAndGet())
                        : fallback.answer(method, path, body);
                case "/v1/discover" -> {
                    String found = fallback.answer(method, path, body);
                    yield found != null ? found : discover(all, body);
                }
                default -> fallback.answer(method, path, body);
            };
        };
    }

    private static final Pattern RUN_ID = Pattern.compile("(\"runId\"\\s*:\\s*\")([^\"]+)\"");

    /** The recorded run reply for the {@code n}th run of its endpoint: a later run gets an id of its own. */
    private static String nth(String runJson, int n) {
        if (n == 1) return runJson;
        Matcher m = RUN_ID.matcher(runJson);
        return m.find() ? runJson.substring(0, m.end(2)) + "-" + n + runJson.substring(m.end(2)) : runJson;
    }

    /** A {@code /v1/discover} reply built from the recordings' inspections. */
    private static String discover(List<Recording> recordings, Map<String, Object> body) {
        Set<String> words = words(MonidGeneric.text(body.get("query")));
        record Match(Map<String, Object> row, long score) {}
        List<Match> matches = new ArrayList<>();
        for (Recording r : recordings) {
            Map<String, Object> inspection = MonidJson.parseObject(r.inspectJson());
            if (body.get("readonly") instanceof Boolean readonly && readonly != (MonidGeneric.sideEffect(inspection) == null)) continue;
            Set<String> text = words(String.join(" ", r.provider(), r.endpoint(),
                    MonidGeneric.text(inspection.get("description")), MonidGeneric.text(inspection.get("summary")),
                    MonidGeneric.list(inspection.get("categories")).stream().map(String::valueOf).collect(Collectors.joining(" "))));
            long score = words.stream().filter(w -> text.stream().anyMatch(t -> t.startsWith(w))).count();
            Map<String, Object> row = new LinkedHashMap<>();
            for (String key : List.of("provider", "providerName", "endpoint", "description", "price", "tags", "categories", "metrics")) {
                if (inspection.containsKey(key)) row.put(key, inspection.get(key));
            }
            matches.add(new Match(row, score));
        }
        boolean any = matches.stream().anyMatch(m -> m.score() > 0);
        List<Object> results = matches.stream().filter(m -> !any || m.score() > 0)
                .sorted(Comparator.comparingLong(Match::score).reversed()).map(m -> (Object) m.row()).toList();
        return MonidJson.encode(Map.of("results", results));
    }

    private static Set<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .filter(w -> w.length() > 2 && !STOP_WORDS.contains(w)).collect(Collectors.toSet());
    }

    private final Resolver resolver;
    private final Duration delay;

    /** A replay that answers at once. */
    public MonidReplay(Resolver resolver) {
        this(resolver, Duration.ZERO);
    }

    /** A replay that waits {@code delay} before each answer, so a demo shows its loading state. */
    public MonidReplay(Resolver resolver, Duration delay) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.delay = Objects.requireNonNull(delay, "delay");
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        String text = readBody(request);
        Executor after = delay.isZero() ? Runnable::run
                : CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS);
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> body = text.isBlank() ? Map.of() : MonidJson.parseObject(text);
            String json = resolver.answer(request.method(), request.uri().getPath(), body);
            return (HttpResponse<T>) new Response(request, json == null ? 404 : 200, json == null ? "{}" : json);
        }, after);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(
            HttpRequest request, HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> push) {
        return sendAsync(request, handler);
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        return sendAsync(request, handler).join();
    }

    private static String readBody(HttpRequest request) {
        if (request.bodyPublisher().isEmpty()) return "";
        var out = new ByteArrayOutputStream();
        var done = new CompletableFuture<Void>();
        request.bodyPublisher().get().subscribe(new Flow.Subscriber<>() {
            @Override public void onSubscribe(Flow.Subscription s) { s.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                out.writeBytes(bytes);
            }
            @Override public void onError(Throwable t) { done.completeExceptionally(t); }
            @Override public void onComplete() { done.complete(null); }
        });
        done.join();
        return out.toString(StandardCharsets.UTF_8);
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

    private record Response(HttpRequest request, int statusCode, String body) implements HttpResponse<String> {
        @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
        @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public Version version() { return Version.HTTP_1_1; }
    }
}
