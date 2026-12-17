package dev.openuifx.components.matrix;

import dev.openuifx.components.support.ViewportVBox;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.VBox;

import java.util.List;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** The chat library's own renderers: Card with sources, TextContent, FollowUpBlock/Item, SectionBlock/Item. */
final class ChatCases {
    private ChatCases() {}

    static List<Hyperlink> sources(Node card) {
        return Rig.all(card, Hyperlink.class);
    }

    static List<Node> sections(Node block) {
        return Rig.styled(block, "openui-accordion-item");
    }

    /** The open state is kept by value: opening the section shows its body. */
    static void opensByValue(Node n, Rig r) {
        ToggleButton t = Rig.first(n, ToggleButton.class);
        if (!t.isSelected()) t.fire();
        shown(Rig.styledOne(n, "openui-accordion-body"), true);
        t.fire();
        shown(Rig.styledOne(n, "openui-accordion-body"), false);
        t.fire();
    }

    static List<Matrix.Fixture> fixtures() {
        String source = "{url: \"https://example.com/a\", title: \"Field guide\", sourceName: \"Example\"}";
        var card = new Matrix.Fixture("Card", true)
                .arg("children", "[TextContent(\"Answer [1]\")]")
                .arg("sources", "[" + source + "]");
        card.prop("children")
                .is("[TextContent(\"Answer [1]\")]", (n, r) -> {
                    ViewportVBox content = (ViewportVBox) ((VBox) n).getChildren().get(0);
                    assertEquals(1, content.getLogicalChildren().size());
                })
                .is("[TextContent(\"One\"), TextContent(\"Two\")]", (n, r) -> {
                    ViewportVBox content = (ViewportVBox) ((VBox) n).getChildren().get(0);
                    assertEquals(2, content.getLogicalChildren().size());
                    textShows(n, "Two");
                });
        card.prop("sources")
                .is("[" + source + "]", (n, r) -> {
                    assertEquals(1, sources(n).size());
                    textShows(n, "Sources");
                    Node cite = Rig.styledOne(n, "openui-md-citation");
                    assertTrue(cite.isFocusTraversable(), "citation links to its source");
                    assertEquals("[1] Field guide · Example", cite.getAccessibleText());
                })
                .is("[" + source + ", {url: \"https://example.com/b\", title: \"Atlas\", sourceName: \"\"}]",
                        (n, r) -> assertEquals(2, sources(n).size()))
                .is("[]", (n, r) -> {
                    assertTrue(sources(n).isEmpty());
                    textHides(n, "Sources");
                });
        card.prop("sources[].url").via("sources")
                .is("https", "[" + source + "]", (n, r) -> {
                    Hyperlink link = sources(n).get(0);
                    assertFalse(link.isDisabled());
                    link.fire();
                    assertEquals(List.of("https://example.com/a"), r.opened);
                })
                .is("blocked scheme", "[{url: \"ftp://example.com/a\", title: \"Field guide\", sourceName: \"\"}]", (n, r) -> {
                    Hyperlink link = sources(n).get(0);
                    assertTrue(link.isDisabled(), "a URL the policy refuses is not a live link");
                });
        card.prop("sources[].title").via("sources")
                .is("[" + source + "]", (n, r) -> assertEquals("[1] Field guide · Example", sources(n).get(0).getText()))
                .is("no title", "[{url: \"https://example.com/a\", title: \"\", sourceName: \"Example\"}]",
                        (n, r) -> assertEquals("[1] Example", sources(n).get(0).getText()));
        card.prop("sources[].sourceName").via("sources")
                .is("[" + source + "]", (n, r) -> assertTrue(sources(n).get(0).getText().endsWith("· Example")))
                .is("no source name", "[{url: \"https://example.com/a\", title: \"Field guide\", sourceName: \"\"}]",
                        (n, r) -> assertEquals("[1] Field guide", sources(n).get(0).getText()));

        var text = ContentCases.textContent(true);

        var followUps = new Matrix.Fixture("FollowUpBlock", true);
        followUps.prop("items")
                .is("[FollowUpItem(\"Pack list\")]", (n, r) -> {
                    assertEquals(1, count(n, "openui-follow-up-item"));
                    textShows(n, "Related Queries");
                })
                .is("[FollowUpItem(\"Pack list\"), FollowUpItem(\"Weather\")]", (n, r) -> {
                    assertEquals(2, count(n, "openui-follow-up-item"));
                    textShows(n, "Weather");
                });

        var followUp = new Matrix.Fixture("FollowUpItem", true).arg("text", q("Pack list"))
                .wrap(call -> "FollowUpBlock([" + call + "])");
        followUp.prop("text")
                .is(q("Pack list"), (n, r) -> {
                    Button b = (Button) Rig.styledOne(n, "openui-follow-up-item");
                    assertEquals("Pack list", b.getText());
                    accessibleText(b, "Pack list");
                    assertFalse(b.isDisabled());
                })
                .is(q(""), (n, r) -> assertTrue(Rig.styledOne(n, "openui-follow-up-item").isDisabled(),
                        "an empty suggestion cannot be sent"));

        String two = "[SectionItem(\"a\", \"Gear\", [TextContent(\"Rope\")]), SectionItem(\"b\", \"Food\", [TextContent(\"Oats\")])]";
        var sectionBlock = new Matrix.Fixture("SectionBlock", true).arg("sections", two);
        sectionBlock.prop("sections")
                .is(two, (n, r) -> {
                    assertEquals(2, sections(n).size());
                    shown(Rig.styled(n, "openui-accordion-body").get(0), true);
                    shown(Rig.styled(n, "openui-accordion-body").get(1), false);
                })
                .is("[SectionItem(\"a\", \"Gear\", [TextContent(\"Rope\")])]", (n, r) -> assertEquals(1, sections(n).size()));
        sectionBlock.prop("isFoldable")
                .is("true", (n, r) -> assertEquals(2, Rig.all(n, ToggleButton.class).size()))
                .is("false", (n, r) -> {
                    assertTrue(Rig.all(n, ToggleButton.class).isEmpty(), "plain headings, nothing to fold");
                    for (Node body : Rig.styled(n, "openui-accordion-body")) shown(body, true);
                });

        var sectionItem = new Matrix.Fixture("SectionItem", true)
                .arg("value", q("a")).arg("trigger", q("Gear")).arg("content", "[TextContent(\"Rope\")]")
                .wrap(call -> "SectionBlock([" + call + "])");
        sectionItem.prop("value")
                .is(q("a"), ChatCases::opensByValue)
                .is(q("b"), ChatCases::opensByValue);
        sectionItem.prop("trigger")
                .is(q("Gear"), (n, r) -> {
                    ToggleButton t = Rig.first(n, ToggleButton.class);
                    assertTrue(t.getText().endsWith("Gear"));
                    accessibleText(t, "Gear");
                })
                .is(q("Food"), (n, r) -> accessibleText(Rig.first(n, ToggleButton.class), "Food"));
        sectionItem.prop("content")
                .is("[TextContent(\"Rope\")]", (n, r) -> assertEquals(1,
                        ((VBox) Rig.styledOne(n, "openui-accordion-body")).getChildren().size()))
                .is("[TextContent(\"Rope\"), TextContent(\"Harness\")]", (n, r) -> {
                    assertEquals(2, ((VBox) Rig.styledOne(n, "openui-accordion-body")).getChildren().size());
                    textShows(n, "Harness");
                });

        return List.of(card, text, followUps, followUp, sectionBlock, sectionItem);
    }
}
