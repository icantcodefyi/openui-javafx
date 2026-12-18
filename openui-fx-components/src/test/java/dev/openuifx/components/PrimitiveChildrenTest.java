package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * §3.2: in a component position strings, numbers and booleans render as text and null renders
 * nothing. The TypeScript renderer's renderDeep does this for every slot whose schema lets the
 * values through, which in the standard library is Stack's {@code children: any[]}.
 */
class PrimitiveChildrenTest {

    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        return view;
    }

    private static List<Node> children(OpenUIView view) {
        view.applyCss();
        return assertInstanceOf(ViewportVBox.class, view.lookup(".openui-stack"), () -> "no Stack " + view.getErrors())
                .getLogicalChildren();
    }

    /** Label text for a primitive, accessible text for a component. */
    private static List<String> texts(OpenUIView view) {
        return children(view).stream().map(n -> n instanceof Label l ? "text:" + l.getText()
                : n.getStyleClass().contains("openui-pending-slot") ? "pending" : n.getAccessibleText()).toList();
    }

    private static List<String> render(String source) {
        var result = new Object() { List<String> texts; };
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.setText(source);
            view.flush();
            result.texts = texts(view);
            assertEquals(List.of(), view.getErrors(), source);
        });
        return result.texts;
    }

    @Test void primitivesRenderAsTextAndNullRendersNothing() {
        assertEquals(List.of("text:Hello", "text:42", "text:true"), render("root = Stack([\"Hello\", 42, true])"));
        // Number::toString and String(boolean), as the TypeScript renderer formats them.
        assertEquals(List.of("text:false", "text:1.5", "text:0", "text:-3", "text:1e+21", "text:0.000001", "text:1e-7"),
                render("root = Stack([null, false, 1.5, -0, -3, 1e21, 0.000001, 1e-7, null])"));
    }

    @Test void mixedArraysKeepEveryEntryInOrder() {
        assertEquals(List.of("text:Total", "x", "text:3", "y"),
                render("root = Stack([\"Total\", TextContent(\"x\"), 3, t])\nt = TextContent(\"y\")"));
        // Nested arrays render their entries in place, as React renders a nested array.
        assertEquals(List.of("text:a", "text:b", "x", "text:c"),
                render("root = Stack([[\"a\", \"b\"], TextContent(\"x\"), [[\"c\"], null]])"));
    }

    @Test void ternariesAndReferencesProducePrimitives() {
        assertEquals(List.of("text:yes", "text:7", "x"),
                render("$on = true\nn = 7\nroot = Stack([$on ? \"yes\" : TextContent(\"no\"), $on ? n : null, "
                        + "$on ? TextContent(\"x\") : 1, $on ? null : 2])"));
        assertEquals(List.of("text:Count 2"), render("root = Stack([\"Count \" + @Count([1, 2])])"));
    }

    @Test void componentOnlySlotsStillRejectPrimitives() {
        // §8.4: Card's children are a union of components, so data there is a type-mismatch and left out.
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.setText("root = Card([\"Hello\", 42, TextContent(\"x\")])");
            view.finish();
            view.flush();
            view.applyCss();
            assertNull(view.lookup(".openui-primitive-text"));
            assertEquals(List.of("type-mismatch", "type-mismatch"),
                    view.getErrors().stream().map(e -> e.getCode().getWire()).toList());
        });
    }

    @Test void hostsCanDrawPrimitivesThemselves() {
        FxTestSupport.runOnFxAndWait(() -> {
            var registry = StandardComponents.createRegistry().register(UINode.TEXT, new FxComponent() {
                public Node create(UINode node, RenderContext ctx) {
                    var label = new Label();
                    update(label, node, ctx);
                    return label;
                }
                public boolean update(Node existing, UINode node, RenderContext ctx) {
                    ((Label) existing).setText("<" + node.props().string("text") + ">");
                    return true;
                }
            });
            var view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view, 640, 480);
            view.setText("root = Stack([\"a\", 1])");
            view.flush();
            assertEquals(List.of("text:<a>", "text:<1>"), texts(view));
        });
    }

    @Test void dataSlotsStillReadOnlyComponents() {
        // children() is what containers read as data, such as chart labels, so it keeps only components.
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.setText("root = Stack([PieChart([\"Done\", \"Left\"], [6, 4])])");
            view.flush();
            view.applyCss();
            var chart = view.lookup(".openui-chart-container");
            assertNotNull(chart, () -> "no chart " + view.getErrors());
            assertTrue(chart.getAccessibleText().contains("Done"), chart.getAccessibleText());
        });
    }

    @Test void streamedPrimitivesKeepTheirNodes() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.push("root = Stack([\"Hel");
            view.flush();
            assertEquals(List.of("text:Hel"), texts(view));
            Node first = children(view).get(0);

            view.push("lo\", 4");
            view.flush();
            // A number shows once its item ends: 4 may still become 42.
            assertEquals(List.of("text:Hello"), texts(view));
            assertSame(first, children(view).get(0));

            view.push("2, TextContent(\"x\"), tr");
            view.flush();
            Node second = children(view).get(1);
            // A reference still streaming in is unresolved and left out (§2.3), with no placeholder (§4 rule 5).
            assertEquals(List.of("text:Hello", "text:42", "x"), texts(view));
            assertSame(first, children(view).get(0));
            assertSame(second, children(view).get(1));

            view.push("ue, null])");
            view.finish();
            view.flush();
            assertEquals(List.of("text:Hello", "text:42", "x", "text:true"), texts(view));
            assertSame(first, children(view).get(0));
            assertSame(second, children(view).get(1));
            assertEquals(List.of(), view.getErrors());
        });
    }
}
