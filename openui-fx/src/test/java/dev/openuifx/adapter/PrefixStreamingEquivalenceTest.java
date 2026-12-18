package dev.openuifx.adapter;

import com.openui.lang.Library;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static dev.openuifx.adapter.Fixtures.*;
import static dev.openuifx.adapter.FxHarness.fx;
import static dev.openuifx.adapter.StreamingTortureTest.*;
import static org.junit.jupiter.api.Assertions.*;

class PrefixStreamingEquivalenceTest {
    private int compared, equal, pendingRedefinition, deferredNotice, held;

    @Test void everyPrefix() throws Exception {
        // Level 1 also has one validation-only case, with no program to stream.
        var programs = folders().filter(dir -> !Files.exists(dir.resolve("validation.json"))).toList();
        assertEquals(58, programs.size());
        for (Path dir : programs) {
            String source = source(dir);
            fx(() -> {
                var view = compare(dir.getFileName().toString(), source, LIBRARY);
                if (Files.exists(dir.resolve("patch.oui"))) {
                    view.applyPatch(text(dir, "patch.oui"));
                    view.flush();
                }
                checkFixture(dir, view);
            });
        }
        var demos = demoFiles();
        for (Path demo : demos) {
            String source = Files.readString(demo);
            fx(() -> compare(demo.getFileName().toString(), source, StandardLibrary.load()));
        }
        var strings = ProductionPrefixTest.strings();
        for (var test : strings) fx(() -> compare(test.name(), test.source(), test.library()));
        writeReport(programs.size(), demos.size(), strings.size());
    }

    private OpenUIView compare(String name, String source, Library library) {
        var registry = new ComponentRegistry();
        for (String type : library.getComponentNames()) registry.register(type, new GenericRenderer());
        // Both views show the notice for an unknown call, so its place is compared too.
        var stream = new OpenUIView(library, registry);
        stream.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        Map<String, Node> previous = Map.of();
        OpenUIView batch = null;
        String[] shown = shownTexts(source, library);
        for (int k = 1; k <= source.length(); k++) {
            String where = name + " at prefix " + k;
            // The stream shows the prefix without a tail it holds back (TailScanner), and holds
            // slots that compute with a statement still arriving (HeldValues).
            String prefix = shown[k];
            if (!prefix.equals(source.substring(0, k))) held++;
            stream.push(source.substring(k - 1, k));
            stream.flush();
            assertTrue(stream.isStreaming(), where);
            var current = mounted(stream);
            for (var entry : current.entrySet()) {
                var old = previous.get(entry.getKey());
                if (old != null && type(old).equals(type(entry.getValue())))
                    assertSame(old, entry.getValue(), where + " key " + entry.getKey());
            }
            previous = current;

            batch = oneShot(library, registry, prefix);
            Tree actual = Tree.capture(stream);
            Tree expected = Tree.capture(batch);
            compared++;
            if (name.equals("004-duplicate-later-wins") && k >= source.lastIndexOf("Text(") + "Text(".length()
                    && k <= source.lastIndexOf(')')) {
                // §4 rule 7: from the second Text( up to (but excluding) its closing
                // parenthesis, the stream keeps "first"; batch promotes the partial call.
                String prior = source.substring(0, source.lastIndexOf("t = "));
                String replacement = prefix.replace("t = Text(\"first\")", "");
                assertEquals(Tree.capture(oneShot(library, registry, prior)), actual, where);
                assertEquals(Tree.capture(oneShot(library, registry, replacement)), expected, where);
                assertNotEquals(expected, actual, where);
                pendingRedefinition++;
            } else if ((name.equals("001-unknown-component-dropped") || name.equals("012-validate-array-elements"))
                    && prefix.contains("Chart(") && !expected.equals(actual)) {
                // Session defers diagnostics until finish. Only the extra Chart notice may differ.
                assertEquals(1, stream.getChildren().size(), where);
                assertEquals(2, batch.getChildren().size(), where);
                var notice = assertInstanceOf(Label.class, batch.getChildren().get(1), where);
                assertEquals("Unsupported component · Chart", notice.getText(), where);
                assertEquals(expected.children().get(0), actual.children().get(0), where);
                deferredNotice++;
            } else {
                assertEquals(expected, actual, where);
                equal++;
            }
        }
        stream.finish();
        stream.flush();
        assertFalse(stream.isStreaming(), name);
        assertNotNull(batch, name);
        // A held tail is shown once the stream ends, so the finished view equals the whole source.
        batch = oneShot(library, registry, source);
        assertEquals(Snapshot.capture(batch), Snapshot.capture(stream), name + " after finish");
        return stream;
    }

