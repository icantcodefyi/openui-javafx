package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.*;

/**
 * Corrections before Kotlin 1.3 lowers statements, while lexical scope and argument boundaries exist.
 *
 * <p>Why it exists: openui-lang 1.3.0, like TypeScript lang-core 1.3.0, differs from the written
 * specification on a few inputs. This class rewrites the parsed statements so that the result
 * follows the written rules:
 * <ul>
 *   <li>§1.5: a builtin, library function or library action called without {@code @}, such as
 *       {@code Count([1, 2])}, loses its arguments. {@code Action} is the exception.</li>
 *   <li>§2.1: {@code Query} or {@code Mutation} as a direct element of an array literal is in a value
 *       position wherever the array is, so it reports {@code inline-reserved} and is left out. As an
 *       object value it is in a computed expression and is null with no error.</li>
 *   <li>§2.3: an array leaves out a direct reference to a name that is not defined, and a direct
 *       reference that closes a cycle. Rendering starts at the entry (§2.2), so in a value
 *       statement the entry reaches, any reference to the entry closes one. The names stay in the
 *       unresolved list.</li>
 *   <li>§3.5: a nested {@code @Each} that reuses its parent's loop variable shadows it only in its
 *       own template. Colliding bindings are renamed there.</li>
 *   <li>§6.3: an object whose {@code steps} array is plain JSON stays data instead of becoming an
 *       action.</li>
 * </ul>
 * While streaming it also keeps the reference's behaviour that an unfinished redefinition does not
 * replace the live statement before finish (§4). The upstream parser gets that right on its own, but
 * this class parses the whole text again and must do the same. docs/spec-compatibility.md lists each
 * difference with the reference output, and {@code LanguageRulesTest} pins them.
 *
 * <p>When it can go: once openui-lang follows these rules itself, so that {@code LanguageRulesTest}
 * passes with {@code apply} returning the parser's result unchanged, this class and its two calls in
 * {@link Program} can be deleted.
 */
final class LanguageRules {
    private static final String[] BARE = Builtins.INSTANCE.getCALLS().keySet().stream()
            .filter(n -> !n.equals("Action")).toArray(String[]::new);
    /** {@link #BARE} plus each library's own functions and actions, per library. */
    private static final Map<Library, String[]> NAMES = Collections.synchronizedMap(new WeakHashMap<>());
    // Streaming applies the rules to every growing prefix. Content checks decide every reuse,
    // so a thread that alternates between unrelated programs only loses the speedup.
    private static final ThreadLocal<Memo> MEMO = ThreadLocal.withInitial(Memo::new);
    private final Map<String, Statement> definitions;
    private final List<String> lookups = new ArrayList<>();
    private boolean changed;
    /** The entry when rendering reaches the statement being rewritten from it, else null. */
    private String cycleTarget;
    /** Whether a reference to the entry was left out of an array. */
    private boolean closedEntry;
    /** The reserved calls left out of arrays in the statement being rewritten, in source order. */
    private List<String> reserved = new ArrayList<>();
    /** The reserved calls left out of arrays, by statement. */
    private final Map<String, List<String>> reservedBy = new LinkedHashMap<>();
    private int variable;

    private LanguageRules(Map<String, Statement> definitions) { this.definitions = definitions; }

    static ParseResult apply(Library library, String source, ParseResult original, boolean streaming) {
        var memo = MEMO.get();
        try {
            return apply(memo, library, source, original, streaming);
        } finally {
            // A finished document is not extended again, so do not keep its rows alive.
            if (!streaming) memo.clear();
        }
    }

