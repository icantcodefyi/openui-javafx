package dev.openuifx.adapter;

import dev.openuifx.api.*;
import com.openui.lang.OpenUIValue;
import javafx.scene.Node;
import javafx.scene.control.Label;

import java.util.*;

/** A frame visits every mounted child. Dropping the old map releases unvisited nodes. */
final class Reconciler {
    /** Components one frame may render; shared references can otherwise expand exponentially. */
    static final int NODE_BUDGET = 10_000;
    /** Nesting depth one frame may render, well before the JVM stack runs out. */
    static final int MAX_DEPTH = 256;

    private record Mounted(String type, FxComponent renderer, Node node, Context context) {}
    private final Session session;
    private final ComponentRegistry registry;
    private Map<String, Mounted> mounted = new HashMap<>();
    private Map<String, Mounted> next;
    private final Fields page;
    private final Map<String, Fields> forms = new HashMap<>();
    private int rendered;
    private int depth;
    private boolean truncated;
    private String streamSource;
    private Context active;

    void watchHostSnapshot() {
        if (active != null) active.dynamic = true;
    }

    Reconciler(Session session, ComponentRegistry registry) {
        this.session = session;
        this.registry = registry;
        page = new Fields(null, session);
    }

    Node reconcile(UINode root) {
        streamSource = null;
        page.begin();
        forms.values().forEach(Fields::begin);
        next = new HashMap<>();
        rendered = 0;
        depth = 0;
        truncated = false;
        Node node = root == null ? null : render(root, page);
        var hidden = new TreeSet<>(forms.keySet());
        hidden.removeIf(key -> next.containsKey(key) && next.get(key).type.equals("Form"));
        if (root != null && !hidden.isEmpty()) retainHiddenForms(root, hidden);
        forms.keySet().removeAll(hidden);
        mounted = next;
        next = null;
        return node;
    }

    // Inspect only paths leading to previously mounted forms. Expanding every
    // inactive sibling could visit exponentially many uses of a shared subtree.
    private void retainHiddenForms(UINode node, NavigableSet<String> hidden) {
        if (hidden.contains(node.key()) && node.type().equals("Form")
                && Objects.equals(forms.get(node.key()).formName(), node.props().string("name"))) {
            hidden.remove(node.key());
        }
        String prefix = node.key() + ".";
        String candidate = hidden.ceiling(prefix);
        if (candidate == null || !candidate.startsWith(prefix)) return;
        for (String name : node.props().names()) {
            String path = prefix + name;
            candidate = hidden.ceiling(path);
            if (candidate == null || !candidate.startsWith(path)) continue;
            Object child = node.props().raw(name);
            if (child instanceof UINode ui) retainHiddenForms(ui, hidden);
            else for (UINode ui : node.props().children(name)) retainHiddenForms(ui, hidden);
        }
    }

    Set<String> formNames() {
        Set<String> names = new HashSet<>();
        forms.values().forEach(f -> names.add(f.formName()));
        return names;
    }

    private Node render(UINode ui, Fields fields) {
        if (ui == null) return null;
        if (next == null && depth == 0) {
            rendered = 0;
            truncated = false;
            session.changed();
        }
        if (rendered >= NODE_BUDGET) return truncate(ui, "Render limit reached · more than "
                + NODE_BUDGET + " components; the rest were not drawn");
        if (depth >= MAX_DEPTH) return truncate(ui, "Render limit reached · nesting deeper than "
                + MAX_DEPTH + " levels was not drawn");
        rendered++;
        depth++;
        try {
            return mount(ui, fields);
        } finally {
            depth--;
        }
    }

