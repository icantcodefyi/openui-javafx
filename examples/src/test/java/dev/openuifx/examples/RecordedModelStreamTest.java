package dev.openuifx.examples;

import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Replays replies a real model streamed ({@link LiveModelStreamTest} recorded them) with the
 * model's own chunking, and checks every frame with {@link ModelStream}. Offline: no key, no network.
 */
class RecordedModelStreamTest {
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

    static List<String> recordings() { return ModelStream.RECORDED; }

    /** One frame per SSE delta, as the deltas arrived. */
    @ParameterizedTest
    @MethodSource("recordings")
    void eachDeltaRendersAndTheEndMatchesAOneShotRender(String name) throws Exception {
        var r = ModelStream.recorded(name);
        var report = replay(r, false, 1);
        System.out.println(report.line());
    }

    /** One frame per 16 ms pulse, as {@link LiveLog#drain} batches deltas that arrive between pulses. */
    @ParameterizedTest
    @MethodSource("recordings")
    void deltasBatchedPerPulse(String name) throws Exception {
        replay(ModelStream.recorded(name), false, 16);
    }

    /** Typing into the first field while the rest of the reply streams keeps the text, the field and its focus. */
    @ParameterizedTest
    @MethodSource("recordings")
    void typingMidStreamSurvives(String name) throws Exception {
        var r = ModelStream.recorded(name);
        var report = replay(r, true, 1);
        if (name.endsWith("/form")) assertNotNull(report.typed(), "the form has a text field to type into");
    }

    static List<String> models() { return ModelStream.MODELS; }

    /** The follow-up reply's button sends a message to the assistant, which became the next turn. */
    @ParameterizedTest
    @MethodSource("models")
    void followUpButtonAsksTheAssistant(String model) throws Exception {
        var first = ModelStream.recorded(model + "/follow-up-1");
        var second = ModelStream.recorded(model + "/follow-up-2");
        assertEquals(second.prompt(), LiveModelStreamTest.fire(first.text()));
        assertEquals(List.of(first.prompt(), Fences.clean(first.text(), true)),
                second.history().stream().map(OpenAICompatibleSseClient.Message::content).toList());
    }

    private static ModelStream.Report replay(ModelStream.Recording r, boolean type, long pulseMs) throws Exception {
        var replay = LiveModelStreamTest.onFx(() -> new ModelStream.Replay(r.name(), type));
        try {
            // Each frame is its own turn of the JavaFX thread, as SSE deltas are when they arrive.
            var frames = new java.util.ArrayList<ModelStream.Chunk>();
            var pending = new StringBuilder();
            long frameEnd = -1;
            for (var c : r.chunks()) {
                if (pulseMs > 1 && frameEnd >= 0 && c.ms() >= frameEnd) {
                    frames.add(new ModelStream.Chunk(frameEnd, pending.toString()));
                    pending.setLength(0);
                }
                if (pending.isEmpty()) frameEnd = pulseMs > 1 ? c.ms() + pulseMs : c.ms();
                pending.append(c.text());
                if (pulseMs <= 1) {
                    frames.add(new ModelStream.Chunk(c.ms(), pending.toString()));
                    pending.setLength(0);
                }
            }
            if (!pending.isEmpty()) frames.add(new ModelStream.Chunk(frameEnd, pending.toString()));
            for (var f : frames) LiveModelStreamTest.onFx(() -> { replay.chunk(f.text(), f.ms()); return null; });
        } catch (Exception | AssertionError e) {
            LiveModelStreamTest.onFx(() -> { replay.close(); return null; });
            throw e;
        }
        return ModelStream.finish(replay);
    }
}
