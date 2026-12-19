package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import static dev.openuifx.monid.MonidGenericToolsTest.fixture;
import static org.junit.jupiter.api.Assertions.*;

/** A replay built from recordings: discover by word, inspect and run each recorded endpoint. */
class MonidReplayTest {
    private static final List<MonidReplay.Recording> RECORDINGS = List.of(
            new MonidReplay.Recording("crawl4ai", "/google/maps-reviews", fixture("inspect-crawl4ai-maps-reviews.json"), fixture("run-crawl4ai-maps-reviews.json")),
            new MonidReplay.Recording("crawl4ai", "/google/maps-places", fixture("inspect-crawl4ai-maps-places.json"), fixture("run-crawl4ai-maps-reviews.json")),
            new MonidReplay.Recording("litescrape", "/google/gemini", fixture("inspect-litescrape-google-gemini.json"), fixture("model-coffee-melbourne.json")));

    private static MonidToolProvider provider() {
        return MonidToolProvider.builder("replay").receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay(MonidReplay.recordings(RECORDINGS, (method, path, body) -> null)))
                .build();
    }

    @SuppressWarnings("unchecked")
    private static List<String> endpoints(Map<String, Object> discovered) {
        return ((List<Map<String, Object>>) discovered.get("rows")).stream().map(r -> r.get("provider") + " " + r.get("endpoint")).toList();
    }

    @Test
    void discoverListsTheRecordingsThatShareAWordBestFirst() {
        var monid = provider();
        assertEquals(List.of("crawl4ai /google/maps-reviews", "crawl4ai /google/maps-places"),
                endpoints(monid.discover("maps reviews", 10).join()));
        assertEquals("litescrape /google/gemini", endpoints(monid.discover("google maps reviews", 10).join()).get(2), "one shared word ranks last");
        assertEquals(List.of("litescrape /google/gemini"), endpoints(monid.discover("gemini", 10).join()));
        var row = MonidGeneric.map(((List<?>) monid.discover("gemini", 10).join().get("rows")).get(0));
        assertEquals("$0.00015 per call", row.get("price"));
        assertEquals("stable", row.get("status"));
    }

    @Test
    void discoveryFiltersRecordingsBeforeRankingMatches() {
        var send = new MonidReplay.Recording("agentmail", "/send-messages", fixture("inspect-agentmail-send-messages.json"), "{}");
        var resolver = MonidReplay.recordings(List.of(send, RECORDINGS.get(0)), (method, path, body) -> null);
        var http = new MonidReplay(resolver);
        var provider = MonidToolProvider.builder("replay").httpClient(http);
        // The only word match writes, so a read-only search falls back to the remaining recording.
        assertEquals(List.of("crawl4ai /google/maps-reviews"), endpoints(provider.build().discover("send", 10).join()));
        assertEquals(List.of("agentmail /send-messages"), endpoints(provider.allowSideEffects(true).build().discover("send", 10).join()));
    }

    @Test
    void aQueryThatMatchesNothingListsEveryRecording() {
        assertEquals(3, endpoints(provider().discover("stock quotes", 10).join()).size());
    }

    @Test
    void inspectAndRunAnswerForRecordedEndpointsAndTheFallbackForTheRest() {
        var monid = provider();
        assertEquals("$0.00015", MonidPricing.money(((Number) monid.inspect("litescrape", "/google/gemini").join().get("priceUsd")).doubleValue()));
        var run = monid.run("litescrape", "/google/gemini", Map.of("queryParams", Map.of("prompt", "hi"))).join();
        assertTrue(MonidGeneric.text(MonidGeneric.map(run.get("output")).get("text")).startsWith("root = Stack("));
        assertEquals("$0.00015", run.get("cost"));

        var missing = assertThrows(CompletionException.class, () -> monid.inspect("firecrawl", "/scrape").join());
        assertEquals("NOT_FOUND", ((MonidException) missing.getCause()).errorCode());
    }

    @Test
    void eachRunOfAnEndpointIsCountedWithARunIdOfItsOwn() {
        var monid = provider();
        monid.run("litescrape", "/google/gemini", Map.of("queryParams", Map.of("prompt", "one"))).join();
        monid.run("litescrape", "/google/gemini", Map.of("queryParams", Map.of("prompt", "two"))).join();
        assertEquals(2, monid.receipts().size());
        assertNotEquals(monid.receipts().get(0).runId(), monid.receipts().get(1).runId());
        assertEquals(0.0003, monid.spentUsd(), 1e-12);
    }
}
