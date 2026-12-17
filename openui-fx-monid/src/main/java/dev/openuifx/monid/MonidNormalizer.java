package dev.openuifx.monid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Normalizes Monid {@code sft} provider outputs into flat, table- and chart-friendly maps
 * so OpenUI Lang expressions can pluck columns directly (e.g. {@code posts.rows.upvotes}).
 */
final class MonidNormalizer {
    private static final int SHORT_TITLE_LIMIT = 24;
    private static final int TEXT_EXCERPT_LIMIT = 320;

    private MonidNormalizer() {}

    static Map<String, Object> normalize(String tool, Object rawOutput, Map<String, Object> requestBody) {
        return switch (tool) {
            case "reddit_top" -> normalizeRedditPosts(rawOutput, str(requestBody.get("subreddit"), ""),
                    str(requestBody.get("sort"), "top"), null);
            case "reddit_search" -> normalizeRedditPosts(rawOutput, null, null, str(requestBody.get("query"), ""));
            case "reddit_post" -> normalizeRedditPost(rawOutput);
            case "reddit_comments" -> normalizeRedditComments(rawOutput);
            case "youtube_search" -> normalizeYouTubeSearch(rawOutput, str(requestBody.get("query"), ""));
            case "youtube_video" -> normalizeYouTubeVideo(rawOutput);
            default -> throw new MonidException(0, "UNKNOWN_TOOL", "Unknown Monid tool: " + tool);
        };
    }

