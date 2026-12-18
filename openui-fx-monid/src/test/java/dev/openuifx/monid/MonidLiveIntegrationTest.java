package dev.openuifx.monid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live integration check against Monid. Runs only when {@code MONID_API_KEY} is set; skipped
 * otherwise. The free calls always run; the one paid run, about $0.00014, also needs
 * {@code MONID_LIVE_PAID=1}.
 */
@EnabledIfEnvironmentVariable(named = "MONID_API_KEY", matches = ".+")
class MonidLiveIntegrationTest {

    @Test
    @SuppressWarnings("unchecked")
    void fetchesLiveSubredditTopPostsThroughMonid() {
        MonidToolProvider provider = MonidToolProvider.fromEnv().orElseThrow();
        Map<String, Object> first = (Map<String, Object>) provider.call(
                "reddit_top", Map.of("subreddit", "java", "sort", "top", "postedWithin", "this-month", "limit", 5)).join();

        assertEquals("java", first.get("subreddit"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) first.get("rows");
        assertNotNull(rows);
        assertFalse(rows.isEmpty(), "Expected live posts from r/java");
        Map<String, Object> top = rows.get(0);
        assertFalse(String.valueOf(top.get("title")).isBlank());
        assertFalse(String.valueOf(top.get("author")).isBlank());
        assertInstanceOf(Integer.class, top.get("upvotes"));
        assertInstanceOf(Integer.class, top.get("comments"));

        // Second identical call should be served from in-memory cache without a network round-trip.
        Map<String, Object> cached = (Map<String, Object>) provider.call(
                "reddit_top", Map.of("subreddit", "java", "sort", "top", "postedWithin", "this-month", "limit", 5)).join();
        assertSame(first, cached);
    }

    @Test
    @SuppressWarnings("unchecked")
    void discoversAndInspectsAnEndpointAndReadsTheWallet() {
        MonidToolProvider provider = MonidToolProvider.fromEnv().orElseThrow();
        var found = (Map<String, Object>) provider.call("monid_discover", Map.of("query", "google maps reviews", "limit", 5.0)).join();
        var rows = (List<Map<String, Object>>) found.get("rows");
        assertFalse(rows.isEmpty(), "Expected endpoints for google maps reviews");
        assertTrue(rows.stream().allMatch(r -> !String.valueOf(r.get("price")).isBlank()));

        var info = provider.inspect("crawl4ai", "/google/maps-reviews").join();
        var fields = (List<Map<String, Object>>) info.get("fields");
        assertTrue(fields.stream().anyMatch(f -> "place".equals(f.get("name")) && Boolean.TRUE.equals(f.get("required"))));

        var wallet = provider.wallet().join();
        assertInstanceOf(Double.class, wallet.get("balance"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MONID_LIVE_PAID", matches = "1")
    @SuppressWarnings("unchecked")
    void runsOnePaidCallAndBillsItOnTheReceipt() {
        MonidToolProvider provider = MonidToolProvider.builder(System.getenv(MonidToolProvider.ENV_API_KEY))
                .receiptExecutor(Runnable::run).sessionBudget(0.001).build();
        var receipts = new java.util.ArrayList<MonidReceipt>();
        provider.addReceiptListener(receipts::add);
        var result = provider.run("crawl4ai", "/google/maps-reviews",
                Map.of("place", "ChIJ3S-JXmauEmsRUcIaWtf4MzE", "limit", 3.0)).join();
        assertFalse(((List<?>) result.get("rows")).isEmpty());
        assertEquals(1, receipts.size());
        MonidReceipt receipt = receipts.get(0);
        assertEquals("COMPLETED", receipt.status());
        assertTrue(receipt.costUsd() > 0 && receipt.costUsd() <= 0.0002, receipt.toString());
        assertFalse(receipt.runId().isBlank());
        assertEquals(receipt.costUsd(), provider.spentUsd(), 1e-12);
    }
}
