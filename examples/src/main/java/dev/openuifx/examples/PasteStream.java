package dev.openuifx.examples;

/** Paces a pasted program into chunks of a set size at a set number of characters per second. */
final class PasteStream {
    /** A frame that arrives late catches up on at most this much time. */
    private static final double MAX_LAG_SECONDS = .25;

    private final String text;
    private int cursor, chunk, rate;
    private double credit;
    private long last;
    private boolean started;

    PasteStream(String text, int chunk, int rate) {
        this.text = text;
        pace(chunk, rate);
        credit = this.chunk; // The first chunk leaves at once.
    }

    void pace(int chunk, int rate) {
        this.chunk = Math.max(1, chunk);
        this.rate = Math.max(1, rate);
    }

    /** Earns characters for the time since the previous call. */
    void tick(long now) {
        if (started) {
            double earned = (now - last) / 1e9 * rate;
            credit = Math.min(credit + earned, Math.max(chunk, rate * MAX_LAG_SECONDS));
        }
        started = true;
        last = now;
    }

    /** The next chunk that is due, or null. A chunk never splits a surrogate pair. */
    String next() {
        if (done()) return null;
        int end = Math.min(text.length(), cursor + chunk);
        if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end++;
        if (credit < end - cursor) return null;
        credit -= end - cursor;
        String piece = text.substring(cursor, end);
        cursor = end;
        return piece;
    }

    boolean done() { return cursor == text.length(); }
    String sent() { return text.substring(0, cursor); }
    String text() { return text; }
    double fraction() { return text.isEmpty() ? 1 : (double) cursor / text.length(); }
}
