package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Per-family behavioral tests for Forms & Buttons:
 * changed-prop updates, binding round-trips ($state <-> control + reset),
 * user actions (including default Button/IconButton action dispatch),
 * streaming states, and malformed values.
 */
class FormFamilyBehaviorTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void inputAndTextAreaChangedPropsBindingRoundTripsAndReset() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("f");
            ctx.state.put("qty", "42");

            UINode numIn = new UINode("Input", "in1", MapProps.of(
                    "name", "qty", "type", "number", "placeholder", "Qty", "value", new Binding("qty")));
            TextField tf = (TextField) ctx.render(numIn);
            assertEquals("42", tf.getText());
            assertTrue(tf.getStyleClass().contains("openui-inline-number"));

            // User edit -> $state
            tf.setText("99");
            assertEquals("99", ctx.state.get("qty"));

            // $state reset to null -> clears TextField
            ctx.state.put("qty", null);
            assertSame(tf, ctx.render(numIn));
            assertEquals("", tf.getText());

            // Changing type to password recreates as PasswordField
            Node pw = ctx.render(new UINode("Input", "in1", MapProps.of(
                    "name", "qty", "type", "password", "value", new Binding("qty"))));
            assertInstanceOf(PasswordField.class, pw);

            // TextArea rows update & binding round-trip
            ctx.state.put("bio", "Initial");
            UINode taNode = new UINode("TextArea", "ta1", MapProps.of(
                    "name", "bio", "rows", 3, "value", new Binding("bio")));
            TextArea ta = (TextArea) ctx.render(taNode);
            assertEquals(3, ta.getPrefRowCount());
            assertEquals("Initial", ta.getText());
            ta.setText("Updated");
            assertEquals("Updated", ctx.state.get("bio"));
            ctx.state.put("bio", null);
            ctx.render(new UINode("TextArea", "ta1", MapProps.of(
                    "name", "bio", "rows", 6, "value", new Binding("bio"))));
            assertEquals(6, ta.getPrefRowCount());
            assertEquals("", ta.getText());
        });
    }

    @Test
    void selectSizePropChangedOptionsAndBindingRoundTrip() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("f");
            ctx.state.put("region", "eu");

            List<UINode> opts = List.of(
                    new UINode("SelectItem", "i1", MapProps.of("value", "us", "label", "US East")),
                    new UINode("SelectItem", "i2", MapProps.of("value", "eu", "label", "EU West"))
            );
            UINode selSmall = new UINode("Select", "s1", MapProps.of(
                    "name", "region", "items", opts, "size", "small", "value", new Binding("region")));
            @SuppressWarnings("unchecked")
            ComboBox<Object> cb = (ComboBox<Object>) ctx.render(selSmall);
            assertTrue(cb.getStyleClass().contains("openui-select-small"));
            assertEquals("EU West", cb.getValue().toString());

            // User selects US -> $state updates
            cb.getSelectionModel().select(0);
            assertEquals("us", ctx.state.get("region"));

            // Changed size -> large, and $state reset -> clears selection
            ctx.state.put("region", null);
            Node same = ctx.render(new UINode("Select", "s1", MapProps.of(
                    "name", "region", "items", opts, "size", "large", "value", new Binding("region"))));
            assertSame(cb, same);
            assertTrue(cb.getStyleClass().contains("openui-select-large"));
            assertFalse(cb.getStyleClass().contains("openui-select-small"));
            assertNull(cb.getValue());
        });
    }

    @Test
    void datePickerRangeRoundTripInvertedGuardAndMalformedDates() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("f");
            ctx.state.put("stay", Map.of("from", "2026-06-01", "to", "2026-06-10"));

            UINode rangeNode = new UINode("DatePicker", "dp1", MapProps.of(
                    "name", "stay", "mode", "range", "value", new Binding("stay")));
            Node box = ctx.render(rangeNode);
            List<DatePicker> pickers = findAll(box, DatePicker.class);
            assertEquals(2, pickers.size());
            assertEquals(LocalDate.of(2026, 6, 1), pickers.get(0).getValue());
            assertEquals(LocalDate.of(2026, 6, 10), pickers.get(1).getValue());

            // Picking start date after end date keeps range non-inverted and writes canonical {from, to}
            pickers.get(0).setValue(LocalDate.of(2026, 6, 15));
            assertEquals(LocalDate.of(2026, 6, 15), pickers.get(1).getValue());
            assertEquals(Map.of("from", "2026-06-15", "to", "2026-06-15"), ctx.state.get("stay"));

            // Also accepts {start, end} and list [from, to] on read, and clears on null reset
            ctx.state.put("stay", List.of("2026-07-02", "2026-07-09"));
            ctx.render(rangeNode);
            assertEquals(LocalDate.of(2026, 7, 2), pickers.get(0).getValue());
            assertEquals(LocalDate.of(2026, 7, 9), pickers.get(1).getValue());

            // Partial streaming / malformed date strings do not throw
            ctx.state.put("stay", Map.of("from", "2026-0", "to", "not-a-date"));
            assertDoesNotThrow(() -> ctx.render(rangeNode));

            // Null reset clears both pickers
            ctx.state.put("stay", null);
            ctx.render(rangeNode);
            assertNull(pickers.get(0).getValue());
            assertNull(pickers.get(1).getValue());
        });
    }

    @Test
    void togglesChipsAndOptionCardsRoundTripAndRespectSingleMultipleAndDisabled() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("f");

            // CheckBoxGroup binding round-trip + reset
            ctx.state.put("flags", Map.of("a", true, "b", false));
            UINode cbg = new UINode("CheckBoxGroup", "cbg", MapProps.of(
                    "name", "flags", "value", new Binding("flags"),
                    "items", List.of(
                            new UINode("CheckBoxItem", "c1", MapProps.of("name", "a", "label", "Alpha", "description", "")),
                            new UINode("CheckBoxItem", "c2", MapProps.of("name", "b", "label", "Beta", "description", ""))
                    )));
            Node cbgNode = ctx.render(cbg);
            List<CheckBox> cbs = findAll(cbgNode, CheckBox.class);
            assertTrue(cbs.get(0).isSelected());
            assertFalse(cbs.get(1).isSelected());
            cbs.get(1).setSelected(true);
            assertEquals(Map.of("a", true, "b", true), ctx.state.get("flags"));

            // RadioGroup binding round-trip + reset
            ctx.state.put("tier", "pro");
            UINode rg = new UINode("RadioGroup", "rg", MapProps.of(
                    "name", "tier", "defaultValue", "free", "value", new Binding("tier"),
                    "items", List.of(
                            new UINode("RadioItem", "r1", MapProps.of("value", "free", "label", "Free", "description", "")),
                            new UINode("RadioItem", "r2", MapProps.of("value", "pro", "label", "Pro", "description", ""))
                    )));
            Node rgNode = ctx.render(rg);
            List<RadioButton> rbs = findAll(rgNode, RadioButton.class);
            assertTrue(rbs.get(1).isSelected());
            rbs.get(0).setSelected(true);
            assertEquals("free", ctx.state.get("tier"));

            // SwitchGroup toggle via keyboard writes map back to $state
            ctx.state.put("sw", Map.of("mfa", false));
            UINode swg = new UINode("SwitchGroup", "swg", MapProps.of(
                    "name", "sw", "variant", "card", "value", new Binding("sw"),
                    "items", List.of(new UINode("SwitchItem", "s1", MapProps.of("name", "mfa", "label", "MFA")))));
            Node swgNode = ctx.render(swg);
            Node track = swgNode.lookup(".openui-switch-track");
            track.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE, false, false, false, false));
            assertEquals(Map.of("mfa", true), ctx.state.get("sw"));

            // Chips multiple selection + disabled item ignored
            UINode chips = new UINode("Chips", "ch", MapProps.of(
                    "name", "tags", "type", "multiple", "defaultValue", List.of("a"),
                    "items", List.of(
                            new UINode("ChipItem", "ci1", MapProps.of("value", "a", "label", "A")),
                            new UINode("ChipItem", "ci2", MapProps.of("value", "b", "label", "B")),
                            new UINode("ChipItem", "ci3", MapProps.of("value", "c", "label", "C", "disabled", true))
                    )));
            Node chipsNode = ctx.render(chips);
            List<Node> chipEls = new ArrayList<>(chipsNode.lookupAll(".openui-chip"));
            assertEquals(3, chipEls.size());
            chipEls.get(1).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE, false, false, false, false));
            assertEquals(List.of("a", "b"), ctx.formScope.value("tags"));
            // Disabled chip does not toggle
            chipEls = new ArrayList<>(chipsNode.lookupAll(".openui-chip"));
            assertTrue(chipEls.get(2).isDisable());
            chipEls.get(2).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE, false, false, false, false));
            assertEquals(List.of("a", "b"), ctx.formScope.value("tags"));

            // OptionCards single selection replaces prior selection
            UINode cards = new UINode("OptionCards", "oc", MapProps.of(
                    "name", "plan", "type", "single", "defaultValue", "std",
                    "items", List.of(
                            new UINode("OptionCard", "o1", MapProps.of("value", "std", "title", "Standard")),
                            new UINode("OptionCard", "o2", MapProps.of("value", "max", "title", "Max"))
                    )));
            Node cardsNode = ctx.render(cards);
            List<Node> cardEls = new ArrayList<>(cardsNode.lookupAll(".openui-option-card"));
            cardEls.get(1).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            assertEquals("max", ctx.formScope.value("plan"));
        });
    }

    @Test
    void buttonsWithoutExplicitActionDispatchLabelOrNameThroughOpenUIView() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            List<String> messages = new ArrayList<>();
            view.setAssistantListener((msg, ctxObj, state) -> messages.add(msg));
            new Scene(view, 500, 300);

            view.setText("""
                    root = Stack([b1, ib1])
                    b1 = Button("Tell me more")
                    ib1 = IconButton("Refresh feed", Icon("refresh-cw"))
                    """);
            view.flush();

            List<Button> buttons = findAll(view, Button.class);
            assertEquals(2, buttons.size());
            buttons.get(0).fire();
            buttons.get(1).fire();
            assertEquals(List.of("Tell me more", "Refresh feed"), messages);
        });
    }

    private static <T extends Node> List<T> findAll(Node root, Class<T> cls) {
        List<T> out = new ArrayList<>();
        collect(root, cls, out);
        return out;
    }

    private static <T extends Node> void collect(Node root, Class<T> cls, List<T> out) {
        if (cls.isInstance(root)) out.add(cls.cast(root));
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) collect(child, cls, out);
        }
    }
}
