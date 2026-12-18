package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** The reconciler bounds each frame and isolates a failing component from the rest of the page. */
class RenderBoundaryTest {

    @Test
    void sharedReferenceDagIsBoundedInsteadOfExhaustingMemory() throws Exception {
        // Fully expanded this is 2^17 leaves; it used to throw OutOfMemoryError.
        StringBuilder src = new StringBuilder("root = Stack([n0, n0])\n");
        for (int i = 0; i < 16; i++) src.append("n").append(i).append(" = Stack([n").append(i + 1)
                .append(", n").append(i + 1).append("])\n");
        src.append("n16 = TextContent(\"leaf\")\n");

        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setText(src.toString());
            view.flush();

            int leaves = count(view, n -> isText(n, "leaf"));
            int nodes = count(view, n -> true);
            assertTrue(leaves > 0, "The part within budget still renders");
            assertTrue(leaves <= Reconciler.NODE_BUDGET, "leaves: " + leaves);
            assertTrue(nodes <= 4 * Reconciler.NODE_BUDGET, "scene graph nodes: " + nodes);

            assertEquals(1, count(view, n -> n instanceof Label l && l.getText().startsWith("Render limit reached")),
                    "Exactly one visible truncation notice");
            assertTrue(hasError(view, "Render limit reached"), () -> "diagnostics: " + view.getErrors());

            // A later frame of the same document stays bounded and reuses what it mounted.
            Node first = find(view, n -> isText(n, "leaf"));
            view.setText(src + "\n");
            view.flush();
            assertSame(first, find(view, n -> isText(n, "leaf")));
            assertTrue(count(view, n -> true) <= 4 * Reconciler.NODE_BUDGET);
        });
    }

    // Exponential work would never finish, so the timeout catches it however busy the machine is.
    // RenderTimingTest bounds the same frames in seconds.
    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void sharedEmptySubtreesStayLinearPerFrame() throws Exception {
        sharedEmptySubtreeFrames();
    }

    /** Renders two frames of a program with 2^40 empty occurrences and returns their time in nanoseconds. */
    static long sharedEmptySubtreeFrames() throws Exception {
        // Each level references the next twice and the bottom is empty: 2^40 occurrences,
        // 41 distinct elements. Every per-frame walk must visit each shared value once.
        int depth = 40;
        StringBuilder src = new StringBuilder("root = Stack([n0])\n");
        for (int i = 0; i < depth; i++) src.append("n").append(i).append(" = Stack([n").append(i + 1)
                .append(", n").append(i + 1).append("])\n");
        src.append("n").append(depth).append(" = Stack([])\n");

        return fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            long start = System.nanoTime();
            view.setText(src.toString());
            view.flush();
            view.setText(src + "\n");
            view.flush();
            long took = System.nanoTime() - start;
            assertFalse(view.hasContent(), "Only empty containers");
            assertTrue(view.getUnresolvedReferences().isEmpty(), view.getUnresolvedReferences()::toString);
            return took;
        });
    }

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void sharedDataSubtreesConvertOncePerValue() throws Exception {
        sharedDataSubtreeFrame();
    }

    /** Renders a frame whose state and elements share 2^40 occurrences, and returns its time in nanoseconds. */
    static long sharedDataSubtreeFrame() throws Exception {
        // State, query status and element arrays all convert language values for Java callers.
        int depth = 40;
        StringBuilder src = new StringBuilder("""
                $s = d0
                root = Stack(e0)
                """);
        for (int i = 0; i < depth; i++) {
            src.append("d").append(i).append(" = [d").append(i + 1).append(", d").append(i + 1).append("]\n");
            src.append("e").append(i).append(" = [e").append(i + 1).append(", e").append(i + 1).append("]\n");
        }
        src.append("d").append(depth).append(" = []\n");
        src.append("e").append(depth).append(" = [TextContent(\"leaf\")]\n");

        return fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            long start = System.nanoTime();
            view.setText(src.toString());
            view.flush();
            Object state = view.getState().get("$s");
            view.getQueryStatus();
            long took = System.nanoTime() - start;
            // A shared value converts to one shared, immutable Java value.
            var outer = assertInstanceOf(List.class, state);
            assertSame(outer.get(0), outer.get(1));
            assertTrue(count(view, n -> isText(n, "leaf")) <= Reconciler.NODE_BUDGET);
            return took;
        });
    }

    @Test
    void deepDocumentNestingStopsWithDiagnostic() throws Exception {
        // The evaluator already caps document nesting; the frame must still render and report it.
        int depth = Reconciler.MAX_DEPTH + 50;
        StringBuilder src = new StringBuilder("root = Stack([n0])\n");
        for (int i = 0; i < depth; i++) src.append("n").append(i).append(" = Stack([n").append(i + 1).append("])\n");
        src.append("n").append(depth).append(" = TextContent(\"bottom\")\n");

        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setText(src.toString());
            view.flush();
            assertNull(find(view, n -> n instanceof Label l && "bottom".equals(l.getText())));
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getMessage().toLowerCase().contains("depth")),
                    () -> "diagnostics: " + view.getErrors());
        });
    }

    @Test
    void rendererThatNestsWithoutEndIsCutAtDepthLimit() throws Exception {
        // A custom renderer can synthesize children the document never declared.
        ComponentRegistry registry = StandardComponents.createRegistry();
        registry.register("Card", new FxComponent() {
            public Node create(UINode ui, RenderContext ctx) {
                var box = new VBox();
                box.getStyleClass().add("recursive");
                update(box, ui, ctx);
                return box;
            }
            public boolean update(Node existing, UINode ui, RenderContext ctx) {
                Node child = ctx.render(new UINode("Card", ui.key() + ".c", ui.props()));
                ((VBox) existing).getChildren().setAll(child == null ? List.of() : List.of(child));
                return true;
            }
        });

        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            view.setText("root = Stack([card])\ncard = Card([])\n");
            view.flush();
            int cards = count(view, n -> n.getStyleClass().contains("recursive"));
            assertTrue(cards > 0 && cards < Reconciler.MAX_DEPTH, "cards: " + cards);
            assertNotNull(find(view, n -> n instanceof Label l && l.getText().startsWith("Render limit reached")));
            assertTrue(hasError(view, "nesting deeper than " + Reconciler.MAX_DEPTH), () -> "diagnostics: " + view.getErrors());
        });
    }

    @Test
    void failingUpdateKeepsLastGoodNodeAndSubtree() throws Exception {
        var fail = new AtomicBoolean();
        ComponentRegistry registry = StandardComponents.createRegistry();
        registry.register("Card", new FxComponent() {
            public Node create(UINode ui, RenderContext ctx) {
                var box = new VBox();
                box.getStyleClass().add("flaky");
                if (!update(box, ui, ctx)) throw new IllegalStateException("unreachable");
                return box;
            }
            public boolean update(Node existing, UINode ui, RenderContext ctx) {
                if (fail.get()) throw new IllegalStateException("card exploded");
                ((VBox) existing).getChildren().setAll(ui.props().children("children").stream()
                        .map(ctx::render).toList());
                return true;
            }
        });
        String good = """
                root = Stack([card, after])
                card = Card([inner])
                inner = TextContent("inside")
                after = TextContent("sibling")
                """;

        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            view.setText(good);
            view.flush();
            Node card = find(view, n -> n.getStyleClass().contains("flaky"));
            Node inner = find(view, n -> isText(n, "inside"));
            assertNotNull(card);
            assertNotNull(inner);

            fail.set(true);
            view.setText(good.replace("sibling", "sibling 2").replace("inside", "changed"));
            view.flush();
            assertSame(card, find(view, n -> n.getStyleClass().contains("flaky")), "last good node kept");
            assertSame(card, inner.getParent(), "its subtree stays attached");
            assertNotNull(find(view, n -> isText(n, "sibling 2")));
            assertNull(find(view, n -> n instanceof Label l && l.getText().startsWith("Unsupported component")));
            assertNull(find(view, n -> n instanceof Label l && l.getText().startsWith("Render error")));
            assertTrue(hasError(view, "card exploded"), () -> "diagnostics: " + view.getErrors());

            // Recovery: the subtree under the kept node was retained, so it is reused, not rebuilt.
            fail.set(false);
            view.setText(good);
            view.flush();
            assertNotSame(card, find(view, n -> n.getStyleClass().contains("flaky")));
            assertSame(inner, find(view, n -> isText(n, "inside")));
            assertTrue(view.getErrors().stream().noneMatch(e -> e.getCode() == OpenUIErrorCode.RenderError));
        });
    }

    @Test
    void failingCreateWithoutPriorNodeShowsRenderErrorNotice() throws Exception {
        ComponentRegistry registry = StandardComponents.createRegistry();
        registry.register("Card", new FxComponent() {
            public Node create(UINode ui, RenderContext ctx) { throw new IllegalStateException("never renders"); }
            public boolean update(Node existing, UINode ui, RenderContext ctx) { return false; }
        });

        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            view.setText("root = Stack([card])\ncard = Card([TextContent(\"x\")])\n");
            view.flush();
            assertNotNull(find(view, n -> n instanceof Label l && "Render error · Card".equals(l.getText())));
            assertTrue(hasError(view, "never renders"), () -> "diagnostics: " + view.getErrors());
        });
    }

    private static boolean hasError(OpenUIView view, String fragment) {
        for (OpenUIError error : view.getErrors()) {
            if (error.getCode() == OpenUIErrorCode.RenderError && error.getMessage().contains(fragment)) return true;
        }
        return false;
    }

    private static int count(Node node, Predicate<Node> match) {
        int total = match.test(node) ? 1 : 0;
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) total += count(child, match);
        return total;
    }

    private static Node find(Node node, Predicate<Node> match) {
        if (match.test(node)) return node;
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Node found = find(child, match);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** TextContent renders markdown, so it is matched by its accessible text. */
    private static boolean isText(Node n, String text) {
        return n.getStyleClass().contains("openui-text-content") && text.equals(n.getAccessibleText());
    }
}
