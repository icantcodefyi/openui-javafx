package dev.openuifx;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import org.junit.jupiter.api.Test;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** The no-argument constructor, for FXML: the standard library with the standard components. */
class DefaultViewTest {
    @Test void rendersTheStandardComponentsWhenTheyAreOnTheClassPath() throws Exception {
        fx(() -> {
            var view = new OpenUIView();
            new Scene(view);
            view.setText("root = Card([Button(\"Save\")])");
            view.flush();
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            assertTrue(hasButton(view, "Save"));
            assertTrue(view.getStylesheets().stream().anyMatch(s -> s.endsWith("openui-fx-components.css")));
        });
    }

    private static boolean hasButton(Node node, String text) {
        if (node instanceof Button b && text.equals(b.getText())) return true;
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) if (hasButton(child, text)) return true;
        return false;
    }
}
