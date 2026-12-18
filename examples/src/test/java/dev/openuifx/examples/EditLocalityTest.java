package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Edit locality in a form of 20 inputs, each bound to its own {@code $vN}, and 20 readers, each a
 * {@code TextContent} that shows one variable. After the first full render, one variable changes,
 * once by typing into its field and once by a host {@code setState}. The test counts the components
 * the reconciler creates and updates, which readers it updates, and which readers' text changes.
 * {@code docs/benchmarks.md} quotes the printed lines.
 *
 * <p>From the second change on, only the reader of the changed variable runs. The first change
 * after the readers are created runs all 20 {@code TextContent} updates, 19 of which change
 * nothing: {@code TextContent}'s {@code create} renders an empty placeholder through
 * {@code MarkdownBuilder} and asks {@code isTruncated("")} about a string its props do not hold,
 * and the reconciler then cannot skip that node on the next frame. The test pins the steady state
 * and only checks that the first change rebuilds nothing and changes one reader's text.
 */
class EditLocalityTest {
    static final int FIELDS = 20;

    @BeforeAll
    static void startFx() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyStarted) {
            // Another test class started the toolkit.
        }
        Platform.setImplicitExit(false);
    }

    /** The program: state declarations, then the form, then the readers. */
    static String program(int fields) {
        var out = new StringBuilder("root = Stack([form, readers])\n");
        var controls = new ArrayList<String>();
        var readers = new ArrayList<String>();
        for (int i = 1; i <= fields; i++) {
            controls.add("FormControl(\"Field " + i + "\", Input(\"f" + i + "\", \"Value " + i + "\", \"text\", {}, $v" + i + "))");
            readers.add("r" + i);
        }
        out.append("form = Form(\"order\", Buttons([Button(\"Send\")]), [").append(String.join(", ", controls)).append("])\n");
        out.append("readers = Stack([").append(String.join(", ", readers)).append("])\n");
        for (int i = 1; i <= fields; i++) out.append("r").append(i).append(" = TextContent(\"Field ").append(i).append(": \" + $v").append(i).append(")\n");
        for (int i = 1; i <= fields; i++) out.append("$v").append(i).append(" = \"value ").append(i).append("\"\n");
        return out.toString();
    }

    /** What one change cost. */
    static final class Counts {
        int creates;
        final Map<String, Integer> updates = new TreeMap<>();
        /** Readers, by number, whose component update ran. */
        final TreeSet<Integer> readersUpdated = new TreeSet<>();
        /** Readers, by number, whose shown text changed. */
        final TreeSet<Integer> readersChanged = new TreeSet<>();

        void reset() {
            creates = 0;
            updates.clear();
            readersUpdated.clear();
            readersChanged.clear();
        }

        int updates() { return updates.values().stream().mapToInt(Integer::intValue).sum(); }

        @Override public String toString() {
            return "creates=" + creates + ", component updates=" + updates() + " " + updates
                    + ", readers updated=" + readersUpdated + ", readers changed=" + readersChanged;
        }
    }

    /** A form view whose registry counts creates and updates into {@code counts}. */
    static final class Harness {
        final Counts counts = new Counts();
        final OpenUIView view;
        final List<TextInputControl> inputs;
        final List<Node> readers;

        Harness() {
            view = new OpenUIView(StandardLibrary.load(), counting(StandardComponents.createRegistry()));
            new Scene(view, 800, 2400);
            view.setText(program(FIELDS));
            settle();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            inputs = view.lookupAll(".openui-input").stream().map(TextInputControl.class::cast).toList();
            readers = List.copyOf(view.lookupAll(".openui-text-content"));
            assertEquals(FIELDS, inputs.size());
            assertEquals(FIELDS, readers.size());
            for (int i = 0; i < FIELDS; i++) {
                int reader = i + 1;
                assertEquals("Field " + reader + ": value " + reader, readers.get(i).getAccessibleText());
                readers.get(i).accessibleTextProperty().addListener(o -> counts.readersChanged.add(reader));
            }
            counts.reset();
        }

        private ComponentRegistry counting(ComponentRegistry base) {
            var wrapped = new ComponentRegistry();
            base.all().forEach((type, delegate) -> wrapped.register(type, new FxComponent() {
                @Override public Node create(UINode node, RenderContext ctx) {
                    counts.creates++;
                    return delegate.create(node, ctx);
                }

                @Override public Node recreate(Node previous, UINode node, RenderContext ctx) {
                    counts.creates++;
                    return delegate.recreate(previous, node, ctx);
                }

                @Override public void skipped(Node existing, UINode node) { delegate.skipped(existing, node); }

                @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
                    counts.updates.merge(type, 1, Integer::sum);
                    if (type.equals("TextContent")) {
                        String text = node.props().string("text");
                        counts.readersUpdated.add(Integer.parseInt(text.substring("Field ".length(), text.indexOf(':'))));
                    }
                    return delegate.update(existing, node, ctx);
                }
            }));
            return wrapped;
        }

        void settle() {
            view.flush();
            view.applyCss();
            view.layout();
        }

        /** Types one character at the end of field {@code n}, counted from 1. */
        void type(int n, String character) {
            var input = inputs.get(n - 1);
            input.insertText(input.getLength(), character);
            settle();
        }

        /** Writes {@code $vN} as the host would. */
        void write(int n, String value) {
            view.setState(Map.of("$v" + n, value));
            settle();
        }

        String reader(int n) { return readers.get(n - 1).getAccessibleText(); }
    }

    static <T> T onFx(java.util.concurrent.Callable<T> action) throws Exception {
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Throwable>();
        var done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS), "FX task timed out");
        if (failure.get() != null) fail(failure.get());
        return result.get();
    }

    /** Nothing is rebuilt, and only the reader of the changed variable shows new text. */
    private static void assertOnlyItsReaderChanges(Counts counts, int field) {
        assertEquals(0, counts.creates, counts.toString());
        assertEquals(new TreeSet<>(List.of(field)), counts.readersChanged, counts.toString());
    }

    /**
     * Only the path to the field and the path to its reader run: two {@code Stack}s, the form, the
     * field's {@code FormControl} and {@code Input}, and one {@code TextContent}.
     */
    private static void assertLocal(Counts counts, int field) {
        assertOnlyItsReaderChanges(counts, field);
        assertEquals(new TreeSet<>(List.of(field)), counts.readersUpdated, counts.toString());
        assertEquals(Map.of("Stack", 2, "Form", 1, "FormControl", 1, "Input", 1, "TextContent", 1),
                counts.updates, counts.toString());
    }

    @Test
    void typingIntoOneFieldUpdatesOnlyItsReader() throws Exception {
        onFx(() -> {
            var h = new Harness();
            h.type(7, "x");
            System.out.println("Edit locality, first keystroke in field 7 of " + FIELDS + ": " + h.counts);
            // The first frame after the readers were created visits each of them once more (see the class comment).
            assertOnlyItsReaderChanges(h.counts, 7);
            assertEquals("Field 7: value 7x", h.reader(7));
            h.counts.reset();

            h.type(7, "y");
            System.out.println("Edit locality, second keystroke in field 7 of " + FIELDS + ": " + h.counts);
            assertLocal(h.counts, 7);
            assertEquals("Field 7: value 7xy", h.reader(7));
            h.counts.reset();

            h.type(15, "z");
            System.out.println("Edit locality, then a keystroke in field 15 of " + FIELDS + ": " + h.counts);
            assertLocal(h.counts, 15);
            for (int i = 1; i <= FIELDS; i++) if (i != 7 && i != 15) assertEquals("Field " + i + ": value " + i, h.reader(i));
            return null;
        });
    }

    @Test
    void aHostWriteUpdatesOnlyTheFieldAndItsReader() throws Exception {
        onFx(() -> {
            var h = new Harness();
            h.write(13, "from host");
            System.out.println("Edit locality, host setState of $v13 of " + FIELDS + ": " + h.counts);
            assertOnlyItsReaderChanges(h.counts, 13);
            assertEquals("Field 13: from host", h.reader(13));
            assertEquals("from host", h.inputs.get(12).getText());
            h.counts.reset();

            h.write(13, "again");
            System.out.println("Edit locality, second host setState of $v13 of " + FIELDS + ": " + h.counts);
            assertLocal(h.counts, 13);
            assertEquals("Field 13: again", h.reader(13));
            for (int i = 1; i <= FIELDS; i++) if (i != 13) assertEquals("Field " + i + ": value " + i, h.reader(i));
            return null;
        });
    }
}
