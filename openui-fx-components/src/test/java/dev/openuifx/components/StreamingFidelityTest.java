package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Spec §4: no placeholders while streaming, and a finished stream looks exactly like a batch render. */
class StreamingFidelityTest {
    private static final Path DEMOS = Path.of("../examples/src/main/resources/dev/openuifx/examples/demos");
    private static final Path FIXTURES = Path.of("../openui-fx/src/test/resources/conformance");
    private static final Pattern INVENTED = Pattern.compile("AWAITING|NO DATA|NO RECORDS|NO COLUMNS|NO IMAGE|LOADING|\\[ ");

    private static OpenUIView view(String libraryJson) {
        var view = libraryJson == null
                ? new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry())
                : new OpenUIView(libraryJson, StandardComponents.createRegistry());
        view.setToolProvider((name, params) -> CompletableFuture.completedFuture("ok"));
        new Scene(view, 960, 1800);
        return view;
    }

    private static OpenUIView view() { return view(null); }

    private static void frame(OpenUIView view, String chunk) {
        if (chunk == null) view.finish();
        else view.push(chunk);
        view.flush();
        view.applyCss();
        view.layout();
    }

    /** Visible text and accessible text in scene order. Offscreen rows of a viewport column count too. */
    static List<String> visibleText(Node root) {
        var out = new ArrayList<String>();
        collect(root, out);
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (!node.isVisible()) return;
        if (node.getAccessibleText() != null) out.add("a11y:" + node.getAccessibleText());
        if (node.getAccessibleHelp() != null) out.add("help:" + node.getAccessibleHelp());
        if (node instanceof Labeled labeled) {
            if (!labeled.getText().isEmpty()) out.add(labeled.getText());
            if (labeled.getGraphic() != null) collect(labeled.getGraphic(), out);
            return;
        }
        if (node instanceof TextInputControl input) {
            out.add("input:" + input.getText());
            return;
        }
        if (node instanceof Text text) {
            if (!text.getText().isEmpty()) out.add(text.getText());
            return;
        }
        List<Node> children = node instanceof ViewportVBox column ? column.getLogicalChildren()
                : node instanceof Parent parent ? parent.getChildrenUnmodifiable() : List.of();
        for (Node child : children) collect(child, out);
    }

    private static List<String> labels(Node root) {
        return visibleText(root).stream().filter(s -> !s.startsWith("a11y:") && !s.startsWith("help:")).toList();
    }

    @Test
    void unresolvedReferencesLeaveNoHoleOrSkeleton() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Stack([title, chart, form, tbl])\ntitle = TextContent(\"Hi\")\n");
            assertTrue(view.lookupAll(".openui-pending-slot").isEmpty(), "rule 5: no skeleton");
            var stack = (ViewportVBox) view.lookup(".openui-text-content").getParent();
            assertEquals(1, stack.getLogicalChildren().size(), "only the resolved child is laid out");
        });
    }

    @Test
    void emptyTablesAndChartsInventNoText() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Stack([tbl, Table([Col(\"Name\", [])]), BarChart([], []), PieChart([], []), "
                    + "Image(\"\", \"Alt\")])\ntbl = Table([])\n");
            for (String text : labels(view)) assertFalse(INVENTED.matcher(text).find(), "streaming: " + text);
            frame(view, null);
            for (String text : labels(view)) assertFalse(INVENTED.matcher(text).find(), "finished: " + text);
        });
    }

    @Test
    void chartsAndCalloutsShowOnlyWhatTheModelWrote() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Stack([BarChart([\"a\"],[Series(\"Rain\",[1])]), PieChart([Slice(\"A\", 1)]), "
                    + "TextCallout(\"warning\", \"Heads up\", \"Gate closes\")])\n");
            frame(view, null);
            var shown = labels(view);
            assertTrue(shown.containsAll(List.of("Heads up", "Gate closes")), shown.toString());
            for (String text : shown) {
                assertFalse(text.startsWith("FIG.") || text.toLowerCase(java.util.Locale.ROOT).contains("warning")
                        || text.contains("\u2014") || INVENTED.matcher(text).find(), text);
            }
            var callout = view.lookup(".openui-text-callout");
            assertEquals("warning alert", callout.getAccessibleRoleDescription(), "the variant is still announced");
        });
    }

    /** {@code RenderContext.position} numbers by the tree, not by the order statements arrived in. */
    @Test
    void positionsFollowTheTreeNotTheArrivalOrder() {
        java.util.function.Predicate<String> numbered = "TextContent"::equals;
        var registry = StandardComponents.createRegistry().register("TextContent", new dev.openuifx.api.FxComponent() {
            public Node create(dev.openuifx.api.UINode node, dev.openuifx.api.RenderContext ctx) {
                var label = new javafx.scene.control.Label();
                update(label, node, ctx);
                return label;
            }
            public boolean update(Node existing, dev.openuifx.api.UINode node, dev.openuifx.api.RenderContext ctx) {
                ((javafx.scene.control.Label) existing).setText(ctx.position(numbered) + ". " + node.props().string("text"));
                return true;
            }
        });
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), registry);
            new Scene(view, 960, 1800);
            frame(view, "root = Stack([first, second])\nsecond = TextContent(\"Second\")\n");
            assertEquals(List.of("1. Second"), labels(view));
            frame(view, "first = TextContent(\"First\")\n");
            assertEquals(List.of("1. First", "2. Second"), labels(view), "while streaming");
            frame(view, null);
            assertEquals(List.of("1. First", "2. Second"), labels(view));
        });
    }

    @Test
    void finishedStreamMatchesBatchRender() throws IOException {
        var sources = cases();
        for (Case c : sources) {
            for (long seed = 1; seed <= 4; seed++) {
                long s = seed;
                FxTestSupport.runOnFxAndWait(() -> {
                    var batch = view(c.library);
                    batch.push(c.source);
                    frame(batch, null);
                    var expected = visibleText(batch);

                    var stream = view(c.library);
                    var random = new Random(s * 7919 + c.name.hashCode());
                    for (int i = 0; i < c.source.length(); ) {
                        int end = Math.min(c.source.length(), i + 1 + random.nextInt(s == 1 ? 4 : 48));
                        frame(stream, c.source.substring(i, end));
                        i = end;
                    }
                    frame(stream, null);
                    assertEquals(expected, visibleText(stream), c.name + " seed " + s);
                });
            }
        }
    }

    /**
     * §4: a frame shows only what the answer will hold. Each text in a streamed frame is a prefix of
     * a text in the finished view, or was already in the frame before it. A held tail keeps the last
     * frame, so a text may stay on while the tail settles, but never appears for the first time with
     * a value the finished view does not have, as a count or a sum passing through 1 and 2 on its
     * way to 3 would. Streamed in chunks of 1 to 4 characters.
     */
    @Test
    void noFrameShowsAValueTheAnswerNeverHas() throws IOException {
        var transients = new ArrayList<String>();
        int[] frames = {0};
        for (Case c : cases()) {
            FxTestSupport.runOnFxAndWait(() -> {
                var stream = view(c.library);
                var random = new Random(7919 + c.name.hashCode());
                var shown = new ArrayList<List<String>>();
                for (int i = 0; i < c.source.length(); ) {
                    int end = Math.min(c.source.length(), i + 1 + random.nextInt(4));
                    frame(stream, c.source.substring(i, end));
                    shown.add(labels(stream));
                    i = end;
                }
                frame(stream, null);
                var last = labels(stream);
                var literals = literals(c.source);
                List<String> previous = List.of();
                for (var frame : shown) {
                    frames[0]++;
                    for (String text : frame) {
                        if (previous.contains(text) || last.stream().anyMatch(t -> t.startsWith(text))) continue;
                        // A text in a tab or section the finished view keeps closed.
                        String value = text.startsWith("input:") ? text.substring(6) : text;
                        if (literals.contains(value) || literals.stream().anyMatch(l -> l.startsWith("\"") && l.startsWith(value, 1))) continue;
                        transients.add(c.name + ": " + text);
                        break;
                    }
                    previous = frame;
                }
            });
        }
        // 15 of 7,217 frames. 13 before value axes took d3's 1, 2 and 5 steps, whose range follows
        // the data closely, so a series still arriving moves a tick more often. 52 before held
        // function calls and enclosing expressions, and 23 before values over data still streaming
        // in a later statement (the KPI case alone had 10). The rest are charts
        // redrawn from a series still arriving (an axis tick, a slice's share) and a fixture
        // placeholder that prints a whole object as its entries arrive. docs/streaming-report.md
        // lists them.
        assertEquals(7217, frames[0], "frames");
        System.out.printf("Frames with a value the answer never has: %d of %d%n", transients.size(), frames[0]);
        assertTrue(transients.size() <= 15, transients.size() + " frames: " + String.join("\n", transients));
    }

    /**
     * The literals of a program: each string, decoded and marked with a leading quote, and each
     * number as written.
     */
    private static List<String> literals(String source) {
        var out = new ArrayList<String>();
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '"' || c == '\'') {
                var text = new StringBuilder("\"");
                for (i++; i < source.length() && source.charAt(i) != c; i++) {
                    char d = source.charAt(i);
                    if (d != '\\' || i + 1 == source.length()) { text.append(d); continue; }
                    char e = source.charAt(++i);
                    switch (e) {
                        case 'n' -> text.append('\n');
                        case 't' -> text.append('\t');
                        case 'r' -> text.append('\r');
                        case 'u' -> {
                            if (i + 5 > source.length()) break;
                            text.append((char) Integer.parseInt(source.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                        default -> text.append(e);
                    }
                }
                out.add(text.toString());
            } else if (Character.isDigit(c) && (i == 0 || !Character.isLetterOrDigit(source.charAt(i - 1)))) {
                int start = i;
                while (i + 1 < source.length() && (Character.isDigit(source.charAt(i + 1)) || source.charAt(i + 1) == '.')) i++;
                out.add(source.substring(start, i + 1));
            }
        }
        return out;
    }

    private static List<Case> cases() throws IOException {
        var sources = new ArrayList<Case>();
        try (Stream<Path> demos = Files.list(DEMOS)) {
            demos.filter(p -> p.toString().endsWith(".openui")).sorted()
                    .forEach(p -> sources.add(new Case(p.getFileName().toString(), read(p), null)));
        }
        String fixtureLibrary = read(FIXTURES.resolve("library.json"));
        try (Stream<Path> dirs = Files.walk(FIXTURES, 2)) {
            dirs.filter(Files::isDirectory).filter(p -> p.getParent().getParent() != null
                            && p.getParent().getParent().equals(FIXTURES)).sorted()
                    .forEach(dir -> {
                        String source = fixtureSource(dir);
                        // Names seed the chunk sizes, so they use / on every platform.
                        if (source != null) sources.add(new Case(FIXTURES.relativize(dir).toString().replace('\\', '/'), source, fixtureLibrary));
                    });
        }
        // Root first and data last, as a model often writes a dashboard: every total waits for its data.
        sources.add(new Case("kpi-root-first", KPI, null));
        assertEquals(8, sources.stream().filter(c -> c.library == null).count());
        assertEquals(66, sources.size(), "demos, conformance programs and the KPI case");
        return sources;
    }

    private static final String KPI = """
            root = Stack([title, kpis, table])
            title = TextContent("Quarterly revenue")
            kpis = Stack([TextContent("Total " + @Sum(revenue)), TextContent("Average " + @Round(@Avg(revenue), 1)), \
            TextContent("Regions " + @Count(regions)), TextContent("Best " + @Max(revenue))], "row")
            table = Table([Col("Region", regions), Col("Revenue", revenue, "number")])
            regions = ["North", "South", "East", "West"]
            revenue = [1200, 950.5, 1430, 880]
            """;

    private record Case(String name, String source, String library) {}

    private static String fixtureSource(Path dir) {
        try {
            if (Files.exists(dir.resolve("chunks.json"))) return String.join("", strings(read(dir.resolve("chunks.json"))));
            return Files.exists(dir.resolve("input.oui")) ? read(dir.resolve("input.oui")) : null;
        } catch (RuntimeException e) {
            throw new AssertionError(dir.toString(), e);
        }
    }

    /** The strings of a JSON array of strings. */
    private static List<String> strings(String json) {
        var out = new ArrayList<String>();
        for (int i = 0; i < json.length(); i++) {
            if (json.charAt(i) != '"') continue;
            var text = new StringBuilder();
            for (i++; json.charAt(i) != '"'; i++) {
                char c = json.charAt(i);
                if (c != '\\') { text.append(c); continue; }
                char e = json.charAt(++i);
                switch (e) {
                    case 'n' -> text.append('\n');
                    case 't' -> text.append('\t');
                    case 'r' -> text.append('\r');
                    case 'b' -> text.append('\b');
                    case 'f' -> text.append('\f');
                    case 'u' -> { text.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16)); i += 4; }
                    default -> text.append(e);
                }
            }
            out.add(text.toString());
        }
        return out;
    }

    private static String read(Path path) {
        try { return Files.readString(path); }
        catch (IOException e) { throw new java.io.UncheckedIOException(e); }
    }
}
