package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.*;
import java.util.regex.Pattern;

/** Corrections before Kotlin 1.3 lowers statements, while lexical scope and argument boundaries exist. */
final class LanguageRules {
    private static final Pattern BARE = Pattern.compile("(?<![@\\w])(?:"
            + String.join("|", Builtins.INSTANCE.getCALLS().keySet().stream().filter(n -> !n.equals("Action")).toList()) + ")\\s*\\(");
    private static final Pattern STATE_TAIL = Pattern.compile("\\$\\w+$");
    private final Map<String, Statement> definitions;
    private boolean changed;
    private int variable;

    private LanguageRules(Map<String, Statement> definitions) { this.definitions = definitions; }

    static ParseResult apply(Library library, String source, ParseResult original, boolean streaming) {
        boolean bare = BARE.matcher(source).find();
        if (!bare && !source.contains("steps") && !source.contains("@Each")
                && (!source.contains("[") || original.getMeta().getUnresolved().isEmpty())) return original;
        var closed = Statements.INSTANCE.autoClose(ParserPreprocess.INSTANCE.preprocess(source));
        var rows = Statements.INSTANCE.split(Lexer.INSTANCE.tokenize(closed.text));
        var statements = new LinkedHashMap<String, Statement>();
        boolean removed = false;
        for (var row : rows) {
            // An unfinished redefinition does not own the live statement until finish (§4).
            if (streaming && closed.wasIncomplete && row == rows.get(rows.size() - 1)
                    && statements.containsKey(row.id)) continue;
            var clean = bare ? discardArguments(row) : row;
            removed |= clean != row;
            statements.put(row.id, Parser.INSTANCE.parseStatement(clean));
        }
        var rules = new LanguageRules(statements);
        var rewritten = new LinkedHashMap<String, Statement>();
        statements.forEach((id, s) -> rewritten.put(id, new Statement(s.kind, id,
                rules.visit(s.expr, Map.of()), s.tooDeep)));
        if (!removed && !rules.changed) return original;
        var meta = original.getMeta();
        // Keep unresolved names even when their array slots were omitted. Discarded arguments
        // contribute neither references nor diagnostics.
        var before = removed ? Parser.INSTANCE.buildResult(statements, meta.getIncomplete(),
                meta.getStatementCount(), library, null).meta : meta;
        PartialRef partial = null;
        if (streaming && !rows.isEmpty()) {
            var tail = STATE_TAIL.matcher(source);
            if (tail.find() && !Pattern.compile(Pattern.quote(tail.group()) + "(?!\\w)")
                    .matcher(source.substring(0, tail.start())).find())
                partial = new PartialRef(tail.group(), Set.of(rewritten.get(rows.get(rows.size() - 1).id)));
        }
        var after = Parser.INSTANCE.buildResult(rewritten, meta.getIncomplete(), meta.getStatementCount(), library, partial);
        var corrected = new Meta(meta.getIncomplete(), before.getUnresolved(), after.meta.getOrphaned(),
                meta.getStatementCount(), after.meta.getErrors());
        return new ParseResult(library, () -> new com.openui.lang.Program(library, after.root, after.rootExpression,
                corrected, after.stateDeclarations, after.queryStatements, after.mutationStatements));
    }

    private static RawStmt discardArguments(RawStmt row) {
        var t = row.tokens;
        TokenList out = null;
        int copy = 0;
        for (int i = 0; i < t.getSize(); i++) {
            if (t.kind(i) != TokenKind.Type || t.kind(i + 1) != TokenKind.LParen
                    || !Builtins.INSTANCE.isBuiltin(t.text(i)) || t.text(i).equals("Action")) continue;
            if (out == null) out = new TokenList(t.getSize());
            for (; copy <= i; copy++) out.add(t.kind(copy), t.value(copy), t.start(copy));
            int depth = 1;
            while (++copy < t.getSize()) {
                if (t.kind(copy) == TokenKind.LParen) depth++;
                if (t.kind(copy) == TokenKind.RParen && --depth == 0) break;
            }
            i = copy++;
        }
        if (out == null) return row;
        for (; copy < t.getSize(); copy++) out.add(t.kind(copy), t.value(copy), t.start(copy));
        return new RawStmt(row.id, row.idKind, out, row.start, row.end);
    }

