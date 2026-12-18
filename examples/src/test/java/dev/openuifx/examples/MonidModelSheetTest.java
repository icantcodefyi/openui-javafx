package dev.openuifx.examples;

import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The wider replay and Gemini through Monid: every recorded endpoint in the sheet, the programs
 * that bind them, replies Gemini wrote through the real API, and Live mode on the Monid key alone.
 */
class MonidModelSheetTest {
    @BeforeAll
    static void toolkit() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException already) {
            started.countDown();
        }
        assertTrue(started.await(60, TimeUnit.SECONDS));
    }

    @Test
    void everyRecordedEndpointIsFoundPrefilledAndRunOffline() throws Exception {
        var app = onFx(() -> new Playground(null));
        onFx(() -> {
            app.scene(1380, 900);
            app.switchMode(Playground.Mode.MONID);
            return null;
        });
        MonidSheet sheet = onFx(app::monidSheet);
        sheet.primed().get(30, TimeUnit.SECONDS);
        var index = MonidSheet.recordingIndex();
        assertEquals(9, index.size());
        for (var recording : index) {
            String provider = String.valueOf(recording.get("provider"));
            String endpoint = String.valueOf(recording.get("endpoint"));
            if (endpoint.startsWith("/google/maps")) continue;
            String query = endpoint.substring(endpoint.lastIndexOf('/') + 1).replace('-', ' ');
            onFx(() -> sheet.panel().search(query)).get(30, TimeUnit.SECONDS);
            onFx(() -> {
                var found = sheet.panel().endpointTable().getItems().stream().map(r -> r.get("provider") + " " + r.get("endpoint")).toList();
                assertTrue(found.contains(provider + " " + endpoint), query + " finds " + found);
                return null;
            });
            onFx(() -> sheet.panel().select(provider, endpoint)).get(30, TimeUnit.SECONDS);
            if (recording.get("input") instanceof Map<?, ?> input) {
                onFx(() -> {
                    input.forEach((name, value) -> {
                        Node control = sheet.panel().form().control(String.valueOf(name));
                        assertNotNull(control, endpoint + " has a field " + name);
                        if (control instanceof TextField tf && value instanceof String text) assertEquals(text, tf.getText());
                    });
                    return null;
                });
                onFx(() -> sheet.panel().runSelected()).get(30, TimeUnit.SECONDS);
                onFx(() -> {
                    assertTrue(sheet.panel().receiptLabel().getText().contains("billed $"), sheet.panel().receiptLabel().getText());
                    assertFalse(sheet.panel().resultTable().getItems().isEmpty(), endpoint + " shows rows");
                    return null;
                });
            }
        }
        // Nothing on the sheet costs more than the recorded runs: about half a cent for all of them.
        assertTrue(sheet.provider().spentUsd() < 0.005, "spent " + sheet.provider().spentUsd());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theBriefingAndResearchProgramsBindTheirRecordedRuns() throws Exception {
        var app = onFx(() -> new Playground(null));
        onFx(() -> {
            app.scene(1380, 900);
            app.switchMode(Playground.Mode.MONID);
            return null;
        });
        MonidSheet sheet = onFx(app::monidSheet);
        sheet.primed().get(30, TimeUnit.SECONDS);

        onFx(() -> { sheet.choose(MonidSheet.Program.BRIEFING); return null; });
        await(() -> rows(sheet.generated(), "stories") == 8 && rows(sheet.generated(), "weather") == 7 && rows(sheet.generated(), "coins") == 8,
                () -> sheet.generated().getQueryStatus() + " " + sheet.generated().getErrors());
        onFx(() -> {
            assertNoErrors(sheet.generated());
            assertTrue(labels(sheet.generated()).anyMatch(t -> t.contains("billed $0.00095")));
            return null;
        });

        onFx(() -> { sheet.choose(MonidSheet.Program.RESEARCH); return null; });
        await(() -> rows(sheet.generated(), "results") == 5 && rows(sheet.generated(), "news") == 6
                && sheet.generated().getQueryStatus().get("page") instanceof Map<?, ?> page && "$0.001".equals(page.get("cost")),
                () -> sheet.generated().getQueryStatus() + " " + sheet.generated().getErrors());
        onFx(() -> {
            assertNoErrors(sheet.generated());
            var page = (Map<String, Object>) sheet.generated().getQueryStatus().get("page");
            var markdown = String.valueOf(((Map<String, Object>) page.get("output")).get("content"));
            assertTrue(markdown.startsWith("# OpenJFX Project") && markdown.length() > 1000, "the whole page, not a cut cell");
            return null;
        });
    }

    @Test
    void geminiWritesTheProgramThroughMonidAndItRunsOnTheSameKey() throws Exception {
        var app = onFx(() -> new Playground(null));
        onFx(() -> {
            app.scene(1380, 900);
            app.switchMode(Playground.Mode.MONID);
            return null;
        });
        MonidSheet sheet = onFx(app::monidSheet);
        sheet.primed().get(30, TimeUnit.SECONDS);
        await(() -> sheet.receiptStrip().getChildren().size() == 2);
        double before = sheet.provider().spentUsd();

        onFx(() -> { sheet.choose(MonidSheet.Program.GEMINI); return null; });
        assertTrue(onFx(() -> sheet.programNote().getText()).startsWith("Asking Gemini through Monid"));
        sheet.writing().get(30, TimeUnit.SECONDS);
        await(() -> sheet.programNote().getText().startsWith("Written by Gemini through Monid"));
        await(() -> rows(sheet.generated(), "hnQuery") == 8 && rows(sheet.generated(), "weatherQuery") == 7 && rows(sheet.generated(), "cryptoQuery") == 8);
        onFx(() -> {
            assertNoErrors(sheet.generated());
            assertTrue(sheet.programNote().getText().contains("billed $0.00015"), sheet.programNote().getText());
            assertTrue(sheet.programNote().getText().contains("whole reply"), "the copy does not claim a stream");
            return null;
        });
        // The model call and the three runs its program made, each priced and billed through one provider.
        assertEquals(0.00015 + 0.00015 + 0.00095 + 0.00099, sheet.provider().spentUsd() - before, 1e-9);
        assertTrue(sheet.provider().receipts().stream().anyMatch(r -> r.endpoint().equals("/google/gemini") && r.estimateUsd() == 0.00015));
    }

    @Test
    void repliesGeminiWroteThroughTheRealApiRenderWithoutErrors() throws Exception {
        for (String name : List.of("model-coffee-melbourne.json", "model-reddit-java-kotlin.json",
                "model-sprint-dashboard.json", "model-morning-briefing.json")) {
            String program = modelText(name);
            var view = onFx(() -> {
                var v = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                v.setToolProvider(replayAndPresets());
                new Scene(v, 1200, 900);
                v.push(program);
                v.finish();
                v.flush();
                return v;
            });
            await(() -> {
                view.flush();
                return view.getQueryStatus().values().stream().allMatch(s -> !(s instanceof Map<?, ?> m) || !(m.get("rows") instanceof List<?> l) || !l.isEmpty());
            });
            onFx(() -> {
                view.flush();
                view.applyCss();
                if (name.equals("model-sprint-dashboard.json")) {
                    // Gemini passed wrap=true one place early, as justify. The renderer reports it and keeps the rest.
                    assertEquals(1, view.getErrors().size(), () -> view.getErrors().toString());
                    assertTrue(view.getErrors().get(0).toString().contains("/justify"), () -> view.getErrors().toString());
                } else {
                    assertNoErrors(view);
                }
                assertTrue(view.getUnresolvedReferences().isEmpty(), name + " " + view.getUnresolvedReferences());
                assertTrue(view.hasContent(), name);
                return null;
            });
        }
    }

    @Test
    void liveModeWritesTheViewWithGeminiViaMonidAlone() throws Exception {
        var monid = MonidSheet.replayProvider();
        var done = new LinkedBlockingQueue<String>();
        var scene = onFx(() -> {
            Playground app = new Playground(monid);
            Scene s = app.scene();
            app.switchMode(Playground.Mode.LIVE);
            click(s, "Settings");
            click(s, "Gemini via Monid");
            click(s, "Done");
            Button send = button(s, "Send");
            send.textProperty().addListener((o, old, value) -> { if ("Send".equals(value)) done.add(value); });
            ((TextField) s.lookup(".prompt")).setText(MonidSheet.GEMINI_PROMPT);
            send.fire();
            return s;
        });
        assertNotNull(done.poll(60, TimeUnit.SECONDS));
        await(() -> {
            OpenUIView view = (OpenUIView) scene.lookup(".openui-fx");
            view.flush();
            return rows(view, "hnQuery") == 8 && rows(view, "weatherQuery") == 7;
        });
        onFx(() -> {
            OpenUIView view = (OpenUIView) scene.lookup(".openui-fx");
            assertNoErrors(view);
            var lines = scene.getRoot().lookupAll(".receipt-line").stream().map(n -> ((Label) n).getText()).toList();
            assertTrue(lines.stream().anyMatch(l -> l.equals("TOOL  /  model litescrape /google/gemini · $0.00015 exact · waiting for the whole reply")), lines.toString());
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("TOOL  /  model reply · ") && l.contains("characters, whole, after")
                    && l.contains("without its examples and cards sections")), lines.toString());
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("RECEIPT  /  litescrape /google/gemini  /  billed $0.00015")), lines.toString());
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("RECEIPT  /  crawl4ai /open-meteo/forecast  /  billed $0.00095")), lines.toString());
            assertTrue(labels(scene.getRoot()).anyMatch("[ MONID KEY ]"::equals));
            return null;
        });
    }

    /** Monid replay for monid_run, and the recorded Reddit presets the Playground's demos use. */
    private static ToolProvider replayAndPresets() {
        var monid = MonidSheet.replayProvider();
        var presets = new DemoTools();
        return (tool, args) -> tool.startsWith("monid_") ? monid.call(tool, args) : presets.call(tool, args);
    }

    @SuppressWarnings("unchecked")
    private static String modelText(String name) {
        try (InputStream in = MonidModelSheetTest.class.getResourceAsStream("monid/" + name)) {
            var run = (Map<String, Object>) OpenUIValues.toJava(OpenUIValues.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            return String.valueOf(((Map<String, Object>) run.get("output")).get("text"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int rows(OpenUIView view, String query) {
        view.flush();
        return view.getQueryStatus().get(query) instanceof Map<?, ?> m && m.get("rows") instanceof List<?> l ? l.size() : -1;
    }

    private static void assertNoErrors(OpenUIView view) {
        assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
        assertNull(view.lookup(".openui-unknown-component"));
    }

    private static java.util.stream.Stream<String> labels(javafx.scene.Parent root) {
        root.applyCss();
        return root.lookupAll(".label").stream().filter(Label.class::isInstance).map(n -> ((Label) n).getText());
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

    private static void await(Supplier<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < end) {
            if (onFx(condition)) return;
            Thread.sleep(40);
        }
        fail("Timed out");
    }

    private static void await(Supplier<Boolean> condition, Supplier<String> describe) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < end) {
            if (onFx(condition)) return;
            Thread.sleep(40);
        }
        fail("Timed out: " + onFx(describe));
    }

    private static <T> T onFx(Supplier<T> work) throws Exception {
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Throwable>();
        var done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(work.get());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS));
        if (failure.get() instanceof Error e) throw e;
        if (failure.get() instanceof Exception e) throw e;
        return result.get();
    }
}
