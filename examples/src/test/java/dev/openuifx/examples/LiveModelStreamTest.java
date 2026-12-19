package dev.openuifx.examples;

import javafx.application.Platform;
import javafx.scene.control.Button;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Streams real model replies into a view through the Playground's own SSE client and the
 * library's system prompt, and checks every frame with {@link ModelStream}. It calls a model,
 * so it runs only with {@code OPENUI_LIVE_TEST=1} and {@code OPENAI_API_KEY} set; CI never runs it.
 * {@code OPENAI_BASE_URL} and {@code OPENAI_MODEL} pick the endpoint and model.
 * {@code OPENUI_LIVE_RECORD} names a folder to save each reply in as a replay fixture, and
 * {@code OPENUI_LIVE_ONLY} a comma-separated list of the prompts to send.
 *
 * <pre>
 * OPENUI_LIVE_TEST=1 OPENAI_API_KEY=... OPENAI_BASE_URL=https://api.anthropic.com/v1 \
 *   OPENAI_MODEL=claude-sonnet-5-5 ./gradlew :examples:test -Pmonocle --tests '*LiveModelStreamTest'
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "OPENUI_LIVE_TEST", matches = "1")
class LiveModelStreamTest {
    static final Map<String, String> PROMPTS = Map.of(
            "form", "A form to book a dentist appointment: full name, email, preferred date, a select for the time of day, "
                    + "a textarea for the reason, a checkbox for reminders, and submit and cancel buttons.",
            "table", "A table of the ten largest cities in Europe with country, population and area, "
                    + "and a short note under it about where the numbers come from.",
            "chart", "Quarterly revenue for 2025 across three product lines as a bar chart, a line chart of the total, "
                    + "and three metric cards on top. Make up plausible numbers inline.",
            "cards", "Three pricing plan cards side by side, each with a price, a list of features and a choose button.",
            "follow-up-1", "Help me pick a laptop for programming. Show three options as cards, each with a button "
                    + "that asks you for more details about that option.",
            "controls", "Settings for a smart thermostat: a slider for the target temperature, a switch for eco mode, "
                    + "radio buttons for the fan speed, a number input for the away temperature, and a save button.",
            "dashboard", "A sales dashboard: four metric cards, a pie chart of revenue by region, an area chart of weekly "
                    + "signups, a scatter plot of deal size against days to close, and a table of the top five deals. Use inline data.",
            "faq", "An FAQ for a bike rental shop as an accordion with six questions, followed by tabs comparing "
                    + "city, mountain and electric bikes with a short list and a price for each.",
            "itinerary", "A three-day itinerary for Kyoto as steps, one per day, each with a short description, "
                    + "then tags for the neighbourhoods, a callout with a travel tip, and follow-up buttons to plan day trips.",
            "long", "A thorough onboarding guide for a new backend engineer: several sections with headings, "
                    + "numbered setup steps, a table of the tools we use, a code example, callouts for common mistakes, "
                    + "and a checklist for the first week. Make it long.");

