package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** §6.3: a sequence waits for its mutation, whatever else changes in the program meanwhile. */
class ActionSequenceTest {
    private static final String PROGRAM = """
            root = Stack([title, save, status])
            title = Text("Fares")
            last = Query("read", {}, "none")
            request = Mutation("save", {})
            status = Text(last)
            save = Button("Save", Action([@Run(request), @Run(last), @ToAssistant("done")]))
            """;

    private FxHarness app;
    private final List<String> tools = new ArrayList<>();
    private final List<CompletableFuture<Object>> saves = new ArrayList<>();

    @BeforeEach void mount() throws Exception {
        app = fx(FxHarness::new);
        fx(() -> app.view.setToolProvider((tool, args) -> {
            tools.add(tool);
            if (!tool.equals("save")) return CompletableFuture.completedFuture(tool + " " + tools.size());
            var pending = new CompletableFuture<Object>();
            saves.add(pending);
            return pending;
        }));
    }

    @AfterEach void unmount() throws Exception { fx(app::close); }

    @Test void flightDemoRefetchesAfterSaveDespiteUnrelatedPatch() throws Exception {
        String demo = Files.readString(Path.of(
                "../examples/src/main/resources/dev/openuifx/examples/demos/02-flight-booking.openui"));
        Stage stage = fx(() -> new Stage());
        try {
            var view = fx(() -> {
                var surface = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                surface.setToolProvider((tool, args) -> {
                    tools.add(tool);
                    if (!tool.equals("save")) return CompletableFuture.completedFuture("Saved " + tools.size());
                    var pending = new CompletableFuture<Object>();
                    saves.add(pending);
                    return pending;
                });
                stage.setScene(new Scene(surface, 720, 900));
                stage.show();
                surface.setText(demo);
                surface.flush();
                return surface;
            });
            fx(view::flush);
            fx(() -> {
                assertEquals(List.of("read"), tools);
                saveButton(view).fire();
                view.flush();
                assertEquals(List.of("read", "save"), tools);
                view.applyPatch("""
                        fares = Card([CardHeader("San Francisco to Osaka", "SFO → KIX  /  One way")])
                        """);
                view.flush();
            });
            saves.get(0).complete("ok");
            fx(view::flush);
            fx(view::flush);
            fx(() -> {
                assertEquals(List.of("read", "save", "read"), tools);
                assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            });
        } finally {
            fx(stage::close);
        }
    }

    @Test void continuationSurvivesPatchToUnrelatedStatement() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("title = Text(\"Fares to Osaka\")");
            app.view.flush();
        });
        saves.get(0).complete("ok");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save", "read"), tools);
            assertEquals(1, app.events.size());
            assertEquals("done", app.events.get(0).get("humanFriendlyMessage"));
            assertEquals("success", ((Map<?, ?>) app.view.getQueryStatus().get("request")).get("status"));
        });
    }

    @Test void removedTargetIsSkippedWithDiagnosticAndRestRuns() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("""
                    status = Text("idle")
                    last = null
                    """);
            app.view.flush();
            assertFalse(app.view.getText().contains("Query(\"read\""), app.view.getText());
        });
        saves.get(0).complete("ok");
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save"), tools);
            assertEquals(1, app.events.size(), "Actions after the skipped step still run");
            OpenUIError skipped = only(OpenUIErrorCode.RuntimeError);
            assertEquals("last", skipped.getStatementId());
            assertTrue(skipped.getMessage().contains("@Run(last)"), skipped.getMessage());
            assertTrue(skipped.getHint().contains("request"), skipped.getHint());
        });
    }

    @Test void removedMutationReportsSkippedRemainder() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("""
                    save = Button("Save")
                    request = null
                    """);
            app.view.flush();
        });
        saves.get(0).complete("ok");
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save"), tools);
            assertTrue(app.events.isEmpty());
            OpenUIError skipped = only(OpenUIErrorCode.RuntimeError);
            assertEquals("request", skipped.getStatementId());
            assertTrue(skipped.getMessage().contains("2 actions skipped"), skipped.getMessage());
        });
    }

    @Test void newProgramDropsContinuationButSameTextKeepsIt() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.setText(PROGRAM);
            app.view.flush();
        });
        saves.get(0).complete("ok");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save", "read"), tools);
            assertEquals(1, app.events.size());
            app.click("save");
            app.view.setText(PROGRAM.replace("Fares", "Hotels"));
            app.view.flush();
        });
        saves.get(1).complete("ok");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save", "read", "save"), tools);
            assertEquals(1, app.events.size(), "A stale completion must not continue into the new program");
            assertTrue(app.view.getErrors().isEmpty(), app.view.getErrors()::toString);
        });
    }

    private OpenUIError only(OpenUIErrorCode code) {
        var matching = app.view.getErrors().stream().filter(e -> e.getCode() == code).toList();
        assertEquals(1, matching.size(), app.view.getErrors()::toString);
        return matching.get(0);
    }

    private static Button saveButton(Parent parent) {
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (child instanceof Button b && "Save itinerary".equals(b.getText())) return b;
            if (child instanceof Parent p) {
                var found = saveButton(p);
                if (found != null) return found;
            }
        }
        return null;
    }
}
