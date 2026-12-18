package dev.openuifx.swing;

import static dev.openuifx.swing.TicketsApp.onEdt;
import static dev.openuifx.swing.TicketsApp.onFx;
import static dev.openuifx.swing.TicketsApp.shows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openuifx.swing.TicketAnswer.Ticket;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Runs the Swing side on the real EDT with java.awt.headless=true and the answer on Monocle.
 * A JFrame cannot exist without a display and a JFXPanel cannot take a scene, so the answer
 * sits in a JavaFX stage instead; everything else is the wiring the window uses.
 */
class TicketAnswerTest {
    private DefaultListModel<Ticket> tickets;
    private JList<Ticket> list;
    private JButton ask;
    private TicketAnswer answer;
    private Stage stage;

    @BeforeAll
    static void startJavaFx() throws InterruptedException {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void open() throws Exception {
        tickets = onEdt(TicketAnswer::sample);
        list = onEdt(() -> new JList<>(tickets));
        ask = onEdt(() -> new JButton("Ask"));
        answer = onFx(() -> {
            var created = new TicketAnswer(tickets);
            stage = new Stage();
            stage.setScene(new Scene(created.view(), 520, 480));
            stage.show();
            return created;
        });
        onEdt(() -> { TicketsApp.wire(list, ask, answer); return null; });
    }

    @AfterEach
    void close() throws Exception {
        onFx(() -> { stage.close(); return null; });
    }

    @Test
    void answerStreamsInChunksAndListsTheSwingTickets() throws Exception {
        var streaming = new CopyOnWriteArrayList<Boolean>();
        onFx(() -> { answer.view().streamingProperty().addListener((obs, was, now) -> streaming.add(now)); return null; });
        onEdt(() -> { ask.doClick(); return ask.isEnabled(); });
        assertFalse(onEdt(ask::isEnabled), "One answer at a time");

        // The card shows up while the text is still arriving, and stays the same node.
        waitFor(() -> onFx(() -> card() != null && answer.view().isStreaming()));
        Node card = onFx(this::card);
        waitFor(() -> onFx(() -> !answer.view().isStreaming() && shows(answer.view(), "3 waiting for a reply")));
        waitFor(() -> onEdt(ask::isEnabled));
        onFx(() -> {
            assertSame(card, card());
            assertEquals(List.of(true, false), streaming);
            assertTrue(answer.view().getErrors().isEmpty(), () -> answer.view().getErrors().toString());
            for (String id : List.of("T-101", "T-102", "T-103")) assertTrue(shows(answer.view(), id), id);
            assertTrue(shows(answer.view(), "Selected in the list: none"));
            return null;
        });
    }

    @Test
    void selectionGoesInAndClosingComesBackOnTheEdt() throws Exception {
        var changedOnEdt = new CopyOnWriteArrayList<Boolean>();
        onEdt(() -> {
            tickets.addListDataListener(new ListDataListener() {
                @Override public void intervalAdded(ListDataEvent e) { changedOnEdt.add(SwingUtilities.isEventDispatchThread()); }
                @Override public void intervalRemoved(ListDataEvent e) { changedOnEdt.add(SwingUtilities.isEventDispatchThread()); }
                @Override public void contentsChanged(ListDataEvent e) { changedOnEdt.add(SwingUtilities.isEventDispatchThread()); }
            });
            // Selected before the answer exists: the new message starts with it.
            list.setSelectedIndex(1);
            ask.doClick();
            return null;
        });
        waitFor(() -> onFx(() -> shows(answer.view(), "3 waiting for a reply") && !answer.view().isStreaming()
                && shows(answer.view(), "Selected in the list: T-102")));

        // Selected after it rendered: setState updates the answer in place.
        onEdt(() -> { list.setSelectedIndex(2); return null; });
        waitFor(() -> onFx(() -> shows(answer.view(), "Selected in the list: T-103")));

        onFx(() -> { closeButton().fire(); return null; });
        waitFor(() -> onFx(() -> shows(answer.view(), "2 waiting for a reply")));
        onFx(() -> {
            assertFalse(shows(answer.view(), "T-103"), "The query fetched the Swing list again");
            assertTrue(answer.view().getErrors().isEmpty(), () -> answer.view().getErrors().toString());
            return null;
        });
        onEdt(() -> {
            assertFalse(tickets.get(2).open());
            assertEquals("T-103  Export to CSV drops the last row  (closed)", list.getModel().getElementAt(2).toString());
            assertEquals(List.of(true), changedOnEdt);
            return null;
        });
    }

    @Test
    void askingAgainKeepsTheSelectionAndReadsTheListAfresh() throws Exception {
        onEdt(() -> { list.setSelectedIndex(0); ask.doClick(); return null; });
        waitFor(() -> onFx(() -> shows(answer.view(), "3 waiting for a reply") && !answer.view().isStreaming()));
        onFx(() -> { closeButton().fire(); return null; });
        waitFor(() -> onFx(() -> shows(answer.view(), "2 waiting for a reply")));
        waitFor(() -> onEdt(ask::isEnabled));

        onEdt(() -> { ask.doClick(); return null; });
        waitFor(() -> onFx(() -> answer.view().isStreaming()));
        waitFor(() -> onFx(() -> !answer.view().isStreaming() && shows(answer.view(), "2 waiting for a reply")));
        onFx(() -> {
            assertTrue(shows(answer.view(), "Selected in the list: T-101"));
            assertFalse(shows(answer.view(), "T-101"), "Closed tickets stay out of the new answer");
            return null;
        });
    }

    private Node card() { return answer.view().lookup(".openui-card"); }

    private Button closeButton() {
        return answer.view().lookupAll(".button").stream().map(Button.class::cast)
                .filter(b -> b.getText().equals("Close the selected ticket")).findFirst().orElseThrow();
    }

    private static void waitFor(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.call()) {
            if (System.nanoTime() > deadline) throw new AssertionError("Timed out");
            Thread.sleep(20);
        }
    }
}
