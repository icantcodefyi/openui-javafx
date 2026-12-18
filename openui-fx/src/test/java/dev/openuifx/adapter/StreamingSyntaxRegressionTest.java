package dev.openuifx.adapter;

import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Inputs that once streamed or rendered wrong, each streamed one character at a time through a
 * whole view: items without commas (§1.5), single-quoted strings (§1.4), a dangling exponent
 * (§1.3), member access on a component value (§3.1), a held required prop, and a built-in called
 * without {@code @} (§1.5).
 */
class StreamingSyntaxRegressionTest {
    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        return view;
    }

    private static void frame(OpenUIView view, String chunk) {
        view.push(chunk);
        view.flush();
        view.applyCss();
        view.layout();
    }

    private static void settle(OpenUIView view) {
        view.flush();
        view.applyCss();
        view.layout();
    }

    /** The texts each frame shows while {@code source} streams, then the finished frame's. */
    private static List<List<String>> stream(OpenUIView view, String source) {
        var frames = new ArrayList<List<String>>();
        for (int i = 0; i < source.length(); i++) {
            frame(view, source.substring(i, i + 1));
            frames.add(texts(view));
        }
        view.finish();
        settle(view);
        frames.add(texts(view));
        return frames;
    }

    private static List<List<String>> stream(String source) throws Exception {
        return fx(() -> stream(view(), source));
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

    private static Node find(Node node, Predicate<Node> test) {
        if (test.test(node)) return node;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                var found = find(child, test);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean shows(List<String> frame, String text) {
        return frame.stream().anyMatch(shown -> shown.contains(text));
    }

    /** Every frame from the first that shows {@code text} on shows it too. */
    private static void staysOnceShown(List<List<String>> frames, String text) {
        int first = -1;
        for (int i = 0; i < frames.size() && first < 0; i++) if (shows(frames.get(i), text)) first = i;
        assertTrue(first >= 0, () -> text + " never shown: " + frames);
        for (int i = first; i < frames.size(); i++) {
            int at = i;
            assertTrue(shows(frames.get(i), text), () -> text + " gone at frame " + at + ": " + frames);
        }
    }

    // 1. A slot without a comma after it ends where the next operand starts. A held value used to
    // take the next items with it, so the stack, the size and the object's other key went blank.
    @Test void aHeldValueWithoutACommaAfterItKeepsTheItemsAfterIt() throws Exception {
        String data = "\ntotal = @Sum(prices)\nprices = [1, 2";
        var stack = stream("root = Stack([TextContent(\"Keep\") total + 1])" + data);
        staysOnceShown(stack, "Keep");
        // The partial sums 1 and 3 never show, and the finished stream shows the total.
        for (var frame : stack.subList(0, stack.size() - 1)) assertFalse(frame.contains("2") || frame.contains("4"), frame::toString);
        assertTrue(stack.get(stack.size() - 1).contains("4"), stack::toString);

        var object = stream("root = TextContent(d.b)\nd = {a: total + 1 b: \"KEEP\"}" + data);
        staysOnceShown(object, "KEEP");

        fx(() -> {
            var view = view();
            var frames = stream(view, "root = TextContent(\"Total \" + total \"large-heavy\")" + data);
            staysOnceShown(frames, "Total");
            assertEquals(List.of("Total 3"), frames.get(frames.size() - 1));
            assertNotNull(find(view, n -> n.getStyleClass().contains("openui-text-large-heavy")));
        });
        // The size stays while the total waits.
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        String source = "root = TextContent(\"Total \" + total \"large-heavy\")" + data;
        for (int i = 0; i < source.length(); i++) program.push(source.substring(i, i + 1));
        var root = Fixtures.dict(new Canonical(program.result()).root);
        assertEquals("Total ", Fixtures.dict(root.get("props")).get("text"));
        assertEquals("large-heavy", Fixtures.dict(root.get("props")).get("size"));
    }

    // 2. An object's next entry starts after a finished value without a comma, so its value streams
    // before the '}'.
    @Test void anObjectEntryWithoutACommaStreams() throws Exception {
        var frames = stream("root = Stack([TextContent(d.a), TextContent(d.b)])\nd = {a: \"first\" b: \"sec");
        var streaming = frames.get(frames.size() - 2);
        assertEquals(List.of("first", "sec"), streaming);
        assertTrue(frames.stream().anyMatch(f -> f.equals(List.of("first", "s"))), frames::toString);
        staysOnceShown(frames, "first");

        var scanner = new TailScanner();
        String text = "x = {a: \"first\" b: \"sec";
        scanner.append(text);
        assertEquals(text.length(), scanner.end());
        scanner = new TailScanner();
        scanner.append("x = {a: \"first\" b");
        assertEquals("x = {a: \"first\" ".length(), scanner.end());
    }

    // 3. A single-quoted name still being written is provisional, as a double-quoted one is: the
    // draft typed into it moves to the finished name, and a type that may become 'password' masks.
    @Test void aSingleQuotedNameOrTypeStillStreamingIsProvisional() throws Exception {
        for (String q : List.of("'", "\"")) {
            fx(() -> {
                var view = view();
                String head = "root = Form(QfQ, Buttons([]), [Input(Qpass".replace("Q", q);
                for (int i = 0; i < head.length(); i++) frame(view, head.substring(i, i + 1));
                var field = (TextField) find(view, n -> n instanceof TextField);
                assertNotNull(field, q);
                field.setText("Maya");
                view.flush();
                frame(view, "enger" + q + ")])");
                view.finish();
                settle(view);
                var done = (TextField) find(view, n -> n instanceof TextField);
                assertEquals("Maya", done.getText(), q);
                assertEquals("{f={passenger={value=Maya}}}", view.getState().toString(), q);
            });
            fx(() -> {
                var view = view();
                String head = "root = Form(QfQ, Buttons([]), [Input(QpwQ, QPassQ, Qpa".replace("Q", q);
                for (int i = 0; i < head.length(); i++) frame(view, head.substring(i, i + 1));
                assertInstanceOf(PasswordField.class, find(view, n -> n instanceof TextField), q);
            });
        }
    }

    // 4. Only a marker at the very end of the streamed text reads as the number before it. A key
    // or member named 1e, and 1e-x, read as the parser reads them.
    @Test void aDanglingExponentIsRewrittenOnlyAtTheEndOfTheStream() throws Exception {
        var library = Catalog.forRenderer(StandardLibrary.load());
        for (String source : List.of(
                "d = {\"1e\": \"hello\", \"1\": \"WRONG\"}\nroot = TextContent(\"m=\" + d.1e)",
                "d = {1e: \"hello\", 1: \"WRONG\"}\nroot = TextContent(\"m=\" + d.1e)",
                "a = 5\nroot = TextContent(\"m=\" + (1e-a))")) {
            var frames = stream(source);
            for (var frame : frames) {
                assertFalse(frame.contains("m=WRONG") || frame.contains("m=-4"), () -> source + " " + frames);
            }
            var parsed = Fixtures.dict(new Canonical(library.parse(source)).root);
            String expected = (String) Fixtures.dict(parsed.get("props")).get("text");
            assertEquals(expected.equals("m=") ? List.of("m=") : List.of(expected), frames.get(frames.size() - 1), source);
        }
        assertEquals(List.of("m=hello"), last(stream("d = {1e: \"hello\", 1: \"WRONG\"}\nroot = TextContent(\"m=\" + d.1e)")));
    }

    // 5. §3.1: a component value read by member access or index gives null, also when it reaches the
    // access only at run time.
    @Test void aComponentValueReadAtRunTimeGivesNull() throws Exception {
        for (String source : List.of(
                "root = TextContent(\"v=\" + @First([Card([])]).type)",
                "items = [TextContent(\"secret\")]\nroot = TextContent(\"v=\" + items[0].props.text)",
                "$f = true\nc = $f ? Card([]) : \"x\"\nroot = TextContent(\"v=\" + c.type)")) {
            var frames = stream(source);
            for (var frame : frames) {
                assertFalse(frame.toString().contains("element") || frame.toString().contains("secret"),
                        () -> source + " " + frames);
            }
            assertEquals(List.of("v="), frames.get(frames.size() - 1), source);
        }
        // A value that is not a component reads as before, and a component read whole still renders.
        assertEquals(List.of("v=x"), last(stream("$f = false\nc = $f ? Card([]) : {type: \"x\"}\nroot = TextContent(\"v=\" + c.type)")));
        assertEquals(List.of("hi"), last(stream("items = [TextContent(\"hi\")]\nroot = Stack([items[0]])")));
    }

    private static List<String> last(List<List<String>> frames) { return frames.get(frames.size() - 1); }

    // 6. A required text prop held while its data streams is an empty string, not null, so the
    // component stays on screen instead of being left out.
    @Test void aHeldRequiredTextPropKeepsTheComponent() throws Exception {
        String source = "root = Stack([open])\n"
                + "open = Tag(@Count(@Filter(tickets.rows, \"status\", \"==\", \"open\")) + \" open\")\n"
                + "tickets = {rows: [{status: \"open\"}, {status: \"x\"}]}";
        fx(() -> {
            var view = view();
            boolean seen = false;
            for (int i = 0; i < source.length(); i++) {
                frame(view, source.substring(i, i + 1));
                boolean tag = find(view, n -> n.getStyleClass().contains("openui-tag")) != null;
                if (seen) assertTrue(tag, "the tag left at " + source.substring(0, i + 1));
                seen |= tag;
                // A count of the rows streamed so far never shows.
                assertFalse(texts(view).contains("0 open") || texts(view).contains("1 open"), () -> texts(view).toString());
            }
            assertTrue(seen);
            view.finish();
            settle(view);
            assertTrue(texts(view).contains("1 open"), texts(view)::toString);
        });
        // The text before the reference is the settled part, and shows.
        var frames = stream("root = Stack([t])\nt = Tag(\"Open: \" + @Count(rows))\nrows = [1, 2");
        assertTrue(shows(frames.get(frames.size() - 2), "Open:"), frames::toString);
    }

    // 7. A built-in called without '@' still loses its arguments (§1.5), and the host is told why.
    @Test void aBuiltInCalledWithoutAtIsReported() throws Exception {
        fx(() -> {
            var view = view();
            var frames = stream(view, "root = TextContent(\"r=\" + Count([1,2]))");
            assertEquals(List.of("r="), frames.get(frames.size() - 1));
            var errors = view.getErrors().stream().filter(e -> e.getCode() == OpenUIErrorCode.UnknownFunction).toList();
            assertEquals(1, errors.size(), view.getErrors()::toString);
            assertEquals("Count(...) is a function: write @Count(...)", errors.get(0).getMessage());
            assertEquals("root", errors.get(0).getStatementId());
            assertEquals("Count", errors.get(0).getComponent());
            assertTrue(view.correctionMessage().contains("[parser] \"root\": Count(...) is a function: write @Count(...)"),
                    view.correctionMessage());

            var action = view();
            stream(action, "root = Buttons([Button(\"Go\", ToAssistant(\"hi\"))])");
            assertTrue(action.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.UnknownFunction
                    && e.getMessage().equals("ToAssistant(...) is an action: write @ToAssistant(...)")), action.getErrors()::toString);
        });
    }
}