    private AstNode visit(AstNode node, Map<String, String> scope) {
        if (node instanceof AstNode.Ref ref && scope.containsKey(ref.getName()))
            return new AstNode.Ref(scope.get(ref.getName()));
        if (node instanceof AstNode.Comp call) {
            if (call.getName().equals("Each") && call.getArgs().size() >= 3) {
                var args = call.getArgs().toArray(AstNode[]::new);
                String name = args[1] instanceof AstNode.Str s ? s.getValue()
                        : args[1] instanceof AstNode.Ref r ? r.getName() : "";
                if (!name.isEmpty()) {
                    args[0] = visit(args[0], scope);
                    var inner = new HashMap<>(scope);
                    // A NUL cannot occur in a source identifier. Only the template sees this binding.
                    String local = scope.containsKey(name) || definitions.containsKey(name) ? "\0each" + variable++ : name;
                    inner.put(name, local);
                    args[1] = new AstNode.Str(local);
                    args[2] = visit(args[2], inner);
                    changed |= !local.equals(name);
                    return call(call, args);
                }
            }
            return call(call, children(call.getArgs(), scope));
        }
        if (node instanceof AstNode.Arr array) {
            var items = new ArrayList<AstNode>();
            for (var item : array.getElements()) {
                if (item instanceof AstNode.Ref ref && !scope.containsKey(ref.getName())
                        && !definitions.containsKey(ref.getName())) changed = true;
                else items.add(visit(item, scope));
            }
            return new AstNode.Arr(items.toArray(AstNode[]::new), false);
        }
        if (node instanceof AstNode.Obj obj) {
            int index = obj.getKeys().indexOf("steps");
            if (index >= 0 && obj.getValues().get(index) instanceof AstNode.Arr steps
                    && steps.getElements().stream().anyMatch(v -> v instanceof AstNode.Null || v instanceof AstNode.Str)) {
                // A plain JSON recipe is inert data. Never promote an object containing calls or bindings.
                var data = literal(obj);
                if (data != null) {
                    changed = true;
                    return new AstNode.Value(data);
                }
            }
            return new AstNode.Obj(obj.getKeys().toArray(String[]::new), children(obj.getValues(), scope), false);
        }
        if (node instanceof AstNode.Member m) return new AstNode.Member(visit(m.getObj(), scope), m.getField(), false);
        if (node instanceof AstNode.Index i) return new AstNode.Index(visit(i.getObj(), scope), visit(i.getIndex(), scope), false);
        if (node instanceof AstNode.Assign a) return new AstNode.Assign(a.getTarget(), visit(a.getValue(), scope), false);
        if (node instanceof AstNode.UnaryOp u) return new AstNode.UnaryOp(u.getOp(), visit(u.getOperand(), scope), false);
        if (node instanceof AstNode.BinOp b) return new AstNode.BinOp(b.getOp(), visit(b.getLeft(), scope), visit(b.getRight(), scope), false);
        if (node instanceof AstNode.Ternary t) return new AstNode.Ternary(visit(t.getCond(), scope), visit(t.getThen(), scope), visit(t.getOtherwise(), scope), false);
        return node;
    }

    private AstNode[] children(List<AstNode> nodes, Map<String, String> scope) {
        var out = new AstNode[nodes.size()];
        for (int i = 0; i < out.length; i++) out[i] = visit(nodes.get(i), scope);
        return out;
    }

    private static AstNode call(AstNode.Comp call, AstNode[] args) {
        return new AstNode.Comp(call.getName(), args, null, null, call.isFunctionCall(), call.getComponentId(), false);
    }

    private static OpenUIValue literal(AstNode node) {
        if (node instanceof AstNode.Null) return Values.NIL;
        if (node instanceof AstNode.Str s) return Values.of(s.getValue());
        if (node instanceof AstNode.Num n) return Values.of(n.getValue());
        if (node instanceof AstNode.Bool b) return Values.of(b.getValue());
        if (node instanceof AstNode.Arr a) {
            var list = new ArrayList<OpenUIValue>();
            for (var item : a.getElements()) {
                var value = literal(item);
                if (value == null) return null;
                list.add(value);
            }
            return Values.of(list);
        }
        if (node instanceof AstNode.Obj o) {
            var map = new LinkedHashMap<String, OpenUIValue>();
            for (int i = 0; i < o.getKeys().size(); i++) {
                var value = literal(o.getValues().get(i));
                if (value == null) return null;
                if (!o.getKeys().get(i).equals("__proto__")) map.put(o.getKeys().get(i), value);
            }
            return Values.of(map);
        }
        return null;
    }
}
