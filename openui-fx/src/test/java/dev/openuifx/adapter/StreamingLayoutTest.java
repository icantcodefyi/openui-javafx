package dev.openuifx.adapter;

import dev.openuifx.*;
import dev.openuifx.api.*;
import org.junit.jupiter.api.Test;
import dev.openuifx.components.*;
import dev.openuifx.components.support.ViewportVBox;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class StreamingLayoutTest {
    private OpenUIView view(boolean chat) {
        return chat ? new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry())
                : new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    }

    private String root(String type, String mode) {
        return "root = " + type + "([f, t], " + (type.equals("Card") ? "\"card\", " : "")
                + (mode.startsWith("wrap") ? "\"" + mode.substring(5) + "\", \"m\", \"start\", \"start\", true" : "\"" + mode + "\"") + ")\n";
    }

    @ParameterizedTest
    @ValueSource(strings = {"Stack", "Card"})
    void flip(String type) throws Exception {
        fx(() -> {
            var stage = new Stage();
            try {
                for (boolean patch : List.of(true, false)) {
                    var v = view(false);
                    stage.setScene(new Scene(new ScrollPane(v), 500, 300));
                    stage.show();
                    v.push(root(type, "column") + """
                            f = Form("f", Buttons([]), [FormControl("Name", Input("n", "Name", "text"))])
                            t = TextContent("Hello")
                            """);
                    if (patch) v.finish();
                    v.flush();
                    v.getScene().getRoot().applyCss();
                    v.getScene().getRoot().layout();
                    var field = (TextField) v.lookup(".text-field");
                    field.requestFocus();
                    for (String mode : List.of("row", "wrap-row", "wrap-column", "column", "wrap-column", "wrap-row", "row", "column", "row")) {
                        if (patch) v.applyPatch(root(type, mode));
                        else v.push(root(type, mode));
                        v.flush();
                        assertSame(field, v.lookup(".text-field"), mode);
                        assertSame(field, v.getScene().getFocusOwner());
                        var box = (Parent) v.lookup(type.equals("Stack") ? ".openui-stack" : ".openui-card-inner");
                        assertTrue(switch (mode) {
                            case "row" -> box instanceof HBox;
                            case "wrap-row", "wrap-column" -> box instanceof FlowPane flow
                                    && flow.getOrientation().name().equals(mode.equals("wrap-row") ? "HORIZONTAL" : "VERTICAL");
                            default -> box instanceof ViewportVBox;
                        }, mode);
                        assertEquals(2, box.getChildrenUnmodifiable().size());
                    }
                    v.finish();
                    v.flush();
                    assertSame(field, v.lookup(".text-field"));
                    assertSame(field, v.getScene().getFocusOwner());
                    assertInstanceOf(HBox.class, v.lookup(type.equals("Stack") ? ".openui-stack" : ".openui-card-inner"));
                }
            } finally {
                stage.close();
            }
        });
    }

    @Test void detachedViewportCannotReclaimChildren() throws Exception {
        fx(() -> {
            var column = new ViewportVBox();
            var host = new VBox(column);
            var field = new TextField();
            column.setLogicalChildren(List.of(field));
            host.getChildren().clear();
            var row = new HBox(field);
            column.setAllowVirtualize(false);
            assertSame(row, field.getParent());
            host.getChildren().add(column);
            assertSame(row, field.getParent());
            assertTrue(column.getLogicalChildren().isEmpty());
        });
    }

    private String items(String type, String content) {
        String item = type.equals("Tabs") ? "TabItem" : "AccordionItem";
        return """
                root = Stack([t])
                t = %s([t1, t2])
                t1 = %s("one", "One", [TextContent("A")])
                t2 = %s(v2, "Two", [%s])
                v2 = "de""".formatted(type, item, item, content);
    }

    private Node second(OpenUIView v, String type) {
        return new ArrayList<>(v.lookupAll(type.equals("Tabs") ? ".openui-tab-trigger" : ".openui-accordion-trigger")).get(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Tabs", "Accordion"})
    void selection(String type) throws Exception {
        fx(() -> {
            var v = view(false);
            v.push(items(type, "TextContent(\"B\")"));
            v.flush();
            second(v, type).executeAccessibleAction(AccessibleAction.FIRE);
            v.push("tails\"");
            v.flush();
            assertTrue(second(v, type).getStyleClass().contains(type.equals("Tabs")
                    ? "openui-tab-trigger-active" : "openui-accordion-trigger-open"));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"Tabs", "Accordion"})
    void lazyBudget(String type) throws Exception {
        fx(() -> {
            var v = view(false);
            var src = new StringBuilder(items(type, "n0") + "tails\"\n");
            for (int i = 0; i < 15; i++) src.append("n%d = Stack([n%d, n%d])\n".formatted(i, i + 1, i + 1));
            v.setText(src + "n15 = TextContent(\"Leaf\")");
            v.flush();
            second(v, type).executeAccessibleAction(AccessibleAction.FIRE);
            assertEquals(1, v.lookupAll(".openui-render-limit").size());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"Tabs", "Accordion"})
    void lazyDepth(String type) throws Exception {
        fx(() -> {
            var registry = StandardComponents.createRegistry();
            registry.register("Card", new FxComponent() {
                int calls;
                public Node create(UINode node, RenderContext ctx) {
                    if (++calls > Reconciler.MAX_DEPTH) return new Label("too deep");
                    return ctx.render(new UINode("Card", node.key() + ".c", node.props()));
                }
                public boolean update(Node existing, UINode node, RenderContext ctx) { return false; }
            });
            var v = new OpenUIView(StandardLibrary.load(), registry);
            v.setText(items(type, "Card([])") + "tails\"");
            v.flush();
            second(v, type).executeAccessibleAction(AccessibleAction.FIRE);
            assertNotNull(v.lookup(".openui-render-limit"));
        });
    }

    @Test void lateSection() throws Exception {
        fx(() -> {
            var v = view(true);
            v.push("""
                    root = Card([secs])
                    secs = SectionBlock([s1, s2])
                    s2 = SectionItem("sec2", "Second", [TextContent("B")])
                    """);
            v.flush();
            var toggle = (ToggleButton) v.lookup(".openui-accordion-trigger");
            if (toggle.isSelected()) toggle.fire();
            toggle.fire();
            v.push("s1 = SectionItem(\"sec1\", \"First\", [TextContent(\"A\")])");
            v.flush();
            assertEquals(List.of(false, true), v.lookupAll(".openui-accordion-trigger").stream()
                    .map(n -> ((ToggleButton)n).isSelected()).toList());
        });
    }

    @Test void chatViewport() throws Exception {
        fx(() -> {
            var v = view(true);
            v.setText("root = Card([" + String.join(",", Collections.nCopies(500, "TextContent(\"A\")")) + "])");
            v.flush();
            var box = (VBox) v.lookup(".openui-card");
            var content = assertInstanceOf(ViewportVBox.class, box.getChildren().get(0));
            assertEquals(500, content.getLogicalChildren().size());
            var pane = new ScrollPane(v);
            new Scene(pane, 500, 300);
            pane.resize(500, 300);
            for (double position : List.of(0.0, 0.5, 1.0)) {
                pane.setVvalue(position);
                pane.applyCss();
                pane.layout();
            }
            assertTrue(content.getChildren().size() < 100);
            assertTrue(content.getChildren().contains(content.getLogicalChildren().get(499)));
        });
    }
}
