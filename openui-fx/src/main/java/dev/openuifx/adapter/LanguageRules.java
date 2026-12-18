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
 *       {@code Count([1, 2])}, loses its arguments. {@code Action} is the exception. Each such call
 *       reports {@code unknown-function} on its statement, with the message
 *       {@code Count(...) is a function: write @Count(...)}, so that the host and the correction
 *       message say what to fix.</li>
 *   <li>§2.1: {@code Query} or {@code Mutation} as a direct element of an array literal is in a value
 *       position wherever the array is, so it reports {@code inline-reserved} and is left out. As an
 *       object value it is in a computed expression and is null with no error.</li>
 *   <li>§3.1: member access or indexing on a component instance gives null. Where the object is
 *       a library component call, a reference to one or a ternary between two, the access becomes
 *       {@code obj ? null : null}, so the object is still lowered and evaluated as before. Where the
 *       object may hold a component only at run time, such as {@code @First([Card([])])}, an item of
 *       a list of components or a ternary with a component in one branch, the object goes through
 *       {@code @First(@Filter([obj], "hasDynamicProps", "==", null))} first, which gives null for a
 *       component instance and the value itself otherwise.</li>
 *   <li>§8.4: inside arrays, invalid components are left out in computed expressions too. A library
 *       component call that is a direct element of an array in a computed position (an argument of a
 *       built-in or library function, an operand, a ternary, the object of a member access) is checked
 *       as in a value position. If that check drops it, it is left out with the diagnostics.</li>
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
    /** Each library's component, function and action names. */
    private static final Map<Library, Calls> CALLS = Collections.synchronizedMap(new WeakHashMap<>());
    // Streaming applies the rules to every growing prefix. Content checks decide every reuse,
    // so a thread that alternates between unrelated programs only loses the speedup.
    private static final ThreadLocal<Memo> MEMO = ThreadLocal.withInitial(Memo::new);
    private final Map<String, Statement> definitions;
    private final Library library;
    private final Calls calls;
    /** Whether the program is still streaming, as the parser lowers it (§8.2). */
    private final boolean partial;
    private final List<String> lookups = new ArrayList<>();
    /** Definitions whose expression the rewrite read, not only whether they exist. */
    private final List<String> contents = new ArrayList<>();
    /** The statement being rewritten. */
    private String statementId;
    /** Whether the rewrite of the statement depends only on {@link #lookups} and {@link #contents}. */
    private boolean stable;
    /** The definitions as the parser lowers them, built on first use. */
    private Map<String, AstNode> symbols;
    private boolean changed;
    /** The entry when rendering reaches the statement being rewritten from it, else null. */
    private String cycleTarget;
    /** Whether a reference to the entry was left out of an array. */
    private boolean closedEntry;
    /** The errors of calls left out of arrays in the statement being rewritten, in source order. */
    private List<OpenUIError> reported = new ArrayList<>();
    /** The errors of calls left out of arrays, by statement. */
    private final Map<String, List<OpenUIError>> reportedBy = new LinkedHashMap<>();
    /** Statements that a component left out of an array reached while it was checked, by statement. */
    private final Map<String, Set<String>> keptBy = new HashMap<>();
    private int variable;
    /** For each loop variable, by its name in the template: whether the list it walks may hold a component. */
    private final Map<String, Boolean> loops = new HashMap<>();
    /** Whether each value statement may hold a component, as {@link #mayHold} found it. */
    private final Map<String, Boolean> holds = new HashMap<>();
    /** The definitions each answer in {@link #holds} read. */
    private final Map<String, List<String>> holdsRead = new HashMap<>();

    private LanguageRules(Map<String, Statement> definitions, Library library, boolean partial) {
        this.definitions = definitions;
        this.library = library;
        this.calls = CALLS.computeIfAbsent(library, Calls::of);
        this.partial = partial;
    }

    /** A library's component names, and the names of its functions and actions. */
    private record Calls(Set<String> components, Set<String> functions, Set<String> actions) {
        static Calls of(Library library) {
            return new Calls(Set.copyOf(library.getComponentNames()), keys(LangInternals.functionSchemas(library)),
                    keys(LangInternals.actionSchemas(library)));
        }

        private static Set<String> keys(OpenUIObject schemas) { return schemas == null ? Set.of() : Set.copyOf(schemas.getKeys()); }
    }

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
                && !mayUseComponentValues(source)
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
        var rules = new LanguageRules(statements, library, original.getMeta().getIncomplete());
        String entryId = entry(statements, library.getRootName());
        var reached = reached(entries, entryId);
        var rewritten = new LinkedHashMap<String, Statement>();
        entries.forEach((id, entry) -> rewritten.put(id, rules.rewrite(id, entry, reached.contains(id) ? entryId : null)));
        entries.forEach((id, entry) -> {
            if (entry.bare.isEmpty()) return;
            var errors = new ArrayList<OpenUIError>();
            for (String name : entry.bare) errors.add(bareCall(id, name, rules.isAction(name)));
            errors.addAll(rules.reportedBy.getOrDefault(id, List.of()));
            rules.reportedBy.put(id, errors);
        });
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
        var orphaned = rules.orphaned(after.meta.getOrphaned());
        var corrected = new Meta(meta.getIncomplete(), unresolved, orphaned,
                meta.getStatementCount(), withReported(after.meta.getErrors(), rules.reportedBy, orphaned));
        boolean cycle = closesCycle(after.meta, rewritten);
        return new ParseResult(library, () -> new com.openui.lang.Program(library,
                cycle ? lowered(after.root) : after.root, cycle ? expression(after.rootExpression) : after.rootExpression,
                corrected, after.stateDeclarations, after.queryStatements, after.mutationStatements));
    }

    private static boolean hasReservedName(String source) {
        return source.contains("Query") || source.contains("Mutation");
    }

    /**
     * Whether the source may read a member of a component value or hold an array in a computed
     * position: a {@code .} or {@code [} after a name, {@code )} or {@code ]}, or an array together
     * with a call or operator. Programs without either skip the walk.
     */
    static boolean mayUseComponentValues(String source) {
        boolean array = false, computed = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '.' || c == '[') {
                if (c == '[') array = true;
                int before = i;
                while (before > 0 && isSpace(source.charAt(before - 1))) before--;
                if (before > 0) {
                    char p = source.charAt(before - 1);
                    if (p == ')' || p == ']') return true;
                    if (isWord(p)) {
                        int start = before - 1;
                        while (start > 0 && isWord(source.charAt(start - 1))) start--;
                        char first = source.charAt(start);
                        // A number such as 1.5 is not a name.
                        if (first < '0' || first > '9' || c == '[') return true;
                    }
                }
            } else if ("@+-*/%<>!?&|".indexOf(c) >= 0 || c == '=' && i + 1 < source.length() && source.charAt(i + 1) == '=') {
                computed = true;
            }
            if (array && computed) return true;
        }
        return false;
    }

    /**
     * {@code orphaned} without the statements that a component left out of an array reached while it
     * was checked, when the statement holding it is rendered. The parser lowers an invalid
     * component's arguments in a value position too, so they are not orphans there either.
     */
    private List<String> orphaned(List<String> orphaned) {
        if (keptBy.isEmpty()) return orphaned;
        var out = new LinkedHashSet<>(orphaned);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (var e : keptBy.entrySet()) {
                if (out.contains(e.getKey())) continue;
                grew |= out.removeAll(e.getValue());
            }
        }
        return out.size() == orphaned.size() ? orphaned : new ArrayList<>(out);
    }

    /**
     * The parser's errors with the errors of each call left out of an array: {@code inline-reserved}
     * for a reserved call, and for an invalid component what the parser reports in a value position.
     * Orphans are never lowered, so they report nothing, like the parser. Each statement's errors
     * follow those the parser reported for it; the errors of a statement the parser reported nothing
     * for come before a trailing {@code no-root}.
     */
    private static List<OpenUIError> withReported(List<OpenUIError> errors, Map<String, List<OpenUIError>> reportedBy,
                                                  List<String> orphaned) {
        if (reportedBy.isEmpty()) return errors;
        var out = new ArrayList<>(errors);
        reportedBy.forEach((id, found) -> {
            if (orphaned.contains(id)) return;
            int at = -1;
            for (int i = 0; i < out.size(); i++) if (id.equals(out.get(i).getStatementId())) at = i + 1;
            if (at < 0) {
                at = out.size();
                while (at > 0 && out.get(at - 1).getCode() == OpenUIErrorCode.NoRoot) at--;
            }
            for (var error : found) out.add(at++, error);
        });
        return out;
    }

    /**
     * §1.5: {@code name} was called without {@code @}, so the call lost its arguments. Kotlin 1.3.0
     * reports nothing and leaves the name in the unresolved list.
     */
    static OpenUIError bareCall(String statementId, String name, boolean action) {
        String call = name + "(...)";
        return new OpenUIError(OpenUIErrorSource.Parser, OpenUIErrorCode.UnknownFunction,
                call + " is " + (action ? "an action" : "a function") + ": write @" + call,
                statementId, name, null, null, "write @" + call, null);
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
            if (!entry.reported.isEmpty()) reportedBy.put(id, entry.reported);
            return entry.rewritten;
        }
        boolean changedBefore = changed, closedBefore = closedEntry;
        int renamed = variable;
        changed = false;
        closedEntry = false;
        reported = new ArrayList<>();
        lookups.clear();
        contents.clear();
        statementId = id;
        stable = true;
        var s = entry.statement;
        cycleTarget = target;
        var statement = new Statement(s.kind, id, visit(s.expr, Map.of(), false), s.tooDeep);
        var left = reported.isEmpty() ? List.<OpenUIError>of() : List.copyOf(reported);
        if (!left.isEmpty()) reportedBy.put(id, left);
        // Renamed Each bindings are numbered across statements, so only rename-free rewrites are kept.
        entry.remember(variable == renamed && stable ? statement : null, target, changed, closedEntry, left, lookups,
                contents, definitions);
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

    /** The names of the calls {@link #discardArguments} empties in {@code row}, in source order. */
    private static List<String> bareCalls(RawStmt row, String[] names) {
        var t = row.tokens;
        var out = new ArrayList<String>();
        for (int i = 0; i < t.getSize(); i++) {
            if (t.kind(i) != TokenKind.Type || t.kind(i + 1) != TokenKind.LParen
                    || !Arrays.asList(names).contains(t.text(i))) continue;
            out.add(t.text(i));
            int depth = 1;
            for (i += 2; i < t.getSize(); i++) {
                if (t.kind(i) == TokenKind.LParen) depth++;
                if (t.kind(i) == TokenKind.RParen && --depth == 0) break;
            }
        }
        return out;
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

    /**
     * The node with the rules applied. {@code computed} is true where the parser lowers the node as
     * part of an expression rather than as a value: below a function argument, an operator, a ternary
     * or a member access, until a component call starts a new value position for its own arguments.
     */
    private AstNode visit(AstNode node, Map<String, String> scope, boolean computed) {
        if (node instanceof AstNode.Ref ref && scope.containsKey(ref.getName()))
            return new AstNode.Ref(scope.get(ref.getName()));
        if (node instanceof AstNode.Comp call) {
            if (call.getName().equals("Each") && call.getArgs().size() >= 3) {
                var args = call.getArgs().toArray(AstNode[]::new);
                String name = args[1] instanceof AstNode.Str s ? s.getValue()
                        : args[1] instanceof AstNode.Ref r ? r.getName() : "";
                if (!name.isEmpty()) {
                    args[0] = visit(args[0], scope, true);
                    var inner = new HashMap<>(scope);
                    // A NUL cannot occur in a source identifier. Only the template sees this binding.
                    String local = scope.containsKey(name) || defined(name) ? "\0each" + variable++ : name;
                    inner.put(name, local);
                    loops.put(local, mayHold(call.getArgs().get(0), scope));
                    args[1] = new AstNode.Str(local);
                    args[2] = visit(args[2], inner, false);
                    changed |= !local.equals(name);
                    return call(call, args);
                }
            }
            // An unknown function is null and its arguments are never lowered. An action's are lowered
            // where the action is.
            boolean inner = call.isFunctionCall() ? isFunction(call.getName()) || computed && isAction(call.getName())
                    : !isComponent(call) && computed;
            return call(call, children(call.getArgs(), scope, inner));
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
                    reported.add(inlineReserved(statementId, ((AstNode.Comp) item).getName()));
                } else if (computed && item instanceof AstNode.Comp call && isComponent(call) && dropped(call, scope)) {
                    // §8.4: invalid components are left out of arrays in computed expressions too. Kotlin
                    // 1.3.0 checks a component's props only where it lowers the call as a value.
                    changed = true;
                }
                else items.add(visit(item, scope, computed));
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
            var values = children(obj.getValues(), scope, computed);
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
        if (node instanceof AstNode.Member m) {
            var obj = visit(m.getObj(), scope, true);
            // §3.1: member access on a component instance gives null. Kotlin 1.3.0 reads the fields of
            // the element object, {type: "element", typeName, props}. The object is still evaluated.
            if (isComponentValue(m.getObj(), scope, new HashSet<>())) {
                changed = true;
                return nullAfter(obj);
            }
            if (mayHold(m.getObj(), scope)) {
                changed = true;
                obj = withoutComponent(obj);
            }
            return new AstNode.Member(obj, m.getField(), false);
        }
        if (node instanceof AstNode.Index i) {
            var obj = visit(i.getObj(), scope, true);
            var index = visit(i.getIndex(), scope, true);
            if (isComponentValue(i.getObj(), scope, new HashSet<>())) {
                changed = true;
                return nullAfter(obj, index);
            }
            if (mayHold(i.getObj(), scope)) {
                changed = true;
                obj = withoutComponent(obj);
            }
            return new AstNode.Index(obj, index, false);
        }
        if (node instanceof AstNode.Assign a) return new AstNode.Assign(a.getTarget(), visit(a.getValue(), scope, computed), false);
        if (node instanceof AstNode.UnaryOp u) return new AstNode.UnaryOp(u.getOp(), visit(u.getOperand(), scope, true), false);
        if (node instanceof AstNode.BinOp b) return new AstNode.BinOp(b.getOp(), visit(b.getLeft(), scope, true), visit(b.getRight(), scope, true), false);
        if (node instanceof AstNode.Ternary t) return new AstNode.Ternary(visit(t.getCond(), scope, true), visit(t.getThen(), scope, true), visit(t.getOtherwise(), scope, true), false);
        return node;
    }

    /** Null, after evaluating {@code nodes} in order: {@code a ? (b ? null : null) : null}. */
    private static AstNode nullAfter(AstNode... nodes) {
        AstNode out = new AstNode.Null();
        for (int i = nodes.length - 1; i >= 0; i--) out = new AstNode.Ternary(nodes[i], out, new AstNode.Null(), false);
        return out;
    }

    /**
     * §3.1 at run time: {@code @First(@Filter([obj], "hasDynamicProps", "==", null))}, which is null
     * for a component instance and {@code obj} itself for any other value. lang-core reads a
     * component instance as an object with a boolean {@code hasDynamicProps} field; a value without
     * that field, a list included, passes the filter. lang-core has no hook in member access, so the
     * check is written in the language. A data object with its own {@code hasDynamicProps} field
     * reads as a component here.
     */
    private static AstNode withoutComponent(AstNode obj) {
        var filter = new AstNode.Comp("Filter", new AstNode[] {new AstNode.Arr(new AstNode[] {obj}, false),
                new AstNode.Str("hasDynamicProps"), new AstNode.Str("=="), new AstNode.Null()}, null, null, true, null, false);
        return new AstNode.Comp("First", new AstNode[] {filter}, null, null, true, null, false);
    }

    /** Built-ins that always give a number. */
    private static final Set<String> NUMBERS = Set.of("Count", "Sum", "Avg", "Round", "Abs", "Floor", "Ceil");

    /**
     * Whether {@code node} may evaluate to a component instance, or to a list or object that holds
     * one at any depth. Literals, state, queries, mutations, actions and built-ins that give numbers
     * hold none. Over-approximate: an access it marks goes through {@link #withoutComponent}, which
     * changes nothing for a value that is not a component.
     */
    private boolean mayHold(AstNode node, Map<String, String> scope) {
        if (node instanceof AstNode.Ref ref) {
            if (scope.containsKey(ref.getName())) return loops.getOrDefault(scope.get(ref.getName()), true);
            return holds(ref.getName());
        }
        if (node instanceof AstNode.Comp call) {
            if (!call.isFunctionCall()) {
                if (isComponent(call)) return true;
                if (isReserved(call)) return false;
            } else if (NUMBERS.contains(call.getName()) || isAction(call.getName())) return false;
            for (var arg : call.getArgs()) if (mayHold(arg, scope)) return true;
            return false;
        }
        if (node instanceof AstNode.Arr array) {
            for (var item : array.getElements()) if (mayHold(item, scope)) return true;
            return false;
        }
        if (node instanceof AstNode.Obj obj) {
            for (var value : obj.getValues()) if (mayHold(value, scope)) return true;
            return false;
        }
        if (node instanceof AstNode.Member m) return mayHold(m.getObj(), scope);
        if (node instanceof AstNode.Index i) return mayHold(i.getObj(), scope);
        if (node instanceof AstNode.Ternary t) return mayHold(t.getThen(), scope) || mayHold(t.getOtherwise(), scope);
        if (node instanceof AstNode.BinOp b && (b.getOp() == BinaryOperator.And || b.getOp() == BinaryOperator.Or))
            return mayHold(b.getLeft(), scope) || mayHold(b.getRight(), scope);
        if (node instanceof AstNode.Value v) return v.getValue() instanceof OpenUIElement;
        return false;
    }

    /** {@link #mayHold} for the value statement {@code name}. A name it is still reading, in a cycle, holds none. */
    private boolean holds(String name) {
        contents.add(name);
        var known = holds.get(name);
        if (known != null) {
            // The rewrite depends on every definition the answer read.
            var read = holdsRead.get(name);
            if (read != null) contents.addAll(read);
            return known;
        }
        var target = definitions.get(name);
        if (target == null || target.kind != Statement.Kind.Value) return false;
        holds.put(name, false);
        int mark = contents.size();
        boolean result = mayHold(target.expr, Map.of());
        holds.put(name, result);
        holdsRead.put(name, List.copyOf(contents.subList(mark, contents.size())));
        return result;
    }

    /** A call to one of the library's components, which no {@code @} makes a function call. */
    private boolean isComponent(AstNode.Comp call) {
        return !call.isFunctionCall() && calls.components().contains(call.getName());
    }

    /** A built-in or library function, whose arguments the parser lowers as expressions. */
    private boolean isFunction(String name) {
        return Builtins.INSTANCE.isBuiltinFunction(name) || calls.functions().contains(name);
    }

    private boolean isAction(String name) {
        return Builtins.INSTANCE.isStep(name) || calls.actions().contains(name);
    }

    /**
     * Whether {@code node} always evaluates to a component instance: a library component call, a
     * reference to a statement that is one, or a ternary between two.
     */
    private boolean isComponentValue(AstNode node, Map<String, String> scope, Set<String> seen) {
        if (node instanceof AstNode.Comp call) return isComponent(call);
        if (node instanceof AstNode.Ternary t)
            return isComponentValue(t.getThen(), scope, seen) && isComponentValue(t.getOtherwise(), scope, seen);
        if (node instanceof AstNode.Ref ref && !scope.containsKey(ref.getName()) && seen.add(ref.getName())) {
            contents.add(ref.getName());
            var target = definitions.get(ref.getName());
            return target != null && target.kind == Statement.Kind.Value && isComponentValue(target.expr, Map.of(), seen);
        }
        return false;
    }

    /**
     * Whether the parser drops {@code call} where it lowers it as a value, such as an array that is a
     * component's children. If so, the errors it reports there for the statement are kept for this
     * one. A call that reads a loop variable is known only when the loop runs, and is kept.
     */
    private boolean dropped(AstNode.Comp call, Map<String, String> scope) {
        var names = new HashSet<String>();
        references(call, Set.of(), names);
        for (String name : names) if (scope.containsKey(name)) return false;
        // The outcome depends on the definitions the call reads and on whether the stream is still open.
        stable = false;
        if (symbols == null) {
            symbols = new HashMap<>();
            definitions.forEach((id, s) -> symbols.put(id, s.expr));
        }
        var unreached = new HashSet<>(definitions.keySet());
        var ctx = LangInternals.loweringContext(library, symbols, partial, unreached);
        ctx.currentStatementId = statementId;
        var lowered = Materialize.INSTANCE.materializeValue(call, ctx, 0, null);
        if (lowered instanceof LElement || lowered instanceof Lowered.Value v && v.pv instanceof OpenUIElement) return false;
        for (var error : ctx.errors) if (statementId.equals(error.getStatementId())) reported.add(error);
        var reached = new HashSet<>(definitions.keySet());
        reached.removeAll(unreached);
        if (!reached.isEmpty()) keptBy.computeIfAbsent(statementId, k -> new HashSet<>()).addAll(reached);
        return true;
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

    private AstNode[] children(List<AstNode> nodes, Map<String, String> scope, boolean computed) {
        var out = new AstNode[nodes.size()];
        for (int i = 0; i < out.length; i++) out[i] = visit(nodes.get(i), scope, computed);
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
                entry = new Entry(Parser.INSTANCE.parseStatement(clean), names, clean != row,
                        clean != row ? bareCalls(row, names) : List.of());
                entries.put(row, entry);
            }
            return entry;
        }

        static final class Entry {
            final Statement statement;
            /** The names whose bare calls lost their arguments, or null. */
            final String[] names;
            final boolean removed;
            /** The names of the calls that lost their arguments, in source order. */
            final List<String> bare;
            private Set<String> references;
            private Statement rewritten;
            private String cycleTarget;
            private boolean changed;
            private boolean closedEntry;
            private List<OpenUIError> reported = List.of();
            private String[] looked;
            private boolean[] defined;
            private String[] read;
            private Statement[] readAs;

            private Entry(Statement statement, String[] names, boolean removed, List<String> bare) {
                this.statement = statement;
                this.names = names;
                this.removed = removed;
                this.bare = bare;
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
                // A row that did not change keeps its parsed statement, so identity shows an unchanged definition.
                for (int i = 0; i < read.length; i++) {
                    if (definitions.get(read[i]) != readAs[i]) return false;
                }
                return true;
            }

            void remember(Statement rewritten, String cycleTarget, boolean changed, boolean closedEntry,
                          List<OpenUIError> reported, List<String> lookups, List<String> contents,
                          Map<String, Statement> definitions) {
                this.rewritten = rewritten;
                this.cycleTarget = cycleTarget;
                this.changed = changed;
                this.closedEntry = closedEntry;
                this.reported = reported;
                looked = lookups.toArray(String[]::new);
                defined = new boolean[looked.length];
                for (int i = 0; i < looked.length; i++) defined[i] = definitions.containsKey(looked[i]);
                read = contents.toArray(String[]::new);
                readAs = new Statement[read.length];
                for (int i = 0; i < read.length; i++) readAs[i] = definitions.get(read[i]);
            }
        }
    }
}
