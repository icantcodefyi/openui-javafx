package dev.openuifx.adapter;

import dev.openuifx.api.*;
import com.openui.lang.OpenUIValue;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.TextInputControl;
import java.util.function.UnaryOperator;
import javafx.scene.control.Label;

import java.util.*;
import java.util.function.Predicate;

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
    private record Editor(String path, String part) {}
    private record Selection(String text, int anchor, int caret) {}
    private final Map<Editor, Selection> selections = new HashMap<>();
    // The evaluated tree of this frame, and node positions by type filter, computed on first use.
    private UINode root;
    private List<UINode> documentOrder;
    private final Map<Predicate<String>, Map<String, Integer>> positions = new IdentityHashMap<>();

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
        this.root = root;
        documentOrder = null;
        positions.clear();
        page.begin();
        forms.values().forEach(Fields::begin);
        next = new HashMap<>();
        rendered = 0;
        depth = 0;
        truncated = false;
        Node node = root == null ? null : render(root, page);
        var hidden = new TreeSet<>(forms.keySet());
        hidden.removeIf(key -> next.containsKey(key) && next.get(key).type.equals("Form"));
        for (String path : session.edits.paths()) if (!next.containsKey(path)) hidden.add(path);
        if (root != null && !hidden.isEmpty()) reconcileHidden(root, hidden);
        forms.keySet().removeAll(hidden);
        mounted = next;
        next = null;
        return node;
    }

    // Inspect only paths leading to previously mounted forms and edits. Expanding every
    // inactive sibling could visit exponentially many uses of a shared subtree.
    private void reconcileHidden(UINode node, NavigableSet<String> hidden) {
        if (hidden.contains(node.key()) && !node.type().equals("Form")) {
            if (!pending(node)) session.edits.resolveHidden(session, node);
        } else if (hidden.contains(node.key()) && forms.containsKey(node.key())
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
            if (child instanceof UINode ui) reconcileHidden(ui, hidden);
            else for (UINode ui : node.props().children(name)) reconcileHidden(ui, hidden);
        }
    }

    // A hidden field whose name or binding is still streaming keeps its draft until both complete.
    private boolean pending(UINode node) {
        String name = node.props().string("name");
        var binding = node.props().binding("value");
        return session.streaming() && (name == null || name.isBlank() || provisional(name, node.type())
                || binding != null && provisional(binding.stateName(), node.type()));
    }

    /** Whether {@code token} is the open literal or reference at the end of the stream, inside a call of {@code type}. */
    private boolean provisional(String token, String type) {
        if (!session.streaming()) return false;
        if (streamSource == null) streamSource = session.shownText();
        if (token.isEmpty()) return true;
        if (!streamSource.endsWith(token)) return false;
        // The open literal or reference must be the token itself, inside a call of this
        // component: a stream ending in Slider("pass4 leaves complete fields "s4" and "pass4" alone.
        // A literal opens with either quote (§1.4).
        int start = streamSource.length() - token.length();
        if (start > 0) {
            char before = streamSource.charAt(start - 1);
            boolean whole = token.startsWith("$") ? !Character.isLetterOrDigit(before) && before != '_' && before != '$'
                    : before == '"' || before == '\'';
            if (!whole) return false;
        }
        return type.equals(session.openType());
    }

    /** The 1-based position of the node with {@code key} among the nodes {@code types} accepts, or 0. */
    int position(Predicate<String> types, String key) {
        return positions.computeIfAbsent(types, accepted -> {
            var found = new HashMap<String, Integer>();
            for (UINode ui : documentOrder()) if (accepted.test(ui.type())) found.putIfAbsent(ui.key(), found.size() + 1);
            return found;
        }).getOrDefault(key, 0);
    }

    /** Every node of the frame's tree in document order, up to the frame's node budget. */
    private List<UINode> documentOrder() {
        if (documentOrder != null) return documentOrder;
        documentOrder = new ArrayList<>();
        if (root != null) collect(root, documentOrder);
        return documentOrder;
    }

    private static void collect(Object value, List<UINode> out) {
        if (out.size() >= NODE_BUDGET) return;
        if (value instanceof UINode ui) {
            out.add(ui);
            for (String name : ui.props().names()) collect(ui.props().raw(name), out);
        } else if (value instanceof List<?> list) {
            for (Object item : list) if (item instanceof UINode || item instanceof List<?> || item instanceof Map<?, ?>) collect(item, out);
        } else if (value instanceof Map<?, ?> map) {
            for (Object item : map.values()) if (item instanceof UINode || item instanceof List<?> || item instanceof Map<?, ?>) collect(item, out);
        }
    }

    Set<String> formNames() {
        Set<String> names = new HashSet<>();
        forms.values().forEach(f -> names.add(f.formName()));
        return names;
    }

    /** Counts nodes created or updated, for {@link FxComponent#RENDERED}. */
    private static long renders;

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
        var renderer = renderer(ui.type());
        var old = mounted.get(key);
        boolean matches = old != null && !old.context.failed && old.type.equals(ui.type()) && renderer == old.renderer;
        Context context = matches ? old.context : new Context();
        // Replay the registration of a node that was a field last frame. Others become fields by acting as one.
        if (context.field) fields.track(ui);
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
        node.getProperties().put(FxComponent.RENDERED, ++renders);
        return node;
    }

    /** The registered renderer, or the built-in one for {@link UINode#TEXT}. */
    private FxComponent renderer(String type) {
        if (type.equals(UINode.TEXT)) return registry.get(type).orElse(PrimitiveText.INSTANCE);
        // The evaluated tree holds only library components. Any other type is a notice for an unknown call.
        if (!session.defines(type)) return session.unknownComponent();
        return registry.get(type).orElse(null);
    }

    /** A string, number or boolean in a component position, drawn as wrapping text. */
    private static final class PrimitiveText implements FxComponent {
        static final PrimitiveText INSTANCE = new PrimitiveText();

        public Node create(UINode node, RenderContext ctx) {
            var label = new Label();
            label.getStyleClass().add("openui-primitive-text");
            label.setWrapText(true);
            update(label, node, ctx);
            return label;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Label label)) return false;
            label.setText(node.props().string("text"));
            return true;
        }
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
        /**
         * Whether the renderer used this node's own field in its last visit: its {@code name} in the form,
         * or its {@code value} binding. Only such nodes register, as react-lang registers only the
         * components that call its field hooks. An Icon or IconButton with a name is not a field.
         */
        boolean field;
        /** Whether a resolved edit was asked for while none was pending, so a new one needs a visit. */
        boolean watchesDrafts;
        /** The answers {@link #isProvisional} gave this visit, by token. */
        Map<String, Boolean> provisionals;
        Theme theme;
        Map<String, OpenUIValue> bindings, values;
        Map<String, String> errors;
        Map<Predicate<String>, Integer> places;
        List<Mounted> children;
        int descendants;

        void begin() {
            dynamic = watchesStream = watchesDrafts = field = false;
            theme = session.theme;
            descendants = 0;
            if (children != null) children.clear();
            if (bindings != null) bindings.clear();
            if (values != null) values.clear();
            if (errors != null) errors.clear();
            if (places != null) places.clear();
            if (provisionals != null) provisionals.clear();
        }

        boolean unchanged(UINode ui, Fields scope) {
            if (dynamic || fields != scope || descendants > NODE_BUDGET - rendered) return false;
            if (current.props() instanceof Values.TextProps text) return text.equals(ui.props()) && dependenciesMatch();
            if (current.props() instanceof Values.NoticeProps notice) return notice.equals(ui.props()) && dependenciesMatch();
            return current.props() instanceof Values.Properties a && ui.props() instanceof Values.Properties b
                    && a.sameInputs(b) && dependenciesMatch();
        }

        boolean dependenciesMatch() {
            if (dynamic || failed || theme != session.theme
                    || (watchesStream && streaming != session.streaming())
                    || (watchesDrafts && !session.edits.idle())) return false;
            // The evaluator has already resolved expressions such as Text(@Upper($name)).
            // Only explicit context reads need additional per-key dependencies.
            if (children != null) for (var child : children) {
                if (mounted.get(child.context.current.key()) != child
                        || renderer(child.type) != child.renderer
                        || !child.context.dependenciesMatch()) return false;
            }
            if (bindings != null) for (var e : bindings.entrySet())
                if (!Objects.equals(e.getValue(), session.store.get(e.getKey()))) return false;
            if (values != null) for (var e : values.entrySet())
                if (!Objects.equals(e.getValue(), fields.current(e.getKey()))) return false;
            if (errors != null) for (var e : errors.entrySet())
                if (!Objects.equals(e.getValue(), fields.error(e.getKey()))) return false;
            if (places != null) for (var e : places.entrySet())
                if (e.getValue() != Reconciler.this.position(e.getKey(), current.key())) return false;
            if (provisionals != null) for (var e : provisionals.entrySet())
                if (e.getValue() != provisional(e.getKey(), current.type())) return false;
            return true;
        }

        UINode current;
        Fields fields;
        void retainChildren() {
            if (children == null) return;
            for (var child : children) {
                rendered++;
                var ui = child.context.current;
                if (child.context.field) fields.track(ui);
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
        public void requestRender() {
            dynamic = true;
            session.changed();
        }
        public boolean isStreaming() {
            if (active == this) {
                watchesStream = true;
                streaming = session.streaming();
            }
            return session.streaming();
        }
        public boolean isTruncated(String value) {
            // sameInputs compares the verdict of every string in the props, so asking about one of
            // them needs no visit when the props are unchanged. Any other string needs a full visit.
            if (value != null && !(current.props() instanceof Values.Properties p && p.holds(value))) dynamic = true;
            return safety().truncated(value);
        }
        public boolean isSettled(String value) {
            if (value == null) return false;
            if (!isStreaming()) return !isTruncated(value);
            boolean settled = safety().settled(value);
            // Text still to come can settle the same string, with props that compare equal.
            if (!settled) dynamic = true;
            return settled;
        }
        /** Verdicts of the frame the current props come from. */
        private Safety safety() {
            return current.props() instanceof Values.Properties p ? p.safety() : Safety.NONE;
        }
        public void trackSelection(TextInputControl editor, String part) {
            if (!session.streaming() && selections.isEmpty()) return;
            var key = new Editor(current.key(), part);
            var saved = selections.remove(key);
            if (saved != null && saved.text.equals(editor.getText())) editor.selectRange(saved.anchor, saved.caret);
            if (!session.streaming()) return;
            editor.sceneProperty().addListener((obs, old, scene) -> {
                if (scene == null && session.streaming()) {
                    selections.put(key, new Selection(editor.getText(), editor.getAnchor(), editor.getCaretPosition()));
                }
            });
        }
        private void interaction() {
            if (active != null || !session.streaming()) return;
            var owner = mounted.get(current.key());
            if (owner != null) owner.node.fireEvent(new Event(FIELD_EDIT));
        }
        public void deferEdit(String field, boolean provisional, Object value) {
            interaction();
            session.edits.defer(current.key(), fields.formName(), field, provisional, value);
            if (!provisional) session.markEdit();
            session.changed();
        }
        public Draft resolveEdit(String field, Binding binding, boolean provisional,
                                 UnaryOperator<Object> resolve) {
            // With no edit pending the answer is null until one is made, so only then must this run again.
            if (session.streaming()) {
                if (session.edits.idle()) watchesDrafts = true;
                else dynamic = true;
            }
            return session.edits.resolve(session, current.key(), fields.formName(), field, binding, provisional, resolve);
        }
        public long hostRevision() { dynamic = true; return session.edits.revision(); }
        public long nextEditSequence() { return StreamingEdits.nextSequence(); }
        public Binding hostTarget(Binding prefix, String field) {
            dynamic = true;
            return session.edits.hostTarget(prefix, field);
        }
        public boolean isProvisional(String token) {
            boolean answer = provisional(token, current.type());
            // The node depends on the answer, which only the stream's end can change.
            if (active == this) {
                if (provisionals == null) provisionals = new HashMap<>(2);
                provisionals.put(token, answer);
            } else dynamic = true;
            return answer;
        }
        public FormScope form() { return this; }

        /** Registers the node as a field when {@code name} is its own field name. */
        private void claim(String name) {
            if (field || name == null || current.type().equals("Form") || !name.equals(current.props().string("name"))) return;
            field = true;
            fields.track(current);
        }

        private void claim(Binding binding) {
            var own = current.props().binding("value");
            if (!field && binding != null && own != null && own.stateName().equals(binding.stateName()))
                claim(current.props().string("name"));
        }
        public String formName() { return fields.formName(); }
        private OpenUIValue field(String name) {
            claim(name);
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
        public void setValue(String name, Object value) { interaction(); claim(name); fields.setValue(name, value); }
        public void previewValue(String name, Object value) { deferEdit(name, false, value); }
        public void validateField(String name) { if (!session.streaming()) fields.validateField(name); }
        public void clearError(String name) { fields.clearError(name); }
        public void registerField(String name, Object rules) {
            // Fields.track replays the declared registration even on a skipped visit.
            // Arbitrary registrations still need the component to run each frame.
            if (name == null || current.type().equals("Form") || !name.equals(current.props().string("name"))
                    || rules != current.props().raw("rules")) dynamic = true;
            claim(name);
            fields.registerField(name, rules);
        }
        public Theme theme() { return session.theme; }
        public int position(Predicate<String> types) {
            int place = Reconciler.this.position(types, current.key());
            if (active == this) {
                if (places == null) places = new IdentityHashMap<>(2);
                places.put(types, place);
            }
            return place;
        }
        public List<PendingSlot> pendingSlots(UINode node, String slot) {
            // Reading the streaming flag re-renders the container at finish, which drops its blocks.
            if (!session.holdsPendingSlots() || !isStreaming()) return List.of();
            return session.pendingSlots(node, slot);
        }
        public void dispatch(ActionRef action) {
            String label = current.props().string("label");
            if (label == null) label = current.props().string("name");
            session.dispatch(action, label, fields, current.props(), safety());
        }
        public void dispatch(ActionRef action, String label, Map<String, Object> item) {
            session.dispatch(action, label, fields, current.props(), safety(), item);
        }
        public void sendMessage(String text) { session.dispatch(null, text, fields, null, safety()); }
        public void openUrl(String url) { session.openUrl(url, fields, safety()); }
        public boolean allowsUrl(String url) { dynamic = true; return session.isAllowedUrl(url); }
        public Object read(Binding binding) {
            if (binding == null) return null;
            claim(binding);
            if (active != this) return Values.unwrap(session.store.get(binding.stateName()));
            if (bindings == null) bindings = new HashMap<>();
            var value = session.store.get(binding.stateName());
            bindings.put(binding.stateName(), value);
            return Values.unwrap(value);
        }
        public void write(Binding binding, Object value) {
            if (binding == null) return;
            claim(binding);
            interaction();
            fields.clear(current.props().string("name"));
            var assignment = current.props() instanceof Values.Properties p ? p.assignment(binding) : null;
            var next = Values.of(value);
            if (assignment != null) next = session.result().setValue(assignment, next, session.context());
            session.write(binding.stateName(), next, false);
        }
    }
}
