package dev.openuifx.adapter;

/**
 * Where a streamed text can be shown up to, read one appended chunk at a time.
 *
 * <p>The parser closes whatever the stream leaves open (§4 rule 2), and some of what it closes is
 * not worth showing. A string that ends in the middle of an escape shows {@code caf&#92;} or
 * {@code caf&#92;u00} before {@code café}. An argument that is an expression shows the value of its
 * first operand while the rest streams: {@code $n > 3 ? "big" : "small"} passes through
 * {@code 5}, {@code true} and nothing on its way to {@code big}, and {@code 12345.678} goes blank
 * at {@code 12345.}, where the dot reads as member access. {@link #end} gives the length of the
 * text without that tail: without a trailing partial escape, without a number's trailing dot, and
 * without an innermost argument that is an unfinished expression. {@link Program} parses only that
 * much, so such a tail never reaches the screen, and it keeps the last frame when the tail began
 * before the text it already showed. Finished output is never affected: the end signal parses the
 * whole text.
 *
 * <p>This is a light lexer, not the parser. It follows strings, comments, brackets and the kind of
 * the argument each open bracket is collecting. It splits lines as lang-core does:
 * <ul>
 * <li>A statement starts on a line that begins with a name or {@code $name} and then {@code =}
 * (not {@code ==}). Any other line at depth zero is prose or a fence, and is skipped to its end,
 * so a quote in it opens no string.</li>
 * <li>A statement goes on past a line break inside brackets, after a {@code ?} whose {@code :} has
 * not come yet, and onto a next line whose first token is {@code ?}. Blank and comment lines
 * between do not end it.</li>
 * <li>A line that starts with three backticks, outside a double-quoted string, is a fence line and
 * ends whatever was open. Code may follow the tag of an opening fence. An {@code openui-js} block is
 * a script and is skipped up to the fence that closes it.</li>
 * </ul>
 * A literal, a component call, a builtin call or a bracketed value settles an argument; a
 * reference, an operator or anything after the first operand does not. Each character is read
 * once, so a stream costs time proportional to its length: what waits on characters that have not
 * arrived (a {@code /} that may start a comment, backticks that may become a fence, a {@code =}
 * that may become {@code ==}, a line that may continue a ternary) is kept as state.
 */
final class TailScanner {
    /** Argument kinds. NAME: a line at depth zero that no statement has started on. NEG: a leading minus sign. */
    private static final int NAME = 0, EMPTY = 1, LIT = 2, ITEM = 3, EXPR = 4, NEG = 5;
    /**
     * Where a NAME line is. START: before its first token. IDENT: in the statement's name. GAP:
     * after the name. SLASH: after a first {@code /}. SKIP: on a line that starts no statement.
     * TAG: in an opening fence's tag. TAG_GAP: after that tag.
     */
    private static final int START = 0, IDENT = 1, GAP = 2, SLASH = 3, SKIP = 4, TAG = 5, TAG_GAP = 6;

    private char[] opens = new char[16];
    private int[] kinds = new int[16];
    private int[] starts = new int[16];
    private int[] callees = new int[16];
    /** The argument each parenthesis is collecting, counted from 0. */
    private int[] args = new int[16];
    /** Open brackets above the statement level, which is frame 0. */
    private int depth;
    private int read;

    private char quote;
    private int escape = -1;
    /** Hex digits after a backslash and {@code u}, or -1 right after the backslash. */
    private int hex;
    private boolean comment;
    private int slash = -1;

    /** A word whose meaning waits on the next character: an identifier, {@code @name} or {@code $name}. */
    private int wordStart = -1, wordEnd;
    private boolean wordSpaced, state;
    /**
     * A number being read, the offset of a dot after its digits that no digit followed yet, and
     * the offset of an exponent marker that no digit followed yet.
     */
    private boolean number;
    private int dot = -1, exponent = -1;

    /** Where a NAME line is, and the statement name (or fence tag) read on it. */
    private int head;
    private int nameAt, nameEnd;
    /** The {@code =} that started the statement: a {@code =} right after it makes {@code ==}, no statement. */
    private int assign = -2;
    /** Ternary {@code ?} at the statement level that no {@code :} matched yet. */
    private int ternary;
    /**
     * Whether a statement ended at the last line break and the next token may continue it, and
     * its frame 0 to restore when that token is {@code ?}.
     */
    private boolean continuable;
    private int heldKind, heldStart;