    static ParseResult apply(Memo memo, Library library, String source, ParseResult original, boolean streaming) {
        var names = bareNames(library);
        boolean bare = hasBareCall(source, names);
        if (!bare && !source.contains("steps") && !source.contains("@Each") && !hasReservedName(source)
                && (!source.contains("[") || original.getMeta().getUnresolved().isEmpty())) return original;
        var closed = Statements.INSTANCE.autoClose(ParserPreprocess.INSTANCE.preprocess(source));
        var rows = memo.rows(closed.text);
        var entries = new LinkedHashMap<String, Memo.Entry>();
        var statements = new LinkedHashMap<String, Statement>();
        boolean removed = false;
        for (var row : rows) {
            // An unfinished redefinition does not own the live statement until finish (§4).
            if (streaming && closed.wasIncomplete && row == rows.get(rows.size() - 1)
                    && statements.containsKey(row.id)) continue;
            var entry = memo.parsed(row, bare ? names : null);
            removed |= entry.removed;
            entries.put(row.id, entry);
            statements.put(row.id, entry.statement);
        }
        var rules = new LanguageRules(statements);
        String entryId = entry(statements, library.getRootName());
        var reached = reached(entries, entryId);
        var rewritten = new LinkedHashMap<String, Statement>();
        entries.forEach((id, entry) -> rewritten.put(id, rules.rewrite(id, entry, reached.contains(id) ? entryId : null)));
        if (!removed && !rules.changed)
            return closesCycle(original.getMeta(), statements) ? withoutPlaceholders(library, LangInternals.program(original)) : original;
        var meta = original.getMeta();
        // Keep unresolved names even when their array slots were omitted. Discarded arguments
        // contribute neither references nor diagnostics.
        var before = removed ? Parser.INSTANCE.buildResult(statements, meta.getIncomplete(),
                meta.getStatementCount(), library, null).meta : meta;
        PartialRef partial = null;
        var tail = streaming && !rows.isEmpty() ? stateTail(source) : null;
        if (tail != null && !occursBefore(source, tail.name(), tail.start()))
            partial = new PartialRef(tail.name(), Set.of(rewritten.get(rows.get(rows.size() - 1).id)));
        var after = Parser.INSTANCE.buildResult(rewritten, meta.getIncomplete(), meta.getStatementCount(), library, partial);
        var unresolved = before.getUnresolved();
        if (rules.closedEntry && !unresolved.contains(entryId)) {
            unresolved = new ArrayList<>(unresolved);
            unresolved.add(entryId);
        }
        var corrected = new Meta(meta.getIncomplete(), unresolved, after.meta.getOrphaned(),
                meta.getStatementCount(), withInlineReserved(after.meta.getErrors(), rules.reservedBy, after.meta.getOrphaned()));
        boolean cycle = closesCycle(after.meta, rewritten);
        return new ParseResult(library, () -> new com.openui.lang.Program(library,
                cycle ? lowered(after.root) : after.root, cycle ? expression(after.rootExpression) : after.rootExpression,
                corrected, after.stateDeclarations, after.queryStatements, after.mutationStatements));
    }

    private static boolean hasReservedName(String source) {
        return source.contains("Query") || source.contains("Mutation");
    }

    /**
     * The parser's errors with an {@code inline-reserved} error for each reserved call left out of an
     * array, as the parser reports one in a value position. Orphans are never lowered, so they report
     * nothing, like the parser. Each statement's errors follow those the parser reported for it; the
     * errors of a statement the parser reported nothing for come before a trailing {@code no-root}.
     */
    private static List<OpenUIError> withInlineReserved(List<OpenUIError> errors, Map<String, List<String>> reservedBy,
                                                        List<String> orphaned) {
        if (reservedBy.isEmpty()) return errors;
        var out = new ArrayList<>(errors);
        reservedBy.forEach((id, names) -> {
            if (orphaned.contains(id)) return;
            int at = -1;
            for (int i = 0; i < out.size(); i++) if (id.equals(out.get(i).getStatementId())) at = i + 1;
            if (at < 0) {
                at = out.size();
                while (at > 0 && out.get(at - 1).getCode() == OpenUIErrorCode.NoRoot) at--;
            }
            for (String name : names) out.add(at++, inlineReserved(id, name));
        });
        return out;
    }

    /** The error Kotlin 1.3.0 reports for a reserved call in a value position. */
    static OpenUIError inlineReserved(String statementId, String name) {
        return new OpenUIError(OpenUIErrorSource.Parser, OpenUIErrorCode.InlineReserved,
                name + "() must be declared as a top-level statement, not used inline as a value",
                statementId, name, null, null, "Declare as a top-level statement: myVar = " + name + "(...)", null);
    }

