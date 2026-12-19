package dev.openuifx.answers;

import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidToolProvider;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javax.imageio.ImageIO;

/**
 * A desktop answer desk on one Monid key. With {@code MONID_API_KEY} set, Monid's search finds
 * the tools for each question, Gemini through Monid writes the answer, and its queries run live;
 * without the key, or with {@code --replay}, the app replays answers recorded live. A live desk
 * keeps its Monid runs in progress in a journal under {@link #dataDir()}, so a restart never pays
 * twice for one.
 *
 * <p>{@code --smoke} replays the first recorded answer, checks its receipts and quits.
 * {@code --screenshot <png>} replays it and saves the window. {@code --record <dir> [question...]}
 * asks the questions live, headless, and saves each answer's Monid traffic in {@code dir}.
 */
public final class AnswerDesk extends Application {
    /** Gemini through Monid may take 40 seconds or more to reply. */
    static final Duration TIMEOUT = Duration.ofSeconds(90);
    /** The pause before each replayed reply, so the app shows its waiting states. */
    static final Duration REPLAY_DELAY = Duration.ofMillis(350);
    /** The budget for each recorded question, so a recording run costs a few cents at most. */
    static final double RECORD_BUDGET = 0.01;

    @Override
    public void start(Stage stage) {
        List<String> args = getParameters().getRaw();
        if (args.contains("--record")) {
            record(stage, args);
            return;
        }
        boolean check = args.contains("--smoke") || args.contains("--screenshot");
        String key = System.getenv(MonidToolProvider.ENV_API_KEY);
        boolean replay = check || args.contains("--replay") || key == null || key.isBlank();
        var recorded = RecordedAnswer.bundled();
        if (args.contains("--smoke") && recorded.size() != RecordedAnswer.QUESTIONS.size()) {
            fail("Missing recorded answers");
        }
        var monid = replay ? replayProvider(recorded, check ? Duration.ZERO : REPLAY_DELAY)
                : liveProvider(key.strip(), null).journal(dataDir()).build();
        var view = new AnswerView(monid, recorded, replay);
        stage.setScene(new Scene(view, 1240, 860));
        stage.setTitle("Answer desk");
        stage.show();
        if (!replay) view.recover();

        if (recorded.isEmpty()) return;
        RecordedAnswer first = recorded.get(0);
        if (args.contains("--smoke")) {
            smoke(view, first);
        } else if (args.contains("--screenshot")) {
            view.ask(first.question());
            when(view::settled, () -> {
                view.lookupAll(".text-field").forEach(f -> ((javafx.scene.control.TextField) f).deselect());
                view.answer().flush();
                save(view, Path.of(args.get(args.indexOf("--screenshot") + 1)));
                Platform.exit();
            });
        } else if (replay) {
            view.ask(first.question());
        }
    }

    /** A live provider's builder with the Monid key, optionally sending through {@code http}. */
    static MonidToolProvider.Builder liveProvider(String key, HttpClient http) {
        var builder = MonidToolProvider.builder(key).timeout(TIMEOUT);
        if (http != null) builder.httpClient(http);
        return builder;
    }

