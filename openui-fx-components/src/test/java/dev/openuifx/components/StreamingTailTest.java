package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What a stream shows while its last argument is unfinished. */
class StreamingTailTest {
    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 960, 1200);
        return view;
    }

    private static List<String> labels(OpenUIView view) {
        view.applyCss();
        view.layout();
        return StreamingFidelityTest.visibleText(view).stream()
                .filter(s -> !s.startsWith("a11y:") && !s.startsWith("help:")).toList();
    }

    /** Every distinct frame of the labels, pushing one character at a time, then the finished frame. */
    /** A view that shows the ready-made notice for an unknown component, where the call was written. */
    private static OpenUIView noticeView() {
        var view = view();
        view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        return view;
    }

    private static List<List<String>> frames(String source) { return frames(view(), source); }

    private static List<List<String>> frames(OpenUIView view, String source) {
        Set<List<String>> seen = new LinkedHashSet<>();
        for (int i = 0; i < source.length(); i++) {
            view.push(source.substring(i, i + 1));
            view.flush();
            seen.add(labels(view));
        }
        view.finish();
        view.flush();
        var out = new ArrayList<>(seen);
        out.add(labels(view));
        return out;
    }

    private static List<String> batch(String source) { return batch(view(), source); }

    private static List<String> batch(OpenUIView view, String source) {
        view.setText(source);
        view.flush();
        return labels(view);
    }

    @Test
    void partialEscapesNeverShow() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "root = Stack([TextContent(\"caf\\u00e9 x\\\\ y\\n z\")])";
            var frames = frames(source);
            for (var frame : frames) {
                for (String text : frame) {
                    assertFalse(text.matches("(?s).*caf\\\\.*"), frame.toString());
                    assertFalse(text.endsWith("x\\\\"), frame.toString());
                }
            }
            assertEquals(batch(source), frames.get(frames.size() - 1));
        });
    }

    @Test
    void anExpressionShowsOnlyItsValue() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "$n = 5\nroot = Stack([TextContent($n > 3 ? \"big\" : \"small\")])";
            var frames = frames(source);
            for (var frame : frames) {
                assertTrue(frame.isEmpty() || frame.equals(List.of("big")), frames.toString());
            }
            assertEquals(List.of("big"), frames.get(frames.size() - 1));
        });
    }

    @Test
    void aConcatenationKeepsItsLastValueUntilItEnds() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "root = Stack([TextContent(\"Sum\"), TextContent(\"Total \" + 12345.678)])";
            var frames = frames(source);
            for (var frame : frames) {
                for (String text : frame) {
                    // The string streams; the number never shows cut, as 12345. or 1.
                    assertTrue("Sum".startsWith(text) || "Total".startsWith(text) || text.equals("Total 12345.678"),
                            frames.toString());
                }
            }
            assertEquals(batch(source), frames.get(frames.size() - 1));
        });
    }

    /**
     * Pushes each chunk and checks the labels after it, then streams the same text one character at
     * a time: no frame may show a text that is not a prefix of a finished label.
     */
    private static void streams(List<String> chunks, List<List<String>> expected) {
        FxTestSupport.runOnFxAndWait(() -> {
            assertEquals(chunks.size(), expected.size());
            var view = view();
            var shown = new ArrayList<List<String>>();
            for (String chunk : chunks) {
                view.push(chunk);
                view.flush();
                shown.add(labels(view));
            }
            assertEquals(expected, shown, String.join("", chunks));
            view.finish();
            view.flush();
            var last = labels(view);
            assertEquals(expected.get(expected.size() - 1), last, "finished");
            String source = String.join("", chunks);
            assertEquals(batch(source), last, "batch");
            for (var frame : frames(source)) {
                for (String text : frame) {
                    assertTrue(last.stream().anyMatch(t -> t.startsWith(text)), text + " in " + frame);
                }
            }
        });
    }

    @Test
    void stringsJoinedByPlusStream() {
        streams(List.of("root = TextContent(\"Hel", "lo \"", " +", " \"wor", "ld\"", ")"),
                List.of(List.of("Hel"), List.of("Hello"), List.of("Hello"), List.of("Hello wor"),
                        List.of("Hello world"), List.of("Hello world")));
    }

    @Test
    void aReferenceJoinsTheStringOnceItsNameEnds() {
        // na may still become name: the joined text waits at the '+'.
        streams(List.of("name = \"Ann\"\n", "root = TextContent(\"Hello \" + na", "me", " + \"!", "\")"),
                List.of(List.of(), List.of("Hello"), List.of("Hello"), List.of("Hello Ann!"), List.of("Hello Ann!")));
        streams(List.of("$name = \"Ann\"\n", "root = TextContent(\"Hi \" + $na", "me", ")"),
                List.of(List.of(), List.of("Hi"), List.of("Hi"), List.of("Hi Ann")));
    }

    @Test
    void aComputedArrayWaitsForItsCall() {
        // @Count over a list still arriving would show 1 and 2 on its way to 3.
        streams(List.of("root = TextContent(\"Items: \"", " + @Count([\"a\"", ", \"b\"", ", \"c\"]", ")", ")"),
                List.of(List.of("Items:"), List.of("Items:"), List.of("Items:"), List.of("Items:"), List.of("Items:"),
                        List.of("Items: 3")));
    }

    @Test
    void arithmeticWaitsForItsLastOperand() {
        streams(List.of("root = Stack([10", " + ", "20", "])"),
                List.of(List.of(), List.of(), List.of(), List.of("30")));
        streams(List.of("root = TextContent(\"M \" + (3", "-1", ")", ")"),
                List.of(List.of(), List.of(), List.of(), List.of("M 2")));
    }

    @Test
    void aFunctionWaitsForItsClosingParenthesis() {
        streams(List.of("xs = [3, 1, 2]\n", "root = TextContent(\"Top: \" + @First(@Sort(xs, \"\"", ", \"desc\"", ")", ")", ")"),
                List.of(List.of(), List.of(), List.of(), List.of(), List.of(), List.of("Top: 3")));
        streams(List.of("total = 1000\n", "root = TextContent(\"Net: \" + @Round(total", " * 0.85", ", 2", ")", ")"),
                List.of(List.of(), List.of(), List.of(), List.of(), List.of(), List.of("Net: 850")));
    }

    @Test
    void anIndexWaitsForItsChainToEnd() {
        streams(List.of("rows = [{a: 5}, {a: 7}]\n", "root = TextContent(\"Second: \" + rows", "[1", "]", ".a", ")"),
                List.of(List.of(), List.of("Second:"), List.of("Second:"), List.of("Second:"), List.of("Second:"),
                        List.of("Second: 7")));
    }

    @Test
    void itemsWithoutCommasStream() {
        // §1.5: whitespace separates items.
        streams(List.of("root = Stack([\"First\" \"Hel", "lo world\"", "])"),
                List.of(List.of("First", "Hel"), List.of("First", "Hello world"), List.of("First", "Hello world")));
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.push("root = Stack([Input(\"email\" \"Em");
            view.flush();
            view.push("ail\" \"text\" null $em");
            view.flush();
            assertNotNull(view.lookup(".text-field"), "the input shows before its call closes");
            assertTrue(StreamingFidelityTest.visibleText(view).contains("a11y:Email"));
        });
    }

    @Test
    void aParenthesizedRootSettlesWhenItCloses() {
        streams(List.of("root = (Card([TextContent(\"Hel", "lo world\")]))"),
                List.of(List.of("Hel"), List.of("Hello world")));
    }

    @Test
    void unknownComponentNoticeKeepsItsPlaceWhileStreaming() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "root = Stack([Fancy(\"x\"), TextContent(\"after\")])";
            String notice = "Unsupported component · Fancy";
            for (var frame : frames(noticeView(), source)) {
                int after = frame.indexOf("after");
                if (after >= 0) assertEquals(notice, frame.get(after - 1), frame.toString());
            }
            assertEquals(List.of(notice, "after"), batch(noticeView(), source));
        });
    }

    @Test
    void unknownComponentIsDroppedWhileStreamingByDefault() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "root = Stack([Fancy(\"x\"), TextContent(\"after\")])";
            for (var frame : frames(source)) assertFalse(frame.contains("Unsupported component · Fancy"), frame.toString());
            assertEquals(List.of("after"), batch(source));
        });
    }

    @Test
    void hostRendererShowsInTheSlot() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.setUnknownComponentRenderer(name -> new Label("Soon: " + name));
            view.setText("root = Stack([TextContent(\"before\"), Fancy(\"x\"), TextContent(\"after\")])");
            view.flush();
            assertEquals(List.of("before", "Soon: Fancy", "after"), labels(view));
        });
    }
}
