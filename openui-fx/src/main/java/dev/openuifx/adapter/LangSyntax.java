package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The only use of openui-lang's module-internal syntax types: its lexer ({@code Lexer},
 * {@code TokenList}, {@code TokenKind}), its statement splitter ({@code Statements},
 * {@code RawStmt}), its statement parser ({@code Parser.parseStatement}, {@code Statement}), the
 * syntax-tree walk ({@code Ast.walk}), the built-in name table ({@code Builtins}) and the source
 * preparation of §1.2 ({@code ParserPreprocess}). Kotlin {@code internal} types compile to public
 * JVM classes, so Java can use them, but they are not API and may change in any release.
 *
 * <p>The adapter reads source the way the parser does, so that where it places a notice, holds a
 * slot or finds a cut-off call, it agrees with the parser token for token. This class gives the
 * rest of the adapter that view in its own types: {@link Tokens} and {@link Token} for the lexer,
 * {@link Row} for a statement, and public {@link AstNode}s for parsed expressions.
 * {@code LangInternalsBoundaryTest} fails if any other source file, except {@link LangInternals}
 * and {@link LanguageRules}, uses a module-internal declaration.
 *
 * <p>When it can go: openui-lang would need a public tokenizer, statement splitter and
 * statement parser. With those, each method here becomes a direct call.
 */
final class LangSyntax {
    private LangSyntax() {}

    /** The lexer's token kinds. A kind a later openui-lang adds reads as {@link #Other}. */
    enum Token {
        Newline, LParen, RParen, LBrack, RBrack, LBrace, RBrace, Comma, Colon, Equals,
        True, False, Null, EOF, Str, Num, Ident, Type, StateVar, Dot, Plus, Minus, Star, Slash, Percent,
        EqEq, NotEq, Greater, Less, GreaterEq, LessEq, And, Or, Not, Question, BuiltinCall, Other;

        private static final Token[] BY_KIND = map();

        private static Token[] map() {
            var kinds = TokenKind.values();
            var out = new Token[kinds.length];
            for (TokenKind kind : kinds) {
                Token token = Other;
                for (Token candidate : values()) if (candidate.name().equals(kind.name())) token = candidate;
                out[kind.ordinal()] = token;
            }
            return out;
        }

        static Token of(TokenKind kind) { return BY_KIND[kind.ordinal()]; }
    }

    /** A lexed text. Past the last token, {@link #kind} is {@link Token#EOF}. */
    static final class Tokens {
        private final TokenList list;

        private Tokens(TokenList list) { this.list = list; }

        int size() { return list.getSize(); }
        Token kind(int i) { return Token.of(list.kind(i)); }
        /** The source offset of an identifier, type name, state variable, newline or EOF, else -1. */
        int start(int i) { return list.start(i); }
        /** The text of a string, identifier, type name, state variable or {@code @} call. */
        String text(int i) { return list.text(i); }
        /** The value: a {@code String} for names and strings, a {@code Double} for numbers, else null. */
        Object value(int i) { return list.value(i); }
        /** The value as text, numbers included. */
        String string(int i) { return list.valueString(i); }
    }

    /** One statement of a text: its name and its source offsets, from the name to the line break that ends it. */
    static final class Row {
        private final RawStmt raw;

        private Row(RawStmt raw) { this.raw = raw; }

        /** The statement name, or null for a line that is not a statement. */
        String id() { return raw.id; }
        int start() { return raw.start; }
        int end() { return raw.end; }
        Tokens tokens() { return new Tokens(raw.tokens); }

        /** The statement's parsed expression, or null when it has none. */
        AstNode expression() { return Parser.INSTANCE.parseStatement(raw).expr; }
    }

    /** A prepared text with open strings and brackets closed, and its statements. */
    record Source(String text, boolean incomplete, List<Row> rows) {}

    static Tokens tokenize(String source) {
        LangInternals.requireCompatible();
        return new Tokens(Lexer.INSTANCE.tokenize(source));
    }

    /** The statements of {@code source} as it is, with no preparation. */
    static List<Row> split(String source) {
        LangInternals.requireCompatible();
        return rows(Statements.INSTANCE.split(Lexer.INSTANCE.tokenize(source)));
    }

    /**
     * The statements of {@code text} as the parser reads it: prepared (§1.2), with a statement the
     * text leaves open closed as the streaming parser closes it.
     */
    static Source statements(String text) {
        LangInternals.requireCompatible();
        var closed = Statements.INSTANCE.autoClose(LangInternals.preprocess(text));
        return new Source(closed.text, closed.wasIncomplete,
                rows(Statements.INSTANCE.split(Lexer.INSTANCE.tokenize(closed.text))));
    }

    private static List<Row> rows(List<RawStmt> raw) {
        var out = new ArrayList<Row>(raw.size());
        for (RawStmt row : raw) out.add(new Row(row));
        return out;
    }

    /** Visits {@code root} and every node below it. */
    static void walk(AstNode root, Consumer<AstNode> visit) {
        LangInternals.requireCompatible();
        Ast.INSTANCE.walk(root, node -> {
            visit.accept(node);
            return kotlin.Unit.INSTANCE;
        });
    }

    /** Whether {@code line} starts a statement, as the parser decides where one begins. */
    static boolean statementStart(String line) {
        LangInternals.requireCompatible();
        return ParserPreprocess.INSTANCE.isStatementStart(line);
    }

    /** Whether {@code name} is a built-in function or action. */
    static boolean builtin(String name) {
        LangInternals.requireCompatible();
        return Builtins.INSTANCE.isBuiltin(name);
    }

    /** Whether {@code name} is a built-in function, such as {@code Count}, rather than an action. */
    static boolean builtinFunction(String name) {
        LangInternals.requireCompatible();
        return Builtins.INSTANCE.isBuiltinFunction(name);
    }
}
