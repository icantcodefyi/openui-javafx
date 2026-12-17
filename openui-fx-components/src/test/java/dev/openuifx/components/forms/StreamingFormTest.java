package dev.openuifx.components.forms;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

class StreamingFormTest {
    private Stage stage;
    private OpenUIView view;
    private Node control;
    private String selector;

    private void show(String source, String selector) {
        this.selector = selector;
        runOnFxAndWait(() -> {
            view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.push(source);
            view.flush();
            stage = new Stage();
            stage.setScene(new Scene(view, 640, 480));
            stage.show();
            stage.requestFocus();
            assertTrue(view.isStreaming());
            control = view.lookup(selector);
            assertNotNull(control);
            assertFalse(control.isDisabled());
            control.requestFocus();
        });
    }

    @AfterEach void close() {
        runOnFxAndWait(() -> { if (stage != null) stage.close(); });
    }

    private void assertFocus() {
        assertSame(control, view.lookup(selector));
        assertSame(control, stage.getScene().getFocusOwner());
        // Native window managers can leave a shown test stage in the background.
        assertEquals(stage.isFocused(), control.isFocused());
    }

    private void press(KeyCode key, boolean shift) {
        Node focus = stage.getScene().getFocusOwner();
        assertNotNull(focus);
        focus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", key.getName(), key, shift, false, false, false));
        focus.fireEvent(new KeyEvent(KeyEvent.KEY_RELEASED, "", key.getName(), key, shift, false, false, false));
    }