    @BeforeAll
    static void toolkit() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException already) {
            started.countDown();
        }
        assertTrue(started.await(60, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    @Test
    void realRepliesStreamCleanly() throws Exception {
        String key = OpenAICompatibleSseClient.defaultApiKey();
        assumeFalse(key.isBlank(), "OPENAI_API_KEY is not set");
        String base = OpenAICompatibleSseClient.defaultBaseUrl();
        String model = OpenAICompatibleSseClient.defaultModel();
        var reports = new ArrayList<ModelStream.Report>();
        var failures = new ArrayList<String>();
        String only = System.getenv("OPENUI_LIVE_ONLY");
        for (String name : List.of("form", "table", "chart", "cards", "follow-up-1", "controls", "dashboard", "faq",
                "itinerary", "long")) {
            if (only != null && !List.of(only.split(",")).contains(name)) continue;
            var history = new ArrayList<OpenAICompatibleSseClient.Message>();
            var run = stream(base, key, model, name, PROMPTS.get(name), history, name.equals("form"));
            if (run.failure() != null) {
                failures.add(name + ": " + run.failure());
                run.failure().printStackTrace();
                continue;
            }
            reports.add(run.report());
            if (name.equals("follow-up-1")) {
                // Press the first option's button, then send what it asks as the next turn, as LiveLog.followUp does.
                String prompt = fire(run.recording().text());
                history.add(new OpenAICompatibleSseClient.Message("user", run.recording().prompt()));
                history.add(new OpenAICompatibleSseClient.Message("assistant", Fences.clean(run.recording().text(), true)));
                var second = stream(base, key, model, "follow-up-2", prompt, history, false);
                if (second.failure() != null) failures.add("follow-up-2: " + second.failure());
                else reports.add(second.report());
            }
        }
        System.out.println("Live model: " + model);
        reports.forEach(r -> System.out.println(r.line()));
        reports.forEach(r -> { if (!r.streamingErrors().isEmpty()) System.out.println(r.name() + " provisional: " + r.streamingErrors()); });
        assertEquals(List.of(), failures);
    }

    record Run(ModelStream.Recording recording, ModelStream.Report report, Throwable failure) {}

    /** Sends one prompt and renders each delta on the JavaFX thread as it arrives. */
    private static Run stream(String base, String key, String model, String name, String prompt,
                              List<OpenAICompatibleSseClient.Message> history, boolean type) throws Exception {
        var messages = new ArrayList<>(history);
        messages.add(new OpenAICompatibleSseClient.Message("user", prompt));
        var chunks = new ArrayList<ModelStream.Chunk>();
        var replay = new AtomicReference<ModelStream.Replay>();
        var failure = new AtomicReference<Throwable>();
        var streamed = new CompletableFuture<Void>();
        onFx(() -> { replay.set(new ModelStream.Replay(name, type)); return null; });
        long start = System.nanoTime();
        new OpenAICompatibleSseClient().streamCompletion(base, key, model, messages, delta -> {
            double ms = (System.nanoTime() - start) / 1e6;
            // Every delta is recorded, also after a failed frame, so the reply can be replayed whole.
            chunks.add(new ModelStream.Chunk(Math.round(ms), delta));
            if (failure.get() != null) return;
            try {
                replay.get().chunk(delta, ms);
            } catch (Throwable t) {
                failure.set(t);
            }
        }, () -> {
            if (failure.get() != null) streamed.completeExceptionally(failure.get());
            else streamed.complete(null);
        }, error -> streamed.completeExceptionally(new AssertionError(name + ": " + error)));
        Throwable failed = null;
        ModelStream.Report done = null;
        try {
            streamed.get(300, TimeUnit.SECONDS);
            done = ModelStream.finish(replay.get());
        } catch (java.util.concurrent.ExecutionException e) {
            failed = e.getCause();
            onFx(() -> { replay.get().close(); return null; });
        } catch (java.util.concurrent.TimeoutException | AssertionError e) {
            failed = e;
            onFx(() -> { replay.get().close(); return null; });
        }
        var recording = new ModelStream.Recording(name, model, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                prompt, List.copyOf(history), List.copyOf(chunks));
        // A failing reply is saved too, so it can become an offline regression test.
        String dir = System.getenv("OPENUI_LIVE_RECORD");
        if (dir != null) ModelStream.save(Path.of(dir), recording);
        return new Run(recording, done, failed);
    }

    /** Renders the reply, presses its first button and returns the follow-up prompt it sends. */
    static String fire(String text) throws Exception {
        var stage = onFx(javafx.stage.Stage::new);
        try {
            return onFx(() -> fire(ModelStream.oneShot(Fences.clean(text, true), stage)));
        } finally {
            onFx(() -> { stage.close(); return null; });
        }
    }

    private static String fire(dev.openuifx.OpenUIView view) {
        var sent = new AtomicReference<String>();
        view.addAssistantListener((message, context, fields) -> sent.set(message
                + (context == null ? "" : "\nContext   " + context)
                + (fields == null || fields.isEmpty() ? "" : "\nFields   " + fields)));
        var button = view.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("the reply has no button"));
        button.fire();
        view.flush();
        assertNotNull(sent.get(), "the button sent a message to the assistant");
        return sent.get();
    }

    static <T> T onFx(java.util.concurrent.Callable<T> body) throws Exception {
        var result = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                result.complete(body.call());
            } catch (Throwable t) {
                result.completeExceptionally(t);
            }
        });
        try {
            return result.get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof Error error) throw error;
            if (e.getCause() instanceof Exception exception) throw exception;
            throw e;
        }
    }
}
