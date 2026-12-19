package dev.openuifx.examples;

import com.sun.net.httpserver.HttpServer;
import dev.openuifx.monid.MonidChatTools;
import dev.openuifx.monid.MonidReplay;
import dev.openuifx.monid.MonidToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** The Live tool loop against a local SSE server that plays a scripted model. No real LLM. */
class ToolLoopTest {
    private static final String OPENUI = "root = Stack([tbl])\ntbl = Table([])\n";

    private HttpServer server;
    /** Request bodies the fake model received, in order. */
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<String> deltas = Collections.synchronizedList(new ArrayList<>());
    private final List<OpenAICompatibleSseClient.ToolOutcome> steps = Collections.synchronizedList(new ArrayList<>());
    private final List<String> errors = Collections.synchronizedList(new ArrayList<>());
    /** Function calls the fake tools received, as {@code name arguments}. */
    private final List<String> calls = Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    /** A model that answers request {@code n} (from 0) with {@code script.apply(n)}: an SSE body, or {@code "400 ..."} for an error. */
    private String serve(Function<Integer, String> script) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int n;
            synchronized (requests) {
                n = requests.size();
                requests.add(body);
            }
            String reply = script.apply(n);
            int status = 200;
            if (reply.startsWith("400 ")) {
                status = 400;
                reply = reply.substring(4);
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", status == 200 ? "text/event-stream" : "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private static String sse(String... events) {
        StringBuilder out = new StringBuilder();
        for (String e : events) out.append("data: ").append(e).append("\n\n");
        return out.append("data: [DONE]\n\n").toString();
    }

    private static String content(String text) {
        return "{\"choices\":[{\"delta\":{\"content\":" + quote(text) + "}}]}";
    }

    private static String toolPart(int index, String id, String name, String args) {
        String fn = (name == null ? "" : "\"name\":" + quote(name) + ",") + "\"arguments\":" + quote(args);
        return "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":" + index
                + (id == null ? "" : ",\"id\":" + quote(id) + ",\"type\":\"function\"")
                + ",\"function\":{" + fn + "}}]}}]}";
    }

    private static String finish(String reason) {
        return "{\"choices\":[{\"delta\":{},\"finish_reason\":\"" + reason + "\"}]}";
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    /** Tools that record each call and answer with a fixed JSON result. */
    private OpenAICompatibleSseClient.Tools fakeTools() {
        return new OpenAICompatibleSseClient.Tools() {
            @Override public String json() { return MonidChatTools.toolsJson(); }
            @Override public CompletableFuture<OpenAICompatibleSseClient.ToolOutcome> call(String name, String arguments) {
                calls.add(name + " " + arguments);
                return CompletableFuture.supplyAsync(() -> new OpenAICompatibleSseClient.ToolOutcome(
                        "{\"ok\":\"" + name + "\"}", name + " done", true));
            }
        };
    }

    private void run(String base, OpenAICompatibleSseClient.Tools tools) throws Exception {
        var client = new OpenAICompatibleSseClient(HttpClient.newHttpClient(), Runnable::run);
        var done = new CompletableFuture<Void>();
        client.streamCompletion(base, "", "test-model",
                List.of(new OpenAICompatibleSseClient.Message("user", "Coffee near Sydney")), "", tools,
                steps::add, deltas::add, () -> done.complete(null), e -> { errors.add(e); done.complete(null); });
        done.get(20, TimeUnit.SECONDS);
    }

    @Test
    void discoverThenInspectThenOpenUIWithRealMonidTools() throws Exception {
        // A per-call cap hides the dearer matches from the model.
        var monid = MonidToolProvider.builder("replay").receiptExecutor(Runnable::run).maxCost(0.002)
                .httpClient(new MonidReplay((method, path, body) -> switch (path) {
                    case "/v1/discover" -> resource("discover-google-maps-places.json");
                    case "/v1/inspect" -> resource("inspect-crawl4ai-maps-places.json");
                    default -> null;
                })).build();
        var chat = new MonidChatTools(monid);
        var tools = new OpenAICompatibleSseClient.Tools() {
            @Override public String json() { return MonidChatTools.toolsJson(); }
            @Override public CompletableFuture<OpenAICompatibleSseClient.ToolOutcome> call(String name, String arguments) {
                return chat.call(name, arguments).thenApply(r -> new OpenAICompatibleSseClient.ToolOutcome(r.content(), r.line(), r.ok()));
            }
        };
        String program = "places = Query(\"monid_run\", {provider: \"crawl4ai\", endpoint: \"/google/maps-places\", "
                + "input: {query: \"coffee\", location: \"Sydney NSW\", limit: 5}}, {count: 0, rows: [], cost: \"\"})\n" + OPENUI;
        String base = serve(n -> switch (n) {
            // The arguments arrive in three pieces.
            case 0 -> sse(toolPart(0, "call_a", "monid_discover", "{\"query\":"), toolPart(0, null, null, "\"coffee near"),
                    toolPart(0, null, null, " sydney\"}"), finish("tool_calls"));
            case 1 -> sse(toolPart(0, "call_b", "monid_inspect", "{\"provider\":\"crawl4ai\",\"endpoint\":\"/google/maps-places\"}"),
                    finish("tool_calls"));
            default -> sse(content(program.substring(0, 20)), content(program.substring(20)), finish("stop"));
        });
        run(base, tools);

        assertEquals(List.of(), errors);
        assertEquals(program, String.join("", deltas));
        assertEquals(3, requests.size());
        assertTrue(requests.get(0).contains("\"tools\":[{\"type\":\"function\""), requests.get(0));
        assertFalse(requests.get(0).contains("tool_choice"));
        // The second request carries the call and its result back to the model.
        String second = requests.get(1);
        assertTrue(second.contains("\"tool_calls\":[{\"id\":\"call_a\",\"type\":\"function\",\"function\":{\"name\":\"monid_discover\","
                + "\"arguments\":\"{\\\"query\\\":\\\"coffee near sydney\\\"}\"}}]"), second);
        assertTrue(second.contains("{\"role\":\"tool\",\"tool_call_id\":\"call_a\",\"content\":\"{\\\"count\\\":"), second);
        assertTrue(requests.get(2).contains("\"tool_call_id\":\"call_b\""));
        // Three endpoints in the recording cost more than the per-call cap.
        assertEquals(List.of("discover “coffee near sydney” · 5 endpoints · 3 hidden", "inspect crawl4ai /google/maps-places · $0.00013 exact"),
                steps.stream().map(OpenAICompatibleSseClient.ToolOutcome::line).toList());
        // Discover and inspect are free: nothing was run or billed.
        assertTrue(monid.receipts().isEmpty());
    }

    @Test
    void runsParallelCallsAndAnswersEachById() throws Exception {
        String base = serve(n -> n == 0
                ? sse(toolPart(0, "call_1", "monid_inspect", "{\"provider\":\"a\","),
                        toolPart(1, "call_2", "monid_inspect", "{\"provider\":\"b\","),
                        toolPart(0, null, null, "\"endpoint\":\"/x\"}"),
                        toolPart(1, null, null, "\"endpoint\":\"/y\"}"), finish("tool_calls"))
                : sse(content(OPENUI), finish("stop")));
        run(base, fakeTools());

        assertEquals(List.of(), errors);
        assertEquals(2, calls.size());
        assertTrue(calls.contains("monid_inspect {\"provider\":\"a\",\"endpoint\":\"/x\"}"), calls.toString());
        assertTrue(calls.contains("monid_inspect {\"provider\":\"b\",\"endpoint\":\"/y\"}"), calls.toString());
        String second = requests.get(1);
        int first = second.indexOf("\"tool_call_id\":\"call_1\"");
        int other = second.indexOf("\"tool_call_id\":\"call_2\"");
        assertTrue(first > 0 && other > first, second);
        assertEquals(OPENUI, String.join("", deltas));
    }

    @Test
    void stopsOfferingToolsAfterTheRoundCap() throws Exception {
        String base = serve(n -> requests.get(n).contains("\"tool_choice\":\"none\"")
                ? sse(content(OPENUI), finish("stop"))
                : sse(toolPart(0, "call_" + n, "monid_discover", "{\"query\":\"q" + n + "\"}"), finish("tool_calls")));
        run(base, fakeTools());

        assertEquals(List.of(), errors);
        assertEquals(OpenAICompatibleSseClient.MAX_TOOL_ROUNDS, calls.size());
        assertEquals(OpenAICompatibleSseClient.MAX_TOOL_ROUNDS + 1, requests.size());
        assertTrue(requests.get(OpenAICompatibleSseClient.MAX_TOOL_ROUNDS).contains("\"tool_choice\":\"none\""));
        assertEquals(OPENUI, String.join("", deltas));
    }

    @Test
    void retriesWithoutToolsWhenTheEndpointRejectsThem() throws Exception {
        String base = serve(n -> n == 0
                ? "400 {\"error\":{\"message\":\"This model does not support tools.\"}}"
                : sse(content(OPENUI), finish("stop")));
        run(base, fakeTools());

        assertEquals(List.of(), errors);
        assertEquals(2, requests.size());
        assertTrue(requests.get(0).contains("\"tools\""));
        assertFalse(requests.get(1).contains("\"tools\""), requests.get(1));
        assertEquals(OPENUI, String.join("", deltas));
        assertTrue(steps.get(0).line().contains("tools not supported"));
        assertTrue(calls.isEmpty());
    }

    @Test
    void anotherBadRequestIsAnError() throws Exception {
        String base = serve(n -> "400 {\"error\":{\"message\":\"bad model\"}}");
        run(base, fakeTools());
        assertEquals(1, requests.size());
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).startsWith("HTTP 400"));
    }

