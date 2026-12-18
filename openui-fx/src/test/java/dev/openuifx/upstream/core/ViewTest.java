package dev.openuifx.upstream.core;

import dev.openuifx.adapter.CoreWindow;
import dev.openuifx.api.ToolProvider;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ViewTest {

    private static final String COUNTER = "$count = 0\nroot = Stack([t, add])\nt = Text(\"Count: \" + $count)"
            + "\nadd = Button(\"Add\", @Set($count, $count + 1))";
    private static final String QUERY = "root = Stack([t, reload])\nq = Query(\"load\", {}, 0)"
            + "\nt = Text(\"n=\" + q)\nreload = Button(\"Reload\", @Run(q))";
    private CoreWindow app;

    @BeforeEach void mount() throws Exception { app = CoreWindow.open(); }
    @AfterEach void unmount() throws Exception { app.close(); }

    private void poll(boolean remount, boolean remove) throws Exception {
        var calls = new LinkedBlockingQueue<String>();
        app.run(() -> {
            app.view.setToolProvider((name, args) -> {
                calls.add(name);
                return CompletableFuture.completedFuture("done");
            });
            app.load("root = Stack([Text(q)])\nq = Query(\"tick\", {}, \"waiting\", 0.05)");
        });
        assertEquals("tick", calls.poll(60, TimeUnit.SECONDS));
        app.run(() -> {
            app.view.flush();
            if (remount) app.remount();
            if (remove) {
                app.view.applyPatch("q = Query(\"tick\", {}, \"waiting\", 0)");
                app.view.flush();
            }
            calls.clear();
        });
        if (remove) assertNull(calls.poll(350, TimeUnit.MILLISECONDS));
        else {
            assertEquals("tick", calls.poll(60, TimeUnit.SECONDS));
            assertEquals("tick", calls.poll(60, TimeUnit.SECONDS));
        }
    }

    // runtime/__tests__/queryManager.test.ts:26
    @Test @DisplayName("fires the refresh timer periodically on a steady mount")
    void firesTheRefreshTimerPeriodicallyOnASteadyMount() throws Exception {
        poll(false, false);
    }

    // runtime/__tests__/queryManager.test.ts:44
    @Test @DisplayName("re-creates the refresh timer after dispose() + re-evaluate (StrictMode re-attach)")
    void reCreatesTheRefreshTimerAfterDisposeReEvaluateStrictModeReAttach() throws Exception {
        poll(true, false);
    }

    // runtime/__tests__/queryManager.test.ts:72
    @Test @DisplayName("clears the timer when the interval is removed")
    void clearsTheTimerWhenTheIntervalIsRemoved() throws Exception {
        poll(false, true);
    }

    // runtime/renderer/__tests__/runtime.test.ts:200
    @Test @DisplayName("runs an action through the view and re-renders after the store change")
    void runsAnActionThroughTheViewAndReRendersAfterTheStoreChange() throws Exception {
        app.run(() -> {
            app.load(COUNTER);
            var changes = new ArrayList<Map<String, Object>>();
            app.view.addStateListener(changes::add);
            app.click("add");
            assertEquals("Count: 1", app.text());
            assertEquals(List.of(Map.of("$count", 1d)), changes);
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:213
    @Test @DisplayName("keeps static elements identical across a store change")
    void keepsStaticElementsIdenticalAcrossAStoreChange() throws Exception {
        app.run(() -> {
            app.load(COUNTER);
            var button = app.find("add");
            assertEquals("Count: 0", app.text());
            app.click("add");
            assertSame(button, app.find("add"));
            assertEquals("Count: 1", app.text());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:150
    @Test @DisplayName("a remount registers mutations and queries again")
    void aRemountRegistersMutationsAndQueriesAgain() throws Exception {
        var calls = new ArrayList<String>();
        app.run(() -> {
            app.view.setToolProvider((name, args) -> {
                calls.add(name);
                return CompletableFuture.completedFuture(1);
            });
            app.load(QUERY.replace("[t, reload]", "[t, reload, add]") + "\nm = Mutation(\"save\")\nadd = Button(\"Save\", @Run(m))");
            app.remount();
            app.click("add");
            app.click("reload");
        });
        app.run(() -> {
            app.view.flush();
            assertEquals(List.of("load", "save", "load"), calls);
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:534
    @Test @DisplayName("the same provider object keeps its results; a map updated in place is read at call time")
    void theSameProviderObjectKeepsItsResultsAMapUpdatedInPlaceIsReadAtCallTime() throws Exception {
        var next = new java.util.concurrent.atomic.AtomicInteger(1);
        var count = new java.util.concurrent.atomic.AtomicInteger();
        ToolProvider provider = (name, args) -> {
            count.incrementAndGet();
            return CompletableFuture.completedFuture(next.get());
        };
        app.run(() -> {
            app.view.setToolProvider(provider);
            app.load(QUERY);
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=1", app.text());
            next.set(5);
            app.view.setToolProvider(provider);
            app.view.flush();
            assertEquals(1, count.get());
            assertEquals("n=1", app.text());
            app.click("reload");
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=5", app.text());
            assertEquals(2, count.get());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:578
    @Test @DisplayName("a provider that becomes null and back gets a new query manager (as react-lang 1.2)")
    void aProviderThatBecomesNullAndBackGetsANewQueryManagerAsReactLang12() throws Exception {
        app.run(() -> {
            app.view.setToolProvider((name, args) -> CompletableFuture.completedFuture(1));
            app.load(QUERY);
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=1", app.text());
            app.view.setToolProvider(null);
            app.view.flush();
            assertNotEquals("n=1", app.text());
            app.view.setToolProvider((name, args) -> CompletableFuture.completedFuture(2));
            app.view.flush();
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=2", app.text());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:697
    @Test @DisplayName("retry refetches the failed queries")
    void retryRefetchesTheFailedQueries() throws Exception {
        var count = new java.util.concurrent.atomic.AtomicInteger();
        app.run(() -> {
            app.view.setToolProvider((name, args) -> count.incrementAndGet() == 1
                    ? CompletableFuture.failedFuture(new IllegalStateException("down"))
                    : CompletableFuture.completedFuture(4));
            app.load(QUERY);
        });
        app.run(() -> {
            app.view.flush();
            assertEquals(1, app.view.getErrors().size());
            assertTrue(app.view.getErrors().get(0).getMessage().contains("down"));
            app.click("reload");
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=4", app.text());
            assertTrue(app.view.getErrors().isEmpty());
            assertEquals(2, count.get());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:718
    @Test @DisplayName("a provider switched to null and back gets a new manager in the same render, with no error")
    void aProviderSwitchedToNullAndBackGetsANewManagerInTheSameRenderWithNoError() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        ToolProvider provider = (name, args) -> CompletableFuture.completedFuture(calls.incrementAndGet());
        app.run(() -> {
            app.view.setToolProvider(provider);
            app.load(QUERY);
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=1", app.text());
            app.view.setToolProvider(null);
            app.view.setToolProvider(provider);
            app.view.flush();
        });
        app.run(() -> {
            app.view.flush();
            assertEquals(2, calls.get());
            assertEquals("n=2", app.text());
            assertTrue(app.view.getErrors().isEmpty());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:737
    @Test @DisplayName("an initialState echoed back from onStateUpdate keeps the view and the typed state")
    void anInitialStateEchoedBackFromOnStateUpdateKeepsTheViewAndTheTypedState() throws Exception {
        app.run(() -> {
            app.load(COUNTER);
            app.view.setState(Map.of("$count", 3));
            app.view.flush();
            var button = app.find("add");
            app.view.addStateListener(state -> app.view.setState(new HashMap<>(state)));
            app.click("add");
            app.view.flush();
            assertSame(button, app.find("add"));
            assertEquals("Count: 4", app.text());
            assertEquals(4d, app.view.getState().get("$count"));
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:755
    @Test @DisplayName("an initialState with new content is applied again")
    void anInitialStateWithNewContentIsAppliedAgain() throws Exception {
        app.run(() -> {
            app.load(COUNTER);
            for (double v : List.of(1d, 2d)) {
                var form = Map.of("f", Map.of("value", v));
                app.view.setState(Map.of("form", form));
                app.view.flush();
                assertEquals(form, app.view.getState().get("form"));
            }
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:132
    @Test @DisplayName("ignores render errors while streaming and reports them after")
    void ignoresRenderErrorsWhileStreamingAndReportsThemAfter() throws Exception {
        app.run(() -> {
            app.failText();
            app.view.push("root = Stack([Text(\"broken\")])\n");
            app.view.flush();
            assertTrue(app.view.getErrors().isEmpty());
            assertTrue(app.view.getStreamingErrors().stream().anyMatch(e -> e.getMessage().contains("boom")));
            app.view.finish();
            app.view.flush();
            assertTrue(app.view.getErrors().stream().anyMatch(e -> e.getMessage().contains("boom")));
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:478
    @Test @DisplayName("is reported when it fails after a stream that registers nothing")
    void isReportedWhenItFailsAfterAStreamThatRegistersNothing() throws Exception {
        app.run(() -> {
            app.failText();
            app.view.push("root = Stack([Text(\"broken\")])\n");
            app.view.flush();
            assertTrue(app.view.getErrors().isEmpty());
            assertTrue(app.view.getStreamingErrors().stream().anyMatch(e -> e.getMessage().contains("boom")));
            app.view.push("\n");
            app.view.flush();
            app.view.finish();
            app.view.flush();
            assertTrue(app.view.getErrors().stream().anyMatch(e -> e.getMessage().contains("boom")));
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:458
    @Test @DisplayName("drops the element's earlier error when it fails while streaming")
    void dropsTheElementSEarlierErrorWhenItFailsWhileStreaming() throws Exception {
        app.run(() -> {
            app.failText();
            app.load("root = Stack([t])\nt = Text(\"broken\")");
            assertTrue(app.view.getErrors().stream().anyMatch(e -> e.getMessage().contains("boom")));
            app.view.push("root = Stack([t])\nt = Text(\"broken\")\n");
            app.view.flush();
            assertTrue(app.view.getStreamingErrors().stream().anyMatch(e -> e.getMessage().contains("boom")));
            assertTrue(app.view.getErrors().isEmpty());
            app.view.push("t = Button(\"OK\")\n");
            app.view.finish();
            app.view.flush();
            assertTrue(app.view.getErrors().isEmpty());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:599
    @Test @DisplayName("reads a value with a `value` key as stored: %s")
    void readsAValueWithAValueKeyAsStoredS() throws Exception {
        app.run(() -> {
            for (var choice : List.of(Map.of("value", "USD", "label", "US Dollar"),
                    Map.of("value", true, "other", false))) {
                app.load("$choice = null\nroot = Stack([field])\nfield = Input(\"c\", \"Choice\", $choice)");
                app.view.setState(Map.of("$choice", choice));
                app.view.flush();
                assertEquals(choice, app.view.getState().get("$choice"));
                assertEquals(choice, app.binding());
            }
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:337
    @Test @DisplayName("an own tool named like a prototype member is called")
    void anOwnToolNamedLikeAPrototypeMemberIsCalled() throws Exception {
        app.run(() -> {
            app.view.setToolProvider((name, args) -> {
                assertEquals("constructor", name);
                return CompletableFuture.completedFuture(3);
            });
            app.load(QUERY.replace("load\"", "constructor\""));
        });
        app.run(() -> {
            app.view.flush();
            assertEquals("n=3", app.text());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:763
    @Test @DisplayName("a new library starts a new runtime with a fresh store (the port re-creates it)")
    void aNewLibraryStartsANewRuntimeWithAFreshStoreThePortReCreatesIt() throws Exception {
        app.run(() -> {
            app.load(COUNTER);
            app.click("add");
            assertEquals("Count: 1", app.text());
        });
        try (var next = CoreWindow.open()) {
            next.run(() -> {
                next.load(COUNTER);
                assertNotSame(app.view, next.view);
                assertEquals("Count: 0", next.text());
            });
        }
    }

    private static final String FORM = "$count = 0\nroot = Stack([Form(\"form\", [field])])\nfield = Input(\"g\", \"G\")";

    private void restored(boolean mounted) {
        var changes = new ArrayList<Map<String, Object>>();
        app.view.setEditListener(changes::add);
        var window = app.view.getScene().getWindow();
        if (!mounted) window.hide();
        app.view.setState(Map.of("$count", 3, "form", Map.of("f", Map.of("value", 1))));
        app.load(COUNTER);
        if (!mounted) app.remount();
        assertTrue(changes.isEmpty());
        assertEquals(Map.of("f", Map.of("value", 1.0)), app.view.getState().get("form"));
        app.load(FORM);
        ((javafx.scene.control.TextField) app.find("field")).setText("x");
        app.view.flush();
        assertEquals(1, changes.size());
    }

    // runtime/renderer/__tests__/runtime.test.ts:101
    @Test @DisplayName("does nothing on commit before mount")
    void doesNothingOnCommitBeforeMount() throws Exception {
        app.run(() -> {
            app.view.getScene().getWindow().hide();
            app.view.setParseResultListener(ignored -> fail("before mount"));
            app.load(COUNTER);
            app.view.setParseResultListener(null);
        });
    }

    // runtime/renderer/runtime.ts: mount() commits the latest frame, so a result parsed while
    // unmounted is delivered once on mount.
    @Test @DisplayName("delivers the parse result held while hidden once the view shows")
    void deliversTheParseResultHeldWhileHiddenOnceTheViewShows() throws Exception {
        app.run(() -> {
            var results = new ArrayList<com.openui.lang.ParseResult>();
            var stage = (javafx.stage.Stage) app.view.getScene().getWindow();
            stage.hide();
            app.view.setParseResultListener(results::add);
            app.load(COUNTER);
            assertTrue(results.isEmpty());
            stage.show();
            app.view.flush();
            assertEquals(List.of(app.view.getParseResult()), results);
            app.view.setParseResultListener(null);
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:109
    @Test @DisplayName("commit is keyed: a repeated commit delivers the parse result once")
    void commitIsKeyedARepeatedCommitDeliversTheParseResultOnce() throws Exception {
        app.run(() -> {
            var results = new ArrayList<com.openui.lang.ParseResult>();
            app.view.setParseResultListener(results::add);
            app.load(COUNTER);
            app.view.flush();
            assertEquals(1, results.size());
            assertSame(app.view.getParseResult(), results.get(0));
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:120
    @Test @DisplayName("reads callbacks live")
    void readsCallbacksLive() throws Exception {
        app.run(() -> {
            var results = new ArrayList<com.openui.lang.ParseResult>();
            app.view.setParseResultListener(ignored -> {});
            app.load(COUNTER);
            app.view.setParseResultListener(results::add);
            app.load(COUNTER + "\n");
            assertEquals(1, results.size());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:191
    @Test @DisplayName("applies state defaults at mount without firing onStateUpdate")
    void appliesStateDefaultsAtMountWithoutFiringOnstateupdate() throws Exception {
        app.run(() -> {
            app.view.setEditListener(ignored -> fail("declared default"));
            app.load(COUNTER);
            assertEquals("Count: 0", app.text());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:625
    @Test @DisplayName("restored form entries and declared defaults fire no onStateUpdate (react-lang's effect order)")
    void restoredFormEntriesAndDeclaredDefaultsFireNoOnstateupdateReactLangSEffectOrder() throws Exception {
        app.run(() -> {
            restored(true);
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:636
    @Test @DisplayName("a new initialState on a mounted renderer fires no onStateUpdate")
    void aNewInitialstateOnAMountedRendererFiresNoOnstateupdate() throws Exception {
        app.run(() -> {
            app.view.setEditListener(ignored -> fail("restored state"));
            app.view.setState(Map.of("$count", 3, "form", Map.of("f", Map.of("value", 1))));
            app.load(COUNTER);
            app.view.setState(Map.of("$count", 7, "form", Map.of("f", Map.of("value", 2))));
            app.load(COUNTER);
            assertEquals(Map.of("$count", 7.0, "form", Map.of("f", Map.of("value", 2.0))), app.view.getState());
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:781
    @Test @DisplayName("a render error set before the commit never mixes with the previous frame's errors")
    void aRenderErrorSetBeforeTheCommitNeverMixesWithThePreviousFrameSErrors() throws Exception {
        app.run(() -> {
            var reports = new ArrayList<List<String>>();
            app.view.getErrors().addListener((javafx.beans.InvalidationListener) ignored ->
                    reports.add(app.view.getErrors().stream().map(e -> e.getCode().getWire()).toList()));
            app.load("root = Stack([Nope(\"x\")])");
            var previous = reports.get(reports.size() - 1);
            assertFalse(previous.isEmpty());
            assertFalse(previous.contains("render-error"));
            app.failText();
            app.load(COUNTER);
            for (var report : reports) assertFalse(report.contains("render-error") && previous.stream().anyMatch(report::contains));
            assertEquals(List.of("render-error"), reports.get(reports.size() - 1));
        });
    }

    // runtime/renderer/__tests__/runtime.test.ts:824
    @Test @DisplayName("restored state and declared defaults fire no onStateUpdate: %s")
    void restoredStateAndDeclaredDefaultsFireNoOnstateupdateS() throws Exception {
        app.run(() -> {
            restored(false);
            app.view.reset();
            app.view.flush();
            restored(true);
        });
    }
}
