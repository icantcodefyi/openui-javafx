package dev.openuifx.swing;

import dev.openuifx.swing.TicketAnswer.Ticket;
import java.awt.BorderLayout;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;

/**
 * A plain Swing window with a list of support tickets and an OpenUI answer beside it, hosted
 * in a {@link JFXPanel}. {@code --smoke} runs the same wiring without a display and quits.
 */
public final class TicketsApp {
    public static void main(String[] args) throws Exception {
        if (List.of(args).contains("--smoke")) smoke();
        else SwingUtilities.invokeLater(TicketsApp::openWindow);
    }

    /** On the EDT, like all Swing code. */
    private static void openWindow() {
        var tickets = TicketAnswer.sample();
        var list = new JList<>(tickets);
        var ask = new JButton("Ask the assistant");
        ask.setEnabled(false);
        var host = new JFXPanel();  // creating the first JFXPanel starts JavaFX
        // JavaFX nodes are made on the FX thread, then the Swing listeners are added on the EDT.
        Platform.runLater(() -> {
            var answer = new TicketAnswer(tickets);
            var scroll = new ScrollPane(answer.view());
            scroll.setFitToWidth(true);
            host.setScene(new Scene(scroll));
            SwingUtilities.invokeLater(() -> wire(list, ask, answer));
        });

        var left = new JPanel(new BorderLayout(0, 8));
        left.add(new JScrollPane(list), BorderLayout.CENTER);
        left.add(ask, BorderLayout.SOUTH);
        var frame = new JFrame("Support tickets");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.add(new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, host));
        frame.setSize(980, 520);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    /** On the EDT. Selecting a ticket tells the answer; the button streams a new answer. */
    static void wire(JList<Ticket> list, JButton ask, TicketAnswer answer) {
        list.addListSelectionListener(e -> answer.select(list.getSelectedValue()));
        answer.select(list.getSelectedValue());  // a ticket may be selected already
        ask.addActionListener(e -> {
            ask.setEnabled(false);  // one answer at a time
            // The model thread calls back when it is done. Swing components change only on the EDT.
            answer.ask(25, () -> SwingUtilities.invokeLater(() -> ask.setEnabled(true)));
        });
        ask.setEnabled(true);
    }

    /**
     * Without a display Swing cannot open a JFrame, and a JFXPanel cannot take a scene. So the
     * answer gets a JavaFX stage of its own, and the list and button stay windowless on the EDT.
     */
    private static void smoke() throws Exception {
        Platform.startup(() -> { });
        var tickets = onEdt(TicketAnswer::sample);
        var list = onEdt(() -> new JList<>(tickets));
        var ask = onEdt(() -> new JButton("Ask"));
        var answer = onFx(() -> {
            var created = new TicketAnswer(tickets);
            var stage = new Stage();
            stage.setScene(new Scene(created.view(), 520, 480));
            stage.show();
            return created;
        });
        onEdt(() -> { wire(list, ask, answer); list.setSelectedIndex(1); ask.doClick(); return null; });
        until(() -> onFx(() -> shows(answer.view(), "3 waiting for a reply") && !answer.view().isStreaming()
                && shows(answer.view(), "Selected in the list: T-102")) && onEdt(ask::isEnabled));
        onFx(() -> {
            answer.view().lookupAll(".button").stream().map(Button.class::cast)
                    .filter(b -> b.getText().equals("Close the selected ticket")).findFirst().orElseThrow().fire();
            return null;
        });
        until(() -> !onEdt(() -> tickets.get(1).open()) && onFx(() -> shows(answer.view(), "2 waiting for a reply")));
        System.out.println("SMOKE OK");
        System.exit(0);
    }

    static boolean shows(Parent root, String text) {
        return root.lookupAll("*").stream().anyMatch(node -> node instanceof Labeled l && text.equals(l.getText())
                || node instanceof Text t && text.equals(t.getText()));
    }

    private static void until(Callable<Boolean> done) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!done.call()) {
            if (System.nanoTime() > deadline) {
                System.err.println("SMOKE FAILED: timed out");
                System.exit(1);
            }
            Thread.sleep(20);
        }
    }

    static <T> T onEdt(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        SwingUtilities.invokeLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    static <T> T onFx(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
