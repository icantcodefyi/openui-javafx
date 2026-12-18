package dev.openuifx.components.forms;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ViewportVBox;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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

    private OpenUIView batch(String source) {
        var batch = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        batch.setText(source);
        batch.flush();
        return batch;
    }

    static Stream<Arguments> defaults() {
        return Stream.of(
                Arguments.of("CheckBoxGroup(\"prefs\",[CheckBoxItem(\"Email\",\"Alerts\",\"email\"", ",true)])", ".check-box"),
                Arguments.of("SwitchGroup(\"prefs\",[SwitchItem(\"Email\",\"Alerts\",\"email\"", ",true)])", ".openui-switch-track"),
                Arguments.of("Chips(\"prefs\",\"multiple\",[ChipItem(\"java\",\"Java\")]", ",null,[\"java\"])", ".openui-chip"),
                Arguments.of("OptionCards(\"prefs\",\"single\",[OptionCard(\"java\",\"Java\")]", ",null,\"java\")", ".openui-option-card"));
    }

    @ParameterizedTest @MethodSource("defaults")
    void streamedDefaultsMatchBatch(String start, String end, String selector) {
        String prefix = "root = Stack([" + start;
        String suffix = end + "])";
        show(prefix, selector);
        runOnFxAndWait(() -> {
            assertEquals(false, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            for (char c : end.toCharArray()) {
                view.push(String.valueOf(c));
                view.flush();
            }
            finish("])");
            var expected = batch(prefix + suffix);
            assertEquals(true, expected.lookup(selector).queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            assertEquals(true, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            assertEquals(expected.getState(), view.getState());
        });
    }

    @ParameterizedTest @MethodSource("defaults")
    void clearingSelectionOverridesLateDefault(String start, String end, String selector) {
        show("root = Stack([" + start, selector);
        runOnFxAndWait(() -> {
            press(KeyCode.SPACE, false);
            press(KeyCode.SPACE, false);
            finish(end + "])");
            assertEquals(false, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
        });
    }

    @Test void streamingSwitchAcceptsClicksWhileButtonWaitsForFinish() {
        show("""
                root = Stack([Button("Submit"), SwitchGroup("prefs",[SwitchItem("Email","","email"),
                  SwitchItem("SMS","","sms"
                """.stripTrailing(), ".openui-switch-track");
        runOnFxAndWait(() -> {
            Node button = view.lookup(".openui-btn");
            assertTrue(button.isDisabled());
            control.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, false, false, true, null));
            assertEquals(Map.of("email", true, "sms", false), fieldValue("prefs"));
            finish(",true)])])");
            assertFalse(button.isDisabled());
            assertEquals(Map.of("email", true, "sms", true), fieldValue("prefs"));
        });
    }

    @Test void emptyTypeToEmailPreservesTypingAndFocus() {
        show("root = Input(\"email\", \"you@x.com\", \"", ".openui-input");
        runOnFxAndWait(() -> {
            assertFalse(control instanceof PasswordField);
            type("alice@");
            view.push("email\")");
            view.flush();
            assertFocus();
            finish("");
            var field = (TextInputControl) control;
            assertEquals("alice@", field.getText());
            assertEquals(6, field.getCaretPosition());
        });
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void replacingFocusedInputPreservesSelectionAcrossPulses(boolean mask) throws InterruptedException {
        show("root = Stack([Input(\"other\"), Input(\"x\",\"Name\",\"" + (mask ? "" : "pa"), ".openui-input");
        runOnFxAndWait(() -> {
            control = view.lookupAll(selector).stream().filter(n -> n != control).findFirst().orElseThrow();
            control.requestFocus();
            var old = (TextInputControl) control;
            assertEquals(!mask, old instanceof PasswordField);
            old.replaceSelection("Ada");
            old.selectRange(3, 1);
            for (char c : ((mask ? "password" : "th") + "\")])").toCharArray()) {
                view.push(String.valueOf(c));
                view.flush();
            }
            view.applyCss();
            view.layout();
            assertNull(old.getScene());
            control = view.lookupAll(selector).stream()
                    .filter(n -> "Name".equals(((TextInputControl) n).getPromptText())).findFirst().orElseThrow();
        });
        Thread.sleep(180);
        runOnFxAndWait(() -> {
            var field = (TextInputControl) control;
            assertSame(field, stage.getScene().getFocusOwner());
            assertEquals(mask, field instanceof PasswordField);
            assertEquals("Ada", field.getText());
            assertEquals(3, field.getAnchor());
            assertEquals(1, field.getCaretPosition());
        });
    }

    @Test void passwordTypeArrivingInOneChunkKeepsCaretAndFocus() {
        show("root = Stack([Input(\"secret\", \"Enter secret\", \"p", ".openui-input");
        runOnFxAndWait(() -> {
            type("myPass");
            assertTrue(control.lookupAll(".text").stream().anyMatch(n ->
                    n instanceof javafx.scene.text.Text text && "••••••".equals(text.getText())));
            assertNull(control.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            view.push("assword\")])");
            view.finish();
            view.flush();
            view.applyCss();
            view.layout();
            control = assertInstanceOf(PasswordField.class, view.lookup(selector));
            assertFocus();
            var password = (PasswordField) control;
            assertEquals("myPass", password.getText());
            assertEquals(6, password.getCaretPosition());
        });
    }

    @Test void ambiguousPhonePrefixMasksUntilResolvedWithoutReplacingField() {
        show("root = Stack([Input(\"tel\", \"Phone\", \"p", ".openui-input");
        runOnFxAndWait(() -> {
            assertFalse(control instanceof PasswordField);
            type("123");
            var field = (TextInputControl) control;
            field.selectRange(1, 3);
            assertTrue(field.lookupAll(".text").stream().anyMatch(n ->
                    n instanceof javafx.scene.text.Text text && "•••".equals(text.getText())));
            finish("hone\")])");
            assertEquals("23", field.getSelectedText());
            assertTrue(field.lookupAll(".text").stream().anyMatch(n ->
                    n instanceof javafx.scene.text.Text text && "123".equals(text.getText())));
        });
    }

    @Test void passwordPrefixMasksTypingAndPreservesSelection() {
        String prefix = "root = Stack([Input(\"pw\",\"Enter\",\"pass";
        String suffix = "word\")])";
        show(prefix, ".openui-input");
        runOnFxAndWait(() -> {
            var password = assertInstanceOf(PasswordField.class, control);
            type("secret");
            password.selectRange(5, 2);
            finish(suffix);
            assertInstanceOf(PasswordField.class, batch(prefix + suffix).lookup(selector));
            assertEquals("secret", password.getText());
            assertEquals(5, password.getAnchor());
            assertEquals(2, password.getCaretPosition());
        });
    }

    @Test void unfinishedPasswordStaysMasked() {
        show("root = Input(\"pin\", \"Password\", \"pass", ".openui-input");
        runOnFxAndWait(() -> {
            assertInstanceOf(PasswordField.class, control);
            type("secret");
            view.flush();
            view.finish();
            view.flush();
            assertFocus();
            assertEquals("secret", assertInstanceOf(PasswordField.class, control).getText());
            assertNull(control.queryAccessibleAttribute(AccessibleAttribute.TEXT));
        });
    }

    private static final String CITY = "root = Form(\"f\", Buttons([]), [Input(\"city\", \"City\", \"text\"";
    private static final String BINDING = ", null, $ci";
    private static final String REST = "ty)])\n$city = \"Paris\"";

    @Test void editingBindingPrefixKeepsSelectionAndWritesOnlyFinalTarget() {
        show(CITY + BINDING, ".openui-input");
        runOnFxAndWait(() -> {
            type("London");
            var field = (TextInputControl) control;
            field.selectRange(1, 4);
            view.flush();
            assertFalse(view.getState().containsKey("$ci"));
            view.push(REST);
            view.flush();
            finish("");
            assertEquals(Map.of("$city", "London"), view.getState());
            assertEquals("London", field.getText());
            assertEquals("ond", field.getSelectedText());
        });
    }

    @Test void hostSnapshotSupersedesPendingEdit() {
        show(CITY, ".openui-input");
        runOnFxAndWait(() -> {
            type("London");
            view.flush();
            view.push(BINDING);
            view.flush();
            var snapshot = Map.of("$city", "Tokyo", "f", Map.of());
            view.setState(snapshot);
            view.flush();
            assertEquals("Tokyo", ((TextInputControl) control).getText());
            view.push(REST);
            view.flush();
            finish("");
            assertEquals(snapshot, view.getState());
            assertEquals("Tokyo", ((TextInputControl) control).getText());
        });
    }

    @Test void editAfterQueuedSnapshotWinsEvenBeforeFlush() {
        show(CITY + BINDING, ".openui-input");
        runOnFxAndWait(() -> {
            view.setState(Map.of("$city", "Tokyo"));
            type("London");
            view.flush();
            finish(REST);
            assertEquals(Map.of("$city", "London"), view.getState());
        });
    }

    @Test void declaredPrefixIsNotACompletedBinding() {
        show("$ci = \"untouched\"\n" + CITY + BINDING, ".openui-input");
        runOnFxAndWait(() -> {
            ((TextInputControl) control).selectAll();
            type("London");
            view.flush();
            assertEquals("untouched", view.getState().get("$ci"));
            finish(REST);
            assertEquals(Map.of("$city", "London", "$ci", "untouched"), view.getState());
        });
    }

    /** Whether any text node in the field draws {@code text} in plain. */
    private static boolean shows(Node field, String text) {
        field.applyCss();
        return field.lookupAll(".text").stream().anyMatch(n ->
                n instanceof javafx.scene.text.Text drawn && drawn.getText().contains(text));
    }

    @Test void typingBeforeTheTypeArgumentIsMaskedUntilTheTypeIsKnown() {
        show("root = Form(\"f\", Buttons([]), [Input(\"ci", ".openui-input");
        runOnFxAndWait(() -> {
            // Until the type argument starts, the field may still become a password field. It takes
            // typing at once, and masks it from the first keystroke.
            var field = (TextInputControl) control;
            assertTrue(field.isEditable());
            assertNull(field.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            type("Lo");
            assertEquals("Lo", field.getText());
            assertFalse(shows(field, "Lo"));
            assertNull(field.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            view.push("ty\", \"City\"");
            view.flush();
            assertFalse(shows(field, "Lo"));
            // "t" cannot become "password": the text shows.
            view.push(", \"t");
            view.flush();
            assertFocus();
            assertEquals("Lo", field.getText());
            assertTrue(shows(field, "Lo"));
            assertNotNull(control.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            type("ndon");
            view.push("ext\")])");
            view.flush();
            finish("");
            assertEquals("London", ((TextInputControl) control).getText());
            assertEquals(Map.of("f", Map.of("city", Map.of("value", "London"))),
                    view.getState());
        });
    }

    @Test void textTypedBeforeAPasswordTypeNeverShows() {
        show("root = Form(\"f\", Buttons([]), [Input(\"secret\", \"Secret\"", ".openui-input");
        runOnFxAndWait(() -> {
            var field = (TextInputControl) control;
            type("hunter2");
            assertEquals("hunter2", field.getText());
            assertFalse(shows(field, "hunter2"));
            for (String chunk : List.of(", \"", "p", "a", "ssword\"", ")])")) {
                view.push(chunk);
                view.flush();
                var now = (TextInputControl) view.lookup(selector);
                assertEquals("hunter2", now.getText(), chunk);
                assertFalse(shows(now, "hunter2"), chunk);
                assertNull(now.queryAccessibleAttribute(AccessibleAttribute.TEXT), chunk);
            }
            control = assertInstanceOf(PasswordField.class, view.lookup(selector));
            assertFocus();
            finish("");
            var password = assertInstanceOf(PasswordField.class, view.lookup(selector));
            assertEquals("hunter2", password.getText());
            assertEquals(Map.of("f", Map.of("secret", Map.of("value", "hunter2"))), view.getState());
        });
    }

    static Stream<Arguments> editableFields() {
        return Stream.of(
                Arguments.of("Input(\"city\",\"City\",\"text\",null,", ".openui-input", "London"),
                Arguments.of("TextArea(\"city\",\"City\",3,null,", ".openui-textarea", "London"),
                Arguments.of("Select(\"city\",[SelectItem(\"London\",\"City\")],null,null,", ".openui-select", "London"),
                Arguments.of("Slider(\"city\",\"continuous\",0,9,1,[1],null,null,", ".slider", List.of(7.0)),
                Arguments.of("CheckBoxGroup(\"city\",[CheckBoxItem(\"City\",\"\",\"London\")],null,", ".check-box", Map.of("London", true)),
                Arguments.of("RadioGroup(\"city\",[RadioItem(\"City\",\"\",\"London\")],null,null,", ".radio-button", "London"),
                Arguments.of("DatePicker(\"city\",\"single\",null,", ".openui-datepicker", "2026-03-12"));
    }

    @ParameterizedTest @MethodSource("editableFields")
    void editAtEveryVisiblePrefix(String field, String selector, Object expected) {
        String start = "root = Form(\"f\", Buttons([]), [";
        String source = start + field + "$city)])";
        runOnFxAndWait(() -> {
            view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            stage = new Stage();
            stage.setScene(new Scene(view, 640, 480));
            stage.show();
            int edits = 0;
            for (int end = start.length(); end <= source.length(); end++) {
                view.reset();
                String prefix = source.substring(0, end);
                view.push(prefix);
                view.flush();
                Node node = view.lookup(selector);
                if (node == null) continue;
                if (node instanceof TextInputControl text) text.replaceSelection("London");
                else if (node instanceof ComboBox<?> combo) {
                    if (combo.getItems().isEmpty()) continue;
                    combo.getSelectionModel().selectFirst();
                } else if (node instanceof Slider slider) slider.setValue(7);
                else if (node instanceof DatePicker date) date.setValue(LocalDate.parse("2026-03-12"));
                else ((javafx.scene.control.ButtonBase) node).fire();
                edits++;
                view.flush();
                view.push(source.substring(end));
                view.flush();
                view.finish();
                view.flush();
                assertEquals(Map.of("$city", expected), view.getState(), prefix);
            }
            assertTrue(edits > 0);
        });
    }

    static Stream<Arguments> boundFields() {
        return Stream.of(
                Arguments.of("Input(\"day\",\"Day\",\"text\",null,$day)", ".openui-input"),
                Arguments.of("TextArea(\"day\",\"Day\",3,null,$day)", ".openui-textarea"),
                Arguments.of("DatePicker(\"day\",\"single\",null,$day)", ".openui-datepicker"));
    }

    @ParameterizedTest @MethodSource("boundFields")
    void focusedFieldAcceptsSetAndReset(String source, String selector) {
        String prefix = """
                $day = "2026-01-01"
                root = Stack([Button("Set", @Set($day,"2026-04-03")), Button("Reset", @Reset($day)),
                """ + source;
        show(prefix, selector);
        runOnFxAndWait(() -> {
            finish("])");
            var buttons = view.lookupAll(".openui-btn").stream().map(Button.class::cast).toList();
            for (var button : buttons) {
                button.fire();
                view.flush();
                assertFocus();
                String expected = button.getText().equals("Set") ? "2026-04-03" : "2026-01-01";
                assertEquals(expected, view.getState().get("$day"));
                if (control instanceof DatePicker picker) assertEquals(LocalDate.parse(expected), picker.getValue());
                else assertEquals(expected, ((TextInputControl) control).getText());
            }
            assertEquals(2, buttons.size());
            assertEquals(batch(prefix + "])").getState(), view.getState());
        });
    }

    @Test void longFormCullsFieldsAndTraversesInBothDirections() {
        runOnFxAndWait(() -> {
            view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var pane = new ScrollPane(view);
            pane.setFitToWidth(true);
            stage = new Stage();
            stage.setScene(new Scene(pane, 520, 260));
            stage.show();
            String fields = IntStream.range(0, 200)
                    .mapToObj(i -> "FormControl(\"Field " + i + "\",Input(\"field" + i + "\",\"Name\",\"text\"))")
                    .collect(Collectors.joining(","));
            String prefix = "root = Form(\"profile\",Buttons([]),[";
            view.push(prefix);
            view.flush();
            view.push(fields + "])");
            view.finish();
            view.flush();
            pane.applyCss();
            pane.layout();
            stage.getScene().snapshot(null);
        });
        runOnFxAndWait(() -> {
            var pane = (ScrollPane) stage.getScene().getRoot();
            pane.layout();
            var box = assertInstanceOf(ViewportVBox.class, view.lookup(".openui-form").getProperties().get("openui.form.fields"));
            assertEquals(200, box.getLogicalChildren().size());
            assertTrue(box.getChildren().size() < 30, "Attached fields: " + box.getChildren().size());
            var inputs = box.getLogicalChildren().stream().map(n -> n.lookup(".openui-input")).toList();
            inputs.get(0).requestFocus();
            for (int i = 1; i < inputs.size(); i++) {
                press(KeyCode.TAB, false);
                assertSame(inputs.get(i), stage.getScene().getFocusOwner());
            }
            assertTrue(pane.getVvalue() > 0.9);
            press(KeyCode.TAB, true);
            assertSame(inputs.get(198), stage.getScene().getFocusOwner());
        });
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
            assertEquals(Map.of("$city", edit), view.getState());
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

    private void restore(String program) {
        var saved = view.getState();
        view.reset();
        view.setState(saved);
        view.setText(program);
        view.flush();
        view.applyCss();
        view.layout();
        assertEquals(saved, view.getState());
    }

    @Test void editableTableRestoresEditedCell() {
        String program = """
                root = Form("inv", Buttons([Button("Save")]), [tbl])
                tbl = EditableTable("items", [{type: "text", key: "item", header: "Item"}], [{id: "r1", values: ["Widget"]}])
                """;
        show(program, ".openui-input");
        runOnFxAndWait(() -> {
            finish("");
            ((TextInputControl) control).setText("Edited Gadget");
            restore(program);
            assertEquals("Edited Gadget", ((TextInputControl) view.lookup(selector)).getText());
        });
    }

    @Test void editableTableKeepsEditorAsRowIdStreams() {
        show("root = EditableTable(\"items\", [{type: \"text\", key: \"item\", header: \"Item\"}], [{id: \"r", ".openui-input");
        runOnFxAndWait(() -> {
            type("UserTyping");
            finish("1\", values: [\"Widget\"]}])");
            assertEquals("UserTyping", ((TextInputControl) control).getText());
            assertEquals(List.of(Map.of("id", "r1", "values", List.of("UserTyping"))), fieldValue("items"));
        });
    }

    @Test void editableTableKeepsEditorAsColumnKeyStreams() {
        show("root = EditableTable(\"items\", [col], [{id: \"r1\", values: [\"Widget\"]}])\n"
                + "col = {type: \"text\", header: \"Item\", key: \"ite", ".openui-input");
        runOnFxAndWait(() -> {
            ((TextInputControl) control).setText("UserTyping");
            finish("m\"}");
            assertEquals("UserTyping", ((TextInputControl) control).getText());
        });
    }

    @Test void editableTableDefersUrlErrorsUntilFinish() {
        show("root = EditableTable(\"items\", [{type: \"url\", key: \"item\", header: \"Item\"}], [{id: \"r1\", values: [\"htt",
                ".openui-input-url");
        runOnFxAndWait(() -> {
            assertFalse(control.getStyleClass().contains("openui-input-error"));
            finish("\"]}])");
            assertTrue(control.getStyleClass().contains("openui-input-error"));
        });
    }

    @ParameterizedTest @ValueSource(strings = {"Tabs", "Accordion"})
    void hiddenFormRetainsErrorsUntilRemoved(String container) {
        String program = """
                root = Tabs([t1, t2])
                t1 = TabItem("form", "Form", [f])
                t2 = TabItem("info", "Info", [TextContent("Tab 2")])
                f = Form("myform", Buttons([Button("Submit")]), [FormControl("Email", Input("email", "a@b.com", "email", {required: true}))])
                """.replace("Tabs", container).replace("TabItem", container.equals("Tabs") ? "TabItem" : "AccordionItem");
        show(program, ".openui-input");
        runOnFxAndWait(() -> {
            finish("");
            ((Button) view.lookup(".openui-btn")).fire();
            view.flush();
            assertNotNull(view.lookup(".openui-input-error"));
            String trigger = container.equals("Tabs") ? ".openui-tab-trigger" : ".openui-accordion-trigger";
            var triggers = view.lookupAll(trigger).stream().toList();
            triggers.get(1).executeAccessibleAction(AccessibleAction.FIRE);
            assertNull(view.lookup(".openui-input"));
            view.setState(Map.of("tick", true));
            view.flush();
            triggers.get(0).executeAccessibleAction(AccessibleAction.FIRE);
            assertNotNull(view.lookup(".openui-input-error"));
            view.setText(program.replace("[f]", "[]"));
            view.flush();
            view.setText(program);
            view.flush();
            assertNotNull(view.lookup(".openui-input"));
            assertNull(view.lookup(".openui-input-error"));
        });
    }

    static Stream<Arguments> choices() {
        return Stream.of(Arguments.of("Chips", "ChipItem", ".openui-chip"),
                Arguments.of("OptionCards", "OptionCard", ".openui-option-card"));
    }

    @ParameterizedTest @MethodSource("choices")
    void restoredNullOverridesDefault(String group, String item, String selector) {
        String program = "root = Form(\"f\", Buttons([Button(\"Save\")]), [" + group + "(\"plan\",\"single\",["
                + item + "(\"free\",\"Free\")," + item + "(\"pro\",\"Pro\")],null,\"pro\")])";
        show(program, selector);
        runOnFxAndWait(() -> {
            finish("");
            Node pro = view.lookupAll(selector).stream().toList().get(1);
            assertEquals(true, pro.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            pro.requestFocus();
            press(KeyCode.SPACE, false);
            assertEquals(false, pro.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            restore(program);
            for (Node choice : view.lookupAll(selector))
                assertEquals(false, choice.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
        });
    }

    @ParameterizedTest @MethodSource("choices")
    void resolvingEarlierChoicePreservesFocus(String group, String item, String selector) {
        show("root = " + group + "(\"tags\",\"multiple\",[c1, c2])\nc2 = " + item + "(\"fast\",\"Fast\")\n", selector);
        runOnFxAndWait(() -> {
            view.push("c1 = " + item + "(\"cheap\",\"Cheap\")\n");
            view.flush();
            assertSame(control, stage.getScene().getFocusOwner());
            assertEquals("Fast", control.getAccessibleText());
            press(KeyCode.SPACE, false);
            assertEquals(List.of("fast"), fieldValue("tags"));
        });
    }

    static Stream<Arguments> toggles() {
        return Stream.of(Arguments.of("Radio", ".radio-button"), Arguments.of("CheckBox", ".check-box"),
                Arguments.of("Switch", ".openui-switch-track"));
    }

    @ParameterizedTest @MethodSource("toggles")
    void streamedToggleKeyPreservesFocus(String kind, String selector) {
        show("root = " + kind + "Group(\"cabin\", [" + kind + "Item(\"Business\", \"Flat\", \"bus", selector);
        runOnFxAndWait(() -> {
            finish("iness\")])");
            press(KeyCode.SPACE, false);
            assertEquals(kind.equals("Radio") ? "business" : Map.of("business", true), fieldValue("cabin"));
        });
    }

    @Test void streamedRangeCarriesSingleDateIntoFrom() {
        show("root = DatePicker(\"d\", \"ran", ".openui-datepicker");
        runOnFxAndWait(() -> {
            LocalDate day = LocalDate.of(2026, 6, 1);
            ((DatePicker) control).setValue(day);
            view.push("ge\")");
            view.flush();
            assertEquals(day, ((DatePicker) view.lookup(selector)).getValue());
            var range = assertInstanceOf(Map.class, fieldValue("d"));
            assertEquals(day.toString(), range.get("from"));
            assertTrue(range.containsKey("to"));
            assertNull(range.get("to"));
        });
    }

    @Test void streamedVariantsOnlyRetainKnownClasses() {
        runOnFxAndWait(() -> {
            view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            String source = """
                    root = Stack([Button("Save", null, "primary", "normal", "large"), Tag("OK", null, "md", "success")])""";
            for (char c : source.toCharArray()) {
                view.push(String.valueOf(c));
                view.flush();
            }
            view.finish();
            view.flush();
            for (String selector : List.of(".openui-btn", ".openui-tag")) {
                var expected = batch(source).lookup(selector).getStyleClass();
                assertEquals(expected, view.lookup(selector).getStyleClass());
            }
        });
    }

    @Test void streamedRadioDefaultCompletes() {
        show("""
                root = Form("f", Buttons([]), [RadioGroup("cabin", [RadioItem("Eco", "", "eco"), RadioItem("Biz", "", "business")], "busi""",
                ".radio-button");
        runOnFxAndWait(() -> {
            finish("ness\")])");
            var radios = view.lookupAll(selector).stream().map(RadioButton.class::cast).toList();
            assertFalse(radios.get(0).isSelected());
            assertTrue(radios.get(1).isSelected());
        });
    }

    @Test void liveFormSnapshotReplacesEditsAndRestoresTableDefaults() {
        show("""
                $bound = "initial"
                root = Form("f", Buttons([]), [Input("bound", "Bound", "text", null, $bound),
                  Input("plain", "Plain"), RadioGroup("cabin", [RadioItem("Eco", "", "eco")]),
                  EditableTable("tbl", [{type: "text", key: "item", header: "Item"}], [{id: "r1", values: ["Widget"]}])])
                """, ".openui-input");
        runOnFxAndWait(() -> {
            finish("");
            var fields = view.lookupAll(selector).stream().map(TextInputControl.class::cast).toList();
            assertEquals(3, fields.size());
            fields.forEach(field -> field.setText("edited"));
            var radio = (RadioButton) view.lookup(".radio-button");
            radio.fire();
            assertTrue(radio.isSelected());
            fields.get(2).requestFocus();
            fields.get(2).selectRange(1, 4);
            view.flush();
            assertEquals("dit", fields.get(2).getSelectedText());
            view.setState(Map.of("f", Map.of(), "$bound", "liveUpdated"));
            view.flush();
            assertEquals("liveUpdated", fields.get(0).getText());
            assertEquals("", fields.get(1).getText());
            assertFalse(radio.isSelected());
            assertEquals("Widget", fields.get(2).getText());
            view.setState(Map.of("f", Map.of("tbl", List.of(Map.of("id", "r1", "values", List.of("fromLiveSetState"))))));
            view.flush();
            assertEquals("fromLiveSetState", fields.get(2).getText());
        });
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void lateBindingRemovesProvisionalFormEntry(boolean withSibling) {
        show("$city = \"NYC\"\nroot = Form(\"f\", Buttons([]), [FormControl(\"City\", Input(\"city\", \"City\", \"text\"", ".openui-input");
        runOnFxAndWait(() -> {
            if (withSibling) {
                view.setState(Map.of("f", Map.of("country", "UK")));
                view.flush();
                type("Lon");
                view.push(", null, $ci");
                view.flush();
                type("don");
                finish("ty))])");
            } else {
                type("London");
                finish(", null, $city))])");
            }
            assertEquals("London", view.getState().get("$city"));
            assertEquals(withSibling ? Map.of("country", "UK") : Map.of(), view.getState().getOrDefault("f", Map.of()));
        });
    }

    @Test void rangeDateKeepsFocusedStartPicker() {
        show("root = Form(\"f\", Buttons([]), [DatePicker(\"trip\", \"r", ".openui-datepicker");
        runOnFxAndWait(() -> {
            LocalDate day = LocalDate.of(2026, 6, 15);
            ((DatePicker) control).setValue(day);
            finish("ange\")])");
            assertEquals(2, view.lookupAll(selector).size());
            assertEquals(day, ((DatePicker) control).getValue());
        });
    }

    @Test void rangeSliderTransfersFocusToLowThumb() {
        show("root = Form(\"f\", Buttons([]), [Slider(\"price\", \"discrete\", 0, 100, 10, [20", ".slider");
        runOnFxAndWait(() -> {
            assertFocus();
            view.push(", 80])])");
            view.finish();
            view.flush();
            Node thumb = view.lookup(".openui-range-thumb-low");
            assertNotNull(thumb);
            assertSame(thumb, stage.getScene().getFocusOwner());
            assertEquals(20.0, thumb.queryAccessibleAttribute(AccessibleAttribute.VALUE));
        });
    }

    @ParameterizedTest @ValueSource(strings = {"OptionCards", "Chips"})
    void streamedSingleModeKeepsLastChoice(String kind) {
        String item = kind.equals("Chips") ? "ChipItem" : "OptionCard";
        show("root = Form(\"f\", Buttons([]), [" + kind + "(\"plan\", t, [" + item + "(\"a\",\"A\"), "
                + item + "(\"b\",\"B\")])])\nt = \"s", kind.equals("Chips") ? ".openui-chip" : ".openui-option-card");
        runOnFxAndWait(() -> {
            var choices = view.lookupAll(selector);
            assertEquals(2, choices.size());
            for (Node choice : choices) choice.executeAccessibleAction(AccessibleAction.FIRE);
            view.push("ingle\"");
            view.finish();
            view.flush();
            var form = (Map<?, ?>) view.getState().get("f");
            assertEquals("b", ((Map<?, ?>) form.get("plan")).get("value"));
        });
    }

    @Test void onlyOpenSiblingWithPasswordPrefixIsMasked() {
        show("root = Stack([Input(\"first\"), Input(\"second\", null, \"p", ".openui-input");
        runOnFxAndWait(() -> {
            var inputs = view.lookupAll(selector).stream().toList();
            assertNotNull(inputs.get(0).queryAccessibleAttribute(AccessibleAttribute.TEXT));
            assertNull(inputs.get(1).queryAccessibleAttribute(AccessibleAttribute.TEXT));
            view.push("hone\")])");
            view.flush();
            assertNotNull(view.lookupAll(selector).stream().toList().get(1).queryAccessibleAttribute(AccessibleAttribute.TEXT));
        });
    }

    @Test void openInputWithoutTypeTakesTypingMaskedUntilTheCallCloses() {
        // Input("passenger" streams: no type argument yet, so typing is masked.
        show("root = Stack([f])\nf = Input(\"passenger", ".openui-input");
        runOnFxAndWait(() -> {
            var field = (TextInputControl) control;
            assertTrue(field.isEditable());
            type("Maya");
            assertEquals("Maya", field.getText());
            assertFalse(shows(field, "Maya"));
            assertTrue(shows(field, "••••"));
            view.push("\", \"Name\"");
            view.flush();
            assertNull(field.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            assertFalse(shows(field, "Maya"));
            view.push(")");
            view.flush();
            // The call closed without a type: a text field, and the same node keeps focus.
            assertSame(field, view.lookup(selector));
            assertFocus();
            assertTrue(shows(field, "Maya"));
            type(" Chen");
            assertEquals("Maya Chen", field.getText());
            assertNotNull(field.queryAccessibleAttribute(AccessibleAttribute.TEXT));
        });
    }

    @Test void restoredTextStaysMaskedUntilTheTypeIsKnown() {
        show("root = Form(\"f\", Buttons([]), [Input(\"pw\"", ".openui-input");
        runOnFxAndWait(() -> {
            view.setState(Map.of("f", Map.of("pw", Map.of("value", "hunter2"))));
            view.flush();
            control = view.lookup(selector);
            var field = (TextInputControl) control;
            assertEquals("hunter2", field.getText());
            assertNull(field.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            assertTrue(field.lookupAll(".text").stream().noneMatch(n ->
                    n instanceof javafx.scene.text.Text text && text.getText().contains("hunter2")));
            view.push(", null, \"password\")])");
            view.finish();
            view.flush();
            var password = assertInstanceOf(PasswordField.class, view.lookup(selector));
            assertEquals("hunter2", password.getText());
        });
    }

    @Test void passportNameIsReadableWhileNextStatementStreams() {
        show("""
                root = Stack([traveler, more])
                traveler = Form("flight", Buttons([]), [name])
                name = FormControl("Name on passport", Input("passenger"))
                """, ".openui-input");
        runOnFxAndWait(() -> {
            type("Maya Chen");
            view.push("more = TextContent(\"Still streaming...");
            view.flush();
            assertFocus();
            assertNotNull(control.queryAccessibleAttribute(AccessibleAttribute.TEXT));
            assertTrue(control.lookupAll(".text").stream().anyMatch(n ->
                    n instanceof javafx.scene.text.Text text && "Maya Chen".equals(text.getText())));
        });
    }

    @ParameterizedTest @ValueSource(strings = {"MarkDownRenderer", "TextContent"})
    void linkedBadge(String component) {
        runOnFxAndWait(() -> {
            var registry = component.equals("TextContent")
                    ? dev.openuifx.components.ChatComponents.createRegistry() : StandardComponents.createRegistry();
            view = new OpenUIView(component.equals("TextContent") ? dev.openuifx.ChatLibrary.load() : StandardLibrary.load(), registry);
            view.setText("root = Card([md])\nmd = " + component + "(\"[![Build Status](https://example.com/badge.png)](https://example.com/ci)\")");
            view.flush();
            var link = assertInstanceOf(javafx.scene.control.Hyperlink.class, view.lookup(".hyperlink"));
            assertEquals("Build Status", link.getGraphic().lookup(".label").getAccessibleText());
        });
    }

    @ParameterizedTest @ValueSource(strings = {
            "$ok = false\nm1 = Mutation(\"delete_db\", {all: true})\nroot = Stack([b])\nb = Button(\"Go\", Action([@Set($ok, true), @Run(m1",
            "u = \"https://example.com\"\nroot = Stack([b])\nb = Button(\"Go\", @OpenUrl(u",
            "root = Stack([b])\nb = Button(\"Order\", Action([@ToAssistant(\"Place order\", {qty: 10",
            "$n = 0\nroot = Stack([b])\nb = Button(\"Pay\", Action([@Set($n, 10",
            "$a = 1\n$b = 2\nroot = Stack([b])\nb = Button(\"Reset\", Action([@Reset($a",
            "root = Stack([b])\nb = Button(\"Go\", Action([@OpenUrl(\"https://example.com/a\"), @Set($a, 1 +",
            "root = Stack([b])\nb = Button(\"Delete all\", @Run(del"
    })
    void incompleteActionIsAtomic(String source) {
        runOnFxAndWait(() -> {
            view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setActionListener(event -> fail());
            view.setAssistantListener((message, context, form) -> fail());
            view.setUrlOpener(url -> fail());
            view.push(source);
            view.finish();
            view.flush();
            var before = view.getState();
            ((Button) view.lookup(".button")).fire();
            view.flush();
            assertEquals(before, view.getState());
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode().name().equals("RuntimeError")));
        });
    }

    @Test void completingTextColumnKeepsEditor() {
        show("root = EditableTable(\"items\", cols, [{id: \"r1\", values: [\"Widget\"]}])\n"
                + "cols = [{key: \"name\", header: \"Name\", type: \"te", ".openui-input");
        runOnFxAndWait(() -> {
            var editor = (TextInputControl) control;
            editor.positionCaret(2);
            finish("xt\"}]");
            assertEquals(2, editor.getCaretPosition());
        });
    }

    @Test void previewFinishesLoadingWithGallery() {
        show("root = Stack([ImageGallery([{src: \"\", alt: \"Photo\"}])", ".openui-image-frame");
        runOnFxAndWait(() -> {
            control.getParent().executeAccessibleAction(AccessibleAction.FIRE);
            var preview = javafx.stage.Window.getWindows().stream()
                    .filter(w -> w instanceof Stage s && s.getOwner() == stage).findFirst().orElseThrow();
            view.push("])");
            view.finish();
            view.flush();
            var frame = preview.getScene().lookup(".openui-image-frame");
            assertEquals(false, frame.getProperties().get("openui.img.streaming"));
        });
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void editedSliderAcquiresUpperBound(boolean split) {
        show("root = Form(\"f\", Buttons([]), [FormControl(\"Budget\", Slider(\"budget\", \"continuous\", 0, 1000, 10, [200", ".slider");
        runOnFxAndWait(() -> {
            ((Slider) control).setValue(300);
            if (split) {
                view.push(", 8");
                view.flush();
                view.push("00]))])");
            } else view.push(", 800]))])");
            view.finish();
            view.flush();
            assertNotNull(view.lookup(".openui-range-thumb-low"));
            var form = assertInstanceOf(Map.class, view.getState().get("f"));
            assertEquals(List.of(300.0, 800.0), assertInstanceOf(Map.class, form.get("budget")).get("value"));
        });
    }

    @Test void rangeBecomingSingleStoresFromDate() {
        show("root = DatePicker(\"day\", \"range\")", ".openui-datepicker");
        runOnFxAndWait(() -> {
            ((DatePicker) control).setValue(LocalDate.parse("2026-03-12"));
            view.push("\nroot = DatePicker(\"day\", \"single\")");
            view.finish();
            view.flush();
            assertEquals("2026-03-12", fieldValue("day"));
        });
    }
}
