package dev.openuifx.components.matrix;

import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.text.Text;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Small assertions on native nodes, shared by the case tables. */
final class Checks {
    private Checks() {}

    /** A tiny opaque PNG as a data URL, decoded synchronously by the image loader. */
    static final String PNG = "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAEUlEQVR4nGMwSJjwH4QZYAwARzQIfaOzYgMAAAAASUVORK5CYII=";

    static void hasClass(Node n, String styleClass) {
        assertTrue(n.getStyleClass().contains(styleClass),
                () -> n.getClass().getSimpleName() + " should have ." + styleClass + " but has " + n.getStyleClass());
    }

    static void lacksClass(Node n, String styleClass) {
        assertFalse(n.getStyleClass().contains(styleClass),
                () -> n.getClass().getSimpleName() + " should not have ." + styleClass + " but has " + n.getStyleClass());
    }

    /** Exactly one class from the family {@code prefix + value} is set, and it is {@code expected}. */
    static void onlyVariant(Node n, String prefix, String expected, List<String> family) {
        for (String v : family) {
            if (v.equals(expected)) hasClass(n, prefix + v);
            else lacksClass(n, prefix + v);
        }
    }

    static Labeled labeled(Node root, String styleClass) {
        Node n = Rig.styledOne(root, styleClass);
        if (n instanceof Labeled l) return l;
        throw new AssertionError("." + styleClass + " is a " + n.getClass().getSimpleName());
    }

    static String labelText(Node root, String styleClass) {
        return labeled(root, styleClass).getText();
    }

    static void textShows(Node root, String expected) {
        String all = Rig.text(root);
        assertTrue(all.contains(expected), () -> "Expected visible text \"" + expected + "\" in:\n" + all);
    }

    static void textHides(Node root, String unexpected) {
        String all = Rig.text(root);
        assertFalse(all.contains(unexpected), () -> "Did not expect visible text \"" + unexpected + "\" in:\n" + all);
    }

    static void shown(Node n, boolean expected) {
        assertEquals(expected, n.isVisible() && n.isManaged(),
                () -> n.getClass().getSimpleName() + " " + n.getStyleClass() + " visible=" + n.isVisible()
                        + " managed=" + n.isManaged());
    }

    static void accessibleText(Node n, String expected) {
        assertEquals(expected, n.getAccessibleText(), () -> "accessible text of " + n);
    }

    static void accessibleContains(Node n, String expected) {
        String text = n.getAccessibleText();
        assertTrue(text != null && text.contains(expected),
                () -> "accessible text \"" + text + "\" should contain \"" + expected + "\"");
    }

    static String upper(String s) { return s.toUpperCase(Locale.ROOT); }

    static int count(Node root, String styleClass) { return Rig.styled(root, styleClass).size(); }

    /** Text runs styled bold by the markdown renderer. */
    static List<String> boldRuns(Node root) {
        return Rig.all(root, Text.class).stream()
                .filter(t -> t.getStyleClass().contains("openui-md-bold")).map(Text::getText).toList();
    }
}
