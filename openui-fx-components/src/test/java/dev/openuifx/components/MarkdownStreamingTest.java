package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Labeled;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class MarkdownStreamingTest {

    @Test
    void streamingKeepsCompletedBlocksAndSelectionAttached() {
        FxTestSupport.runOnFxAndWait(() -> {
            String prefix = "First paragraph.\n\nSecond **paragraph**.\n\nThird paragraph.\n\n";
            VBox box = MarkdownBuilder.create("");
            for (int end = 1; end <= prefix.length(); end++) {
                MarkdownBuilder.update(box, prefix.substring(0, end));
            }
            List<Node> completed = List.copyOf(box.getChildren());
            assertEquals(3, completed.size());
            Text text = (Text) ((TextFlow) completed.get(0)).getChildren().get(0);
            text.setSelectionStart(0);
            text.setSelectionEnd(5);
            for (Node block : completed) {
                block.parentProperty().addListener((observable, old, parent) -> assertSame(box, parent));
            }

            String tail = "Fourth paragraph.\n\nFifth paragraph.\n\n- One\n- Two\n\nEnd";
            for (int end = 1; end <= tail.length(); end++) {
                MarkdownBuilder.update(box, prefix + tail.substring(0, end));
                for (int i = 0; i < completed.size(); i++) {
                    assertSame(completed.get(i), box.getChildren().get(i));
                }
            }
            assertSame(text, ((TextFlow) completed.get(0)).getChildren().get(0));
            assertEquals(0, text.getSelectionStart());
            assertEquals(5, text.getSelectionEnd());
        });
    }

    @Test
    void fenceCanReinterpretAlreadyRenderedBlocks() {
        FxTestSupport.runOnFxAndWait(() -> {
            String intro = "Intro\n\n";
            String body = "## Title\n\n- first\n- second\n\n> quote\n";
            VBox box = MarkdownBuilder.create(intro + "``\n" + body);
            Node first = box.getChildren().get(0);
            String open = intro + "```md\n" + body;
            MarkdownBuilder.update(box, open);
            assertEquals(2, box.getChildren().size());
            assertTrue(box.getChildren().get(1).getStyleClass().contains("openui-codeblock"));
            assertEquals(snapshot(MarkdownBuilder.create(open)), snapshot(box));

            String full = open + "```\n\nAfter";
            MarkdownBuilder.update(box, open + "``");
            MarkdownBuilder.update(box, full);
            assertSame(first, box.getChildren().get(0));
            assertEquals(snapshot(MarkdownBuilder.create(full)), snapshot(box));
        });
    }

    @Test
    void everyRichPrefixMatchesFreshRender() {
        FxTestSupport.runOnFxAndWait(() -> {
            String markdown = """
                    # Heading **one**
                    First *with **nested** emphasis* and ~~old~~ [1].
                    See [`docs`](https://example.org/a(b)) and `x`.
                    > Quote
                    > continued
                    - Item
                      1. Nested
                    - Next
                    ---
                    Plain
                    Name | Value
                    --- | ---:
                    a | **1**
                    b | 2
                    Next paragraph
                    ```java
                    # literal

                    - still code
                    ```
                    ## After
                    Last **unfinished
                    """;
            // Streaming holds back unclosed markers, so the last block can change as well as grow.
            var streaming = new FakeRenderContext(StandardComponents.createRegistry());
            streaming.streaming = true;
            for (String sample : List.of(markdown, markdown.replace("\n", "\r\n"))) {
                for (var ctx : Arrays.asList(null, streaming)) {
                    VBox box = MarkdownBuilder.create(null, ctx);
                    for (int end = 0; end <= sample.length(); end++) {
                        String prefix = sample.substring(0, end);
                        MarkdownBuilder.update(box, prefix, ctx);
                        assertEquals(snapshot(MarkdownBuilder.create(prefix, ctx)), snapshot(box), "prefix length " + end);
                    }
                }
            }
        });
    }

    @Test
    void retainedLinkUsesCurrentContextEvenAfterEarlierEdit() {
        FxTestSupport.runOnFxAndWait(() -> {
            var registry = StandardComponents.createRegistry();
            var initial = new FakeRenderContext(registry);
            var current = new FakeRenderContext(registry);
            String link = "\n\n[Docs](https://example.org)";
            VBox box = MarkdownBuilder.create("Old" + link, initial);
            TextFlow block = (TextFlow) box.getChildren().get(1);
            Hyperlink docs = (Hyperlink) block.getChildren().get(0);
            current.streaming = true;
            MarkdownBuilder.update(box, "Longer replacement" + link + "\n\nTail", current);
            assertSame(block, box.getChildren().get(1));
            docs.fire();
            current.streaming = false;
            current.urlPolicy = url -> false;
            docs.fire();
            assertTrue(current.openedUrls.isEmpty());
            current.urlPolicy = url -> true;
            docs.fire();
            assertEquals(List.of("https://example.org"), current.openedUrls);
            assertTrue(initial.openedUrls.isEmpty());
            MarkdownBuilder.update(box, null);
            assertTrue(box.getChildren().isEmpty());
        });
    }

    /**
     * Every prefix of a streamed table against remark-gfm. The patterns mark each prefix that renders a
     * table with T; micromark-extension-gfm 3 gave them. None turns from a table back into text.
     */
    @Test
    void streamedTablesMatchRemarkAtEveryPrefix() {
        FxTestSupport.runOnFxAndWait(() -> {
            Map<String, String> remark = new LinkedHashMap<>();
            remark.put("Intro\n\n| a | b |\n|---|---|\n| 1 | 2 |\n| 3 | 4 |",
                    ".......................TTTTTTTTTTTTTTTTTTTTTTTT");
            remark.put("Name | Value\n--- | ---:\na | **1**\nb | 2",
                    "....................TTTTTTTTTTTTTTTTTTTT");
            remark.put("| x |\n|:-:|\n| 1 |", ".........TTTTTTTTT");
            var registry = StandardComponents.createRegistry();
            for (var entry : remark.entrySet()) {
                String source = entry.getKey();
                for (boolean truncated : new boolean[]{false, true}) {
                    var ctx = new FakeRenderContext(registry);
                    VBox box = MarkdownBuilder.create("", ctx, true);
                    StringBuilder shown = new StringBuilder();
                    for (int end = 0; end <= source.length(); end++) {
                        String prefix = source.substring(0, end);
                        ctx.truncated = value -> truncated;
                        MarkdownBuilder.update(box, prefix, ctx);
                        shown.append(hasTable(box) ? 'T' : '.');
                        if (!truncated) {
                            assertEquals(snapshot(MarkdownBuilder.create(prefix)), snapshot(box), "prefix length " + end);
                        }
                    }
                    assertEquals(entry.getValue(), shown.toString(), source);
                    assertTrue(shown.toString().matches("\\.*T*"), "no table turns back into text: " + shown);
                }
            }
        });
    }

    /**
     * While the string is still streaming, an unclosed marker at its end never shows: the content
     * already has the style the closed marker gives it, so every frame is a prefix of the finished
     * text, style included. The finished string renders as a fresh render does.
     */
    @Test
    void unclosedMarkersAtTheStreamEndAreHeldBack() {
        FxTestSupport.runOnFxAndWait(() -> {
            var registry = StandardComponents.createRegistry();
            // Each source streams from where its block structure is settled.
            Map<String, String> sources = new LinkedHashMap<>();
            sources.put("", "Say **bold**, *it*, _em_, `code`, ``a`b`` and ~~gone~~ done.");
            sources.put("Intro\n\n", "Mix **bold *both*** and __under__ then `x` end **");
            sources.put("# ", "Title with **bold** and `code`");
            sources.put("- ", "item **one**\n- item `two`");
            sources.put("| a | b |\n|---|---|\n", "| **x** | `y` |");
            sources.put("> ", "quote **bold\n> still** bold");
            for (var entry : sources.entrySet()) {
                String settled = entry.getKey();
                String source = settled + entry.getValue();
                var ctx = new FakeRenderContext(registry);
                ctx.truncated = value -> true;
                VBox box = MarkdownBuilder.create("", ctx, true);
                List<String> prefixes = new ArrayList<>();
                List<List<String>> frames = new ArrayList<>();
                for (int end = settled.length(); end <= source.length(); end++) {
                    String prefix = source.substring(0, end);
                    MarkdownBuilder.update(box, prefix, ctx);
                    // A line that is only a block marker so far, such as "-", is not a block yet.
                    if (prefix.substring(prefix.lastIndexOf('\n') + 1).strip().matches("[-#>]")) continue;
                    prefixes.add(prefix);
                    frames.add(styledChars(box));
                }
                ctx.truncated = value -> false;
                MarkdownBuilder.update(box, source, ctx);
                assertEquals(snapshot(MarkdownBuilder.create(source)), snapshot(box), source);
                List<String> finished = styledChars(box);
                for (int k = 0; k < frames.size(); k++) {
                    List<String> frame = frames.get(k);
                    assertTrue(frame.size() <= finished.size()
                                    && finished.subList(0, frame.size()).equals(frame),
                            prefixes.get(k) + " shows " + frame + ", finished " + finished);
                }
            }
        });
    }

    @ParameterizedTest
    @CsvSource({
            "**, **, openui-md-bold, 10000",
            "*, *, openui-md-italic, 1024",
            "`, `, openui-md-inline-code, 1024",
            "[, ](https://example.org), openui-md-link, 1024"
    })
    void longSpansKeepTheirFormattingAtEveryPrefix(String open, String close, String style, int length) {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(StandardComponents.createRegistry());
            ctx.truncated = value -> true;
            VBox box = MarkdownBuilder.create("", ctx);
            String body = "x".repeat(length);
            String source = open + body + close;
            for (int end = 1; end <= source.length(); end++) {
                MarkdownBuilder.update(box, source.substring(0, end), ctx);
                if (end <= open.length()) {
                    assertTrue(box.getChildren().isEmpty());
                    continue;
                }
                assertEquals(1, box.getChildren().size());
                var runs = ((TextFlow) box.getChildren().get(0)).getChildren();
                assertEquals(1, runs.size());
                Node run = runs.get(0);
                String shown = run instanceof Text text ? text.getText() : ((Labeled) run).getText();
                assertEquals(body.substring(0, Math.min(length, end - open.length())), shown);
                // A link label stays plain until the opening parenthesis arrives.
                if (!open.equals("[") || end >= open.length() + length + 2) {
                    assertTrue(run.getStyleClass().contains(style), "prefix length " + end);
                }
            }
            ctx.truncated = value -> false;
            MarkdownBuilder.update(box, source, ctx);
            assertEquals(snapshot(MarkdownBuilder.create(source, ctx)), snapshot(box));
            if (open.equals("[")) assertEquals("https://example.org", collect(box, Hyperlink.class).get(0).getUserData());
        });
    }

    /** A link shows its label from the first character, then as a link once its URL starts. */
    @Test
    void linkBracketsAreHeldBackWhileStreaming() {
        FxTestSupport.runOnFxAndWait(() -> {
            var registry = StandardComponents.createRegistry();
            String source = "See [the **docs**](https://x.org/a(b)) and ![logo](https://x.org/l.png) or [1] now";
            var ctx = new FakeRenderContext(registry);
            ctx.truncated = value -> true;
            VBox box = MarkdownBuilder.create("", ctx, true);
            for (int end = 0; end <= source.length(); end++) {
                String prefix = source.substring(0, end);
                MarkdownBuilder.update(box, prefix, ctx);
                String text = plainText(box);
                assertFalse(text.contains("[") || text.contains("]") || text.contains("(") || text.contains("**"),
                        prefix + " shows " + text);
                List<Hyperlink> links = collect(box, Hyperlink.class);
                if (prefix.contains("](h")) {
                    assertEquals("the docs", links.get(0).getAccessibleText(), prefix);
                    links.get(0).fire();
                }
            }
            assertTrue(ctx.openedUrls.isEmpty(), "a truncated URL never opens");
            ctx.truncated = value -> false;
            MarkdownBuilder.update(box, source, ctx);
            assertEquals(snapshot(MarkdownBuilder.create(source, ctx, true)), snapshot(box));
            assertEquals("https://x.org/a(b)", collect(box, Hyperlink.class).get(0).getUserData());
        });
    }

    /**
     * Only while the reply streams is anything held back. Once it finishes, unclosed markers are text,
     * as in CommonMark, and a box that held them back shows them.
     */
    @Test
    void finishedTextRendersUnclosedMarkersAsWritten() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(StandardComponents.createRegistry());
            for (String source : List.of("Say **bold", "Say `code", "Say ~~old", "Say [link", "Say [link](", "Note*")) {
                ctx.streaming = true;
                VBox box = MarkdownBuilder.create(source, ctx, true);
                assertNotEquals(source, plainText(box), source);
                ctx.streaming = false;
                MarkdownBuilder.update(box, source, ctx);
                assertEquals(source, plainText(box));
                assertTrue(collect(box, Hyperlink.class).isEmpty());
                assertEquals(snapshot(MarkdownBuilder.create(source, ctx, true)), snapshot(box), source);
            }
            // Markers inside a word, markers that cannot open and markers in a code block stream as written.
            ctx.streaming = true;
            for (String source : List.of("2*3 is", "snake_case", "a * b", "don`t", "```\n**x")) {
                VBox box = MarkdownBuilder.create(source, ctx, true);
                assertEquals(snapshot(MarkdownBuilder.create(source)), snapshot(box), source);
            }
        });
    }

    /** Streamed through a view, TextContent never shows the raw markers of its unfinished text. */
    @Test
    void textContentStreamsWithoutRawMarkers() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "root = Stack([TextContent(\"Say **bold**, `code`, ~~old~~ and [docs](https://x.org).\")])";
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 960, 600);
            for (int i = 0; i < source.length(); i++) {
                view.push(source.substring(i, i + 1));
                view.flush();
                for (String text : visible(view)) {
                    assertFalse(text.contains("*") || text.contains("`") || text.contains("~") || text.contains("["),
                            source.substring(0, i + 1) + " shows " + text);
                }
            }
            view.finish();
            view.flush();
            var batch = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(batch, 960, 600);
            batch.setText(source);
            batch.flush();
            assertEquals(visible(batch), visible(view));
            assertEquals(List.of("https://x.org"), collect(view, Hyperlink.class).stream().map(Hyperlink::getUserData).toList());
        });
    }

    private static List<String> visible(OpenUIView view) {
        view.applyCss();
        view.layout();
        return StreamingFidelityTest.visibleText(view).stream()
                .filter(s -> !s.startsWith("a11y:") && !s.startsWith("help:")).toList();
    }

    private static boolean hasTable(Node node) {
        return !collect(node, GridPane.class).isEmpty();
    }

    /** Each visible character with the style it renders in, after a mark for each block. */
    private static List<String> styledChars(VBox box) {
        List<String> out = new ArrayList<>();
        for (Node block : box.getChildren()) {
            out.add("<" + block.getStyleClass() + ">");
            flattenStyled(block, out);
        }
        return out;
    }

    private static void flattenStyled(Node node, List<String> out) {
        if (node instanceof Text text) {
            for (char c : text.getText().toCharArray()) out.add(c + " " + text.getStyleClass() + text.isStrikethrough());
        } else if (node instanceof Labeled label && label.getContentDisplay() != ContentDisplay.GRAPHIC_ONLY) {
            for (char c : label.getText().toCharArray()) out.add(c + " " + label.getStyleClass());
        } else if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) flattenStyled(child, out);
        }
    }

    private static String plainText(VBox node) {
        StringBuilder out = new StringBuilder();
        for (String c : styledChars(node)) if (!c.startsWith("<")) out.append(c.charAt(0));
        return out.toString();
    }

    private static <T extends Node> List<T> collect(Node node, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(node)) out.add(type.cast(node));
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) out.addAll(collect(child, type));
        }
        return out;
    }

    private static String snapshot(Node node) {
        StringBuilder out = new StringBuilder(node.getClass().getSimpleName())
                .append('[').append(node.getStyleClass()).append(',').append(node.getAccessibleRole())
                .append(',').append(node.getAccessibleRoleDescription()).append(',').append(node.getAccessibleText())
                .append(',').append(node.getAccessibleHelp()).append(',').append(node.getUserData());
        if (node instanceof Text text) out.append(',').append(text.getText());
        if (node instanceof TextFlow flow) out.append(',').append(flow.getTextAlignment());
        if (node instanceof Labeled label) {
            out.append(',').append(label.getText()).append(',').append(label.getAlignment());
            if (label.getGraphic() != null) out.append(snapshot(label.getGraphic()));
        } else if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) out.append(snapshot(child));
        }
        return out.append(']').toString();
    }

    @Test
    void reportAppendTimings() {
        for (int paragraphs : new int[]{300, 600}) {
            FxTestSupport.runOnFxAndWait(() -> measureAppends(paragraphs));
        }
    }

    private static void measureAppends(int paragraphs) {
        StringBuilder source = new StringBuilder();
        for (int i = 1; i <= paragraphs; i++) {
            source.append("Paragraph ").append(i).append(" with **bold** and *italic* text.\n\n");
        }
        VBox box = MarkdownBuilder.create(source.toString());
        Scene scene = new Scene(box, 960, 720);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        box.applyCss();
        box.layout();

        long[] samples = new long[100];
        for (int i = -20; i < samples.length; i++) {
            String markdown = source.append(" more words here").toString();
            long start = System.nanoTime();
            MarkdownBuilder.update(box, markdown);
            box.applyCss();
            box.layout();
            if (i >= 0) samples[i] = System.nanoTime() - start;
        }
        assertEquals(paragraphs + 1, box.getChildren().size());
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT, "Markdown streaming %d paragraphs: median %.3f ms, p95 %.3f ms%n",
                paragraphs, (samples[49] + samples[50]) / 2e6, samples[94] / 1e6);
    }
}
