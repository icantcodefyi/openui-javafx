package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * §5.1 and §7: a patch that deletes a state declaration keeps the store's value. Defaults apply
 * only when a variable has no value yet, and deleting a declaration never deletes its store key.
 */
class PatchStateTest {
    private static final String PROGRAM = """
            $a = "keep"
            root = Card([title])
            title = TextContent($a)
            """;

    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new javafx.scene.Scene(view);
        return view;
    }

    @Test void deletingADeclarationKeepsTheValue() throws Exception {
        fx(() -> {
            var view = view();
            view.setText(PROGRAM);
            view.flush();
            assertEquals(Map.of("$a", "keep"), view.getState());
            view.applyPatch("title = TextContent(\"New \" + $a)\n$a = null");
            view.flush();
            assertFalse(view.getText().contains("$a = "), view.getText());
            assertEquals(Map.of("$a", "keep"), view.getState());
            assertTrue(texts(view).contains("New keep"), texts(view)::toString);
        });
    }

    @Test void aUserValueSurvivesTheDeletionToo() throws Exception {
        fx(() -> {
            var view = view();
            view.setText(PROGRAM);
            view.flush();
            view.setState(Map.of("$a", "typed"));
            view.flush();
            view.applyPatch("$a = null");
            view.flush();
            assertEquals(Map.of("$a", "typed"), view.getState());
        });
    }

    @Test void anExplicitDeclarationStillReplacesAnUntouchedDefault() throws Exception {
        fx(() -> {
            var view = view();
            view.setText(PROGRAM);
            view.flush();
            view.applyPatch("$a = \"changed\"");
            view.flush();
            assertEquals(Map.of("$a", "changed"), view.getState());
            view.applyPatch("$b = null\ntitle = TextContent($a + $b)");
            view.flush();
            assertEquals("changed", view.getState().get("$a"));
            assertTrue(view.getState().containsKey("$b"));
            assertNull(view.getState().get("$b"));
        });
    }

    @Test void anUndeclaredNameStillStartsAsNull() throws Exception {
        fx(() -> {
            var view = view();
            view.setText("root = Card([TextContent($missing)])");
            view.flush();
            assertTrue(view.getState().containsKey("$missing"), view.getState()::toString);
            assertNull(view.getState().get("$missing"));
        });
    }

    /** A restored form applies once: a later patch must not undo what the user typed since. */
    @Test void aPatchKeepsAFieldEditedAfterARestore() throws Exception {
        fx(() -> {
            var view = view();
            view.setState(Map.of("f", Map.of("city", Map.of("value", "London", "componentType", "input"))));
            view.setText("""
                    root = Form("f", Buttons([]), [city])
                    city = Input("city", "City", "text")
                    """);
            view.flush();
            var field = (TextField) view.lookup(".openui-input");
            assertEquals("London", field.getText());
            field.setText("Paris");
            view.flush();
            view.applyPatch("$x = 42");
            view.flush();
            assertEquals("Paris", field.getText());
            assertEquals("Paris", ((Map<?, ?>) ((Map<?, ?>) view.getState().get("f")).get("city")).get("value"),
                    view.getState()::toString);
        });
    }

    /** A redefined mutation has not run, and what the frame shows says so, as getQueryStatus() does. */
    @Test void aRedefinedMutationShowsIdleOnScreen() throws Exception {
        var view = fx(() -> {
            var surface = view();
            surface.setToolProvider((tool, args) -> java.util.concurrent.CompletableFuture.completedFuture("ok"));
            surface.setText("""
                    root = Card([state, save])
                    state = TextContent(m.status)
                    m = Mutation("save", {})
                    save = Button("Save", Action([@Run(m)]))
                    """);
            surface.flush();
            ((Button) surface.lookup(".button")).fire();
            surface.flush();
            return surface;
        });
        fx(view::flush);
        fx(view::flush);
        fx(() -> {
            assertEquals("success", ((Map<?, ?>) view.getQueryStatus().get("m")).get("status"));
            assertTrue(texts(view).contains("success"), texts(view)::toString);
            view.applyPatch("m = Mutation(\"new\", {})");
            view.flush();
            assertEquals("idle", ((Map<?, ?>) view.getQueryStatus().get("m")).get("status"));
            assertTrue(texts(view).contains("idle"), texts(view)::toString);
            assertFalse(texts(view).contains("success"), texts(view)::toString);
        });
    }

    static List<String> texts(Parent root) {
        var out = new ArrayList<String>();
        collect(root, out);
        return out;
    }

    /** Visible text in tree order: labels, and the runs of text flows joined per flow. */
    private static void collect(Node node, List<String> out) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled labeled) {
            if (labeled.getText() != null && !labeled.getText().isEmpty()) out.add(labeled.getText());
            return;
        }
        if (node instanceof javafx.scene.text.TextFlow flow) {
            var text = new StringBuilder();
            for (Node child : flow.getChildren()) if (child instanceof javafx.scene.text.Text run) text.append(run.getText());
            if (!text.isEmpty()) out.add(text.toString());
            return;
        }
        if (node instanceof javafx.scene.text.Text run) {
            if (!run.getText().isEmpty()) out.add(run.getText());
            return;
        }
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, out);
    }
}