    /** The entry of §2.2: {@code root}, else the first value statement that calls the library's root component. */
    private static String entry(Map<String, Statement> statements, String rootName) {
        if (statements.containsKey("root")) return "root";
        for (var s : statements.values()) {
            if (s.kind == Statement.Kind.Value && Parser.INSTANCE.isComponentCall(s.expr)
                    && ((AstNode.Comp) s.expr).getName().equals(rootName)) return s.id;
        }
        return null;
    }

    /** Value statements that rendering evaluates from the entry, the entry included. */
    private static Set<String> reached(Map<String, Memo.Entry> entries, String entryId) {
        var start = entryId == null ? null : entries.get(entryId);
        if (start == null || start.statement.kind != Statement.Kind.Value) return Set.of();
        var reached = new HashSet<String>();
        var queue = new ArrayDeque<String>();
        reached.add(entryId);
        queue.add(entryId);
        while (!queue.isEmpty()) {
            for (String name : entries.get(queue.removeFirst()).references()) {
                var next = entries.get(name);
                if (next != null && next.statement.kind == Statement.Kind.Value && reached.add(name)) queue.add(name);
            }
        }
        return reached;
    }

    /** The statement names {@code node} refers to, leaving out loop variables in their templates. */
    private static void references(AstNode node, Set<String> scope, Set<String> out) {
        if (node instanceof AstNode.Ref ref) {
            if (!scope.contains(ref.getName())) out.add(ref.getName());
        } else if (node instanceof AstNode.Comp call) {
            var args = call.getArgs();
            String name = call.getName().equals("Each") && args.size() >= 3
                    ? args.get(1) instanceof AstNode.Str s ? s.getValue() : args.get(1) instanceof AstNode.Ref r ? r.getName() : ""
                    : "";
            if (name.isEmpty()) {
                for (var arg : args) references(arg, scope, out);
                return;
            }
            references(args.get(0), scope, out);
            var inner = new HashSet<>(scope);
            inner.add(name);
            for (int i = 2; i < args.size(); i++) references(args.get(i), i == 2 ? inner : scope, out);
        } else if (node instanceof AstNode.Arr array) {
            for (var item : array.getElements()) references(item, scope, out);
        } else if (node instanceof AstNode.Obj obj) {
            for (var value : obj.getValues()) references(value, scope, out);
        } else if (node instanceof AstNode.Member m) {
            references(m.getObj(), scope, out);
        } else if (node instanceof AstNode.Index i) {
            references(i.getObj(), scope, out);
            references(i.getIndex(), scope, out);
        } else if (node instanceof AstNode.Assign a) {
            references(a.getValue(), scope, out);
        } else if (node instanceof AstNode.UnaryOp u) {
            references(u.getOperand(), scope, out);
        } else if (node instanceof AstNode.BinOp b) {
            references(b.getLeft(), scope, out);
            references(b.getRight(), scope, out);
        } else if (node instanceof AstNode.Ternary t) {
            references(t.getCond(), scope, out);
            references(t.getThen(), scope, out);
            references(t.getOtherwise(), scope, out);
        }
    }

    /**
     * Whether a defined name is unresolved, which only a reference that closes a cycle causes.
     * Undefined names were already removed from arrays, so most programs skip the walk below.
     */
    private static boolean closesCycle(Meta meta, Map<String, Statement> statements) {
        for (String name : meta.getUnresolved()) if (statements.containsKey(name)) return true;
        return false;
    }

    private static ParseResult withoutPlaceholders(Library library, com.openui.lang.Program p) {
        return new ParseResult(library, () -> new com.openui.lang.Program(library, lowered(p.root),
                expression(p.rootExpression), p.meta, p.stateDeclarations, p.queryStatements, p.mutationStatements));
    }

