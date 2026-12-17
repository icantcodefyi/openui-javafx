package dev.openuifx.monid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live integration check against Monid's free {@code sft} gateway.
 * Runs only when {@code MONID_API_KEY} is set in the environment; skipped otherwise.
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
}
