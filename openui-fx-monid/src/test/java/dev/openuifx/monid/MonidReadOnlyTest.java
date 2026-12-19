package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import static dev.openuifx.monid.MonidGenericToolsTest.fixture;
import static org.junit.jupiter.api.Assertions.*;

/** Runs reach read-only endpoints only, and prices count query parameters as well as the body. */
class MonidReadOnlyTest {
    private static final String SEND = "/send-messages";
    private final List<String> seen = Collections.synchronizedList(new ArrayList<>());

    private MonidToolProvider.Builder provider(String inspect) {
        return MonidToolProvider.builder("test-key").receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> {
                    seen.add(method + " " + path);
                    return switch (path) {
                        case "/v1/inspect" -> inspect;
                        case "/v1/run" -> "{\"runId\":\"R1\",\"status\":\"COMPLETED\",\"output\":{\"ok\":true},\"cost\":0.001}";
                        default -> null;
                    };
                }));
    }

    @Test
    void refusesAnEndpointThatSendsMail() {
        // A real inspect reply: Monid gives no read-only flag, so the verb in the path decides.
        var monid = provider(fixture("inspect-agentmail-send-messages.json")).build();
        var input = Map.<String, Object>of("inboxId", "a@example.com", "to", "b@example.com", "limit", 1);
        var failure = assertThrows(CompletionException.class, () -> monid.run("agentmail", SEND, input).join());
        var error = (MonidException) failure.getCause();
        assertEquals("SIDE_EFFECTS", error.errorCode());
        assertTrue(error.getMessage().contains("agentmail /send-messages"), error.getMessage());
        assertTrue(error.getMessage().contains("allowSideEffects(true)"), error.getMessage());
        assertFalse(seen.contains("POST /v1/run"), "nothing may be sent");

        var quote = monid.quote("agentmail", SEND, input).join();
        assertEquals(false, quote.get("allowed"));
        assertEquals(false, monid.inspect("agentmail", SEND).join().get("readOnly"));
    }

    @Test
    void allowSideEffectsLetsTheRunThrough() {
        var monid = provider(fixture("inspect-agentmail-send-messages.json")).allowSideEffects(true).build();
        assertTrue(monid.allowsSideEffects());
        var result = monid.run("agentmail", SEND, Map.of("inboxId", "a@example.com", "to", "b@example.com", "limit", 1)).join();
        assertEquals("COMPLETED", result.get("status"));
        assertTrue(seen.contains("POST /v1/run"));
    }

    @Test
    void refusesWhenInspectMarksAnEndpointNotReadOnly() {
        String inspect = """
                {"provider":"acme","endpoint":"/lookup","method":"POST","readOnly":false,
                 "price":{"type":"PER_CALL","amount":{"value":0.0001,"currency":"USD"}}}""";
        var monid = provider(inspect).build();
        var failure = assertThrows(CompletionException.class, () -> monid.run("acme", "/lookup", Map.of()).join());
        assertEquals("SIDE_EFFECTS", ((MonidException) failure.getCause()).errorCode());
    }

    @Test
    void readsEverySignOfASideEffect() {
        assertNull(MonidGeneric.sideEffect(MonidJson.parseObject(fixture("inspect-crawl4ai-maps-places.json"))));
        assertNull(MonidGeneric.sideEffect(Map.of("endpoint", "/free/reddit/post")), "post is a noun in a path");
        assertNull(MonidGeneric.sideEffect(Map.of("endpoint", "/emails/verify", "readOnly", true)));
        assertNotNull(MonidGeneric.sideEffect(Map.of("endpoint", "/letters/send")));
        assertNotNull(MonidGeneric.sideEffect(Map.of("endpoint", "/create-drafts")));
        assertNotNull(MonidGeneric.sideEffect(Map.of("endpoint", "/items", "method", "DELETE")));
        assertNotNull(MonidGeneric.sideEffect(Map.of("endpoint", "/items", "sideEffects", List.of("purchase"))));
        assertNotNull(MonidGeneric.sideEffect(Map.of("endpoint", "/items", "categories", List.of("payments"))));
        assertNotNull(MonidGeneric.sideEffect(Map.of("endpoint", "/items", "tags", List.of("post"))));
    }

    @Test
    void discoverLeavesOutEndpointsThatWrite() {
        String reply = """
                {"results":[
                  {"provider":"agentmail","endpoint":"/send-messages","price":{"type":"PER_CALL","amount":{"value":0.001}},"metrics":{"status":"stable"}},
                  {"provider":"agentmail","endpoint":"/list-messages","price":{"type":"PER_CALL","amount":{"value":0.0001}},"metrics":{"status":"stable"}}]}""";
        var requests = new ArrayList<Map<String, Object>>();
        var http = new MonidReplay((method, path, body) -> {
            assertEquals("POST /v1/discover", method + " " + path);
            requests.add(body);
            return reply; // Ignore the filter to exercise the client-side guard too.
        });
        var provider = MonidToolProvider.builder("test-key").httpClient(http);
        var safe = provider.build().discover("mail", 10).join();
        assertEquals(true, requests.get(0).get("readonly"));
        assertEquals(1, safe.get("count"));
        assertEquals(1, safe.get("hidden"));

        var all = provider.allowSideEffects(true).build().discover("mail", 10).join();
        assertFalse(requests.get(1).containsKey("readonly"));
        assertEquals(2, all.get("count"));
    }

    @Test
    void priceCountsQueryParams() {
        String inspect = """
                {"provider":"acme","endpoint":"/search","method":"GET",
                 "input":{"queryParams":{"type":"object","properties":{"q":{"type":"string"},"limit":{"type":"integer","default":10}}}},
                 "price":{"type":"PER_RESULT","amount":{"value":0.0001,"currency":"USD"}}}""";
        var monid = provider(inspect).build();
        // The count is in the query string, not the body.
        var four = monid.quote("acme", "/search", Map.of("queryParams", Map.of("q", "coffee", "limit", 4.0))).join();
        assertEquals(0.0004, (Double) four.get("usd"), 1e-12);
        assertEquals(true, four.get("allowed"));
        // With no count in the input, the schema's default for the query parameter bounds it.
        var byDefault = monid.quote("acme", "/search", Map.of("queryParams", Map.of("q", "coffee"))).join();
        assertEquals(0.001, (Double) byDefault.get("usd"), 1e-12);
        // A body count wins over a query count.
        var both = monid.quote("acme", "/search", Map.of("queryParams", Map.of("limit", 4), "body", Map.of("limit", 2))).join();
        assertEquals(0.0002, (Double) both.get("usd"), 1e-12);

        monid.run("acme", "/search", Map.of("queryParams", Map.of("q", "coffee", "limit", 3.0))).join();
        assertEquals(0.001, monid.spentUsd(), 1e-12);
        assertEquals(0.0003, monid.receipts().get(0).estimateUsd(), 1e-12);
    }
}
