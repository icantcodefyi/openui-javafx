package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A long {@code @Each} list of cards. JavaFX 21 styles each Parent under a node with stylesheets in time
 * that grows with the number already styled, so a column that puts every card in the scene at once is
 * quadratic. These tests check structure: only the window and a bounded measuring batch join the scene.
 */
class LongCardListTest {
    private static final int CARDS = 2000;

    static String program(int items, String card) {
        var sb = new StringBuilder("root = Stack(@Each(items, \"it\", " + card + "))\nitems = [");
        for (int i = 0; i < items; i++) {
            sb.append(i == 0 ? "" : ", ").append("{t: \"Item ").append(i).append("\", b: \"Body ").append(i).append("\"}");
        }
        return sb.append("]\n").toString();
    }

    private static final String TEXT_CARD = "Card([CardHeader(it.t), TextContent(it.b)])";

    @Test void scrollPaneStylesOnlyTheWindowAndOneBatch() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var scroll = new ScrollPane(view);
            scroll.setFitToWidth(true);
            new Scene(scroll, 960, 720);
            scroll.applyCss();
            scroll.layout();
            long start = System.nanoTime();
            view.setText(program(CARDS, TEXT_CARD));
            view.flush();
            scroll.applyCss();
            scroll.layout();
            long elapsed = System.nanoTime() - start;
            assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());
            // Slow shared runners only need to show this is not the old quadratic pass, which took
            // seconds on a fast laptop. The counts below are what prove the windowing.
            assertTrue(elapsed < 5_000_000_000L, "first frame took " + elapsed / 1_000_000 + " ms");

            var stack = assertInstanceOf(ViewportVBox.class, view.lookup(".openui-stack"));
            assertEquals(CARDS, stack.getLogicalChildren().size());
            assertTrue(stack.getChildren().size() < 120, "attached " + stack.getChildren().size());
            assertTrue(styledParents(view) < 2000, "styled parents " + styledParents(view));

            // The first card is on screen and can be looked up; a far card joins when scrolled to.
            Node first = stack.getLogicalChildren().get(0);
            assertSame(first, view.lookup(".openui-card"));
            Node far = stack.getLogicalChildren().get(1500);
            scroll.setVvalue(scroll.getVmax() * 1500.0 / CARDS);
            scroll.applyCss();
            scroll.layout();
            assertSame(far.getParent(), stack, "a card scrolled into view is attached");

            // The same text keeps every card node.
            List<Node> before = List.copyOf(stack.getLogicalChildren());
            view.setText(program(CARDS, TEXT_CARD));
            view.flush();
            assertSame(stack, view.lookup(".openui-stack"));
            for (int i = 0; i < CARDS; i += 97) assertSame(before.get(i), stack.getLogicalChildren().get(i));
        });
    }

    @Test void sceneWithoutScrollPaneDetachesTextCardsBeforeTheyJoin() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 960, 720);
            view.setText(program(CARDS, TEXT_CARD));
            view.flush();
            view.applyCss();
            view.layout();
            var stack = assertInstanceOf(ViewportVBox.class, view.lookup(".openui-stack"));
            assertEquals(CARDS, stack.getLogicalChildren().size());
            assertTrue(stack.getChildren().size() < 120, "attached " + stack.getChildren().size());
            Node card = stack.getLogicalChildren().get(1200);
            assertNull(card.getScene(), "an offscreen card never joined the scene");
            // Rows that never joined have no layout position yet, and every row here has the same height.
            stack.setTranslateY(-stack.getHeight() * 1200 / CARDS);
            view.applyCss();
            view.layout();
            assertSame(stack, card.getParent(), "a card moved into the scene is attached");
        });
    }

    @Test void cardsWithControlsStayInTheSceneWithoutScrollPane() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 960, 720);
            view.setText(program(600, "Card([CardHeader(it.t), Button(it.b)])"));
            view.flush();
            view.applyCss();
            view.layout();
            var stack = assertInstanceOf(ViewportVBox.class, view.lookup(".openui-stack"));
            // Focus traversal reaches every button, so none of these cards may leave the scene.
            assertEquals(600, stack.getChildren().size());
            assertEquals(600, view.lookupAll(".button").size());

            // A link in the card's text is a focus stop too.
            view.setText(program(600, "Card([CardHeader(it.t), TextContent(\"[\" + it.b + \"](https://example.com)\")])"));
            view.flush();
            view.applyCss();
            view.layout();
            assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());
            var links = assertInstanceOf(ViewportVBox.class, view.lookup(".openui-stack"));
            assertEquals(600, links.getChildren().size());
        });
    }

    private static int styledParents(Parent root) {
        int count = 0;
        List<Parent> pending = new ArrayList<>(List.of(root));
        while (!pending.isEmpty()) {
            Parent p = pending.remove(pending.size() - 1);
            count++;
            for (Node child : p.getChildrenUnmodifiable()) if (child instanceof Parent q) pending.add(q);
        }
        return count;
    }
}
