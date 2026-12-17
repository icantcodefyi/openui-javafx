package dev.openuifx.components.matrix;

import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** Text atoms, metric indicators, and the five card blocks with their items. */
final class CardCases {
    private CardCases() {}

    static Label valueLabel(Node n) {
        return (Label) ((VBox) n).getChildren().get(0);
    }

    static Label subLabel(Node n) {
        return (Label) ((VBox) n).getChildren().get(1);
    }

    /** The grid or carousel track that holds a block's cards. */
    static Pane container(Node block) {
        return (Pane) block.getProperties().get("openui.cardblock.container");
    }

    static List<Node> tiles(Node block) {
        return container(block).getChildren();
    }

    static String context(Rig r) {
        Object context = FormCases.last(r).params().get("context");
        assertNotNull(context, "item context");
        return String.valueOf(context);
    }

    static void inlineText(Matrix.Fixture f, boolean bold) {
        f.enums("variant", v -> (n, r) -> assertEquals(v.equals("number"),
                valueLabel(n).getStyleClass().contains("openui-inline-number")));
        f.prop("value")
                .is(q("Lisbon"), (n, r) -> {
                    assertEquals("Lisbon", valueLabel(n).getText());
                    assertEquals(bold, valueLabel(n).getStyleClass().contains("openui-inline-bold"));
                    accessibleText(n, "Lisbon, 3 nights");
                })
                .is(q("Porto"), (n, r) -> accessibleText(n, "Porto, 3 nights"));
        f.prop("subtext")
                .is(q("3 nights"), (n, r) -> {
                    assertEquals("3 nights", subLabel(n).getText());
                    shown(subLabel(n), true);
                })
                .is("null", (n, r) -> {
                    shown(subLabel(n), false);
                    accessibleText(n, "Lisbon");
                });
        f.enums("subtextVariant", v -> (n, r) -> {
            Label sub = subLabel(n);
            assertEquals(!v.equals("text"), sub.getStyleClass().contains("openui-inline-number"));
            assertEquals(v.equals("metric"), sub.getStyleClass().contains("openui-metric-positive"));
        }).with("subtext", q("+4%"));
        f.enums("size", v -> (n, r) -> onlyVariant(valueLabel(n), "openui-inline-text-", v, List.of("xs", "sm", "md", "lg")));
    }

    static Label titleLabel(Node n) {
        return (Label) n.getProperties().get("openui.inline.title");
    }

    /** title, subtitle and bold, shared by IconText, ImageText and ImageTextLarge. */
    static void titled(Matrix.Fixture f) {
        f.prop("title")
                .is(q("Harbor"), (n, r) -> {
                    assertEquals("Harbor", titleLabel(n).getText());
                    accessibleText(n, "Harbor, Pier 4");
                })
                .is(q("Market"), (n, r) -> accessibleText(n, "Market, Pier 4"));
        f.prop("subtitle")
                .is(q("Pier 4"), (n, r) -> textShows(n, "Pier 4"))
                .is("null", (n, r) -> {
                    textHides(n, "Pier 4");
                    accessibleText(n, "Harbor");
                });
        f.prop("bold")
                .is("true", (n, r) -> hasClass(titleLabel(n), "openui-inline-bold"))
                .is("false", (n, r) -> lacksClass(titleLabel(n), "openui-inline-bold"));
    }

    /** src and alt of the image atoms. */
    static void imaged(Matrix.Fixture f) {
        f.prop("src")
                .is("PNG data URL", q(PNG), (n, r) -> ContentCases.shownImage(n))
                .is(q(""), (n, r) -> ContentCases.noImage(n));
        f.prop("alt")
                .is(q("Boats"), (n, r) -> accessibleText(Rig.styledOne(n, "openui-image-frame"), "Boats"))
                .is("falls back to title", "null", (n, r) -> accessibleText(Rig.styledOne(n, "openui-image-frame"), "Harbor"));
    }

