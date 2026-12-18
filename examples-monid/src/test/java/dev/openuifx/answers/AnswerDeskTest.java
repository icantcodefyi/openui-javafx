package dev.openuifx.answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidToolProvider;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Runs the answer desk headless with Monocle, on the recorded answers. No test touches the network. */
class AnswerDeskTest {
    private static final List<RecordedAnswer> RECORDED = RecordedAnswer.bundled();
    private Stage stage;
    private AnswerView view;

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
    void everyQuestionIsRecordedWithPaidDataEndpoints() {
        assertEquals(List.copyOf(RecordedAnswer.QUESTIONS.values()), RECORDED.stream().map(RecordedAnswer::question).toList());
        for (RecordedAnswer answer : RECORDED) {
            List<String> endpoints = answer.endpoints();
            assertEquals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT, endpoints.get(0), answer.question());
            assertTrue(endpoints.size() >= 2, () -> answer.question() + " ran no data endpoint");
            assertTrue(endpoints.stream().noneMatch(e -> e.startsWith("sft ")), () -> answer.question() + " used a free preset");
            assertTrue(answer.billed().stream().allMatch(usd -> usd > 0), () -> answer.question() + " has an unbilled run " + answer.billed());
        }
    }

    @Test
    void recordingsNameNoAccount() throws IOException {
        for (String file : RecordedAnswer.QUESTIONS.keySet()) {
            String json;
            try (InputStream in = RecordedAnswer.class.getResourceAsStream("recorded/" + file)) {
                json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            for (String key : Tape.ACCOUNT_KEYS) assertFalse(json.contains("\"" + key + "\""), file + " has " + key);
            assertFalse(json.contains("Bearer ") && !json.contains("Bearer <API_KEY>"), file + " has an Authorization header");
        }
    }

    @Test
    void theDeskPromptFitsTheModelEndpoint() {
        var prompt = MonidModel.prompt(MonidModel.systemPrompt() + AnswerView.DESK_PROMPT, null, RECORDED.get(0).question());
        assertTrue(prompt.text().length() <= MonidModel.MAX_PROMPT);
        assertTrue(prompt.text().contains("## Answer desk"));
        assertTrue(prompt.text().contains("/reddit/search"));
    }

    @Test
    void eachRecordedAnswerReplaysWithItsReceipts() throws Exception {
        for (RecordedAnswer recorded : RECORDED) {
            show(AnswerDesk.replayProvider(RECORDED, Duration.ZERO));
            fx(() -> { view.ask(recorded.question()); return null; });
            waitFor(() -> view.settled() && view.current().receipts.size() == recorded.billed().size());
            fx(() -> {
                assertTrue(view.answer().getErrors().isEmpty(), () -> recorded.question() + ": " + view.answer().getErrors());
                List<MonidReceipt> receipts = view.current().receipts;
                assertEquals(recorded.endpoints(), receipts.stream().map(r -> r.provider() + " " + r.endpoint()).distinct()
                        .sorted((a, b) -> recorded.endpoints().indexOf(a) - recorded.endpoints().indexOf(b)).toList());
                double total = recorded.billed().stream().mapToDouble(Double::doubleValue).sum();
                assertEquals(total, view.current().totalUsd(), 1e-9);
                assertEquals(total, view.monid().spentUsd(), 1e-9);
                assertEquals("This answer cost " + MonidReceipt.formatUsd(total), view.totalLabel().getText());
                // One row per call in the receipt strip, the model's first.
                assertEquals(receipts.size() * 4, view.calls().getChildren().size());
                assertEquals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT, ((Label) view.calls().getChildren().get(0)).getText());
                return null;
            });
            fx(() -> { stage.close(); return null; });
        }
    }

    @Test
    void theSessionAddsUpEveryAnswer() throws Exception {
        show(AnswerDesk.replayProvider(RECORDED, Duration.ZERO));
        double expected = 0;
        for (RecordedAnswer recorded : RECORDED.subList(0, 2)) {
            expected += recorded.billed().stream().mapToDouble(Double::doubleValue).sum();
            fx(() -> { view.ask(recorded.question()); return null; });
            waitFor(() -> view.settled() && view.current().receipts.size() == recorded.billed().size());
        }
        double total = expected;
        fx(() -> {
            assertEquals(total, view.monid().spentUsd(), 1e-9);
            assertTrue(texts().stream().anyMatch(t -> t.startsWith("This session " + MonidReceipt.formatUsd(total))), texts()::toString);
            assertTrue(texts().stream().anyMatch(t -> t.startsWith("Replay wallet $")), texts()::toString);
            return null;
        });
    }

    @Test
    void aReplayDoesNotMakeUpAnswers() throws Exception {
        show(AnswerDesk.replayProvider(RECORDED, Duration.ZERO));
        fx(() -> { view.ask("Will it snow in Oslo tomorrow?"); return null; });
        fx(() -> {
            assertNull(view.current());
            assertTrue(view.statusLabel().getText().startsWith("This is a replay"));
            assertEquals(0.0, view.monid().spentUsd());
            assertTrue(view.monid().receipts().isEmpty());
            return null;
        });
    }

    @Test
    void stopCancelsTheModelCallBeforeItIsBilled() throws Exception {
        show(AnswerDesk.replayProvider(RECORDED, Duration.ofSeconds(2)));
        fx(() -> { view.ask(RECORDED.get(0).question()); view.stop(); return null; });
        Thread.sleep(2500);
        fx(() -> {
            assertTrue(view.monid().receipts().isEmpty());
            assertEquals(0.0, view.monid().spentUsd());
            assertTrue(view.statusLabel().getText().startsWith("Stopped"));
            assertTrue(view.answer().getErrors().isEmpty());
            return null;
        });
    }

    @Test
    void theBudgetRefusesTheModelCall() throws Exception {
        var provider = new AtomicReference<MonidToolProvider>();
        var tape = Tape.player(RECORDED, Duration.ZERO, () -> provider.get().spentUsd());
        provider.set(MonidToolProvider.builder("replay").httpClient(tape).sessionBudget(0.0001).build());
        show(provider.get());
        fx(() -> { view.ask(RECORDED.get(0).question()); return null; });
        waitFor(() -> view.statusLabel().getText().startsWith("Gemini through Monid failed"));
        fx(() -> {
            assertTrue(view.statusLabel().getText().contains("budget"), view.statusLabel().getText());
            assertTrue(view.monid().receipts().isEmpty());
            return null;
        });
    }

    private void show(MonidToolProvider monid) throws Exception {
        fx(() -> {
            if (stage != null) stage.close();
            view = new AnswerView(monid, RECORDED, true);
            stage = new Stage();
            stage.setScene(new Scene(view, 1240, 860));
            stage.show();
            return null;
        });
    }

    private List<String> texts() {
        return view.lookupAll(".label").stream().map(n -> ((Label) n).getText()).toList();
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }

    private static void waitFor(BooleanSupplier ready) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            if (fx(ready::getAsBoolean)) {
                // Let late query results land.
                Thread.sleep(100);
                if (fx(ready::getAsBoolean)) return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Timed out");
    }
}
