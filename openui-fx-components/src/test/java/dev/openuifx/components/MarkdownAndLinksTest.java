package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Markdown link activation (host URL policy, allowed/rejected schemes,
 * mouse + keyboard Enter activation, streaming gating), GFM pipe tables,
 * nested inline formatting (bold-in-italic, inline code in links), and nested lists.
 */
class MarkdownAndLinksTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void markdownLinksRouteThroughOpenUIViewUrlOpenerAndEnforceSchemePolicy() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            List<String> opened = new ArrayList<>();
            view.setUrlOpener(opened::add);
            new Scene(view, 640, 400);

            String program = """
                    root = Stack([md, cal])
                    md = MarkDownRenderer("Visit [Docs](https://openui.dev/docs), [Http](http://example.org), [BadJS](javascript:alert(1)), [BadFile](file:///etc/passwd), [Mail](mailto:ops@openui.dev).")
                    cal = Callout("info", "Note", "Check [Status](https://status.openui.dev).")
                    """;

            // While streaming, links must not fire
            view.push(program);
            view.flush();
            List<Hyperlink> streamingLinks = findAll(view, Hyperlink.class);
            assertEquals(6, streamingLinks.size());
            streamingLinks.get(0).fire();
            assertTrue(opened.isEmpty(), "Links must not open while streaming");

            // After finish, https and http are allowed; javascript, file, mailto are refused by default
            view.finish();
            view.flush();
            List<Hyperlink> links = findAll(view, Hyperlink.class);
            links.get(0).fire(); // https via click/action
            // Keyboard Enter activation on http link
            links.get(1).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            links.get(2).fire(); // javascript: refused
            links.get(3).fire(); // file: refused
            links.get(4).fire(); // mailto: refused by default
            links.get(5).fire(); // link inside Callout

            assertEquals(List.of("https://openui.dev/docs", "http://example.org", "https://status.openui.dev"), opened);

            // Host policy explicitly permitting mailto:
            opened.clear();
            view.setUrlPolicy(url -> url.startsWith("mailto:") || url.startsWith("https://"));
            links.get(4).fire(); // mailto now allowed
            links.get(2).fire(); // javascript still refused
            links.get(1).fire(); // http refused under custom https/mailto policy
            assertEquals(List.of("mailto:ops@openui.dev"), opened);
        });
    }

    @Test
    void markdownSupportsGfmTablesNestedInlineFormattingAndNestedLists() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            String md = """
                    *Italic with **bold inside** and `code`* and **bold with *italic*** plus ***both*** and snake_case_id.

                    See [`render()` API](https://openui.dev/api/render) for details.

                    | Service | Latency | Docs |
                    | :--- | ---: | :---: |
                    | **gateway** | `18ms` | [Spec](https://openui.dev/spec) |
                    | ledger | 42ms | [Ref](https://openui.dev/ref) |

                    - Top bullet
                      - Nested bullet
                        - Deep bullet
                    1. First ordered
                      1. Sub ordered A
                      2. Sub ordered B
                    2. Second ordered
                    """;

            // TextContent parses GFM upstream, as react-ui renders it with remark-gfm.
            Node rendered = ctx.render(new UINode("TextContent", "md-rich", MapProps.of("text", md)));

            // 1. Nested bold inside italic & italic inside bold & triple ***both***
            List<Text> texts = findAll(rendered, Text.class);
            assertTrue(texts.stream().anyMatch(t -> "bold inside".equals(t.getText())
                    && t.getStyleClass().contains("openui-md-bold")
                    && t.getStyleClass().contains("openui-md-italic")),
                    "Bold inside italic should carry both bold and italic classes");
            assertTrue(texts.stream().anyMatch(t -> "italic".equals(t.getText())
                    && t.getStyleClass().contains("openui-md-bold")
                    && t.getStyleClass().contains("openui-md-italic")),
                    "Italic inside bold should carry both classes");
            assertTrue(texts.stream().anyMatch(t -> "both".equals(t.getText())
                    && t.getStyleClass().contains("openui-md-bold")
                    && t.getStyleClass().contains("openui-md-italic")));
            assertTrue(texts.stream().anyMatch(t -> t.getText().contains("snake_case_id")
                    && !t.getStyleClass().contains("openui-md-italic")),
                    "snake_case_id must not be italicized");

            // 2. Inline code inside link
            Hyperlink codeLink = findAll(rendered, Hyperlink.class).stream()
                    .filter(l -> "https://openui.dev/api/render".equals(l.getUserData()))
                    .findFirst().orElseThrow();
            assertEquals("render() API", codeLink.getAccessibleText());
            assertNotNull(codeLink.getGraphic(), "Link containing inline code should use rich graphic");
            List<Label> inlineCodeInLink = findAll(codeLink.getGraphic(), Label.class).stream()
                    .filter(l -> l.getStyleClass().contains("openui-md-inline-code")).toList();
            assertEquals(1, inlineCodeInLink.size());
            assertEquals("render()", inlineCodeInLink.get(0).getText());
            codeLink.fire();
            assertEquals(List.of("https://openui.dev/api/render"), ctx.openedUrls);

            // 3. GFM Pipe Table
            GridPane table = findFirst(rendered, GridPane.class);
            assertNotNull(table, "Markdown pipe table should render as a GridPane");
            assertTrue(table.getStyleClass().contains("openui-md-table"));
            assertEquals(AccessibleRole.TABLE_VIEW, table.getAccessibleRole());
            List<Hyperlink> tableLinks = findAll(table, Hyperlink.class);
            assertEquals(2, tableLinks.size());
            tableLinks.get(0).fire();
            assertTrue(ctx.openedUrls.contains("https://openui.dev/spec"));

            // 4. Nested lists preserve depth indentation and per-level numbering
            List<HBox> listRows = findAll(rendered, HBox.class).stream()
                    .filter(h -> h.getProperties().containsKey("openui.md.list.depth")).toList();
            assertEquals(7, listRows.size());
            assertEquals(0, listRows.get(0).getProperties().get("openui.md.list.depth"));
            assertEquals(1, listRows.get(1).getProperties().get("openui.md.list.depth"));
            assertEquals(2, listRows.get(2).getProperties().get("openui.md.list.depth"));
            assertTrue(listRows.get(1).getPadding().getLeft() > listRows.get(0).getPadding().getLeft());
            assertTrue(listRows.get(2).getPadding().getLeft() > listRows.get(1).getPadding().getLeft());

            // Ordered sub-list numbering resets cleanly per level
            Label firstOrd = (Label) listRows.get(3).getChildren().get(0);
            Label subOrdA = (Label) listRows.get(4).getChildren().get(0);
            Label subOrdB = (Label) listRows.get(5).getChildren().get(0);
            Label secondOrd = (Label) listRows.get(6).getChildren().get(0);
            assertEquals("1.", firstOrd.getText());
            assertEquals("1.", subOrdA.getText());
            assertEquals("2.", subOrdB.getText());
            assertEquals("2.", secondOrd.getText());
        });
    }

    @Test
    void markdownHandlesPartialStreamingAndMalformedSyntaxSafely() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.streaming = true;
            for (String partial : List.of(
                    "",
                    "```java\nint x = 1;",
                    "**unclosed bold and *unclosed italic and `unclosed code",
                    "[incomplete link](https://example",
                    "| Only header |\n| not a sep |",
                    "[bad url](ht tp://not valid uri)"
            )) {
                assertDoesNotThrow(() -> {
                    Node n = ctx.render(new UINode("MarkDownRenderer", "md-p", MapProps.of("textMarkdown", partial)));
                    assertNotNull(n);
                });
            }
            // Malformed URL link refuses activation without throwing
            ctx.streaming = false;
            Node n = ctx.render(new UINode("MarkDownRenderer", "md-bad",
                    MapProps.of("textMarkdown", "[Bad](ht tp://broken uri)")));
            Hyperlink bad = findFirst(n, Hyperlink.class);
            assertNotNull(bad);
            assertDoesNotThrow(bad::fire);
            assertTrue(ctx.openedUrls.isEmpty());
        });
    }

    /** TextContent parses GFM upstream: a task item keeps its bullet and shows a disabled checkbox. */
    @Test
    void gfmTaskListItemsRenderAsDisabledCheckBoxes() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            Node rendered = ctx.render(new UINode("TextContent", "tasks", MapProps.of("text", String.join("\n",
                    "- [x] Ship **schema**",
                    "- [ ] Write docs",
                    "  - [X] nested",
                    "1. [ ] ordered",
                    "- [x]",
                    "- [y] not a task",
                    "- plain"))));
            List<CheckBox> boxes = findAll(rendered, CheckBox.class);
            assertEquals(List.of(true, false, true, false), boxes.stream().map(CheckBox::isSelected).toList());
            for (CheckBox box : boxes) {
                assertTrue(box.isDisabled());
                assertFalse(box.isFocusTraversable());
            }
            assertEquals("Ship schema", boxes.get(0).getAccessibleText());
            HBox first = (HBox) boxes.get(0).getParent();
            assertEquals("\u2022", ((Label) first.getChildren().get(0)).getText(), "the bullet stays");
            String firstText = findAll(first, Text.class).stream().map(Text::getText).reduce("", String::concat);
            assertFalse(firstText.contains("[x]"));
            String all = findAll(rendered, Text.class).stream().map(Text::getText).reduce("", String::concat);
            assertTrue(all.contains("[x]") && all.contains("[y] not a task"), "markers without content stay text");
        });
    }

    /**
     * react-ui renders TextContent and the ContextCardItem body with remark-gfm, and MarkDownRenderer, Callout
     * and Steps with plain CommonMark, where GFM's strikethrough, tables, task items and bare URLs stay text.
     */
    @Test
    void onlyGfmComponentsRenderGfmSyntax() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            String md = String.join("\n",
                    "Keep ~~old~~ and ~1 day, see https://openui.dev/docs.",
                    "",
                    "| a | b |",
                    "|---|---|",
                    "| 1 | 2 |",
                    "",
                    "- [x] done");
            for (var gfm : List.of(
                    new UINode("TextContent", "t", MapProps.of("text", md)),
                    new UINode("ContextCardItem", "c", MapProps.of("id", "c", "title", "T", "body", md)))) {
                Node rendered = ctx.render(gfm);
                Text struck = findAll(rendered, Text.class).stream().filter(t -> t.getText().equals("old")).findFirst().orElseThrow();
                assertTrue(struck.isStrikethrough(), gfm.type());
                assertTrue(text(rendered).contains("~1 day"), "a single tilde stays text");
                assertNotNull(findFirst(rendered, GridPane.class), gfm.type());
                assertEquals(1, findAll(rendered, CheckBox.class).size(), gfm.type());
                List<Hyperlink> links = findAll(rendered, Hyperlink.class);
                assertEquals(List.of("https://openui.dev/docs"), links.stream().map(Hyperlink::getUserData).toList(), gfm.type());
                assertEquals("https://openui.dev/docs", links.get(0).getText(), "the trailing period is not part of the link");
            }
            for (var plain : List.of(
                    new UINode("MarkDownRenderer", "m", MapProps.of("textMarkdown", md)),
                    new UINode("Callout", "k", MapProps.of("variant", "info", "title", "T", "description", md)),
                    new UINode("StepsItem", "s", MapProps.of("title", "T", "details", md)))) {
                Node rendered = ctx.render(plain);
                String all = text(rendered);
                assertTrue(all.contains("Keep ~~old~~ and ~1 day"), plain.type() + ": " + all);
                assertTrue(findAll(rendered, Text.class).stream().noneMatch(Text::isStrikethrough), plain.type());
                assertNull(findFirst(rendered, GridPane.class), plain.type());
                assertTrue(all.contains("| a | b |"), plain.type());
                assertTrue(findAll(rendered, CheckBox.class).isEmpty(), plain.type());
                assertTrue(all.contains("[x] done"), plain.type());
                assertTrue(findAll(rendered, Hyperlink.class).isEmpty(), plain.type());
                assertTrue(all.contains("https://openui.dev/docs."), plain.type());
            }
            // Switching the flag rebuilds what is already shown.
            var box = MarkdownBuilder.create("~~keep~~", null, true);
            assertTrue(findAll(box, Text.class).get(0).isStrikethrough());
            MarkdownBuilder.setGfm(box, false);
            assertEquals("~~keep~~", text(box));
            assertTrue(findAll(box, Text.class).stream().noneMatch(Text::isStrikethrough));
        });
    }

    /** CommonMark's angle autolinks work everywhere. GFM adds bare URLs, www. addresses and email addresses. */
    @Test
    void autolinksFollowCommonMarkAndGfm() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            String md = "Go to <https://openui.dev/a> or <ops@openui.dev>, (www.openui.dev/b_c) and mail team@openui.dev. "
                    + "Not http:// alone, x.https://no.dev or a_b.example_.com, nor `https://code.dev`.";
            Node gfm = ctx.render(new UINode("TextContent", "t", MapProps.of("text", md)));
            assertEquals(List.of("https://openui.dev/a", "mailto:ops@openui.dev", "http://www.openui.dev/b_c", "mailto:team@openui.dev"),
                    findAll(gfm, Hyperlink.class).stream().map(Hyperlink::getUserData).toList());
            assertEquals(List.of("https://openui.dev/a", "ops@openui.dev", "www.openui.dev/b_c", "team@openui.dev"),
                    findAll(gfm, Hyperlink.class).stream().map(Hyperlink::getText).toList());
            Node plain = ctx.render(new UINode("MarkDownRenderer", "m", MapProps.of("textMarkdown", md)));
            assertEquals(List.of("https://openui.dev/a", "mailto:ops@openui.dev"),
                    findAll(plain, Hyperlink.class).stream().map(Hyperlink::getUserData).toList());
            assertTrue(text(plain).contains("(www.openui.dev/b_c) and mail team@openui.dev."));
        });
    }

    /** GFM tables, checked against micromark-extension-gfm 3 (remark-gfm 4). */
    @Test
    void gfmTableDelimiterRowsFollowRemarkGfm() {
        FxTestSupport.runOnFxAndWait(() -> {
            // A delimiter cell needs one dash, and the delimiter row as many cells as the header row.
            for (String table : List.of(
                    "| a | b |\n|-|-|\n| 1 | 2 |",
                    "a|b\n-|-",
                    "| a |\n| - |",
                    "a\n:-",
                    "a\n|-",
                    "|a|\n|:-:|")) {
                assertNotNull(findFirst(MarkdownBuilder.create(table), GridPane.class), table);
            }
            for (String paragraph : List.of(
                    "| a | b |\n|---|\n| 1 |",
                    "| a |\n|-|-|",
                    "| a | b |\n|:|-|",
                    "a | b\n- | -",
                    "| a |\n-")) {
                VBox box = MarkdownBuilder.create(paragraph);
                assertNull(findFirst(box, GridPane.class), paragraph);
                assertTrue(text(box).startsWith(paragraph.substring(0, paragraph.indexOf('\n'))), paragraph);
            }
            assertEquals("| a | b |\n|---|\n| 1 |".replace('\n', ' '),
                    text(MarkdownBuilder.create("| a | b |\n|---|\n| 1 |")));

            // A row needs no pipe. A blank line or another block ends the table.
            VBox rows = MarkdownBuilder.create("| a | b |\n|-|-|\n| 1 | 2 |\nplain row\n> quote");
            GridPane grid = findFirst(rows, GridPane.class);
            assertEquals("Markdown table with 2 columns and 2 rows", grid.getAccessibleText());
            assertTrue(text(grid).contains("plain row"));
            assertEquals(2, rows.getChildren().size());
            VBox list = MarkdownBuilder.create("| a |\n|-|\n| 1 |\n- li");
            assertEquals(2, list.getChildren().size());
            assertEquals("Markdown table with 1 columns and 1 rows", findFirst(list, GridPane.class).getAccessibleText());
        });
    }

    /** CommonMark code spans: a backtick string closes on the next one of the same length. */
    @Test
    void codeSpansMatchBacktickStringsOfEqualLength() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            Node rendered = ctx.render(new UINode("TextContent", "code", MapProps.of("text", "A ``a`b`` B")));
            assertEquals(List.of("a`b"), codes(rendered));
            assertEquals("A  B", text(rendered));

            assertEquals(List.of("`a`"), codes(MarkdownBuilder.create("`` `a` ``")));
            assertEquals(List.of(" a "), codes(MarkdownBuilder.create("`  a  `")), "one space is stripped from each side");
            assertEquals(List.of(" "), codes(MarkdownBuilder.create("` `")), "a span of spaces keeps them");
            assertEquals(List.of("a b"), codes(MarkdownBuilder.create("` a\nb `")), "a line ending is a space");
            assertEquals(List.of("a\\"), codes(MarkdownBuilder.create("`a\\`")), "a backslash is literal");

            // Runs of other lengths are content. An unmatched backtick string is literal text, all of it.
            assertEquals(List.of("a` and ```b"), codes(MarkdownBuilder.create("``a` and ```b``")));
            VBox unmatched = MarkdownBuilder.create("``a` and ```b");
            assertEquals(List.of(), codes(unmatched));
            assertEquals("``a` and ```b", text(unmatched));

            // Code spans take precedence over emphasis and link brackets.
            VBox bold = MarkdownBuilder.create("**x ``a`b`` y**");
            assertEquals(List.of("a`b"), codes(bold));
            assertTrue(findAll(bold, Text.class).stream().allMatch(t -> t.getStyleClass().contains("openui-md-bold")));
            VBox notBold = MarkdownBuilder.create("**x ``a**`` y");
            assertEquals(List.of("a**"), codes(notBold));
            assertTrue(text(notBold).startsWith("**x "));
            Hyperlink link = findFirst(MarkdownBuilder.create("[``a]b``](https://x.org)"), Hyperlink.class);
            assertEquals("https://x.org", link.getUserData());
            assertEquals("a]b", link.getAccessibleText());
        });
    }

    /** react-ui's TextCallout puts its description in a span as plain text: no Markdown, white space folded. */
    @Test
    void textCalloutDescriptionIsPlainText() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view, 320, 300);
            view.setText("root = TextCallout(\"info\", \"Title\", \"**bold** [open](https://example.com)\\n\\n- item and a long tail that has to wrap onto the next line\")");
            view.finish();
            view.flush();
            view.applyCss();
            view.layout();
            assertTrue(findAll(view, Hyperlink.class).isEmpty());
            Label desc = (Label) view.lookup(".openui-text-callout-desc");
            assertEquals("**bold** [open](https://example.com) - item and a long tail that has to wrap onto the next line", desc.getText());
            assertTrue(desc.isWrapText());
            assertTrue(desc.getHeight() > desc.getFont().getSize() * 2.5, "the description wraps instead of cutting off");
            assertTrue(findAll(view, Text.class).stream().noneMatch(t -> t.getStyleClass().contains("openui-md-bold")));
        });
    }

    @Test
    void fencedCodeRendersAsHighlightedCodeBlock() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (String program : List.of(
                    "root = MarkDownRenderer(\"```js title\\n  const x = 1;\\n```\")",
                    "root = TextContent(\"```js\\nconst x = 1;\\n```\")")) {
                OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
                new Scene(view, 480, 300);
                view.setText(program);
                view.finish();
                view.flush();
                view.applyCss();
                // react-ui's MarkDownRenderer hands fenced code to its CodeBlock, so the fence looks like one.
                var body = (javafx.scene.text.TextFlow) view.lookup(".openui-markdown .openui-codeblock-text");
                assertNotNull(body, program);
                assertEquals("js", ((Label) view.lookup(".openui-codeblock-lang")).getText());
                assertNotNull(view.lookup(".openui-codeblock-copy"));
                assertEquals("const x = 1;", text(body));
                Text keyword = (Text) body.lookup(".openui-code-keyword");
                assertEquals("const", keyword.getText());
                Text plain = (Text) body.lookup(".openui-code-plain");
                assertEquals(javafx.scene.paint.Color.web("#ECE8DE"), plain.getFill(), program);
            }

            OpenUIView bare = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(bare, 480, 300);
            bare.setText("root = MarkDownRenderer(\"```\\nplain\\n```\")");
            bare.finish();
            bare.flush();
            assertEquals("text", ((Label) bare.lookup(".openui-codeblock-lang")).getText());
        });
    }

    private static List<String> codes(Node root) {
        return findAll(root, Label.class).stream()
                .filter(l -> l.getStyleClass().contains("openui-md-inline-code")).map(Label::getText).toList();
    }

    private static String text(Node root) {
        return findAll(root, Text.class).stream().map(Text::getText).reduce("", String::concat);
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
