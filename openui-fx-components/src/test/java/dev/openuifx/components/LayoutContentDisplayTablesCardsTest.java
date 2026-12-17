package dev.openuifx.components;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ResponsiveGridPane;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Per-family behavioral tests for Layout, Content, Tables, Data Display, and Cards:
 * changed-prop updates, binding round-trips, user actions, partial/streaming, and malformed inputs.
 */
class LayoutContentDisplayTablesCardsTest {

    private static ComponentRegistry registry;
    private static final ActionRef ACT = () -> "ToAssistant(\"Go\")";

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void layoutChangedPropsModalBindingRoundTripAndSeparatorDecorativeProp() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);

            // Stack direction & wrap change recreates clean container type
            Node colStack = ctx.render(new UINode("Stack", "st", MapProps.of(
                    "direction", "column", "wrap", false, "children", List.of())));
            assertInstanceOf(VBox.class, colStack);
            Node rowStack = ctx.render(new UINode("Stack", "st", MapProps.of(
                    "direction", "row", "wrap", false, "children", List.of())));
            assertInstanceOf(HBox.class, rowStack);
            Node wrapStack = ctx.render(new UINode("Stack", "st", MapProps.of(
                    "direction", "row", "wrap", true, "children", List.of())));
            assertInstanceOf(FlowPane.class, wrapStack);

            // Separator decorative=true vs decorative=false + orientation update
            Separator sep = (Separator) ctx.render(new UINode("Separator", "sep", MapProps.of(
                    "orientation", "horizontal", "decorative", true)));
            assertEquals(Orientation.HORIZONTAL, sep.getOrientation());
            assertNull(sep.getAccessibleText());

            Separator nonDec = (Separator) ctx.render(new UINode("Separator", "sep", MapProps.of(
                    "orientation", "vertical", "decorative", false)));
            assertSame(sep, nonDec);
            assertEquals(Orientation.VERTICAL, nonDec.getOrientation());
            assertEquals("Vertical separator", nonDec.getAccessibleText());
            assertEquals("separator", nonDec.getAccessibleRoleDescription());

            // Modal open -> close binding round-trip in headless mode hides anchor
            ctx.state.put("open", true);
            UINode modal = new UINode("Modal", "m", MapProps.of(
                    "title", "Details", "open", new Binding("open"),
                    "children", List.of(new UINode("TextContent", "t", MapProps.of("text", "Body")))));
            StackPane anchor = (StackPane) ctx.render(modal);
            assertTrue(anchor.isVisible());
            assertFalse(anchor.getChildren().isEmpty());

            // Clicking close button sets $open = false and hides anchor
            Button closeBtn = findFirst(anchor, Button.class);
            assertNotNull(closeBtn);
            closeBtn.fire();
            assertEquals(Boolean.FALSE, ctx.state.get("open"));
            assertFalse(anchor.isVisible());
            assertTrue(anchor.getChildren().isEmpty());
        });
    }

    @Test
    void contentCalloutVisibilityAndDisplayTagIconUpdateInPlace() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);

            // Callout reactive visible binding
            ctx.state.put("toast", false);
            UINode callout = new UINode("Callout", "c1", MapProps.of(
                    "variant", "success", "title", "Saved", "description", "Done",
                    "visible", new Binding("toast")));
            Node calNode = ctx.render(callout);
            assertFalse(calNode.isVisible());
            ctx.state.put("toast", true);
            assertSame(calNode, ctx.render(callout));
            assertTrue(calNode.isVisible());

            // Tag renders icon when provided and falls back to dot when removed
            UINode tagWithIcon = new UINode("Tag", "tg1", MapProps.of(
                    "text", "Healthy", "variant", "success", "size", "sm",
                    "icon", new UINode("Icon", "ic1", MapProps.of("name", "circle-check"))));
            Node tagNode = ctx.render(tagWithIcon);
            assertNotNull(tagNode.lookup(".openui-icon-path"), "Tag with icon prop must render icon");
            assertNull(tagNode.lookup(".openui-tag-dot"), "Tag with icon replaces plain dot");

            UINode tagNoIcon = new UINode("Tag", "tg1", MapProps.of(
                    "text", "Idle", "variant", "neutral", "size", "lg"));
            assertSame(tagNode, ctx.render(tagNoIcon));
            assertNotNull(tagNode.lookup(".openui-tag-dot"));
            assertTrue(tagNode.getStyleClass().contains("openui-tag-lg"));
            assertTrue(tagNode.getStyleClass().contains("openui-tag-neutral"));

            // ListItem action fires on click and keyboard Enter
            Node listBlock = ctx.render(new UINode("ListBlock", "lb", MapProps.of(
                    "variant", "number",
                    "items", List.of(new UINode("ListItem", "li", MapProps.of(
                            "title", "Inspect", "actionLabel", "Open", "action", ACT))))));
            Node row = listBlock.lookup(".openui-list-item-clickable");
            assertNotNull(row);
            row.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            assertEquals(1, ctx.dispatched.size());
        });
    }

    @Test
    void tableActionListsAndEditableTableAllColumnTypesIncludingUrl() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("tblForm");

            // Table with action column containing multiple buttons per cell
            UINode tbl = new UINode("Table", "t1", MapProps.of("columns", List.of(
                    new UINode("Col", "c1", MapProps.of("label", "Item", "type", "string", "data", List.of("Alpha"))),
                    new UINode("Col", "c2", MapProps.of("label", "Actions", "type", "action", "data", List.of(
                            List.of(
                                    new UINode("Button", "b1", MapProps.of("label", "Edit", "action", ACT)),
                                    new UINode("Button", "b2", MapProps.of("label", "Delete", "action", ACT))
                            )
                    )))
            )));
            Node tblNode = ctx.render(tbl);
            List<Button> actionBtns = findAll(tblNode, Button.class).stream()
                    .filter(b -> "Edit".equals(b.getText()) || "Delete".equals(b.getText())).toList();
            assertEquals(2, actionBtns.size(), "Action column should render list of UINode buttons");
            actionBtns.get(0).fire();
            assertEquals(1, ctx.dispatched.size());

            // EditableTable with all 5 column types: text, number, date-single, select, url
            UINode editTbl = new UINode("EditableTable", "et1", MapProps.of(
                    "name", "endpoints",
                    "columns", List.of(
                            Map.of("type", "text", "key", "name", "header", "Name", "width", 140),
                            Map.of("type", "number", "key", "port", "header", "Port"),
                            Map.of("type", "date-single", "key", "added", "header", "Added"),
                            Map.of("type", "select", "key", "env", "header", "Env", "options", List.of(
                                    Map.of("value", "prod", "label", "Production"),
                                    Map.of("value", "dev", "label", "Development"))),
                            Map.of("type", "url", "key", "docs", "header", "Docs")
                    ),
                    "data", List.of(Map.of("id", "r1", "values", List.of("API", 8080, "2026-01-10", "prod", "https://openui.dev")))
            ));

            Node etNode = ctx.render(editTbl);
            TextField urlField = (TextField) etNode.lookup(".openui-input-url");
            Button openUrlBtn = (Button) etNode.lookup(".openui-url-open-btn");
            assertNotNull(urlField);
            assertNotNull(openUrlBtn);
            assertFalse(openUrlBtn.isDisable());
            openUrlBtn.fire();
            assertEquals(List.of("https://openui.dev"), ctx.openedUrls);

            // Typing disallowed scheme marks error & disables open button
            urlField.setText("javascript:alert(1)");
            assertTrue(urlField.getStyleClass().contains("openui-input-error"));
            assertTrue(openUrlBtn.isDisable());

            // Numeric & date edits write back to FormScope
            TextField numField = (TextField) etNode.lookup(".openui-inline-number");
            numField.setText("9090");
            DatePicker dp = findFirst(etNode, DatePicker.class);
            dp.setValue(LocalDate.of(2026, 2, 20));
            @SuppressWarnings("unchecked")
            ComboBox<Object> sel = (ComboBox<Object>) findFirst(etNode, ComboBox.class);
            sel.getSelectionModel().select(1);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> savedRows = (List<Map<String, Object>>) ctx.formScope.value("endpoints");
            assertNotNull(savedRows);
            assertEquals(1, savedRows.size());
            assertEquals(List.of("API", 9090.0, "2026-02-20", "dev", "javascript:alert(1)"), savedRows.get(0).get("values"));

            // Add Row & Save Changes buttons
            Button addRow = findAll(etNode, Button.class).stream().filter(b -> "+ Add Row".equals(b.getText())).findFirst().orElseThrow();
            addRow.fire();
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> afterAdd = (List<Map<String, Object>>) ctx.formScope.value("endpoints");
            assertEquals(2, afterAdd.size());
        });
    }

    @Test
    void cardsMetricSubtextColorsResponsivePropAndMalformedFallback() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);

            // Text / BoldText metric subtext positive (+) vs negative (-)
            Node posNode = ctx.render(new UINode("BoldText", "bt1", MapProps.of(
                    "variant", "number", "value", "$48,200", "subtext", "+8.1%", "subtextVariant", "metric")));
            Label posSub = (Label) posNode.lookup(".openui-inline-subtext");
            assertTrue(posSub.getStyleClass().contains("openui-metric-positive"));
            assertFalse(posSub.getStyleClass().contains("openui-metric-negative"));

            Node negNode = ctx.render(new UINode("BoldText", "bt1", MapProps.of(
                    "variant", "number", "value", "$41,000", "subtext", "-3.4%", "subtextVariant", "metric")));
            assertSame(posNode, negNode);
            assertTrue(posSub.getStyleClass().contains("openui-metric-negative"));
            assertFalse(posSub.getStyleClass().contains("openui-metric-positive"));

            // CardBlock responsive=false sets fixed columns on ResponsiveGridPane
            UINode item1 = new UINode("SnippetCardItem", "s1", MapProps.of(
                    "lhs", new UINode("IconText", "it1", MapProps.of("title", "A")),
                    "rhs", new UINode("Text", "tx1", MapProps.of("value", "1"))));
            UINode item2 = new UINode("SnippetCardItem", "s2", MapProps.of(
                    "lhs", new UINode("IconText", "it2", MapProps.of("title", "B")),
                    "rhs", new UINode("Text", "tx2", MapProps.of("value", "2"))));
            Node fixedBlock = ctx.render(new UINode("SnippetCardBlock", "sb", MapProps.of(
                    "items", List.of(item1, item2), "responsive", false, "action", ACT)));
            ResponsiveGridPane rgp = findFirst(fixedBlock, ResponsiveGridPane.class);
            assertNotNull(rgp);
            assertEquals(2, rgp.getFixedColumns());

            // Switching responsive -> true clears fixedColumns
            ctx.render(new UINode("SnippetCardBlock", "sb", MapProps.of(
                    "items", List.of(item1, item2), "responsive", true)));
            assertEquals(0, rgp.getFixedColumns());

            // Malformed inputs across families do not throw
            for (UINode bad : List.of(
                    new UINode("Tabs", "bad1", MapProps.of("items", "not-a-list")),
                    new UINode("Accordion", "bad2", MapProps.of("items", List.of("bad-item"))),
                    new UINode("ImageGallery", "bad3", MapProps.of("images", List.of("not-a-map"))),
                    new UINode("Table", "bad4", MapProps.of("columns", List.of("bad-col"))),
                    new UINode("EditableTable", "bad5", MapProps.of("columns", "bad", "data", "bad")),
                    new UINode("EntityList", "bad6", MapProps.of("rows", List.of("bad"), "header", "bad")),
                    new UINode("CompositeCardBlock", "bad7", MapProps.of("items", List.of(), "gap", "not-a-gap")),
                    new UINode("MetricIndicatorInline", "bad8", MapProps.of("value", 123, "trend", "not-a-map"))
            )) {
                assertNotNull(assertDoesNotThrow(() -> ctx.render(bad), "Should not throw for " + bad.type()));
            }
        });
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
