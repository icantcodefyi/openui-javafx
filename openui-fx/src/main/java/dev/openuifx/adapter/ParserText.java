package dev.openuifx.adapter;

/**
 * The text the parser reads, made from the text as written, one appended chunk at a time.
 *
 * <p>Three inputs that lang-core 1.3.0 misreads are rewritten on the way. {@link TailScanner} reads
 * what this class writes, and this class asks it where a character is: in a double-quoted string,
 * in a comment, at statement level.
 * <ul>
 * <li>A raw control character, such as a line break, inside a double-quoted string. §1.4 allows raw
 * line breaks in strings, but the lexer decodes a string with {@code JSON.parse}, which rejects
 * them, and then keeps the whole string as written, escapes included. When the string's escapes
 * are all valid JSON escapes, its raw control characters are written as their escapes, so the
 * escapes decode. When it holds an escape that is not valid, such as {@code \d}, the parser keeps
 * it as written whatever is done, so its raw characters pass through unchanged and the string
 * reads exactly as the parser alone reads it. A backslash before a raw control character is such
 * an escape. The decision is per string and needs its escapes: a string whose raw characters
 * were written before an escape that decides otherwise arrived is written again, see
 * {@link #append}. A string with no complete escape reads the same either way, and its raw
 * characters pass through.</li>
 * <li>An exponent marker at the very end of a streamed text, as in {@code 1e} or {@code 1e-}, which
 * may still become {@code 1e3}. The lexer reads {@code 1e} as NaN, so the marker, and a sign after
 * it, wait for the next character, and the prefix reads the number before them, as JavaScript's
 * {@code parseFloat} does. A marker that a character other than a digit follows is written as it
 * was, so {@code 1e-x} and the key {@code 1e} read as the parser reads them, and so does a marker
 * at the end of a finished text (see {@link #finish}).</li>
 * <li>Line breaks and comment lines after a statement-level ternary's {@code :}, before its first
 * operand. §1.4 keeps the ternary open until that operand, but lang-core's statement splitter ends
 * the statement at the line break. They become spaces. A fence line that follows keeps them.</li>
 * </ul>
 * Raw whitespace at the end of an open string, an exponent marker and the breaks after a
 * {@code :} wait for the next character, so the end of a stream never shows them. A finished text
 * writes a waiting exponent marker as it was.
 */
final class ParserText {
    /** How a double-quoted string's raw control characters are written. */
    private static final int UNDECIDED = 0, ESCAPED = 1, RAW = 2;

    private final TailScanner scanner;
    private final StringBuilder source = new StringBuilder();
    /** Characters of the written text read. */
    private int consumed;
    private boolean rebuilding, rewind;

    /**
     * Where the written text and the parser's text correspond: after {@code markText[i]} written
     * characters, the parser's text was {@code markSource[i]} long, and the two grow together until
     * the next mark.
     */
    private int[] markSource = new int[16], markText = new int[16];
    private int marks, delta;

    private final StringBuilder exponentTail = new StringBuilder();
    /** Whether the number being read already has an exponent, so a further {@code e} starts a name. */
    private boolean exponentRead;

    /** Whether a statement-level ternary's {@code :} has no operand after it yet. */
    private boolean branchOpen;
    /** What came after that {@code :}, as written and with line breaks and comments as spaces. */
    private final StringBuilder breakTail = new StringBuilder(), breakSpaces = new StringBuilder();
    private boolean tailComment, tailSlash;

    /** Whether the scanner is in a double-quoted string, outside a script block. */
    private boolean inString;
    private int mode;
    private boolean looked, rawWritten, escapedWritten;
    /** -1 outside an escape, 0 after a backslash, 1 to 4 after {@code \}{@code u} and that many minus one hex digits. */
    private int escape = -1;
    /** Raw whitespace control characters at the end of an open string, written once more of it arrives. */
    private final StringBuilder stringTail = new StringBuilder();

    ParserText(TailScanner scanner) {
        this.scanner = scanner;
        reset();
    }

    /** The parser's text for a whole written text. */
    static String of(String text) {
        var parsed = new ParserText(new TailScanner());
        parsed.append(text, 0);
        parsed.finish();
        return text.contentEquals(parsed.source) ? text : parsed.source.toString();
    }

    CharSequence source() { return source; }

    int length() { return source.length(); }

