package dev.openuifx.components.matrix;

import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static dev.openuifx.components.matrix.ComponentPropMatrixTest.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Streams and inspects the canonical example of every component.
 *
 * <p>Streaming: the source arrives one character at a time, with a layout pass after each.
 * No component may throw, the finished view must have no errors, and once a node's type is
 * known the reconciler must keep its JavaFX node. The few components whose prop picks a
 * different JavaFX control (listed in {@link #CONTROL_SWAP}) may swap once, when that prop
 * lands; their children keep their nodes.
 *
 * <p>Accessibility: every visible control a keyboard user can reach must have a name and a
 * role a screen reader can announce, and every chart and image must describe itself.
 */
class GallerySweepTest {

    /** Components whose direction, wrap or layout prop needs another JavaFX container. */
    static final Set<String> CONTROL_SWAP = Set.of("Stack", "Buttons", "IconText", "ImageText");

    @Test
    void everyComponentHasACanonicalExample() {
        Set<String> shown = new LinkedHashSet<>();
        for (Gallery.Example e : Gallery.examples()) {
            for (String name : e.names()) shown.add((e.chat() ? "chat:" : "") + name);
        }
        List<String> missing = new ArrayList<>();
        for (String name : Spec.STANDARD.keySet()) if (!shown.contains(name)) missing.add(name);
        for (String name : Spec.CHAT.keySet()) {
            if (!shown.contains("chat:" + name) && !Spec.STANDARD.containsKey(name)) missing.add("chat:" + name);
        }
        assertEquals(List.of(), missing, "components without an example");
        assertEquals(82, Spec.STANDARD.size());
    }

    @TestFactory
    Stream<DynamicTest> streamsCharByChar() {
        return Gallery.examples().stream().map(e -> DynamicTest.dynamicTest(e.id(), () -> fx(() -> {
            Rig rig = Rig.of(e.chat());
            Map<String, Map<String, Set<Node>>> mounted = new LinkedHashMap<>();
            String src = e.source();
            for (int i = 0; i < src.length(); i++) {
                rig.markCalls();
                rig.view.push(String.valueOf(src.charAt(i)));
                rig.settle();
                if (!rig.failures.isEmpty()) {
                    throw new AssertionError("threw after " + i + " chars:\n" + src.substring(0, i + 1), rig.failures.get(0));
                }
                for (Rig.Call c : rig.calls) {
                    mounted.computeIfAbsent(c.key(), k -> new LinkedHashMap<>())
                            .computeIfAbsent(c.type(), t -> java.util.Collections.newSetFromMap(new IdentityHashMap<>()))
                            .add(c.node());
                }
            }
            rig.view.finish();
            rig.settle();
            assertTrue(rig.failures.isEmpty(), () -> "threw on finish: " + rig.failures);
            assertEquals(List.of(), rig.view.getErrors(), "errors after the full example");
            List<String> unstable = new ArrayList<>();
            mounted.forEach((key, byType) -> byType.forEach((type, nodes) -> {
                int allowed = CONTROL_SWAP.contains(type) ? 2 : 1;
                if (nodes.size() > allowed) unstable.add(type + " [" + key + "] mounted " + nodes.size() + " nodes");
            }));
            assertEquals(List.of(), unstable, "node identity while streaming");
        })));
    }

    @TestFactory
    Stream<DynamicTest> focusableControlsAreNamed() {
        return Gallery.examples().stream().map(e -> DynamicTest.dynamicTest(e.id(), () -> fx(() -> {
            Rig rig = Rig.of(e.chat());
            rig.render(e.source());
            assertEquals(List.of(), rig.view.getErrors());
            List<String> problems = new ArrayList<>();
            int[] reached = {0};
            Rig.walk(rig.view, n -> {
                if (!n.isVisible()) return false;
                if (n.isFocusTraversable() && !n.isDisabled()) {
                    reached[0]++;
                    String name = name(n);
                    AccessibleRole role = n.getAccessibleRole();
                    if (name == null || name.isBlank()) problems.add(describe(n) + " has no accessible name");
                    if (role == null || role == AccessibleRole.NODE || role == AccessibleRole.PARENT) {
                        problems.add(describe(n) + " has no accessible role");
                    }
                }
                return true;
            });
            // Charts and images are not focusable; a screen reader still reads their description.
            rig.mountedTypes().forEach((key, type) -> {
                if (!type.endsWith("Chart") && !type.equals("Image") && !type.equals("ImageBlock")) return;
                if (!described(rig.node(key))) problems.add(type + " [" + key + "] has no description");
            });
            assertEquals(List.of(), problems);
        })));
    }

    /** The node, or the image view inside it, carries a description. */
    static boolean described(Node node) {
        boolean[] found = {false};
        Rig.walk(node, n -> {
            boolean own = n == node || n.getAccessibleRole() == AccessibleRole.IMAGE_VIEW;
            if (own && n.getAccessibleText() != null && !n.getAccessibleText().isBlank()) found[0] = true;
            return !found[0];
        });
        return found[0];
    }

    /** What a screen reader reads for the node: its accessible text, else its own text. */
    static String name(Node n) {
        if (n.getAccessibleText() != null && !n.getAccessibleText().isBlank()) return n.getAccessibleText();
        if (n instanceof Labeled l) return l.getText();
        if (n instanceof TextInputControl t) return t.getPromptText();
        return null;
    }

    private static String describe(Node n) {
        return n.getClass().getSimpleName() + n.getStyleClass();
    }
}