    /**
     * §2.3: a reference that closes a cycle is unresolved at that point, so as a direct array entry
     * it is left out. Kotlin 1.3.0 lowers it in an expression to a placeholder that evaluates to null,
     * and materializes each path separately, so the placeholders mark exactly those references.
     * Value positions already drop them. Rebuilds only the nodes on the way to a placeholder.
     */
    private static Lowered lowered(Lowered node) {
        if (node instanceof Lowered.Expr e) {
            var ast = expression(e.ast);
            return ast == e.ast ? node : new Lowered.Expr(ast);
        }
        if (node instanceof LElement element) {
            var props = (LObj) lowered(element.props);
            return props == element.props ? node
                    : new LElement(element.typeName, props, element.statementId, element.componentId, element.partial);
        }
        if (node instanceof LObj obj) {
            var values = lowered(obj.values);
            return values == obj.values ? node : new LObj(obj.keys, values);
        }
        if (node instanceof LArr array) {
            var items = lowered(array.items);
            return items == array.items ? node : new LArr(items);
        }
        return node;
    }

    private static Lowered[] lowered(Lowered[] nodes) {
        Lowered[] out = nodes;
        for (int i = 0; i < nodes.length; i++) {
            var next = lowered(nodes[i]);
            if (next == nodes[i]) continue;
            if (out == nodes) out = nodes.clone();
            out[i] = next;
        }
        return out;
    }

    private static AstNode expression(AstNode node) {
        if (node instanceof AstNode.Arr array) {
            var elements = array.getElements();
            List<AstNode> out = null;
            for (int i = 0; i < elements.size(); i++) {
                var item = elements.get(i);
                var next = item instanceof AstNode.Ph ? null : expression(item);
                if (next != item && out == null) out = new ArrayList<>(elements.subList(0, i));
                if (out != null && next != null) out.add(next);
            }
            return out == null ? node : new AstNode.Arr(out.toArray(AstNode[]::new), false);
        }
        if (node instanceof AstNode.Comp call) {
            var args = call.getArgs().toArray(AstNode[]::new);
            var newArgs = expressions(args);
            var mapped = LangInternals.mappedValues(call);
            var newMapped = mapped == null ? null : expressions(mapped);
            return newArgs == args && newMapped == mapped ? node : new AstNode.Comp(call.getName(), newArgs,
                    LangInternals.mappedKeys(call), newMapped, call.isFunctionCall(), call.getComponentId(), false);
        }
        if (node instanceof AstNode.Obj obj) {
            var values = obj.getValues().toArray(AstNode[]::new);
            var next = expressions(values);
            return next == values ? node : new AstNode.Obj(obj.getKeys().toArray(String[]::new), next, false);
        }
        if (node instanceof AstNode.Member m) {
            var obj = expression(m.getObj());
            return obj == m.getObj() ? node : new AstNode.Member(obj, m.getField(), false);
        }
        if (node instanceof AstNode.Index i) {
            var obj = expression(i.getObj());
            var index = expression(i.getIndex());
            return obj == i.getObj() && index == i.getIndex() ? node : new AstNode.Index(obj, index, false);
        }
        if (node instanceof AstNode.Assign a) {
            var value = expression(a.getValue());
            return value == a.getValue() ? node : new AstNode.Assign(a.getTarget(), value, false);
        }
        if (node instanceof AstNode.UnaryOp u) {
            var operand = expression(u.getOperand());
            return operand == u.getOperand() ? node : new AstNode.UnaryOp(u.getOp(), operand, false);
        }
        if (node instanceof AstNode.BinOp b) {
            var left = expression(b.getLeft());
            var right = expression(b.getRight());
            return left == b.getLeft() && right == b.getRight() ? node : new AstNode.BinOp(b.getOp(), left, right, false);
        }
        if (node instanceof AstNode.Ternary t) {
            var cond = expression(t.getCond());
            var then = expression(t.getThen());
            var otherwise = expression(t.getOtherwise());
            return cond == t.getCond() && then == t.getThen() && otherwise == t.getOtherwise() ? node
                    : new AstNode.Ternary(cond, then, otherwise, false);
        }
        return node;
    }

    private static AstNode[] expressions(AstNode[] nodes) {
        AstNode[] out = nodes;
        for (int i = 0; i < nodes.length; i++) {
            var next = expression(nodes[i]);
            if (next == nodes[i]) continue;
            if (out == nodes) out = nodes.clone();
            out[i] = next;
        }
        return out;
    }

