package dev.openuifx.components.matrix;

import dev.openuifx.ChatLibrary;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ActionEvent;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.ChatComponents;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A real {@link OpenUIView} on a window-less scene, with a registry that records every
 * create, recreate and update call per node key. Use it on the FX thread only.
 */
final class Rig {

    /** One component call the reconciler made, with the node it produced. */
    record Call(String kind, String type, String key, Node node) {}

    final OpenUIView view;
    final Scene scene;
    final StackPane host;
    final List<ActionEvent> actions = new ArrayList<>();
    final List<Map<String, Object>> states = new ArrayList<>();
    final List<String> opened = new ArrayList<>();
    final List<Call> calls = new ArrayList<>();
    final List<Throwable> failures = new ArrayList<>();
    private final Map<String, Node> latest = new LinkedHashMap<>();
    private final Map<String, String> types = new LinkedHashMap<>();

    private Rig(boolean chat, double width) {
        ComponentRegistry base = chat ? ChatComponents.createRegistry() : StandardComponents.createRegistry();
        ComponentRegistry recording = new ComponentRegistry();
        base.all().forEach((type, component) -> recording.register(type, new Recording(type, component)));
        view = new OpenUIView(chat ? ChatLibrary.load() : StandardLibrary.load(), recording);
        view.addActionListener(actions::add);
        view.addStateListener(states::add);
        view.addUrlOpener(opened::add);
        view.setUrlPolicy(url -> url.startsWith("https://") || url.startsWith("http://")
                || url.startsWith("file:") || url.startsWith("jar:"));
        host = new StackPane(view);
        scene = new Scene(host, width, 600);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
    }

    static Rig standard() { return new Rig(false, 640); }

    static Rig chat() { return new Rig(true, 640); }

    static Rig of(boolean chat) { return new Rig(chat, 640); }

    static Rig of(boolean chat, double width) { return new Rig(chat, width); }

    /** Render a complete program as one finished message. */
    Rig render(String source) {
        view.push(source);
        view.finish();
        return settle();
    }

    /** Replace the whole program in place, as a host does for a revised message. */
    Rig set(String source) {
        view.setText(source);
        return settle();
    }

    Rig settle() {
        view.flush();
        host.applyCss();
        host.layout();
        return this;
    }

    void markCalls() { calls.clear(); }

    // ── Lookup ───────────────────────────────────────────────────────────────

    /** The node the reconciler last mounted for {@code key}, e.g. "root". */
    Node node(String key) {
        Node node = latest.get(key);
        if (node == null) node = latest.get(key + "#" + key);
        if (node == null) throw new AssertionError("Nothing mounted for key " + key + "; mounted: " + types);
        return node;
    }

    String typeOf(String key) { return types.get(key); }

    Map<String, String> mountedTypes() { return types; }

    long creates(String key) {
        return calls.stream().filter(c -> (c.key.equals(key) || c.key.equals(key + "#" + key))
                && !c.kind.equals("update")).count();
    }

    long creates() { return calls.stream().filter(c -> !c.kind.equals("update")).count(); }

    static <T extends Node> List<T> all(Node root, Class<T> type) {
        List<T> out = new ArrayList<>();
        walk(root, n -> {
            if (type.isInstance(n)) out.add(type.cast(n));
            return true;
        });
        return out;
    }

    static <T extends Node> T first(Node root, Class<T> type) {
        List<T> found = all(root, type);
        if (found.isEmpty()) throw new AssertionError("No " + type.getSimpleName() + " under " + root);
        return found.get(0);
    }

    static List<Node> styled(Node root, String styleClass) {
        List<Node> out = new ArrayList<>();
        walk(root, n -> {
            if (n.getStyleClass().contains(styleClass)) out.add(n);
            return true;
        });
        return out;
    }

    static Node styledOne(Node root, String styleClass) {
        List<Node> found = styled(root, styleClass);
        if (found.isEmpty()) throw new AssertionError("No ." + styleClass + " under " + root.getClass().getSimpleName()
                + " " + root.getStyleClass());
        return found.get(0);
    }

    /** Visible text of a subtree: labels, buttons, Text runs and editors, in scene order. */
    static String text(Node root) {
        StringBuilder sb = new StringBuilder();
        walk(root, n -> {
            if (!n.isVisible()) return false;
            String t = null;
            if (n instanceof Labeled l) t = l.getText();
            else if (n instanceof Text tx && !(n.getParent() instanceof Labeled)) t = tx.getText();
            else if (n instanceof TextInputControl in) t = in.getText();
            if (t != null && !t.isEmpty()) sb.append(t).append('\n');
            return !(n instanceof Labeled) && !(n instanceof TextInputControl);
        });
        return sb.toString();
    }

    /** Concatenated text of a TextFlow, as markdown paragraphs render it. */
    static String flowText(TextFlow flow) {
        StringBuilder sb = new StringBuilder();
        for (Node n : flow.getChildren()) if (n instanceof Text t) sb.append(t.getText());
        return sb.toString();
    }

    static void walk(Node node, Predicate<Node> visit) {
        if (node == null || !visit.test(node)) return;
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) walk(child, visit);
        }
        if (node instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null && sp.getSkin() == null) {
            walk(sp.getContent(), visit);
        }
    }

    // ── Recording registry ───────────────────────────────────────────────────

    private final class Recording implements FxComponent {
        private final String type;
        private final FxComponent inner;

        Recording(String type, FxComponent inner) {
            this.type = type;
            this.inner = inner;
        }

        private Node mounted(String kind, UINode node, Node result) {
            calls.add(new Call(kind, type, node.key(), result));
            latest.put(node.key(), result);
            types.put(node.key(), type);
            return result;
        }

        private RuntimeException failed(String kind, UINode node, RuntimeException e) {
            failures.add(new AssertionError(kind + " " + type + " [" + node.key() + "] threw " + e, e));
            return e;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            try {
                return mounted("create", node, inner.create(node, ctx));
            } catch (RuntimeException e) {
                throw failed("create", node, e);
            }
        }

        @Override
        public Node recreate(Node previous, UINode node, RenderContext ctx) {
            try {
                return mounted("recreate", node, inner.recreate(previous, node, ctx));
            } catch (RuntimeException e) {
                throw failed("recreate", node, e);
            }
        }

        @Override
        public void skipped(Node existing, UINode node) {
            inner.skipped(existing, node);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            try {
                boolean kept = inner.update(existing, node, ctx);
                if (kept) mounted("update", node, existing);
                return kept;
            } catch (RuntimeException e) {
                throw failed("update", node, e);
            }
        }
    }
}
