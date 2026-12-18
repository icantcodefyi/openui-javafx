package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import org.junit.jupiter.api.Test;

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
            int appends = 40;
            for (int i = 0; i < appends; i++) {
                view.push("a");
                view.flush();
                view.applyCss();
                view.layout();
            }
            // The node counts below prove the windowing. ViewportTimingTest bounds each append in milliseconds.
            assertSame(first, stack.getLogicalChildren().get(0));
            assertEquals(5001, stack.getLogicalChildren().size());
            assertTrue(stack.getChildren().size() < 200);
            assertEquals("a".repeat(appends), stack.getLogicalChildren().get(5000).getAccessibleText());
            // Rows not yet measured have no layout position, and every row here has the same height.
            stack.setTranslateY(-stack.getHeight() * 3000 / 5001);
            assertTrue(stack.getChildren().contains(stack.getLogicalChildren().get(3000)));
        });
    }
}