    private Node mount(UINode ui, Fields fields) {
        String key = ui.key();
        if (ui.type().equals("Form")) {
            String name = ui.props().string("name");
            fields = forms.compute(key, (k, prior) -> prior != null && Objects.equals(name, prior.formName())
                    ? prior : new Fields(name, session));
        }
        fields.track(ui);
        var renderer = registry.get(ui.type()).orElse(null);
        var old = mounted.get(key);
        boolean matches = old != null && !old.context.failed && old.type.equals(ui.type()) && renderer == old.renderer;
        Context context = matches ? old.context : new Context();
        if (matches && next != null && context.unchanged(ui, fields)) {
            retain(old);
            return old.node;
        }
        context.begin();
        context.current = ui;
        context.fields = fields;
        Node node;
        // A tab or accordion can mount a child in an event handler between frames.
        // Make it reusable now, then prune inactive siblings on the next full pass.
        Map<String, Mounted> destination = next != null ? next : mounted;
        Context parent = active;
        active = context;
        try {
            if (renderer == null) node = matches ? old.node : placeholder(ui.type());
            else if (matches && renderer.update(old.node, ui, context)) node = old.node;
            else node = Objects.requireNonNull(matches
                    ? renderer.recreate(old.node, ui, context)
                    : renderer.create(ui, context));
        } catch (RuntimeException failure) {
            session.renderError(ui, failure);
            if (old == null) return errorNotice(ui.type());
            old.context.failed = true;
            // Keep the last good node, and its mounted subtree so later frames reuse it.
            destination.put(key, old);
            if (destination != mounted) {
                String prefix = key + ".";
                mounted.forEach((k, v) -> {
                    if (k.startsWith(prefix)) destination.putIfAbsent(k, v);
                });
            }
            return old.node;
        } finally {
            active = parent;
        }
        destination.put(key, new Mounted(ui.type(), renderer, node, context));
        return node;
    }

    private void retain(Mounted entry) {
        var ui = entry.context.current;
        next.put(ui.key(), entry);
        if (entry.renderer != null) {
            try {
                entry.renderer.skipped(entry.node, ui);
            } catch (RuntimeException failure) {
                entry.context.failed = true;
                session.renderError(ui, failure);
            }
        }
        entry.context.retainChildren();
    }

    /** First refusal in a frame shows a notice in place; further refusals render nothing. */
    private Node truncate(UINode ui, String message) {
        if (truncated) return null;
        truncated = true;
        session.renderError(ui, new RenderLimit(message));
        var label = new Label(message);
        label.getStyleClass().addAll("openui-placeholder", "openui-render-limit");
        return label;
    }

    static Label errorNotice(String type) {
        var label = new Label("Render error · " + type);
        label.getStyleClass().addAll("openui-placeholder", "openui-render-error");
        return label;
    }

    /** A diagnostic whose text is its message alone. */
    static final class RenderLimit extends RuntimeException {
        RenderLimit(String message) { super(message, null, false, false); }
        @Override public String toString() { return getMessage(); }
    }

    static Label placeholder(String type) {
        var label = new Label("Unsupported component · " + type);
        label.getStyleClass().add("openui-placeholder");
        return label;
    }

    /** Kept with the node so handlers installed in create always see the latest props and form. */
    private final class Context implements RenderContext, FormScope {
        boolean failed, dynamic, watchesStream, streaming;
        Theme theme;
        Map<String, OpenUIValue> bindings, values;
        Map<String, String> errors;
        List<Mounted> children;
        int descendants;

        void begin() {
            dynamic = watchesStream = false;
            theme = session.theme;
            descendants = 0;
            if (children != null) children.clear();
            if (bindings != null) bindings.clear();
            if (values != null) values.clear();
            if (errors != null) errors.clear();
        }

        boolean unchanged(UINode ui, Fields scope) {
            if (dynamic || fields != scope || descendants > NODE_BUDGET - rendered) return false;
            return current.props() instanceof Values.Properties a && ui.props() instanceof Values.Properties b
                    && a.sameInputs(b) && dependenciesMatch();
        }

        boolean dependenciesMatch() {
            if (dynamic || failed || theme != session.theme
                    || (watchesStream && streaming != session.streaming())) return false;
            // The evaluator has already resolved expressions such as Text(@Upper($name)).
            // Only explicit context reads need additional per-key dependencies.
            if (children != null) for (var child : children) {
                if (mounted.get(child.context.current.key()) != child
                        || registry.get(child.type).orElse(null) != child.renderer
                        || !child.context.dependenciesMatch()) return false;
            }
            if (bindings != null) for (var e : bindings.entrySet())
                if (!Objects.equals(e.getValue(), session.store.get(e.getKey()))) return false;
            if (values != null) for (var e : values.entrySet())
                if (!Objects.equals(e.getValue(), fields.current(e.getKey()))) return false;
            if (errors != null) for (var e : errors.entrySet())
                if (!Objects.equals(e.getValue(), fields.error(e.getKey()))) return false;
            return true;
        }

