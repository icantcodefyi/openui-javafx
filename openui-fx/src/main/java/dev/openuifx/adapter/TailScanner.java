package dev.openuifx.adapter;

import com.openui.lang.Builtins;
import com.openui.lang.Library;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Where a streamed text can be shown up to, read one appended chunk at a time.
 *
 * <p>The parser closes whatever the stream leaves open (§4 rule 2), and some of what it closes is
 * not worth showing. A string that ends in the middle of an escape shows {@code caf&#92;} or
 * {@code caf&#92;u00} before {@code café}. An argument that is an expression shows the value of its
 * first operand while the rest streams: {@code $n > 3 ? "big" : "small"} passes through
 * {@code 5}, {@code true} and nothing on its way to {@code big}, {@code 12345.678} goes blank
 * at {@code 12345.}, where the dot reads as member access, and {@code "Top: " + @First(@Sort(xs))}
 * shows the first item of a list still being sorted. {@link #end} gives the length of the text
 * without that tail: without a trailing partial escape, and without an argument that has not
 * settled, with all it encloses. {@link Program} parses only that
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
 * A string, a keyword, a component call or a bracketed value settles an argument. A string that
 * {@code +} joins to more strings and finished references settles it too, up to its last whole
 * operand, so {@code "Hello " + "wor} shows {@code Hello wor} and a trailing {@code +} waits alone.
 * A number settles its argument only when the argument ends, since it may still be the first
 * operand of arithmetic: {@code 1 + 2} never shows {@code 1}. A reference, an operator or anything
 * else after the first operand does not settle it. What an unsettled argument encloses waits with
 * it, out to the outermost such argument: a literal inside {@code "M " + (3-1)} or
 * {@code rows[1].a} is not shown on its own. A call to a function, such as {@code @Sort} or
 * {@code @Count}, waits for its {@code )} with everything inside it, since each argument that
 * arrives changes its value. A component call starts afresh inside an unsettled argument, so a
 * ternary that picks between components still streams the component it picked. As §1.5 allows,
 * items of a call or an array need no commas: an operand that starts right after a finished one
 * starts the next item. Each character is read once, so a stream costs time proportional to its
 * length: what waits on characters that have not arrived (a {@code /} that may start a comment,
 * backticks that may become a fence, a {@code =} that may become {@code ==}, a line that may
 * continue a ternary) is kept as state.
 */
final class TailScanner {
    /**
     * Argument kinds. NAME: a line at depth zero that no statement has started on. LIT: a keyword
     * alone. NEG: a leading minus sign. NUM: a number alone, shown when its argument ends. CAT: a
     * string, or strings and finished references that {@code +} joins after a first string. PLUS:
     * a CAT and a {@code +} waiting for its next operand.
     */
    private static final int NAME = 0, EMPTY = 1, LIT = 2, ITEM = 3, EXPR = 4, NEG = 5, NUM = 6, CAT = 7, PLUS = 8;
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
    /** Where each bracket opened. */
    private int[] brackets = new int[16];
    /**
     * Where an unsettled argument that encloses the frame starts, or -1. Nothing inside the frame
     * shows before it settles. A strict hold, from a function call, also covers component calls.
     */
    private int[] holds = new int[16];
    private boolean[] strict = new boolean[16];
    /** The {@code +} a PLUS argument ends with. */
    private int[] ops = new int[16];
    /** Whether the argument's last token finished an operand, so that a next operand is a next item. */
    private boolean[] ends = new boolean[16];
    /** Whether the argument's last operand is a component call that has closed. */
    private boolean[] picked = new boolean[16];
    /** In an object: where the entry being read starts, and whether its key has its ':'. */
    private int[] entries = new int[16];
    private boolean[] keyed = new boolean[16];
    /** Whether a name after {@code @} calls a function, whose value waits for its {@code )}. */
    private final Predicate<String> functions;
    /** Open brackets above the statement level, which is frame 0. */
    private int depth;
    /** Where the last component call opened its parenthesis, or -1. */
    private int component;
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

    /** A scanner that knows the built-in functions only. */
    TailScanner() { this(TailScanner::builtinFunction); }

    /** A scanner that knows the built-in functions and the library's own. */
    TailScanner(Library library) { this(functions(library)); }

    private TailScanner(Predicate<String> functions) {
        this.functions = functions;
        reset();
    }

    private static boolean builtinFunction(String name) {
        // @Each builds components from a template, which streams like any component call.
        return Builtins.INSTANCE.isBuiltinFunction(name) && !name.equals("Each");
    }

    private static Predicate<String> functions(Library library) {
        var schemas = LangInternals.functionSchemas(library);
        Set<String> own = new HashSet<>();
        if (schemas != null) for (String name : schemas.getKeys()) own.add(name);
        return name -> builtinFunction(name) || own.contains(name);
    }

    void reset() {
        read = 0;
        exponentTail.setLength(0);
        exponentRead = false;
        breakTail.setLength(0);
        stringTail.setLength(0);
        branchOpen = false;
        component = -1;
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
        picked[0] = false;
        callees[0] = -1;
        holds[0] = -1;
        strict[0] = false;
        ends[0] = false;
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

    /**
     * An exponent marker after a number's digits, with its sign, that no digit has followed yet.
     * It stays out of the parser's text until a digit arrives, and is dropped if anything else does.
     */
    private final StringBuilder exponentTail = new StringBuilder();
    /** Whether the number being read already has an exponent, so a further {@code e} starts a name. */
    private boolean exponentRead;
    /**
     * Whether a statement-level ternary's {@code :} has no operand after it yet, and the line breaks
     * and spaces read since, held until the next character shows whether they continue the statement.
     */
    private boolean branchOpen;
    private final StringBuilder breakTail = new StringBuilder();
    /**
     * Raw whitespace control characters at the end of an open string, escaped once more of it
     * arrives. At the end of the text they are whitespace that §1.2 trims, as lang-core does.
     */
    private final StringBuilder stringTail = new StringBuilder();

    /**
     * Appends {@code delta}, a raw chunk, to {@code source}, the text the parser reads, and reads it.
     * Two inputs that lang-core 1.3.0 misreads are rewritten on the way, so offsets stay those of
     * {@code source}:
     * <ul>
     * <li>A raw control character inside a double-quoted string, such as a line break, becomes its
     * JSON escape. §1.4 allows raw line breaks in strings, but the lexer decodes a string with
     * {@code JSON.parse}, which rejects them, and then keeps every escape in it undecoded.</li>
     * <li>An exponent marker that no digit follows is dropped, as JavaScript's {@code parseFloat}
     * reads {@code 1e} as 1. The lexer reads it as NaN.</li>
     * <li>A line break after a statement-level ternary's {@code :}, before its first operand, becomes
     * a space. §1.4 keeps the ternary open until that operand, but lang-core's statement splitter
     * ends the statement there. A fence or comment line that follows keeps the break.</li>
     * </ul>
     */
    void append(StringBuilder source, CharSequence delta) {
        for (int k = 0, n = delta.length(); k < n; k++) {
            char c = delta.charAt(k);
            if (!stringTail.isEmpty()) {
                if (whitespace(c)) {
                    stringTail.append(c);
                    continue;
                }
                for (int j = 0; j < stringTail.length(); j++) escape(source, stringTail.charAt(j));
                stringTail.setLength(0);
            }
            if (!breakTail.isEmpty()) {
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    breakTail.append(c);
                    continue;
                }
                boolean keep = c == '`' || c == '#' || c == '/';
                for (int j = 0; j < breakTail.length(); j++) {
                    char space = breakTail.charAt(j);
                    emit(source, keep || space != '\n' && space != '\r' ? space : ' ');
                }
                breakTail.setLength(0);
                branchOpen = false;
            } else if (branchOpen && c == '\n' && quote == 0 && !comment && depth == 0 && !script) {
                breakTail.append(c);
                continue;
            }
            if (!exponentTail.isEmpty()) {
                if (isDigit(c)) {
                    for (int j = 0; j < exponentTail.length(); j++) emit(source, exponentTail.charAt(j));
                    exponentTail.setLength(0);
                    exponentRead = true;
                } else if ((c == '+' || c == '-') && exponentTail.length() == 1) {
                    exponentTail.append(c);
                    continue;
                } else exponentTail.setLength(0);
            }
            if (!number) exponentRead = false;
            if (number && (c == 'e' || c == 'E') && dot < 0 && !exponentRead && !script) {
                exponentTail.append(c);
                continue;
            }
            if (c < ' ' && quote == '"' && escape < 0 && !script) {
                if (whitespace(c)) stringTail.append(c);
                else escape(source, c);
            } else {
                boolean colon = c == ':' && quote == 0 && !comment && !script && depth == 0
                        && kinds[0] != NAME && ternary > 0;
                emit(source, c);
                if (colon) branchOpen = true;
                else if (c != ' ' && c != '\t' && c != '\r') branchOpen = false;
            }
        }
    }

    private static boolean whitespace(char c) {
        return c == '\n' || c == '\r' || c == '\t' || c == '\u000b' || c == '\f';
    }

    /** Emits the JSON escape of a control character. */
    private void escape(StringBuilder source, char c) {
        String escaped = switch (c) {
            case '\n' -> "\\n";
            case '\r' -> "\\r";
            case '\t' -> "\\t";
            case '\b' -> "\\b";
            case '\f' -> "\\f";
            default -> String.format("\\u%04x", (int) c);
        };
        for (int j = 0; j < escaped.length(); j++) emit(source, escaped.charAt(j));
    }

    private void emit(StringBuilder source, char c) {
        source.append(c);
        step(source, source.length() - 1, c);
        read = source.length();
    }

    /** The text the parser reads for a complete {@code text}: see {@link #append(StringBuilder, CharSequence)}. */
    static String parserText(String text) {
        var source = new StringBuilder(text.length() + 16);
        new TailScanner().append(source, text);
        return text.contentEquals(source) ? text : source.toString();
    }

    /** How much of the text read so far is safe to show while it streams. */
    int end() {
        int end = settled();
        // Backticks that may become a fence line.
        return ticks > 0 ? Math.min(end, tickAt) : end;
    }

    private int settled() {
        if (holds[depth] >= 0) return holds[depth];
        int top = kinds[depth];
        // An object entry shows once its value starts: a key alone reads as a key set to null.
        if (depth > 0 && opens[depth] == '{' && (!keyed[depth] || top == EMPTY)) return entries[depth];
        if (quote != 0) return top == EXPR ? starts[depth] : escape >= 0 ? escape : read;
        if (top == NAME) return read;
        // "a" + with no operand yet, or one still being read: show "a".
        if (top == PLUS) return ops[depth];
        // A ternary at statement level whose branches are all there, the last a finished component
        // call: the component it picks is settled.
        if (top == EXPR && picked[depth] && depth == 0 && ternary == 0 && wordStart < 0)
            return slash >= 0 ? slash : read;
        if (top == EXPR || top == NEG || top == NUM || wordStart >= 0) return starts[depth];
        return slash >= 0 ? slash : read;
    }

    /** Where an escape that the end of an open string leaves partial starts, or -1. */
    int partialEscape() { return quote != 0 ? escape : -1; }

    /**
     * When the tail {@link #end} holds back is a {@code $name} that is the whole argument so far of a
     * component call: that argument's index, counted from 0. Otherwise -1. Such a reference may be a
     * binding still being named, which the caller can choose to show.
     */
    int stateArgument() {
        boolean lone = quote == 0 && wordStart >= 0 && state && slash < 0 && kinds[depth] == EMPTY && holds[depth] < 0;
        return lone && depth > 0 && opens[depth] == '(' && callees[depth] >= 0 ? args[depth] : -1;
    }

    /** The offset of the name of the innermost frame's call, valid when {@link #stateArgument} is not -1. */
    int callee() { return callees[depth]; }

    /**
     * Whether a component call opened at or after {@code from}. A held tail that holds none is
     * values alone, such as arithmetic, whose every prefix may show a value the answer never has.
     */
    boolean componentFrom(int from) { return component >= from; }

    /**
     * The offset of the name before the innermost open parenthesis, or -1 when that parenthesis
     * groups an expression or no parenthesis is open. Brackets and braces inside it do not count.
     */
    int openCall() { return openCall(Integer.MAX_VALUE); }

    /** {@link #openCall()} for the text before {@code limit}: brackets opened at or after it do not count. */
    int openCall(int limit) {
        for (int frame = depth; frame > 0; frame--) {
            if (brackets[frame] < limit && opens[frame] == '(') return callees[frame];
        }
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
                call(text, i, start);
                return;
            }
            endWord(text);
        }
        if (c != ' ' && c != '\t' && c != '\r' && c != '\n' && c != ')' && c != ']' && c != '}') picked[depth] = false;
        switch (c) {
            case ' ', '\t', '\r' -> {}
            case '\n' -> lineEnd(i);
            case '"', '\'' -> {
                nextItem(i);
                int kind = kinds[depth];
                kinds[depth] = kind == EMPTY || kind == PLUS ? CAT : kind == NEG ? LIT : EXPR;
                ends[depth] = false;
                quote = c;
            }
            case '#' -> comment = true;
            case '/' -> slash = i;
            case ',' -> {
                open(depth, i + 1);
                args[depth]++;
                entries[depth] = i + 1;
                keyed[depth] = false;
            }
            case '?' -> {
                if (depth == 0) ternary++;
                operator();
            }
            case ':' -> {
                // In an object, the value after a key. Elsewhere, the second branch of a ternary.
                if (depth > 0 && opens[depth] == '{' && !keyed[depth]) {
                    // A value that waits holds its key back with it.
                    keyed[depth] = true;
                    open(depth, entries[depth]);
                } else {
                    if (depth == 0 && ternary > 0) ternary--;
                    operator();
                }
            }
            case '(', '[', '{' -> {
                // A group or a bracket alone is an item; after an operand it is part of an expression.
                if (c == '{') nextItem(i);
                item();
                push(c, i, -1, held(), strict[depth] && holds[depth] >= 0);
            }
            case ')', ']', '}' -> {
                if (depth > 0 && opens[depth] == match(c)) {
                    boolean call = c == ')' && callees[depth] >= 0 && Character.isUpperCase(text.charAt(callees[depth]));
                    depth--;
                    ends[depth] = true;
                    picked[depth] = call;
                }
            }
            case '-' -> {
                if (kinds[depth] == EMPTY) {
                    kinds[depth] = NEG;
                    ends[depth] = false;
                } else operator();
            }
            case '+' -> {
                if (kinds[depth] == CAT) {
                    kinds[depth] = PLUS;
                    ops[depth] = i;
                    ends[depth] = false;
                } else operator();
            }
            default -> {
                if (isDigit(c)) {
                    nextItem(i);
                    int kind = kinds[depth];
                    kinds[depth] = kind == EMPTY || kind == NEG ? NUM : EXPR;
                    ends[depth] = true;
                    number = true;
                } else if (isWord(c) || c == '$' || c == '@') {
                    nextItem(i);
                    beginWord(i);
                    state = c == '$';
                }
                else operator();
            }
        }
    }

    /**
     * An operand starts at {@code i}. Right after a finished one in a call or an array, it starts
     * the next item, as a comma would (§1.5).
     */
    private void nextItem(int i) {
        if (depth == 0 || !ends[depth]) return;
        if (opens[depth] == '[' || opens[depth] == '(' && callees[depth] >= 0) {
            open(depth, i);
            args[depth]++;
        }
    }

    /** Where what opens now in the innermost frame must wait from, or -1. */
    private int held() {
        if (holds[depth] >= 0) return holds[depth];
        int kind = kinds[depth];
        return kind == EXPR || kind == NEG ? starts[depth] : -1;
    }

    /** A call to the name at {@code start}, whose parenthesis is at {@code at}. */
    private void call(CharSequence text, int at, int start) {
        item();
        int hold = held();
        boolean inStrict = strict[depth] && holds[depth] >= 0;
        if (text.charAt(start) != '@') {
            // A component: what an expression picks or joins, streamed as itself.
            component = at;
            push('(', at, start, inStrict ? hold : -1, inStrict);
        } else if (functions.test(text.subSequence(start + 1, wordEnd).toString())) {
            // Each argument that arrives changes a function's value: hold it all until ')'.
            push('(', at, start, hold >= 0 ? hold : starts[depth], true);
        } else push('(', at, start, hold, inStrict);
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
        } else if (c == quote) {
            quote = 0;
            ends[depth] = true;
        }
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
        int kind = kinds[depth];
        // A finished reference or keyword joins a string chain; alone, only a keyword settles.
        kinds[depth] = kind == PLUS ? CAT : keyword && (kind == EMPTY || kind == NEG) ? LIT : EXPR;
        ends[depth] = true;
    }

    private static boolean regionIs(CharSequence text, int at, String word) {
        for (int k = 0; k < word.length(); k++) if (text.charAt(at + k) != word.charAt(k)) return false;
        return true;
    }

    private void item() {
        kinds[depth] = kinds[depth] == EMPTY ? ITEM : EXPR;
        ends[depth] = false;
    }

    private void operator() {
        kinds[depth] = EXPR;
        ends[depth] = false;
    }

    private void open(int frame, int start) {
        picked[frame] = false;
        kinds[frame] = EMPTY;
        starts[frame] = start;
        ends[frame] = false;
    }

    private void push(char open, int at, int callee, int hold, boolean strictHold) {
        if (++depth == opens.length) {
            int size = opens.length * 2;
            opens = java.util.Arrays.copyOf(opens, size);
            kinds = java.util.Arrays.copyOf(kinds, size);
            starts = java.util.Arrays.copyOf(starts, size);
            callees = java.util.Arrays.copyOf(callees, size);
            args = java.util.Arrays.copyOf(args, size);
            brackets = java.util.Arrays.copyOf(brackets, size);
            holds = java.util.Arrays.copyOf(holds, size);
            strict = java.util.Arrays.copyOf(strict, size);
            ops = java.util.Arrays.copyOf(ops, size);
            ends = java.util.Arrays.copyOf(ends, size);
            entries = java.util.Arrays.copyOf(entries, size);
            keyed = java.util.Arrays.copyOf(keyed, size);
            picked = java.util.Arrays.copyOf(picked, size);
        }
        opens[depth] = open;
        kinds[depth] = EMPTY;
        starts[depth] = at + 1;
        callees[depth] = callee;
        args[depth] = 0;
        brackets[depth] = at;
        holds[depth] = hold;
        strict[depth] = strictHold && hold >= 0;
        ends[depth] = false;
        entries[depth] = at + 1;
        keyed[depth] = false;
        picked[depth] = false;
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
