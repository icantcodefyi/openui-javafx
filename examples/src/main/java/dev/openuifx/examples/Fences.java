package dev.openuifx.examples;

import java.util.regex.Pattern;

/**
 * Strips the Markdown fence a model may wrap around OpenUI Lang, one stream prefix at a time.
 * The result for a prefix is always a prefix of the result for any longer stream, so the
 * difference between two successive calls is a safe delta.
 */
final class Fences {
    /** A fence line such as {@code ```openui}: backticks and an optional language tag, nothing else. */
    private static final Pattern OPENING = Pattern.compile("```[\\w-]*[ \\t\\r]*");

    private Fences() {}

    static String clean(String raw, boolean finished) {
        String text = raw.stripLeading();
        if (!finished && "```".startsWith(text)) return "";
        if (text.startsWith("```")) {
            int newline = text.indexOf('\n');
            if (newline < 0 && !finished) return "";
            if (OPENING.matcher(newline < 0 ? text : text.substring(0, newline)).matches())
                text = newline < 0 ? "" : text.substring(newline + 1);
        }
        // Trailing whitespace and backticks may be the start of the closing fence. Hold them
        // back until more program text proves otherwise or the stream ends.
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '`' || Character.isWhitespace(text.charAt(end - 1)))) end--;
        if (!finished || text.substring(end).contains("```")) return text.substring(0, end);
        return text.stripTrailing();
    }
}
