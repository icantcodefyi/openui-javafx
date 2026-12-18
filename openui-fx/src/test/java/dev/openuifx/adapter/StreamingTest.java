package dev.openuifx.adapter;

import javafx.scene.control.*;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;

import static dev.openuifx.adapter.Fixtures.*;
import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class StreamingTest {
    @TestFactory Stream<DynamicTest> splitPoints() throws IOException {
        return folders().filter(dir -> !Files.exists(dir.resolve("validation.json")))
                .map(dir -> dynamicTest(ROOT.relativize(dir).toString(), () -> {
                    var batch = new Program(LIBRARY);
                    batch.set(source(dir));
                    if (Files.exists(dir.resolve("patch.oui"))) batch.patch(text(dir, "patch.oui"));
                    var expected = new Canonical(batch.result());
                    String input = batch.text();
                    for (int i = 0; i <= input.length(); i++) {
                        var program = new Program(LIBRARY);
                        frame(program, input.substring(0, i));
                        frame(program, input.substring(i));
                        finish(program, expected);
                    }
                    var random = new Random(0x01234567);
                    for (int trial = 0; trial < 5; trial++) {
                        var program = new Program(LIBRARY);
                        for (int start = 0, end; start < input.length(); start = end) {
                            end = Math.min(input.length(), start + 1 + random.nextInt(1 + trial * 4));
                            frame(program, input.substring(start, end));
                        }
                        finish(program, expected);
                    }
                }));
    }

    private void frame(Program program, String delta) {
        program.push(delta);
        // Force the parser's lazy snapshots and evaluate the partial tree.
        new Canonical(program.result());
    }

    private void finish(Program program, Canonical expected) {
        program.finish();
        var actual = new Canonical(program.result());
        assertEquals(expected.root, actual.root);
        assertEquals(expected.errors, actual.errors);
        assertEquals(expected.result.getMeta(), actual.result.getMeta());
        assertEquals(expected.result.getStateDeclarations(), actual.result.getStateDeclarations());
    }

    @Test void ruleSevenPromotesPendingRedefinitionOnlyAtFinish() throws Exception {
        fx(() -> {
            try (var app = new FxHarness()) {
                app.view.push("root = Stack([title])\ntitle = Text(\"Hel");
                app.view.flush();
                var label = (Label) app.find("title");
                assertEquals("Hel", label.getText());
                app.view.push("lo\")\ntitle = Text(\"New");
                app.view.flush();
                assertTrue(app.view.isStreaming());
                assertEquals("Hello", label.getText());
                app.view.finish();
                app.view.flush();
                assertFalse(app.view.isStreaming());
                assertSame(label, app.find("title"));
                assertEquals("New", label.getText());
            }
        });
    }

    @Test void inputSurvivesAnEarlierSiblingResolvingAndAChangedDefault() throws Exception {
        var app = fx(FxHarness::new);
        try {
            var field = fx(() -> {
                app.view.push("root = Stack([title, search, " + "Text(\"row\"), ".repeat(30)
                        + "tail])\nsearch = Input(\"name\", \"Name\", $name)\n$name = \"Ada\"\n");
                app.view.flush();
                var input = (TextField) app.find("search");
                assertEquals("Ada", input.getText());
                input.requestFocus();
                input.setText("Grace Hopper");
                input.selectRange(8, 2);
                return input;
            });
            fx(() -> {
                var scene = app.stage.getScene();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var scroll = (ScrollPane) scene.getRoot();
                scroll.setVvalue(.42);
                assertSame(field, scene.getFocusOwner());
                app.view.push("title = Text(\"First\")\n$name = \"changed\"\ntail = Text(\"Still streaming");
                app.view.flush();
                assertSame(field, app.find("search"));
                assertSame(field, scene.getFocusOwner());
                assertEquals("Grace Hopper", field.getText());
                assertEquals(8, field.getAnchor());
                assertEquals(2, field.getCaretPosition());
                assertEquals(.42, scroll.getVvalue(), .001);
                app.view.finish();
                app.view.applyPatch("title = Text(\"Edited\")");
                app.view.flush();
                assertSame(field, app.find("search"));
                assertEquals("Grace Hopper", app.view.getState().get("$name"));
                assertEquals("Edited", ((Label) app.find("title")).getText());
            });
        } finally { fx(app::close); }
    }

    @Test void backgroundBurstRendersOnOnePulseWithoutExplicitFlush() throws Exception {
        var app = fx(FxHarness::new);
        var done = new CountDownLatch(1);
        try {
            fx(() -> {
                app.view.streamingProperty().addListener((obs, old, streaming) -> done.countDown());
                CompletableFuture.runAsync(() -> {
                    String input = "root = Stack([title])\ntitle = Text(\"Hello 👋\")";
                    for (int i = 0; i < input.length(); i++) app.view.push(input.substring(i, i + 1));
                }).join();
            });
            assertTrue(done.await(60, TimeUnit.SECONDS));
            fx(() -> {
                assertEquals(1, app.frames);
                assertEquals("Hello 👋", ((Label) app.find("title")).getText());
            });
        } finally { fx(app::close); }
    }
}
