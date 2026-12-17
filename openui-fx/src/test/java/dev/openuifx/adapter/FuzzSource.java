package dev.openuifx.adapter;

import java.util.*;

/**
 * A small, independent reading of OpenUI Lang source for fuzz oracles: statement spans,
 * string literals, and the calls still open at the end of a prefix.
 */
final class FuzzSource {
    private FuzzSource() {}

    record Span(String name, int start, int end) {}
    /** A call whose closing parenthesis has not arrived, with its raw arguments so far. */
    record Call(String type, int start, List<String> args) {}

    /** Top-level statements, each from its name to the start of the next statement. */
    static List<Span> statements(String text) {
        var starts = new ArrayList<int[]>();
        var names = new ArrayList<String>();
        int depth = 0;
        boolean string = false, escape = false, lineStart = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (string) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') string = false;
                else if (c == '\n') string = false;
                continue;
            }
            if (lineStart && (Character.isLetter(c) || c == '$' || c == '_')) {
                int j = i + 1;
                while (j < text.length() && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '_')) j++;
                int k = j;
                while (k < text.length() && text.charAt(k) == ' ') k++;
                if (k < text.length() && text.charAt(k) == '=' && (k + 1 >= text.length() || text.charAt(k + 1) != '=')) {
                    starts.add(new int[]{i});
                    names.add(text.substring(i, j));
                    depth = 0;
                }
            }
            lineStart = c == '\n';
            if (c == '"') string = true;
            else if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
        }
        var spans = new ArrayList<Span>();
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1)[0] : text.length();
            spans.add(new Span(names.get(i), starts.get(i)[0], end));
        }
        return spans;
    }

    static Map<String, Integer> definitionCounts(String text) {
        var counts = new HashMap<String, Integer>();
        for (var span : statements(text)) counts.merge(span.name, 1, Integer::sum);
        return counts;
    }

    /** Decoded values of every terminated string literal. */
    static Set<String> completeLiterals(String text) {
        var result = new HashSet<String>();
        scan(text, result, null);
        return result;
    }

    /** Decoded value of a string literal the text ends inside, or null. */
    static String openLiteral(String text) {
        var open = new String[1];
        scan(text, null, open);
        return open[0];
    }

    private static void scan(String text, Set<String> complete, String[] open) {
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) != '"') { i++; continue; }
            var value = new StringBuilder();
            int j = i + 1;
            boolean closed = false;
            while (j < text.length()) {
                char c = text.charAt(j);
                if (c == '"') { closed = true; j++; break; }
                if (c == '\n') break;
                if (c == '\\') {
                    if (j + 1 >= text.length()) { j++; break; }
                    char e = text.charAt(j + 1);
                    switch (e) {
                        case 'n' -> value.append('\n');
                        case 't' -> value.append('\t');
                        case 'r' -> value.append('\r');
                        case 'u' -> {
                            if (j + 6 <= text.length()) {
                                try { value.append((char) Integer.parseInt(text.substring(j + 2, j + 6), 16)); }
                                catch (NumberFormatException ignored) {}
                                j += 4;
                            } else j = text.length() - 2;
                        }
                        default -> value.append(e);
                    }
                    j += 2;
                    continue;
                }
                value.append(c);
                j++;
            }
            if (closed) { if (complete != null) complete.add(value.toString()); }
            else if (j >= text.length() && open != null) open[0] = value.toString();
            i = j;
        }
    }

    /** Calls still open at the end of the text, outermost first. */
    static List<Call> openCalls(String text) {
        record Frame(String type, int start, List<String> args, int[] argStart) {}
        var stack = new ArrayDeque<Frame>();
        boolean string = false, escape = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (string) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"' || c == '\n') string = false;
                continue;
            }
            switch (c) {
                case '"' -> string = true;
                case '(', '[', '{' -> {
                    int j = i;
                    while (j > 0 && (Character.isLetterOrDigit(text.charAt(j - 1)) || text.charAt(j - 1) == '_')) j--;
                    String type = c == '(' && j < i ? text.substring(j, i) : String.valueOf(c);
                    stack.push(new Frame(type, j, new ArrayList<>(), new int[]{i + 1}));
                }
                case ',' -> {
                    var top = stack.peek();
                    if (top != null) {
                        top.args.add(text.substring(top.argStart[0], i));
                        top.argStart[0] = i + 1;
                    }
                }
                case ')', ']', '}' -> { if (!stack.isEmpty()) stack.pop(); }
                case '\n' -> {
                    // A new statement at column 0 ends every open call, as the parser does.
                    if (i + 1 < text.length() && !stack.isEmpty() && startsStatement(text, i + 1)) stack.clear();
                }
                default -> {}
            }
        }
        var calls = new ArrayList<Call>();
        var frames = new ArrayList<>(stack);
        Collections.reverse(frames);
        for (var f : frames) {
            var args = new ArrayList<>(f.args);
            args.add(text.substring(f.argStart[0]));
            calls.add(new Call(f.type, f.start, args));
        }
        return calls;
    }

    private static boolean startsStatement(String text, int at) {
        int j = at;
        if (j >= text.length() || !(Character.isLetter(text.charAt(j)) || text.charAt(j) == '$')) return false;
        while (j < text.length() && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '_' || text.charAt(j) == '$')) j++;
        while (j < text.length() && text.charAt(j) == ' ') j++;
        return j < text.length() && text.charAt(j) == '=' && (j + 1 >= text.length() || text.charAt(j + 1) != '=');
    }

    /** The decoded value of a raw argument that is a string literal, terminated or not. */
    static String stringArg(String raw) {
        String trimmed = raw.strip();
        if (!trimmed.startsWith("\"")) return null;
        var complete = completeLiterals(trimmed);
        String open = openLiteral(trimmed);
        if (open != null) return open;
        return complete.isEmpty() ? null : complete.iterator().next();
    }

    static boolean terminated(String raw) {
        String trimmed = raw.strip();
        return trimmed.startsWith("\"") && openLiteral(trimmed) == null;
    }
}
