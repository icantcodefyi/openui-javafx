package dev.openuifx.components.support;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/**
 * What {@link MarkdownBuilder} shows of a string that is still streaming, so an inline marker the
 * model has opened but not closed yet renders as formatting rather than raw text.
 */
final class MarkdownHoldBack {

    private MarkdownHoldBack() {}

    /**
     * What to show of a string while the reply streams. An inline marker that the last block opened
     * and has not closed yet, such as {@code **bold}, {@code `code}, {@code ~~} or {@code [link}, would
     * show as raw text and then snap into formatting when it closes. So the content renders as if
     * the marker were closed, and a marker with no content yet, an unclosed {@code [} and a trailing
     * run of marker characters are hidden. The finished string renders exactly as written.
     */
    static String holdBack(String source, boolean gfm) {
        if (source.isEmpty()) return source;
        String[] lines = source.split("\n", -1);
        // The last block starts after the last blank line outside a fenced code block. An empty
        // last line is the line still being written, not a blank line yet.
        boolean fenced = false;
        int from = 0;
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.startsWith("```")) fenced = !fenced;
            else if (!fenced && trimmed.isEmpty() && i < lines.length - 1) from = i + 1;
        }
        if (fenced) return source;
        MarkdownBlocks.Kind kind = MarkdownBlocks.Kind.BLANK;
        int blockStart = from;
        for (int i = from; i < lines.length; ) {
            MarkdownBlocks.Kind k = MarkdownBlocks.kindAt(lines, i, gfm);
            int next = MarkdownBlocks.blockEnd(lines, i, k, gfm);
            if (k != MarkdownBlocks.Kind.BLANK) {
                kind = k;
                blockStart = i;
            }
            i = next;
        }
        int last = lines.length - 1;
        int lastOffset = source.length() - lines[last].length();
        int regionStart;
        switch (kind) {
            // The lines of a paragraph or quote form one inline run.
            case PARAGRAPH, QUOTE -> {
                regionStart = 0;
                for (int i = 0; i < blockStart; i++) regionStart += lines[i].length() + 1;
            }
            // Each heading and list item is its own run.
            case HEADING, LIST -> regionStart = lastOffset;
            // So is each table cell. The header and the delimiter row are settled.
            case TABLE -> {
                if (last < blockStart + 2) return source;
                regionStart = lastOffset + lastCellStart(lines[last]);
            }
            default -> {
                return source;
            }
        }
        return holdBackInline(source, regionStart, gfm);
    }

    private static int lastCellStart(String row) {
        int start = 0;
        for (int i = 0; i < row.length(); i++) {
            char ch = row.charAt(i);
            if (ch == '\\') i++;
            else if (ch == '|') start = i + 1;
        }
        return Math.min(start, row.length());
    }

    private record Opener(char ch, int pos, int len, Opener previous, Opener same) {}

    // Index the nearest opener of each kind. Even a long series of unmatched closers takes
    // one lookup per marker, and each discarded opener comes off the stack only once.
    private static final class Openers {
        private final Opener[] latest = new Opener['~' + 1];
        private Opener top;

        void push(char ch, int pos, int len) {
            top = latest[ch] = new Opener(ch, pos, len, top, latest[ch]);
        }

        Opener close(char ch) {
            Opener match = latest[ch];
            if (match == null) return null;
            Opener bracket = latest['['];
            if (bracket != null && match.pos() < bracket.pos()) return null;
            while (top != match.previous()) {
                latest[top.ch()] = top.same();
                top = top.previous();
            }
            return match;
        }
    }

    private static String holdBackInline(String s, int from, boolean gfm) {
        int n = s.length();
        // A run of marker characters at the very end may open or close: hide it until the next chunk.
        int end = n;
        while (end > from && isMarkerChar(s.charAt(end - 1), gfm) && !isEscaped(s, end - 1, from)) end--;

        Openers stack = new Openers();
        BitSet hidden = new BitSet();
        Map<Integer, Integer> lastTicks = null;
        int codeOpen = -1;
        int codeRun = 0;
        int parens = 0;
        int i = from;
        while (i < end) {
            char ch = s.charAt(i);
            if (ch == '\\') {
                i += 2;
                continue;
            }
            if (ch == '`') {
                int run = MarkdownInline.runLength(s, i, end);
                int close = lastTicks == null || lastTicks.getOrDefault(run, -1) > i
                        ? MarkdownInline.codeSpanEnd(s, i, end) : -1;
                if (close >= 0) {
                    i = close;
                } else if (i > 0 && Character.isLetterOrDigit(s.charAt(i - 1))) {
                    // An unmatched run inside a word stays literal. Index the remaining runs
                    // once so other unmatched lengths don't each scan the whole tail again.
                    i += run;
                    if (lastTicks == null) lastTicks = lastBacktickRuns(s, i, end);
                } else {
                    codeOpen = i;
                    codeRun = run;
                    break;
                }
                continue;
            }
            if (ch == '[' || (ch == '!' && i + 1 < end && s.charAt(i + 1) == '[')) {
                int len = ch == '!' ? 2 : 1;
                stack.push('[', i, len);
                i += len;
                continue;
            }
            if (ch == ']') {
                // Emphasis left open inside a link label stays literal.
                Opener open = stack.close('[');
                i++;
                if (open == null) continue;
                if (i == end) {
                    // "[label]" may still become a link: hide both brackets for now.
                    hidden.set(open.pos(), open.pos() + open.len());
                    hidden.set(i - 1);
                    break;
                }
                if (s.charAt(i) == '(') {
                    int depth = 0;
                    int j = i;
                    for (; j < end; j++) {
                        char c = s.charAt(j);
                        if (c == '\\') j++;
                        else if (c == '(') depth++;
                        else if (c == ')' && --depth == 0) break;
                    }
                    if (j >= end) {
                        if (open.len() == 2) {
                            // An image waits for its whole URL, so a cut-off address is never requested.
                            end = open.pos();
                            break;
                        }
                        // The URL is still streaming: show the label as a link already.
                        parens = depth;
                        break;
                    }
                    i = j + 1;
                }
                continue;
            }
            if (ch == '*' || ch == '_' || (gfm && ch == '~')) {
                int run = MarkdownInline.runLength(s, i, end);
                int next = i + run;
                if (ch == '~' && run != 2) {
                    i = next;
                    continue;
                }
                char before = i > 0 ? s.charAt(i - 1) : ' ';
                char after = next < end ? s.charAt(next) : ' ';
                boolean leftFlanking = !Character.isWhitespace(after)
                        && (!isPunctuation(after) || Character.isWhitespace(before) || isPunctuation(before));
                boolean rightFlanking = !Character.isWhitespace(before)
                        && (!isPunctuation(before) || Character.isWhitespace(after) || isPunctuation(after));
                boolean canOpen = leftFlanking && (ch != '_' || !rightFlanking || isPunctuation(before));
                boolean canClose = rightFlanking && (ch != '_' || !leftFlanking || isPunctuation(after));
                int left = run;
                while (canClose && left > 0) {
                    Opener open = stack.close(ch);
                    if (open == null) break;
                    if (open.len() > left) stack.push(ch, open.pos(), open.len() - left);
                    left -= open.len();
                }
                // Only a marker at the start of a word is held, so "2*3" streams as written.
                if (left == run && canOpen && !Character.isLetterOrDigit(before)) {
                    stack.push(ch, i, run);
                }
                i = next;
                continue;
            }
            i++;
        }

        StringBuilder suffix = new StringBuilder();
        if (codeOpen >= 0) {
            if (s.substring(codeOpen + codeRun, end).isBlank()) hidden.set(codeOpen, codeOpen + codeRun);
            else suffix.append("`".repeat(codeRun));
        }
        suffix.append(")".repeat(parens));
        // Walk backwards only once, skipping hidden markers and whitespace. A marker with
        // no visible content of its own must also stay hidden from its enclosing span.
        int visibleEnd = end;
        for (Opener open = stack.top; open != null; open = open.previous()) {
            while (visibleEnd > from && (hidden.get(visibleEnd - 1)
                    || Character.isWhitespace(s.charAt(visibleEnd - 1)))) visibleEnd--;
            if (open.ch() == '[' || visibleEnd <= open.pos() + open.len()) {
                hidden.set(open.pos(), open.pos() + open.len());
            } else {
                suffix.append(String.valueOf(open.ch()).repeat(open.len()));
            }
        }
        if (hidden.isEmpty() && end == n && suffix.isEmpty()) return s;
        // Close before trailing whitespace, where a closing marker can still close.
        int close = end;
        while (close > from && Character.isWhitespace(s.charAt(close - 1))) close--;
        StringBuilder out = new StringBuilder(end + suffix.length());
        int copied = 0;
        for (int start = hidden.nextSetBit(0); start >= 0; start = hidden.nextSetBit(copied)) {
            out.append(s, copied, start);
            copied = hidden.nextClearBit(start);
        }
        return out.append(s, copied, close).append(suffix).append(s, close, end).toString();
    }

    private static Map<Integer, Integer> lastBacktickRuns(String s, int from, int end) {
        Map<Integer, Integer> positions = new HashMap<>();
        for (int i = from; i < end; ) {
            int start = s.indexOf('`', i);
            if (start < 0 || start >= end) break;
            int length = MarkdownInline.runLength(s, start, end);
            positions.put(length, start);
            i = start + length;
        }
        return positions;
    }

    private static boolean isMarkerChar(char ch, boolean gfm) {
        return ch == '*' || ch == '_' || ch == '`' || (gfm && ch == '~');
    }

    private static boolean isEscaped(String s, int index, int from) {
        int slashes = 0;
        for (int i = index - 1; i >= from && s.charAt(i) == '\\'; i--) slashes++;
        return slashes % 2 == 1;
    }

    private static boolean isPunctuation(char ch) {
        return switch (Character.getType(ch)) {
            case Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
                 Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
                 Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL,
                 Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL -> true;
            default -> false;
        };
    }
}