    private void type(String text) {
        assertFocus();
        for (char c : text.toCharArray()) {
            control.fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED,
                    false, false, false, false));
        }
    }

    private void finish(String suffix) {
        view.push(suffix);
        view.finish();
        view.flush();
        view.applyCss();
        view.layout();
        assertFalse(view.isStreaming());
        assertFocus();
    }

    static Stream<Arguments> textFields() {
        return Stream.of(
                Arguments.of("Input(\"city\",\"Name\",\"text\"", ".openui-input", "Ada"),
                Arguments.of("Input(\"city\",\"Name\",\"number\"", ".openui-input", "123"),
                Arguments.of("TextArea(\"city\",\"Name\",3", ".openui-textarea", "Ada"));
    }

    @ParameterizedTest @MethodSource("textFields")
    void typedSelectionSurvivesLateBinding(String prefix, String selector, String edit) {
        show("$city = \"Paris\"\nroot = Stack([" + prefix, selector);
        runOnFxAndWait(() -> {
            var input = (TextInputControl) control;
            type(edit);
            press(KeyCode.LEFT, true);
            assertEquals(edit, input.getText());
            assertEquals(edit.substring(2), input.getSelectedText());
            assertEquals(edit, fieldValue("city"));
            finish(",null,$city)])");
            assertEquals(edit, view.getState().get("$city"));
            assertEquals(edit, input.getText());
            assertEquals(2, input.getCaretPosition());
            assertEquals(3, input.getAnchor());
        });
    }

    @Test void clearedTextTransfersOnceWhenBindingStreamsInPieces() {
        show("""
                $city = "Paris"
                root = Stack([Button("Set", @Set($city, "Rome")), Input("city","Name","text"
                """.stripTrailing(), ".openui-input");
        runOnFxAndWait(() -> {
            Node button = view.lookup(".openui-btn");
            assertTrue(button.isDisabled());
            type("A");
            press(KeyCode.BACK_SPACE, false);
            assertEquals("", fieldValue("city"));
            for (char c : ",null,$city)".toCharArray()) {
                view.push(String.valueOf(c));
                view.flush();
                assertFocus();
            }
            assertFalse(view.getState().containsKey("$c"));
            assertEquals("", view.getState().get("$city"));
            finish("])");
            assertEquals("", view.getState().get("$city"));
            assertFalse(button.isDisabled());
            button.requestFocus();
            press(KeyCode.SPACE, false);
            view.flush();
            assertEquals("Rome", view.getState().get("$city"));
            assertEquals("Rome", ((TextInputControl) control).getText());
        });
    }

    @Test void selectTransfersKeyboardSelectionToLateBinding() {
        show("""
                $city = "Paris"
                root = Stack([Select("city",[SelectItem("Rome","Rome"),SelectItem("Paris","Paris")]
                """.stripTrailing(), ".openui-select");
        runOnFxAndWait(() -> {
            press(KeyCode.DOWN, false);
            assertEquals("Rome", fieldValue("city"));
            finish(",null,null,$city)])");
            assertEquals("Rome", view.getState().get("$city"));
            assertEquals(0, ((ComboBox<?>) control).getSelectionModel().getSelectedIndex());
        });
    }

    @Test void sliderTransfersKeyboardAdjustmentToLateBinding() {
        show("$size = [40]\nroot = Stack([Slider(\"size\",\"continuous\",0,100,1,[10]", ".slider");
        runOnFxAndWait(() -> {
            press(KeyCode.RIGHT, false);
            assertEquals(List.of(11.0), fieldValue("size"));
            finish(",null,null,$size)])");
            assertEquals(List.of(11.0), view.getState().get("$size"));
            assertEquals(11, ((Slider) control).getValue());
        });
    }

    @Test void datePickerTransfersCommittedDateToLateBinding() {
        show("$day = \"2026-01-01\"\nroot = Stack([DatePicker(\"day\",\"single\"", ".openui-datepicker");
        runOnFxAndWait(() -> {
            DatePicker picker = (DatePicker) control;
            LocalDate date = LocalDate.of(2026, 3, 12);
            type(picker.getConverter().toString(date));
            press(KeyCode.ENTER, false);
            assertEquals(date.toString(), fieldValue("day"));
            finish(",null,$day)])");
            assertEquals(date.toString(), view.getState().get("$day"));
            assertEquals(date, picker.getValue());
        });
    }

    private Object fieldValue(String name) {
        return assertInstanceOf(Map.class, view.getState().get(name)).get("value");
    }

    @Test void boundRadioUpdatesImmediatelyWhileExplicitlyDisabledChoicesStayDisabled() {
        show("""
                $mode = "off"
                root = Stack([
                  RadioGroup("mode",[RadioItem("On","","on"),RadioItem("Off","","off")],null,null,$mode),
                  Chips("sky","multiple",[ChipItem("fog","Fog",null,true)]),
                  OptionCards("plan","single",[OptionCard("pro","Pro",null,null,true)]),tail])
                """, ".radio-button");
        runOnFxAndWait(() -> {
            assertTrue(view.lookup(".openui-chip").isDisabled());
            assertTrue(view.lookup(".openui-option-card").isDisabled());
            assertEquals("off", view.getState().get("$mode"));
            press(KeyCode.SPACE, false);
            assertEquals("on", view.getState().get("$mode"));
            finish("\ntail = TextContent(\"Done\")");
            assertEquals("on", view.getState().get("$mode"));
            assertTrue(view.lookup(".openui-chip").isDisabled());
            assertTrue(view.lookup(".openui-option-card").isDisabled());
        });
    }

    static Stream<Arguments> selections() {
        return Stream.of(
                Arguments.of("CheckBoxGroup(\"log\",[CheckBoxItem(\"Sync\",\"When online\",\"sync\",false)])",
                        ".check-box", "log", Map.of("sync", true)),
                Arguments.of("RadioGroup(\"log\",[RadioItem(\"Sync\",\"When online\",\"sync\")])",
                        ".radio-button", "log", "sync"),
                Arguments.of("SwitchGroup(\"log\",[SwitchItem(\"Sync\",\"When online\",\"sync\",false)])",
                        ".openui-switch-track", "log", Map.of("sync", true)),
                Arguments.of("Chips(\"sky\",\"multiple\",[ChipItem(\"fog\",\"Fog\")])",
                        ".openui-chip", "sky", List.of("fog")),
                Arguments.of("OptionCards(\"sky\",\"single\",[OptionCard(\"fog\",\"Fog\")])",
                        ".openui-option-card", "sky", "fog"));
    }

    @ParameterizedTest @MethodSource("selections")
    void spaceSelectsDuringStreaming(String source, String selector, String field, Object value) {
        show("root = Stack([" + source + ",tail])", selector);
        runOnFxAndWait(() -> {
            assertEquals(false, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            press(KeyCode.SPACE, false);
            assertEquals(value, fieldValue(field));
            assertEquals(true, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            view.flush();
            assertFocus();
            finish("\ntail = TextContent(\"Done\")");
            assertEquals(value, fieldValue(field));
            assertEquals(true, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
        });
    }
}
