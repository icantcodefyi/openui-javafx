package dev.openuifx.components.forms;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * react-ui 0.20.6 checks an {@code Input} or {@code TextArea} when it loses focus and clears the
 * message on focus, and checks a choice field when the user commits a value. Submit still checks every field.
 */
class ValidationTimingTest {

    @BeforeAll
    static void toolkit() { FxTestSupport.ensureToolkit(); }

    private static void shown(OpenUIView view, Consumer<Scene> body) {
        Stage stage = new Stage();
        Scene scene = new Scene(new StackPane(view), 640, 640);
        stage.setScene(scene);
        stage.show();
        stage.requestFocus();
        try {
            // Focus changes, and so blur, reach controls only in a window that has focus. A desktop
            // runner whose window stays in the background (macOS CI) cannot exercise them.
            assumeTrue(stage.isFocused(), "blur needs a focused window");
            body.accept(scene);
        } finally {
            stage.close();
        }
    }

    private static OpenUIView view(String program) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setText(program);
        view.flush();
        return view;
    }

    @Test
    void inputShowsItsErrorOnBlurAndHidesItOnFocus() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view("""
                    root = Form("signup", Buttons([Button("Send")]), [email, other])
                    email = FormControl("Email", Input("email", "you@example.com", "email", {email: true}))
                    other = FormControl("Name", Input("name", "Name"))
                    """);
            shown(view, scene -> {
                List<TextField> fields = all(view, TextField.class);
                TextField email = fields.get(0), name = fields.get(1);
                email.requestFocus();
                email.setText("not-an-email");
                view.flush();
                assertFalse(hasText(view, "Please enter a valid email"), "no message while typing");

                name.requestFocus();
                view.flush();
                assertTrue(hasText(view, "Please enter a valid email"), "blur shows the message");
                assertTrue(email.getStyleClass().contains("openui-input-error"));

                email.requestFocus();
                view.flush();
                assertFalse(hasText(view, "Please enter a valid email"), "focus hides the message");

                email.setText("me@example.com");
                name.requestFocus();
                view.flush();
                assertFalse(hasText(view, "Please enter a valid email"), "a valid value stays clean on blur");
            });
        });
    }

    @Test
    void blurringAFieldWithoutRulesOrOutsideAFormShowsNothing() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view("""
                    root = Stack([Input("q", "Search", "email", {email: true}), Input("r", "Other")])
                    """);
            shown(view, scene -> {
                List<TextField> fields = all(view, TextField.class);
                fields.get(0).requestFocus();
                fields.get(0).setText("bad");
                fields.get(1).requestFocus();
                view.flush();
                assertFalse(hasText(view, "Please enter a valid email"), "react-ui validates only inside a Form");
            });
        });
    }

    @Test
    void requiredInputLeftEmptyReportsOnBlur() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view("""
                    root = Form("f", Buttons([Button("Send")]), [FormControl("Title", Input("title", "", "text", {required: true})), FormControl("Body", TextArea("body", "", 3, {minLength: 5}))])
                    """);
            shown(view, scene -> {
                TextField title = all(view, TextField.class).get(0);
                var body = all(view, javafx.scene.control.TextArea.class).get(0);
                title.requestFocus();
                // Tab out of the empty field, the way a person leaves it.
                javafx.event.Event.fireEvent(title, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                        "", "", javafx.scene.input.KeyCode.TAB, false, false, false, false));
                body.requestFocus();
                view.flush();
                assertTrue(hasText(view, "This field is required"));

                body.setText("abc");
                title.requestFocus();
                view.flush();
                assertTrue(hasText(view, "Must be at least 5 characters"), "TextArea validates on blur too");
            });
        });
    }

    @Test
    void focusTheWindowMovesOnItsOwnShowsNoMessage() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view("""
                    root = Form("f", Buttons([Button("Send")]), [FormControl("Name", Input("name", "", "text", {required: true})), FormControl("Email", Input("email", ""))])
                    """);
            shown(view, scene -> {
                List<TextField> fields = all(view, TextField.class);
                // JavaFX focuses fields itself when a scene shows and as streamed controls arrive.
                fields.get(0).requestFocus();
                fields.get(1).requestFocus();
                view.flush();
                assertFalse(hasText(view, "This field is required"), "nobody visited the field");
            });
        });
    }

    @Test
    void choiceFieldsReportWhenAValueIsCommitted() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view("""
                    root = Form("f", Buttons([Button("Send")]), [sel, radio, boxes])
                    sel = FormControl("Plan", Select("plan", [SelectItem("basic", "Basic"), SelectItem("pro", "Pro")], "Pick", {pattern: "^p"}))
                    radio = FormControl("Size", RadioGroup("size", [RadioItem("Small", "", "s"), RadioItem("Large", "", "l")], null, {pattern: "^l"}))
                    boxes = FormControl("Topics", CheckBoxGroup("topics", [CheckBoxItem("News", "", "news", true)], {required: true}))
                    """);
            shown(view, scene -> {
                @SuppressWarnings("unchecked")
                ComboBox<Object> select = all(view, ComboBox.class).get(0);
                select.getSelectionModel().select(0);
                view.flush();
                assertEquals(1, errorCount(view), "a committed Select value is checked at once");

                select.getSelectionModel().select(1);
                view.flush();
                assertEquals(0, errorCount(view), "a valid choice clears it");

                all(view, RadioButton.class).get(0).setSelected(true);
                view.flush();
                assertEquals(1, errorCount(view), "a RadioGroup choice is checked at once");

                all(view, RadioButton.class).get(1).setSelected(true);
                view.flush();
                assertEquals(0, errorCount(view));

                // A CheckBoxGroup is checked on each change.
                all(view, CheckBox.class).get(0).setSelected(false);
                view.flush();
                assertEquals(List.of("At least one option is required"), errors(view));
            });
        });
    }

    @Test
    void sliderReportsWhenTheDragEnds() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view("""
                    root = Form("f", Buttons([Button("Send")]), [FormControl("Budget", Slider("budget", "continuous", 0, 100, 1, [20], "", {max: 50}))])
                    """);
            shown(view, scene -> {
                Slider slider = all(view, Slider.class).get(0);
                slider.setValueChanging(true);
                slider.setValue(80);
                view.flush();
                assertEquals(0, errorCount(view), "no message while dragging");
                slider.setValueChanging(false);
                view.flush();
                assertEquals(1, errorCount(view), "release commits and checks the value");
            });
        });
    }

    private static List<String> errors(Parent root) {
        return root.lookupAll(".openui-form-error").stream()
                .filter(n -> n instanceof Label l && l.isVisible() && !l.getText().isBlank())
                .map(n -> ((Label) n).getText()).toList();
    }

    private static int errorCount(Parent root) {
        return errors(root).size();
    }

    private static boolean hasText(Parent root, String text) {
        return all(root, Label.class).stream().anyMatch(l -> l.isVisible() && l.getText() != null && l.getText().contains(text));
    }

    private static <T extends Node> List<T> all(Node root, Class<T> type) {
        List<T> out = new ArrayList<>();
        collect(root, type, out);
        return out;
    }

    private static <T extends Node> void collect(Node node, Class<T> type, List<T> out) {
        if (type.isInstance(node)) out.add(type.cast(node));
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, type, out);
    }
}
