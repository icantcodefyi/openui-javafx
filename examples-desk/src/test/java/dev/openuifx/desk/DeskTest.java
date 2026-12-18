package dev.openuifx.desk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Runs the desk headless with Monocle. No test opens a window or touches the network. */
class DeskTest {
    private static final String REVIEW = "Review pending claims";
    private final Ledger ledger = Ledger.sample();
    private Stage stage;
    private DeskView desk;

    @BeforeAll
    static void startJavaFx() throws InterruptedException {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        }
        assertTrue(started.await(60, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws Exception {
        fx(() -> { if (stage != null) stage.close(); return null; });
    }

    @Test
    void scriptedAnswerStreamsInPlace() throws Exception {
        show(new ScriptedAssistant());
        var cards = new ArrayList<Node>();
        var streamed = new ArrayList<Boolean>();
        fx(() -> {
            desk.answer().streamingProperty().addListener((obs, was, now) -> streamed.add(now));
            desk.ask(REVIEW);
            return null;
        });
        // The first card appears long before the answer ends, and stays the same node.
        waitFor(() -> card() != null);
        cards.add(fx(this::card));
        waitFor(() -> !desk.answer().isStreaming() && chips().size() == 5);
        fx(() -> {
            assertSame(cards.get(0), card());
            assertEquals(List.of(true, false), streamed);
            assertTrue(desk.answer().getErrors().isEmpty(), () -> desk.answer().getErrors().toString());
            assertTrue(texts(desk.answer()).contains("5 pending · $1,235.35"), () -> texts(desk.answer()).toString());
            assertEquals("Harbor Cafe · Pending", chips().get(0).getText());
            return null;
        });
    }

    @Test
    void approveInTheAnswerChangesTheLedger() throws Exception {
        show(DeskTest::replayAtOnce);
        fx(() -> { desk.ask(REVIEW); return null; });
        waitFor(() -> chips().size() == 5);

        fx(() -> { button("Approve").fire(); return null; });
        waitFor(() -> chips().size() == 2);
        fx(() -> {
            assertEquals(List.of("E-1034", "E-1037"), ledger.pending().stream().map(Expense::id).toList());
            assertEquals("Approved", ledger.find("E-1032").orElseThrow().statusProperty().get());
            assertTrue(texts(desk.answer()).contains("2 pending · $1,062.00"));
            return null;
        });

        // The other way: approving in the host's table shows in the answer at once through the
        // chip, then the pending query fetches again because $revision changed.
        fx(() -> {
            desk.table().getSelectionModel().select(ledger.find("E-1037").orElseThrow());
            ((Button) desk.lookup(".desk-ledger .button")).fire();
            assertEquals("Fieldwork Conf · Approved", chips().get(1).getText());
            return null;
        });
        waitFor(() -> chips().size() == 1);
        fx(() -> {
            assertTrue(texts(desk.answer()).contains("1 pending · $412.00"));
            // A chip click selects the claim in the table.
            desk.table().getSelectionModel().clearSelection();
            chips().get(0).fire();
            assertEquals("E-1034", desk.table().getSelectionModel().getSelectedItem().id());
            return null;
        });
    }

    @Test
    void typingIntoTheFormWhileStreamingKeepsTheText() throws Exception {
        var held = new HeldAssistant();
        show(held);
        String typed = "Was this the client visit?";
        var chunks = ScriptedAssistant.chunks(ScriptedAssistant.reply(REVIEW));
        int[] next = {0};
        TextField question = fx(() -> {
            desk.table().getSelectionModel().select(ledger.find("E-1034").orElseThrow());
            desk.ask(REVIEW);
            // Stream until the question field shows up and its $question binding is complete.
            while (questionField() == null || questionField().isDisabled()) {
                held.onChunk.accept(chunks.get(next[0]++));
                desk.answer().flush();
            }
            // The field came from a flush in this same runnable, so no pulse has given it a skin,
            // and a key typed into a control without one is lost. Do not wait for the next pulse.
            desk.applyCss();
            assertNotNull(questionField().getSkin());
            stage.requestFocus();
            questionField().requestFocus();
            return questionField();
        });
        fx(() -> {
            assertSame(question, question.getScene().getFocusOwner());
            // Type one character per chunk while the rest of the answer arrives.
            for (int i = 0; i < typed.length() || next[0] < chunks.size(); i++) {
                if (i < typed.length()) {
                    String c = typed.substring(i, i + 1);
                    question.fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, c, "", KeyCode.UNDEFINED, false, false, false, false));
                }
                if (next[0] < chunks.size()) held.onChunk.accept(chunks.get(next[0]++));
                desk.answer().flush();
                assertSame(question, questionField());
                assertSame(question, question.getScene().getFocusOwner());
                assertEquals(typed.substring(0, Math.min(i + 1, typed.length())), question.getText());
            }
            assertTrue(desk.answer().isStreaming());
            held.onDone.run();
            desk.answer().flush();
            return null;
        });
        waitFor(() -> chips().size() == 5);
        fx(() -> {
            assertSame(question, questionField());
            assertEquals(typed, question.getText());
            assertEquals(typed, desk.answer().getState().get("$question"));
            // The host's selection arrived as $claim, so the form can be sent straight away.
            assertEquals("E-1034", desk.answer().getState().get("$claim"));
            button("Send question").fire();
            return null;
        });
        waitFor(() -> chips().size() == 4);
        fx(() -> {
            Expense asked = ledger.find("E-1034").orElseThrow();
            assertEquals("Asked", asked.statusProperty().get());
            assertEquals(typed, asked.noteProperty().get());
            assertEquals("", questionField().getText());
            assertNull(desk.answer().getErrors().stream().findFirst().orElse(null));
            return null;
        });
    }

