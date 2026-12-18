package dev.openuifx.desk;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javax.imageio.ImageIO;

/**
 * An expense desk with an assistant. Offline by default; {@code --live} streams from an
 * OpenAI-compatible model instead. {@code --smoke} and {@code --screenshot <png>} replay the
 * scripted answer at once, check it or save it, and quit.
 */
public final class Desk extends Application {
    @Override
    public void start(Stage stage) {
        List<String> args = getParameters().getRaw();
        var ledger = Ledger.sample();
        boolean replay = args.contains("--smoke") || args.contains("--screenshot");
        Assistant assistant = args.contains("--live") ? Assistant.live(ledger)
                : replay ? Desk::replayAtOnce
                : new ScriptedAssistant();
        var desk = new DeskView(ledger, assistant);
        stage.setScene(new Scene(desk, 1200, 860));
        stage.setTitle("Expense desk");
        stage.show();

        if (args.contains("--smoke")) {
            smoke(desk, ledger);
        } else if (args.contains("--screenshot")) {
            screenshot(desk, Path.of(args.get(args.indexOf("--screenshot") + 1)));
        } else if (!args.contains("--live")) {
            desk.ask("Review pending claims");
        }
    }

    /** The scripted reply, pushed in its chunks without waiting. */
    private static void replayAtOnce(String request, Consumer<String> onChunk,
                                     Runnable onDone, Consumer<String> onError) {
        ScriptedAssistant.chunks(ScriptedAssistant.reply(request)).forEach(onChunk);
        onDone.run();
    }

    /** Streams the review, approves claims up to $100 from the answer and checks the ledger. */
    private static void smoke(DeskView desk, Ledger ledger) {
        desk.ask("Review pending claims");
        when(() -> desk.answer().lookupAll(".desk-expense-chip").size() == 5, () -> {
            if (!desk.answer().getErrors().isEmpty()) fail("Errors: " + desk.answer().getErrors());
            button(desk, "Approve").fire();
            when(() -> desk.answer().lookupAll(".desk-expense-chip").size() == 2, () -> {
                if (ledger.pending().size() != 2) fail("The ledger has " + ledger.summary());
                System.out.println("SMOKE OK");
                Platform.exit();
            });
        });
    }

    /** Selects a claim, streams the review and types a question, then saves the window. */
    private static void screenshot(DeskView desk, Path file) {
        desk.table().getSelectionModel().select(3);
        desk.ask("Review pending claims");
        when(() -> desk.answer().lookupAll(".desk-expense-chip").size() == 5, () -> {
            var question = (TextField) desk.answer().lookup(".text-field");
            question.setText("Which nights were for the client visit?");
            desk.answer().flush();
            WritableImage image = desk.snapshot(null, null);
            var pixels = new BufferedImage((int) image.getWidth(), (int) image.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < pixels.getHeight(); y++) {
                for (int x = 0; x < pixels.getWidth(); x++) pixels.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
            try {
                ImageIO.write(pixels, "png", file.toFile());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            System.out.println("Wrote " + file);
            Platform.exit();
        });
    }

    /** Runs {@code then} on the first frame where {@code ready} holds. Query results arrive a frame or two late. */
    private static void when(BooleanSupplier ready, Runnable then) {
        long deadline = System.nanoTime() + 10_000_000_000L;
        new AnimationTimer() {
            @Override public void handle(long now) {
                if (ready.getAsBoolean()) {
                    stop();
                    then.run();
                } else if (now > deadline) {
                    fail("Timed out");
                }
            }
        }.start();
    }

    private static void fail(String message) {
        System.err.println("SMOKE FAILED: " + message);
        System.exit(1);
    }

    static Button button(DeskView desk, String text) {
        return desk.answer().lookupAll(".button").stream()
                .filter(node -> node instanceof Button button && text.equals(button.getText()))
                .map(Button.class::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException("No button " + text));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
