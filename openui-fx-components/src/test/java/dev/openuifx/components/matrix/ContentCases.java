package dev.openuifx.components.matrix;

import javafx.scene.Node;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.List;
import java.util.Map;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** Card, CardHeader, TextContent, MarkDownRenderer, Callout, TextCallout, Image, ImageBlock, ImageGallery, CodeBlock, InlineHeader. */
final class ContentCases {
    private ContentCases() {}

    static final Map<String, Double> TEXT_PX = Map.of(
            "small", 12.0, "default", 13.5, "large", 17.0, "small-heavy", 11.0, "large-heavy", 24.0);

    static Pane cardInner(Node card) {
        return (Pane) card.getProperties().get("openui.card.inner");
    }

    /** The decoded image under {@code n}, which must be showing. */
    static ImageView shownImage(Node n) {
        ImageView view = Rig.first(n, ImageView.class);
        assertNotNull(view.getImage());
        assertFalse(view.getImage().isError());
        assertEquals(2, view.getImage().getWidth());
        assertTrue(view.isVisible(), "image view visible");
        return view;
    }

    static void noImage(Node n) {
        assertTrue(Rig.all(n, ImageView.class).isEmpty(), "no image view");
        shown(Rig.styledOne(n, "openui-image-placeholder"), true);
    }

    static double fontSize(Node n) {
        Text t = (Text) Rig.styledOne(n, "openui-md-text");
        return t.getFont().getSize();
    }

