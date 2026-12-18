package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** Nothing a model writes makes {@code flush()} throw, and every failure ends up in {@code getErrors()} (§8, §10). */
class RuntimeErrorReportingTest {

    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view);
        return view;
    }

    private static List<OpenUIErrorCode> codes(OpenUIView view) {
        return view.getErrors().stream().map(OpenUIError::getCode).toList();
    }

    // §6.1 and §8.1: arguments past the size limit report the limit and never reach a tool. The query's
    // cache key used to fail, and the dependent-query check then threw a NullPointerException from flush.
    @Test void oversizedQueryArgumentsReportTheLimitInsteadOfThrowing() throws Exception {
        String big = "x".repeat(6_000_000);
        fx(() -> {
            var view = view();
            var calls = new ArrayList<String>();
            view.setToolProvider((tool, args) -> {
                calls.add(tool);
                return CompletableFuture.completedFuture(Map.of("ok", 1));
            });
            view.setText("s = \"" + big + "\"\nq = Query(\"fetch\", {a: s, b: s, c: s}, {ok: 0})\n"
                    + "root = TextContent(\"\" + q.ok)");
            assertDoesNotThrow(view::flush);
            var limit = view.getErrors().stream().filter(e -> e.getCode() == OpenUIErrorCode.SizeLimit).toList();
            assertEquals(1, limit.size(), view.getErrors()::toString);
            assertEquals("q", limit.get(0).getStatementId());
            assertEquals(List.of(), calls, "Oversized arguments never reach a tool");
            assertNotNull(find(view, n -> isText(n, "0")), "The query keeps its default");

            // A later frame of the same program reports it once more, and recovers when the arguments fit.
            view.setText("s = \"" + big + "\"\nq = Query(\"fetch\", {a: s, b: s, c: s}, {ok: 0})\n"
                    + "root = TextContent(\"\" + q.ok)\n");
            assertDoesNotThrow(view::flush);
            assertEquals(1, codes(view).stream().filter(OpenUIErrorCode.SizeLimit::equals).count());
            view.setText("s = \"small\"\nq = Query(\"fetch\", {a: s, b: s, c: s}, {ok: 0})\nroot = TextContent(\"\" + q.ok)");
            view.flush();
            assertFalse(codes(view).contains(OpenUIErrorCode.SizeLimit), view.getErrors()::toString);
            assertEquals(List.of("fetch"), calls);
        });
    }

    // §10: whatever escapes the narrower recoveries is reported, and the last frame stays on screen.
    @Test void anUnexpectedFailureInAFrameBecomesARuntimeError() throws Exception {
        fx(() -> {
            var view = view();
            view.setText("root = TextContent(\"kept\")");
            view.flush();
            Node kept = find(view, n -> isText(n, "kept"));
            assertNotNull(kept);
            assertEquals(List.of(), view.getErrors());

            Session.frameProbe = () -> { throw new IllegalStateException("unexpected"); };
            try {
                view.setText("root = TextContent(\"next\")");
                assertDoesNotThrow(view::flush);
            } finally {
                Session.frameProbe = null;
            }
            assertEquals(1, view.getErrors().size(), view.getErrors()::toString);
            var error = view.getErrors().get(0);
            assertEquals(OpenUIErrorCode.RuntimeError, error.getCode());
            assertTrue(error.getMessage().contains("IllegalStateException: unexpected"), error.getMessage());
            assertSame(kept, find(view, n -> isText(n, "kept")),
                    "The last good frame stays");

            // The next frame recovers and clears the error (§8.3).
            view.setText("root = TextContent(\"next\")\n");
            view.flush();
            assertNotNull(find(view, n -> isText(n, "next")));
            assertEquals(List.of(), view.getErrors());
        });
    }

    // A {steps: [...]} object is data, and no cell ever prints the renderer's own record.
    @Test void tableCellsPrintDataAndActionsNotInternalRecords() throws Exception {
        fx(() -> {
            var view = view();
            view.setText("root = Table([Col(\"Plan\", [{steps: [{type: \"cook\"}]}]), Col(\"Go\", [@ToAssistant(\"hi\")])])");
            view.flush();
            var cells = new ArrayList<String>();
            collect(view, n -> n instanceof Label l && l.getStyleClass().contains("openui-table-cell"),
                    n -> cells.add(((Label) n).getText()));
            assertEquals(List.of("{\"steps\":[{\"type\":\"cook\"}]}",
                    "{\"steps\":[{\"type\":\"continue_conversation\",\"message\":\"hi\"}]}"), cells);
            assertEquals(List.of(), view.getErrors());
        });
    }

    @Test void actionTextIsItsJson() throws Exception {
        var plan = new Values.Plan(new com.openui.lang.OpenUIActionPlanValue(new com.openui.lang.ActionStep[] {
                new com.openui.lang.ActionStep.OpenUrl("https://x.test")}), Safety.NONE);
        String json = "{\"steps\":[{\"type\":\"open_url\",\"url\":\"https://x.test\"}]}";
        assertEquals(json, OpenUIValues.text(plan));
        assertEquals(json, plan.toString());
        assertEquals("[" + json + "]", OpenUIValues.text(List.of(plan)));
        var legacy = new Values.Legacy("open_url", Map.of("url", "https://x.test"));
        assertEquals("{\"type\":\"open_url\",\"params\":{\"url\":\"https://x.test\"}}", OpenUIValues.text(legacy));
        assertEquals(OpenUIValues.text(legacy), String.valueOf(legacy));
    }

    // §3.6: a function that throws reports runtime-error. In a @Set the error used to go into the
    // frame's list, which the render the @Set itself caused cleared at once.
    @Test void aSetStepThatThrowsReportsItsRuntimeError() throws Exception {
        var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
                .function("Boom", json("{\"params\":{\"properties\":{}},\"returns\":{\"type\":\"number\"},"
                        + "\"description\":\"Throws\"}"))
                .build();
        fx(() -> {
            var view = new OpenUIView(spec.library(Map.of("Boom", args -> { throw new RuntimeException("kaboom"); })),
                    StandardComponents.createRegistry());
            new Scene(view);
            view.setText("$x = 1\nroot = Stack([Button(\"Go\", @Set($x, @Boom())), TextContent(\"x\" + $x)])");
            view.flush();
            assertEquals(List.of(), view.getErrors());

            ((Button) view.lookup(".button")).fire();
            view.flush();
            var runtime = view.getErrors().stream().filter(e -> e.getCode() == OpenUIErrorCode.RuntimeError).toList();
            assertEquals(1, runtime.size(), view.getErrors()::toString);
            assertTrue(runtime.get(0).getMessage().contains("kaboom"), runtime.get(0).getMessage());
            assertNull(view.getState().get("$x"), "The call evaluates to null");

            // It survives later frames of the same message, and a second click does not repeat it.
            view.setState(Map.of("$x", 2));
            view.flush();
            ((Button) view.lookup(".button")).fire();
            view.flush();
            assertEquals(1, view.getErrors().stream().filter(e -> e.getCode() == OpenUIErrorCode.RuntimeError).count(),
                    view.getErrors()::toString);

            // A new message starts with no errors (§8.3).
            view.reset();
            view.setText("root = TextContent(\"fresh\")");
            view.flush();
            assertEquals(List.of(), view.getErrors());
        });
    }

    private static OpenUIObject json(String text) { return (OpenUIObject) OpenUIValue.Companion.fromJson(text); }

    private static boolean isText(Node n, String text) {
        return n.getStyleClass().contains("openui-text-content") && text.equals(n.getAccessibleText());
    }

    private static Node find(Node node, java.util.function.Predicate<Node> test) {
        if (test.test(node)) return node;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                Node found = find(child, test);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void collect(Node node, java.util.function.Predicate<Node> test, java.util.function.Consumer<Node> sink) {
        if (test.test(node)) sink.accept(node);
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, test, sink);
    }
}
