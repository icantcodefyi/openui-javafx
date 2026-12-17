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

    @Test void patchedNewStreamDropsPreviousMutationContinuation() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.push(PROGRAM);
            app.view.applyPatch("title = Text(\"Hotels\")");
            app.view.flush();
            assertTrue(app.view.isStreaming());
            app.view.finish();
            app.view.flush();
        });
        saves.get(0).complete("ok");
        app.settle();
        fx(() -> {
            assertTrue(app.events.isEmpty());
            assertTrue(app.view.getErrors().isEmpty());
            assertEquals(List.of("read", "save", "read"), tools);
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

    @Test void laterTargetRedefinedAsMutationIsSkippedNotRun() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("last = Mutation(\"newTool\", {})");
            app.view.flush();
        });
        saves.get(0).complete("ok");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save"), tools, "@Run(last) must not run the new mutation");
            assertEquals(1, app.events.size(), "Actions after the skipped step still run, as for a deleted target");
            assertEquals("done", app.events.get(0).get("humanFriendlyMessage"));
            assertEquals("idle", ((Map<?, ?>) app.view.getQueryStatus().get("last")).get("status"));
            OpenUIError skipped = only(OpenUIErrorCode.RuntimeError);
            assertEquals("last", skipped.getStatementId());
            assertTrue(skipped.getMessage().contains("@Run(last) now names a mutation, not the query"),
                    skipped.getMessage());
            assertTrue(skipped.getMessage().contains("1 action skipped"), skipped.getMessage());
            assertTrue(skipped.getHint().contains("request"), skipped.getHint());
        });
    }

    @Test void laterQueryRedefinedIsSkipped() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("last = Query(\"other\", {}, \"none\")");
            app.view.flush();
            assertEquals(List.of("read", "save", "other"), tools, "The new definition loads by itself");
        });
        saves.get(0).complete("ok");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save", "other"), tools, "@Run(last) must not refetch a different query");
            assertEquals(1, app.events.size());
            OpenUIError skipped = only(OpenUIErrorCode.RuntimeError);
            assertTrue(skipped.getMessage().contains("@Run(last) was redefined"), skipped.getMessage());
        });
    }

    @Test void redefinedRunningMutationDiscardsResultAndCancelsSequence() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("request = Mutation(\"other\", {})");
            app.view.flush();
            assertEquals("idle", ((Map<?, ?>) app.view.getQueryStatus().get("request")).get("status"),
                    "The new definition has not run");
        });
        saves.get(0).complete("OLD_RESULT");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save"), tools);
            var request = (Map<?, ?>) app.view.getQueryStatus().get("request");
            assertEquals("idle", request.get("status"), request::toString);
            assertNull(request.get("data"), "The old operation's result is not the new one's");
            assertTrue(app.events.isEmpty(), "The rest of the sequence is cancelled");
            OpenUIError skipped = only(OpenUIErrorCode.RuntimeError);
            assertEquals("request", skipped.getStatementId());
            assertTrue(skipped.getMessage().contains("@Run(request) redefined while it was running"),
                    skipped.getMessage());
            assertTrue(skipped.getMessage().contains("2 actions skipped"), skipped.getMessage());

            // The new definition runs normally on the next click.
            app.click("save");
            app.view.flush();
        });
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save", "other", "read"), tools);
            assertEquals(1, app.events.size());
            assertEquals("success", ((Map<?, ?>) app.view.getQueryStatus().get("request")).get("status"));
        });
    }

    @Test void stateSetEarlierInTheSequenceDoesNotRedefineTarget() throws Exception {
        fx(() -> app.load("""
                $tool = "save"
                root = Stack([go])
                send = Mutation($tool, {})
                go = Button("Go", Action([@Set($tool, "alt"), @Run(send), @ToAssistant("sent")]))
                """));
        fx(() -> app.click("go"));
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("alt"), tools);
            assertEquals(1, app.events.size(), app.view.getErrors()::toString);
            assertTrue(app.view.getErrors().isEmpty(), app.view.getErrors()::toString);
        });
    }

    @Test void reformattedTargetsKeepTheContinuation() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            app.click("save");
            app.view.applyPatch("""
                    request = Mutation( "save",  {} )  // same operation, new layout
                    last = Query("read",
                                 {}, "none")
                    """);
            app.view.flush();
        });
        saves.get(0).complete("ok");
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(List.of("read", "save", "read"), tools);
            assertEquals(1, app.events.size());
            assertEquals("success", ((Map<?, ?>) app.view.getQueryStatus().get("request")).get("status"));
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
