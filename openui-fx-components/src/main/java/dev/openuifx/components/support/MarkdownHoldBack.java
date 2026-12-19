package dev.openuifx.components.support;

import java.util.ArrayList;
import java.util.List;

/**
 * What {@link MarkdownBuilder} shows of a string that is still streaming, so an inline marker the
 * model has opened but not closed yet renders as formatting rather than raw text.
 */
final class MarkdownHoldBack {

    /** How far back from the end of an unfinished string an unclosed marker is still held. */
    private static final int HOLD_LIMIT = 256;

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

    private record Opener(char ch, int pos, int len) {}

    private static String holdBackInline(String s, int from, boolean gfm) {
        int n = s.length();
        // A run of marker characters at the very end may open or close: hide it until the next chunk.
        int end = n;
        while (end > from && isMarkerChar(s.charAt(end - 1), gfm) && !isEscaped(s, end - 1, from)) end--;

        List<Opener> stack = new ArrayList<>();
        List<int[]> hidden = new ArrayList<>();
        int codeOpen = -1;
        int codeRun = 0;
        int parens = 0;
        int i = from;
        scan:
        while (i < end) {
            char ch = s.charAt(i);
            if (ch == '\\') {
                i += 2;
                continue;
            }
            if (ch == '`') {
                int run = MarkdownInline.runLength(s, i, end);
                int close = MarkdownInline.codeSpanEnd(s, i, end);
                if (close >= 0) {
                    i = close;
                } else if (i > 0 && Character.isLetterOrDigit(s.charAt(i - 1))) {
                    i += run; // As for emphasis, a backtick inside a word streams as written.
                } else {
                    codeOpen = i;
                    codeRun = run;
                    break;
                }
                continue;
            }
            if (ch == '[' || (ch == '!' && i + 1 < end && s.charAt(i + 1) == '[')) {
                int len = ch == '!' ? 2 : 1;
                stack.add(new Opener('[', i, len));
                i += len;
                continue;
            }
            if (ch == ']') {
                int bracket = stack.size() - 1;
                while (bracket >= 0 && stack.get(bracket).ch() != '[') bracket--;
                i++;
                if (bracket < 0) continue;
                Opener open = stack.get(bracket);
                // Emphasis left open inside a link label stays literal.
                stack.subList(bracket, stack.size()).clear();
                if (i == end) {
                    // "[label]" may still become a link: hide both brackets for now.
                    hidden.add(new int[]{open.pos(), open.len()});
                    hidden.add(new int[]{i - 1, 1});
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
                if (canClose) {
                    for (int k = stack.size() - 1; k >= 0 && left > 0; k--) {
                        Opener open = stack.get(k);
                        if (open.ch() == '[') break;
                        if (open.ch() != ch) continue;
                        stack.subList(k, stack.size()).clear();
                        if (open.len() > left) {
                            stack.add(new Opener(ch, open.pos(), open.len() - left));
                            left = 0;
                        } else {
                            left -= open.len();
                        }
                    }
                }
                // Only a marker at the start of a word is held, so "2*3" streams as written.
                if (left == run && canOpen && !Character.isLetterOrDigit(before)) {
                    stack.add(new Opener(ch, i, run));
                }
                i = next;
                continue;
            }
            i++;
        }

        StringBuilder suffix = new StringBuilder();
        int limit = n - HOLD_LIMIT;
        if (codeOpen >= 0) {
            if (s.substring(codeOpen + codeRun, end).isBlank()) hidden.add(new int[]{codeOpen, codeRun});
            else if (codeOpen >= limit) suffix.append("`".repeat(codeRun));
        }
        suffix.append(")".repeat(parens));
        for (int k = stack.size() - 1; k >= 0; k--) {
            Opener open = stack.get(k);
            if (open.ch() == '[') {
                hidden.add(new int[]{open.pos(), open.len()});
            } else if (open.pos() >= limit) {
                if (showsAfter(s, open.pos() + open.len(), end, hidden)) {
                    suffix.append(String.valueOf(open.ch()).repeat(open.len()));
                } else {
                    hidden.add(new int[]{open.pos(), open.len()});
                }
            }
        }
        if (hidden.isEmpty() && end == n && suffix.isEmpty()) return s;
        // Close before trailing whitespace, where a closing marker can still close.
        int close = end;
        while (close > from && Character.isWhitespace(s.charAt(close - 1))) close--;
        hidden.add(new int[]{close, 0});
        hidden.sort((a, b) -> Integer.compare(a[0], b[0]));
        StringBuilder out = new StringBuilder(end + suffix.length());
        int copied = 0;
        for (int[] range : hidden) {
            out.append(s, copied, range[0]);
            if (range[1] == 0) out.append(suffix);
            copied = range[0] + range[1];
        }
        return out.append(s, copied, end).toString();
    }

    /** Whether anything visible remains between {@code start} and {@code end}. */
    private static boolean showsAfter(String s, int start, int end, List<int[]> hidden) {
        outer:
        for (int i = start; i < end; i++) {
            if (Character.isWhitespace(s.charAt(i))) continue;
            for (int[] range : hidden) {
                if (i >= range[0] && i < range[0] + range[1]) continue outer;
            }
            return true;
        }
        return false;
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
