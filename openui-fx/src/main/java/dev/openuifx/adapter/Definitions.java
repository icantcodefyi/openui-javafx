package dev.openuifx.adapter;

import java.util.*;

/**
 * The statements of one program text, as the parser prepares and splits them: what each
 * statement says, ignoring layout and comments, and which other statements it names.
 * The parse result exposes neither, and both outlive a reparse, unlike its syntax trees.
 */
final class Definitions {
    private record Statement(String source, Set<String> references) {}

    private static final Definitions NONE = new Definitions(Map.of());
    private final Map<String, Statement> statements;

    private Definitions(Map<String, Statement> statements) { this.statements = statements; }

    static Definitions of(String text) {
        try {
            var parsed = new HashMap<String, Statement>();
            for (var row : LangSyntax.split(LangInternals.preprocess(text))) {
                if (row.id() == null) continue;
                // A later statement with the same name replaces the earlier one, as in the parser.
                parsed.put(row.id(), statement(row.tokens()));
            }
            return new Definitions(parsed);
        } catch (RuntimeException unsupported) {
            // Text the lexer rejects outright has no statements to compare or link.
            return NONE;
        }
    }

    private static Statement statement(LangSyntax.Tokens tokens) {
        var source = new StringBuilder();
        var references = new HashSet<String>();
        int size = tokens.size();
        for (int i = 0; i < size; i++) {
            LangSyntax.Token kind = tokens.kind(i);
            if (kind == LangSyntax.Token.Newline) continue;
            source.append(kind.name()).append(' ').append(tokens.value(i)).append('\n');
            if ((kind == LangSyntax.Token.Ident || kind == LangSyntax.Token.Type) && tokens.value(i) instanceof String name
                    && reference(tokens, i, size)) references.add(name);
        }
        return new Statement(source.toString(), references);
    }

    /** A bare name, not a member after a dot, a call, or the key of an object entry or named argument. */
    private static boolean reference(LangSyntax.Tokens tokens, int i, int size) {
        LangSyntax.Token before = previous(tokens, i);
        LangSyntax.Token after = i + 1 < size ? tokens.kind(i + 1) : LangSyntax.Token.EOF;
        if (before == LangSyntax.Token.Dot || after == LangSyntax.Token.LParen) return false;
        return !(after == LangSyntax.Token.Colon && (before == null || before == LangSyntax.Token.LBrace
                || before == LangSyntax.Token.Comma || before == LangSyntax.Token.LParen));
    }

    private static LangSyntax.Token previous(LangSyntax.Tokens tokens, int i) {
        for (int j = i - 1; j >= 0; j--) if (tokens.kind(j) != LangSyntax.Token.Newline) return tokens.kind(j);
        return null;
    }

    boolean defines(String name) { return statements.containsKey(name); }

    /** What the statement says, independent of layout and comments, or null when it is not defined. */
    String source(String name) {
        var statement = statements.get(name);
        return statement == null ? null : statement.source();
    }

    /**
     * For each of the given names that is defined and reaches itself again, one cycle through it,
     * starting and ending with that name. Names in the same cycle are reported once.
     */
    List<List<String>> cycles(Collection<String> names) {
        var cycles = new ArrayList<List<String>>();
        var covered = new HashSet<String>();
        for (String name : new TreeSet<>(names)) {
            if (covered.contains(name) || !defines(name)) continue;
            var cycle = cycle(name);
            if (cycle == null) continue;
            covered.addAll(cycle);
            cycles.add(cycle);
        }
        return cycles;
    }

    /** The shortest path from a name back to itself, or null if there is none. */
    private List<String> cycle(String start) {
        var parent = new HashMap<String, String>();
        var queue = new ArrayDeque<String>();
        queue.add(start);
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            for (String next : new TreeSet<>(statements.get(current).references())) {
                if (next.equals(start)) {
                    var path = new ArrayList<String>();
                    for (String at = current; at != null; at = parent.get(at)) path.add(0, at);
                    path.add(start);
                    return path;
                }
                if (!statements.containsKey(next) || parent.containsKey(next)) continue;
                parent.put(next, current);
                queue.add(next);
            }
        }
        return null;
    }
}
