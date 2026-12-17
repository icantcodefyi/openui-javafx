package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.api.PendingSlot;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Which children-slot entries still wait on statements the stream has not defined.
 *
 * <p>The evaluator drops an unresolved reference from its array, so the evaluated tree no longer says
 * where it was. The statement source still does: an inline component's id and a reference's name match
 * the identity in each rendered child's key, so walking the slot's array beside the rendered children
 * places every waiting entry exactly. An entry waits when it names an undefined statement, when it is the
 * statement the stream is writing, or when it is a component that names such a statement, directly or
 * through other statements. Anything else that did not render, such as an invalid call, is not held.
 *
 * <p>The session that is rendering is published at the start of each reconciliation ({@link Fields#begin}),
 * and the analysis is kept for one parse result. Rendering happens on the FX thread, one view at a time.
 */
public final class PendingSlots {
    private static Session frame;
    private static Analysis analysis;

    private PendingSlots() {}

    /** Marks {@code session} as the one rendering now. */
    static void frame(Session session) { frame = session; }

    /** The implementation behind {@link RenderContext#pendingSlots}. */
    public static List<PendingSlot> find(RenderContext ctx, UINode node, String slot) {
        Session session = frame;
        if (session == null || node == null || !ctx.isStreaming() || !session.streaming()) return List.of();
        ParseResult result = session.result();
        if (result == null) return List.of();
        Analysis current = analysis;
        if (current == null || current.result != result) analysis = current = Analysis.of(result, session.text(), current);
        return current.slots(node, slot);
    }

    /**
     * Whether the statement the stream is writing is named earlier in the text. Only then can a slot wait
     * on it. This scans backwards for the last statement start instead of parsing, so a long stream that
     * nothing waits on costs no more than the scan.
     */
    static boolean tailReferenced(String text) {
        int end = text.length();
        while (end > 0) {
            int start = text.lastIndexOf('\n', end - 1) + 1;
            String line = text.substring(start, end);
            if (ParserPreprocess.INSTANCE.isStatementStart(line)) {
                int equals = line.indexOf('=');
                String id = equals < 0 ? "" : line.substring(0, equals).trim();
                return !id.isEmpty() && Pattern.compile("(?<![\\w$.])" + Pattern.quote(id) + "(?![\\w$])")
                        .matcher(text).region(0, start).find();
            }
            end = start - 1;
        }
        return false;
    }

    static final class Analysis {
        final ParseResult result;
        private final Library library;
        private final Set<String> unresolved;
        private final Map<String, Statement> statements = new HashMap<>();
        /** Component calls by the identity their elements carry: statement name or inline component id. */
        private final Map<String, AstNode.Comp> calls = new HashMap<>();
        private final Map<AstNode.Comp, String> owners = new IdentityHashMap<>();
        private final Map<String, Boolean> waiting = new HashMap<>();
        /** Parsed statements by their text, reused by the next parse result: streaming changes only the tail. */
        private final Map<String, Statement> parsed = new HashMap<>();
        private String tail;

        /** Parses only when a slot can wait: a name is undefined, or the statement being written is used. */
        static Analysis of(ParseResult result, String text, Analysis previous) {
            var meta = result.getMeta();
            boolean waits = !meta.getUnresolved().isEmpty() || (meta.getIncomplete() && tailReferenced(text));
            return new Analysis(result, waits ? text : null, previous == null ? Map.of() : previous.parsed);
        }

        private Analysis(ParseResult result, String text, Map<String, Statement> cache) {
            this.result = result;
            this.library = result.getProgram$com_openui_openui_lang().library;
            this.unresolved = new HashSet<>(result.getMeta().getUnresolved());
            if (text == null) return;
            try {
                var closed = Statements.INSTANCE.autoClose(ParserPreprocess.INSTANCE.preprocess(text));
                var rows = Statements.INSTANCE.split(Lexer.INSTANCE.tokenize(closed.text));
                for (RawStmt row : rows) {
                    if (row.id == null) continue;
                    String source = closed.text.substring(row.start, Math.min(row.end, closed.text.length()));
                    Statement statement = cache.get(source);
                    if (statement == null) statement = Parser.INSTANCE.parseStatement(row);
                    parsed.put(source, statement);
                    // A later statement with the same name replaces the earlier one, as in the parser.
                    statements.put(row.id, statement);
                    index(row.id, statement.expr);
                }
                if (closed.wasIncomplete && !rows.isEmpty()) tail = rows.get(rows.size() - 1).id;
            } catch (RuntimeException unsupported) {
                // Text the lexer rejects has no slots to hold.
                statements.clear();
                calls.clear();
                owners.clear();
            }
        }

        private void index(String id, AstNode expr) {
            if (expr == null) return;
            if (expr instanceof AstNode.Comp top) {
                calls.put(id, top);
                owners.put(top, id);
            }
            Ast.INSTANCE.walk(expr, node -> {
                if (node instanceof AstNode.Comp call && call.cid != null && !call.cid.equals(id)) {
                    calls.put(call.cid, call);
                    owners.put(call, id);
                }
                return kotlin.Unit.INSTANCE;
            });
        }

        List<PendingSlot> slots(UINode node, String slot) {
            if (calls.isEmpty() || (unresolved.isEmpty() && tail == null)) return List.of();
            String identity = identity(node.key());
            AstNode.Comp call = identity == null ? null : calls.get(identity);
            if (call == null || !call.getName().equals(node.type())) return List.of();
            if (!(argument(call, slot) instanceof AstNode.Arr array)) return List.of();
            var rendered = new ArrayList<String>();
            for (UINode child : node.props().children(slot)) rendered.add(identity(child.key()));
            var entries = array.getElements();
            var later = new HashSet<String>();
            for (AstNode entry : entries) if (id(entry) != null) later.add(id(entry));
            boolean writing = Objects.equals(owners.get(call), tail);
            var out = new ArrayList<PendingSlot>();
            int at = 0;
            for (AstNode entry : entries) {
                String id = id(entry);
                if (id != null) later.remove(id);
                if (at < rendered.size() && id != null && id.equals(rendered.get(at))) {
                    at++;
                } else if (waits(entry, writing)) {
                    AstNode.Comp target = target(entry);
                    out.add(new PendingSlot(at, id, target == null ? null : target.getName(), items(target)));
                } else if (at < rendered.size() && (rendered.get(at) == null || !later.contains(rendered.get(at)))) {
                    // An entry without its own identity, such as a ternary, rendered as this child.
                    at++;
                }
            }
            return List.copyOf(out);
        }

        private AstNode argument(AstNode.Comp call, String slot) {
            String[] keys = call.getMappedKeys$com_openui_openui_lang();
            if (keys != null) {
                for (int i = 0; i < keys.length; i++)
                    if (slot.equals(keys[i])) return call.getMappedValues$com_openui_openui_lang()[i];
            }
            var params = library.componentParams(call.getName());
            if (params == null) return null;
            var args = call.getArgs();
            for (int i = 0; i < params.size() && i < args.size(); i++)
                if (params.get(i).getName().equals(slot)) return args.get(i);
            return null;
        }

        private static String identity(String key) {
            int hash = key == null ? -1 : key.lastIndexOf('#');
            return hash < 0 ? null : key.substring(hash + 1);
        }

        private static String id(AstNode entry) {
            if (entry instanceof AstNode.Ref ref) return ref.getName();
            if (entry instanceof AstNode.Comp call) return call.cid;
            return null;
        }

        /** The component call an entry will render, when the source has it yet. */
        private AstNode.Comp target(AstNode entry) {
            if (entry instanceof AstNode.Comp call) return call;
            if (!(entry instanceof AstNode.Ref ref)) return null;
            Statement statement = statements.get(ref.getName());
            return statement != null && statement.expr instanceof AstNode.Comp call ? call : null;
        }

        private static int items(AstNode.Comp call) {
            if (call == null) return 0;
            for (AstNode arg : call.getArgs()) if (arg instanceof AstNode.Arr list) return list.getElements().size();
            return 0;
        }

        /** Whether an entry that did not render is waiting for the stream rather than invalid. */
        private boolean waits(AstNode entry, boolean writing) {
            if (entry instanceof AstNode.Ref ref) return waits(ref.getName());
            if (entry instanceof AstNode.Comp call) return writing || mentionsWaiting(call);
            return false;
        }

        private boolean waits(String name) {
            if (unresolved.contains(name) || name.equals(tail)) return true;
            Statement statement = statements.get(name);
            if (statement == null) return false;
            Boolean known = waiting.get(name);
            if (known != null) return known;
            // A statement in progress cannot reach itself through a cycle.
            waiting.put(name, false);
            boolean result = statement.expr != null && mentionsWaiting(statement.expr);
            waiting.put(name, result);
            return result;
        }

        private boolean mentionsWaiting(AstNode expr) {
            boolean[] found = {false};
            Ast.INSTANCE.walk(expr, node -> {
                if (!found[0] && node instanceof AstNode.Ref ref && waits(ref.getName())) found[0] = true;
                return kotlin.Unit.INSTANCE;
            });
            return found[0];
        }
    }
}
