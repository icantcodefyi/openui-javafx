package dev.openuifx.components.matrix;

import dev.openuifx.components.support.ViewportVBox;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** Stack, Tabs, TabItem, Accordion, AccordionItem, Steps, StepsItem, Carousel, Separator, Modal. */
final class LayoutCases {
    private LayoutCases() {}

    static final List<String> GAPS = List.of("none", "xs", "s", "m", "l", "xl", "2xl");
    static final Map<String, Double> GAP_PX = Map.of(
            "none", 0.0, "xs", 4.0, "s", 8.0, "m", 12.0, "l", 16.0, "xl", 24.0, "2xl", 32.0);

    static List<Node> flexChildren(Pane pane) {
        return pane instanceof ViewportVBox v ? v.getLogicalChildren() : pane.getChildren();
    }

    static long spacers(Pane pane) {
        return flexChildren(pane).stream().filter(n -> n.getClass() == Region.class).count();
    }

    static double spacing(Pane pane) {
        if (pane instanceof HBox h) return h.getSpacing();
        if (pane instanceof VBox v) return v.getSpacing();
        return ((FlowPane) pane).getHgap();
    }

    static Pos alignment(Pane pane) {
        if (pane instanceof HBox h) return h.getAlignment();
        if (pane instanceof VBox v) return v.getAlignment();
        return ((FlowPane) pane).getAlignment();
    }

    /**
     * Flex props shared by Stack and Card. {@code flex} returns the pane that lays out children.
     */
    static void flexCases(Matrix.Fixture f, java.util.function.Function<Node, Pane> flex, boolean rebuildsOnShape) {
        var direction = f.prop("direction")
                .is(q("row"), (n, r) -> assertInstanceOf(HBox.class, flex.apply(n)))
                .is(q("column"), (n, r) -> assertInstanceOf(VBox.class, flex.apply(n)));
        if (rebuildsOnShape) direction.rebuilds("A row is an HBox and a column a VBox, so the pane is replaced.");
        f.enums("gap", v -> (n, r) -> assertEquals(GAP_PX.get(v), spacing(flex.apply(n)), v));
        f.enums("align", v -> (n, r) -> {
            VBox column = (VBox) flex.apply(n);
            Pos expected = switch (v) {
                case "center" -> Pos.TOP_CENTER;
                case "end" -> Pos.TOP_RIGHT;
                default -> Pos.TOP_LEFT;
            };
            assertEquals(expected, column.getAlignment(), v);
            assertEquals(v.equals("stretch"), column.isFillWidth(), "fillWidth for " + v);
        });
        f.enums("justify", v -> (n, r) -> {
            HBox row = (HBox) flex.apply(n);
            Pos expected = switch (v) {
                case "center" -> Pos.TOP_CENTER;
                case "end" -> Pos.TOP_RIGHT;
                default -> Pos.TOP_LEFT;
            };
            long spacers = switch (v) {
                case "between" -> 1;
                case "around", "evenly" -> 3;
                default -> 0;
            };
            assertEquals(expected, row.getAlignment(), v);
            assertEquals(spacers, spacers(row), "growing spacers for " + v);
        }).with("direction", q("row"));
        var wrap = f.prop("wrap")
                .is("true", (n, r) -> assertInstanceOf(FlowPane.class, flex.apply(n)))
                .is("false", (n, r) -> assertInstanceOf(VBox.class, flex.apply(n)));
        if (rebuildsOnShape) wrap.rebuilds("A wrapping stack is a FlowPane, so the pane is replaced.");
    }

