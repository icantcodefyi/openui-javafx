package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.*;

/**
 * Where unknown components were written. The parser drops a call to a name the library does not
 * define and reports {@code UnknownComponent}, so the evaluated tree no longer says where it was.
 * The statement source does: walking a content slot's array beside the evaluated children, by the
 * identities their keys carry, places a notice exactly where the call was. Only slots that take
 * any of several components get notices; a slot typed to one component, such as a chart's series,
 * is data to its renderer. A name with no placed call keeps the notice below the tree.
 */
final class UnknownSlots {
    /** A notice in {@code slot} of an element, before its evaluated item at {@code index}. */
    record Notice(String slot, int index, String name, String id) {}

    private final Library library;
    private final Map<String, Boolean> slotKinds = new HashMap<>();
    private ParseResult analyzed;
    private Map<String, AstNode.Comp> calls = Map.of();
    private Map<String, AstNode> statements = Map.of();

    UnknownSlots(Library library) { this.library = library; }

    /**
     * Records in {@code frame} the notices for the tree {@code root} evaluated from {@code result},
     * parsed from {@code text}, and returns the names it placed.
     */
    Set<String> place(OpenUIElement root, ParseResult result, String text, Safety frame) {
        if (root == null || frame == Safety.NONE || !reportsUnknown(result)) return Set.of();
        if (analyzed != result) analyze(result, text);
        var placed = new TreeSet<String>();
        visit(root, frame, placed, Collections.newSetFromMap(new IdentityHashMap<>()), new int[]{Reconciler.NODE_BUDGET});
        return placed;
    }

    private static boolean reportsUnknown(ParseResult result) {
        for (var error : result.getMeta().getErrors()) if (error.getCode() == OpenUIErrorCode.UnknownComponent) return true;
        return false;
    }

    private void analyze(ParseResult result, String text) {
        analyzed = result;
        calls = new HashMap<>();
        statements = new HashMap<>();
        try {
            for (var row : LangSyntax.statements(text).rows()) {
                String id = row.id();
                if (id == null) continue;
                AstNode expression = row.expression();
                statements.put(id, expression);
                if (expression instanceof AstNode.Comp top) calls.put(id, top);
                if (expression != null) LangSyntax.walk(expression, node -> {
                    if (node instanceof AstNode.Comp call && call.getComponentId() != null
                            && !call.getComponentId().equals(id)) calls.put(call.getComponentId(), call);
                });
            }
        } catch (RuntimeException unsupported) {
            // Text the lexer rejects places nothing.
            calls = Map.of();
            statements = Map.of();
        }
    }

    private void visit(OpenUIValue value, Safety frame, Set<String> placed, Set<OpenUIValue> seen, int[] budget) {
        if (value == null || --budget[0] < 0 || !seen.add(value)) return;
        if (value instanceof OpenUIElement element) {
            note(element, frame, placed);
            visit(element.getProps(), frame, placed, seen, budget);
        } else if (value instanceof OpenUIObject object) {
            for (String key : object.getKeys()) visit(object.get(key), frame, placed, seen, budget);
        } else if (value instanceof OpenUIArray array) {
            for (OpenUIValue item : array.getItems()) visit(item, frame, placed, seen, budget);
        }
    }

    private void note(OpenUIElement element, Safety frame, Set<String> placed) {
        String identity = identity(element);
        AstNode.Comp call = identity == null ? null : calls.get(identity);
        if (call == null || !call.getName().equals(element.getTypeName()) || LangInternals.mappedKeys(call) != null) return;
        var params = library.componentParams(element.getTypeName());
        if (params == null) return;
        var args = call.getArgs();
        for (int i = 0; i < params.size() && i < args.size(); i++) {
            if (!(args.get(i) instanceof AstNode.Arr array) || !hasUnknown(array)) continue;
            String slot = params.get(i).getName();
            if (!contentSlot(element.getTypeName(), slot)) continue;
            var items = element.getProps().get(slot) instanceof OpenUIArray evaluated ? evaluated.getItems() : List.<OpenUIValue>of();
            var notices = notices(slot, array.getElements(), items);
            if (notices.isEmpty()) continue;
            frame.addNotices(element, notices);
            for (Notice notice : notices) placed.add(notice.name());
        }
    }