    @Test
    void offlineRepliesParseWithoutErrors() throws Exception {
        show(DeskTest::replayAtOnce);
        for (String request : List.of(REVIEW, "Spend by category", "Something else")) {
            fx(() -> { desk.ask(request); return null; });
            waitFor(() -> !desk.answer().isStreaming() && desk.answer().hasContent());
            fx(() -> {
                desk.answer().flush();
                assertTrue(desk.answer().getErrors().isEmpty(), () -> request + ": " + desk.answer().getErrors());
                assertTrue(desk.answer().getUnresolvedReferences().isEmpty(),
                        () -> request + ": " + desk.answer().getUnresolvedReferences());
                return null;
            });
        }
        // A follow-up button in the answer asks the next question.
        fx(() -> { button("Spend by category").fire(); return null; });
        waitFor(() -> texts(desk.answer()).contains("$1,542.95 across 6 categories"));
    }

    /** Hands the stream to the test, which pushes chunks itself. */
    private static final class HeldAssistant implements Assistant {
        Consumer<String> onChunk;
        Runnable onDone;

        @Override
        public void ask(String request, Consumer<String> onChunk, Runnable onDone, Consumer<String> onError) {
            this.onChunk = onChunk;
            this.onDone = onDone;
        }
    }

    private static void replayAtOnce(String request, Consumer<String> onChunk, Runnable onDone, Consumer<String> onError) {
        ScriptedAssistant.chunks(ScriptedAssistant.reply(request)).forEach(onChunk);
        onDone.run();
    }

    private void show(Assistant assistant) throws Exception {
        fx(() -> {
            desk = new DeskView(ledger, assistant);
            stage = new Stage();
            stage.setScene(new Scene(desk, 1200, 860));
            stage.show();
            return null;
        });
    }

    private Node card() { return desk.answer().lookup(".openui-card"); }

    private List<Hyperlink> chips() {
        return desk.answer().lookupAll(".desk-expense-chip").stream().map(Hyperlink.class::cast).toList();
    }

    private TextField questionField() {
        return desk.answer().lookupAll(".text-field").stream()
                .filter(node -> node instanceof TextField field && "What was this for?".equals(field.getPromptText()))
                .map(TextField.class::cast).findFirst().orElse(null);
    }

    private Button button(String text) {
        return desk.answer().lookupAll(".button").stream()
                .filter(node -> node instanceof Button button && text.equals(button.getText()))
                .map(Button.class::cast).findFirst().orElseThrow(() -> new AssertionError("No button " + text));
    }

    private static List<String> texts(Node root) {
        var out = new ArrayList<String>();
        collect(root, out);
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (node instanceof javafx.scene.control.Labeled labeled) out.add(labeled.getText());
        if (node instanceof javafx.scene.text.Text text) out.add(text.getText());
        if (node instanceof javafx.scene.Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, out);
    }

    /** Query results arrive on a later pulse, so poll the FX thread until the condition holds. */
    private static void waitFor(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!fx(condition)) {
            if (System.nanoTime() > deadline) throw new AssertionError("Timed out");
            Thread.sleep(20);
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
