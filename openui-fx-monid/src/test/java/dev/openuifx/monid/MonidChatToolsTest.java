package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static dev.openuifx.monid.MonidGenericToolsTest.fixture;
import static org.junit.jupiter.api.Assertions.*;

/** The Monid tools as a model calls them in a chat loop, against recorded replies. */
class MonidChatToolsTest {
    private static final String REVIEWS = "/google/maps-reviews";
    private final List<String> runs = Collections.synchronizedList(new ArrayList<>());

    private MonidToolProvider.Builder provider() {
        return MonidToolProvider.builder("test-key").receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> switch (path) {
                    case "/v1/discover" -> fixture("discover-google-maps-reviews.json");
                    case "/v1/inspect" -> REVIEWS.equals(body.get("endpoint")) ? fixture("inspect-crawl4ai-maps-reviews.json")
                            : "/send-messages".equals(body.get("endpoint")) ? fixture("inspect-agentmail-send-messages.json") : null;
                    case "/v1/run" -> {
                        runs.add(MonidJson.encode(body));
                        yield fixture("run-crawl4ai-maps-reviews.json");
                    }
                    default -> null;
                }));
    }

    @Test
    @SuppressWarnings("unchecked")
    void toolsJsonDescribesThreeFunctions() {
        var tools = (List<Object>) MonidJson.parse(MonidChatTools.toolsJson());
        assertEquals(List.of("monid_discover", "monid_inspect", "monid_run"), tools.stream()
                .map(t -> MonidGeneric.text(MonidGeneric.map(MonidGeneric.map(t).get("function")).get("name"))).toList());
        var run = MonidGeneric.map(MonidGeneric.map(tools.get(2)).get("function"));
        assertEquals(List.of("provider", "endpoint", "input"), MonidGeneric.map(run.get("parameters")).get("required"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void discoverGivesAtMostFiveRowsAndALine() {
        // With a per-call cap of $0.002, serpapi's $0.015 endpoint is hidden.
        var tools = new MonidChatTools(provider().maxCost(0.002).build());
        var result = tools.call("monid_discover", "{\"query\":\"google maps reviews\",\"limit\":8}").join();
        assertTrue(result.ok());
        assertEquals("discover “google maps reviews” · 5 endpoints · 1 hidden", result.line());
        var content = MonidJson.parseObject(result.content());
        var rows = (List<Map<String, Object>>) content.get("rows");
        assertEquals(5, rows.size());
        assertEquals(List.of("provider", "endpoint", "description", "price", "status"), List.copyOf(rows.get(0).keySet()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectGivesFieldsAndTheDefaultPrice() {
        var tools = new MonidChatTools(provider().build());
        var result = tools.call("monid_inspect", "{\"provider\":\"crawl4ai\",\"endpoint\":\"/google/maps-reviews\"}").join();
        assertEquals("inspect crawl4ai /google/maps-reviews · $0.00014 exact", result.line());
        var content = MonidJson.parseObject(result.content());
        assertEquals(true, content.get("readOnly"));
        assertFalse(content.containsKey("inputSchema"), "the raw schema stays out");
        var fields = (List<Map<String, Object>>) content.get("fields");
        assertTrue(fields.stream().anyMatch(f -> "place".equals(f.get("name")) && Boolean.TRUE.equals(f.get("required"))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void runGoesThroughTheProviderAndTrimsRows() {
        var monid = provider().build();
        var tools = new MonidChatTools(monid);
        String args = "{\"provider\":\"crawl4ai\",\"endpoint\":\"/google/maps-reviews\",\"input\":{\"place\":\"ChIJ3S-JXmauEmsRUcIaWtf4MzE\",\"limit\":5}}";
        var result = tools.call("monid_run", args).join();
        assertEquals("run crawl4ai /google/maps-reviews · 5 rows · billed $0.00014", result.line());
        var content = MonidJson.parseObject(result.content());
        assertTrue(((List<Object>) content.get("rows")).size() <= MonidChatTools.ROWS);
        assertFalse(content.containsKey("output"), "the raw output stays out");
        assertTrue(((List<Object>) content.get("columns")).contains("author_name"));
        assertEquals(1, monid.receipts().size());
        assertEquals(0.00014, monid.spentUsd(), 1e-12);

        // The program's Query with the same input is a cache hit: no second paid run.
        monid.call("monid_run", Map.of("provider", "crawl4ai", "endpoint", REVIEWS,
                "input", Map.of("place", "ChIJ3S-JXmauEmsRUcIaWtf4MzE", "limit", 5.0))).join();
        assertEquals(1, runs.size());
        assertTrue(monid.receipts().get(1).cached());
    }

    @Test
    void rowKeysUseAnEarlierRunWithoutGuessingARequiredPlaceId() {
        var monid = provider().build();
        var chat = new MonidChatTools(monid);
        var found = new MonidToolFinder(monid).find("google maps reviews").join();
        assertEquals("", chat.sampleRows(found, 3, 0).join());
        assertTrue(runs.isEmpty());

        monid.run("crawl4ai", REVIEWS, Map.of("place", "ChIJ3S-JXmauEmsRUcIaWtf4MzE", "limit", 5)).join();
        String keys = chat.sampleRows(found, 0, 0).join();
        assertTrue(keys.contains("crawl4ai " + REVIEWS + " row keys:"), keys);
        assertTrue(keys.contains("author_name"), keys);
        assertEquals(1, runs.size());
        monid.clearCache();
        assertEquals("", chat.sampleRows(found, 0, 0).join());
    }

    @Test
    void cancellingACallSendsNoPaidRun() throws Exception {
        var inspected = new java.util.concurrent.CountDownLatch(1);
        var monid = MonidToolProvider.builder("test-key").receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> switch (path) {
                    case "/v1/inspect" -> {
                        try {
                            assertTrue(inspected.await(10, java.util.concurrent.TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            throw new IllegalStateException(e);
                        }
                        yield fixture("inspect-crawl4ai-maps-reviews.json");
                    }
                    case "/v1/run" -> {
                        runs.add(MonidJson.encode(body));
                        yield fixture("run-crawl4ai-maps-reviews.json");
                    }
                    default -> null;
                }, java.time.Duration.ofMillis(1))).build();
        var call = new MonidChatTools(monid).call("monid_run",
                "{\"provider\":\"crawl4ai\",\"endpoint\":\"/google/maps-reviews\",\"input\":{\"place\":\"x\"}}");
        Thread.sleep(20);
        call.cancel(true);
        inspected.countDown();
        Thread.sleep(60);
        assertTrue(runs.isEmpty(), runs.toString());
        assertTrue(monid.receipts().isEmpty());
        assertEquals(0, monid.spentUsd());
    }

    @Test
    void failuresBecomeErrorsForTheModel() {
        var monid = provider().maxCost(0.0001).build();
        var tools = new MonidChatTools(monid);
        var over = tools.call("monid_run", "{\"provider\":\"crawl4ai\",\"endpoint\":\"/google/maps-reviews\",\"input\":{\"place\":\"x\"}}").join();
        assertFalse(over.ok());
        assertTrue(over.line().startsWith("run crawl4ai /google/maps-reviews · failed, refused"), over.line());
        assertTrue(MonidJson.parseObject(over.content()).get("error").toString().contains("per-call cap"));

        var write = tools.call("monid_run", "{\"provider\":\"agentmail\",\"endpoint\":\"/send-messages\",\"input\":{}}").join();
        assertFalse(write.ok());
        assertTrue(MonidJson.parseObject(write.content()).get("error").toString().contains("read-only"));
        assertTrue(runs.isEmpty());

        assertFalse(tools.call("monid_run", "{not json").join().ok());
        assertFalse(tools.call("monid_inspect", "{}").join().ok());
        assertFalse(tools.call("monid_wallet", "{}").join().ok());
    }
}
