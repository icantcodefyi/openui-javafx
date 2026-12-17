package dev.openuifx.adapter;

import org.junit.jupiter.api.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * §6.1 for a query that reads another query while that one refetches, fails and is retried.
 * The expected calls are what TypeScript lang-core 1.3.0's query manager makes for the same
 * program and steps; docs/spec-compatibility.md lists them.
 */
class DependentQueryTest {
    private record Call(String tool, Map<String, Object> args, CompletableFuture<Object> result) {
        @Override public String toString() { return tool + " " + args; }
    }

    private FxHarness app;
    private final List<Call> calls = new ArrayList<>();

    @BeforeEach void mount() throws Exception {
        app = fx(FxHarness::new);
        fx(() -> {
            app.view.setToolProvider((tool, args) -> {
                var call = new Call(tool, new TreeMap<>(args), new CompletableFuture<>());
                calls.add(call);
                return call.result;
            });
            app.load("""
                    $tag = "a"
                    $other = 1
                    root = Stack([refresh])
                    q1 = Query("t1", {tag: $tag}, {v: 0})
                    q2 = Query("t2", {x: q1.v, tag: $tag}, {out: 0})
                    q3 = Query("t3", {x: q1.v, other: $other}, {out: 0})
                    refresh = Button("Refresh", Action([@Run(q1)]))
                    """);
        });
    }

    private void set(String key, Object value) throws Exception {
        fx(() -> {
            app.view.setState(Map.of(key, value));
            app.view.flush();
        });
        app.settle();
    }

    @AfterEach void unmount() throws Exception { fx(app::close); }

    private void complete(int index, Object value) throws Exception {
        calls.get(index).result.complete(value);
        app.settle();
    }

    private List<String> made() {
        return calls.stream().filter(call -> !call.tool.equals("t3")).map(Call::toString).toList();
    }

    private List<String> made(String tool) {
        return calls.stream().filter(call -> call.tool.equals(tool)).map(Call::toString).toList();
    }

    private int index(String call) { return calls.stream().map(Call::toString).toList().lastIndexOf(call); }

    @Test void readerTakesThePreviousResultOnceAndWaitsForTheRetry() throws Exception {
        assertEquals(List.of("t1 {tag=a}"), made());
        complete(index("t1 {tag=a}"), Map.of("v", 1));
        assertEquals(List.of("t1 {tag=a}", "t2 {tag=a, x=1.0}"), made());
        complete(index("t2 {tag=a, x=1.0}"), Map.of("out", 1));
        complete(index("t3 {other=1.0, x=1.0}"), Map.of("out", 1));

        // While q1 refetches for "b", its previous result stays visible, and q2 reads it.
        set("$tag", "b");
        assertEquals(List.of("t1 {tag=a}", "t2 {tag=a, x=1.0}", "t1 {tag=b}", "t2 {tag=b, x=1.0}"), made());
        complete(index("t2 {tag=b, x=1.0}"), Map.of("out", 2));

        // q1 fails for "b". q2 already has the result for these arguments and does not run again.
        calls.get(index("t1 {tag=b}")).result.completeExceptionally(new IllegalStateException("down"));
        app.settle();
        assertEquals(4, made().size(), () -> made().toString());

        // @Run(q1) retries. q2 waits for the retry, so the stale arguments are not sent again.
        fx(() -> app.click("refresh"));
        app.settle();
        assertEquals(List.of("t1 {tag=a}", "t2 {tag=a, x=1.0}", "t1 {tag=b}", "t2 {tag=b, x=1.0}", "t1 {tag=b}"), made());
        fx(() -> {
            assertEquals(List.of("q1"), app.view.getQueryStatus().get("__openui_loading"));
            assertEquals(Map.of("out", 2d), app.view.getQueryStatus().get("q2"));
        });
        complete(calls.size() - 1, Map.of("v", 3));
        assertEquals("t2 {tag=b, x=3.0}", made().get(5));
        assertEquals(6, made().size(), () -> made().toString());
    }

    /**
     * §6.1: a failed query keeps its readers waiting until it is retried. lang-core 1.3.0 instead
     * runs q3 with q1's earlier result, {@code t3 {other=2, x=1}}, when only q3's own $other changes.
     */
    @Test void readerOfAFailedQueryWaitsWhenItsOwnArgumentsChange() throws Exception {
        complete(index("t1 {tag=a}"), Map.of("v", 1));
        complete(index("t3 {other=1.0, x=1.0}"), Map.of("out", 1));
        set("$tag", "b");
        calls.get(index("t1 {tag=b}")).result.completeExceptionally(new IllegalStateException("down"));
        app.settle();
        set("$other", 2);
        assertEquals(List.of("t3 {other=1.0, x=1.0}"), made("t3"));
        fx(() -> app.click("refresh"));
        app.settle();
        complete(calls.size() - 1, Map.of("v", 3));
        assertEquals(List.of("t3 {other=1.0, x=1.0}", "t3 {other=2.0, x=3.0}"), made("t3"));
    }
}
