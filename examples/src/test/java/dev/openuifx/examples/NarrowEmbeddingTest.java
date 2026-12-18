package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.SidewaysScroller;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Every bundled demo fits a narrow host that embeds it in a fit-to-width ScrollPane. */
class NarrowEmbeddingTest {

    private static final double HOST_HEIGHT = 700;

    @BeforeAll
    static void startFx() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
            assertTrue(latch.await(60, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyStarted) {
            // Another test class started the toolkit.
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void everyDemoFitsAt360AndAgainAfterRestoringTo800() throws Exception {
        for (var demo : Playground.DEMOS) {
            AtomicReference<OpenUIView> view = new AtomicReference<>();
            AtomicReference<ScrollPane> scroller = new AtomicReference<>();
            AtomicReference<StackPane> host = new AtomicReference<>();
            AtomicReference<Stage> stage = new AtomicReference<>();
            onFx(() -> {
                OpenUIView surface = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                surface.setToolProvider(new DemoTools());
                surface.setText(demo.source());
                surface.flush();
                ScrollPane pane = new ScrollPane(surface);
                pane.setFitToWidth(true);
                StackPane box = new StackPane(pane);
                size(box, 360);
                Stage window = new Stage();
                window.setScene(new Scene(new javafx.scene.Group(box)));
                window.show();
                view.set(surface);
                scroller.set(pane);
                host.set(box);
                stage.set(window);
            });
            // Query results arrive on later FX turns.
            onFx(() -> view.get().flush());
            onFx(() -> view.get().flush());
            try {
                double[] first = new double[1];
                for (double width : new double[]{360, 800, 360}) {
                    onFx(() -> size(host.get(), width));
                    onFx(() -> layout(host.get()));
                    onFx(() -> {
                        layout(host.get());
                        String where = demo.name() + " at " + width;
                        double viewport = scroller.get().getViewportBounds().getWidth();
                        assertTrue(viewport > width - 30 && viewport <= width, where + " viewport " + viewport);
                        assertTrue(view.get().getWidth() <= viewport + 0.5,
                                where + ": content is " + view.get().getWidth() + " in a " + viewport + " viewport");
                        List<String> outside = new ArrayList<>();
                        protruding(view.get(), view.get(), viewport, outside);
                        assertEquals(List.of(), outside, where);
                        if (demo.name().equals("Kyoto itinerary")) {
                            // The five-column budget table scrolls in its own region only while narrow.
                            double overflow = ((SidewaysScroller) view.get().lookup(".openui-sideways-scroll")).overflow();
                            assertEquals(width == 360, overflow > 1, where + " table overflow " + overflow);
                        }
                        if (width == 360 && first[0] == 0) first[0] = view.get().getHeight();
                        else if (width == 360) {
                            assertEquals(first[0], view.get().getHeight(), 2.0, where + " restores the narrow layout");
                        }
                    });
                }
            } finally {
                onFx(() -> {
                    view.get().reset();
                    view.get().flush();
                    stage.get().close();
                });
            }
        }
    }

    private static void size(StackPane box, double width) {
        box.setMinSize(width, HOST_HEIGHT);
        box.setPrefSize(width, HOST_HEIGHT);
        box.setMaxSize(width, HOST_HEIGHT);
    }

    private static void layout(StackPane box) {
        box.getScene().getRoot().applyCss();
        box.getScene().getRoot().layout();
    }

    /** Visible nodes that reach past the viewport. Content inside its own scroll region is exempt. */
    private static void protruding(Node node, Node view, double width, List<String> out) {
        if (!node.isVisible() || out.size() >= 6) return;
        if (node != view) {
            Bounds bounds = view.sceneToLocal(node.localToScene(node.getLayoutBounds()));
            if (bounds.getMaxX() > width + 0.5 || bounds.getMinX() < -0.5) {
                out.add(node.getClass().getSimpleName() + node.getStyleClass() + " spans "
                        + Math.round(bounds.getMinX()) + ".." + Math.round(bounds.getMaxX()));
                return;
            }
        }
        if (node instanceof ScrollPane || node instanceof SidewaysScroller) return;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) protruding(child, view, width, out);
        }
    }

    private static void onFx(Runnable task) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                error.set(t);
            } finally {
                latch.countDown();
            }
        });
        try {
            assertTrue(latch.await(60, TimeUnit.SECONDS), "FX task timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(e);
        }
        if (error.get() instanceof AssertionError assertion) throw assertion;
        if (error.get() != null) fail("Exception on FX thread", error.get());
    }
}