    /** Whether no character but spaces and tabs came since the last line break. */
    private boolean lineStart;
    /** Backticks at the start of a line, fewer than three, and the offset of the first. */
    private int ticks, tickAt;
    /** Inside a fenced block; that block is a script; the line read opens a fence. */
    private boolean fenced, script, opener;
    /** Backticks in a row on an opening fence line after its own three. */
    private int innerTicks;

    TailScanner() { reset(); }

    void reset() {
        read = 0;
        clear();
        lineStart = true;
        ticks = 0;
        fenced = false;
        script = false;
        opener = false;
        starts[0] = 0;
    }

    /** Forgets everything open: a fence line ends it. Leaves a NAME line at statement level. */
    private void clear() {
        depth = 0;
        quote = 0;
        escape = -1;
        comment = false;
        slash = -1;
        wordStart = -1;
        number = false;
        dot = -1;
        exponent = -1;
        kinds[0] = NAME;
        callees[0] = -1;
        head = START;
        assign = -2;
        ternary = 0;
        continuable = false;
    }

    /** Reads the characters of {@code text} after those already read. */
    void append(CharSequence text) {
        for (int i = read, n = text.length(); i < n; i++) step(text, i, text.charAt(i));
        read = text.length();
    }

    /** How much of the text read so far is safe to show while it streams. */
    int end() {
        int end = settled();
        // Backticks that may become a fence line.
        return ticks > 0 ? Math.min(end, tickAt) : end;
    }

    private int settled() {
        int top = kinds[depth];
        if (quote != 0) return top == EXPR ? starts[depth] : escape >= 0 ? escape : read;
        if (top == NAME) return read;
        if (top == EXPR || top == NEG || slash >= 0 || wordStart >= 0 && !number) return starts[depth];
        if (number && exponent >= 0) return exponent;
        if (dot >= 0) return dot;
        return read;
    }

    /**
     * When the tail {@link #end} holds back is a {@code $name} that is the whole argument so far of a
     * component call: that argument's index, counted from 0. Otherwise -1. Such a reference may be a
     * binding still being named, which the caller can choose to show.
     */
    int stateArgument() {
        boolean lone = quote == 0 && wordStart >= 0 && state && slash < 0 && kinds[depth] == EMPTY;
        return lone && depth > 0 && opens[depth] == '(' && callees[depth] >= 0 ? args[depth] : -1;
    }

    /** The offset of the name of the innermost frame's call, valid when {@link #stateArgument} is not -1. */
    int callee() { return callees[depth]; }

    /**
     * The offset of the name before the innermost open parenthesis, or -1 when that parenthesis
     * groups an expression or no parenthesis is open. Brackets and braces inside it do not count.
     */
    int openCall() {
        for (int frame = depth; frame > 0; frame--) if (opens[frame] == '(') return callees[frame];
        return -1;
    }

    private void step(CharSequence text, int i, char c) {
        if (ticks > 0) {
            if (c == '`') {
                if (++ticks == 3) fence(i);
                return;
            }
            // One or two backticks: no fence. Read them as the line's first characters.
            int from = ticks;
            ticks = 0;
            for (int k = 0; k < from; k++) read(text, tickAt + k, '`');
        } else if (lineStart) {
            // lang-core looks for fences outside double-quoted strings only.
            if (c == '`' && quote != '"') {
                lineStart = false;
                ticks = 1;
                tickAt = i;
                return;
            }
            if (c != ' ' && c != '\t') lineStart = false;
        }
        if (opener) {
            // A second ``` on the line makes it inline code in prose, not a fence.
            if (c == '\n') opener = false;
            else if (c != '`') innerTicks = 0;
            else if (++innerTicks == 3) {
                opener = false;
                fenced = false;
                script = false;
                clear();
                head = SKIP;
                return;
            }
        }
        read(text, i, c);
        if (c == '\n') lineStart = true;
    }

    /** The third backtick at the start of a line: a fence line, which ends whatever was open. */
    private void fence(int i) {
        ticks = 0;
        clear();
        starts[0] = tickAt;
        if (fenced) {
            // Any fence line closes an open block; the rest of the line is ignored.
            fenced = false;
            script = false;
            head = SKIP;
        } else {
            fenced = true;
            opener = true;
            innerTicks = 0;
            head = TAG;
            nameAt = i + 1;
        }
    }