    @Test
    void aPreambleBeforeToolCallsNeverReachesTheView() throws Exception {
        String base = serve(n -> n == 0
                ? sse(content("Let me look that up."), toolPart(0, "call_1", "monid_discover", "{\"query\":\"coffee\"}"), finish("tool_calls"))
                : sse(content(OPENUI), finish("stop")));
        run(base, fakeTools());
        assertEquals(OPENUI, String.join("", deltas));
        assertTrue(requests.get(1).contains("\"content\":\"Let me look that up.\",\"tool_calls\""), requests.get(1));
    }

    @Test
    void aPreambleWithAnEqualsSignBeforeToolCallsNeverReachesTheView() throws Exception {
        String base = serve(n -> n == 0
                ? sse(content("Checking limit=5"), toolPart(0, "call_1", "monid_discover", "{\"query\":\"coffee\"}"), finish("tool_calls"))
                : sse(content("root = Stack("), content("[tbl])\ntbl = Table([])\n"), finish("stop")));
        run(base, fakeTools());
        assertEquals(OPENUI, String.join("", deltas));
        // The answer still streams as it comes: its first statement went out before the reply ended.
        assertEquals("root = Stack(", deltas.get(0));
    }

    @Test
    void stoppingTheStreamCancelsTheToolCallsItWaitsFor() throws Exception {
        var running = new CompletableFuture<OpenAICompatibleSseClient.ToolOutcome>();
        var called = new java.util.concurrent.CountDownLatch(1);
        var tools = new OpenAICompatibleSseClient.Tools() {
            @Override public String json() { return MonidChatTools.toolsJson(); }
            @Override public CompletableFuture<OpenAICompatibleSseClient.ToolOutcome> call(String name, String arguments) {
                called.countDown();
                return running;
            }
        };
        String base = serve(n -> sse(toolPart(0, "call_1", "monid_run", "{}"), finish("tool_calls")));
        var client = new OpenAICompatibleSseClient(HttpClient.newHttpClient(), Runnable::run);
        var stream = client.streamCompletion(base, "", "test-model",
                List.of(new OpenAICompatibleSseClient.Message("user", "Coffee near Sydney")), "", tools,
                steps::add, deltas::add, () -> { }, errors::add);
        assertTrue(called.await(20, TimeUnit.SECONDS));
        stream.cancel(true);
        for (int i = 0; i < 200 && !running.isDone(); i++) Thread.sleep(10);
        assertTrue(running.isCancelled(), "the tool's own future is cancelled");
    }