    void reset() {
        scanner.reset();
        source.setLength(0);
        consumed = 0;
        marks = 1;
        markSource[0] = 0;
        markText[0] = 0;
        delta = 0;
        exponentTail.setLength(0);
        exponentRead = false;
        branchOpen = false;
        breakTail.setLength(0);
        breakSpaces.setLength(0);
        tailComment = false;
        tailSlash = false;
        inString = false;
        stringTail.setLength(0);
        escape = -1;
        mode = UNDECIDED;
    }

    /**
     * Reads the characters of {@code written}, the whole text written so far, after those already
     * read. Returns -1, or, when a string's raw characters must be written again, the offset in the
     * new parser's text that corresponds to {@code shown} in the old one. The parser's text is then
     * made again from the start, and a parser that read the old one must read it from the start too.
     * Each string is written again at most twice, so this stays rare: it takes a string with raw
     * control characters whose first escape, or first invalid escape, arrives in a later chunk.
     */
    int append(CharSequence written, int shown) {
        rewind = false;
        for (int k = consumed; k < written.length(); k++) {
            read(written, k);
            consumed = k + 1;
            mark();
            if (rewind) {
                int at = textOffset(shown);
                reset();
                rebuilding = true;
                for (int j = 0; j < written.length(); j++) {
                    read(written, j);
                    consumed = j + 1;
                    mark();
                }
                rebuilding = false;
                return sourceOffset(at);
            }
        }
        return -1;
    }

    /**
     * The written text is finished: an exponent marker that waits at its end is written as it was,
     * so a finished text reads as the parser alone reads it.
     */
    void finish() {
        if (exponentTail.isEmpty()) return;
        for (int j = 0; j < exponentTail.length(); j++) emit(exponentTail.charAt(j));
        exponentTail.setLength(0);
        mark();
    }

    /** The parser's text length after the first {@code text} written characters. */
    int sourceOffset(int text) {
        int i = last(markText, Math.min(text, consumed));
        return markSource[i] + Math.min(text, consumed) - markText[i];
    }

    /** The most written characters whose parser's text is at most {@code source} long. */
    int textOffset(int source) {
        int i = last(markSource, source);
        int text = markText[i] + source - markSource[i];
        return Math.min(text, i + 1 < marks ? markText[i + 1] - 1 : consumed);
    }

    /** The last mark whose offset in {@code offsets} is at most {@code at}. */
    private int last(int[] offsets, int at) {
        int lo = 0, hi = marks - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (offsets[mid] <= at) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    private void mark() {
        int now = source.length() - consumed;
        if (now == delta) return;
        delta = now;
        if (marks == markSource.length) {
            markSource = java.util.Arrays.copyOf(markSource, marks * 2);
            markText = java.util.Arrays.copyOf(markText, marks * 2);
        }
        markSource[marks] = source.length();
        markText[marks++] = consumed;
    }

    private void read(CharSequence written, int k) {
        char c = written.charAt(k);
        if (!stringTail.isEmpty()) {
            if (whitespace(c)) {
                stringTail.append(c);
                return;
            }
            for (int j = 0; j < stringTail.length(); j++) control(stringTail.charAt(j));
            stringTail.setLength(0);
        }
        if (afterColon(c)) return;
        if (!exponentTail.isEmpty()) {
            if (isDigit(c)) {
                for (int j = 0; j < exponentTail.length(); j++) emit(exponentTail.charAt(j));
                exponentRead = true;
            } else if ((c == '+' || c == '-') && exponentTail.length() == 1) {
                exponentTail.append(c);
                return;
            } else {
                // Not an exponent after all: the parser reads the marker as written.
                for (int j = 0; j < exponentTail.length(); j++) emit(exponentTail.charAt(j));
                exponentRead = true;
            }
            exponentTail.setLength(0);
        }
        if (!scanner.number()) exponentRead = false;
        if (scanner.number() && (c == 'e' || c == 'E') && !scanner.dotted() && !exponentRead && !scanner.inScript()) {
            exponentTail.append(c);
            return;
        }
        if (inString && string(written, k, c)) return;
        boolean colon = c == ':' && codeLevel() && scanner.statementOpen() && scanner.ternaries() > 0;
        emit(c);
        if (colon) branchOpen = true;
        else if (c != ' ' && c != '\t' && c != '\r') branchOpen = false;
    }

    private boolean codeLevel() {
        return scanner.quote() == 0 && !scanner.inComment() && !scanner.inScript() && scanner.depth() == 0;
    }

    /**
     * What follows a statement-level ternary's {@code :} before its first operand: spaces, line
     * breaks and comments, held until the next character. Returns whether {@code c} was taken.
     */
    private boolean afterColon(char c) {
        if (breakTail.isEmpty()) {
            if (!branchOpen || c != '\n' && c != '#' && c != '/' || !codeLevel()) return false;
            hold(c);
            tailComment = c == '#';
            tailSlash = c == '/';
            return true;
        }
        if (tailComment) {
            hold(c);
            tailComment = c != '\n';
            return true;
        }
        if (tailSlash) {
            tailSlash = false;
            if (c == '/') {
                hold(c);
                tailComment = true;
                return true;
            }
            // A lone '/' is no comment: what came after the ':' stays as written.
            release(true);
            return false;
        }
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '#' || c == '/') {
            hold(c);
            tailComment = c == '#';
            tailSlash = c == '/';
            return true;
        }
        // A fence line ends the statement as written.
        release(c == '`');
        return false;
    }

