package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class UnfinishedStackTest {
    @Test void largeTextColumnUpdatesOnlyTheVisibleWindowAndTail() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 960, 720);
            view.push("root = Stack([" + "TextContent(\"x\"),".repeat(5000) + "TextContent(\"");
            view.flush();
            view.applyCss();
            view.layout();
            var stack = assertInstanceOf(ViewportVBox.class, view.lookup(".openui-stack"));
            var first = stack.getLogicalChildren().get(0);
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
            assertTrue(times[37] < 80_000_000L, "p95 exceeded 80 ms: " + Arrays.toString(times));
            assertSame(first, stack.getLogicalChildren().get(0));
            assertEquals(5001, stack.getLogicalChildren().size());
            assertTrue(stack.getChildren().size() < 200);
            assertEquals("a".repeat(times.length), ((Label) stack.getLogicalChildren().get(5000)).getText());
            stack.setTranslateY(-stack.getLogicalChildren().get(3000).getLayoutY());
            assertTrue(stack.getChildren().contains(stack.getLogicalChildren().get(3000)));
        });
    }
}