        UINode current;
        Fields fields;
        void retainChildren() {
            if (children == null) return;
            for (var child : children) {
                rendered++;
                var ui = child.context.current;
                fields.track(ui);
                retain(child);
            }
        }

        public Node render(UINode child) {
            if (active != this || next == null || child == null) dynamic = true;
            Node node = Reconciler.this.render(child, fields);
            if (!dynamic) {
                var entry = next.get(child.key());
                // Dynamic selectors, form boundaries and truncated trees need a full visit.
                if (entry == null || entry.context.dynamic || entry.context.failed || entry.context.fields != fields
                        || entry.context == this || descendants + entry.context.descendants >= 64) {
                    dynamic = true;
                } else {
                    if (children == null) children = new ArrayList<>(2);
                    children.add(entry);
                    descendants += 1 + entry.context.descendants;
                }
            }
            return node;
        }
        public boolean isStreaming() {
            if (active == this) {
                watchesStream = true;
                streaming = session.streaming();
            }
            return session.streaming();
        }
        public boolean isTruncated(String value) { dynamic = true; return session.truncated(value); }
        public long hostRevision() { dynamic = true; return StreamingEdits.forSession(session).revision(); }
        public long nextEditSequence() { return StreamingEdits.nextSequence(); }
        public Binding hostTarget(Binding prefix, String field) {
            dynamic = true;
            return StreamingEdits.forSession(session).hostTarget(prefix, field);
        }
        public boolean isProvisional(String token) {
            dynamic = true;
            if (!session.streaming()) return false;
            if (streamSource == null) streamSource = session.text();
            return streamSource.endsWith(token);
        }
        public FormScope form() { return this; }
        public String formName() { return fields.formName(); }
        private OpenUIValue field(String name) {
            if (active != this) return fields.current(name);
            if (values == null) values = new HashMap<>();
            var value = fields.current(name);
            values.put(name, value);
            return value;
        }
        public Object value(String name) { return Values.unwrap(field(name)); }
        public boolean hasValue(String name) { return field(name) != null; }
        public String error(String name) {
            if (active != this) return fields.error(name);
            if (errors == null) errors = new HashMap<>();
            String error = fields.error(name);
            errors.put(name, error);
            return error;
        }
        public void setValue(String name, Object value) { fields.setValue(name, value); }
        public void previewValue(String name, Object value) { fields.previewValue(name, value); }
        public void registerField(String name, Object rules) {
            // Fields.track replays the declared registration even on a skipped visit.
            // Arbitrary registrations still need the component to run each frame.
            if (name == null || current.type().equals("Form") || !name.equals(current.props().string("name"))
                    || rules != current.props().raw("rules")) dynamic = true;
            fields.registerField(name, rules);
        }
        public Theme theme() { return session.theme; }
        public void dispatch(ActionRef action) {
            String label = current.props().string("label");
            if (label == null) label = current.props().string("name");
            session.dispatch(action, label, fields, current.props());
        }
        public void sendMessage(String text) { session.dispatch(null, text, fields, null); }
        public void openUrl(String url) { session.openUrl(url, fields); }
        public boolean allowsUrl(String url) { dynamic = true; return session.isAllowedUrl(url); }
        public Object read(Binding binding) {
            if (binding == null) return null;
            if (active != this) return Values.unwrap(session.store.get(binding.stateName()));
            if (bindings == null) bindings = new HashMap<>();
            var value = session.store.get(binding.stateName());
            bindings.put(binding.stateName(), value);
            return Values.unwrap(value);
        }
        public void write(Binding binding, Object value) {
            if (binding == null) return;
            fields.clear(current.props().string("name"));
            var assignment = current.props() instanceof Values.Properties p ? p.assignment(binding) : null;
            var next = Values.of(value);
            if (assignment != null) next = session.result().setValue(assignment, next, session.context());
            session.write(binding.stateName(), next, false);
        }
    }
}
