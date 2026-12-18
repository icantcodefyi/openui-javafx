package dev.openuifx.swing;

import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javax.swing.DefaultListModel;
import javax.swing.SwingUtilities;

/**
 * The glue between a Swing list of tickets and an OpenUI answer about them. It knows nothing
 * about windows, so a test can drive it without a display.
 *
 * <p>Two threads own the state: Swing's event dispatch thread (EDT) owns {@code tickets}, and
 * the JavaFX application thread owns {@code view}. Neither touches the other's objects.
 */
final class TicketAnswer {
    record Ticket(String id, String subject, boolean open) {
        @Override public String toString() { return id + "  " + subject + (open ? "" : "  (closed)"); }
    }

    /** What a model might answer, written in OpenUI Lang. Query and Mutation name our tools. */
    static final String ANSWER = """
            root = Card([header, table, picked, actions])
            header = CardHeader("Open tickets", queue.count + " waiting for a reply")
            table = Table([Col("Ticket", queue.rows.id), Col("Subject", queue.rows.subject)])
            picked = TextContent("Selected in the list: " + $ticket)
            actions = Buttons([
              Button("Close the selected ticket", Action([@Run(close), @Run(queue)]), "primary")
            ])
            $ticket = "none"
            queue = Query("open_tickets", {}, {rows: [], count: 0})
            close = Mutation("close_ticket", {id: $ticket})
            """;

    static DefaultListModel<Ticket> sample() {
        var tickets = new DefaultListModel<Ticket>();
        tickets.addElement(new Ticket("T-101", "Invoice shows the wrong VAT number", true));
        tickets.addElement(new Ticket("T-102", "Cannot log in after password reset", true));
        tickets.addElement(new Ticket("T-103", "Export to CSV drops the last row", true));
        return tickets;
    }

    private final DefaultListModel<Ticket> tickets;
    private final OpenUIView view;
    private volatile String selected = "none";

    /** Call on the JavaFX thread, like any JavaFX constructor. */
    TicketAnswer(DefaultListModel<Ticket> tickets) {
        this.tickets = tickets;
        view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        // The view calls tools on the FX thread. Each one hops to the EDT to use the Swing model.
        view.setToolProvider(ToolProvider.of(Map.of(
                "open_tickets", args -> onSwing(this::openTickets),
                "close_ticket", args -> onSwing(() -> close(OpenUIValues.text(args.get("id")))))));
    }

    OpenUIView view() { return view; }

    /** Swing to answer. {@code setState}, like {@code push}, may be called from any thread. */
    void select(Ticket ticket) {
        selected = ticket == null ? "none" : ticket.id();
        view.setState(Map.of("$ticket", selected));
    }

    /** Streams the answer from a background thread, as a model client would, then runs {@code done} there. */
    void ask(long pauseMillis, Runnable done) {
        // A new message starts from a clean view, then gets the current selection back.
        view.reset();
        view.setState(Map.of("$ticket", selected));
        var model = new Thread(() -> {
            for (int i = 0; i < ANSWER.length(); i += 6) {
                view.push(ANSWER.substring(i, Math.min(ANSWER.length(), i + 6)));
                try {
                    Thread.sleep(pauseMillis);
                } catch (InterruptedException e) {
                    return;
                }
            }
            view.finish();
            done.run();
        }, "recorded-model");
        model.setDaemon(true);
        model.start();
    }

    /** On the EDT: the open tickets as JSON-style data for the answer's Query. */
    private Map<String, Object> openTickets() {
        var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < tickets.size(); i++) {
            Ticket ticket = tickets.get(i);
            if (ticket.open()) rows.add(Map.of("id", ticket.id(), "subject", ticket.subject()));
        }
        return Map.of("rows", rows, "count", rows.size());
    }

    /** On the EDT: answer to Swing. Replacing the element repaints the JList. */
    private Map<String, Object> close(String id) {
        for (int i = 0; i < tickets.size(); i++) {
            Ticket ticket = tickets.get(i);
            if (ticket.id().equals(id) && ticket.open()) {
                tickets.set(i, new Ticket(ticket.id(), ticket.subject(), false));
                return Map.of("closed", id);
            }
        }
        return Map.of("closed", false);
    }

    /** Runs work on the EDT. The view brings the result back to the FX thread by itself. */
    private static CompletableFuture<Object> onSwing(Supplier<Object> work) {
        return CompletableFuture.supplyAsync(work, SwingUtilities::invokeLater);
    }
}
