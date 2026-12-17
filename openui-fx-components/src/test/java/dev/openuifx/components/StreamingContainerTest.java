package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import javafx.animation.Animation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

class StreamingContainerTest {
    private static OpenUIView view() {
        return new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    }

    @Test void enumPrefixesOnlyReplaceContainersWhenOrientationChanges() {
        runOnFxAndWait(() -> {
            checkReplacements("b1 = Button(\"Save\")\nroot = Buttons([b1], \"column\")", 1);
            checkReplacements("b1 = Button(\"Save\")\nroot = Buttons([b1], \"row\")", 0);
            checkReplacements("ic = Icon(\"star\")\nroot = IconText(ic, \"neutral\", \"m\", \"Title\", \"Sub\", false, \"horizontal\")", 0);
            checkReplacements("root = ImageText(\"https://example.com/a.png\", \"alt\", \"Title\", \"Sub\", false, \"horizontal\", 40)", 0);
        });
    }

    private static void checkReplacements(String source, int expected) {
        OpenUIView view = view();
        Node previous = null;
        int replacements = 0;
        for (char c : source.toCharArray()) {
            view.push(String.valueOf(c));
            view.flush();
            if (view.getChildren().isEmpty()) continue;
            Node root = view.getChildren().get(0);
            if (previous != null && previous != root) replacements++;
            previous = root;
        }
        assertNotNull(previous);
        assertEquals(expected, replacements, source);
        if (expected == 1) assertInstanceOf(VBox.class, previous);
    }

    @Test void longActionLabelsWrapWithoutEllipsis() {
        runOnFxAndWait(() -> {
            String label = "Confirm the reservation and proceed to payment";
            for (int width : List.of(240, 320, 640)) {
                for (String container : List.of("Stack", "Buttons")) {
                    OpenUIView view = view();
                    new Scene(view, width, 320);
                    view.setText("root = " + container + "([Button(\"" + label + "\")])");
                    view.flush();
                    view.applyCss();
                    view.layout();
                    Button button = (Button) view.lookup(".openui-btn");
                    var text = (javafx.scene.text.Text) button.lookup(".text");
                    assertEquals(label, button.getAccessibleText());
                    assertEquals(label, text.getText(), container + width);
                    assertTrue(button.getWidth() <= width, container + width + " " + button.getBoundsInParent() + " parent " + button.getParent().getLayoutBounds());
                    assertEquals(width < 640, button.getHeight() > button.prefHeight(-1) + 2,
                            container + width + " " + button.getBoundsInParent());
                }
            }
        });
    }

    @Test void narrowButtonsWrapAtPreferredWidthInSourceOrder() {
        runOnFxAndWait(() -> {
            OpenUIView view = view();
            ScrollPane scroll = new ScrollPane(view);
            scroll.setFitToWidth(true);
            new Scene(scroll, 240, 320);
            view.setText("""
                    root = Buttons([Button("Deploy Production"), Button("Rollback Release"), Button("Inspect Telemetry")])
                    """);
            view.flush();
            scroll.applyCss();
            scroll.layout();
            Pane group = (Pane) view.lookup(".openui-buttons");
            var buttons = group.getChildren().stream().map(Button.class::cast).toList();
            assertEquals(List.of("Deploy Production", "Rollback Release", "Inspect Telemetry"),
                    buttons.stream().map(Button::getText).toList());
            for (Button button : buttons) {
                assertTrue(button.isFocusTraversable());
                assertTrue(button.getWidth() >= button.prefWidth(-1) - 1);
                assertTrue(button.getBoundsInParent().getMaxX() <= scroll.getViewportBounds().getWidth());
            }
            assertTrue(buttons.get(2).getLayoutY() > buttons.get(0).getLayoutY());
        });
    }

    @Test void calloutWaitsForFinishAndStopsOnReset() {
        runOnFxAndWait(() -> {
            OpenUIView view = view();
            new Scene(view);
            String prefix = "$show = true\nroot = Stack([c, t])\nc = Callout(\"info\", \"Heads up\", \"Details\", $show)\nt = TextContent(\"still strea";
            view.push(prefix);
            view.flush();
            Animation streaming = timer(view);
            view.reset();
            view.flush();
            assertNull(streaming);

            view.push(prefix);
            view.flush();
            view.push("ming\")");
            view.finish();
            view.flush();
            Animation timer = timer(view);
            assertEquals(Animation.Status.RUNNING, timer.getStatus());
            view.reset();
            view.flush();
            assertEquals(Animation.Status.STOPPED, timer.getStatus());
        });
    }

    private static Animation timer(OpenUIView view) {
        Object state = view.lookup(".openui-callout").getProperties().get("openui.callout.state");
        try {
            var field = state.getClass().getDeclaredField("dismissTimer");
            field.setAccessible(true);
            return (Animation) field.get(state);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
