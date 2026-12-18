package dev.openuifx.examples;

import dev.openuifx.api.ToolProvider;
import dev.openuifx.monid.MonidToolProvider;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Offline replay tools: a session-local notebook for sheets 01-06 plus recorded Monid JSON
 * fixtures normalized through {@link MonidToolProvider#parseAndNormalize} for sheet 07.
 * Never attached to live model-generated views.
 */
final class DemoTools implements ToolProvider {
    private final Map<String, String> notes = new HashMap<>();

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
