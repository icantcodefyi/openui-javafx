package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ResponsiveGridPane;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies interactive, streaming, binding, form-validation, and data-normalization behaviors.
 */
class ComponentBehaviorTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void inputTwoWayBindingAndFormScopeValidation() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("signup");
            ctx.state.put("email", "initial@openui.dev");

            UINode inputNode = new UINode("Input", "in-email", MapProps.of(
                    "name", "email",
                    "placeholder", "Email",
                    "type", "email",
                    "rules", Map.of("required", true, "email", true),
                    "value", new Binding("email")
            ));
            UINode controlNode = new UINode("FormControl", "fc-email", MapProps.of(
                    "label", "Email Address",
                    "input", inputNode,
                    "hint", "Work email"
            ));

            Node rendered = ctx.render(controlNode);
            assertInstanceOf(VBox.class, rendered);

            // Field registered its validation rules
            assertTrue(ctx.formScope.rules.containsKey("email"));

            // Find the TextField inside FormControl
            TextField tf = findFirst(rendered, TextField.class);
            assertNotNull(tf);
            assertEquals("initial@openui.dev", tf.getText());

            // Typing writes back to both $state binding and FormScope
            tf.setText("user@example.com");
            assertEquals("user@example.com", ctx.state.get("email"));
            assertEquals("user@example.com", ctx.formScope.value("email"));

            // Form validation error surfaces in FormControl
            ctx.formScope.errors.put("email", "Must be a valid email");
            ctx.render(controlNode);
            assertTrue(tf.getStyleClass().contains("openui-input-error"));
            Label errLabel = findLabelWithText(rendered, "Must be a valid email");
            assertNotNull(errLabel);
            assertTrue(errLabel.isVisible());
        });
    }

    @Test
    void buttonDispatchesActionOnlyWhenNotStreaming() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ActionRef act = () -> "ToAssistant(\"Confirm\")";
            UINode btnNode = new UINode("Button", "b1", MapProps.of(
                    "label", "Confirm",
                    "action", act,
                    "variant", "primary"
            ));

            ctx.streaming = true;
            Button btn = (Button) ctx.render(btnNode);
            assertTrue(btn.isDisable(), "Button should show pending/disabled state while streaming");
            btn.fire();
            assertTrue(ctx.dispatched.isEmpty());

            ctx.streaming = false;
            Node same = ctx.render(btnNode);
            assertSame(btn, same, "Reconciler must reuse existing Button node");
            assertFalse(btn.isDisable());
            btn.fire();
            assertEquals(1, ctx.dispatched.size());
            assertSame(act, ctx.dispatched.get(0));
        });
    }

    @Test
    void tabsAutoFollowStreamingContentUntilUserClicks() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.streaming = true;

            UINode tab1 = new UINode("TabItem", "t1", MapProps.of(
                    "value", "a", "trigger", "Tab A",
                    "content", List.of(new UINode("TextContent", "c1", MapProps.of("text", "Alpha")))
            ));
            UINode tab2Empty = new UINode("TabItem", "t2", MapProps.of(
                    "value", "b", "trigger", "Tab B",
                    "content", List.of()
            ));
            UINode tabs1 = new UINode("Tabs", "tabs", MapProps.of("items", List.of(tab1, tab2Empty)));
            Node node = ctx.render(tabs1);
            assertNotNull(findText(node, "Alpha"));

            // Tab B streams content -> auto-switches to Tab B
            UINode tab2Filled = new UINode("TabItem", "t2", MapProps.of(
                    "value", "b", "trigger", "Tab B",
                    "content", List.of(new UINode("TextContent", "c2", MapProps.of("text", "Beta")))
            ));
            UINode tabs2 = new UINode("Tabs", "tabs", MapProps.of("items", List.of(tab1, tab2Filled)));
            Node same = ctx.render(tabs2);
            assertSame(node, same);
            assertNotNull(findText(node, "Beta"));
        });
    }

    @Test
    void chartDataSupportHandlesStandardTabularAndLegacySliceFormats() {
        // Tabular 2D format from Query results
        MapProps tabular = MapProps.of(
                "labels", List.of("day", "views", "users"),
                "series", List.of(
                        List.of("Mon", 100, 40),
                        List.of("Tue", 250, 95)
                )
        );
        ChartDataSupport.Chart2D parsed = ChartDataSupport.extract2D(tabular);
        assertEquals(List.of("Mon", "Tue"), parsed.labels());
        assertEquals(2, parsed.series().size());
        assertEquals("views", parsed.series().get(0).category());
        assertEquals(List.of(100.0, 250.0), parsed.series().get(0).values());

        // Legacy Slice[] 1D format
        MapProps legacySlices = MapProps.of(
                "labels", List.of(
                        new UINode("Slice", "s1", MapProps.of("category", "Desktop", "value", 60)),
                        new UINode("Slice", "s2", MapProps.of("category", "Mobile", "value", 40))
                )
        );
        List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(legacySlices);
        assertEquals(2, slices.size());
        assertEquals("Desktop", slices.get(0).category());
        assertEquals(60.0, slices.get(0).value());
    }

    @Test
    void responsiveGridFillsFullWidthWithoutRightGap() {
        FxTestSupport.runOnFxAndWait(() -> {
            ResponsiveGridPane grid = new ResponsiveGridPane(200, 16, 16);
            Region c1 = new Region(); c1.setPrefHeight(80);
            Region c2 = new Region(); c2.setPrefHeight(100);
            Region c3 = new Region(); c3.setPrefHeight(90);
            Region c4 = new Region(); c4.setPrefHeight(80);
            grid.getChildren().addAll(c1, c2, c3, c4);

            double h = grid.prefHeight(1000);
            assertEquals(100.0, h, 1.0, "Single row of 4 should equalize to tallest child height");
            grid.resize(1000, h);
            grid.layout();

            // Rightmost tile's right edge must align flush with 1000px
            double rightEdge = c4.getLayoutX() + c4.getWidth();
            assertEquals(1000.0, rightEdge, 1.5, "Grid tiles should fill full available width");
            assertEquals(100.0, c1.getHeight(), 1.0, "Tiles in same row should share equal height");
        });
    }

    @Test
    void contrastInkHelperIsDeterministic() {
        FxTestSupport.runOnFxAndWait(() -> {
            assertEquals(Color.web("#141413"), ChartDataSupport.contrastInkFor(Color.web("#ECE8DE")));
            for (String fill : List.of("#E0482C", "#F0603F", "#B7791F")) {
                assertEquals(Color.web("#141413"), ChartDataSupport.contrastInkFor(Color.web(fill)));
            }
            assertEquals(Color.web("#FBF9F4"), ChartDataSupport.contrastInkFor(Color.web("#1A1A18")));
        });
    }

    @Test
    void streamingAppendKeepsExistingSceneAndStyleClassesStable() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view);
            view.push("root = Stack([first, second])\nfirst = TextContent(\"Hello\")\n");
            view.flush();
            Node first = findText(view, "Hello");
            assertNotNull(first);
            var changes = new java.util.ArrayList<String>();
            first.sceneProperty().addListener((obs, old, value) -> changes.add("scene"));
            first.getStyleClass().addListener((javafx.beans.InvalidationListener) obs -> changes.add("style"));
            view.push("second = TextContent(\"World\")\n");
            view.flush();
            assertSame(first, findText(view, "Hello"));
            assertNotNull(findText(view, "World"));
            assertTrue(changes.isEmpty(), changes::toString);
            view.push("first = TextContent(\"Hello\", \"large\")\n");
            view.finish();
            view.flush();
            assertTrue(first.getStyleClass().contains("openui-text-large"));
            assertFalse(first.getStyleClass().contains("openui-text-default"));
        });
    }

    @Test
    void streamingCardGeometryMatchesFullCssRefresh() {
        FxTestSupport.runOnFxAndWait(() -> {
            var library = StandardLibrary.load();
            var incremental = new OpenUIView(library, registry);
            var reference = new OpenUIView(library, registry);
            for (var view : List.of(incremental, reference)) {
                var pane = new ScrollPane(view);
                pane.setFitToWidth(true);
                new Scene(pane, 480, 320).snapshot(null);
            }
            for (String chunk : List.of("root = Card([CardHeader(\"San", " Francisco", " to Tokyo",
                    "\", \"Flight", " details\")])\n")) {
                for (var view : List.of(incremental, reference)) {
                    view.push(chunk);
                    view.flush();
                    if (view == reference) {
                        var styles = view.lookup(".openui-card").getStyleClass();
                        styles.remove("openui-card-card");
                        styles.add("openui-card-card");
                    }
                    var root = view.getScene().getRoot();
                    root.applyCss();
                    root.layout();
                    view.getScene().snapshot(null);
                }
                assertEquals(reference.lookup(".openui-card").getLayoutBounds(),
                        incremental.lookup(".openui-card").getLayoutBounds());
            }
        });
    }

    @Test
    void categoryChartPreservesSeriesUntilValuesOrThemeChange() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            var props = MapProps.of("labels", List.of("Mon"),
                    "series", List.of(Map.of("category", "Visits", "values", List.of(3))));
            var node = new UINode("LineChart", "chart", props);
            var chart = (XYChart<?, ?>) ctx.render(node).lookup(".openui-chart");
            var original = chart.getData();
            ctx.render(node);
            assertSame(original, chart.getData());
            props.put("series", List.of(Map.of("category", "Visits", "values", List.of(5))));
            ctx.render(node);
            assertEquals(5.0, chart.getData().get(0).getData().get(0).getYValue());
            String light = chart.getStyle();
            ctx.theme = new FakeRenderContext.FakeTheme(true);
            ctx.render(node);
            assertNotEquals(light, chart.getStyle());
        });
    }

    @Test
    void scalarTableKeepsVisibleCellsAndPaginatesIntoLatestData() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            var data = new java.util.ArrayList<>(java.util.Collections.nCopies(11, "old"));
            var col = new UINode("Col", "c", MapProps.of("label", "Name", "data", data));
            var table = new UINode("Table", "table", MapProps.of("columns", List.of(col)));
            var wrapper = ctx.render(table);
            var first = findLabelWithText(wrapper, "old");
            assertNotNull(first);
            data.set(10, "new");
            assertSame(first, findLabelWithText(ctx.render(table), "old"));
            data.set(0, "updated");
            assertNotNull(findLabelWithText(ctx.render(table), "updated"));
            var next = wrapper.lookupAll(".openui-btn").stream().map(Button.class::cast)
                    .filter(b -> "Next page".equals(b.getAccessibleText())).findFirst().orElseThrow();
            next.fire();
            assertNotNull(findLabelWithText(wrapper, "new"));
        });
    }

    @Test
    void emptySeriesWaitsForTheFirstSampleIncludingZero() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.streaming = true;
            UINode waiting = new UINode("AreaChart", "plot", MapProps.of(
                    "labels", List.of("Mon"), "series", List.of(Map.of("category", "Visits", "values", List.of()))));
            Node plot = ctx.render(waiting);
            Node placeholder = plot.lookup(".openui-chart-empty");
            assertTrue(placeholder.isManaged());
            // The empty plot keeps its place and says nothing the model did not write.
            assertTrue(((javafx.scene.Parent) placeholder).getChildrenUnmodifiable().isEmpty());
            assertFalse(plot.getAccessibleText().contains("data"), plot.getAccessibleText());
            assertSame(plot, ctx.render(new UINode("AreaChart", "plot", MapProps.of(
                    "labels", List.of("Mon"), "series", List.of(Map.of("category", "Visits", "values", List.of(0)))))));
            assertFalse(placeholder.isManaged());
            assertTrue(plot.lookup(".openui-chart").isVisible());
            ctx.streaming = false;
            assertSame(plot, ctx.render(waiting));
            assertTrue(placeholder.isManaged());
            assertTrue(((javafx.scene.Parent) placeholder).getChildrenUnmodifiable().isEmpty());
            assertTrue(plot.getAccessibleText().endsWith(", no data"), plot.getAccessibleText());
        });
    }

    @Test
    void emptyTableDistinguishesMissingColumnsFromMissingRows() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.streaming = true;
            Node table = ctx.render(new UINode("Table", "table", MapProps.of("columns", List.of())));
            Label band = (Label) table.lookup(".openui-table-empty");
            assertEquals("", band.getText(), "no invented banner");
            assertEquals("Table", table.lookup(".openui-table-grid").getAccessibleText());
            UINode col = new UINode("Col", "c", MapProps.of("label", "Name", "data", List.of()));
            UINode withColumn = new UINode("Table", "table", MapProps.of("columns", List.of(col)));
            assertSame(table, ctx.render(withColumn));
            assertNotNull(findLabelWithText(table, "NAME"));
            assertEquals("", band.getText());
            ctx.streaming = false;
            assertSame(table, ctx.render(withColumn));
            assertEquals("", band.getText());
        });
    }

    @Test
    void readmeStreamResolvesForwardReferencesWithoutReplacingTheLabel() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.push("root = Stack([hdr, frm])\n");
            view.flush();
            view.push("hdr = TextContent(\"He");
            view.flush();
            Node label = findText(view, "He");
            assertNotNull(label);
            view.push("llo\")\nfrm = Form(\"f\", Buttons([]), [f1])\n");
            view.flush();
            assertSame(label, findText(view, "Hello"));
            assertNotNull(view.lookup(".openui-form"));
            assertNull(findFirst(view, TextField.class));
            view.push("f1 = FormControl(\"City\", Input(\"city\"))\n");
            view.flush();
            TextField city = findFirst(view, TextField.class);
            assertNotNull(city);
            view.finish();
            view.flush();
            assertSame(city, findFirst(view, TextField.class));
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
        });
    }

    @Test
    void streamingEditableTableKeepsEditsAndAddsIncomingRowsToForm() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            view.push("root = EditableTable(\"t\", [{type: \"text\", header: \"Name\"}], [{id: \"r1\", values: [\"Ana\"]}");
            view.flush();
            assertTrue(view.isStreaming());
            var table = view.lookup(".openui-table-wrapper");
            var editor = assertInstanceOf(TextField.class, table.lookup(".openui-input"));
            assertEquals("Ana", editor.getText());
            editor.setText("Ada");

            view.push(", {id: \"r2\", values: [\"Ben\"]}])");
            view.finish();
            view.flush();

            assertSame(table, view.lookup(".openui-table-wrapper"));
            var inputs = table.lookupAll(".openui-input").stream().map(TextField.class::cast)
                    .sorted(Comparator.comparing(input -> GridPane.getRowIndex(input.getParent()))).toList();
            assertEquals(List.of("Ada", "Ben"), inputs.stream().map(TextField::getText).toList());
            assertSame(editor, inputs.get(0));
            var field = assertInstanceOf(Map.class, view.getState().get("t"));
            assertEquals(List.of(Map.of("id", "r1", "values", List.of("Ada")),
                    Map.of("id", "r2", "values", List.of("Ben"))), field.get("value"));
        });
    }

    @Test
    void editableTableMergesByKeyAcrossReorderAndDropsDeletedRows() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("form");
            var name = Map.of("key", "name", "header", "Name");
            var city = Map.of("key", "city", "header", "City");
            var props = MapProps.of("name", "t", "columns", List.of(name, city),
                    "data", List.of(Map.of("id", "r1", "values", List.of("Ana", "Paris"))));
            var node = new UINode("EditableTable", "table", props);
            Node table = ctx.render(node);
            var first = findFirst(table, TextField.class);
            first.setText("Ada");
            var second = table.lookupAll(".openui-input").stream().map(TextField.class::cast)
                    .filter(field -> field != first).findFirst().orElseThrow();

            var ben = Map.of("id", "r2", "values", List.of("Lima", "Ben"));
            props.put("columns", List.of(city, name));
            props.put("data", List.of(ben, Map.of("id", "r1", "values", List.of("Rome", "Ann"))));
            ctx.render(node);
            assertEquals("Name, row 2", first.getAccessibleText());
            assertEquals(1, GridPane.getColumnIndex(first.getParent()));
            assertEquals(2, GridPane.getRowIndex(first.getParent()));
            assertEquals("Ada", first.getText());
            assertEquals("Rome", second.getText());
            assertEquals(List.of(ben, Map.of("id", "r1", "values", List.of("Rome", "Ada"))), ctx.formScope.value("t"));

            props.put("data", List.of(ben, Map.of("id", "r1", "values", List.of("Oslo", "Ann"))));
            ctx.render(node);
            assertEquals("Oslo", second.getText(), "Programmatic changes must not mark the cell dirty");
            first.setText("Eva");
            assertEquals(List.of(ben, Map.of("id", "r1", "values", List.of("Oslo", "Eva"))), ctx.formScope.value("t"));

            props.put("data", List.of(ben));
            ctx.render(node);
            assertFalse(table.lookupAll(".openui-input").contains(first));
            assertEquals(List.of(ben), ctx.formScope.value("t"));
            props.put("data", List.of(Map.of("id", "r1", "values", List.of("York", "Jo"))));
            ctx.render(node);
            assertEquals("York", findFirst(table, TextField.class).getText());
            assertEquals(props.list("data"), ctx.formScope.value("t"));
        });
    }

    @Test
    void choiceGroupsReconcileByValueWithoutWritingBackProgrammaticChanges() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (String type : List.of("CheckBox", "Radio", "Switch")) {
                var ctx = new FakeRenderContext(registry);
                ctx.formScope = new FakeRenderContext.FakeFormScope("form");
                boolean radio = type.equals("Radio");
                String key = radio ? "value" : "name";
                var a = new UINode(type + "Item", "a", MapProps.of(key, "a", "label", "Alpha"));
                var b = new UINode(type + "Item", "b", MapProps.of(key, "b", "label", "Beta"));
                var props = MapProps.of("name", "choices", "value", new Binding("choices"), "items", List.of(a, b));
                var group = new UINode(type + "Group", "group", props);
                ctx.state.put("choices", radio ? "a" : Map.of("a", true));
                var box = assertInstanceOf(VBox.class, ctx.render(group));
                var beta = findLabelWithText(box, "Beta");
                Node control = beta.getLabelFor();
                assertEquals(false, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));

                var renamed = new UINode(type + "Item", "new", MapProps.of(key, "b", "label", "Bravo", "description", "Help"));
                props.put("items", List.of(renamed, a));
                ctx.state.put("choices", radio ? "b" : Map.of("b", true));
                ctx.render(group);
                assertSame(beta, findLabelWithText(box.getChildren().get(0), "Bravo"));
                assertSame(control, beta.getLabelFor());
                assertEquals("Help", control.getAccessibleHelp());
                assertEquals(true, control.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
                assertTrue(ctx.formScope.values.isEmpty(), type + " wrote back during rendering");
                if (control instanceof RadioButton button) {
                    assertSame(button, button.getToggleGroup().getToggles().get(0));
                }
            }
        });
    }

    @Test
    void checkBoxKeepsFocusAfterSpace() {
        assertSpaceKeepsFocus("CheckBoxGroup(\"choices\", [CheckBoxItem(\"Hello\", \"Desc\", \"h\")], null, $choices)",
                ".check-box", "{}", Map.of("h", true));
    }

    @Test
    void radioKeepsFocusAfterSpace() {
        assertSpaceKeepsFocus("RadioGroup(\"choices\", [RadioItem(\"Hello\", \"Desc\", \"h\")], null, null, $choices)",
                ".radio-button", "\"\"", "h");
    }

    @Test
    void switchKeepsFocusAfterSpace() {
        assertSpaceKeepsFocus("SwitchGroup(\"choices\", [SwitchItem(\"Hello\", \"Desc\", \"h\")], null, $choices)",
                ".openui-switch-track", "{}", Map.of("h", true));
    }

    private void assertSpaceKeepsFocus(String group, String selector, String initial, Object expected) {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            view.setText("root = Stack([Input(\"before\"), " + group + ", Input(\"after\")])\n$choices = " + initial);
            view.flush();
            var stage = new javafx.stage.Stage();
            var scene = new Scene(view, 480, 320);
            stage.setScene(scene);
            stage.show();
            try {
                Node control = view.lookup(selector);
                assertNotNull(control);
                control.requestFocus();
                assertSame(control, scene.getFocusOwner());
                for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
                    control.fireEvent(new KeyEvent(type, "", "", KeyCode.SPACE, false, false, false, false));
                }
                view.flush();
                assertEquals(expected, view.getState().get("$choices"));
                assertSame(control, view.lookup(selector));
                assertSame(scene, control.getScene());
                assertSame(control, scene.getFocusOwner());
            } finally {
                stage.close();
            }
        });
    }

    @Test
    void streamingCardHeightDoesNotDriftAcrossUnchangedPushes() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            var pane = new ScrollPane(view);
            pane.setFitToWidth(true);
            var scene = new Scene(pane, 480, 320);
            view.push("root = Stack([c1, tail])\nc1 = Card([InlineHeader(\"Status\", \"Nominal\"), TextContent(\"All clear\")])\n");
            view.flush();
            pane.applyCss();
            pane.layout();
            scene.snapshot(null);
            double stableHeight = view.lookup(".openui-card").getLayoutBounds().getHeight();
            assertTrue(stableHeight > 40);

            for (int i = 0; i < 10; i++) {
                view.push("tail = TextContent(\"Update " + i + "\")\n");
                view.flush();
                pane.applyCss();
                pane.layout();
                scene.snapshot(null);
                assertEquals(stableHeight, view.lookup(".openui-card").getLayoutBounds().getHeight(), 0.01,
                        "Card height drifted on push " + i);
            }
        });
    }

    @Test
    void viewportCullingDetachesOffscreenCardsAndPreservesScrollFocusAndInput() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            var pane = new ScrollPane(view);
            pane.setFitToWidth(true);
            var stage = new javafx.stage.Stage();
            var scene = new Scene(pane, 640, 360);
            stage.setScene(scene);
            stage.show();
            try {
                StringBuilder sb = new StringBuilder();
                sb.append("root = Stack([");
                for (int i = 0; i < 60; i++) sb.append("c").append(i).append(", ");
                sb.append("frm, tail], \"column\", \"m\")\n");
                for (int i = 0; i < 60; i++) {
                    sb.append("c").append(i).append(" = Card([InlineHeader(\"Cluster ").append(i)
                            .append("\", \"us-east\"), TextContent(\"Healthy node ").append(i).append("\")])\n");
                }
                sb.append("$note = \"initial\"\n");
                sb.append("frm = Card([Form(\"ops\", Buttons([]), [FormControl(\"Note\", Input(\"note\", \"Note\", \"text\", {}, $note))])])\n");

                // Stream in chunks so offscreen cards get measured once and culled.
                String src = sb.toString();
                for (int pos = 0; pos < src.length(); pos += 256) {
                    view.push(src.substring(pos, Math.min(src.length(), pos + 256)));
                    view.flush();
                    pane.applyCss();
                    pane.layout();
                    scene.snapshot(null);
                }
                // One more push so the last measured offscreen batch detaches.
                view.push("tail = TextContent(\"Tail 1\")\n");
                view.flush();
                pane.applyCss();
                pane.layout();

                ViewportVBox stack = assertInstanceOf(ViewportVBox.class, view.getChildren().get(0));
                assertEquals(62, stack.getLogicalChildren().size());
                assertTrue(stack.getChildren().size() < 20,
                        "Expected offscreen cards to be culled, got " + stack.getChildren().size());
                assertNotNull(findText(view, "Healthy node 0"));

                // Scroll to the bottom: bottom form becomes attached and interactive.
                pane.setVvalue(1.0);
                pane.applyCss();
                pane.layout();
                scene.snapshot(null);
                assertEquals(1.0, pane.getVvalue(), 0.01);
                TextField input = findFirst(view, TextField.class);
                assertNotNull(input, "Scrolling to bottom must attach the form input");
                assertTrue(input.isVisible());
                input.requestFocus();
                input.setText("Operator edit");
                input.positionCaret(8);
                assertSame(input, scene.getFocusOwner());

                // Scroll back to the top while focused and keep streaming: focus & typed text survive.
                pane.setVvalue(0.0);
                pane.applyCss();
                pane.layout();
                view.push("tail = TextContent(\"Tail 2\")\n");
                view.finish();
                view.flush();
                pane.applyCss();
                pane.layout();

                assertSame(input, scene.getFocusOwner(), "Focused input must stay attached when scrolled away");
                assertEquals("Operator edit", input.getText());
                assertEquals(8, input.getCaretPosition());
                assertEquals("Operator edit", view.getState().get("$note"));
                assertNotNull(findText(view, "Healthy node 0"));
            } finally {
                view.reset();
                view.flush();
                stage.close();
            }
        });
    }

    @Test
    void lineChartUpdatesValuesInPlaceAndTableUpdatesPagerWithoutRebuildingVisiblePage() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            ctx.streaming = true;
            var props = MapProps.of("labels", List.of("Mon", "Tue"),
                    "series", List.of(Map.of("category", "Visits", "values", List.of(3, 5))));
            var node = new UINode("LineChart", "chart", props);
            var chart = (XYChart<?, ?>) ctx.render(node).lookup(".openui-chart");
            var originalSeries = chart.getData().get(0);
            var originalPoint = originalSeries.getData().get(0);
            props.put("series", List.of(Map.of("category", "Visits", "values", List.of(9, 5))));
            ctx.render(node);
            assertSame(originalSeries, chart.getData().get(0), "LineChart should update series in place");
            assertSame(originalPoint, chart.getData().get(0).getData().get(0), "LineChart should update point in place");
            assertEquals(9.0, originalPoint.getYValue());

            // Table streaming rows onto page 2+ must keep page 0 cell nodes intact while updating pager.
            var data = new java.util.ArrayList<>(java.util.Collections.nCopies(11, "row"));
            var col = new UINode("Col", "c", MapProps.of("label", "Name", "data", data));
            var table = new UINode("Table", "table", MapProps.of("columns", List.of(col)));
            var wrapper = ctx.render(table);
            Label firstCell = findLabelWithText(wrapper, "row");
            assertNotNull(firstCell);
            assertNotNull(findLabelWithText(wrapper, "1 / 2"));

            for (int i = 0; i < 15; i++) data.add("extra-" + i);
            ctx.render(table);
            assertSame(firstCell, findLabelWithText(wrapper, "row"),
                    "Adding rows to later pages must not rebuild page 0 cells");
            assertNotNull(findLabelWithText(wrapper, "1 / 3"));
        });
    }

    private static <T extends Node> T findFirst(Node root, Class<T> cls) {
        if (cls.isInstance(root)) return cls.cast(root);
        if (root instanceof javafx.scene.Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = findFirst(child, cls);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** TextContent renders markdown: find it by its accessible text, or a plain Label by its text. */
    private static Node findText(Node root, String text) {
        if (root instanceof Label l && text.equals(l.getText())) return l;
        if (root.getStyleClass().contains("openui-text-content") && text.equals(root.getAccessibleText())) return root;
        if (root instanceof javafx.scene.Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Node found = findText(child, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Label findLabelWithText(Node root, String text) {
        if (root instanceof Label l && text.equals(l.getText())) return l;
        if (root instanceof javafx.scene.Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Label found = findLabelWithText(child, text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
