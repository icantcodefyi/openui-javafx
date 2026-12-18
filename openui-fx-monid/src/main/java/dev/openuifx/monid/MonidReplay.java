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
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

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
