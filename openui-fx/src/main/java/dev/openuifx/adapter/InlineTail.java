package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.regex.Pattern;

/** Reuse static siblings while an inline container's last string is still growing. */
final class InlineTail {
    private static final Pattern HEAD = Pattern.compile("\\s*root\\s*=\\s*[A-Z]\\w*\\s*\\(\\s*\\[\\s*");
    private static final Pattern ITEM = Pattern.compile("[A-Z]\\w*\\s*\\(\\s*\"[^\"\\\\\\r\\n]*+\"\\s*\\)\\s*,\\s*");
    private static final Pattern OPEN = Pattern.compile("[A-Z]\\w*\\s*\\(\\s*\"[^\"\\\\\\r\\n]*+");
    private final StreamParser tail;
    private final OpenUIElement root;
    private final OpenUIArray children;
    private final OpenUIElement last;

    private InlineTail(StreamParser tail, OpenUIElement root, OpenUIArray children, OpenUIElement last) {
        this.tail = tail;
        this.root = root;
        this.children = children;
        this.last = last;
    }

    static InlineTail start(Library library, String source, ParseResult result) {
        if (source.length() < 8192 || !source.contains("[") || !result.getMeta().getIncomplete()
                || !result.getMeta().getErrors().isEmpty()) return null;
        var head = HEAD.matcher(source);
        if (!head.lookingAt()) return null;
        int pos = head.end(), count = 0;
        var item = ITEM.matcher(source);
        while (item.region(pos, source.length()).lookingAt()) {
            pos = item.end();
            count++;
        }
        if (count < 256 || !OPEN.matcher(source).region(pos, source.length()).matches()) return null;
        var root = staticRoot(result);
        if (root == null || !(only(root) instanceof OpenUIArray children)
                || children.getSize() != count + 1 || !(children.get(count) instanceof OpenUIElement last)) return null;
        var tail = library.stream();
        tail.push(source.substring(0, head.end()) + source.substring(pos), false);
        return new InlineTail(tail, root, children, last);
    }

    private static OpenUIElement staticRoot(ParseResult result) {
        return LangInternals.program(result).root instanceof Lowered.Value value
                && value.pv instanceof OpenUIElement e && e.getProps().getSize() == 1 ? e : null;
    }

    /** The single prop of a static root. */
    private static OpenUIValue only(OpenUIElement root) {
        return root.getProps().get(root.getProps().getKeys().get(0));
    }

    ParseResult append(String delta) {
        // On escapes, closure or a new statement the owner resumes the full parser.
        if (delta.chars().anyMatch(c -> c == '"' || c == '\\' || c == '\r' || c == '\n')) return null;
        var result = tail.push(delta, false);
        var compact = staticRoot(result);
        if (compact == null || !result.getMeta().getErrors().isEmpty()
                || !(only(compact) instanceof OpenUIArray items)
                || items.getSize() != 1 || !(items.get(0) instanceof OpenUIElement child)
                || !last.getTypeName().equals(child.getTypeName())) return null;
        var values = children.getItems().toArray(new OpenUIValue[0]);
        values[values.length - 1] = copy(last, child.getProps());
        var props = new OpenUIObject(root.getProps().getKeys().toArray(new String[0]),
                new OpenUIValue[]{new OpenUIArray(values, false)}, false);
        var updated = new Lowered.Value(copy(root, props));
        var p = LangInternals.program(result);
        return new ParseResult(p.library, () -> new com.openui.lang.Program(p.library, updated, null, p.meta,
                p.stateDeclarations, p.queryStatements, p.mutationStatements));
    }

    private static OpenUIElement copy(OpenUIElement e, OpenUIObject props) {
        return new OpenUIElement(e.getTypeName(), props, e.getStatementId(), e.getComponentId(),
                e.getPartial(), e.getHasDynamicProps());
    }
}
