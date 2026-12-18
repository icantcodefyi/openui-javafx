package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.CopyOnWriteArrayList;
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
 * Streams each demo and checks every gallery entry through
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
                assertTrue(latch.await(60, TimeUnit.SECONDS));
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
            assertTrue(latch.await(60, TimeUnit.SECONDS), "FX task timed out");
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
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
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
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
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
    void transportInspectorAndModeShortcuts() {
        onFx(() -> {
            Playground app = new Playground();
            Scene scene = app.scene(960, 620);
            app.restart();
            app.pulse(1);
            scene.snapshot(null);
            double first = app.fraction();
            assertTrue(first > 0 && first < 1);
            press(scene, KeyCode.SPACE);
            app.pulse(100_000_000);
            assertEquals(first, app.fraction());
            click(scene, "Step");
            assertTrue(app.fraction() > first);
            click(scene, "Hide");
            assertNull(scene.lookup(".tape"));
            click(scene, "Source");
            assertNotNull(scene.lookup(".tape"));
            Slider position = (Slider) scene.lookup(".position");
            position.setValue(1);
            assertEquals(1, app.fraction());
            assertFalse(((OpenUIView) scene.lookup(".openui-fx")).isStreaming());
            position.setValue(.25);
            assertEquals(.25, app.fraction(), .001);
            press(scene, KeyCode.R);
            assertEquals(0, app.fraction());
            press(scene, KeyCode.K);
            TextField search = (TextField) scene.lookup(".search .entry");
            ListView<?> names = (ListView<?>) scene.lookup(".catalog");
            assertEquals(82, names.getItems().size());
            search.setText("formCONTROL");
            assertEquals("FormControl", names.getSelectionModel().getSelectedItem());
            search.setText("not-in-the-library");
            assertNull(scene.lookup(".openui-fx"));
            search.clear();
            assertEquals(82, names.getItems().size());
            press(scene, KeyCode.D);
            assertTrue(((OpenUIView) scene.lookup(".openui-fx")).getTheme().dark());
            press(scene, KeyCode.DIGIT3);
            click(scene, "Settings");
            assertNotNull(scene.lookup(".password-field"));
            press(scene, KeyCode.ESCAPE);
            assertNull(scene.lookup(".fields"));
            press(scene, KeyCode.DIGIT1);
            assertNotNull(scene.lookup(".position"));
            // Scrubbing back to 0 resets progress cleanly
            position = (Slider) scene.lookup(".position");
            position.setValue(0.5);
            position.setValue(0);
            assertEquals(0, app.fraction());
            // Presentation mode hides sidebar, auto-advances sheets 01 -> 02, and exits on Escape
            press(scene, KeyCode.P);
            assertTrue(app.isPresenting());
            assertNull(scene.lookup(".legend"));
            assertEquals(0, app.sheetIndex());
            position = (Slider) scene.lookup(".position");
            position.setValue(1);
            app.pulse(1_000_000_000L);
            app.pulse(4_000_000_000L);
            assertEquals(1, app.sheetIndex());
            press(scene, KeyCode.ESCAPE);
            assertFalse(app.isPresenting());
            assertNotNull(scene.lookup(".legend"));
            app.stop();
        });
    }

    @Test
    void countsInPlaceUpdatesAndIncompleteStatements() {
        onFx(() -> {
            var meter = new StreamMeter(() -> {});
            var view = meter.view();
            String first = "root = Stack([a])\na = TextContent(\"hi";
            String last = "\")";
            meter.start(first + last);
            view.push(first);
            view.flush();
            meter.read(first, first, false);
            assertEquals(1, meter.passes);
            assertEquals(1, meter.resolved);
            assertEquals(1, meter.pending);
            Node original = view.getChildren().get(0);
            view.push(last);
            view.finish();
            view.flush();
            meter.read(last, first + last, true);
            assertSame(original, view.getChildren().get(0));
            assertEquals(2, meter.passes);
            assertEquals(2, meter.reused);
            assertEquals(0, meter.recreated);
            assertEquals(2, meter.resolved);
            assertEquals(0, meter.pending);
        });
    }

    @Test
    void localSseFollowUpKeepsBothTurnsAndMasksErrors() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new CopyOnWriteArrayList<String>();
        var auth = new AtomicReference<String>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                boolean error = requests.size() == 3;
                String stream = error ? "private server details" : """
                        data: {"choices":[{"delta":{"content":"```openui\\nroot = Stack(["}}]}

                        data: {"choices":[{"delta":{"content":"Button(\\"Next\\", @ToAssistant(\\"More detail\\"))])\\n```"}}]}

                        data: [DONE]

                        """;
                byte[] bytes = stream.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(error ? 401 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        var scene = new AtomicReference<Scene>();
        var done = new java.util.concurrent.LinkedBlockingQueue<String>();
        try {
            onFx(() -> {
                Playground app = new Playground();
                Scene s = app.scene();
                scene.set(s);
                app.switchMode(Playground.Mode.LIVE);
                click(s, "Settings");
                var key = (PasswordField) s.lookup(".password-field");
                key.setText("discard-me");
                s.getRoot().lookupAll(".fields .entry").stream().map(TextField.class::cast)
                        .filter(f -> "Base URL".equals(f.getAccessibleText())).findFirst().orElseThrow()
                        .setText("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
                assertTrue(key.getText().isEmpty());
                click(s, "Done");
                Button send = button(s, "Send");
                send.textProperty().addListener((o, old, value) -> {
                    if ("Send".equals(value)) done.add(value);
                });
                ((TextField) s.lookup(".prompt")).setText("Show the next step");
                send.fire();
            });
            assertNotNull(done.poll(60, TimeUnit.SECONDS));
            onFx(() -> click(scene.get(), "Next"));
            assertNotNull(done.poll(60, TimeUnit.SECONDS));
            assertEquals(2, requests.size());
            assertTrue(requests.get(1).contains("More detail"));
            assertTrue(requests.get(1).contains("Show the next step"));
            assertNull(auth.get());
            onFx(() -> {
                var root = scene.get().getRoot();
                assertEquals(2, root.lookupAll(".openui-fx").size());
                assertTrue(root.lookupAll(".sheet-text").stream().map(Label.class::cast)
                        .anyMatch(l -> l.getText().contains("@ToAssistant")));
                click(scene.get(), "Next");
            });
            assertNotNull(done.poll(60, TimeUnit.SECONDS));
            onFx(() -> {
                Label error = (Label) scene.get().lookup(".error");
                assertTrue(error.getText().contains("401"));
                assertFalse(error.getText().contains("private server details"));
                click(scene.get(), "Clear");
                assertNull(scene.get().lookup(".openui-fx"));
            });
        } finally {
            server.stop(0);
        }
    }

    private static Button button(Scene scene, String text) {
        scene.snapshot(null);
        return scene.getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(b -> text.equals(b.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing button " + text));
    }

    private static void click(Scene scene, String text) {
        button(scene, text).fire();
    }

    private static void press(Scene scene, KeyCode key) {
        boolean shortcut = key != KeyCode.SPACE && key != KeyCode.ESCAPE;
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        scene.getRoot().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key,
                false, shortcut && !mac, false, shortcut && mac));
    }

    @Test
    @SuppressWarnings("unchecked")
    void monidReplayDemoRunsPaidEndpointsAndRequeriesOnCityChange() throws Exception {
        String resource = "/dev/openuifx/examples/demos/07-monid-live-data.openui";
        String source;
        try (InputStream in = Playground.class.getResourceAsStream(resource)) {
            assertNotNull(in, "Missing resource " + resource);
            source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        AtomicReference<OpenUIView> rendered = new AtomicReference<>();
        onFx(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            rendered.set(view);
            view.setToolProvider(new DemoTools());
            new Scene(view, 900, 960);
            int step = 37;
            for (int i = 0; i < source.length(); i += step) {
                view.push(source.substring(i, Math.min(source.length(), i + step)));
                view.flush();
            }
            view.finish();
            view.flush();
            assertFalse(view.getChildren().isEmpty());
            assertNoUnknownComponents(view, resource);
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
        });
        // Query completions post to the next FX turn.
        onFx(() -> {
            OpenUIView view = rendered.get();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            Map<String, Object> places = (Map<String, Object>) view.getQueryStatus().get("places");
            assertEquals(8, ((java.util.List<?>) places.get("rows")).size());
            assertEquals("$0.00013", places.get("cost"));
            Map<String, Object> stories = (Map<String, Object>) view.getQueryStatus().get("stories");
            assertEquals(8, ((java.util.List<?>) stories.get("rows")).size());

            view.applyCss();
            assertTrue(view.lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                    .anyMatch(l -> l.getText().contains("Diggy Doo's Coffee")));
            assertTrue(view.lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                    .anyMatch(l -> l.getText().contains("crawl4ai /google/maps-places  /  billed $0.00013 a run")));

            // Switch the city to Melbourne and verify the paid Query re-runs
            ComboBox<?> select = view.lookupAll(".combo-box").stream()
                    .filter(ComboBox.class::isInstance).map(ComboBox.class::cast)
                    .findFirst().orElseThrow();
            select.getSelectionModel().select(1);
            view.flush();
        });
        onFx(() -> {
            OpenUIView view = rendered.get();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            assertEquals("Melbourne VIC", view.getState().get("$city"));
            view.applyCss();
            assertTrue(view.lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                    .anyMatch(l -> l.getText().contains("Little Rogue.")));
        });
    }

    @Test
    void liveModeShowsMonidBadgeAppendsPromptAndExecutesQuery() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new CopyOnWriteArrayList<String>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                String stream = """
                        data: {"choices":[{"delta":{"content":"root = Stack([tbl])\\n"}}]}

                        data: {"choices":[{"delta":{"content":"posts = Query(\\"reddit_top\\", {subreddit: \\"java\\"}, {rows: []})\\n"}}]}

                        data: {"choices":[{"delta":{"content":"tbl = Table([Col(\\"Title\\", posts.rows.title)])"}}]}

                        data: [DONE]

                        """;
                byte[] bytes = stream.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        var scene = new AtomicReference<Scene>();
        var done = new java.util.concurrent.LinkedBlockingQueue<String>();
        try {
            // Without Monid provider: badge must be hidden
            onFx(() -> {
                Playground plain = new Playground(null);
                Scene s = plain.scene();
                plain.switchMode(Playground.Mode.LIVE);
                s.snapshot(null);
                boolean badgeVisible = s.getRoot().lookupAll(".micro").stream()
                        .filter(Label.class::isInstance).map(Label.class::cast)
                        .anyMatch(l -> "[ MONID ]".equals(l.getText()) && l.isVisible());
                assertFalse(badgeVisible, "MONID badge should be hidden when no provider is configured");
            });

            // With Monid provider: badge visible, system prompt appended, Query resolves live
            onFx(() -> {
                Playground app = new Playground(new DemoTools());
                Scene s = app.scene();
                scene.set(s);
                app.switchMode(Playground.Mode.LIVE);
                s.snapshot(null);
                boolean badgeVisible = s.getRoot().lookupAll(".micro").stream()
                        .filter(Label.class::isInstance).map(Label.class::cast)
                        .anyMatch(l -> "[ MONID ]".equals(l.getText()) && l.isVisible());
                assertTrue(badgeVisible, "MONID badge should be visible when Monid provider is active");

                click(s, "Settings");
                s.getRoot().lookupAll(".fields .entry").stream().map(TextField.class::cast)
                        .filter(f -> "Base URL".equals(f.getAccessibleText())).findFirst().orElseThrow()
                        .setText("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
                click(s, "Done");
                Button send = button(s, "Send");
                send.textProperty().addListener((o, old, value) -> {
                    if ("Send".equals(value)) done.add(value);
                });
                ((TextField) s.lookup(".prompt")).setText("Show top r/java posts");
                send.fire();
            });
            assertNotNull(done.poll(60, TimeUnit.SECONDS));
            assertEquals(1, requests.size());
            assertTrue(requests.get(0).contains("reddit_top"), "System prompt should include Monid tools");
            assertTrue(requests.get(0).contains("youtube_search"), "System prompt should include youtube_search");
            // Let the Query completion run on the FX thread and flush
            onFx(() -> {
                OpenUIView view = (OpenUIView) scene.get().lookup(".openui-fx");
                assertNotNull(view);
                view.flush();
            });
            onFx(() -> {
                OpenUIView view = (OpenUIView) scene.get().lookup(".openui-fx");
                view.flush();
                view.applyCss();
                assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
                assertTrue(view.lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                        .anyMatch(l -> l.getText().contains("Java RCE CVE-2026-114938")),
                        "Live OpenUIView should display normalized Monid Query results");
            });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void stoppingALiveReplyKeepsItsPreviewButNeverRunsItsQueries() throws Exception {
        var calls = new CopyOnWriteArrayList<String>();
        var release = new CountDownLatch(1);
        var requested = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                // A whole Query statement streams, then the model keeps going: it is still generating at Stop.
                exchange.getResponseBody().write("""
                        data: {"choices":[{"delta":{"content":"posts = Query(\\"monid_run\\", {provider: \\"crawl4ai\\", endpoint: \\"/google/maps-places\\", input: {query: \\"coffee\\"}}, {rows: []})\\nroot = Stack([tbl])\\ntbl = Table([Col(\\"Name\\", posts.rows.name)])\\n"}}]}

                        """.getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                requested.countDown();
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        var scene = new AtomicReference<Scene>();
        var send = new AtomicReference<Button>();
        try {
            onFx(() -> {
                Playground app = new Playground((tool, args) -> {
                    calls.add(tool);
                    return java.util.concurrent.CompletableFuture.completedFuture(Map.of("rows", java.util.List.of()));
                });
                Scene s = app.scene();
                scene.set(s);
                app.switchMode(Playground.Mode.LIVE);
                click(s, "Settings");
                s.getRoot().lookupAll(".fields .entry").stream().map(TextField.class::cast)
                        .filter(f -> "Base URL".equals(f.getAccessibleText())).findFirst().orElseThrow()
                        .setText("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
                click(s, "Done");
                ((TextField) s.lookup(".prompt")).setText("Coffee in Sydney");
                send.set(button(s, "Send"));
                send.get().fire();
            });
            assertTrue(requested.await(30, TimeUnit.SECONDS));
            Thread.sleep(300);
            onFx(() -> {
                assertEquals("Stop", send.get().getText());
                assertFalse(send.get().isDisabled(), "Stop can be pressed while the reply streams");
                send.get().fire();
            });
            for (int i = 0; i < 5; i++) onFx(() -> { });
            Thread.sleep(100);
            onFx(() -> {
                var views = scene.get().getRoot().lookupAll(".openui-fx").stream().map(OpenUIView.class::cast).toList();
                OpenUIView view = views.stream().filter(v -> v.getText().contains("posts = Query")).findFirst()
                        .orElseThrow(() -> new AssertionError(views.stream().map(v -> v.getText() + "|" + v.isStreaming()).toList()));
                assertFalse(view.getChildren().isEmpty(), "the stopped reply's preview stays");
            });
            assertEquals(java.util.List.of(), calls, "a stopped reply's queries never run");
        } finally {
            release.countDown();
            server.stop(0);
        }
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