    /**
     * Where the desk keeps its data: {@code ANSWER_DESK_HOME} when set, otherwise the user's
     * application data folder, such as {@code ~/Library/Application Support/Answer Desk} on macOS.
     */
    static Path dataDir() {
        String home = System.getenv("ANSWER_DESK_HOME");
        if (home != null && !home.isBlank()) return Path.of(home.strip());
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        Path user = Path.of(System.getProperty("user.home"));
        if (os.contains("mac")) return user.resolve("Library/Application Support/Answer Desk");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return (appData != null && !appData.isBlank() ? Path.of(appData) : user.resolve("AppData/Roaming")).resolve("Answer Desk");
        }
        String xdg = System.getenv("XDG_DATA_HOME");
        return (xdg != null && !xdg.isBlank() ? Path.of(xdg) : user.resolve(".local/share")).resolve("answer-desk");
    }

    /** A provider that answers from the recorded answers. Its price checks, budget and receipts work as live. */
    static MonidToolProvider replayProvider(List<RecordedAnswer> recorded, Duration delay) {
        var provider = new AtomicReference<MonidToolProvider>();
        var tape = Tape.player(recorded, delay, () -> provider.get() == null ? 0 : provider.get().spentUsd());
        provider.set(MonidToolProvider.builder("replay").httpClient(tape).timeout(TIMEOUT).build());
        return provider.get();
    }

    /**
     * Replays the first answer and checks that its tools were found by Monid's search and that every
     * recorded run was billed again, to the cent.
     */
    private static void smoke(AnswerView view, RecordedAnswer first) {
        view.ask(first.question());
        when(view::settled, () -> {
            view.answer().flush();
            if (!view.answer().hasContent() || view.answer().isIncomplete() || !view.answer().getErrors().isEmpty()) {
                fail("Incomplete answer: " + view.answer().getErrors());
            }
            var found = view.current().found;
            if (found == null || found.fallback() || found.tools().isEmpty()) fail("The tools were not found by search: " + found);
            var receipts = view.current().receipts;
            double expected = first.billed().stream().mapToDouble(Double::doubleValue).sum();
            if (receipts.size() != first.billed().size() || Math.abs(view.current().totalUsd() - expected) > 1e-9) {
                fail("Receipts " + receipts + " do not match the recording's " + first.billed());
            }
            if (view.calls().getChildren().isEmpty() || !view.totalLabel().getText().equals("This answer cost " + MonidReceipt.formatUsd(expected))) {
                fail("Missing or incorrect receipt: " + view.totalLabel().getText());
            }
            System.out.println("SMOKE OK  " + first.question() + "  " + found.tools().size() + " tools found  "
                    + receipts.size() + " calls  " + MonidReceipt.formatUsd(view.current().totalUsd()));
            Platform.exit();
        });
    }

    /** Asks each question live, one after another, and writes what Monid sent and returned. */
    private static void record(Stage stage, List<String> args) {
        String key = System.getenv(MonidToolProvider.ENV_API_KEY);
        if (key == null || key.isBlank()) fail("Recording needs MONID_API_KEY.");
        Path dir = Path.of(args.get(args.indexOf("--record") + 1));
        List<String> questions = new ArrayList<>(args.subList(args.indexOf("--record") + 2, args.size()));
        if (questions.isEmpty()) questions.addAll(RecordedAnswer.QUESTIONS.values());
        recordNext(stage, key.strip(), dir, questions, 0);
    }

    private static void recordNext(Stage stage, String key, Path dir, List<String> questions, int index) {
        if (index == questions.size()) {
            Platform.exit();
            return;
        }
        String q = questions.get(index);
        var log = Tape.newLog();
        var monid = liveProvider(key, Tape.recorder(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build(), log))
                .sessionBudget(RECORD_BUDGET).build();
        var view = new AnswerView(monid, List.of(), false);
        stage.setScene(new Scene(view, 1240, 860));
        stage.show();
        String at = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        view.ask(q);
        long deadline = System.nanoTime() + 180_000_000_000L;
        when(() -> view.settled() || System.nanoTime() > deadline || view.statusLabel().getText().startsWith("Gemini through Monid failed"), () -> {
            var answer = new RecordedAnswer(q, at, List.copyOf(log));
            Path file = dir.resolve(RecordedAnswer.fileName(q));
            try {
                Files.createDirectories(dir);
                Files.writeString(file, answer.toJson());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            var receipts = view.current() == null ? List.<MonidReceipt>of() : view.current().receipts;
            var found = view.current() == null ? null : view.current().found;
            System.out.println("Recorded " + file.getFileName() + "  " + (found == null ? "no tools" : "searched " + found.searches()
                    + ", " + found.tools().size() + " tools found" + (found.fallback() ? " (short list: " + found.reason() + ")" : "")
                    + ": " + found.summary()) + "\n    " + receipts.size() + " calls  "
                    + MonidReceipt.formatUsd(monid.spentUsd()) + "  errors " + view.answer().getErrors().size()
                    + "  " + view.statusLabel().getText());
            receipts.forEach(r -> System.out.println("    " + r));
            recordNext(stage, key, dir, questions, index + 1);
        }, 200);
    }

    static void save(AnswerView view, Path file) {
        WritableImage image = view.snapshot(null, null);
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
    }

    private static void when(BooleanSupplier ready, Runnable then) {
        when(ready, then, 20);
    }

    /** Runs {@code then} once {@code ready} has held for a few frames, so late query results have landed. */
    private static void when(BooleanSupplier ready, Runnable then, long timeoutSeconds) {
        long deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000L;
        new AnimationTimer() {
            int frames;

            @Override public void handle(long now) {
                frames = ready.getAsBoolean() ? frames + 1 : 0;
                if (frames >= 10) {
                    stop();
                    then.run();
                } else if (now > deadline) {
                    stop();
                    fail("Timed out");
                }
            }
        }.start();
    }

    private static void fail(String message) {
        System.err.println("FAILED: " + message);
        System.exit(1);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
