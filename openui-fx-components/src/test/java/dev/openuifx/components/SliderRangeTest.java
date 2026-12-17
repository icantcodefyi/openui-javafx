package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.forms.SliderComponents;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies single-value and two-endpoint range Slider semantics:
 * dragging, keyboard adjustment, discrete step snapping, $state round-trips,
 * form submission & validation, streaming transitions, accessibility, and malformed inputs.
 */
class SliderRangeTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void rangeSliderRendersTwoAccessibleThumbsAndRoundTripsState() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("filters");
            ctx.state.put("price", List.of(20.0, 80.0));

            UINode sliderNode = new UINode("Slider", "sl-range", MapProps.of(
                    "name", "price",
                    "variant", "continuous",
                    "min", 0,
                    "max", 100,
                    "step", 5,
                    "defaultValue", List.of(10, 90),
                    "label", "Price Range",
                    "value", new Binding("price")
            ));

            Node rendered = ctx.render(sliderNode);
            SliderComponents.RangeSliderControl range = findFirst(rendered, SliderComponents.RangeSliderControl.class);
            assertNotNull(range, "Two-element value must render RangeSliderControl");
            assertNull(findFirst(rendered, Slider.class), "Single Slider must not be mounted in range mode");

            assertEquals(20.0, range.getLowValue(), 1e-6);
            assertEquals(80.0, range.getHighValue(), 1e-6);

            Node lowThumb = range.getLowThumb();
            Node highThumb = range.getHighThumb();
            assertTrue(lowThumb.isFocusTraversable());
            assertTrue(highThumb.isFocusTraversable());
            assertEquals(AccessibleRole.SLIDER, lowThumb.getAccessibleRole());
            assertEquals(AccessibleRole.SLIDER, highThumb.getAccessibleRole());
            assertEquals("Price Range minimum", lowThumb.getAccessibleText());
            assertEquals("Price Range maximum", highThumb.getAccessibleText());
            assertEquals(20.0, lowThumb.queryAccessibleAttribute(AccessibleAttribute.VALUE));
            assertEquals(80.0, highThumb.queryAccessibleAttribute(AccessibleAttribute.VALUE));
            assertEquals(0.0, lowThumb.queryAccessibleAttribute(AccessibleAttribute.MIN_VALUE));
            assertEquals(100.0, highThumb.queryAccessibleAttribute(AccessibleAttribute.MAX_VALUE));

            // User adjusts low thumb -> both endpoints written to $state & FormScope
            range.adjustLowValue(35.0);
            assertEquals(List.of(35.0, 80.0), ctx.state.get("price"));
            assertEquals(List.of(35.0, 80.0), ctx.formScope.value("price"));

            // User adjusts high thumb -> both endpoints preserved; cannot cross low
            range.adjustHighValue(10.0);
            assertEquals(35.0, range.getHighValue(), 1e-6, "High thumb must not cross below low thumb");
            assertEquals(List.of(35.0, 35.0), ctx.state.get("price"));

            range.adjustHighValue(65.0);
            assertEquals(List.of(35.0, 65.0), ctx.state.get("price"));

            // External $state -> control sync
            ctx.state.put("price", List.of(15.0, 95.0));
            Node updated = ctx.render(sliderNode);
            assertSame(rendered, updated);
            assertEquals(15.0, range.getLowValue(), 1e-6);
            assertEquals(95.0, range.getHighValue(), 1e-6);
            Label valLbl = (Label) rendered.lookup(".openui-slider-value");
            assertEquals("15 \u2013 95", valLbl.getText());
        });
    }

    @Test
    void rangeSliderSupportsKeyboardAndPointerDraggingWithDiscreteSnapping() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("cfg");

            UINode sliderNode = new UINode("Slider", "sl-disc", MapProps.of(
                    "name", "band",
                    "variant", "discrete",
                    "min", 0,
                    "max", 100,
                    "step", 10,
                    "defaultValue", List.of(20, 70),
                    "label", "Band"
            ));

            Node rendered = ctx.render(sliderNode);
            VBox host = new VBox(rendered);
            Scene scene = new Scene(host, 400, 120);
            host.applyCss();
            host.layout();

            SliderComponents.RangeSliderControl range = findFirst(rendered, SliderComponents.RangeSliderControl.class);
            assertNotNull(range);
            Node lowThumb = range.getLowThumb();
            Node highThumb = range.getHighThumb();

            // Keyboard adjustments on low thumb
            fireKey(lowThumb, KeyCode.RIGHT);
            assertEquals(30.0, range.getLowValue(), 1e-6);
            assertEquals(List.of(30.0, 70.0), ctx.formScope.value("band"));

            fireKey(lowThumb, KeyCode.HOME);
            assertEquals(0.0, range.getLowValue(), 1e-6);

            fireKey(lowThumb, KeyCode.END);
            assertEquals(70.0, range.getLowValue(), 1e-6, "END on low thumb stops at high thumb");

            // Keyboard adjustments on high thumb
            fireKey(highThumb, KeyCode.UP);
            assertEquals(80.0, range.getHighValue(), 1e-6);
            fireKey(highThumb, KeyCode.END);
            assertEquals(100.0, range.getHighValue(), 1e-6);
            fireKey(highThumb, KeyCode.LEFT);
            assertEquals(90.0, range.getHighValue(), 1e-6);
            assertEquals(List.of(70.0, 90.0), ctx.formScope.value("band"));

            // Pointer drag on low thumb to ~25% across track -> snaps to 20 or 30
            var bounds = range.localToScene(range.getBoundsInLocal());
            double targetX = bounds.getMinX() + bounds.getWidth() * 0.2;
            double midY = bounds.getMinY() + bounds.getHeight() / 2.0;
            lowThumb.fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, targetX, midY,
                    MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, false, null));
            assertTrue(range.isDragging());
            lowThumb.fireEvent(new MouseEvent(MouseEvent.MOUSE_DRAGGED, 0, 0, targetX, midY,
                    MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, false, null));
            lowThumb.fireEvent(new MouseEvent(MouseEvent.MOUSE_RELEASED, 0, 0, targetX, midY,
                    MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, false, null));
            assertFalse(range.isDragging());
            assertEquals(0.0, range.getLowValue() % 10.0, 1e-6, "Discrete drag must snap to step");
            assertTrue(range.getLowValue() < 50.0, "Low thumb should move left on drag");
        });
    }

    @Test
    void rangeSliderStreamsFromSingleElementAndPreservesBothValuesThroughOpenUIViewForm() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            List<Object> capturedFormStates = new ArrayList<>();
            view.setAssistantListener((msg, ctxObj, formState) -> capturedFormStates.add(formState));
            new Scene(view, 600, 400);

            // Stream partial program with 1-element default -> then 2-element bound range
            view.push("""
                    $bounds = [20, 80]
                    root = Stack([frm])
                    frm = Form("search", btns, [fc])
                    fc = FormControl("Budget", Slider("budget", "discrete", 0, 100, 5, [20""");
            view.flush();

            // Complete with second endpoint and binding
            view.push("""
                    , 80], "", {required: true}, $bounds))
                    btns = Buttons([Button("Apply", @ToAssistant("Apply"))])
                    """);
            view.finish();
            view.flush();

            SliderComponents.RangeSliderControl range = findFirst(view, SliderComponents.RangeSliderControl.class);
            assertNotNull(range, "Streamed range slider should mount RangeSliderControl");
            assertEquals(20.0, range.getLowValue(), 1e-6);
            assertEquals(80.0, range.getHighValue(), 1e-6);

            // FormControl label wires accessibility to both thumbs
            assertEquals("Budget minimum", range.getLowThumb().getAccessibleText());
            assertEquals("Budget maximum", range.getHighThumb().getAccessibleText());

            // Adjust both endpoints and verify $state + form submission payload
            range.adjustLowValue(25.0);
            range.adjustHighValue(75.0);
            view.flush();

            assertEquals(List.of(25.0, 75.0), view.getState().get("$bounds"));

            Button applyBtn = findFirst(view, Button.class);
            assertNotNull(applyBtn);
            applyBtn.fire();
            view.flush();

            assertEquals(1, capturedFormStates.size());
            @SuppressWarnings("unchecked")
            Map<String, Object> searchForm = (Map<String, Object>) ((Map<String, Object>) capturedFormStates.get(0)).get("search");
            @SuppressWarnings("unchecked")
            Map<String, Object> budgetEntry = (Map<String, Object>) searchForm.get("budget");
            assertEquals(List.of(25.0, 75.0), budgetEntry.get("value"));
        });
    }

    /** Ports react-ui 0.20.5 Slider.test.tsx: rules apply to each number of the value. */
    @Test
    void sliderRulesCheckEachNumberOfTheValue() {
        FxTestSupport.runOnFxAndWait(() -> {
            assertEquals(1, submitSlider("[40]", "{numeric: true}"), "numeric accepts a slider that has a value");
            assertEquals(0, submitSlider("[20, 80]", "{max: 50}"), "the upper number breaks max");
            assertEquals(1, submitSlider("[20, 80]", "{max: 100}"), "both numbers meet max");
            assertEquals(0, submitSlider("[60, 80]", "{min: 70}"), "the lower number breaks min");
        });
    }

    private int submitSlider(String value, String rules) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
        List<Object> events = new ArrayList<>();
        view.setAssistantListener((msg, ctxObj, formState) -> events.add(msg));
        new Scene(view, 600, 400);
        view.setText("$price = " + value + "\n"
                + "root = Form(\"filters\", btns, [priceField])\n"
                + "priceField = FormControl(\"Price\", Slider(\"price\", \"continuous\", 0, 100, 1, [0], \"Price\", "
                + rules + ", $price))\n"
                + "btns = Buttons([Button(\"Submit\", Action([@ToAssistant(\"Submit\")]), \"primary\")])\n");
        view.flush();
        Button submit = findFirst(view, Button.class);
        assertNotNull(submit);
        submit.fire();
        view.flush();
        return events.size();
    }

    @Test
    void singleModeAndMalformedSliderInputsDegradeSafely() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("s");

            // Single-value discrete mode snaps accurately to step
            UINode single = new UINode("Slider", "sl-1", MapProps.of(
                    "name", "rate", "variant", "discrete", "min", 100, "max", 5000,
                    "step", 100, "defaultValue", List.of(1500), "label", "Rate"));
            Node n1 = ctx.render(single);
            Slider fxSlider = findFirst(n1, Slider.class);
            assertNotNull(fxSlider);
            assertEquals(1500.0, fxSlider.getValue(), 1e-6);
            fxSlider.setValue(1640.0);
            assertEquals(1600.0, fxSlider.getValue(), 1e-6, "Discrete single slider should snap to exact step");
            assertEquals(List.of(1600.0), ctx.formScope.value("rate"));

            // Malformed range values: reversed, out of bounds, invalid min/max/step, non-numeric entries
            UINode malformed = new UINode("Slider", "sl-bad", MapProps.of(
                    "name", "bad", "variant", "continuous", "min", 50, "max", 10,
                    "step", -5, "defaultValue", List.of("oops", 999, -20)));
            assertDoesNotThrow(() -> {
                Node nBad = ctx.render(malformed);
                SliderComponents.RangeSliderControl rc = findFirst(nBad, SliderComponents.RangeSliderControl.class);
                assertNotNull(rc);
                assertTrue(rc.getLowValue() <= rc.getHighValue());
                assertEquals(50.0, rc.getLowValue(), 1e-6);
                assertEquals(51.0, rc.getHighValue(), 1e-6);
            });
        });
    }

    private static void fireKey(Node target, KeyCode code) {
        target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static <T extends Node> T findFirst(Node root, Class<T> cls) {
        if (cls.isInstance(root)) return cls.cast(root);
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = findFirst(child, cls);
                if (found != null) return found;
            }
        }
        return null;
    }
}