    static void metric(Matrix.Fixture f, boolean strike) {
        f.prop("value")
                .is(q("$120"), (n, r) -> {
                    assertEquals("$120", labelText(n, "openui-metric-value"));
                    accessibleContains(n, "$120");
                })
                .is(q("$95"), (n, r) -> assertEquals("$95", labelText(n, "openui-metric-value")));
        f.prop("subtext")
                .is(q("per night"), (n, r) -> {
                    assertEquals("per night", labelText(n, "openui-metric-subtext"));
                    accessibleContains(n, "per night");
                })
                .is("null", (n, r) -> assertEquals(0, count(n, "openui-metric-subtext")));
        f.prop("trend")
                .is("{direction: \"up\", value: 12}", (n, r) -> {
                    Label badge = (Label) Rig.styledOne(n, "openui-trend-up");
                    assertEquals("↑ 12%", badge.getText());
                    accessibleText(badge, "up 12%");
                })
                .is("null", (n, r) -> {
                    assertEquals(0, count(n, "openui-trend-up"));
                    assertEquals(0, count(n, "openui-trend-down"));
                });
        f.prop("trend.direction").via("trend")
                .is("up", "{direction: \"up\", value: 5}", (n, r) -> assertEquals(1, count(n, "openui-trend-up")))
                .is("down", "{direction: \"down\", value: 5}", (n, r) -> {
                    assertEquals(1, count(n, "openui-trend-down"));
                    assertEquals(0, count(n, "openui-trend-up"));
                    accessibleContains(n, "down 5%");
                });
        f.prop("trend.value").via("trend")
                .is("{direction: \"up\", value: 5}", (n, r) -> assertEquals("↑ 5%", labelText(n, "openui-trend-up")))
                .is("{direction: \"up\", value: 2.5}", (n, r) -> assertEquals("↑ 2.50%", labelText(n, "openui-trend-up")));
        if (strike) {
            f.prop("previousValue")
                    .is(q("$150"), (n, r) -> {
                        Text prev = (Text) Rig.styledOne(n, "openui-metric-prev");
                        assertEquals("$150", prev.getText());
                        assertTrue(prev.isStrikethrough());
                        accessibleContains(n, "was $150");
                    })
                    .is("null", (n, r) -> assertTrue(Rig.styled(n, "openui-metric-prev").stream().noneMatch(x -> x.getParent() != null)));
        }
    }

    /** items, layout, responsive, action and gap of a card block. */
    static void block(Matrix.Fixture f, String one, String two, String clickedTitle, String contextKey) {
        f.prop("items")
                .is("[" + one + "]", (n, r) -> assertEquals(1, tiles(n).size()))
                .is("[" + one + ", " + two + "]", (n, r) -> {
                    assertEquals(2, tiles(n).size());
                    for (Node tile : tiles(n)) hasClass(tile, "openui-card-tile");
                });
        f.enums("layout", v -> (n, r) -> {
            if (v.equals("carousel")) {
                assertInstanceOf(HBox.class, container(n));
                ScrollPane sp = Rig.first(n, ScrollPane.class);
                assertTrue(sp.getAccessibleText().endsWith("cards carousel"));
            } else {
                assertInstanceOf(ResponsiveGridPane.class, container(n));
            }
            assertEquals(2, tiles(n).size());
        });
        f.prop("responsive")
                .is("true", (n, r) -> assertEquals(0, ((ResponsiveGridPane) container(n)).getFixedColumns()))
                .is("false", (n, r) -> assertEquals(2, ((ResponsiveGridPane) container(n)).getFixedColumns()));
        f.prop("action")
                .is("@ToAssistant(\"Tell me more\")", (n, r) -> {
                    Node tile = tiles(n).get(1);
                    assertTrue(tile.isFocusTraversable());
                    assertEquals(javafx.scene.AccessibleRole.BUTTON, tile.getAccessibleRole());
                    hasClass(tile, "openui-card-tile-clickable");
                    click(tile);
                    assertEquals("continue_conversation", FormCases.last(r).type());
                    assertEquals("Tell me more", FormCases.last(r).humanFriendlyMessage());
                    String context = context(r);
                    assertTrue(context.startsWith("Selected item: {\"itemIndex\":1,\"itemId\":\"b\""), context);
                    assertTrue(context.contains("\"" + contextKey + "\":\"" + clickedTitle + "\""), context);
                })
                .is("null", (n, r) -> {
                    Node tile = tiles(n).get(1);
                    assertFalse(tile.isFocusTraversable());
                    lacksClass(tile, "openui-card-tile-clickable");
                });
        f.prop("gap")
                .is(q("s"), (n, r) -> assertEquals(8, gap(n)))
                .is("24", (n, r) -> assertEquals(24, gap(n)))
                .is(q("2xl"), (n, r) -> assertEquals(32, gap(n)))
                .is("null", (n, r) -> assertEquals(16, gap(n)));
    }

