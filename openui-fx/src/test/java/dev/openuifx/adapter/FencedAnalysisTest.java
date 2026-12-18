package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * §1.2: the program is the openui blocks of a fenced response, and an {@code openui-js} block is a
 * script that is skipped. The adapter's own analysis of statements and actions reads the same
 * program the parser reads, not the raw response.
 */
class FencedAnalysisTest {
    private static final String FENCE = "```";

    private static OpenUIView view(String text) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view);
        view.setText(text);
        view.flush();
        return view;
    }

    // lang-core 1.3.0 lists a as unresolved: it closes the cycle root → a → b → a.
    @Test void scriptBlockDoesNotRedefineProgramStatements() throws Exception {
        fx(() -> {
            var view = view(FENCE + "openui\nroot = Stack([a])\na = Stack([b])\nb = Stack([a])\n" + FENCE + "\n"
                    + FENCE + "openui-js\na = 1\n" + FENCE);
            assertEquals(List.of(), view.getUnresolvedReferences());
            assertEquals(List.of("a", "b"), view.getCyclicReferences());
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getMessage().equals("Reference cycle: a → b → a")),
                    view.getErrors()::toString);
        });
    }

    // The backtick string in the script holds a double quote that is no quote of the program.
    // lang-core 1.3.0 sets $n to "Hello" on click.
    @Test void quoteInScriptBlockDoesNotHideAnAction() throws Exception {
        fx(() -> {
            var view = view(FENCE + "openui-js\nconst quote = `\"`;\n" + FENCE + "\n"
                    + FENCE + "openui\nroot = Button(label, @Set($n, \"Hello\"))\nlabel = \"Go\"\n$n = \"\"\n" + FENCE);
            ((Button) view.lookup(".button")).fire();
            view.flush();
            assertEquals("Hello", view.getState().get("$n"));
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
        });
    }
}