    private void hold(char c) {
        breakTail.append(c);
        breakSpaces.append(c == ' ' || c == '\t' ? c : ' ');
    }

    private void release(boolean asWritten) {
        var tail = asWritten ? breakTail : breakSpaces;
        for (int j = 0; j < tail.length(); j++) emit(tail.charAt(j));
        breakTail.setLength(0);
        breakSpaces.setLength(0);
        tailComment = false;
        tailSlash = false;
        branchOpen = false;
    }

    /** A character of a double-quoted string. Returns whether it was written. */
    private boolean string(CharSequence written, int k, char c) {
        if (escape == 0) {
            escape = -1;
            if (c == 'u') escape = 1;
            else if ("\"\\/bfnrt".indexOf(c) >= 0) decided(true);
            else decided(false);
            emit(c);
            return true;
        }
        if (escape > 0) {
            if (isHex(c)) {
                if (++escape == 5) {
                    escape = -1;
                    decided(true);
                }
                emit(c);
                return true;
            }
            escape = -1;
            decided(false);
        }
        if (c == '\\') {
            escape = 0;
            emit(c);
            return true;
        }
        if (c >= ' ') return false;
        if (!looked) look(written, k);
        if (whitespace(c)) stringTail.append(c);
        else control(c);
        return true;
    }

    /**
     * At a string's first raw control character: how the rest of the string written so far decides
     * it, so that a text read whole is never written twice.
     */
    private void look(CharSequence written, int from) {
        looked = true;
        int state = -1;
        boolean valid = false;
        for (int j = from + 1; j < written.length() && mode != RAW; j++) {
            char c = written.charAt(j);
            if (state == 0) {
                state = c == 'u' ? 1 : -1;
                if (c != 'u') {
                    if ("\"\\/bfnrt".indexOf(c) >= 0) valid = true;
                    else mode = RAW;
                }
            } else if (state > 0) {
                if (!isHex(c)) mode = RAW;
                else if (++state == 5) {
                    state = -1;
                    valid = true;
                }
            } else if (c == '\\') state = 0;
            else if (c == '"') break;
        }
        if (valid && mode == UNDECIDED) mode = ESCAPED;
    }

    /** A complete escape: valid or not. A decision that contradicts what was written writes the string again. */
    private void decided(boolean valid) {
        if (valid) {
            if (mode != UNDECIDED) return;
            mode = ESCAPED;
            if (rawWritten) again();
        } else if (mode != RAW) {
            mode = RAW;
            if (escapedWritten) again();
        }
    }

    private void again() {
        if (!rebuilding) rewind = true;
    }

    /** A raw control character of a string, written as the string's decision says. */
    private void control(char c) {
        if (mode == ESCAPED) {
            escapedWritten = true;
            String escaped = switch (c) {
                case '\n' -> "\\n";
                case '\r' -> "\\r";
                case '\t' -> "\\t";
                case '\b' -> "\\b";
                case '\f' -> "\\f";
                default -> String.format("\\u%04x", (int) c);
            };
            for (int j = 0; j < escaped.length(); j++) emit(escaped.charAt(j));
        } else {
            rawWritten = true;
            emit(c);
        }
    }

    private void emit(char c) {
        source.append(c);
        scanner.append(source);
        boolean now = scanner.quote() == '"' && !scanner.inScript();
        if (now && !inString) {
            mode = UNDECIDED;
            looked = false;
            rawWritten = false;
            escapedWritten = false;
            escape = -1;
        }
        inString = now;
    }

    private static boolean whitespace(char c) {
        return c == '\n' || c == '\r' || c == '\t' || c == '\u000b' || c == '\f';
    }

    private static boolean isDigit(char c) { return c >= '0' && c <= '9'; }

    private static boolean isHex(char c) { return isDigit(c) || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F'; }
}