    static void click(Node n) {
        n.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                0, 0, 0, 0, javafx.scene.input.MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, false, null));
    }

    static double gap(Node n) {
        Pane c = container(n);
        if (c instanceof HBox h) return h.getSpacing();
        return ((ResponsiveGridPane) c).getHgap();
    }

    /** The item's own id appears in the click context, which the block's action carries. */
    static void itemId(Matrix.Fixture f, String key) {
        f.prop("id")
                .is(q("b"), (n, r) -> {
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemId\":\"b\""), context(r));
                })
                .is("absent", "null", (n, r) -> {
                    click(tiles(n).get(0));
                    assertFalse(context(r).contains("itemId"), context(r));
                    assertTrue(context(r).contains("\"itemIndex\":0"), context(r));
                });
    }

    static List<Matrix.Fixture> fixtures() {
        List<Matrix.Fixture> out = new ArrayList<>();

        var text = new Matrix.Fixture("Text", false).arg("variant", q("text")).arg("value", q("Lisbon"))
                .arg("subtext", q("3 nights")).arg("subtextVariant", q("text")).arg("size", q("sm"));
        inlineText(text, false);
        var bold = new Matrix.Fixture("BoldText", false).arg("variant", q("text")).arg("value", q("Lisbon"))
                .arg("subtext", q("3 nights")).arg("subtextVariant", q("text")).arg("size", q("sm"));
        inlineText(bold, true);
        out.add(text);
        out.add(bold);

        var iconText = new Matrix.Fixture("IconText", false).arg("icon", "Icon(\"anchor\")")
                .arg("iconVariant", q("neutral")).arg("iconSize", q("m")).arg("title", q("Harbor"))
                .arg("subtitle", q("Pier 4")).arg("bold", "false").arg("layout", q("horizontal"));
        iconText.prop("icon")
                .is("Icon(\"anchor\")", (n, r) -> {
                    assertEquals(IconGlyphs.resolvePath("anchor", null), Rig.first(n, SVGPath.class).getContent());
                    assertFalse(Rig.styledOne(n, "openui-icon").isFocusTraversable());
                })
                .is("Icon(\"ship\")", (n, r) -> assertEquals(IconGlyphs.resolvePath("ship", null),
                        Rig.first(n, SVGPath.class).getContent()));
        iconText.enums("iconVariant", v -> (n, r) -> onlyVariant(Rig.styledOne(n, "openui-icon-badge"), "openui-icon-badge-", v,
                List.of("neutral", "info", "success", "warning", "danger", "inverted", "filled", "soft")));
        iconText.enums("iconSize", v -> (n, r) -> assertEquals(IconGlyphs.sizeTokenToPx(v, 18),
                ((Region) Rig.styledOne(n, "openui-icon")).getPrefWidth(), v));
        titled(iconText);
        iconText.enums("layout", v -> (n, r) -> assertEquals(v.equals("vertical"), n instanceof VBox, v))
                .rebuilds("A vertical IconText is a VBox and a horizontal one an HBox.");
        out.add(iconText);

        var imageText = new Matrix.Fixture("ImageText", false).arg("src", q(PNG)).arg("title", q("Harbor"))
                .arg("subtitle", q("Pier 4")).arg("bold", "false").arg("layout", q("horizontal"));
        imaged(imageText);
        titled(imageText);
        imageText.enums("layout", v -> (n, r) -> assertEquals(v.equals("vertical"), n instanceof VBox, v))
                .rebuilds("A vertical ImageText is a VBox and a horizontal one an HBox.");
        imageText.prop("imageSize")
                .is("40", (n, r) -> assertEquals(40, ((Region) Rig.styledOne(n, "openui-image-frame")).getPrefWidth()))
                .is("64", (n, r) -> assertEquals(64, ((Region) Rig.styledOne(n, "openui-image-frame")).getPrefWidth()))
                .is("null", (n, r) -> assertEquals(40, ((Region) Rig.styledOne(n, "openui-image-frame")).getPrefWidth()));
        out.add(imageText);

        var large = new Matrix.Fixture("ImageTextLarge", false).arg("src", q(PNG)).arg("title", q("Harbor"))
                .arg("subtitle", q("Pier 4")).arg("bold", "false");
        imaged(large);
        titled(large);
        out.add(large);

        var inline = new Matrix.Fixture("MetricIndicatorInline", false).arg("value", q("$120"));
        metric(inline, false);
        var strike = new Matrix.Fixture("MetricIndicatorWithStrikethrough", false).arg("value", q("$120"));
        metric(strike, true);
        out.add(inline);
        out.add(strike);

        String snipA = "SnippetCardItem(\"a\", IconText(Icon(\"sun\"), null, null, \"Weather\", \"Sunny\"), Text(null, \"21C\"))";
        String snipB = "SnippetCardItem(\"b\", IconText(Icon(\"wind\"), null, null, \"Wind\", \"Light\"), Text(null, \"8 km/h\"))";
        var snippetBlock = new Matrix.Fixture("SnippetCardBlock", false).arg("items", "[" + snipA + ", " + snipB + "]");
        block(snippetBlock, snipA, snipB, "Wind", "itemTitle");
        out.add(snippetBlock);
        var snippet = new Matrix.Fixture("SnippetCardItem", false).arg("id", q("b"))
                .arg("lhs", "IconText(Icon(\"sun\"), null, null, \"Weather\", \"Sunny\")").arg("rhs", "Text(null, \"21C\")")
                .wrap(call -> "SnippetCardBlock([" + call + "], null, null, @ToAssistant(\"More\"))");
        itemId(snippet, "itemTitle");
        snippet.prop("lhs")
                .is("IconText(Icon(\"sun\"), null, null, \"Weather\", \"Sunny\")", (n, r) -> {
                    accessibleText(tiles(n).get(0), "Weather: 21C");
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemTitle\":\"Weather\",\"itemSubtitle\":\"Sunny\""), context(r));
                    assertEquals("More", FormCases.last(r).humanFriendlyMessage());
                })
                .is("ImageText(" + q(PNG) + ", \"Sky\", \"Weather\")", (n, r) -> ContentCases.shownImage(tiles(n).get(0)));
        snippet.prop("rhs")
                .is("Text(null, \"21C\")", (n, r) -> {
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemValue\":\"21C\""), context(r));
                })
                .is("BoldText(null, \"25C\")", (n, r) -> {
                    assertTrue(Rig.styled(tiles(n).get(0), "openui-inline-bold").stream().anyMatch(x -> "25C".equals(((Label) x).getText())));
                })
                .is("null", (n, r) -> accessibleText(tiles(n).get(0), "Weather"));
        out.add(snippet);

        String ovA = "OverviewCardItem(\"a\", Text(null, \"Bookings\", \"This week\"), MetricIndicatorInline(\"42\"))";
        String ovB = "OverviewCardItem(\"b\", IconText(Icon(\"star\"), null, null, \"Reviews\"), MetricIndicatorInline(\"4.8\"))";
        var overviewBlock = new Matrix.Fixture("OverviewCardBlock", false).arg("items", "[" + ovA + ", " + ovB + "]");
        block(overviewBlock, ovA, ovB, "Reviews", "itemTitle");
        out.add(overviewBlock);
        var overview = new Matrix.Fixture("OverviewCardItem", false).arg("id", q("b"))
                .arg("top", "Text(null, \"Bookings\", \"This week\")").arg("bottom", "MetricIndicatorInline(\"42\")")
                .wrap(call -> "OverviewCardBlock([" + call + "], null, null, @ToAssistant(\"More\"))");
        itemId(overview, "itemTitle");
        overview.prop("top")
                .is("Text(null, \"Bookings\", \"This week\")", (n, r) -> {
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemTitle\":\"Bookings\",\"itemSubtitle\":\"This week\""), context(r));
                })
                .is("IconText(Icon(\"star\"), null, null, \"Reviews\")", (n, r) -> textShows(tiles(n).get(0), "Reviews"))
                .is("ImageText(" + q(PNG) + ", null, \"Photos\")", (n, r) -> ContentCases.shownImage(tiles(n).get(0)));
        overview.prop("bottom")
                .is("MetricIndicatorInline(\"42\")", (n, r) -> {
                    accessibleText(tiles(n).get(0), "Bookings (This week): 42");
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemMetricValue\":\"42\""), context(r));
                })
                .is("null", (n, r) -> assertEquals(0, count(tiles(n).get(0), "openui-metric-value")));
        out.add(overview);

        String ctxA = "ContextCardItem(\"a\", \"Old town\", \"Narrow streets\")";
        String ctxB = "ContextCardItem(\"b\", \"Harbor\", \"Boats at dawn\")";
        var contextBlock = new Matrix.Fixture("ContextCardBlock", false).arg("items", "[" + ctxA + ", " + ctxB + "]");
        block(contextBlock, ctxA, ctxB, "Harbor", "itemTitle");
        out.add(contextBlock);
        var contextItem = new Matrix.Fixture("ContextCardItem", false).arg("id", q("b")).arg("title", q("Harbor"))
                .wrap(call -> "ContextCardBlock([" + call + "], null, null, @ToAssistant(\"More\"))");
        itemId(contextItem, "itemTitle");
        contextItem.prop("title")
                .is(q("Harbor"), (n, r) -> {
                    assertEquals("Harbor", labelText(tiles(n).get(0), "openui-card-header-title"));
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemTitle\":\"Harbor\""), context(r));
                })
                .is("Tag(\"New\")", (n, r) -> {
                    assertEquals(1, count(tiles(n).get(0), "openui-tag"));
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemTitle\":\"New\""), context(r));
                });
        contextItem.prop("body")
                .is(q("Boats at **dawn**"), (n, r) -> assertEquals(List.of("dawn"), boldRuns(tiles(n).get(0))))
                .is("null", (n, r) -> assertEquals(0, count(tiles(n).get(0), "openui-markdown")));
        contextItem.enums("bgColor", v -> (n, r) -> hasClass(tiles(n).get(0), "openui-card-tile-gray"));
        contextItem.prop("bgImageSrc")
                .is("PNG data URL", q(PNG), (n, r) -> ContentCases.shownImage(tiles(n).get(0)))
                .is("null", (n, r) -> assertEquals(0, count(tiles(n).get(0), "openui-image-frame")));
        contextItem.prop("bgImageAlt")
                .is(q("Boats"), (n, r) -> accessibleText(Rig.styledOne(tiles(n).get(0), "openui-image-frame"), "Boats"))
                .is("falls back to title", "null", (n, r) -> accessibleText(Rig.styledOne(tiles(n).get(0), "openui-image-frame"), "Harbor"))
                .with("bgImageSrc", q(PNG));
        out.add(contextItem);

        String compA = "CompositeCardItem(\"a\", Text(null, \"Cabin\"), [Text(null, \"Sleeps 4\")])";
        String compB = "CompositeCardItem(\"b\", Text(null, \"Loft\"), [Text(null, \"Sleeps 2\")])";
        var compositeBlock = new Matrix.Fixture("CompositeCardBlock", false).arg("items", "[" + compA + ", " + compB + "]");
        block(compositeBlock, compA, compB, "Loft", "itemHeaderTitle");
        out.add(compositeBlock);
        String footer = "{price: BoldText(null, \"$90\"), button: Button(\"Book\")}";
        var composite = new Matrix.Fixture("CompositeCardItem", false).arg("id", q("b"))
                .arg("header", "Text(null, \"Cabin\")").arg("body", "[Text(null, \"Sleeps 4\")]").arg("footer", footer)
                .wrap(call -> "CompositeCardBlock([" + call + "], null, null, @ToAssistant(\"More\"))");
        itemId(composite, "itemHeaderTitle");
        composite.prop("header")
                .is("Text(null, \"Cabin\")", (n, r) -> {
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemHeaderTitle\":\"Cabin\""), context(r));
                })
                .is("ImageTextLarge(" + q(PNG) + ", \"Porch\", \"Cabin\")", (n, r) -> {
                    ContentCases.shownImage(tiles(n).get(0));
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemHeaderAlt\":\"Porch\""), context(r));
                })
                .is("Image(\"Porch\", " + q(PNG) + ")", (n, r) -> ContentCases.shownImage(tiles(n).get(0)))
                .is("null", (n, r) -> textHides(tiles(n).get(0), "Cabin"));
        composite.prop("body")
                .is("[Text(null, \"Sleeps 4\")]", (n, r) -> {
                    textShows(tiles(n).get(0), "Sleeps 4");
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemBodyCount\":1"), context(r));
                })
                .is("[Text(null, \"Sleeps 4\"), TagBlock([\"Pets\"]), MetricIndicatorInline(\"9.1\")]", (n, r) -> {
                    textShows(tiles(n).get(0), "Pets");
                    textShows(tiles(n).get(0), "9.1");
                });
        composite.prop("footer")
                .is(footer, (n, r) -> {
                    textShows(tiles(n).get(0), "$90");
                    textShows(tiles(n).get(0), "Book");
                })
                .is("null", (n, r) -> {
                    textHides(tiles(n).get(0), "$90");
                    assertTrue(Rig.all(tiles(n).get(0), Button.class).isEmpty());
                });
        composite.prop("footer.price").via("footer")
                .is("{price: BoldText(null, \"$90\"), button: Button(\"Book\")}", (n, r) -> {
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemFooterPrice\":\"$90\""), context(r));
                })
                .is("{price: MetricIndicatorWithStrikethrough(\"$70\", null, \"$90\"), button: Button(\"Book\")}",
                        (n, r) -> assertEquals("$90", ((Text) Rig.styledOne(tiles(n).get(0), "openui-metric-prev")).getText()));
        composite.prop("footer.button").via("footer")
                .is("{price: BoldText(null, \"$90\"), button: Button(\"Book\")}", (n, r) -> {
                    Button book = FormCases.button(tiles(n).get(0), "Book");
                    book.fire();
                    assertEquals("Book", FormCases.last(r).humanFriendlyMessage());
                })
                .is("{price: BoldText(null, \"$90\"), button: Button(\"Reserve\", @ToAssistant(\"Reserve loft\"))}", (n, r) -> {
                    FormCases.button(tiles(n).get(0), "Reserve").fire();
                    assertEquals("Reserve loft", FormCases.last(r).humanFriendlyMessage());
                });
        out.add(composite);

        String visA = "VisualCardItem(BoldText(null, \"Ridge\"), \"a\", " + q(PNG) + ")";
        String visB = "VisualCardItem(BoldText(null, \"Summit\"), \"b\", " + q(PNG) + ")";
        var visualBlock = new Matrix.Fixture("VisualCardBlock", false).arg("items", "[" + visA + ", " + visB + "]");
        block(visualBlock, visA, visB, "Summit", "itemBody");
        out.add(visualBlock);
        var visual = new Matrix.Fixture("VisualCardItem", false).arg("body", "BoldText(null, \"Ridge\")").arg("id", q("b"))
                .arg("bgImageSrc", q(PNG))
                .wrap(call -> "VisualCardBlock([" + call + "], null, null, @ToAssistant(\"More\"))");
        itemId(visual, "itemBody");
        visual.prop("body")
                .is("BoldText(null, \"Ridge\")", (n, r) -> {
                    textShows(tiles(n).get(0), "Ridge");
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemBody\":\"Ridge\""), context(r));
                })
                .is("BoldText(null, \"Summit\", \"2 km\")", (n, r) -> {
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemBodySubtext\":\"2 km\""), context(r));
                });
        visual.prop("bgImageSrc")
                .is("PNG data URL", q(PNG), (n, r) -> ContentCases.shownImage(tiles(n).get(0)))
                .is(q(""), (n, r) -> ContentCases.noImage(tiles(n).get(0)));
        visual.prop("tag")
                .is("Tag(\"Hike\")", (n, r) -> {
                    StackPane media = (StackPane) Rig.styledOne(tiles(n).get(0), "openui-image-frame");
                    Node last = media.getChildren().get(media.getChildren().size() - 1);
                    hasClass(last, "openui-tag");
                    click(tiles(n).get(0));
                    assertTrue(context(r).contains("\"itemTag\":\"Hike\""), context(r));
                })
                .is("null", (n, r) -> assertEquals(0, count(tiles(n).get(0), "openui-tag")));
        visual.prop("bgImageAlt")
                .is(q("Trail"), (n, r) -> accessibleText(Rig.styledOne(tiles(n).get(0), "openui-image-frame"), "Trail"))
                .is("falls back to body", "null", (n, r) -> accessibleText(Rig.styledOne(tiles(n).get(0), "openui-image-frame"), "Ridge"));
        out.add(visual);
        return out;
    }
}