    static List<Matrix.Fixture> fixtures() {
        var stack = new Matrix.Fixture("Stack", false)
                .arg("children", "[TextContent(\"a\"), TextContent(\"b\")]");
        stack.prop("children")
                .is("[TextContent(\"a\")]", (n, r) -> assertEquals(1, flexChildren((Pane) n).size()))
                .is("[TextContent(\"a\"), TextContent(\"b\"), TextContent(\"c\")]", (n, r) -> {
                    assertEquals(3, flexChildren((Pane) n).size());
                    textShows(n, "c");
                });
        flexCases(stack, n -> (Pane) n, true);

        var tabs = new Matrix.Fixture("Tabs", false);
        tabs.prop("items")
                .is("[TabItem(\"a\", \"Outbound\", [TextContent(\"Out\")]), TabItem(\"b\", \"Return\", [TextContent(\"Back\")])]",
                        (n, r) -> {
                            assertEquals(2, count(n, "openui-tab-trigger"));
                            textShows(n, "Outbound");
                            textShows(n, "Out");
                        })
                .is("[TabItem(\"a\", \"Outbound\", [TextContent(\"Out\")]), TabItem(\"b\", \"Return\", [TextContent(\"Back\")]), TabItem(\"c\", \"Layover\", [TextContent(\"Stop\")])]",
                        (n, r) -> {
                            assertEquals(3, count(n, "openui-tab-trigger"));
                            textShows(n, "Layover");
                        });

        var tabItem = new Matrix.Fixture("TabItem", false)
                .arg("value", q("a")).arg("trigger", q("Outbound")).arg("content", "[TextContent(\"Out\")]")
                .wrap(call -> "Tabs([" + call + ", TabItem(\"z\", \"Other\", [TextContent(\"Elsewhere\")])])");
        tabItem.prop("value")
                .is(q("a"), (n, r) -> assertEquals("a", firstTab(n).getProperties().get("openui.tab.val")))
                .is(q("b"), (n, r) -> assertEquals("b", firstTab(n).getProperties().get("openui.tab.val")));
        tabItem.prop("trigger")
                .is(q("Outbound"), (n, r) -> {
                    assertEquals("Outbound", firstTab(n).getText());
                    accessibleText(firstTab(n), "Outbound");
                })
                .is(q("Return"), (n, r) -> assertEquals("Return", firstTab(n).getText()));
        tabItem.prop("content")
                .is("[TextContent(\"Out\")]", (n, r) -> assertEquals(1, tabBody(n).getChildren().size()))
                .is("[TextContent(\"Out\"), TextContent(\"Later\")]", (n, r) -> {
                    assertEquals(2, tabBody(n).getChildren().size());
                    textShows(tabBody(n), "Later");
                });

        var accordion = new Matrix.Fixture("Accordion", false);
        accordion.prop("items")
                .is("[AccordionItem(\"a\", \"Bicycles\", [TextContent(\"Fold\")])]",
                        (n, r) -> assertEquals(1, count(n, "openui-accordion-item")))
                .is("[AccordionItem(\"a\", \"Bicycles\", [TextContent(\"Fold\")]), AccordionItem(\"b\", \"Luggage\", [TextContent(\"Racks\")])]",
                        (n, r) -> {
                            assertEquals(2, count(n, "openui-accordion-item"));
                            textShows(n, "Luggage");
                        });

        var accordionItem = new Matrix.Fixture("AccordionItem", false)
                .arg("value", q("a")).arg("trigger", q("Bicycles")).arg("content", "[TextContent(\"Fold\")]")
                .wrap(call -> "Accordion([" + call + "])");
        accordionItem.prop("value")
                .is(q("a"), (n, r) -> assertEquals("a", accordionHeader(n).getProperties().get("openui.acc.val")))
                .is(q("b"), (n, r) -> assertEquals("b", accordionHeader(n).getProperties().get("openui.acc.val")));
        accordionItem.prop("trigger")
                .is(q("Bicycles"), (n, r) -> {
                    assertEquals("Bicycles", labelText(n, "openui-accordion-title"));
                    accessibleText(accordionHeader(n), "Bicycles");
                })
                .is(q("Luggage"), (n, r) -> assertEquals("Luggage", labelText(n, "openui-accordion-title")));
        accordionItem.prop("content")
                .is("[TextContent(\"Fold\")]", (n, r) -> assertEquals(1, accordionBody(n).getChildren().size()))
                .is("[TextContent(\"Fold\"), TextContent(\"Strap\")]", (n, r) -> {
                    assertEquals(2, accordionBody(n).getChildren().size());
                    textShows(accordionBody(n), "Strap");
                });

        var steps = new Matrix.Fixture("Steps", false);
        steps.prop("items")
                .is("[StepsItem(\"Check in\", \"At reception\")]", (n, r) -> {
                    assertEquals(1, count(n, "openui-step-badge"));
                    assertEquals("01", labelText(n, "openui-step-badge"));
                })
                .is("[StepsItem(\"Check in\", \"At reception\"), StepsItem(\"Meet\", \"In the workshop\")]", (n, r) -> {
                    assertEquals(2, count(n, "openui-step-badge"));
                    textShows(n, "02");
                    textShows(n, "Meet");
                });

        var stepsItem = new Matrix.Fixture("StepsItem", false)
                .arg("title", q("Check in")).arg("details", q("At reception"))
                .wrap(call -> "Steps([" + call + "])");
        stepsItem.prop("title")
                .is(q("Check in"), (n, r) -> assertEquals("Check in", labelText(n, "openui-step-title")))
                .is(q("Meet"), (n, r) -> assertEquals("Meet", labelText(n, "openui-step-title")));
        stepsItem.prop("details")
                .is(q("At reception"), (n, r) -> textShows(Rig.styledOne(n, "openui-step-details"), "At reception"))
                .is(q("Bring **ID**"), (n, r) -> assertEquals(List.of("ID"), boldRuns(n)));

        var carousel = new Matrix.Fixture("Carousel", false)
                .arg("children", "[[TextContent(\"North\")], [TextContent(\"South\")]]");
        carousel.prop("children")
                .is("[[TextContent(\"North\")], [TextContent(\"South\")]]",
                        (n, r) -> assertEquals(2, count(n, "openui-carousel-slide")))
                .is("[[TextContent(\"North\")], [TextContent(\"South\")], [TextContent(\"West\"), TextContent(\"Ridge\")]]",
                        (n, r) -> {
                            assertEquals(3, count(n, "openui-carousel-slide"));
                            Pane third = (Pane) Rig.styled(n, "openui-carousel-slide").get(2);
                            assertEquals(2, third.getChildren().size());
                        });
        carousel.enums("variant", v -> (n, r) -> {
            for (Node slide : Rig.styled(n, "openui-carousel-slide")) {
                onlyVariant(slide, "openui-carousel-slide-", v, List.of("card", "sunk"));
            }
        });

        var separator = new Matrix.Fixture("Separator", false);
        separator.enums("orientation", v -> (n, r) -> assertEquals(
                v.equals("vertical") ? Orientation.VERTICAL : Orientation.HORIZONTAL, ((Separator) n).getOrientation()));
        separator.prop("decorative")
                .is("true", (n, r) -> {
                    assertNull(n.getAccessibleText());
                    assertNull(n.getAccessibleRoleDescription());
                })
                .is("false", (n, r) -> {
                    accessibleText(n, "Horizontal separator");
                    assertEquals("separator", n.getAccessibleRoleDescription());
                });

        var modal = new Matrix.Fixture("Modal", false)
                .arg("title", q("Manifest")).arg("open", "true").arg("children", "[TextContent(\"Four crates\")]");
        modal.prop("title")
                .is(q("Manifest"), (n, r) -> assertEquals("Manifest", labelText(n, "openui-modal-title")))
                .is(q("Crew"), (n, r) -> {
                    assertEquals("Crew", labelText(n, "openui-modal-title"));
                    accessibleText(Rig.styledOne(n, "openui-modal-sheet"), "Crew");
                });
        modal.prop("open")
                .is("true", (n, r) -> {
                    shown(n, true);
                    textShows(n, "Four crates");
                })
                .is("false", (n, r) -> {
                    shown(n, false);
                    assertTrue(((StackPane) n).getChildren().isEmpty());
                });
        modal.prop("children")
                .is("[TextContent(\"Four crates\")]", (n, r) -> textShows(n, "Four crates"))
                .is("[TextContent(\"Four crates\"), Button(\"Sign\")]", (n, r) -> {
                    textShows(n, "Sign");
                    assertEquals(1, Rig.all(Rig.styledOne(n, "openui-modal-sheet"), Button.class).stream()
                            .filter(b -> "Sign".equals(b.getText())).count());
                });
        modal.enums("size", v -> (n, r) -> assertEquals(
                switch (v) { case "sm" -> 380.0; case "lg" -> 700.0; default -> 520.0; },
                ((Region) Rig.styledOne(n, "openui-modal-sheet")).getPrefWidth(), v));

        return List.of(stack, tabs, tabItem, accordion, accordionItem, steps, stepsItem, carousel, separator, modal);
    }

    static Button firstTab(Node n) {
        return (Button) Rig.styledOne(n, "openui-tab-trigger");
    }

    static VBox tabBody(Node n) {
        return (VBox) Rig.styledOne(n, "openui-tab-content");
    }

    static Node accordionHeader(Node n) {
        return Rig.styledOne(n, "openui-accordion-trigger");
    }

    static VBox accordionBody(Node n) {
        return (VBox) Rig.styledOne(n, "openui-accordion-body");
    }

    static Label label(Node n) {
        return (Label) n;
    }
}
