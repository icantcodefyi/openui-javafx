package dev.openuifx.answers;

import dev.openuifx.OpenUIValues;
import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReplay;
import dev.openuifx.monid.MonidToolFinder;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.io.ByteArrayOutputStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.function.DoubleSupplier;

/**
 * Monid traffic on tape. {@link #recorder} wraps the real HTTP client and keeps every request and
 * reply; {@link #player} answers the same requests from a set of recorded answers, so the whole
 * provider (price checks, budget, receipts) runs offline exactly as it ran live.
 */
final class Tape {
    /** Keys removed from every recorded reply: they name the account that made the call. */
    static final Set<String> ACCOUNT_KEYS = Set.of("caller", "owner", "tenantId", "tenant", "accountId", "userId",
            "orgId", "organizationId", "apiKeyId", "walletId", "email");
    /** The wallet balance a replay starts from. It is not a real wallet. */
    static final double REPLAY_WALLET = 1.0;
    private static final Set<String> ENDED = Set.of("COMPLETED", "FAILED", "STOPPED", "TIMED_OUT", "BLOCKED");

    /** One request and its reply. {@code response} is the parsed JSON with account keys removed. */
    record Exchange(String method, String path, Map<String, Object> body, int status, Object response) {
        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("method", method);
            map.put("path", path);
            if (!body.isEmpty()) map.put("body", body);
            map.put("status", (double) status);
            map.put("response", response);
            return map;
        }

