package dev.openuifx.components.forms;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Only components that provide a field value register in a form, as react-lang registers only the
 * components that call its field hooks. A closed Modal mounts no content, as a Radix dialog does.
 */
class FormFieldRegistrationTest {
    private OpenUIView view;
    private final List<String> messages = new ArrayList<>();
    private final List<Map<String, Object>> forms = new ArrayList<>();

    @BeforeEach void mount() {
        runOnFxAndWait(() -> {
            view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.addAssistantListener((message, context, form) -> {
                messages.add(message);
                forms.add(form);
            });
            new Scene(view, 640, 480);
        });
    }

    private void show(String source) {
        view.setText(source);
        view.flush();
    }

    private Button button(String text) {
        return all(view, Button.class).stream()
                .filter(b -> text.equals(b.getText()) || text.equals(b.getAccessibleText()))
                .findFirst().orElseThrow(() -> new AssertionError("No button " + text));
    }

    private TextField input(int index) {
        return all(view, TextField.class).get(index);
    }

    private void click(String text) {
        button(text).fire();
        view.flush();
    }

    @Test void iconButtonNamedLikeARequiredFieldDoesNotBypassItsRules() {
        runOnFxAndWait(() -> {
            show("""
                    root = Form("f", Buttons([IconButton("email", Icon("mail"), @ToAssistant("Send"))]), [FormControl("Email", Input("email", "Email", "text", {required: true}))])
                    """);
            click("email");
            assertEquals(List.of(), messages, "an empty required field blocks the submit");
            assertTrue(input(0).getStyleClass().contains("openui-input-error"));

            input(0).setText("a@example.com");
            view.flush();
            click("email");
            assertEquals(List.of("Send"), messages);
            assertEquals(Map.of("f", Map.of("email", Map.of("value", "a@example.com", "componentType", "input"))),
                    forms.get(0));
        });
    }

    @Test void skippedFramesKeepTheFieldRegisteredAndIgnoreTheIcon() {
        runOnFxAndWait(() -> {
            show("""
                    $other = 0
                    root = Form("f", Buttons([IconButton("email", Icon("email"), @ToAssistant("Send"))]), [FormControl("Email", Input("email", "Email", "text", {required: true}))])
                    """);
            // A frame that changes nothing the form reads skips the field and replays its registration.
            view.setState(Map.of("$other", 1));
            view.flush();
            click("email");
            assertEquals(List.of(), messages);
        });
    }

    @Test void iconNamedLikeABoundFieldKeepsTheBoundValueInTheSubmit() {
        runOnFxAndWait(() -> {
            show("""
                    $email = "alice@example.com"
                    root = Form("f", Buttons([IconButton("Send", Icon("email"), @ToAssistant("Send"))]), [FormControl("Email", Input("email", "Email", "email", {required: true}, $email))])
                    """);
            assertEquals("alice@example.com", input(0).getText());
            click("Send");
            assertEquals(List.of("Send"), messages);
            assertEquals(Map.of("value", "alice@example.com", "componentType", "input"),
                    ((Map<?, ?>) forms.get(0).get("f")).get("email"));
        });
    }

    @Test void closedModalFieldsDoNotRegisterOrBlockTheSubmit() {
        runOnFxAndWait(() -> {
            show("""
                    root = Form("f", Buttons([Button("Save", @ToAssistant("Saved"))]), [FormControl("Name", Input("name", "Name")), Modal("Hidden", false, [FormControl("Secret", Input("secret", "Secret", "text", {required: true}))])])
                    """);
            assertEquals(1, all(view, TextField.class).size(), "a closed modal mounts no content");
            click("Save");
            assertEquals(List.of("Saved"), messages);
        });
    }

    @Test void boundModalFieldsValidateWhileOpenAndKeepTheirValueWhenClosed() {
        runOnFxAndWait(() -> {
            show("""
                    $open = true
                    root = Form("f", Buttons([Button("Save", @ToAssistant("Saved")), Button("Details", @Set($open, true))]), [FormControl("Name", Input("name", "Name")), Modal("More", $open, [FormControl("Code", Input("code", "Code", "text", {required: true}))])])
                    """);
            assertEquals(2, all(view, TextField.class).size());
            click("Save");
            assertEquals(List.of(), messages, "the open modal's required field blocks the submit");

            input(1).setText("A1");
            view.flush();
            // The close button writes $open = false. The content unmounts and its value stays.
            click("Close dialog");
            assertEquals(Boolean.FALSE, view.getState().get("$open"));
            assertEquals(1, all(view, TextField.class).size());

            click("Details");
            assertEquals(2, all(view, TextField.class).size());
            assertEquals("A1", input(1).getText(), "the field shows its stored value again");
            click("Close dialog");
            click("Save");
            assertEquals(List.of("Saved"), messages);
            assertEquals("A1", ((Map<?, ?>) ((Map<?, ?>) forms.get(0).get("f")).get("code")).get("value"));
        });
    }

    @Test void dismissingALiteralModalUnregistersItsFields() {
        runOnFxAndWait(() -> {
            show("""
                    root = Form("f", Buttons([Button("Save", @ToAssistant("Saved"))]), [FormControl("Name", Input("name", "Name")), Modal("Required", true, [FormControl("Code", Input("code", "Code", "text", {required: true}))])])
                    """);
            click("Save");
            assertEquals(List.of(), messages);
            // No state changes, so the modal asks for the frame that unmounts its content.
            click("Close dialog");
            assertEquals(1, all(view, TextField.class).size());
            click("Save");
            assertEquals(List.of("Saved"), messages);
        });
    }

    private static <T extends Node> List<T> all(Node root, Class<T> type) {
        // A ScrollPane, such as the modal's, shows its content once its skin exists.
        root.applyCss();
        List<T> out = new ArrayList<>();
        collect(root, type, out);
        return out;
    }

    private static <T extends Node> void collect(Node node, Class<T> type, List<T> out) {
        if (type.isInstance(node)) out.add(type.cast(node));
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, type, out);
    }
}
