package dev.openuifx.adapter;

import java.util.regex.Pattern;

/** Select the visible program from a stored message. Script bodies are never evaluated. */
final class ResponseContent {
    private static final String PREFIX = "]]>openui:";
    private static final String CONTENT = PREFIX + "content";
    private static final Pattern HEADER = Pattern.compile("]]>openui:content(?:\\?[^\\r\\n]*)?(?:\\r?\\n|\\z)");

    private ResponseContent() {}

    static boolean possibleHeader(String text) {
        String start = text.stripLeading();
        return CONTENT.startsWith(start) || start.startsWith(CONTENT);
    }

    static String program(String raw, boolean streaming) {
        if (!possibleHeader(raw)) return raw;
        String source = raw.stripLeading();
        if (source.isEmpty()) return raw;
        if (streaming && CONTENT.startsWith(source)) return "";
        var headers = HEADER.matcher(source);
        if (!headers.lookingAt()) return raw;

        // A retry can follow a cut-off string without a separating newline.
        int start = headers.end();
        while (headers.find()) start = headers.end();
        int end = source.length();
        for (int line = start; line < end;) {
            if (source.startsWith(PREFIX, line)
                    || (streaming && end - line < PREFIX.length() && PREFIX.startsWith(source.substring(line)))) {
                end = line;
                if (end > start && source.charAt(end - 1) == '\n') end--;
                if (end > start && source.charAt(end - 1) == '\r') end--;
                break;
            }
            int newline = source.indexOf('\n', line);
            if (newline < 0) break;
            line = newline + 1;
        }
        return source.substring(start, end);
    }
}
