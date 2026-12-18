package dev.openuifx.examples;

import dev.openuifx.api.ToolProvider;
import dev.openuifx.monid.MonidToolProvider;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Offline replay tools: a session-local notebook for sheets 01-06, and for sheet 07 the paid
 * Monid endpoints answered from replies recorded from the real API, through the same
 * {@link MonidToolProvider} as a live run, receipts included. The free Reddit and YouTube presets
 * replay their recorded JSON through {@link MonidToolProvider#parseAndNormalize}. Never attached
 * to live model-generated views.
 */
final class DemoTools implements ToolProvider {
    private final Map<String, String> notes = new HashMap<>();
    private MonidToolProvider monid;

    @Override public CompletableFuture<?> call(String tool, Map<String, Object> args) {
        Map<String, Object> safe = args != null ? args : Map.of();
        return switch (tool) {
            case "save" -> {
                String sheet = String.valueOf(safe.get("sheet"));
                notes.put(sheet, String.valueOf(safe.get("value")));
                yield CompletableFuture.completedFuture(true);
            }
            case "read" -> {
                String sheet = String.valueOf(safe.get("sheet"));
                yield CompletableFuture.completedFuture(notes.containsKey(sheet)
                        ? "Saved locally · " + notes.get(sheet) : "No entry saved in this session");
            }
            case MonidToolProvider.RUN, MonidToolProvider.INSPECT, MonidToolProvider.DISCOVER, MonidToolProvider.WALLET ->
                    monid().call(tool, safe);
            case "reddit_top" -> CompletableFuture.completedFuture(
                    MonidToolProvider.parseAndNormalize("reddit_top", loadFixture(redditTopFixture(safe.get("subreddit")))));
            case "reddit_post" -> CompletableFuture.completedFuture(
                    MonidToolProvider.parseAndNormalize("reddit_post", loadFixture("reddit-post-java.json")));
            case "youtube_search" -> CompletableFuture.completedFuture(
                    MonidToolProvider.parseAndNormalize("youtube_search", loadFixture("youtube-search-java.json")));
            case "youtube_video" -> CompletableFuture.completedFuture(
                    MonidToolProvider.parseAndNormalize("youtube_video", loadFixture("youtube-video-java.json")));
            default -> null;
        };
    }

    /** The recorded Monid replies, answered at once. Made on first use. */
    MonidToolProvider monid() {
        if (monid == null) monid = MonidSheet.replayProvider(java.time.Duration.ZERO);
        return monid;
    }

    private static String redditTopFixture(Object subredditArg) {
        String sub = subredditArg == null ? "java" : String.valueOf(subredditArg).strip().toLowerCase(Locale.ROOT);
        if (sub.startsWith("/r/")) sub = sub.substring(3);
        else if (sub.startsWith("r/")) sub = sub.substring(2);
        return switch (sub) {
            case "kotlin" -> "reddit-top-kotlin.json";
            case "programming" -> "reddit-top-programming.json";
            default -> "reddit-top-java.json";
        };
    }

    private static String loadFixture(String name) {
        return SheetUI.resource(DemoTools.class, "monid/" + name);
    }
}