    static List<Matrix.Fixture> fixtures() {
        var card = new Matrix.Fixture("Card", false)
                .arg("children", "[TextContent(\"a\"), TextContent(\"b\")]");
        card.prop("children")
                .is("[TextContent(\"a\")]", (n, r) -> assertEquals(1, LayoutCases.flexChildren(cardInner(n)).size()))
                .is("[CardHeader(\"Trip\"), TextContent(\"a\"), TextContent(\"b\")]", (n, r) -> {
                    assertEquals(3, LayoutCases.flexChildren(cardInner(n)).size());
                    assertEquals("Trip", labelText(n, "openui-card-header-title"));
                });
        card.enums("variant", v -> (n, r) -> onlyVariant(n, "openui-card-", v, List.of("card", "sunk", "clear")));
        LayoutCases.flexCases(card, ContentCases::cardInner, false);

        var header = new Matrix.Fixture("CardHeader", false).arg("title", q("Trip")).arg("subtitle", q("Three days"));
        header.prop("title")
                .is(q("Trip"), (n, r) -> {
                    assertEquals("Trip", labelText(n, "openui-card-header-title"));
                    accessibleText(Rig.styledOne(n, "openui-card-header-title"), "Trip");
                    assertEquals("heading", Rig.styledOne(n, "openui-card-header-title").getAccessibleRoleDescription());
                })
                .is("null", (n, r) -> shown(Rig.styledOne(n, "openui-card-header-title"), false));
        header.prop("subtitle")
                .is(q("Three days"), (n, r) -> assertEquals("Three days", labelText(n, "openui-card-header-subtitle")))
                .is("null", (n, r) -> shown(Rig.styledOne(n, "openui-card-header-subtitle"), false));

        List<Matrix.Fixture> out = new java.util.ArrayList<>(List.of(card, header));
        out.add(textContent(false));

        var markdown = new Matrix.Fixture("MarkDownRenderer", false).arg("textMarkdown", q("Body"));
        markdown.prop("textMarkdown")
                .is(q("# Title\n\nBody"), (n, r) -> {
                    hasClass(n, "openui-markdown");
                    assertEquals(1, count(n, "openui-md-heading"));
                    textShows(n, "Body");
                })
                .is(q("- one\n- **two**"), (n, r) -> {
                    assertEquals(1, count(n, "openui-md-list"));
                    assertEquals(List.of("two"), boldRuns(n));
                })
                // react-ui's MarkDownRenderer parses CommonMark without remark-gfm, so a pipe table stays text.
                .is(q("| a | b |\n|---|---|\n| 1 | 2 |"), (n, r) -> {
                    assertEquals(0, count(n, "openui-md-table"));
                    textShows(n, "| a | b |");
                });
        markdown.enums("variant", v -> (n, r) -> onlyVariant(n, "openui-markdown-", v, List.of("clear", "card", "sunk")));
        out.add(markdown);

        var callout = new Matrix.Fixture("Callout", false)
                .arg("variant", q("info")).arg("title", q("Heads up")).arg("description", q("Gate **B4**"));
        callout.enums("variant", v -> (n, r) -> {
            onlyVariant(n, "openui-callout-", v, List.of("info", "warning", "error", "success", "neutral"));
            assertEquals(v.equals("error") || v.equals("warning") ? v + " alert" : v + " callout",
                    n.getAccessibleRoleDescription());
        });
        callout.prop("title")
                .is(q("Heads up"), (n, r) -> {
                    assertEquals("Heads up", labelText(n, "openui-callout-title"));
                    accessibleText(Rig.styledOne(n, "openui-callout-title"), "Heads up");
                })
                .is(q(""), (n, r) -> shown(Rig.styledOne(n, "openui-callout-title"), false));
        callout.prop("description")
                .is(q("Gate **B4**"), (n, r) -> assertEquals(List.of("B4"), boldRuns(n)))
                .is(q("Boarding closed"), (n, r) -> textShows(Rig.styledOne(n, "openui-callout-desc"), "Boarding closed"));
        callout.prop("visible")
                .is("true", (n, r) -> shown(n, true))
                .is("false", (n, r) -> shown(n, false))
                .is("$show", "$show", (n, r) -> shown(n, true));
        callout.extra("$show = true");
        out.add(callout);

        var textCallout = new Matrix.Fixture("TextCallout", false)
                .arg("variant", q("info")).arg("title", q("Note")).arg("description", q("Mind the gap"));
        textCallout.enums("variant", v -> (n, r) -> {
            onlyVariant(n, "openui-text-callout-", v, List.of("neutral", "info", "warning", "success", "danger"));
            assertTrue(n.lookupAll(".openui-notice-key").isEmpty(), "no invented variant tag");
            assertEquals(v.equals("danger") || v.equals("warning") ? v + " alert" : v + " callout",
                    n.getAccessibleRoleDescription());
        });
        textCallout.prop("title")
                .is(q("Note"), (n, r) -> assertEquals("Note", labelText(n, "openui-callout-title")))
                .is(q(""), (n, r) -> shown(Rig.styledOne(n, "openui-callout-title"), false));
        textCallout.prop("description")
                .is(q("Mind the gap"), (n, r) -> textShows(n, "Mind the gap"))
                // react-ui shows the description as plain text, with no Markdown.
                .is(q("Mind **the** [gap](https://example.com)"), (n, r) -> {
                    assertEquals("Mind **the** [gap](https://example.com)", labelText(n, "openui-text-callout-desc"));
                    assertTrue(boldRuns(n).isEmpty());
                    assertTrue(Rig.all(n, javafx.scene.control.Hyperlink.class).isEmpty());
                })
                .is(q(""), (n, r) -> textHides(n, "Mind"));
        out.add(textCallout);

        var image = new Matrix.Fixture("Image", false).arg("alt", q("Ridge")).arg("src", q(PNG));
        image.prop("alt")
                .is(q("Ridge"), (n, r) -> {
                    accessibleText(n, "Ridge");
                    accessibleText(shownImage(n), "Ridge");
                })
                .is(q(""), (n, r) -> accessibleText(n, "Image"));
        image.prop("src")
                .is("PNG data URL", q(PNG), (n, r) -> {
                    shownImage(n);
                    assertNull(n.getAccessibleHelp());
                })
                .is(q(""), (n, r) -> {
                    noImage(n);
                    assertEquals("Image unavailable", n.getAccessibleHelp());
                });
        out.add(image);

        var imageBlock = new Matrix.Fixture("ImageBlock", false).arg("src", q(PNG)).arg("alt", q("Summit"));
        imageBlock.prop("src")
                .is("PNG data URL", q(PNG), (n, r) -> shownImage(n))
                .is(q("ftp://blocked.example/a.png"), (n, r) -> noImage(n));
        imageBlock.prop("alt")
                .is(q("Summit"), (n, r) -> {
                    assertEquals("Summit", ((javafx.scene.control.Label) ((Pane) n).getChildrenUnmodifiable().get(1)).getText());
                    accessibleText(Rig.styledOne(n, "openui-image-frame"), "Summit");
                })
                .is(q(""), (n, r) -> {
                    shown(((Pane) n).getChildrenUnmodifiable().get(1), false);
                    accessibleText(Rig.styledOne(n, "openui-image-frame"), "Image");
                });
        out.add(imageBlock);

        String tile = "{src: " + q(PNG) + ", alt: \"Ridge\", details: \"Morning\"}";
        var gallery = new Matrix.Fixture("ImageGallery", false).arg("images", "[" + tile + "]");
        gallery.prop("images")
                .is("[" + tile + "]", (n, r) -> assertEquals(1, ((Pane) n).getChildren().size()))
                .is("[" + tile + ", {src: " + q(PNG) + ", alt: \"Lake\"}]", (n, r) -> {
                    assertEquals(2, ((Pane) n).getChildren().size());
                    textShows(n, "Lake");
                });
        gallery.prop("images[].src").via("images")
                .is("PNG data URL", "[" + tile + "]", (n, r) -> shownImage(n))
                .is("missing", "[{src: \"\", alt: \"Ridge\"}]", (n, r) -> noImage(n));
        gallery.prop("images[].alt").via("images")
                .is("[" + tile + "]", (n, r) -> {
                    Node t = ((Pane) n).getChildren().get(0);
                    accessibleText(t, "Ridge");
                    assertEquals("Ridge", labelText(t, "openui-list-title"));
                })
                .is("no alt", "[{src: " + q(PNG) + ", details: \"Morning\"}]", (n, r) -> {
                    accessibleText(((Pane) n).getChildren().get(0), "Morning");
                    assertEquals(0, count(n, "openui-list-title"));
                });
        gallery.prop("images[].details").via("images")
                .is("[" + tile + "]", (n, r) -> {
                    Node t = ((Pane) n).getChildren().get(0);
                    assertEquals("Morning", t.getAccessibleHelp());
                    textShows(t, "Morning");
                })
                .is("no details", "[{src: " + q(PNG) + ", alt: \"Ridge\"}]", (n, r) -> {
                    assertEquals("Open image preview", ((Pane) n).getChildren().get(0).getAccessibleHelp());
                    textHides(n, "Morning");
                });
        out.add(gallery);

        var code = new Matrix.Fixture("CodeBlock", false)
                .arg("language", q("java")).arg("codeString", q("int x = 1;"));
        code.prop("language")
                .is(q("java"), (n, r) -> {
                    assertEquals("java", labelText(n, "openui-codeblock-lang"));
                    assertEquals("java code block", Rig.styledOne(n, "openui-codeblock-text").getAccessibleRoleDescription());
                    accessibleText(Rig.styledOne(n, "openui-codeblock-copy"), "Copy java code");
                })
                .is(q("python"), (n, r) -> assertEquals("python", labelText(n, "openui-codeblock-lang")));
        code.prop("codeString")
                .is(q("int x = 1;"), (n, r) -> {
                    TextFlow body = (TextFlow) Rig.styledOne(n, "openui-codeblock-text");
                    assertEquals("int x = 1;", Rig.flowText(body));
                    accessibleText(body, "int x = 1;");
                    assertFalse(Rig.styled(body, "openui-code-number").isEmpty(), "number token");
                })
                .is(q("// done\nreturn;"), (n, r) -> {
                    TextFlow body = (TextFlow) Rig.styledOne(n, "openui-codeblock-text");
                    assertEquals("// done\nreturn;", Rig.flowText(body));
                    assertFalse(Rig.styled(body, "openui-code-comment").isEmpty(), "comment token");
                });
        out.add(code);

        var inline = new Matrix.Fixture("InlineHeader", false).arg("heading", q("Cabins")).arg("description", q("Two left"));
        inline.prop("heading")
                .is(q("Cabins"), (n, r) -> {
                    assertEquals("Cabins", labelText(n, "openui-inline-header-heading"));
                    accessibleText(Rig.styledOne(n, "openui-inline-header-heading"), "Cabins");
                })
                .is(q("Decks"), (n, r) -> assertEquals("Decks", labelText(n, "openui-inline-header-heading")));
        inline.prop("description")
                .is(q("Two left"), (n, r) -> assertEquals("Two left", labelText(n, "openui-inline-header-desc")))
                .is("null", (n, r) -> shown(Rig.styledOne(n, "openui-inline-header-desc"), false));
        out.add(inline);
        return out;
    }

    /** TextContent renders the same in the standard and chat libraries. */
    static Matrix.Fixture textContent(boolean chat) {
        var text = new Matrix.Fixture("TextContent", chat).arg("text", q("Plain words"));
        text.prop("text")
                .is(q("Plain words"), (n, r) -> {
                    hasClass(n, "openui-text-content");
                    textShows(n, "Plain words");
                    accessibleText(n, "Plain words");
                })
                .is(q("Pack **light**"), (n, r) -> {
                    assertEquals(List.of("light"), boldRuns(n));
                    textHides(n, "**");
                })
                .is(q(""), (n, r) -> assertEquals("", Rig.text(n).strip()));
        text.enums("size", v -> (n, r) -> {
            onlyVariant(n, "openui-text-", v, List.of(dev.openuifx.components.content.ContentComponents.TEXT_SIZES));
            assertEquals(TEXT_PX.get(v), fontSize(n), 0.01, "font size for " + v);
        });
        return text;
    }
}
