package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.Scene;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Streams every bundled .openui demo and every 82-Component Gallery category through
 * the core {@link OpenUIView} to prove
 * zero parse/render failures and zero unknown components.
 */
class PlaygroundDemosTest {

    private static final AtomicBoolean FX_READY = new AtomicBoolean(false);

    @BeforeAll
    static void startFx() throws Exception {
        if (FX_READY.compareAndSet(false, true)) {
            CountDownLatch latch = new CountDownLatch(1);
            try {
                Platform.startup(latch::countDown);
                assertTrue(latch.await(10, TimeUnit.SECONDS));
            } catch (IllegalStateException ignored) {}
        }
    }

    private static void onFx(Runnable task) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> err = new AtomicReference<>();
        Platform.runLater(() -> {
            try { task.run(); }
            catch (Throwable t) { err.set(t); }
            finally { latch.countDown(); }
        });
        try {
            assertTrue(latch.await(15, TimeUnit.SECONDS), "FX task timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(e);
        }
        if (err.get() != null) {
            fail("Exception on FX thread", err.get());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/dev/openuifx/examples/demos/01-ops-dashboard.openui",
            "/dev/openuifx/examples/demos/02-flight-booking.openui",
            "/dev/openuifx/examples/demos/03-trip-itinerary.openui",
            "/dev/openuifx/examples/demos/04-analytics-report.openui",
            "/dev/openuifx/examples/demos/05-settings-panel.openui",
            "/dev/openuifx/examples/demos/06-product-catalog.openui"
    })
    void demoStreamsAndRendersCleanly(String resource) throws Exception {
        String source;
        try (InputStream in = Playground.class.getResourceAsStream(resource)) {
            assertNotNull(in, "Missing resource " + resource);
            source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        AtomicReference<OpenUIView> rendered = new AtomicReference<>();
        onFx(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            rendered.set(view);
            view.setToolProvider(new DemoTools());
            new Scene(view, 720, 900);
            int step = 37;
            for (int i = 0; i < source.length(); i += step) {
                view.push(source.substring(i, Math.min(source.length(), i + step)));
                view.flush();
            }
            view.finish();
            view.flush();
            assertFalse(view.getChildren().isEmpty(), "Expected rendered root node for " + resource);
            assertNoUnknownComponents(view, resource);
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            assertTrue(view.getQueryStatus().containsKey("write"));
        });
        onFx(() -> {
            OpenUIView view = rendered.get();
            view.flush();
            assertEquals("No entry saved in this session", view.getQueryStatus().get("last"));
            view.applyCss();
            view.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(b -> b.getText().matches("Save .*|Bookmark stop|Log handover"))
                    .findFirst().orElseThrow().fire();
        });
        // Mutation completion and query completion each run on a later FX turn.
        onFx(() -> rendered.get().flush());
        onFx(() -> {
            OpenUIView view = rendered.get();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            assertTrue(view.getQueryStatus().get("last").toString().startsWith("Saved locally · "),
                    () -> view.getQueryStatus().toString());
        });
    }

    @Test
    void allGallerySnippetsRenderCleanly() {
        Map<String, String> categories = ComponentGalleryBuilder.snippets();
        assertEquals(java.util.Set.copyOf(StandardComponents.ALL_COMPONENT_NAMES), categories.keySet());
        onFx(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            for (Map.Entry<String, String> entry : categories.entrySet()) {
                view.reset();
                assertTrue(entry.getValue().contains(entry.getKey() + "("), entry.getKey());
                view.push(entry.getValue());
                view.finish();
                view.flush();
                assertFalse(view.getChildren().isEmpty(), "Gallery rendered empty: " + entry.getKey());
                assertNoUnknownComponents(view, entry.getKey());
                assertTrue(view.getErrors().isEmpty(), () -> entry.getKey() + view.getErrors());
            }
        });
    }

    @Test
    void sseDeltaExtractorParsesEscapedChunks() {
        String sse = "{\"choices\":[{\"delta\":{\"content\":\"root = Stack([\\\"hi\\\"])\\n\"}}]}";
        assertEquals("root = Stack([\"hi\"])\n", OpenAICompatibleSseClient.extractDeltaContent(sse));
        assertNull(OpenAICompatibleSseClient.extractDeltaContent("{\"choices\":[{\"delta\":{}}]}"));
    }

    private static void assertNoUnknownComponents(Node node, String label) {
        if (node.getStyleClass().contains("openui-placeholder")) {
            fail("Unknown component rendered in " + label + ": " + node);
        }
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                assertNoUnknownComponents(child, label);
            }
        }
    }
}
