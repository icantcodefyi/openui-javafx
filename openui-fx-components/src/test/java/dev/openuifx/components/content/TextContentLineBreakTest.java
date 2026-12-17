package dev.openuifx.components.content;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** react-ui renders TextContent with remark-breaks, so a single newline in a paragraph breaks the line. */
class TextContentLineBreakTest {
    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    private static List<String> paragraphs(Node root) {
        List<String> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (node instanceof TextFlow flow && flow.getStyleClass().contains("openui-md-paragraph")) {
            StringBuilder text = new StringBuilder();
            for (Node child : flow.getChildren()) if (child instanceof Text t) text.append(t.getText());
            out.add(text.toString());
            return;
        }
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collect(child, out);
    }

    @Test
    void textContentBreaksAtASingleNewline() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            Node node = ctx.render(new UINode("TextContent", "t", MapProps.of(
                    "text", "Line one  \nline **two**\n\nNext paragraph")));
            assertEquals(List.of("Line one\nline two", "Next paragraph"), paragraphs(node));
        });
    }

    @Test
    void markDownRendererStillJoinsLinesWithASpace() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            Node node = ctx.render(new UINode("MarkDownRenderer", "m", MapProps.of(
                    "textMarkdown", "Line one\nline two")));
            assertEquals(List.of("Line one line two"), paragraphs(node));
        });
    }

    @Test
    void switchingBreaksRebuildsTheParagraphs() {
        FxTestSupport.runOnFxAndWait(() -> {
            VBox box = MarkdownBuilder.create("a\nb");
            assertEquals(List.of("a b"), paragraphs(box));
            MarkdownBuilder.setLineBreaks(box, true);
            assertEquals(List.of("a\nb"), paragraphs(box));
            MarkdownBuilder.update(box, "a\nb\nc");
            assertEquals(List.of("a\nb\nc"), paragraphs(box));
        });
    }
}