    private boolean hasUnknown(AstNode.Arr array) {
        for (AstNode entry : array.getElements()) if (unknown(entry) != null) return true;
        return false;
    }

    /**
     * The entries of {@code entries} that are unknown calls, placed among {@code items}, what the
     * evaluator kept of them. An entry with an identity matches the item that carries it. Any other
     * entry, such as a ternary or {@code @Each}, takes items up to the next one a later entry names.
     */
    private List<Notice> notices(String slot, List<AstNode> entries, List<OpenUIValue> items) {
        var later = new HashMap<String, Integer>();
        for (AstNode entry : entries) if (unknown(entry) == null && id(entry) != null) later.merge(id(entry), 1, Integer::sum);
        var out = new ArrayList<Notice>();
        int at = 0;
        for (AstNode entry : entries) {
            AstNode.Comp call = unknown(entry);
            String id = id(entry);
            if (call != null) {
                out.add(new Notice(slot, at, call.getName(), id == null ? Integer.toString(out.size()) : id));
                continue;
            }
            if (id != null) {
                later.merge(id, -1, Integer::sum);
                if (at < items.size() && id.equals(identity(items.get(at)))) at++;
                continue;
            }
            while (at < items.size() && later.getOrDefault(identity(items.get(at)), 0) <= 0) at++;
        }
        return out;
    }

    /** The unknown call an entry renders: written inline, or as the whole of a statement it names, through any aliases. */
    private AstNode.Comp unknown(AstNode entry) {
        AstNode target = resolve(entry);
        return target instanceof AstNode.Comp call && !call.isFunctionCall() && unknownName(call.getName()) ? call : null;
    }

    private boolean unknownName(String name) {
        return !library.getComponentNames().contains(name) && !LangSyntax.builtin(name)
                && !name.equals("Action") && !name.equals("Query") && !name.equals("Mutation");
    }

    /** The identity an entry's element carries: a component's id, or a component statement's name. */
    private String id(AstNode entry) {
        if (entry instanceof AstNode.Comp call) return call.getComponentId();
        // The parser tags an element reached through an alias with the name the entry wrote.
        if (entry instanceof AstNode.Ref ref && resolve(ref) instanceof AstNode.Comp) return ref.getName();
        return null;
    }

    /**
     * What an entry stands for after following references: {@code a} in {@code a = b} and
     * {@code b = Fancy("x")} stands for the call. A reference that is undefined or that comes back
     * to a name already followed stands for nothing.
     */
    private AstNode resolve(AstNode entry) {
        Set<String> seen = null;
        AstNode node = entry;
        while (node instanceof AstNode.Ref ref) {
            if (seen == null) seen = new HashSet<>();
            if (!seen.add(ref.getName())) return null;
            node = expression(ref.getName());
        }
        return node;
    }

    private AstNode expression(String name) { return statements.get(name); }

    private static String identity(OpenUIValue value) {
        if (!(value instanceof OpenUIElement element)) return null;
        return element.getStatementId() != null ? element.getStatementId() : element.getComponentId();
    }

    /** Whether every item a slot's schema allows is a component reference, from more than one component, or anything. */
    private boolean contentSlot(String type, String slot) {
        return slotKinds.computeIfAbsent(type + "\u0000" + slot, key -> {
            var schema = LangInternals.schema(library);
            if (schema == null || !(schema.get("$defs") instanceof OpenUIObject defs)
                    || !(defs.get(type) instanceof OpenUIObject component)
                    || !(component.get("properties") instanceof OpenUIObject props)
                    || !(props.get(slot) instanceof OpenUIObject prop)
                    || !(prop.get("items") instanceof OpenUIObject items)) return false;
            if (items.getKeys().isEmpty()) return true;
            if (!(items.get("anyOf") instanceof OpenUIArray options) || options.getSize() < 2) return false;
            for (OpenUIValue option : options.getItems())
                if (!(option instanceof OpenUIObject o) || o.get("$ref") == null) return false;
            return true;
        });
    }
}
