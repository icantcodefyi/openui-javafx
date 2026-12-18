package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Text the parser reads differently from the written spec, and what a frame shows while a value
 * streams. Each stream goes one character per frame through a whole view; {@link Run#frames} holds
 * the visible texts of every frame that changed them, and {@link Run#done} the finished view.
 */
class StreamingPoliciesTest {
    private record Run(List<List<String>> frames, List<String> done, String errors) {
        /** The first frame that shows {@code text}, counted among the frames that changed, or -1. */
        int first(List<String> text) { return frames.indexOf(text); }
    }

    private static Run stream(String source, boolean unsettled) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        view.setShowUnsettledValues(unsettled);
        var frames = new ArrayList<List<String>>();
        for (int i = 0; i < source.length(); i++) {
            view.push(source.substring(i, i + 1));
            view.flush();
            var now = texts(view);
            if (frames.isEmpty() || !frames.get(frames.size() - 1).equals(now)) frames.add(now);
        }
        view.finish();
        view.flush();
        return new Run(frames, texts(view), view.getErrors().toString());
    }

    private static List<String> batch(String source) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        view.setText(source);
        view.flush();
        assertEquals("[]", view.getErrors().toString(), source);
        return texts(view);
    }

    private static List<String> texts(Node node) {
        var out = new ArrayList<String>();
        collect(node, out);
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (node instanceof Labeled labeled && !labeled.getText().isEmpty()) out.add(labeled.getText());
        if (node instanceof Text text && !text.getText().isEmpty()) out.add(text.getText());
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, out);
    }

    // §1.4: a string may hold a raw line break, and its JSON escapes still decode. lang-core 1.3.0
    // decodes a string with JSON.parse, which rejects the raw break, and then kept every escape.
    @Test void aStringWithARawLineBreakDecodesItsEscapes() throws Exception {
        String source = "root = TextContent(\"first\nsecond\\u0021 \\\"q\\\"\tend\")";
        var expected = List.of("first\nsecond! \"q\"\tend");
        fx(() -> {
            assertEquals(expected, batch(source));
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                assertEquals(expected, run.done());
                assertEquals("[]", run.errors());
                assertTrue(run.frames().contains(expected), run.frames()::toString);
                // Either way a frame shows the text up to a whole escape, and never the escape itself.
                for (var frame : run.frames())
                    for (String text : frame) assertFalse(text.contains("\\"), frame::toString);
            }
            assertEquals(List.of("a\nb"), batch("root = TextContent(\"a\r\nb\")"));
        });
    }

    // A dangling exponent at the end of a stream reads as JavaScript's parseFloat reads it, 1e as 1,
    // since the next character may make it 1e3. A finished text reads as the parser reads it: NaN.
    @Test void aDanglingExponentIsTheNumberBeforeItOnlyWhileStreaming() throws Exception {
        fx(() -> {
            assertEquals(List.of("Total NaN"), batch("root = TextContent(\"Total \" + 1e"));
            assertEquals(List.of("Total NaN"), batch("root = TextContent(\"Total \" + 2E-"));
            assertEquals(List.of("Total NaNx"), batch("root = TextContent(\"Total \" + 3e + \"x\")"));
            assertEquals(List.of("Total 1000"), batch("root = TextContent(\"Total \" + 1e3)"));
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream("root = TextContent(\"Total \" + 1e", unsettled);
                assertEquals(List.of("Total NaN"), run.done());
                assertEquals("[]", run.errors());
                for (var frame : run.frames()) assertFalse(frame.toString().contains("NaN"), frame::toString);
                if (unsettled) assertTrue(run.frames().contains(List.of("Total 1")), run.frames()::toString);
                var exponent = stream("root = TextContent(\"Total \" + 1e3)", unsettled);
                assertEquals(List.of("Total 1000"), exponent.done());
                for (var frame : exponent.frames()) assertFalse(frame.toString().contains("NaN"), frame::toString);
            }
        });
    }

    // The default holds a call until its ')'. Shown unsettled, the parser's implicit closing shows
    // each partial sum.
    @Test void bothPoliciesOnAnUnfinishedCall() throws Exception {
        String source = "root = TextContent(\"Total \" + @Sum([1,2,3]))";
        fx(() -> {
            var held = stream(source, false);
            assertEquals(List.of(List.of(), List.of("T"), List.of("To"), List.of("Tot"), List.of("Tota"),
                    List.of("Total"), List.of("Total 6")), held.frames());
            var open = stream(source, true);
            int zero = open.first(List.of("Total 0")), one = open.first(List.of("Total 1")),
                    three = open.first(List.of("Total 3")), six = open.first(List.of("Total 6"));
            assertTrue(0 < zero && zero < one && one < three && three < six, open.frames()::toString);
            // The finished view is the same either way.
            assertEquals(held.done(), open.done());
            assertEquals(List.of("Total 6"), open.done());
        });
    }

    // The same, cut before the ')': the view keeps "Total" until the end signal.
    @Test void anUnfinishedCallAtTheEndOfTheStream() throws Exception {
        String source = "root = TextContent(\"Total \" + @Sum([1,2,3]";
        fx(() -> {
            assertEquals(List.of("Total"), stream(source, false).frames().get(5));
            assertFalse(stream(source, false).frames().contains(List.of("Total 6")));
            assertTrue(stream(source, true).frames().contains(List.of("Total 6")));
            assertEquals(List.of("Total 6"), stream(source, false).done());
        });
    }

    // §1.4 keeps a ternary open until the first operand after its ':', so a line break right after
    // the ':' does not end the statement. lang-core 1.3.0 ended it there and found no root.
    @Test void aTernaryGoesOnAfterALineBreakAfterItsColon() throws Exception {
        String source = "$f = false\nroot = $f ? TextContent(\"yes\") :\n  TextContent(\"café\")";
        fx(() -> {
            assertEquals(List.of("café"), batch(source));
            assertEquals(List.of("yes"), batch(source.replace("false", "true")));
            assertEquals(List.of("café"), batch(source.replace(":\n", ":\n\n  \n")));
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                assertEquals(List.of("café"), run.done());
                assertEquals("[]", run.errors());
                assertEquals(List.of(List.of(), List.of("c"), List.of("ca"), List.of("caf"), List.of("café")), run.frames());
            }
        });
    }

    // A ternary whose last branch is a finished component call has settled: the view shows it at
    // the ')', not at the next line break or the end signal.
    @Test void aMultiLineTernaryShowsItsComponentAtItsParenthesis() throws Exception {
        String source = "$f = false\nroot = $f\n  ? TextContent(\"yes\")\n  : TextContent(\"Total \" + 12345.678)";
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 640, 480);
            for (int i = 0; i < source.length(); i++) {
                view.push(source.substring(i, i + 1));
                view.flush();
                var now = texts(view);
                // Never a part of the number.
                if (!now.isEmpty()) assertTrue(now.equals(List.of("Total 12345.678")) || "Total".startsWith(now.get(0)), now::toString);
            }
            assertTrue(view.isStreaming());
            assertEquals(List.of("Total 12345.678"), texts(view));
        });
    }

    // A held tail of values alone is not shown past the hold limit: every prefix of this sum shows
    // a number the answer never has.
    @Test void longArithmeticIsHeldUntilItSettles() throws Exception {
        var sum = new StringBuilder("root = TextContent(\"Sum \" + (1");
        for (int n = 2; n <= 70; n++) sum.append(" + ").append(n);
        String source = sum + "))";
        assertTrue(source.length() > Program.HOLD_LIMIT + 50);
        fx(() -> {
            var run = stream(source, false);
            for (var frame : run.frames())
                assertTrue(frame.isEmpty() || frame.equals(List.of("Sum 2485")) || "Sum".startsWith(frame.get(0)), frame::toString);
            assertEquals(List.of("Sum 2485"), run.done());
        });
    }

    // @Each streams as a component call does. With its template written, each item shows as it arrives.
    @Test void eachShowsItsItemsOneAtATime() throws Exception {
        String source = "root = Stack([TextContent(\"Head\"), Stack(@Each(items, \"r\", Card([TextContent(r.t)])))])\n"
                + "items = [{t:\"Alpha\"},{t:\"Bravo\"},{t:\"Charlie\"},{t:\"Delta\"}]";
        fx(() -> {
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                int previous = 0;
                for (var frame : run.frames()) {
                    assertTrue(frame.size() - previous <= 1, run.frames()::toString);
                    previous = frame.size();
                }
                int alpha = run.first(List.of("Head", "Alpha")), bravo = run.first(List.of("Head", "Alpha", "Bravo"));
                int charlie = run.first(List.of("Head", "Alpha", "Bravo", "Charlie"));
                int delta = run.first(List.of("Head", "Alpha", "Bravo", "Charlie", "Delta"));
                assertTrue(0 < alpha && alpha < bravo && bravo < charlie && charlie < delta, run.frames()::toString);
                assertEquals(List.of("Head", "Alpha", "Bravo", "Charlie", "Delta"), run.done());
            }
        });
    }

    // Written inline, the whole list arrives before the template, so nothing can render an item
    // earlier: the parser's implicit closing shows all four at once too, one character sooner,
    // where the view waits for the name r.t to end.
    @Test void anInlineEachShowsItsItemsOnceTheTemplateArrives() throws Exception {
        String source = "root = Stack([TextContent(\"Head\"), Stack(@Each([{t:\"Alpha\"},{t:\"Bravo\"},{t:\"Charlie\"},"
                + "{t:\"Delta\"}], \"r\", Card([TextContent(r.t)])))])";
        var all = List.of("Head", "Alpha", "Bravo", "Charlie", "Delta");
        fx(() -> {
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                assertEquals(List.of("Head"), run.frames().get(run.first(all) - 1), run.frames()::toString);
                assertEquals(all, run.done());
            }
        });
    }

    private static String joined(List<String> frame) { return String.join("", frame); }

    private static OpenUIView view(boolean unsettled) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        view.setShowUnsettledValues(unsettled);
        return view;
    }

    // A string with an escape JSON does not know, here \d, keeps its raw text, line breaks included:
    // the parser keeps such a string as written. A rewrite of the line break to an escape showed one
    // line with a literal \n.
    @Test void aCodeBlockWithARegexKeepsItsLineBreaksWhileItStreams() throws Exception {
        String code = "import re\nprint(re.findall('\\d+', s))";
        String source = "root = CodeBlock(\"python\", \"" + code + "\")";
        fx(() -> {
            assertEquals(code, joined(batch(source)).replaceFirst("^pythonCopy", ""));
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                assertEquals("[]", run.errors());
                assertEquals(code, joined(run.done()).replaceFirst("^pythonCopy", ""));
                for (var frame : run.frames()) {
                    String shown = joined(frame).replaceFirst("^pythonCopy", "");
                    assertFalse(shown.contains("\\n"), shown);
                    // Held, every frame is the start of the answer.
                    if (!unsettled) assertTrue(code.startsWith(shown), shown);
                }
            }
        });
    }

    // Each string decides for itself whether its escapes decode, as the parser does: while every
    // escape so far is JSON, the text decodes, and an escape JSON does not know turns it raw.
    @Test void aStringTurnsRawWhenAnEscapeJsonDoesNotKnowArrives() throws Exception {
        String source = "root = TextContent(\"tab\\there \\q\ny\")";
        var raw = List.of("tab\\there \\q\ny");
        fx(() -> {
            assertEquals(raw, batch(source));
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                assertEquals(raw, run.done());
                assertTrue(run.frames().contains(List.of("tab\there")), run.frames()::toString);
                assertTrue(run.frames().contains(List.of("tab\\there \\q")), run.frames()::toString);
            }
        });
    }

    // A backslash before a raw line break is no JSON escape, so the string keeps its text as written.
    @Test void aBackslashBeforeARawLineBreakKeepsTheStringRaw() throws Exception {
        String source = "root = TextContent(\"a\\\nb\\u0021\")";
        var raw = List.of("a\\\nb\\u0021");
        fx(() -> {
            assertEquals(raw, batch(source));
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream(source, unsettled);
                assertEquals(raw, run.done());
                assertEquals("[]", run.errors());
                if (!unsettled)
                    for (var frame : run.frames()) assertTrue(frame.isEmpty() || raw.get(0).startsWith(frame.get(0)), frame::toString);
            }
        });
    }

    // A total over data that is still streaming waits for it, with the root written first and the
    // data last. It showed Body 0, 1, 3 and 6.5 on its way to 46.5.
    @Test void aTotalWaitsForItsData() throws Exception {
        String source = "root = Card([header, body])\nbody = TextContent(\"Body \" + total)\ntotal = @Sum(prices)\n"
                + "prices = [1, 2, 3.5, 40]";
        var wrong = List.of(List.of("Body 0"), List.of("Body 1"), List.of("Body 3"), List.of("Body 6.5"));
        fx(() -> {
            var held = stream(source, false);
            assertEquals(List.of("Body 46.5"), held.done());
            for (var frame : held.frames())
                assertTrue(frame.isEmpty() || "Body ".startsWith(frame.get(0)) || frame.equals(List.of("Body 46.5")), held.frames()::toString);
            // The parser's own frames, shown unsettled.
            var open = stream(source, true);
            assertTrue(wrong.stream().anyMatch(open.frames()::contains), open.frames()::toString);
            assertEquals(held.done(), open.done());
            // Directly in the root, too.
            var direct = stream("root = TextContent(\"Total \" + @Sum(prices))\nprices = [1, 2, 3.5, 40]", false);
            assertEquals(List.of(List.of(), List.of("T"), List.of("To"), List.of("Tot"), List.of("Tota"), List.of("Total")),
                    direct.frames());
            assertEquals(List.of("Total 46.5"), direct.done());
        });
    }

    // Components that read data that is still streaming show it as it arrives.
    @Test void componentsOverStreamingDataStillStream() throws Exception {
        fx(() -> {
            for (boolean unsettled : new boolean[]{false, true}) {
                var table = stream("root = Table([Col(\"Name\", names)])\nnames = [\"Ann\", \"Bob\", \"Cy\"]", unsettled);
                int ann = table.first(List.of("Name", "Ann")), bob = table.first(List.of("Name", "Ann", "Bob"));
                int cy = table.first(List.of("Name", "Ann", "Bob", "Cy"));
                assertTrue(0 < ann && ann < bob && bob < cy, table.frames()::toString);
                var plucked = stream("root = Table([Col(\"Name\", rows.name)])\nrows = [{name: \"Ann\"}, {name: \"Bob\"}, {name: \"Cy\"}]", unsettled);
                int plucked1 = plucked.first(List.of("Name", "Ann")), plucked2 = plucked.first(List.of("Name", "Ann", "Bob"));
                int plucked3 = plucked.first(List.of("Name", "Ann", "Bob", "Cy"));
                assertTrue(0 < plucked1 && plucked1 < plucked2 && plucked2 < plucked3, plucked.frames()::toString);
                var stack = stream("root = Stack(kids)\nkids = [TextContent(\"a\"), TextContent(\"b\"), TextContent(\"c\")]", unsettled);
                int a = stack.first(List.of("a")), b = stack.first(List.of("a", "b")), c = stack.first(List.of("a", "b", "c"));
                assertTrue(0 < a && a < b && b < c, stack.frames()::toString);
            }
        });
    }

    // A comment between a ternary's ':' and its last branch, on its own line or after the ':'.
    @Test void aCommentAfterATernarysColonKeepsItGoing() throws Exception {
        String[] sources = {
                "$f = false\nroot = $f ? TextContent(\"yes\") :\n// comment\nTextContent(\"no\")",
                "$f = false\nroot = $f ? TextContent(\"yes\") :\n# comment\nTextContent(\"no\")",
                "$f = false\nroot = $f ? TextContent(\"yes\") : // comment\nTextContent(\"no\")",
        };
        fx(() -> {
            for (String source : sources) {
                assertEquals(List.of("no"), batch(source), source);
                for (boolean unsettled : new boolean[]{false, true}) {
                    var run = stream(source, unsettled);
                    assertEquals(List.of("no"), run.done(), source);
                    assertEquals("[]", run.errors(), source);
                }
            }
        });
    }

    // A marker that a sign and then no digit follows is not rewritten: 1e-x is what the parser makes
    // of it, not 1 - x.
    @Test void aSignAfterADanglingExponentReadsAsTheParserReadsIt() throws Exception {
        fx(() -> {
            for (boolean unsettled : new boolean[]{false, true}) {
                var run = stream("x = 5\nroot = TextContent(\"v \" + (1e-x))", unsettled);
                assertEquals(List.of("v NaN"), run.done());
                assertFalse(run.frames().contains(List.of("v -4")), run.frames()::toString);
                var spaced = stream("root = TextContent(\"v \" + (1e+ 2))", unsettled);
                assertEquals(List.of("v NaN"), spaced.done());
                if (!unsettled) assertFalse(spaced.frames().contains(List.of("v 1")), spaced.frames()::toString);
            }
        });
    }

    // A chunk that ends between the halves of a surrogate pair shows the text before the pair.
    @Test void aSurrogatePairSplitBetweenChunksWaitsForItsLowHalf() throws Exception {
        String[][] chunks = {
                {"root = TextContent(\"Hi \uD83D", "\uDE00!\")"},
                {"root = TextContent(\"Hi \\uD83D", "\\uDE00!\")"},
                {"root = TextContent(\"Hi \\uD83D\\uDE", "00!\")"},
        };
        fx(() -> {
            for (String[] parts : chunks) {
                for (boolean unsettled : new boolean[]{false, true}) {
                    var view = view(unsettled);
                    view.push(parts[0]);
                    view.flush();
                    assertEquals(List.of("Hi"), texts(view), parts[0]);
                    view.push(parts[1]);
                    view.finish();
                    view.flush();
                    assertEquals(List.of("Hi \uD83D\uDE00!"), texts(view), parts[0]);
                }
            }
        });
    }

    // Turning unsettled values on or off mid-stream changes the frame at once, with no new chunk.
    @Test void showUnsettledValuesTakesEffectWithoutANewChunk() throws Exception {
        fx(() -> {
            var view = view(false);
            view.push("root = TextContent(\"Total \"");
            view.flush();
            view.push(" + @Sum([1,2,3]");
            view.flush();
            assertEquals(List.of("Total"), texts(view));
            view.setShowUnsettledValues(true);
            view.flush();
            assertEquals(List.of("Total 6"), texts(view));
            view.setShowUnsettledValues(false);
            view.flush();
            assertEquals(List.of("Total"), texts(view));
            view.push("]))");
            view.finish();
            view.flush();
            assertEquals(List.of("Total 6"), texts(view));
        });
    }
}