    private static Map<String, Object> normalizeRedditPosts(
            Object rawOutput,
            String fallbackSubreddit,
            String sort,
            String fallbackQuery
    ) {
        Map<String, Object> obj = asMap(rawOutput);
        List<Object> items = listField(obj, "posts", rawOutput instanceof List<?> l ? l : List.of());
        String subreddit = firstNonBlank(str(obj.get("subreddit"), null), fallbackSubreddit);
        String query = firstNonBlank(str(obj.get("query"), null), fallbackQuery);

        List<Map<String, Object>> rows = new ArrayList<>(items.size());
        Map<String, Integer> seenLabels = new HashMap<>();
        int rank = 1;
        for (Object entry : items) {
            Map<String, Object> post = asMap(entry);
            String title = str(post.get("title"), "");
            String postedAt = str(post.get("postedAt"), "");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("rank", rank++);
            row.put("id", str(post.get("id"), ""));
            row.put("title", title);
            row.put("shortTitle", uniqueShortLabel(title, seenLabels));
            row.put("subreddit", firstNonBlank(str(post.get("subreddit"), null), subreddit, ""));
            row.put("author", extractHandle(post.get("author")));
            row.put("upvotes", num(post.get("likes"), 0));
            row.put("comments", num(post.get("comments"), 0));
            row.put("postedAt", postedAt);
            row.put("date", isoDate(postedAt));
            row.put("url", str(post.get("url"), ""));
            row.put("text", truncate(str(post.get("text"), ""), TEXT_EXCERPT_LIMIT));
            rows.add(Collections.unmodifiableMap(row));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        if (subreddit != null && !subreddit.isEmpty()) result.put("subreddit", subreddit);
        if (sort != null && !sort.isEmpty()) result.put("sort", sort);
        if (query != null && !query.isEmpty()) result.put("query", query);
        result.put("count", rows.size());
        result.put("rows", Collections.unmodifiableList(rows));
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, Object> normalizeRedditPost(Object rawOutput) {
        Map<String, Object> post = asMap(rawOutput);
        String title = str(post.get("title"), "");
        String postedAt = str(post.get("postedAt"), "");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", str(post.get("id"), ""));
        result.put("title", title);
        result.put("subreddit", str(post.get("subreddit"), ""));
        result.put("author", extractHandle(post.get("author")));
        result.put("upvotes", num(post.get("likes"), 0));
        result.put("upvoteRatio", ratio(post.get("upvoteRatio")));
        result.put("comments", num(post.get("comments"), 0));
        result.put("postedAt", postedAt);
        result.put("date", isoDate(postedAt));
        result.put("url", str(post.get("url"), ""));
        result.put("text", str(post.get("text"), ""));
        result.put("thumbnailUrl", str(post.get("thumbnailUrl"), ""));
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, Object> normalizeRedditComments(Object rawOutput) {
        Map<String, Object> obj = asMap(rawOutput);
        List<Object> items = listField(obj, "comments", rawOutput instanceof List<?> l ? l : List.of());
        List<Map<String, Object>> rows = new ArrayList<>(items.size());
        for (Object entry : items) {
            Map<String, Object> comment = asMap(entry);
            String postedAt = str(comment.get("postedAt"), "");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", str(comment.get("id"), ""));
            row.put("author", extractHandle(comment.get("author")));
            row.put("text", truncate(str(comment.get("text"), ""), TEXT_EXCERPT_LIMIT));
            row.put("upvotes", num(comment.get("likes"), 0));
            row.put("replies", num(comment.get("replies"), 0));
            row.put("depth", num(comment.get("depth"), 0));
            row.put("postedAt", postedAt);
            row.put("date", isoDate(postedAt));
            rows.add(Collections.unmodifiableMap(row));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", rows.size());
        result.put("rows", Collections.unmodifiableList(rows));
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, Object> normalizeYouTubeSearch(Object rawOutput, String fallbackQuery) {
        Map<String, Object> obj = asMap(rawOutput);
        List<Object> items = listField(obj, "videos", rawOutput instanceof List<?> l ? l : List.of());
        String query = firstNonBlank(str(obj.get("query"), null), fallbackQuery, "");

        List<Map<String, Object>> rows = new ArrayList<>(items.size());
        Map<String, Integer> seenLabels = new HashMap<>();
        int rank = 1;
        for (Object entry : items) {
            Map<String, Object> video = asMap(entry);
            Map<String, Object> row = new LinkedHashMap<>(normalizeYouTubeVideoFields(video));
            row.put("rank", rank++);
            row.put("shortTitle", uniqueShortLabel(str(video.get("title"), ""), seenLabels));
            rows.add(Collections.unmodifiableMap(row));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("query", query);
        result.put("count", rows.size());
        result.put("rows", Collections.unmodifiableList(rows));
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, Object> normalizeYouTubeVideo(Object rawOutput) {
        return Collections.unmodifiableMap(normalizeYouTubeVideoFields(asMap(rawOutput)));
    }

    private static Map<String, Object> normalizeYouTubeVideoFields(Map<String, Object> video) {
        String postedAt = str(video.get("postedAt"), "");
        int durationSeconds = num(video.get("durationSeconds"), 0);
        String channel = extractChannel(video.get("channel"));
        String author = extractHandle(video.get("author"));
        if (channel.isEmpty()) channel = author;

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", str(video.get("id"), ""));
        row.put("title", str(video.get("title"), ""));
        row.put("channel", channel);
        row.put("author", author.isEmpty() ? channel : author);
        row.put("views", numLong(video.get("views"), 0L));
        row.put("likes", num(video.get("likes"), 0));
        row.put("comments", num(video.get("comments"), 0));
        row.put("durationSeconds", durationSeconds);
        row.put("duration", formatDuration(durationSeconds));
        row.put("postedAt", postedAt);
        row.put("date", isoDate(postedAt));
        row.put("url", str(video.get("url"), ""));
        row.put("thumbnailUrl", str(video.get("thumbnailUrl"), ""));
        row.put("text", truncate(str(video.get("text"), ""), TEXT_EXCERPT_LIMIT));
        return row;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> listField(Map<String, Object> obj, String key, List<?> fallback) {
        Object candidate = obj.get(key);
        if (candidate instanceof List<?> l) return (List<Object>) l;
        Object items = obj.get("items");
        if (items instanceof List<?> l) return (List<Object>) l;
        return (List<Object>) fallback;
    }

    private static String extractHandle(Object author) {
        if (author instanceof String s) return s.strip();
        if (author instanceof Map<?, ?> m) {
            String handle = str(m.get("handle"), null);
            String display = str(m.get("displayName"), null);
            return firstNonBlank(handle, display, "unknown");
        }
        return "unknown";
    }

    private static String extractChannel(Object channel) {
        if (channel instanceof String s) return s.strip();
        if (channel instanceof Map<?, ?> m) {
            return firstNonBlank(str(m.get("name"), null), str(m.get("handle"), null), "");
        }
        return "";
    }

    private static String str(Object value, String fallback) {
        if (value == null) return fallback;
        String s = String.valueOf(value);
        return s.isBlank() && fallback != null ? fallback : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
    }

    private static int num(Object value, int fallback) {
        if (value instanceof Number n) {
            double d = n.doubleValue();
            if (Double.isFinite(d)) return (int) Math.round(d);
        }
        return fallback;
    }

    private static long numLong(Object value, long fallback) {
        if (value instanceof Number n) {
            double d = n.doubleValue();
            if (Double.isFinite(d)) return Math.round(d);
        }
        return fallback;
    }

    private static double ratio(Object value) {
        if (value instanceof Number n && Double.isFinite(n.doubleValue())) {
            return Math.round(n.doubleValue() * 1000.0) / 1000.0;
        }
        return 0.0;
    }

    private static String isoDate(String isoTimestamp) {
        if (isoTimestamp == null || isoTimestamp.length() < 10) return "";
        return isoTimestamp.substring(0, 10);
    }

    static String formatDuration(int seconds) {
        if (seconds <= 0) return "0:00";
        int hrs = seconds / 3600;
        int mins = (seconds % 3600) / 60;
        int secs = seconds % 60;
        return hrs > 0
                ? String.format("%d:%02d:%02d", hrs, mins, secs)
                : String.format("%d:%02d", mins, secs);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.isEmpty()) return "";
        String singleLine = text.replaceAll("\\s+", " ").strip();
        if (singleLine.length() <= maxLen) return singleLine;
        int cut = singleLine.lastIndexOf(' ', maxLen - 1);
        if (cut < maxLen / 2) cut = maxLen - 1;
        return singleLine.substring(0, cut).stripTrailing() + "…";
    }

    private static String uniqueShortLabel(String title, Map<String, Integer> seen) {
        String base = truncate(title == null || title.isBlank() ? "Untitled" : title, SHORT_TITLE_LIMIT);
        int count = seen.merge(base, 1, Integer::sum);
        return count == 1 ? base : base + " (" + count + ")";
    }
}
