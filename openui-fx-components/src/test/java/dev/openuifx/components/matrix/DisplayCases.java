package dev.openuifx.components.matrix;

import dev.openuifx.components.support.IconGlyphs;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.shape.SVGPath;

import java.util.List;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** TagBlock, Tag, Icon, EntityList, ListBlock, ListItem. */
final class DisplayCases {
    private DisplayCases() {}

    static String glyph(Node n) {
        return Rig.first(n, SVGPath.class).getContent();
    }

    static List<Node> entityRows(Node n) {
        return Rig.styled(n, "openui-entity-row");
    }

    static Node row(Node n) {
        return Rig.styledOne(n, "openui-list-item");
    }

    static List<Matrix.Fixture> fixtures() {
        var tagBlock = new Matrix.Fixture("TagBlock", false).arg("tags", "[\"Quiet\", \"Coastal\"]");
        tagBlock.prop("tags")
                .is("[\"Quiet\", \"Coastal\"]", (n, r) -> {
                    assertEquals(2, count(n, "openui-tag"));
                    textShows(n, "QUIET");
                    accessibleText(Rig.styled(n, "openui-tag").get(1), "Coastal");
                })
                .is("[\"Quiet\", \"Coastal\", \"Remote\"]", (n, r) -> assertEquals(3, count(n, "openui-tag")));
        tagBlock.enums("size", v -> (n, r) -> {
            for (Node tag : Rig.styled(n, "openui-tag")) onlyVariant(tag, "openui-tag-", v, List.of("sm", "md", "lg"));
        });

        var tag = new Matrix.Fixture("Tag", false).arg("text", q("Open"));
        tag.prop("text")
                .is(q("Open"), (n, r) -> {
                    assertEquals("OPEN", labelText(n, "openui-tag-label"));
                    accessibleText(n, "Open");
                })
                .is(q("Closed"), (n, r) -> accessibleText(n, "Closed"));
        tag.prop("icon")
                .is("null", (n, r) -> {
                    assertEquals(1, count(n, "openui-tag-dot"));
                    assertTrue(Rig.all(n, SVGPath.class).isEmpty());
                })
                .is("Icon(\"star\")", (n, r) -> {
                    assertEquals(0, Rig.styled(n, "openui-tag-dot").stream().filter(x -> x.getParent() != null).count());
                    assertEquals(IconGlyphs.resolvePath("star", null), glyph(n));
                    assertFalse(Rig.first(n, SVGPath.class).isFocusTraversable());
                });
        tag.enums("size", v -> (n, r) -> onlyVariant(n, "openui-tag-", v, List.of("sm", "md", "lg")));
        tag.enums("variant", v -> (n, r) -> onlyVariant(n, "openui-tag-", v,
                List.of("neutral", "info", "success", "warning", "danger")));

        var icon = new Matrix.Fixture("Icon", false).arg("name", q("plane"));
        icon.prop("name")
                .is(q("plane"), (n, r) -> {
                    assertEquals(IconGlyphs.resolvePath("plane", null), glyph(n));
                    accessibleText(n, "plane");
                    assertFalse(n.isFocusTraversable());
                })
                .is(q("map-pin"), (n, r) -> {
                    assertEquals(IconGlyphs.resolvePath("map-pin", null), glyph(n));
                    accessibleText(n, "map pin");
                });
        icon.prop("category")
                .is("unknown name, travel", q("travel"), (n, r) -> assertEquals(IconGlyphs.resolvePath("plane", null), glyph(n)))
                .is("unknown name, people", q("people"), (n, r) -> assertEquals(IconGlyphs.resolvePath("users", null), glyph(n)))
                .with("name", q("qqqq"));

        String rows = "[{left: \"Fuel\", right: \"$40\"}, {left: \"Tolls\", right: \"12\", rightVariant: \"number\"}]";
        var entity = new Matrix.Fixture("EntityList", false).arg("rows", rows).arg("size", q("default"))
                .arg("header", "{left: \"Item\", right: \"Cost\"}").arg("footer", "{left: \"Total\", right: \"$52\"}");
        entity.prop("rows")
                .is(rows, (n, r) -> assertEquals(4, entityRows(n).size()))
                .is("[{left: \"Fuel\", right: \"$40\"}]", (n, r) -> assertEquals(3, entityRows(n).size()));
        entity.prop("rows[].left").via("rows")
                .is("[{left: \"Fuel\", right: \"$40\"}]", (n, r) -> {
                    Node row = entityRows(n).get(1);
                    assertEquals("Fuel", labelText(row, "openui-entity-left"));
                    accessibleText(row, "Fuel: $40");
                    assertEquals(AccessibleRole.LIST_ITEM, row.getAccessibleRole());
                })
                .is("[{left: \"Parking\", right: \"$40\"}]", (n, r) -> accessibleText(entityRows(n).get(1), "Parking: $40"));
        entity.prop("rows[].right").via("rows")
                .is("[{left: \"Fuel\", right: \"$40\"}]", (n, r) -> assertEquals("$40", labelText(entityRows(n).get(1), "openui-entity-right")))
                .is("[{left: \"Fuel\", right: \"$45\"}]", (n, r) -> assertEquals("$45", labelText(entityRows(n).get(1), "openui-entity-right")));
        entity.prop("rows[].rightVariant").via("rows")
                .is("number", "[{left: \"Tolls\", right: \"12\", rightVariant: \"number\"}]",
                        (n, r) -> hasClass(Rig.styledOne(entityRows(n).get(1), "openui-entity-right"), "openui-entity-number"))
                .is("text", "[{left: \"Tolls\", right: \"12\", rightVariant: \"text\"}]",
                        (n, r) -> lacksClass(Rig.styledOne(entityRows(n).get(1), "openui-entity-right"), "openui-entity-number"));
        entity.enums("size", v -> (n, r) -> {
            assertEquals(v.equals("small"), n.getStyleClass().contains("openui-entity-list-small"));
            assertEquals(v.equals("small") ? 2 : 4, entityRows(n).size(), "small lists drop the header and footer");
        });
        for (String part : List.of("header", "footer")) {
            boolean upper = part.equals("header");
            String cls = "openui-entity-" + part;
            entity.prop(part)
                    .is("{left: \"A\", right: \"B\"}", (n, r) -> assertEquals(1, count(n, cls)))
                    .is("null", (n, r) -> assertEquals(0, count(n, cls)));
            entity.prop(part + ".left").via(part)
                    .is("{left: \"Item\", right: \"Cost\"}", (n, r) -> assertEquals(upper ? "ITEM" : "Item",
                            labelText(Rig.styledOne(n, cls), "openui-entity-left")))
                    .is("{left: \"Line\", right: \"Cost\"}", (n, r) -> accessibleText(
                            Rig.styledOne(Rig.styledOne(n, cls), "openui-entity-left"), "Line"));
            entity.prop(part + ".right").via(part)
                    .is("{left: \"Item\", right: \"Cost\"}", (n, r) -> assertEquals(upper ? "COST" : "Cost",
                            labelText(Rig.styledOne(n, cls), "openui-entity-right")))
                    .is("{left: \"Item\", right: \"Price\"}", (n, r) -> accessibleText(
                            Rig.styledOne(Rig.styledOne(n, cls), "openui-entity-right"), "Price"));
            entity.prop(part + ".rightVariant").via(part)
                    .is("number", "{left: \"Item\", right: \"52\", rightVariant: \"number\"}", (n, r) -> hasClass(
                            Rig.styledOne(Rig.styledOne(n, cls), "openui-entity-right"), "openui-entity-number"))
                    .is("text", "{left: \"Item\", right: \"52\", rightVariant: \"text\"}", (n, r) -> lacksClass(
                            Rig.styledOne(Rig.styledOne(n, cls), "openui-entity-right"), "openui-entity-number"));
        }

        String items = "[ListItem(\"Pack\", \"Night before\"), ListItem(\"Leave\", \"At six\")]";
        var list = new Matrix.Fixture("ListBlock", false).arg("items", items);
        list.prop("items")
                .is(items, (n, r) -> {
                    assertEquals(2, count(n, "openui-list-item"));
                    assertEquals(List.of("01", "02"), Rig.styled(n, "openui-list-badge").stream()
                            .map(x -> ((javafx.scene.control.Label) x).getText()).toList());
                })
                .is("[ListItem(\"Pack\")]", (n, r) -> assertEquals(1, count(n, "openui-list-item")));
        list.enums("variant", v -> (n, r) -> {
            if (v.equals("image")) {
                assertEquals(0, Rig.styled(n, "openui-list-badge").stream().filter(x -> x.getParent() != null).count());
                ContentCases.shownImage(n);
            } else {
                assertEquals(2, count(n, "openui-list-badge"));
            }
        }).with("items", "[ListItem(\"Pack\", null, {src: " + q(PNG) + ", alt: \"Bag\"}), ListItem(\"Go\", null, {src: " + q(PNG) + ", alt: \"Car\"})]");
        list.enums("size", v -> (n, r) -> {
            for (Node row : Rig.styled(n, "openui-list-item")) {
                assertEquals(v.equals("small"), row.getStyleClass().contains("openui-list-item-small"));
            }
        });

        var item = new Matrix.Fixture("ListItem", false).arg("title", q("Pack")).extra("$n = 1");
        item.prop("title")
                .is(q("Pack"), (n, r) -> {
                    assertEquals("Pack", labelText(n, "openui-list-title"));
                    accessibleText(row(n), "Pack");
                })
                .is(q("Leave"), (n, r) -> accessibleText(row(n), "Leave"));
        item.prop("subtitle")
                .is(q("Night before"), (n, r) -> {
                    assertEquals("Night before", labelText(n, "openui-list-subtitle"));
                    assertEquals("Night before", row(n).getAccessibleHelp());
                })
                .is("null", (n, r) -> assertTrue(Rig.styled(n, "openui-list-subtitle").stream().noneMatch(x -> x.getParent() != null)));
        Matrix.Fixture imageItem = new Matrix.Fixture("ListItem", false).arg("title", q("Pack"))
                .wrap(call -> "ListBlock([" + call + "], \"image\")");
        imageItem.prop("image")
                .is("{src: " + q(PNG) + ", alt: \"Bag\"}", (n, r) -> {
                    ContentCases.shownImage(n);
                    assertEquals(0, Rig.styled(n, "openui-list-badge").stream().filter(x -> x.getParent() != null).count());
                })
                .is("null", (n, r) -> textShows(n, "01"));
        imageItem.prop("image.src").via("image")
                .is("PNG data URL", "{src: " + q(PNG) + ", alt: \"Bag\"}", (n, r) -> ContentCases.shownImage(n))
                .is("missing", "{src: \"\", alt: \"Bag\"}", (n, r) -> ContentCases.noImage(n));
        imageItem.prop("image.alt").via("image")
                .is("{src: " + q(PNG) + ", alt: \"Bag\"}", (n, r) -> accessibleText(Rig.styledOne(n, "openui-image-frame"), "Bag"))
                .is("falls back to title", "{src: " + q(PNG) + ", alt: \"\"}",
                        (n, r) -> accessibleText(Rig.styledOne(n, "openui-image-frame"), "Pack"));
        item.prop("actionLabel")
                .is(q("Open"), (n, r) -> {
                    assertEquals("OPEN", labelText(n, "openui-list-action-label"));
                    accessibleText(row(n), "Pack, Open");
                })
                .is("null", (n, r) -> accessibleText(row(n), "Pack"))
                .with("action", "@ToAssistant(\"Open pack\")");
        item.prop("action")
                .is("@ToAssistant(\"Open pack\")", (n, r) -> {
                    Node row = row(n);
                    assertEquals(AccessibleRole.BUTTON, row.getAccessibleRole());
                    assertTrue(row.isFocusTraversable());
                    FormCases.fire(row);
                    assertEquals("Open pack", FormCases.last(r).humanFriendlyMessage());
                })
                .is("Action([@Set($n, 4)])", (n, r) -> {
                    FormCases.fire(row(n));
                    r.settle();
                    assertEquals(4L, ((Number) r.view.getState().get("$n")).longValue());
                })
                .is("null", (n, r) -> {
                    Node row = row(n);
                    assertEquals(AccessibleRole.LIST_ITEM, row.getAccessibleRole());
                    assertFalse(row.isFocusTraversable());
                    assertFalse(row.getStyleClass().contains("openui-list-item-clickable"));
                });

        return List.of(tagBlock, tag, icon, entity, list, item, imageItem);
    }
}
