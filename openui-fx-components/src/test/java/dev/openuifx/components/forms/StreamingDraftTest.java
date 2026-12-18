package dev.openuifx.components.forms;

import dev.openuifx.ChatLibrary;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.ChatComponents;
import dev.openuifx.components.StandardComponents;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Stream;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class StreamingDraftTest {
    enum Event { MERGE, EMPTY, FOLLOW, NAVIGATE, SIBLING, FINISH }
    enum Panel { Tabs, Accordion, SectionBlock, Modal }
    record Field(String source, String selector, Object expected) {
        @Override public String toString() { return source.substring(0, source.indexOf('(')); }

        void edit(Node node) {
            if (node instanceof TextInputControl text) {
                text.setText("Maya");
                text.selectRange(1, 3);
            } else if (node instanceof ComboBox<?> combo) combo.getSelectionModel().selectFirst();
            else if (node instanceof Slider slider) slider.setValue(7);
            else if (node instanceof DatePicker picker) picker.setValue(LocalDate.parse("2026-03-12"));
            else if (node instanceof ButtonBase button) button.fire();
            else for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED))
                node.fireEvent(new KeyEvent(type, "", "Space", KeyCode.SPACE, false, false, false, false));
        }

        void check(Node node) {
            assertNotNull(node);
            if (node instanceof TextInputControl text) {
                assertEquals("Maya", text.getText());
                assertEquals("ay", text.getSelectedText());
            } else if (node instanceof ComboBox<?> combo) assertEquals(0, combo.getSelectionModel().getSelectedIndex());
            else if (node instanceof Slider slider) assertEquals(7, slider.getValue());
            else if (node instanceof DatePicker picker) assertEquals(expected, picker.getValue().toString());
            else assertEquals(true, node.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
        }
    }

    /**
     * A DatePicker that took focus before CSS gave it a skin, as JavaFX gives the first control
     * focus at a pulse, owns focus while its editor's mirrored focus stays off. A date streamed
     * while the user types into it still waits for the typed text (seed 11002411).
     */
    @Test
    void streamedDateWaitsForTextTypedIntoPickerFocusedBeforeItsSkin() {
        runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var stage = new Stage();
            stage.setScene(new Scene(view, 400, 300));
            stage.show();
            stage.requestFocus();
            try {
                // Focus reaches controls only in a focused window; macOS CI keeps test windows in the background.
                assumeTrue(stage.isFocused(), "focus needs a focused window");
                view.push("root = Stack([DatePicker(\"d\", \"single\", null, $d)])\n$d = \"2026-05-0");
                view.flush();
                var picker = (DatePicker) view.lookup(".openui-datepicker");
                assertNull(picker.getSkin());
                picker.requestFocus();
                view.applyCss();
                view.layout();
                assertTrue(picker.isFocused());
                assertFalse(picker.getEditor().isFocused());
                picker.getEditor().setText("a");
                view.push("5\"\n");
                view.flush();
                assertEquals("a", picker.getEditor().getText());
                assertNull(picker.getValue());
            } finally {
                stage.close();
            }
        });
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void finishWhileHidden(boolean lateBinding) {
        runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var changes = new ArrayList<Map<String, Object>>();
            view.addStateListener(changes::add);
            view.push("root = Tabs([TabItem(\"a\",\"One\",[field]),TabItem(\"b\",\"Two\",[TextContent(\"new\")])])"
                    + "\nfield = Input(\"q\"" + (lateBinding ? ",\"Q\",\"text\",null,$ci" : ")"));
            view.flush();
            ((TextInputControl) view.lookup(".openui-input")).setText("Maya");
            view.flush();
            var tabs = view.lookupAll(".openui-tab-trigger").stream().toList();
            ((Button) tabs.get(1)).fire();
            view.flush();
            assertNull(view.lookup(".openui-input"));
            if (lateBinding) view.push("ty)");
            view.finish();
            view.flush();
            assertEquals(lateBinding ? Map.of("$city", "Maya") : Map.of("q", Map.of("value", "Maya")), view.getState());
            assertEquals(List.of(view.getState()), changes);
            ((Button) tabs.get(0)).fire();
            view.flush();
            assertEquals("Maya", ((TextInputControl) view.lookup(".openui-input")).getText());
        });
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void editingWithoutFocusPinsPanel(boolean accordion) {
        runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            String item = accordion ? "AccordionItem" : "TabItem";
            view.push("root = " + (accordion ? "Accordion" : "Tabs") + "([a,b])\na = " + item
                    + "(\"one\",\"One\",[Input(\"q\")])");
            view.flush();
            var input = (TextInputControl) view.lookup(".openui-input");
            input.setText("Maya");
            view.flush();
            view.push("\nb = " + item + "(\"two\",\"Two\",[TextContent(\"new\")])");
            view.flush();
            assertSame(input, view.lookup(".openui-input"));
            view.finish();
            view.flush();
            assertSame(input, view.lookup(".openui-input"));
        });
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void focusAlonePinsPanel(boolean accordion) {
        runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var scene = new Scene(view);
            String item = accordion ? "AccordionItem" : "TabItem";
            view.push("root = " + (accordion ? "Accordion" : "Tabs") + "([a,b])\na = " + item
                    + "(\"one\",\"One\",[Input(\"q\")])");
            view.flush();
            var input = view.lookup(".openui-input");
            input.requestFocus();
            assertSame(input, scene.getFocusOwner());
            view.push("\nb = " + item + "(\"two\",\"Two\",[TextContent(\"new\")])");
            view.flush();
            assertSame(input, view.lookup(".openui-input"));
            view.finish();
            view.flush();
            assertSame(input, scene.getFocusOwner());
        });
    }

    static Stream<Arguments> cases() {
        return Stream.of(
                new Field("Input(\"q\")", ".openui-input", "Maya"),
                new Field("TextArea(\"q\")", ".openui-textarea", "Maya"),
                new Field("Select(\"q\",[SelectItem(\"x\",\"X\")])", ".openui-select", "x"),
                new Field("CheckBoxGroup(\"q\",[CheckBoxItem(\"X\",\"\",\"x\",false)])", ".check-box", Map.of("x", true)),
                new Field("RadioGroup(\"q\",[RadioItem(\"X\",\"\",\"x\")])", ".radio-button", "x"),
                new Field("Slider(\"q\",\"continuous\",0,9,1,[1])", ".slider", List.of(7.0)),
                new Field("DatePicker(\"q\",\"single\")", ".openui-datepicker", "2026-03-12"),
                new Field("SwitchGroup(\"q\",[SwitchItem(\"X\",\"\",\"x\",false)])", ".openui-switch-track", Map.of("x", true)),
                new Field("OptionCards(\"q\",\"single\",[OptionCard(\"x\",\"X\")])", ".openui-option-card", "x"),
                new Field("Chips(\"q\",\"multiple\",[ChipItem(\"x\",\"X\")])", ".openui-chip", List.of("x")),
                new Field("EditableTable(\"q\",[{type:\"text\",key:\"k\",header:\"K\"}],[{id:\"r\",values:[\"\"]}])",
                        ".openui-input", List.of(Map.of("id", "r", "values", List.of("Maya"))))
        ).flatMap(field -> Arrays.stream(Panel.values()).flatMap(panel ->
                Arrays.stream(Event.values()).map(event -> Arguments.of(field, panel, event))));
    }

    @ParameterizedTest @MethodSource("cases")
    void editSurvives(Field field, Panel panel, Event event) {
        runOnFxAndWait(() -> {
            boolean chat = panel == Panel.SectionBlock;
            boolean modal = panel == Panel.Modal;
            boolean tabs = panel == Panel.Tabs || modal;
            String item = tabs ? "TabItem" : chat ? "SectionItem" : "AccordionItem";
            String container = modal ? "Modal(\"Draft\",$open,[Tabs([a,b])])" : panel + "([a,b])";
            String second = "\nb = " + item + "(\"two\",\"Two\",[TextContent(\"new\")])";
            String content = chat ? "Form(\"f\",Buttons([]),[" + field.source + "])" : field.source;
            String source = "$other = 0\n$open = true\nroot = " + container + "\na = " + item
                    + "(\"one\",\"One\",[" + content + ",late])" + (event == Event.FOLLOW || chat ? "" : second);
            var view = chat ? new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry())
                    : new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var stage = new Stage();
            try {
                stage.setScene(new Scene(view, 640, 480));
                stage.show();
                var changes = new ArrayList<Map<String, Object>>();
                view.addStateListener(changes::add);
                view.push(source);
                view.flush();
                Parent root = modal ? Window.getWindows().stream().filter(w -> w instanceof Stage s && s.getOwner() == stage)
                        .findFirst().orElseThrow().getScene().getRoot() : view;
                Node node = root.lookup(field.selector);
                assertNotNull(node);
                root.applyCss();
                node.requestFocus();
                assertSame(node, root.getScene().getFocusOwner());
                field.edit(node);
                view.flush();
                String key = chat ? "f" : "q";
                var entry = Map.of("value", field.expected);
                var expected = chat ? Map.of("q", entry) : entry;
                assertEquals(expected, view.getState().get(key));
                assertEquals(List.of(view.getState()), changes);
                switch (event) {
                    case MERGE -> view.setState(Map.of("$other", 1));
                    case EMPTY -> view.setState(Map.of());
                    case FOLLOW -> view.push(second);
                    case SIBLING -> view.push("\nlate = TextContent(\"sibling\")");
                    case FINISH -> view.finish();
                    case NAVIGATE -> {
                        var buttons = root.lookupAll(tabs ? ".openui-tab-trigger" : ".openui-accordion-trigger").stream().toList();
                        buttons.get(chat ? 0 : 1).executeAccessibleAction(AccessibleAction.FIRE);
                        view.flush();
                        assertEquals(expected, view.getState().get(key));
                        if (!chat) assertNull(root.lookup(field.selector));
                        buttons.get(0).executeAccessibleAction(AccessibleAction.FIRE);
                    }
                }
                view.flush();
                field.check(root.lookup(field.selector));
                assertEquals(expected, view.getState().get(key));
                if (event == Event.MERGE) assertEquals(1.0, view.getState().get("$other"));
                if (event != Event.FINISH) {
                    view.finish();
                    view.flush();
                }
                field.check(root.lookup(field.selector));
                if (event != Event.NAVIGATE) assertSame(node, root.getScene().getFocusOwner());
                assertEquals(expected, view.getState().get(key));
                assertEquals(1, changes.size());
            } finally {
                view.reset();
                view.flush();
                stage.close();
            }
        });
    }
}
