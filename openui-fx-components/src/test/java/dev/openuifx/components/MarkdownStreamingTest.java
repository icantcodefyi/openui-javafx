package dev.openuifx.components;

import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Labeled;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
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
            for (String sample : List.of(markdown, markdown.replace("\n", "\r\n"))) {
                VBox box = MarkdownBuilder.create(null);
                for (int end = 0; end <= sample.length(); end++) {
                    String prefix = sample.substring(0, end);
                    MarkdownBuilder.update(box, prefix);
                    assertEquals(snapshot(MarkdownBuilder.create(prefix)), snapshot(box), "prefix length " + end);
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
