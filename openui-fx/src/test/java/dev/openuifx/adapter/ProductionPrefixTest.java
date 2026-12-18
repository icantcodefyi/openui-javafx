package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.api.*;
import dev.openuifx.components.StandardComponents;
import javafx.scene.*;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.*;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class ProductionPrefixTest {
    private int compared, equal, identities, followed, notices, pending;
    private int aligned, accordion;

    @Test void everyProductionPrefix() throws Exception {
        var cases = new ArrayList<>(StreamingCases.all());
        cases.addAll(strings());
        var registry = fx(ProductionPrefixTest::observedRegistry);
        for (var test : cases) compare(test, registry);
        var counts = Map.of("compared", compared, "equal", equal, "identities", identities,
                "aligned", aligned, "accordion", accordion, "finished", cases.size(),
                "autoFollow", followed, "deferredNotice", notices, "rule7", pending);
        StreamingCases.report("prefix-production", counts);
        System.out.println("Production prefixes " + counts);
        // No prefix shows a message the one-shot render lacks: an empty table or chart says nothing.
        assertEquals(compared, aligned + notices + pending);
        // Unknown calls in content slots show their notice in place while streaming, as the batch render does.
        assertEquals(0, notices);
        assertEquals(1, pending);
        assertTrue(identities > 0 && followed > 0 && accordion > 0);
    }

    /**
     * Strings that keep their raw text, split surrogate pairs, a total over data written after it,
     * and branches that evaluation does or does not reach while a name is still to come.
     */
    static List<StreamingCases> strings() {
        var standard = dev.openuifx.StandardLibrary.load();
        return List.of(
                new StreamingCases("codeblock-regex", "root = CodeBlock(\"python\", \"import re\nprint(re.findall('\\d+', s))\")\n", standard),
                new StreamingCases("escape-turns-raw", "root = TextContent(\"tab\\there \\q\ny\")\n", standard),
                new StreamingCases("backslash-line-break", "root = TextContent(\"a\\\nb\\u0021\")\n", standard),
                new StreamingCases("surrogate-raw", "root = TextContent(\"Hi \uD83D\uDE00 there\")\n", standard),
                new StreamingCases("surrogate-escaped", "root = TextContent(\"Hi \\uD83D\\uDE00 there\")\n", standard),
                new StreamingCases("total-data-last", "root = Card([header, body])\nbody = TextContent(\"Body \" + total)\n"
                        + "total = @Sum(prices)\nprices = [1, 2, 3.5, 40]\n", standard),
                new StreamingCases("ternary-comment", "$f = false\nroot = $f ? TextContent(\"yes\") :\n// comment\nTextContent(\"no\")\n", standard),
                new StreamingCases("exponent-operator", "x = 5\nroot = TextContent(\"v \" + (1e-x) + (1e+ 2))\n", standard),
                new StreamingCases("skipped-branch", "root = Stack([TextContent(true ? \"Ready\" : later)])\nother = 1\n"
                        + "later = \"Never\"\n", standard),
                new StreamingCases("settled-branches", "ok = 2 > 1\nmode = \"b\"\nlabel = ok ? \"Ready\" : later\n"
                        + "root = Stack([TextContent(\"Status: \" + label), TextContent(ok && later ? \"A\" : \"B\"),\n"
                        + "  TextContent(mode == \"a\" ? later : mode == \"b\" ? \"Second\" : later), TextContent(flag ? \"On\" : \"Off\")])\n"
                        + "flag = true\nlater = \"Late\"\n", standard));
    }

    // Record the key on each real component root. Leave all rendering and update decisions to the catalog.
    private static ComponentRegistry observedRegistry() {
        var registry = StandardComponents.createRegistry();
        registry.all().forEach((type, delegate) -> registry.register(type, new FxComponent() {
            public Node create(UINode ui, RenderContext ctx) {
                Node node;
                try {
                    node = delegate.create(ui, ctx);
                } catch (RuntimeException e) {
                    throw new AssertionError("Failed to create " + ui.key(), e);
                }
                node.getProperties().put(Key.class, new Key(type, ui.key()));
                if (type.equals("Tabs")) node.getProperties().put("test.items", ui.props().children("items"));
                return node;
            }
            public boolean update(Node node, UINode ui, RenderContext ctx) {
                try {
                    return delegate.update(node, ui, ctx);
                } catch (RuntimeException e) {
                    throw new AssertionError("Failed to update " + ui.key(), e);
                }
            }
        }));
        return registry;
    }

    private record Key(String type, String path) {}
    private record Widget(int depth, String type, Object value, Integer row, Integer col) {}
    private static class Frame {
        final List<Widget> widgets = new ArrayList<>();
        final Map<Key, Node> nodes = new HashMap<>();
        final Map<String, Button> tabs = new LinkedHashMap<>();
        final List<Node> sections = new ArrayList<>();
        String active, latest;
        Frame(OpenUIView view) { visit(view, 0); }

        void visit(Node node, int depth) {
            Key key = (Key) node.getProperties().get(Key.class);
            if (key != null) assertNull(nodes.put(key, node), () -> "Duplicate " + key);
            if (!node.isVisible()) return;
            var value = new ArrayList<>();
            if (key != null) value.add(key);
            if (node.getProperties().get("test.items") instanceof List<?> items) {
                // In these demos each tab fills in order. The last one with content should be open.
                for (Object item : items) {
                    Props props = ((UINode) item).props();
                    if (latest == null || !props.children("content").isEmpty()) latest = props.string("value");
                }
            }
            if (node.getStyleClass().contains("openui-accordion-trigger")) {
                sections.add(node);
                value.add(node.queryAccessibleAttribute(AccessibleAttribute.EXPANDED));
            }
            if (node instanceof Labeled label) value.add(label.getText());
            if (node instanceof Text text) value.add(text.getText());
            if (node instanceof TextInputControl input) {
                value.add(input.getText());
                value.add(input.getPromptText());
            }
            if (node instanceof ComboBox<?> combo) {
                value.add(List.copyOf(combo.getItems()));
                value.add(combo.getValue());
                value.add(combo.getSelectionModel().getSelectedIndex());
            }
            if (node instanceof Toggle toggle) value.add(toggle.isSelected());
            if (node instanceof CheckBox check) value.add(check.isSelected());
            if (node instanceof Slider slider) value.add(slider.getValue());
            if (node instanceof DatePicker date) value.add(date.getValue());
            if (node instanceof Button button && button.getStyleClass().contains("openui-tab-trigger")) {
                String id = (String) button.getProperties().get("openui.tab.val");
                tabs.put(id, button);
                boolean selected = button.getStyleClass().contains("openui-tab-trigger-active");
                value.add(selected);
                if (selected) active = id;
            }
            if (node instanceof XYChart<?, ?> chart) {
                for (var series : chart.getData()) {
                    value.add(series.getName());
                    value.add(series.getData().stream().map(d -> Arrays.asList(d.getXValue(), d.getYValue())).toList());
                }
            }
            if (node instanceof PieChart pie)
                pie.getData().forEach(d -> value.add(List.of(d.getName(), d.getPieValue())));
            if (node instanceof Canvas) value.add(node.getAccessibleText());
            if (node.getProperties().containsKey("openui.ssb.last")) value.add(node.getProperties().get("openui.ssb.last"));
            widgets.add(new Widget(depth, node.getClass().getName(), value, GridPane.getRowIndex(node), GridPane.getColumnIndex(node)));
            if (node instanceof ScrollPane scroll && scroll.getContent() != null) visit(scroll.getContent(), depth + 1);
            else if (node instanceof Labeled label && label.getGraphic() != null) visit(label.getGraphic(), depth + 1);
            else if (node instanceof Parent parent && !(node instanceof Control) && !(node instanceof Chart))
                parent.getChildrenUnmodifiable().forEach(child -> visit(child, depth + 1));
        }
    }

    private void compare(StreamingCases test, ComponentRegistry registry) throws Exception {
        // Both views show the notice for an unknown call, so its place is compared too.
        var stream = fx(() -> {
            var view = new OpenUIView(test.library(), registry);
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            return view;
        });
        Frame last = fx(() -> new Frame(stream));
        String[] shown = Fixtures.shownTexts(test.source(), test.library());
        // Yield between frames so runLater tasks don't retain thousands of complete views.
        for (int i = 1; i <= test.source().length(); i++) {
            int end = i;
            Frame previous = last;
            last = fx(() -> {
                stream.push(test.source().substring(end - 1, end));
                stream.flush();
                assertTrue(stream.isStreaming());
                return check(test, registry, stream, previous, shown[end].length(), shown[end]);
            });
        }
        var previous = last;
        fx(() -> {
            stream.finish();
            stream.flush();
            assertFalse(stream.isStreaming());
            check(test, registry, stream, previous, test.source().length(), test.source());
        });
    }

    private Frame check(StreamingCases test, ComponentRegistry registry, OpenUIView stream, Frame previous, int end,
                        String prefix) {
        String where = test.name() + " prefix " + end;
        var actual = new Frame(stream);
        for (var entry : actual.nodes.entrySet()) {
            var old = previous.nodes.get(entry.getKey());
            if (old != null) {
                assertSame(old, entry.getValue(), where + " key " + entry.getKey());
                identities++;
            }
        }
        var batch = new OpenUIView(test.library(), registry);
        batch.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        batch.setText(prefix);
        batch.flush();
        var expected = new Frame(batch);
        boolean live = stream.isStreaming();
        if (live) {
            compared++;
            if (expected.widgets.equals(actual.widgets)) equal++;
        }

        // Check the history-dependent selections independently, then open the same
        // content in the one-shot view to compare every cell, label and series inside.
        assertEquals(live ? expected.latest : expected.active, actual.active, where);
        boolean changeTab = !Objects.equals(expected.active, actual.active);
        if (changeTab) {
            expected.tabs.get(actual.active).fire();
            if (live) followed++;
        }
        // While streaming, the newest accordion section is open. A finished answer opens the first, as batch does.
        if (live && expected.sections.size() > 1) {
            var last = expected.sections.get(expected.sections.size() - 1);
            last.executeAccessibleAction(AccessibleAction.FIRE);
            if (live) accordion++;
        }
        if (changeTab || expected.sections.size() > 1) expected = new Frame(batch);
        if (!live) {
            assertEquals(expected.widgets, actual.widgets, where + " after finish");
        } else if (expected.widgets.equals(actual.widgets)) {
            aligned++;
        } else if (test.name().equals("evaluation/004-duplicate-later-wins")
                && end >= test.source().lastIndexOf("Text(") + 5 && end <= test.source().lastIndexOf(')')) {
            batch.setText(prefix.substring(0, prefix.lastIndexOf("t = ")));
            batch.flush();
            assertEquals(new Frame(batch).widgets, actual.widgets, where);
            batch.setText(prefix.replace("t = Text(\"first\")", ""));
            batch.flush();
            assertEquals(new Frame(batch).widgets, expected.widgets, where);
            pending++;
        } else if (test.name().startsWith("errors/") && prefix.contains("Chart(")
                && !expected.widgets.isEmpty() && expected.widgets.get(expected.widgets.size() - 1).value()
                .equals(List.of("Unsupported component · Chart"))) {
            var notice = new Widget(1, Label.class.getName(), List.of("Unsupported component · Chart"), null, null);
            assertEquals(notice, expected.widgets.remove(expected.widgets.size() - 1), where);
            assertEquals(expected.widgets, actual.widgets, where);
            notices++;
        } else {
            assertEquals(expected.widgets, actual.widgets, where);
        }
        return actual;
    }
}
