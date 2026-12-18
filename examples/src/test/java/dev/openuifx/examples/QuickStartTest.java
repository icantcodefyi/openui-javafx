package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** The quick start in the README, as written there. DocSnippetsTest keeps the two in step. */
class QuickStartTest {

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
    void readmeQuickStartShowsTheText() throws Exception {
        var shown = new AtomicReference<String>();
        var failure = new AtomicReference<Throwable>();
        var done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var stage = new Stage();
                var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                stage.setScene(new Scene(view, 420, 180));
                view.push("root = Card([TextContent(\"Hello");  // call push from any thread
                view.push(" from JavaFX\")])");
                view.finish();

                view.flush();
                assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
                shown.set(view.lookup(".openui-text-content").getAccessibleText());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "FX task timed out");
        if (failure.get() != null) fail(failure.get());
        assertEquals("Hello from JavaFX", shown.get());
    }
}
