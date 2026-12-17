package dev.openuifx.adapter;

import dev.openuifx.ResponseBundle;

/**
 * The program of a response as it streams: what {@link ResponseBundle#parse} (and through it
 * {@link dev.openuifx.OpenUIMessage}) selects, namely the latest content section without its
 * context, end, or scripts trailers. Script bodies are never evaluated.
 * <p>
 * Decoding every prefix in full would cost time proportional to the response on every chunk.
 * Decoding starts at the latest content header instead, and while the visible program is an
 * unbroken run of the response that reaches its end, a chunk only extends that run.
 */
final class ResponseContent {
    private static final String PREFIX = "]]>openui:";
    private static final String CONTENT = PREFIX + "content";
    private static final String MARK = "]]>";

    private final StringBuilder raw = new StringBuilder();
    /** Whether the response contains a marker sequence, so it may have sections. */
    private boolean framed;
    /** Start of the latest content header, or 0. Decoding from it gives the same program. */
    private int attempt;
    /** A later content header whose line is unfinished, or -1. */
    private int pending = -1;
    /** Start of the program after that header, or -1 while the header line is unfinished. */
    private int body;
    /** Whether a marker sequence follows {@link #body}, so the section may end there. */
    private boolean marked;
    private int start, end;
    private String content;

    /** Decodes a complete response. */
    static String program(String response) {
        return response.contains(MARK) ? ResponseBundle.parse(response, false).program() : response;
    }

    /**
     * Appends a chunk. Returns true when the program is the run {@link #start()} to
     * {@link #end()} of {@link #raw()}; otherwise {@link #content()} holds it.
     */
    boolean push(String delta) {
        int old = raw.length();
        raw.append(delta);
        boolean unframed = !framed;
        if (unframed) {
            framed = raw.indexOf(MARK, Math.max(0, old - MARK.length() + 1)) >= 0;
            if (!framed) return run(0);
        }
        // A header counts once its line is complete. Until then the message holds it back
        // and the previous section stays visible.
        int previous = attempt;
        if (pending >= 0 && raw.indexOf("\n", pending) >= 0) {
            attempt = pending;
            pending = -1;
        }
        for (int at = raw.indexOf(CONTENT, Math.max(Math.max(attempt, pending) + 1, old - CONTENT.length()));
             at >= 0; at = raw.indexOf(CONTENT, at + 1)) {
            if (!header(at)) continue;
            if (raw.indexOf("\n", at) >= 0) {
                attempt = at;
                pending = -1;
            } else pending = at;
        }
        if (unframed || attempt != previous || body < 0) {
            body = 0;
            // At the start of the response a header may still be arriving.
            if (startsWith(attempt) && (attempt + CONTENT.length() == raw.length() || header(attempt))) {
                int newline = raw.indexOf("\n", attempt);
                body = newline < 0 ? -1 : newline + 1;
            }
            marked = body < 0 || raw.indexOf(MARK, body) >= 0;
        } else if (!marked) {
            marked = raw.indexOf(MARK, Math.max(body, old - MARK.length() + 1)) >= 0;
        }
        if (!marked) return run(body);
        content = ResponseBundle.parse(raw.substring(attempt), true).program();
        return false;
    }

    private boolean startsWith(int at) {
        if (raw.length() - at < CONTENT.length()) return false;
        for (int i = 0; i < CONTENT.length(); i++) if (raw.charAt(at + i) != CONTENT.charAt(i)) return false;
        return true;
    }

    /** A content header as {@code OpenUIMessage} reads one: followed by attributes or a line break. */
    private boolean header(int at) {
        int next = at + CONTENT.length();
        if (next >= raw.length()) return false;
        char c = raw.charAt(next);
        return c == '?' || c == '\n' || c == '\r';
    }

    /**
     * The program runs from {@code from} to the end, except for a last line that may still
     * become a marker. That line is held back; the line break before it is kept, so the run
     * keeps growing instead of shrinking when the line turns out to be program text.
     */
    private boolean run(int from) {
        start = from;
        end = raw.length();
        for (int i = end - 1; i >= from && end - i <= PREFIX.length(); i--) {
            if (raw.charAt(i) == '\n') {
                if (PREFIX.startsWith(raw.substring(i + 1))) end = i + 1;
                return true;
            }
        }
        if (raw.length() - from <= PREFIX.length() && PREFIX.startsWith(raw.substring(from))) end = from;
        return true;
    }

    /** The complete response decoded, once nothing more will arrive. */
    String finish() {
        return framed ? ResponseBundle.parse(raw.substring(attempt), false).program() : raw.toString();
    }

    /** Start of the content section shown; it moves when a retry section begins. */
    int attempt() { return attempt; }
    CharSequence raw() { return raw; }
    int start() { return start; }
    int end() { return end; }
    String content() { return content; }
}
