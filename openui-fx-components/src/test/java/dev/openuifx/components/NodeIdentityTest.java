package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.collections.ListChangeListener;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for node identity: a streamed frame must patch the scene graph in place,
 * so the focused control keeps focus and unchanged children stay the same instances.
 */
class NodeIdentityTest {

    private static final ActionRef ACTION = () -> "ToAssistant(\"Go\")";
    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    private static UINode ui(String type, String key, Object... kv) {
        return new UINode(type, key, MapProps.of(kv));
    }

    /** Shows {@code root} in a real Stage so focus is meaningful, then closes it. */
    private static void shown(Parent root, Consumer<Scene> body) {
        Stage stage = new Stage();
        Scene scene = new Scene(new ScrollPane(root), 640, 480);
        stage.setScene(scene);
        stage.show();
        try {
            body.accept(scene);
        } finally {
            stage.close();
        }
    }

    private static void press(Node node, KeyCode code) {
        Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    // ── ComponentSupport.reconcileNodes ──────────────────────────────────────

    @Test
    void reconcileNodesInsertsAroundFocusedNodeWithoutDetachingIt() {
        FxTestSupport.runOnFxAndWait(() -> {
            TextField a = new TextField("a"), b = new TextField("b"), c = new TextField("c");
            Label x = new Label("x"), y = new Label("y");
            HBox box = new HBox(a, b, c);
            shown(box, scene -> {
                b.requestFocus();
                assertSame(b, scene.getFocusOwner());
                List<Node> removed = new ArrayList<>();
                box.getChildren().addListener((ListChangeListener<Node>) ch -> {
                    while (ch.next()) removed.addAll(ch.getRemoved());
                });

                ComponentSupport.reconcileNodes(box.getChildren(), List.of(x, a, b, y));

                assertEquals(List.of(x, a, b, y), box.getChildren());
                assertEquals(List.of(c), removed, "Only the dropped node may leave the parent");
                assertSame(b, scene.getFocusOwner());
                assertSame(scene, b.getScene());
            });
        });
    }

    @Test
    void reconcileNodesMovesOnlyNodesOutsideTheLongestOrderedRun() {
        FxTestSupport.runOnFxAndWait(() -> {
            Label a = new Label("a"), b = new Label("b"), c = new Label("c"), d = new Label("d");
            HBox box = new HBox(a, b, c, d);
            List<Node> removed = new ArrayList<>();
            box.getChildren().addListener((ListChangeListener<Node>) ch -> {
                while (ch.next()) removed.addAll(ch.getRemoved());
            });

            ComponentSupport.reconcileNodes(box.getChildren(), List.of(d, a, b, c));
            assertEquals(List.of(d, a, b, c), box.getChildren());
            assertEquals(List.of(d), removed, "a, b, c keep their order and must stay attached");

            removed.clear();
            ComponentSupport.reconcileNodes(box.getChildren(), List.of(d, a, b, c));
            assertTrue(removed.isEmpty(), "An unchanged list must not be touched");
        });
    }

    // ── Stack: a sibling resolving before the focused input ──────────────────

    @Test
    void stackKeepsFocusedInputAttachedWhenEarlierSiblingResolves() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            shown(view, scene -> {
                try {
                    view.push("root = Stack([banner, inp])\ninp = Input(\"q\", \"Query\")\n");
                    view.flush();
                    TextField input = findFirst(view, TextField.class);
                    assertNotNull(input, "input must render before banner resolves");
                    Parent parent = input.getParent();
                    input.requestFocus();
                    input.setText("typing");
                    input.positionCaret(3);
                    assertSame(input, scene.getFocusOwner());

                    List<Node> removed = new ArrayList<>();
                    parent.getChildrenUnmodifiable().addListener((ListChangeListener<Node>) ch -> {
                        while (ch.next()) removed.addAll(ch.getRemoved());
                    });
                    view.push("banner = TextContent(\"Heads up\")\n");
                    view.flush();

                    assertSame(input, findFirst(view, TextField.class));
                    assertSame(parent, input.getParent());
                    assertFalse(removed.contains(input), "The focused input was detached");
                    assertSame(scene, input.getScene());
                    assertSame(input, scene.getFocusOwner());
                    assertEquals("typing", input.getText());
                    assertEquals(3, input.getCaretPosition());
                    Node banner = ancestorIn(parent, findText(view, "Heads up"));
                    assertEquals(0, parent.getChildrenUnmodifiable().indexOf(banner), "banner renders first");
                } finally {
                    view.reset();
                    view.flush();
                }
            });
        });
    }

    // ── Chips / OptionCards: Space keeps the same focused node ───────────────

    @Test
    void chipsToggleWithSpaceKeepsSameFocusedChipAcrossUpdates() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("f");
            UINode chips = ui("Chips", "chips", "name", "filters", "type", "multiple", "items", List.of(
                    ui("ChipItem", "c1", "value", "fast", "label", "Direct"),
                    ui("ChipItem", "c2", "value", "bag", "label", "Free bag")));
            Pane pane = (Pane) ctx.render(chips);
            shown(pane, scene -> {
                Node first = pane.getChildren().get(0);
                Node second = pane.getChildren().get(1);
                first.requestFocus();
                assertSame(first, scene.getFocusOwner());

                press(first, KeyCode.SPACE);
                assertSame(first, pane.getChildren().get(0), "Space must not replace the chip");
                assertSame(first, scene.getFocusOwner());
                assertTrue(first.getStyleClass().contains("openui-chip-selected"));
                assertEquals(List.of("fast"), ctx.formScope.values.get("filters"));

                // The next streamed frame (the reconciler calls update) keeps the same chips.
                assertSame(pane, ctx.render(chips));
                assertSame(first, pane.getChildren().get(0));
                assertSame(second, pane.getChildren().get(1));
                assertSame(first, scene.getFocusOwner());
                assertTrue(first.getStyleClass().contains("openui-chip-selected"));

                press(first, KeyCode.SPACE);
                assertFalse(first.getStyleClass().contains("openui-chip-selected"));
                assertSame(first, scene.getFocusOwner());

                // Appending an item keeps the existing chips in place.
                UINode grown = ui("Chips", "chips", "name", "filters", "type", "multiple", "items", List.of(
                        ui("ChipItem", "c1", "value", "fast", "label", "Direct"),
                        ui("ChipItem", "c2", "value", "bag", "label", "Free bag"),
                        ui("ChipItem", "c3", "value", "wifi", "label", "Wi-Fi")));
                ctx.render(grown);
                assertEquals(3, pane.getChildren().size());
                assertSame(first, pane.getChildren().get(0));
                assertSame(second, pane.getChildren().get(1));
                assertSame(first, scene.getFocusOwner());
            });
        });
    }

    @Test
    void optionCardsToggleWithSpaceKeepsSameFocusedCardAcrossUpdates() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("f");
            UINode cards = ui("OptionCards", "cards", "name", "cabin", "type", "single", "items", List.of(
                    ui("OptionCard", "o1", "value", "economy", "title", "Economy", "subtitle", "Standard"),
                    ui("OptionCard", "o2", "value", "business", "title", "Business", "subtitle", "Lie-flat")));
            Pane pane = (Pane) ctx.render(cards);
            shown(pane, scene -> {
                Node economy = pane.getChildren().get(0);
                Node business = pane.getChildren().get(1);
                business.requestFocus();
                press(business, KeyCode.SPACE);

                assertSame(business, pane.getChildren().get(1));
                assertSame(business, scene.getFocusOwner());
                assertTrue(business.getStyleClass().contains("openui-option-card-selected"));
                assertEquals("business", ctx.formScope.values.get("cabin"));

                ctx.render(cards);
                assertSame(economy, pane.getChildren().get(0));
                assertSame(business, pane.getChildren().get(1));
                assertSame(business, scene.getFocusOwner());

                press(economy, KeyCode.SPACE);
                assertTrue(economy.getStyleClass().contains("openui-option-card-selected"));
                assertFalse(business.getStyleClass().contains("openui-option-card-selected"));
                assertSame(economy, pane.getChildren().get(0));
            });
        });
    }

    // ── Carousel ─────────────────────────────────────────────────────────────

    @Test
    void carouselKeepsSlidesAndTheirContentAcrossUpdates() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            ctx.streaming = true;
            UINode text = ui("TextContent", "t1", "text", "Slide one");
            UINode button = ui("Button", "b1", "label", "Book", "action", ACTION);
            Node wrapper = ctx.render(ui("Carousel", "car", "children", List.of(List.of(text), List.of(button))));
            HBox track = (HBox) wrapper.getProperties().get("openui.carousel.track");
            List<Node> slides = List.copyOf(track.getChildren());
            Node textNode = ((VBox) slides.get(0)).getChildren().get(0);

            ctx.render(ui("Carousel", "car", "children", List.of(List.of(text), List.of(button),
                    List.of(ui("TextContent", "t3", "text", "Slide three")))));

            assertEquals(3, track.getChildren().size());
            assertSame(slides.get(0), track.getChildren().get(0));
            assertSame(slides.get(1), track.getChildren().get(1));
            assertSame(textNode, ((VBox) slides.get(0)).getChildren().get(0));
            assertEquals("slide 1 of 3", slides.get(0).getAccessibleRoleDescription());
        });
    }

    // ── Read-only Table with component cells ─────────────────────────────────

    @Test
    void tableWithComponentCellsKeepsCellWrappersAndFocusedButton() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            ctx.streaming = false;
            UINode go1 = ui("Button", "go1", "label", "Open", "action", ACTION);
            UINode go2 = ui("Button", "go2", "label", "Open", "action", ACTION);
            java.util.function.Function<List<Object>, UINode> table = names -> ui("Table", "tbl", "columns", List.of(
                    ui("Col", "c1", "label", "Service", "data", names, "type", "string"),
                    ui("Col", "c2", "label", "Action", "data", List.of(go1, go2), "type", "action")));
            VBox wrapper = (VBox) ctx.render(table.apply(List.of("api", "web")));
            GridPane grid = (GridPane) wrapper.lookup(".openui-table-grid");
            shown(wrapper, scene -> {
                List<Node> cells = List.copyOf(grid.getChildren());
                Button button = (Button) grid.lookup(".openui-table-cell-action").lookup(".button");
                assertNotNull(button);
                button.requestFocus();
                assertSame(button, scene.getFocusOwner());
                List<Node> removed = new ArrayList<>();
                grid.getChildren().addListener((ListChangeListener<Node>) ch -> {
                    while (ch.next()) removed.addAll(ch.getRemoved());
                });

                ctx.render(table.apply(List.of("api", "web")));
                ctx.render(table.apply(List.of("api-gw", "web")));

                assertTrue(removed.isEmpty(), "Cell wrappers were replaced: " + removed);
                assertEquals(cells, grid.getChildren());
                assertSame(scene, button.getScene());
                assertSame(button, scene.getFocusOwner());
                assertNotNull(findLabel(grid, "api-gw"));
            });
        });
    }

    // ── ImageGallery ─────────────────────────────────────────────────────────

    @Test
    void imageGalleryKeepsTilesAndFocusAcrossUpdates() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            Pane grid = (Pane) ctx.render(ui("ImageGallery", "gal", "images", List.of(
                    Map.of("src", "", "alt", "One"), Map.of("src", "", "alt", "Two"))));
            shown(grid, scene -> {
                Node first = grid.getChildren().get(0);
                Node second = grid.getChildren().get(1);
                Node frame = ((VBox) first).getChildren().get(0);
                second.requestFocus();

                ctx.render(ui("ImageGallery", "gal", "images", List.of(
                        Map.of("src", "", "alt", "One"), Map.of("src", "", "alt", "Two, renamed"),
                        Map.of("src", "", "alt", "Three"))));

                assertEquals(3, grid.getChildren().size());
                assertSame(first, grid.getChildren().get(0));
                assertSame(second, grid.getChildren().get(1));
                assertSame(frame, ((VBox) first).getChildren().get(0));
                assertSame(second, scene.getFocusOwner());
                assertEquals("Two, renamed", second.getAccessibleText());
            });
        });
    }

    // ── Display: TagBlock, EntityList, ListBlock ─────────────────────────────

    @Test
    void tagBlockAndEntityListPatchRowsInPlace() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            Pane tags = (Pane) ctx.render(ui("TagBlock", "tags", "tags", List.of("JavaFX", "OpenUI"), "size", "sm"));
            List<Node> pills = List.copyOf(tags.getChildren());
            ctx.render(ui("TagBlock", "tags", "tags", List.of("JavaFX", "OpenUI", "Native"), "size", "md"));
            assertEquals(3, tags.getChildren().size());
            assertSame(pills.get(0), tags.getChildren().get(0));
            assertSame(pills.get(1), tags.getChildren().get(1));
            assertTrue(pills.get(0).getStyleClass().contains("openui-tag-md"));
            assertFalse(pills.get(0).getStyleClass().contains("openui-tag-sm"));

            Map<String, Object> header = Map.of("left", "Metric", "right", "Value");
            Pane list = (Pane) ctx.render(ui("EntityList", "ents", "header", header,
                    "rows", List.of(Map.of("left", "Uptime", "right", "99%"))));
            List<Node> rows = List.copyOf(list.getChildren());
            assertTrue(rows.get(1).getStyleClass().contains("openui-entity-row-last"));
            ctx.render(ui("EntityList", "ents", "header", header, "rows", List.of(
                    Map.of("left", "Uptime", "right", "99.9%"), Map.of("left", "Errors", "right", "3"))));
            assertEquals(3, list.getChildren().size());
            assertSame(rows.get(0), list.getChildren().get(0));
            assertSame(rows.get(1), list.getChildren().get(1));
            assertFalse(rows.get(1).getStyleClass().contains("openui-entity-row-last"));
            assertTrue(list.getChildren().get(2).getStyleClass().contains("openui-entity-row-last"));
            assertNotNull(findLabel(list, "99.9%"));
        });
    }

    @Test
    void listBlockKeepsClickableRowsAndFocusAcrossUpdates() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            UINode first = ui("ListItem", "l1", "title", "First", "subtitle", "Sub", "actionLabel", "Go", "action", ACTION);
            Pane block = (Pane) ctx.render(ui("ListBlock", "lb", "items", List.of(first), "variant", "number"));
            shown(block, scene -> {
                Node row = block.getChildren().get(0);
                List<Node> parts = List.copyOf(((Pane) row).getChildren());
                row.requestFocus();
                assertSame(row, scene.getFocusOwner());

                ctx.render(ui("ListBlock", "lb", "items", List.of(first,
                        ui("ListItem", "l2", "title", "Second", "action", ACTION)), "variant", "number"));

                assertEquals(2, block.getChildren().size());
                assertSame(row, block.getChildren().get(0));
                assertEquals(parts, ((Pane) row).getChildren());
                assertSame(row, scene.getFocusOwner());
                press(row, KeyCode.SPACE);
                assertEquals(1, ctx.dispatched.size());
            });
        });
    }

    // ── Cards ────────────────────────────────────────────────────────────────

    @Test
    void cardItemsKeepFooterButtonAndInlineBlocksAcrossUpdates() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            UINode icon = ui("Icon", "ic", "name", "rocket");
            UINode iconText = ui("IconText", "it", "icon", icon, "title", "Latency", "subtitle", "p95");
            UINode metric = ui("MetricIndicatorWithStrikethrough", "ms", "value", "$199", "previousValue", "$249",
                    "trend", Map.of("direction", "down", "value", 20));
            UINode btn = ui("Button", "buy", "label", "Buy", "action", ACTION);
            Map<String, Object> footer = new LinkedHashMap<>();
            footer.put("price", metric);
            footer.put("button", btn);
            UINode card = ui("CompositeCardItem", "cc", "header", iconText, "body", List.of(), "footer", footer);
            VBox tile = (VBox) ctx.render(card);
            shown(tile, scene -> {
                Button buy = (Button) tile.lookup(".button");
                buy.requestFocus();
                assertSame(buy, scene.getFocusOwner());
                List<Node> tileKids = List.copyOf(tile.getChildren());
                Node header = tileKids.get(0);
                List<Node> headerKids = List.copyOf(((Pane) header).getChildren());
                Node metricNode = ctx.render(metric);
                List<Node> metricKids = List.copyOf(((Pane) metricNode).getChildren());

                ctx.render(ui("MetricIndicatorWithStrikethrough", "ms", "value", "$189", "previousValue", "$249",
                        "trend", Map.of("direction", "down", "value", 24)));
                ctx.render(ui("IconText", "it", "icon", icon, "title", "Latency", "subtitle", "p99"));
                assertEquals(headerKids, ((Pane) header).getChildren());
                assertNotNull(findLabel(header, "p99"));
                ctx.render(card);

                assertEquals(tileKids, tile.getChildren());
                assertEquals(headerKids, ((Pane) header).getChildren());
                assertEquals(metricKids, ((Pane) metricNode).getChildren());
                assertSame(buy, tile.lookup(".button"));
                assertSame(buy, scene.getFocusOwner());
                assertNotNull(findLabel(tile, "p95"));
            });
        });
    }

    @Test
    void visualCardItemKeepsMediaAndTagOverlay() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            UINode tag = ui("Tag", "tg", "text", "New", "variant", "success");
            UINode body = ui("TextContent", "bd", "text", "Kyoto");
            UINode card = ui("VisualCardItem", "v", "body", body, "tag", tag, "bgImageSrc", "", "bgImageAlt", "Photo");
            VBox tile = (VBox) ctx.render(card);
            StackPane media = (StackPane) tile.getChildren().get(0);
            Node tagNode = ctx.render(tag);
            assertSame(media, tagNode.getParent());

            ctx.render(card);
            ctx.render(ui("VisualCardItem", "v", "body", body, "tag", tag, "bgImageSrc", "", "bgImageAlt", "Temple"));

            assertSame(media, tile.getChildren().get(0));
            assertSame(media, tagNode.getParent());
            assertSame(tagNode, media.getChildren().get(media.getChildren().size() - 1));
            assertEquals(1, media.getChildren().stream().filter(n -> n == tagNode).count());

            ctx.render(ui("VisualCardItem", "v", "body", body, "bgImageSrc", "", "bgImageAlt", "Temple"));
            assertNull(tagNode.getParent(), "A removed tag must leave the media frame");
        });
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static <T extends Node> T findFirst(Node root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = findFirst(child, type);
                if (found != null) return found;
            }
        }
        if (root instanceof ScrollPane sp && sp.getContent() != null) return findFirst(sp.getContent(), type);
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

    private static Label findLabel(Node root, String text) {
        if (root instanceof Label l && text.equals(l.getText())) return l;
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Label found = findLabel(child, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Node ancestorIn(Parent parent, Node node) {
        Node current = node;
        while (current != null && current.getParent() != parent) current = current.getParent();
        return current;
    }
}
