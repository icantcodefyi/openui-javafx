package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PasteModeTest {
    private static final long FRAME = 16_000_000L;
    private long now = FRAME;

    @BeforeAll
    static void startFx() throws Exception {
        var latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyRunning) {}
    }

    private static void onFx(Runnable task) throws Exception {
        var latch = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        Platform.runLater(() -> {
            try { task.run(); }
            catch (Throwable t) { failure.set(t); }
            finally { latch.countDown(); }
        });
        assertTrue(latch.await(30, TimeUnit.SECONDS), "FX task timed out");
        if (failure.get() != null) fail("Exception on FX thread", failure.get());
    }

    @Test
    void pasteRenderStreamStopAndRestart() throws Exception {
        onFx(() -> {
            var app = new Playground();
            Scene scene = app.scene(960, 620);
            app.restart();
            button(scene, "Paste & stream").fire();
            var editor = editor(scene);
            assertEquals(PasteBench.EXAMPLE, editor.getText());
            assertEquals(0, diagnostics(scene));
            scene.snapshot(null);
            String example = shape(view(scene));
            assertTrue(example.contains("Your program"), example);

            // Findings appear beside the source and select their line.
            editor.setText("root = Stack([a])\na = Bogus(\"x\")\n");
            button(scene, "Render").fire();
            assertEquals(1, diagnostics(scene));
            ((Button) scene.getRoot().lookup(".diagnostic")).fire();
            assertEquals("a = Bogus(\"x\")", editor.getSelectedText());

            // One character per chunk, through a fenced program.
            editor.setText("```openui\n" + PasteBench.EXAMPLE + "```\n");
            pace(scene, "Characters per chunk", "1 char");
            pace(scene, "Characters per second", "800 ch/s");
            press(scene, KeyCode.ENTER, true);
            assertFalse(editor.isEditable());
            run(app, 6);
            assertTrue(view(scene).isStreaming());
            press(scene, KeyCode.ESCAPE, false);
            assertTrue(editor.isEditable());
            assertNotNull(button(scene, "Stream"));
            double stopped = progress(scene);
            assertTrue(stopped > 0 && stopped < 1, "progress " + stopped);
            run(app, 30);
            assertEquals(stopped, progress(scene));

            button(scene, "Restart").fire();
            assertEquals(0, progress(scene));
            pace(scene, "Characters per chunk", "16 chars");
            pace(scene, "Characters per second", "3200 ch/s");
            run(app, 60);
            assertEquals(1, progress(scene));
            assertFalse(view(scene).isStreaming());
            assertTrue(view(scene).getErrors().isEmpty(), () -> view(scene).getErrors().toString());
            assertEquals(0, diagnostics(scene)); // Also lays out the chart axes.
            assertEquals(example, shape(view(scene)));

            editor.setText("");
            button(scene, "Render").fire();
            assertNull(scene.getRoot().lookup(".openui-fx"));
            editor.setText("root = Stack([])");

            // Hide and reopen, then leave mid-stream. Replay still works and the text survives.
            button(scene, "Hide").fire();
            assertNull(scene.lookup(".bench-editor"));
            button(scene, "Source").fire();
            button(scene, "Stream").fire();
            press(scene, KeyCode.DIGIT1, true);
            assertNull(scene.lookup(".bench-editor"));
            assertNotNull(scene.lookup(".position"));
            app.pulse(now += FRAME);
            app.pulse(now += FRAME);
            assertTrue(app.fraction() > 0);
            press(scene, KeyCode.DIGIT4, true);
            assertEquals("root = Stack([])", editor(scene).getText());
            press(scene, KeyCode.P, true);
            assertTrue(app.isPresenting());
            assertNull(scene.lookup(".bench-editor"));
            assertNotNull(scene.lookup(".position"));
            app.stop();
        });
    }

    private void run(Playground app, int frames) {
        for (int i = 0; i < frames; i++) app.pulse(now += FRAME);
    }

    private static OpenUIView view(Scene scene) {
        return (OpenUIView) scene.getRoot().lookup(".openui-fx");
    }

    private static String shape(javafx.scene.Node node) {
        var out = new StringBuilder(node.getClass().getSimpleName());
        if (node instanceof Labeled labeled) out.append(':').append(labeled.getText());
        if (node instanceof javafx.scene.Parent parent && !(node instanceof Control))
            parent.getChildrenUnmodifiable().forEach(child -> out.append('(').append(shape(child)).append(')'));
        return out.toString();
    }

    private static TextArea editor(Scene scene) {
        scene.snapshot(null);
        return (TextArea) scene.lookup(".bench-editor");
    }

    private static int diagnostics(Scene scene) {
        scene.snapshot(null);
        return scene.getRoot().lookupAll(".diagnostic").size();
    }

    private static double progress(Scene scene) {
        return ((ProgressBar) scene.getRoot().lookup(".bench-progress")).getProgress();
    }

    private static void pace(Scene scene, String menu, String item) {
        scene.snapshot(null);
        scene.getRoot().lookupAll(".pace").stream().map(MenuButton.class::cast)
                .filter(m -> menu.equals(m.getAccessibleText())).findFirst().orElseThrow()
                .getItems().stream().filter(i -> item.equals(i.getText())).findFirst().orElseThrow().fire();
    }

    private static Button button(Scene scene, String text) {
        scene.snapshot(null);
        return scene.getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(b -> text.equals(b.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing button " + text));
    }

    private static void press(Scene scene, KeyCode key, boolean shortcut) {
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        boolean shift = key == KeyCode.ENTER; // Shift+Shortcut+Enter streams.
        scene.getRoot().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key,
                shift, shortcut && !mac, false, shortcut && mac));
    }
}