    /** The statement with the rules applied. Reuses the last rewrite when every definition it looked up is unchanged. */
    private Statement rewrite(String id, Memo.Entry entry, String target) {
        if (entry.rewritten != null && Objects.equals(entry.cycleTarget, target) && entry.lookups(definitions)) {
            changed |= entry.changed;
            closedEntry |= entry.closedEntry;
            if (!entry.reserved.isEmpty()) reservedBy.put(id, entry.reserved);
            return entry.rewritten;
        }
        boolean changedBefore = changed, closedBefore = closedEntry;
        int renamed = variable;
        changed = false;
        closedEntry = false;
        reserved = new ArrayList<>();
        lookups.clear();
        var s = entry.statement;
        cycleTarget = target;
        var statement = new Statement(s.kind, id, visit(s.expr, Map.of()), s.tooDeep);
        var left = reserved.isEmpty() ? List.<String>of() : List.copyOf(reserved);
        if (!left.isEmpty()) reservedBy.put(id, left);
        // Renamed Each bindings are numbered across statements, so only rename-free rewrites are kept.
        entry.remember(variable == renamed ? statement : null, target, changed, closedEntry, left, lookups, definitions);
        changed |= changedBefore;
        closedEntry |= closedBefore;
        return statement;
    }

    private boolean defined(String name) {
        lookups.add(name);
        return definitions.containsKey(name);
    }

    /** A trailing {@code $name} as {@code \$\w+$} finds it, before at most one final line terminator. */
    record StateTail(int start, String name) {}

    static StateTail stateTail(String source) {
        int end = source.length();
        if (source.endsWith("\r\n")) end -= 2;
        else if (end > 0 && isLineTerminator(source.charAt(end - 1))) end--;
        int start = end;
        while (start > 0 && isWord(source.charAt(start - 1))) start--;
        if (start == end || start == 0 || source.charAt(start - 1) != '$') return null;
        return new StateTail(start - 1, source.substring(start - 1, end));
    }

    private static boolean isLineTerminator(char c) {
        return c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029';
    }

    /** Whether {@code name} occurs in {@code source} before {@code limit} and is not followed there by a word character. */
    private static boolean occursBefore(String source, String name, int limit) {
        for (int at = source.indexOf(name); at >= 0 && at + name.length() <= limit; at = source.indexOf(name, at + 1)) {
            int next = at + name.length();
            if (next == limit || !isWord(source.charAt(next))) return true;
        }
        return false;
    }

    /**
     * The names that need {@code @} (§1.5): the builtins other than {@code Action}, and the
     * library's functions and actions that the lexer reads as a component name, which starts with
     * an uppercase letter. A lowercase name before {@code (} is a reference already.
     */
    static String[] bareNames(Library library) {
        return NAMES.computeIfAbsent(library, l -> {
            var names = new LinkedHashSet<>(Arrays.asList(BARE));
            for (var schemas : new OpenUIObject[] {LangInternals.functionSchemas(l), LangInternals.actionSchemas(l)}) {
                if (schemas == null) continue;
                for (String name : schemas.getKeys()) {
                    if (!name.isEmpty() && name.charAt(0) >= 'A' && name.charAt(0) <= 'Z' && !name.equals("Action"))
                        names.add(name);
                }
            }
            return names.toArray(String[]::new);
        });
    }

    static boolean hasBareCall(String source) { return hasBareCall(source, BARE); }

    /**
     * Whether one of {@code names} not preceded by {@code @} or a word character is followed by
     * optional whitespace and an opening parenthesis. Same matches as the regular expression
     * {@code (?<![@\w])(?:Count|...)\s*\(}, but it only inspects the word before each
     * parenthesis instead of trying every name at every offset of the streamed source.
     */
    static boolean hasBareCall(String source, String[] names) {
        for (int paren = source.indexOf('('); paren >= 0; paren = source.indexOf('(', paren + 1)) {
            int end = paren;
            while (end > 0 && isSpace(source.charAt(end - 1))) end--;
            int start = end;
            while (start > 0 && isWord(source.charAt(start - 1))) start--;
            if (start == end || start > 0 && source.charAt(start - 1) == '@') continue;
            for (String name : names) {
                if (name.length() == end - start && source.startsWith(name, start)) return true;
            }
        }
        return false;
    }

    private static boolean isWord(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
    }

