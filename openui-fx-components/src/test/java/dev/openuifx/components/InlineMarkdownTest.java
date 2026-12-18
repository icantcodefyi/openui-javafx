package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The short text slots that react-ui 0.20.6 renders with its InlineMarkdownRenderer: InlineHeader,
 * EntityList, OptionCard, Text, BoldText, ImageText, IconText and ImageTextLarge.
 */
class InlineMarkdownTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        ComponentFonts.ensureLoaded();
        registry = StandardComponents.createRegistry();
    }

    private static final String SLOTS = """
            root = Stack([header, list, texts, cards, options])
            header = InlineHeader("**Cabins** left", "Book *soon* at [rates](https://example.com/r)")
            list = EntityList([{left: "**Fuel**", right: "`$40`"}], "default", {left: "# Item", right: "- Price"})
            texts = Stack([Text("text", "Plain **strong**", "with _care_"), BoldText("text", "Total `x`", "~~was~~ now")])
            cards = Stack([ImageText("https://example.com/a.png", "a", "**Title**", "sub *it*"), IconText(Icon("star"), "neutral", "m", "**Icon** title", "plain"), ImageTextLarge("https://example.com/b.png", "b", "Large **title**")])
            options = OptionCards("plan", "single", [OptionCard("a", "**Pro** plan", "`$9` a month")])
            """;

    @Test
    void eachSlotRendersInlineMarkdownAsTheReferenceDoes() {
        withView(SLOTS, view -> {
            Map<String, MarkdownLabel> labels = labels(view).stream()
                    .collect(Collectors.toMap(Label::getText, l -> l, (a, b) -> a));
            for (String text : List.of("Cabins left", "Book soon at rates", "Fuel", "$40", "Item", "Price",
                    "Plain strong", "with care", "Total x", "was now", "Title", "sub it", "Icon title", "Large title",
                    "Pro plan", "$9 a month")) {
                MarkdownLabel label = labels.get(text);
                assertNotNull(label, text + " in " + labels.keySet());
                assertFalse(label.getText().contains("*") || label.getText().contains("`"), text);
            }
            // Text without Markdown stays a plain label.
            assertNull(labels.get("plain").getGraphic());
            assertNull(labels.get("Item").getGraphic(), "a heading marker alone flattens to plain text");

            MarkdownLabel plainStrong = labels.get("Plain strong");
            Text regular = run(plainStrong, "Plain ");
            Text strong = run(plainStrong, "strong");
            assertEquals(plainStrong.getTextFill(), regular.getFill(), "runs keep the slot's color");
            assertEquals(plainStrong.getTextFill(), strong.getFill());
            assertEquals(plainStrong.getFont().getSize(), strong.getFont().getSize(), "runs keep the slot's size");
            assertNotEquals(regular.getFont().getName(), strong.getFont().getName(), "bold run");
            // IBM Plex Sans has an italic. The bundled Plex Mono has none, so a mono slot stays upright.
            assertTrue(run(labels.get("Book soon at rates"), "soon").getFont().getStyle().toLowerCase().contains("italic"));
            assertNotNull(run(labels.get("with care"), "care"));
            assertTrue(run(labels.get("was now"), "was").isStrikethrough());

            assertTrue(runs(labels.get("$40")).stream().anyMatch(n -> n.getStyleClass().contains("openui-md-inline-code")));
            Hyperlink link = (Hyperlink) runs(labels.get("Book soon at rates")).stream()
                    .filter(Hyperlink.class::isInstance).findFirst().orElseThrow();
            assertEquals("https://example.com/r", link.getUserData());
            assertEquals("rates", link.getText());
        });
    }

    @Test
    void aMarkdownSlotWrapsLikeAWrappingLabel() {
        withView("root = InlineHeader(\"x\", \"A **long** description that has to wrap onto several lines when its column is narrow\")", view -> {
            MarkdownLabel desc = labels(view).stream().filter(l -> l.getGraphic() != null).findFirst().orElseThrow();
            double wide = desc.prefHeight(2000);
            double narrow = desc.prefHeight(120);
            assertTrue(narrow > wide * 2, "wraps: " + wide + " -> " + narrow);
            assertTrue(desc.minWidth(-1) < 120);
        });
    }

    @Test
    void anUnclosedMarkerStreamsAsTextContentDoes() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view, 600, 400);
            String program = "root = InlineHeader(\"Book **soon** now\")";
            List<String> seen = new ArrayList<>();
            for (int i = 0; i < program.length(); i++) {
                view.push(program.substring(i, i + 1));
                view.flush();
                labels(view).stream().findFirst().ifPresent(l -> seen.add(l.getText()));
            }
            assertTrue(seen.stream().noneMatch(text -> text.contains("*")), "no raw marker while streaming: " + seen);
            assertTrue(seen.contains("Book soo"), "the open marker's content shows: " + seen);
            MarkdownLabel streamed = labels(view).get(0);
            view.finish();
            view.flush();
            MarkdownLabel finished = labels(view).get(0);
            assertSame(streamed, finished);
            assertEquals("Book soon now", finished.getText());
            assertNotEquals(run(finished, "Book ").getFont().getName(), run(finished, "soon").getFont().getName());
        });
    }

    @Test
    void unchangedMarkdownSlotsAreSkippedWhileOtherTextStreams() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view, 600, 400);
            view.push("root = Stack([EntityList([{left: \"**Fuel**\", right: \"`$40`\"}]), TextContent(\"a");
            view.flush();
            view.push("b");
            view.flush();
            Node list = view.lookup(".openui-entity-list");
            Object rendered = list.getProperties().get(FxComponent.RENDERED);
            for (char c : "cdefg hij".toCharArray()) {
                view.push(String.valueOf(c));
                view.flush();
            }
            assertEquals(rendered, list.getProperties().get(FxComponent.RENDERED));
        });
    }

    @Test
    void flattenedBlocksReadAsOneLine() {
        assertEquals("Title", MarkdownLabel.plainText("# Title"));
        assertEquals("one two", MarkdownLabel.plainText("one\ntwo"));
        assertEquals("ab", MarkdownLabel.plainText("- a\n- b"));
        assertEquals("quoted", MarkdownLabel.plainText("> quoted"));
        assertEquals("3 items", MarkdownLabel.plainText("3 items"));
        assertEquals("$1,200", MarkdownLabel.plainText("$1,200"));
        assertEquals("+4.2%", MarkdownLabel.plainText("+4.2%"));
    }

    private static Text run(MarkdownLabel label, String text) {
        return runs(label).stream().filter(Text.class::isInstance).map(Text.class::cast)
                .filter(t -> t.getText().equals(text)).findFirst()
                .orElseThrow(() -> new AssertionError("no run \"" + text + "\" in " + label.getText()));
    }

    private static List<Node> runs(MarkdownLabel label) {
        assertInstanceOf(TextFlow.class, label.getGraphic(), label.getText());
        return ((TextFlow) label.getGraphic()).getChildren();
    }

    private static List<MarkdownLabel> labels(Node root) {
        List<MarkdownLabel> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Node node, List<MarkdownLabel> out) {
        if (node instanceof MarkdownLabel label) out.add(label);
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, out);
    }

    private static void withView(String program, Consumer<OpenUIView> test) {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view, 800, 600);
            view.setText(program);
            view.flush();
            view.applyCss();
            view.layout();
            test.accept(view);
        });
    }
}