    private void read(CharSequence text, int i, char c) {
        if (script) return;
        if (comment) {
            if (c == '\n') {
                comment = false;
                lineEnd(i);
            }
            return;
        }
        if (quote != 0) {
            string(i, c);
            return;
        }
        if (kinds[0] == NAME && depth == 0) {
            line(text, i, c);
            return;
        }
        if (i == assign + 1 && c == '=') {
            // name == ...: a comparison, not a statement.
            kinds[0] = NAME;
            head = SKIP;
            return;
        }
        if (slash >= 0) {
            slash = -1;
            if (c == '/') {
                comment = true;
                endWord(text);
                return;
            }
            operator();
        }
        if (number) {
            if (isWord(c)) {
                if (dot >= 0 && !isDigit(c)) {
                    // 1.x: the dot was member access.
                    dot = -1;
                    exponent = -1;
                    number = false;
                    operator();
                    beginWord(i);
                    state = false;
                    return;
                }
                dot = -1;
                if (c == 'e' || c == 'E') exponent = i;
                else if (isDigit(c)) exponent = -1;
                return;
            }
            if ((c == '+' || c == '-') && exponent == i - 1) return;
            if (c == '.' && dot < 0 && isDigit(text.charAt(i - 1))) {
                dot = i;
                return;
            }
            boolean member = dot >= 0;
            number = false;
            dot = -1;
            exponent = -1;
            if (member) operator();
        }
        if (wordStart >= 0) {
            if (isWord(c) && !wordSpaced) {
                wordEnd = i + 1;
                return;
            }
            if (c == ' ' || c == '\t' || c == '\r') {
                wordSpaced = true;
                return;
            }
            if (c == '(' && callable(text)) {
                int start = wordStart;
                wordStart = -1;
                item();
                push('(', i, start);
                return;
            }
            endWord(text);
        }
        switch (c) {
            case ' ', '\t', '\r' -> {}
            case '\n' -> lineEnd(i);
            case '"', '\'' -> {
                literal();
                quote = c;
            }
            case '#' -> comment = true;
            case '/' -> slash = i;
            case ',' -> {
                open(depth, i + 1);
                args[depth]++;
            }
            case '?' -> {
                if (depth == 0) ternary++;
                operator();
            }
            case ':' -> {
                // In an object, the value after a key. Elsewhere, the second branch of a ternary.
                if (depth > 0 && opens[depth] == '{') open(depth, i + 1);
                else {
                    if (depth == 0 && ternary > 0) ternary--;
                    operator();
                }
            }
            case '(' -> {
                kinds[depth] = EXPR;
                push('(', i, -1);
            }
            case '[', '{' -> {
                item();
                push(c, i, -1);
            }
            case ')', ']', '}' -> {
                if (depth > 0 && opens[depth] == match(c)) depth--;
            }
            case '-' -> {
                if (kinds[depth] == EMPTY) kinds[depth] = NEG;
                else operator();
            }
            default -> {
                if (isDigit(c)) {
                    literal();
                    number = true;
                } else if (isWord(c) || c == '$' || c == '@') {
                    beginWord(i);
                    state = c == '$';
                }
                else operator();
            }
        }
    }

    /** A character of a line at statement level that no statement has started on. */
    private void line(CharSequence text, int i, char c) {
        if (head == TAG) {
            // ```[ \t]*tag: the tag may name the statement that follows it (```root = ...).
            if (i == nameAt && (c == ' ' || c == '\t')) {
                nameAt++;
                return;
            }
            if (isWord(c) || c == '.' || c == '+' || c == '-') return;
            nameEnd = i;
            if (isTag(text, nameAt, i, "openui-js")) {
                // A script block: nothing in it is read until a fence line closes it.
                script = true;
                head = SKIP;
            } else head = TAG_GAP;
        }
        if (c == '\n') {
            lineEnd(i);
            return;
        }
        switch (head) {
            case START -> {
                if (c == ' ' || c == '\t' || c == '\r') return;
                if (c == '?' && continuable) {
                    // The statement before goes on: ?, after blank and comment lines.
                    continuable = false;
                    kinds[0] = heldKind;
                    starts[0] = heldStart;
                    read(text, i, c);
                    return;
                }
                if (c == '#') comment = true;
                else if (c == '/') head = SLASH;
                else {
                    continuable = false;
                    nameAt = c == '$' ? i + 1 : i;
                    head = c == '$' || isLetter(c) ? IDENT : SKIP;
                }
            }
            case IDENT -> {
                if (isWord(c) && (i > nameAt || isLetter(c))) return;
                nameEnd = i;
                if (i == nameAt) head = SKIP;
                else if (c == ' ' || c == '\t') head = GAP;
                else if (c == '=') statement(text, i);
                else head = SKIP;
            }
            case GAP -> {
                if (c == '=') statement(text, i);
                else if (c != ' ' && c != '\t') head = SKIP;
            }
            case SLASH -> {
                head = START;
                if (c == '/') comment = true;
                else {
                    continuable = false;
                    head = SKIP;
                }
            }
            case TAG_GAP -> {
                if (c == ' ' || c == '\t') return;
                if (c == '=' && nameEnd > nameAt) statement(text, i);
                else {
                    head = START;
                    line(text, i, c);
                }
            }
            default -> {}
        }
    }

