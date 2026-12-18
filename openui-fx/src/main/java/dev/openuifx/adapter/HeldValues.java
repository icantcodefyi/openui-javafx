package dev.openuifx.adapter;

import com.openui.lang.Library;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Values that compute with a statement still arriving, held back while the stream goes on.
 *
 * <p>Why it exists: {@link TailScanner} holds what has not settled inside the statement being
 * streamed, but a model writes the root first and the data last, as OpenUI's prompt asks. In
 * <pre>
 * body = TextContent("Body " + total)
 * total = &#64;Sum(prices)
 * prices = [1, 2, 3.5, 40]
 * </pre>
 * {@code body} is finished long before {@code prices} is, and the parser closes the list at each
 * prefix, so the sum shows 0, 1, 3 and 6.5 on its way to 46.5. A name not defined yet is the same
 * case one step earlier: {@code @Sum} of a list not written yet is 0.
 *
 * <p>A statement is unsettled while it is the one being streamed, or while it is not written yet.
 * A statement that refers to an unsettled one is unsettled too, where evaluation reaches the
 * reference: in {@code ok ? "Ready" : later} only the branch a settled {@code ok} picks counts, and
 * the right side of {@code &&} or {@code ||} counts only when the left side does not decide. Which
 * branch that is, only the evaluator knows, so a held slot becomes {@code (guard ? (slot) : held)},
 * where the guard is an expression that is true once every value the slot reaches has settled
 * ({@link Settledness}). A literal condition is decided here, and a slot that reaches no unsettled
 * value is left as it is. A
 * reference is computed when its value goes through a function call, an operator, a comparison or
 * a ternary before it reaches a component. The slot that holds such a
 * reference, out to the outermost such slot short of a component call, shows only what is known
 * to stay: the strings a {@code +} joined before the reference's operand, so
 * {@code "Body " + total} and {@code "n=" + @Count(items)} show {@code "Body "} and
 * {@code "n="}, and anything else, such as {@code @Sum(prices)} or {@code 2 * total}, is
 * {@code null}, except that a required text prop of a component, such as the text of
 * {@code Tag(@Count(open) + " open")}, is an empty string, so that the component stays on screen
 * while its data streams. As §1.5 allows, slots need no commas between them: an operand that starts
 * right after a finished one starts the next slot, as {@link TailScanner} reads it. Values that
 * reach a component directly still stream: a table's rows, a column plucked with {@code rows.id},
 * an item read with {@code rows[0]}, an {@code @Each} over the list, the children of a stack.
 * Arguments of a function call are all computed, components included, as {@link TailScanner}
 * holds them; {@code @Each} and actions are not function calls. Query and mutation statements are left alone: they run only once the
 * stream ends.
 *
 * <p>{@link #apply} gives the text with those slots rewritten, which {@link Program} parses in
 * place of the shown text. The finished text is parsed whole, so finished output is unchanged.
 */
final class HeldValues {
    /** The shown text with held slots rewritten, and where the part it shares with the shown text starts in each. */
    record Shown(String text, int tail, int shift) {}

    /**
     * A reference: its name, its offset in the value, and the slot that computes with it, or -1.
     * When that slot is an argument of a component call: the component and the argument's index,
     * else null and -1.
     */
    record Ref(String name, int at, int unitStart, int unitEnd, String component, int arg) {}

    /** What a statement's value refers to. */
    static final class Analysis {
        final int from, to;
        final List<Ref> refs;
        final Set<String> names;
        /** The loop variables its {@code @Each} calls bind. */
        final Set<String> loops;
        final boolean tool;
        /** The value read as an expression, once a guard needs it, and each held slot's, by its start. */
        private Expr tree;
        private boolean read;
        private final Map<Integer, Expr> slots = new HashMap<>();

        Analysis(int from, int to, List<Ref> refs, Set<String> names, Set<String> loops, boolean tool) {
            this.from = from;
            this.to = to;
            this.refs = refs;
            this.names = names;
            this.loops = loops;
            this.tool = tool;
        }

        Expr tree(CharSequence source) {
            if (!read) {
                tree = Expr.read(source, from, to);
                read = true;
            }
            return tree;
        }

        Expr slot(CharSequence source, int start, int end) {
            return slots.computeIfAbsent(start, at -> Expr.read(source, start, end));
        }
    }

    private final Predicate<String> functions;
    /** Whether a component's argument, by index, is a required prop that takes any text. */
    private final BiPredicate<String, Integer> requiredText;
    /** Analyses of finished statements, by their index in the scanner. */
    private final List<Analysis> finished = new ArrayList<>();

    HeldValues(Library library) {
        this(TailScanner.functions(library), requiredText(library));
    }

    HeldValues(Predicate<String> functions, BiPredicate<String, Integer> requiredText) {
        this.functions = functions;
        this.requiredText = requiredText;
    }

    /**
     * Whether argument {@code arg} of {@code component} is a required prop whose schema is a plain
     * string, which an empty string satisfies. A null there would leave the component out (§8.2).
     */
    static BiPredicate<String, Integer> requiredText(Library library) {
        return (component, arg) -> {
            var params = library.componentParams(component);
            if (params == null || arg < 0 || arg >= params.size() || !params.get(arg).getRequired()) return false;
            return params.get(arg).getSchema() instanceof OpenUIObject schema && schema.getKeys().size() == 1
                    && schema.get("type") instanceof OpenUIValue.Str type && type.getValue().equals("string");
        };
    }

    void reset() { finished.clear(); }

    /**
     * The text to parse for the first {@code shown} characters of {@code source}, whose statements
     * {@code scanner} has read, or null when nothing in it waits.
     */
    Shown apply(CharSequence source, int shown, TailScanner scanner) {
        return apply(source, shown, scanner, null);
    }

    /**
     * {@link #apply(CharSequence, int, TailScanner)}, with {@code + "marker"} after each held
     * string when {@code marker} is not null, so a probe can tell the strings that still wait.
     */
    Shown apply(CharSequence source, int shown, TailScanner scanner, String marker) {
        int count = 0;
        while (count < scanner.statements() && scanner.statementValue(count) <= shown) count++;
        if (count == 0) return null;
        var names = new String[count];
        var analyses = new Analysis[count];
        Map<String, Integer> live = new HashMap<>();
        int pending = -1;
        for (int k = 0; k < count; k++) {
            if (scanner.stateStatement(k)) continue;
            int end = scanner.statementEnd(k);
            boolean open = end < 0 || end >= shown;
            int from = scanner.statementValue(k), to = open ? shown : end;
            names[k] = source.subSequence(scanner.statementAt(k), scanner.statementName(k)).toString();
            analyses[k] = analysis(source, k, from, to, open);
            if (open) pending = k;
            // A redefinition still streaming does not replace the live statement (§4).
            if (!open || !live.containsKey(names[k])) live.put(names[k], k);
        }
        // Unsettled: the statement being streamed, names not written yet, and what refers to them.
        Set<String> unsettled = new HashSet<>();
        if (pending >= 0 && live.get(names[pending]) == pending) unsettled.add(names[pending]);
        Map<String, List<Integer>> readers = new HashMap<>();
        for (int k : live.values()) {
            if (analyses[k].tool) continue;
            for (String name : analyses[k].names) {
                if (!live.containsKey(name)) unsettled.add(name);
                readers.computeIfAbsent(name, n -> new ArrayList<>()).add(k);
            }
        }
        boolean computes = false;
        for (int k : live.values()) {
            for (Ref ref : analyses[k].refs) computes |= ref.unitStart() >= 0;
        }
        if (unsettled.isEmpty() || !computes) return null;
        var queue = new ArrayDeque<>(unsettled);
        while (!queue.isEmpty()) {
            for (int k : readers.getOrDefault(queue.removeFirst(), List.of())) {
                if (unsettled.add(names[k])) queue.add(names[k]);
            }
        }
        // Each slot that computes with an unsettled name, outermost first, in source order, with the
        // first such reference in it.
        var slots = new TreeMap<Integer, Ref>();
        var owners = new HashMap<Integer, Integer>();
        for (int k = 0; k < count; k++) {
            if (analyses[k] == null || analyses[k].tool) continue;
            int base = analyses[k].from;
            for (Ref ref : analyses[k].refs) {
                if (ref.unitStart() < 0 || !unsettled.contains(ref.name())) continue;
                int start = base + ref.unitStart();
                int end = ref.unitEnd() < 0 ? shown : base + ref.unitEnd();
                var other = slots.get(start);
                if (other != null && slotEnd(other, analyses[owners.get(start)], shown) >= end) continue;
                slots.put(start, ref);
                owners.put(start, k);
            }
        }
        var settledness = new Settledness(source, analyses, live, unsettled, pending);
        var edits = new TreeMap<Integer, int[]>();
        var replacements = new HashMap<Integer, String>();
        int covered = -1;
        for (var slot : slots.entrySet()) {
            int start = slot.getKey(), k = owners.get(start);
            var ref = slot.getValue();
            int end = slotEnd(ref, analyses[k], shown);
            // A slot inside an outer one goes with it.
            if (start < covered) continue;
            covered = end;
            // Settledness follows evaluation: a branch that cannot be taken does not hold the slot.
            String guard = ref.unitEnd() < 0 ? UNSETTLED : settledness.of(analyses[k], start, end);
            if (guard.equals(SETTLED)) continue;
            String value = held(source, start, end, analyses[k].from + ref.at());
            if (value.equals("null") && ref.component() != null && requiredText.test(ref.component(), ref.arg()))
                value = "\"\"";
            if (marker != null && !value.equals("null")) value = value + " + \"" + marker + "\"";
            if (!guard.equals(UNSETTLED)) {
                // The comment check keeps a line comment in the slot from swallowing the rest.
                String slotText = source.subSequence(start, end).toString();
                boolean comment = slotText.indexOf('#') >= 0 || slotText.contains("//");
                value = "(" + guard + " ? (" + slotText + (comment ? "\n" : "") + ") : " + value + ")";
            }
            edits.put(start, new int[] {end});
            replacements.put(start, value);
        }
        if (edits.isEmpty()) return null;
        var text = new StringBuilder(shown + 16);
        int at = 0;
        for (var edit : edits.entrySet()) {
            if (edit.getKey() < at) continue;
            text.append(source, at, edit.getKey()).append(replacements.get(edit.getKey()));
            at = edit.getValue()[0];
        }
        int tail = at;
        text.append(source, at, shown);
        return new Shown(text.toString(), tail, text.length() - shown);
    }

    /**
     * What a slot from {@code start} to {@code end} shows while the reference at {@code ref} waits:
     * the strings that a "+" joined before the reference's operand, or null. A join that starts with
     * a string keeps its text when more is added, so it is the only part known to stay; a
     * comparison, a ternary or a sum of numbers is not known until every operand is.
     */
    private static String held(CharSequence source, int start, int end, int ref) {
        if (start >= ref || source.charAt(start) != '"' && source.charAt(start) != '\'') return "null";
        int depth = 0, cut = -1;
        char quote = 0;
        for (int i = start; i < end; i++) {
            char c = source.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '#' || c == '/' && i + 1 < end && source.charAt(i + 1) == '/') {
                while (i + 1 < end && source.charAt(i + 1) != '\n') i++;
                continue;
            }
            switch (c) {
                case '"', '\'' -> quote = c;
                case '(', '[', '{' -> depth++;
                case ')', ']', '}' -> depth--;
                case '=', '!', '<', '>', '?', ':', '&', '|' -> {
                    if (depth == 0) return "null";
                }
                case '+' -> {
                    if (depth == 0 && i < ref) cut = i;
                }
                case '-', '*', '/', '%' -> {
                    if (depth == 0 && i < ref) return "null";
                }
                default -> { }
            }
        }
        if (cut < 0) return "null";
        String settled = source.subSequence(start, cut).toString().strip();
        var check = new TailScanner();
        String line = "x = " + settled + "\n";
        check.append(line);
        return check.depth() == 0 && check.quote() == 0 && check.end() == line.length() ? settled : "null";
    }

    private static int slotEnd(Ref ref, Analysis analysis, int shown) {
        return ref.unitEnd() < 0 ? shown : analysis.from + ref.unitEnd();
    }

    /**
     * A guard is source text that evaluates to whether a value has settled, or one of these two.
     * Dynamic guards are always parenthesized, so they nest as operands.
     */
    static final String SETTLED = "true", UNSETTLED = "false";
    /** A longer guard is treated as unsettled, which only holds a value a little longer. */
    private static final int GUARD_LIMIT = 2000;

    private static String and(String a, String b) {
        if (a.equals(UNSETTLED) || b.equals(UNSETTLED)) return UNSETTLED;
        if (a.equals(SETTLED)) return b;
        if (b.equals(SETTLED) || a.equals(b)) return a;
        return a.length() + b.length() > GUARD_LIMIT ? UNSETTLED : "(" + a + " && " + b + ")";
    }

    private static boolean constant(String guard) { return guard.equals(SETTLED) || guard.equals(UNSETTLED); }

    /**
     * Whether a value has settled, read the way the evaluator reads it. A name is unsettled while
     * its statement streams or is not written yet, and a value through what it evaluates: in
     * {@code c ? a : b} only the branch {@code c} picks counts, once {@code c} has settled, and
     * likewise the right side of {@code &&} and {@code ||} only when the left side does not decide.
     * Which branch that is depends on values only the evaluator has, so the answer is a guard: an
     * expression that the parsed text evaluates along with the slot it holds. A literal condition
     * is decided here.
     */
    private static final class Settledness {
        private final CharSequence source;
        private final Analysis[] analyses;
        private final Map<String, Integer> live;
        private final Set<String> unsettled;
        private final int pending;
        private final Map<String, String> statements = new HashMap<>();

        Settledness(CharSequence source, Analysis[] analyses, Map<String, Integer> live, Set<String> unsettled,
                    int pending) {
            this.source = source;
            this.analyses = analyses;
            this.live = live;
            this.unsettled = unsettled;
            this.pending = pending;
        }

        /** The guard of the slot from {@code start} to {@code end} of a statement. */
        String of(Analysis analysis, int start, int end) {
            var tree = analysis.slot(source, start, end);
            return tree == null ? UNSETTLED : guard(tree, Set.of(), analysis.loops);
        }

        /** The guard of the statement named {@code name}, the one a reader sees. */
        private String statement(String name) {
            if (!unsettled.contains(name)) return SETTLED;
            Integer k = live.get(name);
            if (k == null || k == pending) return UNSETTLED;
            var known = statements.get(name);
            if (known != null) return known;
            // Until it is known, and on a cycle, the statement waits.
            statements.put(name, UNSETTLED);
            var tree = analyses[k].tree(source);
            String guard = tree == null ? UNSETTLED : guard(tree, Set.of(), Set.of());
            statements.put(name, guard);
            return guard;
        }

        /**
         * The guard of {@code node}. {@code bound} holds the loop variables bound inside the value
         * read, which a guard outside it cannot name; {@code shadow} the loop variables of the
         * statement the guard goes into, which would hide a statement another guard names.
         */
        private String guard(Expr node, Set<String> bound, Set<String> shadow) {
            switch (node.kind) {
                case Expr.REF -> {
                    if (bound.contains(node.name)) return SETTLED;
                    String guard = statement(node.name);
                    return !constant(guard) && mentions(guard, shadow) ? UNSETTLED : guard;
                }
                case Expr.EACH -> {
                    String guard = guard(node.parts.get(0), bound, shadow);
                    if (node.parts.size() < 2 || guard.equals(UNSETTLED)) return guard;
                    var inner = new HashSet<>(bound);
                    if (node.name != null) inner.add(node.name);
                    return and(guard, guard(node.parts.get(1), inner, shadow));
                }
                case Expr.COND, Expr.AND, Expr.OR -> {
                    var test = node.parts.get(0);
                    String first = guard(test, bound, shadow);
                    if (first.equals(UNSETTLED)) return UNSETTLED;
                    Boolean truth = test.truth();
                    String then, otherwise;
                    if (node.kind == Expr.COND) {
                        if (truth != null) return and(first, guard(node.parts.get(truth ? 1 : 2), bound, shadow));
                        then = guard(node.parts.get(1), bound, shadow);
                        otherwise = guard(node.parts.get(2), bound, shadow);
                    } else {
                        // && is decided by a falsy left side, || by a truthy one.
                        boolean and = node.kind == Expr.AND;
                        if (truth != null && truth != and) return first;
                        String right = guard(node.parts.get(1), bound, shadow);
                        if (truth != null) return and(first, right);
                        then = and ? right : SETTLED;
                        otherwise = and ? SETTLED : right;
                    }
                    if (then.equals(otherwise)) return and(first, then);
                    if (test.mentions(bound) || !plain(test.source(source))) return and(first, and(then, otherwise));
                    return and(first, "(" + test.source(source) + " ? " + then + " : " + otherwise + ")");
                }
                case Expr.OTHER -> {
                    String guard = SETTLED;
                    for (var part : node.parts) {
                        guard = and(guard, guard(part, bound, shadow));
                        if (guard.equals(UNSETTLED)) break;
                    }
                    return guard;
                }
                default -> {
                    return SETTLED;
                }
            }
        }

        /** Whether a condition's text can go into a guard on one line. */
        private static boolean plain(String text) {
            return text.indexOf('#') < 0 && !text.contains("//") && text.indexOf('\n') < 0 && text.indexOf('\r') < 0;
        }

        private static boolean mentions(String guard, Set<String> words) {
            for (String word : words) {
                for (int at = guard.indexOf(word); at >= 0; at = guard.indexOf(word, at + 1)) {
                    int after = at + word.length();
                    if ((at == 0 || !Classifier.isWord(guard.charAt(at - 1)))
                            && (after == guard.length() || !Classifier.isWord(guard.charAt(after)))) return true;
                }
            }
            return false;
        }
    }

    /**
     * A value read as an expression: enough of it to tell what evaluation reaches. The operators
     * bind as in JavaScript: {@code ?:} loosest, then {@code ||}, then {@code &&}, then the rest,
     * whose order does not matter here. Items need no commas between them (§1.5).
     */
    static final class Expr {
        static final int VALUE = 0, TRUE = 1, FALSE = 2, REF = 3, COND = 4, AND = 5, OR = 6, EACH = 7, OTHER = 8, GROUP = 9;

        final int kind, start, end;
        final String name;
        final List<Expr> parts;

        private Expr(int kind, int start, int end, String name, List<Expr> parts) {
            this.kind = kind;
            this.start = start;
            this.end = end;
            this.name = name;
            this.parts = parts;
        }

        /** The value from {@code from} to {@code to}, or null when it does not read whole. */
        static Expr read(CharSequence source, int from, int to) {
            var reader = new Reader(source, from, to);
            try {
                var expr = reader.ternary();
                reader.space();
                return reader.at == to ? expr : null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        String source(CharSequence text) { return text.subSequence(start, end).toString(); }

        /** Whether a literal is truthy, or null when only evaluation can tell. */
        Boolean truth() {
            return switch (kind) {
                case TRUE -> true;
                case FALSE -> false;
                case GROUP -> parts.get(0).truth();
                default -> null;
            };
        }

        boolean mentions(Set<String> names) {
            if (names.isEmpty()) return false;
            if (kind == REF) return names.contains(name);
            for (var part : parts) if (part.mentions(names)) return true;
            return false;
        }

        private static final class Reader {
            private final CharSequence text;
            private final int to;
            private int at;

            Reader(CharSequence text, int from, int to) {
                this.text = text;
                this.to = to;
                this.at = from;
            }

            private IllegalArgumentException fail() { return new IllegalArgumentException(); }

            void space() {
                while (at < to) {
                    char c = text.charAt(at);
                    if (c == ' ' || c == '\t' || c == '\r' || c == '\n') at++;
                    else if (c == '#' || c == '/' && at + 1 < to && text.charAt(at + 1) == '/') {
                        while (at < to && text.charAt(at) != '\n') at++;
                    } else break;
                }
            }

            private boolean next(String token) {
                space();
                if (at + token.length() > to) return false;
                for (int k = 0; k < token.length(); k++) if (text.charAt(at + k) != token.charAt(k)) return false;
                at += token.length();
                return true;
            }

            private char peek() {
                space();
                if (at >= to) throw fail();
                return text.charAt(at);
            }

            Expr ternary() {
                var test = or();
                if (!next("?")) return test;
                var then = ternary();
                if (!next(":")) throw fail();
                var otherwise = ternary();
                return new Expr(COND, test.start, otherwise.end, null, List.of(test, then, otherwise));
            }

            private Expr or() {
                var left = and();
                while (next("||")) {
                    var right = and();
                    left = new Expr(OR, left.start, right.end, null, List.of(left, right));
                }
                return left;
            }

            private Expr and() {
                var left = binary();
                while (next("&&")) {
                    var right = binary();
                    left = new Expr(AND, left.start, right.end, null, List.of(left, right));
                }
                return left;
            }

            private static final String[] OPERATORS = {"===", "!==", "==", "!=", "<=", ">=", "<", ">", "+", "-", "*", "/", "%"};

            /** Operands joined by any other operator, as one node, since only the operands matter. */
            private Expr binary() {
                var first = unary();
                List<Expr> parts = null;
                while (true) {
                    String found = null;
                    for (String op : OPERATORS) {
                        int mark = at;
                        if (next(op)) {
                            found = op;
                            break;
                        }
                        at = mark;
                    }
                    if (found == null) {
                        return parts == null ? first
                                : new Expr(OTHER, first.start, parts.get(parts.size() - 1).end, null, parts);
                    }
                    if (parts == null) {
                        parts = new ArrayList<>();
                        parts.add(first);
                    }
                    parts.add(unary());
                }
            }

            private Expr unary() {
                char c = peek();
                if (c == '!' || c == '-' || c == '+') {
                    int start = at++;
                    var operand = unary();
                    return new Expr(OTHER, start, operand.end, null, List.of(operand));
                }
                return postfix();
            }

            private Expr postfix() {
                var value = primary();
                while (true) {
                    int mark = at;
                    if (next(".")) {
                        space();
                        int start = at;
                        while (at < to && Classifier.isWord(text.charAt(at))) at++;
                        if (at == start) throw fail();
                        value = new Expr(OTHER, value.start, at, null, List.of(value));
                    } else if (next("[")) {
                        var index = ternary();
                        if (!next("]")) throw fail();
                        value = new Expr(OTHER, value.start, at, null, List.of(value, index));
                    } else {
                        at = mark;
                        return value;
                    }
                }
            }

            private Expr primary() {
                char c = peek();
                int start = at;
                if (c == '"' || c == '\'') {
                    at++;
                    while (true) {
                        if (at >= to) throw fail();
                        char d = text.charAt(at++);
                        if (d == '\\') at++;
                        else if (d == c) break;
                    }
                    return new Expr(VALUE, start, at, null, List.of());
                }
                if (c >= '0' && c <= '9') {
                    // As the Classifier reads it: only digits follow an exponent's sign, so the x of 1e-x is a name.
                    while (at < to) {
                        char d = text.charAt(at);
                        if ((d == '+' || d == '-') && (text.charAt(at - 1) == 'e' || text.charAt(at - 1) == 'E')) {
                            at++;
                            while (at < to && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
                            break;
                        }
                        if (!Classifier.isWord(d) && d != '.') break;
                        at++;
                    }
                    return new Expr(VALUE, start, at, null, List.of());
                }
                if (c == '$' || c == '@' || Classifier.isLetter(c)) {
                    at++;
                    while (at < to && Classifier.isWord(text.charAt(at))) at++;
                    String word = text.subSequence(start, at).toString();
                    int mark = at;
                    while (at < to && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) at++;
                    if (at < to && text.charAt(at) == '(') {
                        at++;
                        if (word.equals("@Each")) return each(start);
                        var args = items(')');
                        return new Expr(OTHER, start, at, null, args);
                    }
                    at = mark;
                    if (c == '$' || c == '@') return new Expr(VALUE, start, at, null, List.of());
                    return switch (word) {
                        case "true" -> new Expr(TRUE, start, at, null, List.of());
                        case "false", "null" -> new Expr(FALSE, start, at, null, List.of());
                        default -> new Expr(REF, start, at, word, List.of());
                    };
                }
                at++;
                if (c == '(') {
                    var inner = ternary();
                    if (!next(")")) throw fail();
                    return new Expr(GROUP, start, at, null, List.of(inner));
                }
                if (c == '[') {
                    var items = items(']');
                    return new Expr(OTHER, start, at, null, items);
                }
                if (c == '{') {
                    var values = new ArrayList<Expr>();
                    while (!next("}")) {
                        if (next(",")) continue;
                        // A key: a word, a string or a number, which is not a reference.
                        var key = primary();
                        if (key.kind == OTHER || key.kind == GROUP || !next(":")) throw fail();
                        values.add(ternary());
                    }
                    return new Expr(OTHER, start, at, null, values);
                }
                throw fail();
            }

            /** Items up to {@code close}, with or without commas between them. */
            private List<Expr> items(char close) {
                var items = new ArrayList<Expr>();
                while (!next(String.valueOf(close))) {
                    if (next(",")) continue;
                    items.add(ternary());
                }
                return items;
            }

            /** {@code @Each(list, "r", template)}: the template sees {@code r} as its loop variable. */
            private Expr each(int start) {
                var args = items(')');
                String loop = null;
                if (args.size() > 1) {
                    var name = args.get(1);
                    String raw = name.source(text);
                    if (name.kind == REF) loop = name.name;
                    else if (name.kind == VALUE && raw.length() >= 2 && (raw.charAt(0) == '"' || raw.charAt(0) == '\''))
                        loop = raw.substring(1, raw.length() - 1);
                }
                var parts = new ArrayList<Expr>();
                parts.add(args.isEmpty() ? new Expr(VALUE, start, start, null, List.of()) : args.get(0));
                if (args.size() > 2) parts.add(args.get(2));
                return new Expr(EACH, start, at, loop, parts);
            }
        }
    }

    private Analysis analysis(CharSequence source, int k, int from, int to, boolean open) {
        if (!open && k < finished.size() && finished.get(k) != null
                && finished.get(k).from == from && finished.get(k).to == to) return finished.get(k);
        var analysis = new Classifier(source, from, to, open, functions).run();
        if (!open) {
            while (finished.size() <= k) finished.add(null);
            finished.set(k, analysis);
        }
        return analysis;
    }

    /**
     * Reads a statement's value and finds each reference and whether a slot computes with it. A
     * slot is an argument of a call, an item of a list, a value of an object, or the statement's
     * value. A group or an index belongs to the slot around it.
     */
    private static final class Classifier {
        private static final int STATEMENT = 0, CALL = 1, FUNCTION = 2, ARRAY = 3, OBJECT = 4, GROUP = 5, INDEX = 6;

        private final CharSequence text;
        private final int from, to;
        private final boolean open;
        private final Predicate<String> functions;
        private final List<Ref> refs = new ArrayList<>();
        private final Set<String> names = new LinkedHashSet<>();
        private final Set<String> loops = new HashSet<>();
        private final ArrayDeque<Frame> frames = new ArrayDeque<>();
        private boolean operand, member;

        Classifier(CharSequence source, int from, int to, boolean open, Predicate<String> functions) {
            this.text = source;
            this.from = from;
            this.to = to;
            this.open = open;
            this.functions = functions;
        }

        private static final class Frame {
            final int type;
            /** Whether this frame and those inside it are arguments of a function call. */
            final boolean strict;
            final Frame owner;
            int slotStart, arg;
            boolean computed, keyed, each;
            String loop;
            /** The component a CALL frame calls. */
            String name;
            /** References in the slot, and the unit each computes in so far. */
            List<Unit> pending = new ArrayList<>();

            Frame(int type, boolean strict, Frame owner, int slotStart) {
                this.type = type;
                this.strict = strict;
                this.owner = owner == null ? this : owner;
                this.slotStart = slotStart;
            }

            boolean slots() { return type != GROUP && type != INDEX; }
        }

        private Analysis run() {
            frames.push(new Frame(STATEMENT, false, null, skip(from)));
            int i = from;
            while (i < to) {
                char c = text.charAt(i);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    i++;
                    continue;
                }
                if (c == '#' || c == '/' && i + 1 < to && text.charAt(i + 1) == '/') {
                    while (i < to && text.charAt(i) != '\n') i++;
                    continue;
                }
                if (c == '"' || c == '\'') {
                    int start = i;
                    nextSlot(i);
                    i = string(i, c);
                    if (top().each && top().arg == 1 && top().loop == null) {
                        top().loop = text.subSequence(start + 1, Math.max(start + 1, i - 1)).toString();
                        loops.add(top().loop);
                    }
                    value();
                    continue;
                }
                if (c >= '0' && c <= '9') {
                    nextSlot(i);
                    i = number(i);
                    value();
                    continue;
                }
                if (c == '$' || c == '@' || isLetter(c)) {
                    int start = i;
                    nextSlot(i);
                    i++;
                    while (i < to && isWord(text.charAt(i))) i++;
                    word(start, i);
                    if (resume >= 0) {
                        i = resume;
                        resume = -1;
                    }
                    continue;
                }
                switch (c) {
                    case '(' -> push(GROUP, i);
                    case '[' -> {
                        if (operand) push(INDEX, i);
                        else push(ARRAY, i);
                    }
                    case '{' -> {
                        nextSlot(i);
                        push(OBJECT, i);
                    }
                    case ')', ']', '}' -> close(i);
                    case ',' -> {
                        var top = top();
                        if (top.slots()) {
                            end(top, i);
                            top.slotStart = skip(i + 1);
                            top.arg++;
                            top.keyed = false;
                        }
                        operand = false;
                    }
                    case ':' -> {
                        var top = top();
                        if (top.type == OBJECT && !top.keyed) {
                            top.keyed = true;
                            top.slotStart = skip(i + 1);
                        } else computed();
                        operand = false;
                    }
                    case '.' -> {
                        // A member or a column plucked from the data reads it directly, as it grows.
                        member = true;
                        operand = false;
                    }
                    default -> {
                        computed();
                        operand = false;
                    }
                }
                i++;
            }
            while (!frames.isEmpty()) {
                var top = frames.peek();
                if (top.slots()) end(top, open ? -1 : to);
                frames.pop();
            }
            boolean tool = false;
            int first = skip(from);
            for (String call : List.of("Query", "Mutation")) {
                if (regionIs(first, call)) {
                    int after = first + call.length();
                    while (after < to && (text.charAt(after) == ' ' || text.charAt(after) == '\t')) after++;
                    tool |= after < to && text.charAt(after) == '(';
                }
            }
            return new Analysis(from, to, refs, names, loops, tool);
        }

        private Frame top() { return frames.peek(); }

        /** A reference in {@link #refs} and its unit so far: start and end, or -1, and the call it is an argument of. */
        private static final class Unit {
            final int ref;
            int start = -1, end = -1, arg = -1;
            String component;

            Unit(int ref) { this.ref = ref; }
        }

        /**
         * An operand starts at {@code at}. Right after a finished one in a call, a list or an
         * object, it starts the next slot, as a comma would (§1.5), as {@link TailScanner} reads
         * it. A bracket after an operand indexes it, and a parenthesis groups, so neither does.
         */
        private void nextSlot(int at) {
            if (!operand) return;
            var top = top();
            if (top.type != CALL && top.type != FUNCTION && top.type != ARRAY && top.type != OBJECT) return;
            end(top, at);
            top.slotStart = at;
            top.arg++;
            top.keyed = false;
            operand = false;
        }

        private void word(int start, int end) {
            char first = text.charAt(start);
            int after = end;
            while (after < to && (text.charAt(after) == ' ' || text.charAt(after) == '\t')) after++;
            boolean call = after < to && text.charAt(after) == '(';
            String name = text.subSequence(first == '@' || first == '$' ? start + 1 : start, end).toString();
            if (member) {
                member = false;
                value();
                return;
            }
            if (call) {
                int type = first == '@' && functions.test(name) ? FUNCTION : CALL;
                if (type == FUNCTION) computed();
                operand = false;
                var frame = new Frame(type, type == FUNCTION || top().owner.strict, null, skip(after + 1));
                frame.each = first == '@' && name.equals("Each");
                if (type == CALL && first != '@') frame.name = name;
                frames.push(frame);
                // The parenthesis is read here.
                skipTo(after);
                return;
            }
            var top = top();
            if (first == '$' || first == '@' || name.equals("true") || name.equals("false") || name.equals("null")) {
                value();
                return;
            }
            if (top.type == OBJECT && !top.keyed) {
                // A key.
                operand = true;
                return;
            }
            if (top.each && top.arg == 1) {
                // The loop variable's name, written bare.
                if (top.loop == null) {
                    top.loop = name;
                    loops.add(name);
                }
                value();
                return;
            }
            if (!inScope(name)) {
                names.add(name);
                refs.add(new Ref(name, start - from, -1, -1, null, -1));
                top.owner.pending.add(new Unit(refs.size() - 1));
            }
            value();
        }

        /** The parenthesis after a call's name is at {@code at}: the loop skips it by resuming after it. */
        private void skipTo(int at) { resume = at + 1; }

        private int resume = -1;

        private void value() { operand = true; }

        private void computed() { top().owner.computed = true; }

        private boolean inScope(String name) {
            for (Frame frame : frames) {
                if (frame.each && frame.arg == 2 && name.equals(frame.loop)) return true;
            }
            return false;
        }

        private void push(int type, int at) {
            operand = false;
            var top = top();
            if (type == GROUP || type == INDEX) frames.push(new Frame(type, top.owner.strict, top.owner, at + 1));
            else frames.push(new Frame(type, top.owner.strict, null, skip(at + 1)));
        }

        private void close(int at) {
            if (frames.size() < 2) return;
            var top = frames.pop();
            if (top.slots()) end(top, at);
            operand = true;
            member = false;
        }

        /**
         * The current slot of {@code frame} ends at {@code end}, or is open when -1. A computed slot
         * is the unit of every reference in it so far, which a computed slot around it replaces.
         * A component call's slots start afresh, unless they are inside a function call.
         */
        private void end(Frame frame, int end) {
            if (frame.computed || frame.strict || frame.type == FUNCTION) {
                int unitEnd = end < 0 ? -1 : trimEnd(frame.slotStart, end) - from;
                for (Unit unit : frame.pending) {
                    unit.start = frame.slotStart - from;
                    unit.end = unitEnd;
                    unit.component = frame.name;
                    unit.arg = frame.name == null ? -1 : frame.arg;
                }
            }
            if ((frame.type == CALL || frame.type == STATEMENT) && !frame.strict) {
                for (Unit unit : frame.pending) {
                    var r = refs.get(unit.ref);
                    refs.set(unit.ref, new Ref(r.name(), r.at(), unit.start, unit.start < 0 ? -1 : unit.end,
                            unit.start < 0 ? null : unit.component, unit.start < 0 ? -1 : unit.arg));
                }
            } else {
                var parent = parentOf(frame);
                if (frame.type == FUNCTION) parent.owner.computed = true;
                parent.owner.pending.addAll(frame.pending);
            }
            frame.pending = new ArrayList<>();
            frame.computed = false;
        }

        private Frame parentOf(Frame frame) {
            var it = frames.iterator();
            boolean found = false;
            while (it.hasNext()) {
                var next = it.next();
                if (found) return next;
                if (next == frame) found = true;
            }
            // The frame was popped already: the top is its parent.
            return frames.peek();
        }

        private int skip(int at) {
            while (at < to && (text.charAt(at) == ' ' || text.charAt(at) == '\t' || text.charAt(at) == '\r'
                    || text.charAt(at) == '\n')) at++;
            return at;
        }

        private int trimEnd(int start, int end) {
            while (end > start && Character.isWhitespace(text.charAt(end - 1))) end--;
            return end;
        }

        private int string(int i, char quote) {
            i++;
            while (i < to) {
                char c = text.charAt(i);
                if (c == '\\') i += 2;
                else if (c == quote) return i + 1;
                else i++;
            }
            return to;
        }

        /**
         * The end of the number at {@code i}. A sign right after an exponent marker belongs to the
         * number, and only digits follow it there, so the {@code x} of {@code 1e-x} is a reference.
         */
        private int number(int i) {
            while (i < to) {
                char c = text.charAt(i);
                if ((c == '+' || c == '-') && (text.charAt(i - 1) == 'e' || text.charAt(i - 1) == 'E')) {
                    i++;
                    while (i < to && text.charAt(i) >= '0' && text.charAt(i) <= '9') i++;
                    return i;
                }
                if (!isWord(c) && c != '.') return i;
                i++;
            }
            return i;
        }

        private boolean regionIs(int at, String word) {
            if (at + word.length() > to) return false;
            for (int k = 0; k < word.length(); k++) if (text.charAt(at + k) != word.charAt(k)) return false;
            return at + word.length() == to || !isWord(text.charAt(at + word.length()));
        }

        private static boolean isLetter(char c) { return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_'; }

        private static boolean isWord(char c) { return isLetter(c) || c >= '0' && c <= '9'; }
    }
}