    private static RawStmt discardArguments(RawStmt row, String[] names) {
        var t = row.tokens;
        TokenList out = null;
        int copy = 0;
        for (int i = 0; i < t.getSize(); i++) {
            if (t.kind(i) != TokenKind.Type || t.kind(i + 1) != TokenKind.LParen
                    || !Arrays.asList(names).contains(t.text(i))) continue;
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
                    String local = scope.containsKey(name) || defined(name) ? "\0each" + variable++ : name;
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
                // Rendering starts at the entry, so within a value statement it reaches, a reference to
                // the entry closes a cycle and is unresolved there (§2.3). Kotlin 1.3.0 resolves it once
                // more first.
                if (item instanceof AstNode.Ref ref && !scope.containsKey(ref.getName())
                        && (!defined(ref.getName()) || ref.getName().equals(cycleTarget))) {
                    changed = true;
                    closedEntry |= ref.getName().equals(cycleTarget);
                } else if (isReserved(item)) {
                    // §2.1: a direct array element is a value position, even inside a computed expression,
                    // so the call reports inline-reserved and evaluates to nothing. Kotlin 1.3.0 reports
                    // it only when it lowers the array as a value, and otherwise keeps a null.
                    changed = true;
                    reserved.add(((AstNode.Comp) item).getName());
                }
                else items.add(visit(item, scope));
            }
            return new AstNode.Arr(items.toArray(AstNode[]::new), false);
        }
        if (node instanceof AstNode.Obj obj) {
            int index = obj.getKeys().indexOf("steps");
            if (index >= 0 && obj.getValues().get(index) instanceof AstNode.Arr steps
                    && !steps.getElements().stream().allMatch(LanguageRules::isStep)) {
                // Kotlin 1.3.0 lowers every object with a steps array to an action plan and drops the
                // steps it cannot run, so {steps: [{type: "cook"}]} in a table cell would lose its data.
                // In TypeScript the object stays data until an action prop reads it. Keep a plain JSON
                // object as data unless every step is a real step type, which an action prop, also
                // through an expression such as $plan || @OpenUrl(u), must still read as a plan.
                // Never promote an object containing calls or bindings.
                var data = literal(obj);
                if (data != null) {
                    changed = true;
                    return new AstNode.Value(data);
                }
            }
            var values = children(obj.getValues(), scope);
            for (int i = 0; i < values.length; i++) {
                // §2.1: an object value is a computed expression, where a reserved call is null with no
                // error. Kotlin 1.3.0 reports inline-reserved when it lowers the object as a value.
                if (isReserved(values[i])) {
                    values[i] = new AstNode.Null();
                    changed = true;
                }
            }
            return new AstNode.Obj(obj.getKeys().toArray(String[]::new), values, false);
        }
        if (node instanceof AstNode.Member m) return new AstNode.Member(visit(m.getObj(), scope), m.getField(), false);
        if (node instanceof AstNode.Index i) return new AstNode.Index(visit(i.getObj(), scope), visit(i.getIndex(), scope), false);
        if (node instanceof AstNode.Assign a) return new AstNode.Assign(a.getTarget(), visit(a.getValue(), scope), false);
        if (node instanceof AstNode.UnaryOp u) return new AstNode.UnaryOp(u.getOp(), visit(u.getOperand(), scope), false);
        if (node instanceof AstNode.BinOp b) return new AstNode.BinOp(b.getOp(), visit(b.getLeft(), scope), visit(b.getRight(), scope), false);
        if (node instanceof AstNode.Ternary t) return new AstNode.Ternary(visit(t.getCond(), scope), visit(t.getThen(), scope), visit(t.getOtherwise(), scope), false);
        return node;
    }

    /** The step types lang-core's plans run, as {@code {type: ...}} objects. */
    private static final Set<String> STEP_TYPES =
            Set.of("continue_conversation", "open_url", "set", "reset", "run", "custom_action");

    /** An object literal whose literal {@code type} is one of {@link #STEP_TYPES}. */
    private static boolean isStep(AstNode node) {
        if (!(node instanceof AstNode.Obj obj)) return false;
        int type = obj.getKeys().indexOf("type");
        return type >= 0 && obj.getValues().get(type) instanceof AstNode.Str name && STEP_TYPES.contains(name.getValue());
    }

    private static boolean isReserved(AstNode node) {
        return node instanceof AstNode.Comp call && Builtins.INSTANCE.isReservedCall(call.getName());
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

    /**
     * Rows and statements from the previous call on one thread. Statement boundaries before the
     * last row cannot move when text is appended: a row starts at its name, so the lexer restarts
     * there in the same state and later text only extends the final row.
     */
    static final class Memo {
        private String text = "";
        private List<RawStmt> rows = List.of();
        private Map<RawStmt, Entry> entries = new IdentityHashMap<>();

        void clear() {
            text = "";
            rows = List.of();
            entries = new IdentityHashMap<>();
        }

        /** Same rows as splitting the tokens of all of {@code closed}, reusing those before the previous last row. */
        List<RawStmt> rows(String closed) {
            int keep = rows.size() - 1;
            int from = keep > 0 ? rows.get(keep).start : 0;
            if (keep <= 0 || from > closed.length() || !closed.regionMatches(0, text, 0, from)) {
                keep = 0;
                from = 0;
            }
            var tail = Lexer.INSTANCE.tokenize(from == 0 ? closed : closed.substring(from));
            if (from > 0) {
                var shifted = new TokenList(tail.getSize());
                for (int i = 0; i < tail.getSize(); i++) {
                    int start = tail.start(i);
                    shifted.add(tail.kind(i), tail.value(i), start < 0 ? start : start + from);
                }
                tail = shifted;
            }
            var next = new ArrayList<RawStmt>(keep + 8);
            next.addAll(rows.subList(0, keep));
            next.addAll(Statements.INSTANCE.split(tail));
            var kept = new IdentityHashMap<RawStmt, Entry>(next.size() * 2);
            for (var row : next.subList(0, keep)) {
                var entry = entries.get(row);
                if (entry != null) kept.put(row, entry);
            }
            text = closed;
            rows = next;
            entries = kept;
            return next;
        }

        /**
         * The parsed statement for a row returned by the last {@link #rows} call. With {@code names},
         * calls to them without {@code @} lose their arguments first.
         */
        Entry parsed(RawStmt row, String[] names) {
            var entry = entries.get(row);
            if (entry == null || !Arrays.equals(entry.names, names)) {
                var clean = names != null ? discardArguments(row, names) : row;
                entry = new Entry(Parser.INSTANCE.parseStatement(clean), names, clean != row);
                entries.put(row, entry);
            }
            return entry;
        }

        static final class Entry {
            final Statement statement;
            /** The names whose bare calls lost their arguments, or null. */
            final String[] names;
            final boolean removed;
            private Set<String> references;
            private Statement rewritten;
            private String cycleTarget;
            private boolean changed;
            private boolean closedEntry;
            private List<String> reserved = List.of();
            private String[] looked;
            private boolean[] defined;

            private Entry(Statement statement, String[] names, boolean removed) {
                this.statement = statement;
                this.names = names;
                this.removed = removed;
            }

            /** The statement names the statement refers to. */
            Set<String> references() {
                if (references == null) {
                    var out = new HashSet<String>();
                    LanguageRules.references(statement.expr, Set.of(), out);
                    references = out;
                }
                return references;
            }

            /** Whether every definition the last rewrite looked up still has the same presence. */
            boolean lookups(Map<String, Statement> definitions) {
                for (int i = 0; i < looked.length; i++) {
                    if (definitions.containsKey(looked[i]) != defined[i]) return false;
                }
                return true;
            }

            void remember(Statement rewritten, String cycleTarget, boolean changed, boolean closedEntry,
                          List<String> reserved, List<String> lookups, Map<String, Statement> definitions) {
                this.rewritten = rewritten;
                this.cycleTarget = cycleTarget;
                this.changed = changed;
                this.closedEntry = closedEntry;
                this.reserved = reserved;
                looked = lookups.toArray(String[]::new);
                defined = new boolean[looked.length];
                for (int i = 0; i < looked.length; i++) defined[i] = definitions.containsKey(looked[i]);
            }
        }
    }
}