        static Exchange from(Map<String, Object> map) {
            Object body = map.get("body");
            return new Exchange(String.valueOf(map.get("method")), String.valueOf(map.get("path")),
                    body instanceof Map<?, ?> b ? cast(b) : Map.of(),
                    map.get("status") instanceof Number n ? n.intValue() : 200, map.get("response"));
        }
    }

    private Tape() {}

    // ---- JSON ------------------------------------------------------------------------------

    static Object parse(String json) {
        return OpenUIValues.toJava(OpenUIValues.fromJson(json));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> cast(Object map) {
        return (Map<String, Object>) map;
    }

    /** Compact JSON, keys in their order. */
    static String json(Object value) {
        return OpenUIValues.of(value).toJson();
    }

    /** JSON with keys sorted, so two equal inputs compare equal whatever order they were built in. */
    static String canonical(Object value) {
        return json(sorted(value));
    }

    private static Object sorted(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new TreeMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), sorted(v)));
            return out;
        }
        if (value instanceof List<?> list) return list.stream().map(Tape::sorted).toList();
        // Recorded numbers come back as doubles; sent ones may be integers.
        if (value instanceof Number n) return n.doubleValue();
        return value;
    }

    /** Two-space indented JSON for the recorded files. */
    static String pretty(Object value) {
        var out = new StringBuilder();
        pretty(value, "", out);
        return out.append('\n').toString();
    }

    private static void pretty(Object value, String indent, StringBuilder out) {
        String inner = indent + "  ";
        if (value instanceof Map<?, ?> map && !map.isEmpty()) {
            out.append("{\n");
            int i = 0;
            for (var e : map.entrySet()) {
                out.append(inner).append(json(String.valueOf(e.getKey()))).append(": ");
                pretty(e.getValue(), inner, out);
                out.append(++i < map.size() ? ",\n" : "\n");
            }
            out.append(indent).append('}');
        } else if (value instanceof List<?> list && !list.isEmpty()) {
            out.append("[\n");
            for (int i = 0; i < list.size(); i++) {
                out.append(inner);
                pretty(list.get(i), inner, out);
                out.append(i + 1 < list.size() ? ",\n" : "\n");
            }
            out.append(indent).append(']');
        } else {
            out.append(json(value));
        }
    }

    /** {@code value} without {@link #ACCOUNT_KEYS}, at any depth. */
    static Object scrub(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> { if (!ACCOUNT_KEYS.contains(String.valueOf(k))) out.put(String.valueOf(k), scrub(v)); });
            return out;
        }
        if (value instanceof List<?> list) return list.stream().map(Tape::scrub).toList();
        return value;
    }

    // ---- Recording -------------------------------------------------------------------------

    /**
     * An HTTP client that sends through {@code real} and adds each request and reply to
     * {@code into}. The wallet is read but not kept.
     */
    static HttpClient recorder(HttpClient real, List<Exchange> into) {
        return new Recorder(Objects.requireNonNull(real, "real"), Objects.requireNonNull(into, "into"));
    }

    private static final class Recorder extends Delegating {
        private final List<Exchange> into;

        Recorder(HttpClient real, List<Exchange> into) {
            super(real);
            this.into = into;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            String sent = readBody(request);
            // MonidToolProvider always reads replies as strings.
            return real.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenApply(response -> {
                String path = request.uri().getPath();
                if (!path.startsWith("/v1/wallet")) {
                    Object reply;
                    try {
                        reply = scrub(parse(response.body()));
                    } catch (RuntimeException notJson) {
                        reply = response.body();
                    }
                    into.add(new Exchange(request.method(), path,
                            sent.isBlank() ? Map.of() : cast(scrub(parse(sent))), response.statusCode(), reply));
                }
                return (HttpResponse<T>) response;
            });
        }
    }

    // ---- Replay ----------------------------------------------------------------------------

    /**
     * A transport that answers from recorded answers. A run is matched by provider, endpoint and
     * input; a search by its words, answered with the endpoints its recording priced; the model's runs by the question inside their prompt, the call
     * that chose the searches apart from the one that wrote the answer. A run recorded while it was still
     * going is answered with how it ended. The wallet starts at {@link #REPLAY_WALLET} less what
     * {@code spent} reports.
     */
    static HttpClient player(List<RecordedAnswer> answers, Duration delay, DoubleSupplier spent) {
        Map<String, Object> runs = new LinkedHashMap<>();
        Map<String, Object> byEndpoint = new LinkedHashMap<>();
        Map<String, Object> model = new LinkedHashMap<>();
        Map<String, Object> plans = new LinkedHashMap<>();
        Map<String, Object> inspections = new LinkedHashMap<>();
        Map<String, Object> other = new LinkedHashMap<>();
        for (RecordedAnswer answer : answers) {
            Map<String, Object> polled = new LinkedHashMap<>();
            Set<String> priced = new HashSet<>();
            for (Exchange e : answer.exchanges()) {
                if (e.method().equals("GET")) polled.put(e.path(), e.response());
                if (e.path().equals("/v1/inspect")) priced.add(e.body().get("provider") + " " + e.body().get("endpoint"));
            }
            for (Exchange e : answer.exchanges()) {
                String endpoint = e.body().get("provider") + " " + e.body().get("endpoint");
                switch (e.path()) {
                    case "/v1/inspect" -> inspections.putIfAbsent(endpoint, e.response());
                    case "/v1/run" -> {
                        Object reply = e.response();
                        if (reply instanceof Map<?, ?> m && !ENDED.contains(String.valueOf(m.get("status")))) {
                            reply = polled.getOrDefault("/v1/runs/" + m.get("runId"), reply);
                        }
                        if (endpoint.equals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT)) {
                            (prompt(e.body()).contains(MonidToolFinder.PLAN_HEADING + answer.question()) ? plans : model)
                                    .put(answer.question(), reply);
                        } else {
                            runs.putIfAbsent(endpoint + " " + canonical(e.body().get("input")), reply);
                            byEndpoint.putIfAbsent(endpoint, reply);
                        }
                    }
                    case "/v1/discover" -> other.putIfAbsent(e.method() + " " + e.path() + " " + canonical(e.body()), searched(e.response(), priced));
                    default -> other.putIfAbsent(e.method() + " " + e.path() + " " + canonical(e.body()), e.response());
                }
            }
        }
        MonidReplay.Resolver resolver = (method, path, body) -> {
            String endpoint = body.get("provider") + " " + body.get("endpoint");
            Object reply = switch (path) {
                case "/v1/wallet/balance" -> Map.of("balance", Map.of("value", REPLAY_WALLET - spent.getAsDouble(), "currency", "USD"),
                        "held", Map.of("value", 0.0, "currency", "USD"));
                case "/v1/inspect" -> inspections.get(endpoint);
                case "/v1/run" -> endpoint.equals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT)
                        ? modelReply(prompt(body).contains(MonidToolFinder.PLAN_HEADING) ? plans : model, body)
                        : runs.getOrDefault(endpoint + " " + canonical(body.get("input")), byEndpoint.get(endpoint));
                case "/v1/discover" -> {
                    String prefix = method + " " + path + " ";
                    Object search = other.get(prefix + canonical(body));
                    if (search == null && Boolean.TRUE.equals(body.get("readonly"))) {
                        // Older recordings predate the filter. The provider still checks every result.
                        var legacy = new LinkedHashMap<>(body);
                        legacy.remove("readonly");
                        search = other.get(prefix + canonical(legacy));
                    }
                    yield search;
                }
                default -> other.get(method + " " + path + " " + canonical(body));
            };
            return reply == null ? null : json(reply);
        };
        return new MonidReplay(resolver, delay);
    }

    /**
     * A recorded search with only the endpoints the recording went on to price. The app hides
     * matches above what a call may spend, so a replay with more budget left than the recording
     * had would otherwise pick endpoints that were never priced.
     */
    private static Object searched(Object response, Set<String> priced) {
        if (!(response instanceof Map<?, ?> map) || !(map.get("results") instanceof List<?> results)) return response;
        Map<String, Object> out = new LinkedHashMap<>(cast(map));
        out.put("results", results.stream().filter(r -> r instanceof Map<?, ?> row
                && priced.contains(row.get("provider") + " " + row.get("endpoint"))).toList());
        return out;
    }

    /** The recorded model reply for the question asked in this prompt. */
    private static Object modelReply(Map<String, Object> model, Map<String, Object> body) {
        String prompt = prompt(body);
        for (var e : model.entrySet()) {
            if (prompt.contains("## Request\n" + e.getKey()) || prompt.contains(MonidToolFinder.PLAN_HEADING + e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    /** The prompt sent to the model in a run's body. */
    private static String prompt(Map<String, Object> body) {
        if (body.get("input") instanceof Map<?, ?> input && input.get("queryParams") instanceof Map<?, ?> q) {
            return String.valueOf(q.get("prompt"));
        }
        return String.valueOf(body.get("input"));
    }

    // ---- Plumbing --------------------------------------------------------------------------

    static String readBody(HttpRequest request) {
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

    /** An {@link HttpClient} that hands everything to another. */
    private abstract static class Delegating extends HttpClient {
        final HttpClient real;

        Delegating(HttpClient real) { this.real = real; }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request, HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> push) {
            return sendAsync(request, handler);
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            return sendAsync(request, handler).join();
        }

        @Override public Optional<CookieHandler> cookieHandler() { return real.cookieHandler(); }
        @Override public Optional<Duration> connectTimeout() { return real.connectTimeout(); }
        @Override public Redirect followRedirects() { return real.followRedirects(); }
        @Override public Optional<ProxySelector> proxy() { return real.proxy(); }
        @Override public SSLContext sslContext() { return real.sslContext(); }
        @Override public SSLParameters sslParameters() { return real.sslParameters(); }
        @Override public Optional<Authenticator> authenticator() { return real.authenticator(); }
        @Override public Version version() { return real.version(); }
        @Override public Optional<Executor> executor() { return real.executor(); }
    }

    /** Exchanges for a recording in progress; safe to add to from the HTTP client's threads. */
    static List<Exchange> newLog() {
        return new CopyOnWriteArrayList<>();
    }

    static List<Exchange> exchanges(Object list) {
        List<Exchange> out = new ArrayList<>();
        if (list instanceof List<?> items) for (Object o : items) out.add(Exchange.from(cast(o)));
        return out;
    }
}
