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
    private static List<List<String>> frames(String source) {
        var view = view();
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

    private static List<String> batch(String source) {
        var view = view();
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

    @Test
    void unknownComponentNoticeKeepsItsPlaceWhileStreaming() {
        FxTestSupport.runOnFxAndWait(() -> {
            String source = "root = Stack([Fancy(\"x\"), TextContent(\"after\")])";
            String notice = "Unsupported component · Fancy";
            for (var frame : frames(source)) {
                int after = frame.indexOf("after");
                if (after >= 0) assertEquals(notice, frame.get(after - 1), frame.toString());
            }
            assertEquals(List.of(notice, "after"), batch(source));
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
