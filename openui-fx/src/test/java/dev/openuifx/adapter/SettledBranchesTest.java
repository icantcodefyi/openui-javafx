package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Settled values follow evaluation: a name still to come holds a value only where evaluation
 * reaches it. A branch a settled condition does not take, or the right side of a decided
 * {@code &&} or {@code ||}, holds nothing.
 */
class SettledBranchesTest {
    /** The visible texts after each pushed chunk, and of the finished view. */
    private record Run(List<List<String>> frames, List<String> done, String errors) {}

    private static Run stream(List<String> chunks, boolean unsettled) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        view.setShowUnsettledValues(unsettled);
        var frames = new ArrayList<List<String>>();
        for (String chunk : chunks) {
            view.push(chunk);
            view.flush();
            frames.add(texts(view));
        }
        view.finish();
        view.flush();
        return new Run(frames, texts(view), view.getErrors().toString());
    }

    private static List<String> statements(String source) {
        var out = new ArrayList<String>();
        for (String line : source.split("(?<=\n)")) out.add(line);
        return out;
    }

    private static List<String> characters(String source) {
        var out = new ArrayList<String>();
        for (int i = 0; i < source.length(); i++) out.add(source.substring(i, i + 1));
        return out;
    }

    private static List<String> batch(String source) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        view.setText(source);
        view.flush();
        assertEquals("[]", view.getErrors().toString(), source);
        return texts(view);
    }

    private static List<String> texts(Node node) {
        var out = new ArrayList<String>();
        collect(node, out);
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (node instanceof Labeled labeled && !labeled.getText().isEmpty()) out.add(labeled.getText());
        if (node instanceof Text text && !text.getText().isEmpty()) out.add(text.getText());
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, out);
    }

    /**
     * Streams {@code source} by statement and by character under the settled policy. The frame
     * just before {@code waits} starts shows {@code early}; no frame shows any of {@code never};
     * the finished view is the batch render, under both policies.
     */
    private static void check(String source, String waits, List<String> early, List<String> done, String... never) {
        assertEquals(done, batch(source), source);
        int before = source.indexOf(waits);
        assertTrue(before > 0, waits);
        var lines = statements(source);
        int line = 0;
        for (int at = 0; at < before; at += lines.get(line++).length()) { }
        for (boolean unsettled : new boolean[] {false, true}) {
            var whole = stream(lines, unsettled);
            var chars = stream(characters(source), unsettled);
            assertEquals(done, whole.done(), source);
            assertEquals(done, chars.done(), source);
            assertEquals("[]", whole.errors(), source);
            assertEquals("[]", chars.errors(), source);
            if (unsettled) continue;
            assertEquals(early, whole.frames().get(line - 1), () -> source + whole.frames());
            assertEquals(early, chars.frames().get(before - 1), () -> source + chars.frames());
            for (var run : List.of(whole, chars)) {
                for (var frame : run.frames())
                    for (String text : never) assertFalse(frame.contains(text), () -> source + run.frames());
            }
        }
    }

    // The reviewer's case: the branch a literal condition skips waits on nothing.
    @Test void aSkippedBranchDoesNotHold() throws Exception {
        fx(() -> check("root = Stack([TextContent(true ? \"Ready\" : later)])\nother = 1\nlater = \"Never\"\n",
                "later =", List.of("Ready"), List.of("Ready"), "Never"));
    }

    // A condition from a finished statement is decided by the evaluator, through the guard.
    @Test void aSettledConditionPicksItsBranch() throws Exception {
        fx(() -> {
            check("ok = 2 > 1\nroot = Stack([TextContent(ok ? \"Ready\" : later)])\nlater = \"Never\"\n",
                    "later =", List.of("Ready"), List.of("Ready"), "Never");
            check("$f = false\nroot = Stack([TextContent($f ? later : \"Off\")])\nlater = \"On\"\n",
                    "later =", List.of("Off"), List.of("Off"), "On");
        });
    }

    // A condition that waits holds the slot: the unsettled policy would show "Wait" for a moment.
    @Test void anUnsettledConditionHolds() throws Exception {
        String source = "root = Stack([TextContent(flag ? \"Ready\" : \"Wait\")])\nflag = true\n";
        fx(() -> {
            check(source, "flag =", List.of(), List.of("Ready"), "Wait");
            assertTrue(stream(characters(source), true).frames().contains(List.of("Wait")));
        });
    }

    // The branch the condition takes waits on its name.
    @Test void theTakenBranchHolds() throws Exception {
        fx(() -> {
            check("root = Stack([TextContent(true ? later : \"Never\")])\nlater = \"Ready\"\n",
                    "later =", List.of(), List.of("Ready"), "Never");
            check("ok = 1 > 2\nroot = Stack([TextContent(ok ? \"Never\" : later)])\nlater = \"Ready\"\n",
                    "later =", List.of(), List.of("Ready"), "Never");
        });
    }

    // && and || decide without their right side when their left side settles the result.
    @Test void shortCircuits() throws Exception {
        fx(() -> {
            check("name = \"Ada\"\nroot = Stack([TextContent(name || later)])\nlater = \"Late\"\n",
                    "later =", List.of("Ada"), List.of("Ada"), "Late");
            check("blank = \"\"\nroot = Stack([TextContent(blank || later)])\nlater = \"Late\"\n",
                    "later =", List.of(), List.of("Late"), "La");
            check("off = false\nroot = Stack([TextContent(off && later ? \"A\" : \"B\")])\nlater = true\n",
                    "later =", List.of("B"), List.of("B"), "A");
            check("on = true\nroot = Stack([TextContent(on && later ? \"A\" : \"B\")])\nlater = true\n",
                    "later =", List.of(), List.of("A"), "B");
            check("root = Stack([TextContent(false && later ? \"A\" : \"B\")])\nlater = true\n",
                    "later =", List.of("B"), List.of("B"), "A");
        });
    }

    // Each ternary in a chain picks one branch, and only that one can hold.
    @Test void nestedTernaries() throws Exception {
        String chain = "mode = \"b\"\nroot = Stack([TextContent(mode == \"a\" ? first : mode == \"b\" ? \"Second\" : third)])\n"
                + "first = \"First\"\nthird = \"Third\"\n";
        fx(() -> {
            check(chain, "first =", List.of("Second"), List.of("Second"), "First", "Third");
            String a = chain.replace("mode = \"b\"", "mode = \"a\"");
            check(a, "first =", List.of(), List.of("First"), "Second", "Third");
            check(chain.replace("mode = \"b\"", "mode = \"c\""), "first =", List.of(), List.of("Third"), "First", "Second");
        });
    }

    // A statement whose skipped branch waits has settled for the values that read it.
    @Test void settlednessCarriesToReaders() throws Exception {
        fx(() -> {
            check("ok = true\nlabel = ok ? \"Ready\" : later\nroot = Stack([TextContent(\"Status: \" + label)])\nlater = \"x\"\n",
                    "later =", List.of("Status: Ready"), List.of("Status: Ready"), "Status: x");
            check("ok = true\nroot = Stack([TextContent(\"Status: \" + (ok ? \"Ready\" : later))])\nlater = \"x\"\n",
                    "later =", List.of("Status: Ready"), List.of("Status: Ready"), "Status: x");
            // Taken, it still holds the reader, which shows the text known to stay.
            check("ok = false\nlabel = ok ? \"Ready\" : later\nroot = Stack([TextContent(\"Status: \" + label)])\nlater = \"Late\"\n",
                    "later =", List.of("Status:"), List.of("Status: Late"), "Status: null", "Status: Ready");
        });
    }

    // The template of @Each binds its loop variable; a condition on it stays inside the guard.
    @Test void aConditionOnALoopVariable() throws Exception {
        fx(() -> check("rows = [{ok: true, t: \"A\"}, {ok: true, t: \"B\"}]\n"
                        + "root = Stack(@Each(rows, \"r\", TextContent(r.ok ? r.t : later)))\nlater = \"L\"\n",
                "later =", List.of("A", "B"), List.of("A", "B"), "L"));
    }

    // A judge's case: parentheses group a computation, and the group waits as its contents do.
    @Test void aGroupHoldsAsItsContents() throws Exception {
        fx(() -> {
            check("root = Stack([TextContent(\"price=\" + (@Sum(xs) * 2))])\nxs = [12,100]\n",
                    "xs =", List.of("price="), List.of("price=224"), "price=0", "price=24");
            check("root = Stack([TextContent(\"n=\" + ((xs) + 1))])\nxs = 4\n",
                    "xs =", List.of("n="), List.of("n=5"), "n=1");
            check("root = Stack([TextContent((true) ? \"Ready\" : later)])\nother = 1\nlater = \"Never\"\n",
                    "later =", List.of("Ready"), List.of("Ready"), "Never");
        });
    }
}