    /** A {@code =} after the name at {@code nameAt}: a statement starts if the name is one. */
    private void statement(CharSequence text, int i) {
        boolean name = isLetter(text.charAt(nameAt));
        for (int k = nameAt + 1; k < nameEnd && name; k++) name = isWord(text.charAt(k));
        if (!name) {
            head = SKIP;
            return;
        }
        open(0, i + 1);
        assign = i;
        ternary = 0;
        continuable = false;
    }

    /** A line break outside strings. At statement level it may end the statement. */
    private void lineEnd(int at) {
        if (depth > 0) return;
        if (kinds[0] != NAME) {
            // A ternary waiting on its ':' goes on to the next line.
            if (ternary > 0) return;
            continuable = true;
            heldKind = kinds[0];
            heldStart = starts[0];
            kinds[0] = NAME;
        }
        head = START;
        starts[0] = at + 1;
    }

    private static boolean isTag(CharSequence text, int from, int to, String tag) {
        if (to - from != tag.length()) return false;
        for (int k = 0; k < tag.length(); k++)
            if (Character.toLowerCase(text.charAt(from + k)) != tag.charAt(k)) return false;
        return true;
    }

    private void string(int i, char c) {
        if (escape >= 0) {
            if (hex < 0) {
                if (quote == '"' && c == 'u') {
                    hex = 0;
                    return;
                }
                escape = -1;
                return;
            }
            if (isHex(c) && ++hex < 4) return;
            escape = -1;
            if (isHex(c)) return;
        }
        if (c == '\\') {
            escape = i;
            hex = -1;
        } else if (c == quote) quote = 0;
    }

    private void beginWord(int i) {
        wordStart = i;
        wordEnd = i + 1;
        wordSpaced = false;
    }

    /** Whether the pending word names something that is called: a component or {@code @name}. */
    private boolean callable(CharSequence text) {
        char first = text.charAt(wordStart);
        return first == '@' || Character.isUpperCase(first);
    }

    /** Settles a word that no parenthesis followed: a keyword is a literal, anything else a reference. */
    private void endWord(CharSequence text) {
        if (wordStart < 0) return;
        int length = wordEnd - wordStart;
        boolean keyword = length == 4 && (regionIs(text, wordStart, "true") || regionIs(text, wordStart, "null"))
                || length == 5 && regionIs(text, wordStart, "false");
        wordStart = -1;
        if (keyword) literal();
        else kinds[depth] = EXPR;
    }

    private static boolean regionIs(CharSequence text, int at, String word) {
        for (int k = 0; k < word.length(); k++) if (text.charAt(at + k) != word.charAt(k)) return false;
        return true;
    }

    private void literal() {
        int kind = kinds[depth];
        kinds[depth] = kind == EMPTY || kind == NEG ? LIT : EXPR;
    }

    private void item() {
        kinds[depth] = kinds[depth] == EMPTY ? ITEM : EXPR;
    }

    private void operator() {
        kinds[depth] = EXPR;
    }

    private void open(int frame, int start) {
        kinds[frame] = EMPTY;
        starts[frame] = start;
    }

    private void push(char open, int at, int callee) {
        if (++depth == opens.length) {
            int size = opens.length * 2;
            opens = java.util.Arrays.copyOf(opens, size);
            kinds = java.util.Arrays.copyOf(kinds, size);
            starts = java.util.Arrays.copyOf(starts, size);
            callees = java.util.Arrays.copyOf(callees, size);
            args = java.util.Arrays.copyOf(args, size);
        }
        opens[depth] = open;
        kinds[depth] = EMPTY;
        starts[depth] = at + 1;
        callees[depth] = callee;
        args[depth] = 0;
    }

    private static char match(char close) {
        return close == ')' ? '(' : close == ']' ? '[' : '{';
    }

    private static boolean isDigit(char c) { return c >= '0' && c <= '9'; }

    private static boolean isHex(char c) { return isDigit(c) || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F'; }

    private static boolean isLetter(char c) { return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_'; }

    private static boolean isWord(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || isDigit(c) || c == '_';
    }
}
