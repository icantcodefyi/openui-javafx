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

/** Streams that {@link TailScanner} once read wrong, through a whole view. */
class TailScannerStreamingTest {
    private static final String FENCE = "```";

    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        return view;
    }

    private static void frame(OpenUIView view, String chunk) {
        view.push(chunk);
        view.flush();
        view.applyCss();
        view.layout();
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

    // A '=' and an apostrophe in prose opened a string that ran into the fence below it, and the
    // view showed nothing until 256 more characters arrived.
    @Test void proseBeforeAFenceDoesNotHoldTheProgram() throws Exception {
        fx(() -> {
            var view = view();
            frame(view, "Score = it's 100:\n" + FENCE + "openui\nroot = Card([TextContent(\"Hello world\")])\n" + FENCE + "\n");
            assertTrue(view.hasContent());
            assertTrue(texts(view).contains("Hello world"), texts(view)::toString);
        });
    }

    @Test void proseBeforeAFenceDoesNotHoldTheProgramWhenStreamedInPieces() throws Exception {
        fx(() -> {
            var view = view();
            String text = "Score = it's 100:\n" + FENCE + "openui\nroot = Card([TextContent(\"Hello world\")])\n" + FENCE + "\n";
            for (int i = 0; i < text.length(); i += 3) frame(view, text.substring(i, Math.min(text.length(), i + 3)));
            assertTrue(view.hasContent());
            assertTrue(texts(view).contains("Hello world"), texts(view)::toString);
        });
    }

    // The '//' arrived in two chunks, so the comment read as prose and its '=' started a statement.
    @Test void aCommentSplitAcrossChunksStaysAComment() throws Exception {
        fx(() -> {
            var view = view();
            frame(view, "/");
            frame(view, "/ note: x = \"oops\nroot = Card([TextContent(\"Visible\")])\n");
            assertTrue(view.hasContent());
            assertTrue(texts(view).contains("Visible"), texts(view)::toString);
        });
    }

    // A line that starts with '?' continues the statement above it, so its string is a string.
    @Test void aTernaryContinuedOnTheNextLineHidesAPartialEscape() throws Exception {
        fx(() -> {
            var view = view();
            frame(view, "$ok = true\nroot = $ok\n  ? TextContent(\"caf\\u00");
            assertTrue(texts(view).stream().noneMatch(t -> t.contains("\\")), texts(view)::toString);
            frame(view, "e9\")\n  : TextContent(\"no\")\n");
            assertTrue(texts(view).contains("café"), texts(view)::toString);
            view.finish();
            view.flush();
            assertTrue(texts(view).contains("café"), texts(view)::toString);
        });
    }
}
