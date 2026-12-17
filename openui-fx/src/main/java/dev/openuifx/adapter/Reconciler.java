package dev.openuifx.adapter;

import dev.openuifx.api.*;
import javafx.scene.Node;
import javafx.scene.control.Label;

import java.util.*;

/** A frame visits every mounted child. Dropping the old map releases unvisited nodes. */
final class Reconciler {
    private record Mounted(String type, FxComponent renderer, Node node, Context context) {}
    private final Session session;
    private final ComponentRegistry registry;
    private Map<String, Mounted> mounted = new HashMap<>();
    private Map<String, Mounted> next;
    private final Fields page;
    private final Map<String, Fields> forms = new HashMap<>();

    Reconciler(Session session, ComponentRegistry registry) {
        this.session = session;
        this.registry = registry;
        page = new Fields(null, session);
    }

    Node reconcile(UINode root) {
        page.begin();
        forms.values().forEach(Fields::begin);
        next = new HashMap<>();
        Node node = root == null ? null : render(root, page);
        forms.keySet().retainAll(next.keySet());
        mounted = next;
        next = null;
        return node;
    }

    Set<String> formNames() {
        Set<String> names = new HashSet<>();
        forms.values().forEach(f -> names.add(f.formName()));
        return names;
    }

    private Node render(UINode ui, Fields fields) {
        if (ui == null) return null;
        String key = ui.key();
        if (ui.type().equals("Form")) {
            String name = ui.props().string("name");
            fields = forms.compute(key, (k, prior) -> prior != null && Objects.equals(name, prior.formName())
                    ? prior : new Fields(name, session));
        }
        fields.track(ui);
        var renderer = registry.get(ui.type()).orElse(null);
        var old = mounted.get(key);
        boolean matches = old != null && old.type.equals(ui.type()) && renderer == old.renderer;
        Context context = matches ? old.context : new Context();
        context.current = ui;
        context.fields = fields;
        Node node;
        try {
            if (renderer == null) node = matches ? old.node : placeholder(ui.type());
            else if (matches && renderer.update(old.node, ui, context)) node = old.node;
            else node = Objects.requireNonNull(renderer.create(ui, context));
        } catch (RuntimeException failure) {
            session.renderError(ui, failure);
            return placeholder(ui.type());
        }
        // A tab or accordion can mount a child in an event handler between frames.
        // Make it reusable now, then prune inactive siblings on the next full pass.
        Map<String, Mounted> destination = next != null ? next : mounted;
        destination.put(key, new Mounted(ui.type(), renderer, node, context));
        return node;
    }

    static Label placeholder(String type) {
        var label = new Label("Unsupported component · " + type);
        label.getStyleClass().add("openui-placeholder");
        return label;
    }

    /** Kept with the node so handlers installed in create always see the latest props and form. */
    private final class Context implements RenderContext {
        UINode current;
        Fields fields;
        public Node render(UINode child) {
            if (next == null) session.changed();
            return Reconciler.this.render(child, fields);
        }
        public boolean isStreaming() { return session.streaming(); }
        public FormScope form() { return fields; }
        public Theme theme() { return session.theme; }
        public void dispatch(ActionRef action) {
            String label = current.props().string("label");
            if (label == null) label = current.props().string("name");
            session.dispatch(action, label, fields);
        }
        public void openUrl(String url) { session.openUrl(url, fields); }
        public boolean allowsUrl(String url) { return session.isAllowedUrl(url); }
        public Object read(Binding binding) {
            return binding == null ? null : Values.unwrap(session.store.get(binding.stateName()));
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