    @Test
    void cancellingALiveToolCallSendsNoPaidRun() throws Exception {
        var inspected = new java.util.concurrent.CountDownLatch(1);
        var runs = Collections.synchronizedList(new ArrayList<String>());
        var monid = MonidToolProvider.builder("replay").receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> switch (path) {
                    case "/v1/inspect" -> {
                        try {
                            assertTrue(inspected.await(10, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            throw new IllegalStateException(e);
                        }
                        yield resource("inspect-crawl4ai-maps-places.json");
                    }
                    case "/v1/run" -> {
                        runs.add(path);
                        yield "{}";
                    }
                    default -> null;
                }, java.time.Duration.ofMillis(1))).build();
        var call = LiveLog.chatTools(new MonidChatTools(monid)).call("monid_run",
                "{\"provider\":\"crawl4ai\",\"endpoint\":\"/google/maps-places\",\"input\":{\"query\":\"coffee\"}}");
        Thread.sleep(20);
        call.cancel(true);
        inspected.countDown();
        Thread.sleep(80);
        assertEquals(List.of(), runs);
        assertEquals(0, monid.spentUsd());
    }

    @Test
    void withoutToolsTheRequestIsUnchanged() throws Exception {
        String base = serve(n -> sse(content(OPENUI), finish("stop")));
        run(base, null);
        assertEquals(1, requests.size());
        assertFalse(requests.get(0).contains("\"tools\":"));
        assertEquals(OpenAICompatibleSseClient.buildRequestJson("test-model",
                List.of(new OpenAICompatibleSseClient.Message("user", "Coffee near Sydney")), ""), requests.get(0));
        assertEquals(OPENUI, String.join("", deltas));
    }

    @Test
    void readsToolCallsWithoutAnIndex() {
        var round = new OpenAICompatibleSseClient.Round(text -> { });
        round.read("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"id\":\"a\",\"function\":{\"name\":\"monid_discover\",\"arguments\":\"{\\\"q\"}}]}}]}");
        round.read("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"function\":{\"arguments\":\"uery\\\":1}\"}}]}}]}");
        round.read("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"id\":\"b\",\"function\":{\"name\":\"monid_inspect\",\"arguments\":\"{}\"}}]}}]}");
        round.read("not json");
        assertEquals(2, round.calls.size());
        assertEquals("{\"query\":1}", round.calls.get(0).arguments.toString());
        assertEquals("monid_inspect", round.calls.get(1).name);
    }

    private static String resource(String name) {
        try (InputStream in = ToolLoopTest.class.getResourceAsStream("monid/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
