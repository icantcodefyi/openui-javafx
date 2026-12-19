package dev.openuifx.answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidReplay;
import dev.openuifx.monid.MonidToolFinder;
import dev.openuifx.monid.MonidToolProvider;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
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
    void everyRecordingFindsItsToolsBeforeTheAnswerIsWritten() {
        for (RecordedAnswer answer : RECORDED) {
            List<String> paths = answer.exchanges().stream().map(Tape.Exchange::path).toList();
            int discover = paths.indexOf("/v1/discover");
            assertTrue(discover >= 0, () -> answer.question() + " never searched Monid");
            assertTrue(paths.lastIndexOf("/v1/inspect") > discover, () -> answer.question() + " priced nothing it found");
        }
    }

    @Test
    void theDeskPromptFitsTheModelEndpointWithTheToolsFound() throws Exception {
        for (RecordedAnswer recorded : RECORDED) {
            var monid = AnswerDesk.replayProvider(RECORDED, Duration.ZERO);
            MonidToolFinder.Found found = new MonidToolFinder(monid, new MonidModel(monid)).find(recorded.question()).get(20, TimeUnit.SECONDS);
            assertFalse(found.fallback(), () -> recorded.question() + ": " + found.reason());
            var prompt = MonidModel.prompt(MonidModel.systemPrompt(found.promptSection()) + AnswerView.DESK_PROMPT, null, recorded.question());
            assertTrue(prompt.text().length() <= MonidModel.MAX_PROMPT, recorded.question());
            assertTrue(prompt.text().contains("## Answer desk"));
            for (MonidToolFinder.Tool tool : found.tools()) assertTrue(prompt.text().contains(tool.endpoint()), tool::label);
        }
    }

    @Test
    void eachRecordedAnswerReplaysWithItsReceipts() throws Exception {
        for (RecordedAnswer recorded : RECORDED) {
            show(AnswerDesk.replayProvider(RECORDED, Duration.ZERO));
            fx(() -> { view.ask(recorded.question()); return null; });
            waitFor(() -> view.settled() && view.current().receipts.size() == recorded.billed().size());
            fx(() -> {
                assertTrue(view.answer().hasContent(), recorded::question);
                assertFalse(view.answer().isIncomplete(), recorded::question);
                assertTrue(view.answer().getErrors().isEmpty(), () -> recorded.question() + ": " + view.answer().getErrors());
                List<MonidReceipt> receipts = view.current().receipts;
                assertEquals(recorded.endpoints(), receipts.stream().map(r -> r.provider() + " " + r.endpoint()).distinct()
                        .sorted((a, b) -> recorded.endpoints().indexOf(a) - recorded.endpoints().indexOf(b)).toList());
                double total = recorded.billed().stream().mapToDouble(Double::doubleValue).sum();
                assertEquals(total, view.current().totalUsd(), 1e-9);
                assertEquals(total, view.monid().spentUsd(), 1e-9);
                assertEquals("This answer cost " + MonidReceipt.formatUsd(total), view.totalLabel().getText());
                // One row per call in the receipt strip, the model's first: it chose what to search for.
                assertEquals(receipts.size() * 4, view.calls().getChildren().size());
                assertEquals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT, ((Label) view.calls().getChildren().get(0)).getText());
                assertEquals("chose the searches", ((Label) view.calls().getChildren().get(1)).getText());
                // The data came from the tools Monid's search found, not a list in the app.
                var found = view.current().found;
                assertFalse(found.fallback(), found::reason);
                assertTrue(view.toolsLabel().getText().startsWith("Searched Monid for"), view.toolsLabel().getText());
                for (MonidReceipt r : receipts) {
                    if ((r.provider() + " " + r.endpoint()).equals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT)) continue;
                    assertTrue(found.tools().stream().anyMatch(t -> t.provider().equals(r.provider()) && t.endpoint().equals(r.endpoint())),
                            () -> recorded.question() + ": " + r.endpoint() + " was not found");
                }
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
    void eachStepShowsAsItHappens() throws Exception {
        show(AnswerDesk.replayProvider(RECORDED, Duration.ofMillis(300)));
        String q = RECORDED.get(0).question();
        fx(() -> {
            view.ask(q);
            assertEquals(AnswerView.Phase.FINDING, view.phase());
            assertTrue(view.statusLabel().getText().startsWith("Finding tools"), view.statusLabel().getText());
            return null;
        });
        // The planning call is listed with its price while it runs.
        waitFor(() -> texts().contains("choosing searches"));
        fx(() -> {
            assertTrue(texts().stream().anyMatch(t -> t.startsWith("running, ")), texts()::toString);
            assertTrue(view.statusLabel().getText().contains("what to search Monid's catalogue for"), view.statusLabel().getText());
            return null;
        });
        waitFor(() -> view.phase() == AnswerView.Phase.ASKING && texts().contains("writing the view"));
        fx(() -> {
            assertTrue(view.statusLabel().getText().startsWith("Asking Gemini through Monid"), view.statusLabel().getText());
            assertTrue(view.toolsLabel().getText().startsWith("Searched Monid for"), view.toolsLabel().getText());
            int row = texts().indexOf("writing the view");
            assertTrue(texts().get(row + 1).startsWith("$"), "the model call shows its price while it runs");
            return null;
        });
        // The reply appears piece by piece, and no data is fetched until all of it is in.
        waitFor(() -> view.phase() == AnswerView.Phase.WRITING);
        fx(() -> {
            assertTrue(view.statusLabel().getText().startsWith("Gemini replied after"), view.statusLabel().getText());
            assertTrue(view.answer().isStreaming());
            assertTrue(view.current().calls.values().stream().noneMatch(c -> c.role.equals("data")));
            return null;
        });
        waitFor(() -> view.settled());
        fx(() -> {
            assertFalse(view.answer().isStreaming());
            assertTrue(view.current().calls.values().stream().anyMatch(c -> c.role.equals("data")));
            assertTrue(view.answer().getErrors().isEmpty(), () -> view.answer().getErrors().toString());
            return null;
        });
    }

    @Test
    void stopWhileTheAnswerAppearsFetchesNoData() throws Exception {
        show(AnswerDesk.replayProvider(RECORDED, Duration.ofMillis(50)));
        fx(() -> { view.ask(RECORDED.get(0).question()); return null; });
        waitFor(() -> view.phase() == AnswerView.Phase.WRITING, 0);
        fx(() -> { view.stop(); return null; });
        Thread.sleep((long) AnswerView.REVEAL.toMillis() + 500);
        fx(() -> {
            assertTrue(view.statusLabel().getText().startsWith("Stopped. The answer shows as far as it got"), view.statusLabel().getText());
            assertFalse(view.answer().isStreaming());
            assertTrue(view.current().calls.values().stream().noneMatch(c -> c.role.equals("data")));
            assertTrue(view.monid().receipts().stream().allMatch(r -> (r.provider() + " " + r.endpoint())
                    .equals(MonidModel.PROVIDER + " " + MonidModel.ENDPOINT)));
            return null;
        });
    }

    @Test
    void withoutMonidsSearchGeminiChoosesFromTheShortList() throws Exception {
        List<RecordedAnswer> noSearch = RECORDED.stream().map(r -> new RecordedAnswer(r.question(), r.recordedAt(),
                r.exchanges().stream().filter(e -> !e.path().equals("/v1/discover")).toList())).toList();
        var provider = new AtomicReference<MonidToolProvider>();
        var tape = Tape.player(noSearch, Duration.ZERO, () -> provider.get().spentUsd());
        provider.set(MonidToolProvider.builder("replay").httpClient(tape).build());
        show(provider.get());
        fx(() -> { view.ask(RECORDED.get(0).question()); return null; });
        waitFor(() -> view.phase() == AnswerView.Phase.ASKING || view.phase() == AnswerView.Phase.WRITING || view.settled());
        fx(() -> {
            var found = view.current().found;
            assertTrue(found.fallback());
            assertFalse(found.tools().isEmpty());
            assertTrue(found.tools().stream().allMatch(MonidToolFinder.Tool::shortList));
            assertTrue(view.toolsLabel().getText().startsWith("Monid's search could not be used"), view.toolsLabel().getText());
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

    @Test
    void writingSeesTheSampleKeysAndTheQueryUsesTheCache() throws Exception {
        var log = Tape.newLog();
        show(sampleProvider(log, 0.001, List.of(Map.of("shop", Map.of("stars", 4), "name", "private row value"))), false);
        fx(() -> { view.ask("coffee"); return null; });
        waitFor(() -> view.settled());
        var runs = log.stream().filter(e -> e.path().equals("/v1/run")).map(Tape.Exchange::body).toList();
        assertEquals(List.of(MonidModel.ENDPOINT, "/shops", MonidModel.ENDPOINT),
                runs.stream().map(r -> r.get("endpoint")).toList());
        assertEquals(Map.of("queryParams", Map.of("q", "coffee", "limit", 5.0)), runs.get(1).get("input"));
        assertTrue(runs.stream().allMatch(r -> ((Number) r.get("maxCost")).doubleValue() <= 0.00016));
        String prompt = Tape.json(runs.get(2).get("input"));
        assertTrue(prompt.contains("local /shops row keys:"));
        assertTrue(prompt.contains("shop_stars"));
        assertFalse(prompt.contains("private row value"));
        assertTrue(view.monid().receipts().get(3).cached());
        assertEquals(0.00045, view.monid().spentUsd(), 1e-12);
    }

    @Test
    void theDeskStillWritesWithoutRowsOrRoomForASample() throws Exception {
        for (double budget : List.of(0.001, 0.00030)) {
            var log = Tape.newLog();
            show(sampleProvider(log, budget, List.of()), false);
            fx(() -> { view.ask("coffee"); return null; });
            waitFor(() -> view.phase() == AnswerView.Phase.WRITING, 0);
            fx(() -> { view.stop(); return null; });
            var runs = log.stream().filter(e -> e.path().equals("/v1/run")).map(Tape.Exchange::body).toList();
            assertEquals(budget == 0.001 ? 3 : 2, runs.size());
            String prompt = Tape.json(runs.get(runs.size() - 1).get("input"));
            assertTrue(prompt.contains("## Answer desk"));
            assertTrue(prompt.contains("/shops"));
            assertFalse(prompt.contains("row keys:"));
            assertTrue(view.monid().spentUsd() <= budget);
        }
    }

    /** A live desk on a fake transport, with a query-string endpoint outside the short list. */
    private MonidToolProvider sampleProvider(List<Tape.Exchange> log, double budget, List<?> rows) {
        var cost = Map.of("value", 0.00015, "currency", "USD");
        var price = Map.of("type", "PER_CALL", "amount", cost);
        var shop = Map.of("provider", "local", "endpoint", "/shops", "price", price, "input", Map.of("queryParams",
                Map.of("required", List.of("q"), "properties", Map.of("q", Map.of("type", "string"), "limit", Map.of("type", "integer")))));
        var fake = new MonidReplay((method, path, body) -> {
            boolean model = MonidModel.ENDPOINT.equals(body.get("endpoint"));
            return switch (path) {
                case "/v1/discover" -> Tape.json(Map.of("results", List.of(shop)));
                case "/v1/inspect" -> Tape.json(model ? Map.of("price", price) : shop);
                case "/v1/run" -> {
                    boolean plan = model && body.get("input").toString().contains(MonidToolFinder.PLAN_HEADING);
                    String program = """
                            root = Table([Col("Rating", data.rows.shop_stars)])
                            data = Query("monid_run", {provider: "local", endpoint: "/shops", input: {queryParams: {q: "coffee", limit: 5}}}, {rows: []})
                            """;
                    yield Tape.json(Map.of("runId", model ? plan ? "plan" : "write" : "sample", "status", "COMPLETED",
                            "cost", cost, "output", model ? Map.of("text", plan ? "shops" : program) : rows));
                }
                default -> null;
            };
        });
        return MonidToolProvider.builder("replay").httpClient(Tape.recorder(fake, log)).sessionBudget(budget).maxCost(0.00016).build();
    }

    private void show(MonidToolProvider monid) throws Exception {
        show(monid, true);
    }

    private void show(MonidToolProvider monid, boolean replay) throws Exception {
        fx(() -> {
            if (stage != null) stage.close();
            view = new AnswerView(monid, RECORDED, replay);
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
        waitFor(ready, 100);
    }

    /** Waits until {@code ready} holds, and still holds {@code settleMs} later, so late query results land. */
    private static void waitFor(BooleanSupplier ready, long settleMs) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            if (fx(ready::getAsBoolean)) {
                if (settleMs == 0) return;
                Thread.sleep(settleMs);
                if (fx(ready::getAsBoolean)) return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Timed out");
    }
}