    private static OpenUIView oneShot(Library library, ComponentRegistry registry, String source) {
        var view = new OpenUIView(library, registry);
        view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        view.setText(source);
        view.flush();
        return view;
    }

    private static String type(Node node) { return (String) node.getProperties().get("test.type"); }

    private static Map<String, Node> mounted(OpenUIView view) {
        var nodes = new LinkedHashMap<String, Node>();
        collect(view, nodes);
        return nodes;
    }

    private static void collect(VBox parent, Map<String, Node> nodes) {
        for (Node child : parent.getChildren()) {
            if (child instanceof Label && parent instanceof OpenUIView view && !view.isStreaming()) continue;
            // A notice for an unknown component, in the place the call was written.
            if (child instanceof Label label && label.getStyleClass().contains("openui-placeholder")) continue;
            String key = (String) child.getProperties().get("test.key");
            assertNotNull(key);
            assertNotNull(type(child));
            assertNull(nodes.put(key, child), "duplicate key " + key);
            collect(assertInstanceOf(VBox.class, child), nodes);
        }
    }

    private static void checkFixture(Path dir, OpenUIView view) {
        var expected = dict(json(dir, "expected.json"));
        // Level 1 checks declarations in the finished source. A live store can retain values
        // after a patch removes a declaration (editing/003-state-delete).
        var canonical = new Canonical(LIBRARY.parse(view.getText()));
        ProgramConformanceTest.check(expected, view.getText(), canonical);
        var nodes = mounted(view);
        Object root = nodes.isEmpty() ? null : rendered(nodes.values().iterator().next(), nodes, canonical);
        assertEquals(expected.get("root"), root, dir.toString());
    }

    // Rebuild the fixture wire format from the mounted JavaFX nodes and their actual props.
    private static Object rendered(Object value, Map<String, Node> nodes, Canonical canonical) {
        if (value instanceof Node node)
            return Map.of("type", type(node), "props", rendered(node.getProperties().get("test.summary"), nodes, canonical));
        if (value instanceof GenericRenderer.Child child)
            return rendered(Objects.requireNonNull(nodes.get(child.key())), nodes, canonical);
        if (value instanceof Binding binding) return Map.of("$binding", binding.stateName());
        if (value instanceof GenericRenderer.Action action) return canonical.summarize(action.plan().value());
        // The reference drops an unknown component; the view shows a notice in its place.
        if (value instanceof List<?> list) return list.stream()
                .filter(item -> !(item instanceof GenericRenderer.Child child && child.key().contains("[unknown]")))
                .map(item -> rendered(item, nodes, canonical)).toList();
        if (value instanceof Map<?, ?> map) {
            var fields = new LinkedHashMap<String, Object>();
            map.forEach((key, item) -> fields.put((String) key, rendered(item, nodes, canonical)));
            return fields;
        }
        return value;
    }

    private void writeReport(int programs, int demos, int strings) throws IOException {
        int exceptions = pendingRedefinition + deferredNotice;
        assertEquals(compared, equal + exceptions);
        String json = """
                {
                  "programs": %d, "demos": %d, "strings": %d, "stepUtf16": 1,
                  "compared": %d, "equal": %d, "exceptions": %d, "heldTail": %d,
                  "exceptionCounts": {"rule7PendingRedefinition": %d, "deferredUnknownComponentNotice": %d}
                }
                """.formatted(programs, demos, strings, compared, equal, exceptions, held, pendingRedefinition, deferredNotice);
        Path report = Path.of(System.getProperty("prefixReport", "build/reports/prefix-streaming.json"));
        Files.createDirectories(report.getParent());
        Files.writeString(report, json);
        System.out.println(("Prefix streaming: %d compared, %d equal, %d exceptions (%d rule 7, %d deferred notices),"
                + " %d compared with the shorter prefix shown while a tail was held back")
                .formatted(compared, equal, exceptions, pendingRedefinition, deferredNotice, held));
    }
}
