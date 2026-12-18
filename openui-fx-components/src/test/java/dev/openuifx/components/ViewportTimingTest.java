package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wall-clock bounds for long columns. {@link LongCardListTest} and {@link UnfinishedStackTest} check
 * the same work by counting nodes. These measure time, so a busy machine can fail them:
 * {@code ./gradlew timingTest} runs them apart from the build. The limits are loose, because shared CI
 * runners are slow and noisy. They catch a return to the old quadratic or whole-column passes, which
 * took seconds on a fast laptop.
 */
@Tag("timing")
class ViewportTimingTest {
    @Test void longCardListFirstFrameTakesSeconds() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var scroll = new ScrollPane(view);
            scroll.setFitToWidth(true);
            new Scene(scroll, 960, 720);
            scroll.applyCss();
            scroll.layout();
            long start = System.nanoTime();
            view.setText(LongCardListTest.program(LongCardListTest.CARDS, LongCardListTest.TEXT_CARD));
            view.flush();
            scroll.applyCss();
            scroll.layout();
            long elapsed = System.nanoTime() - start;
            assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());
            assertTrue(elapsed < 5_000_000_000L, "first frame took " + elapsed / 1_000_000 + " ms");
        });
    }

    @Test void appendToLargeTextColumnTakesMilliseconds() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 960, 720);
            view.push("root = Stack([" + "TextContent(\"x\"),".repeat(5000) + "TextContent(\"");
            view.flush();
            view.applyCss();
            view.layout();
            long[] times = new long[40];
            for (int i = 0; i < times.length; i++) {
                long start = System.nanoTime();
                view.push("a");
                view.flush();
                view.applyCss();
                view.layout();
                times[i] = System.nanoTime() - start;
            }
            Arrays.sort(times);
            assertTrue(times[37] < 250_000_000L, "p95 exceeded 250 ms: " + Arrays.toString(times));
        });
    }
}
