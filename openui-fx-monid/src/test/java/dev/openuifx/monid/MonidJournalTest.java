package dev.openuifx.monid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Restart recovery: one provider sends runs and stops, as a process would at a crash or a quit,
 * and a second provider on the same journal picks them up against a mocked Monid.
 */
class MonidJournalTest {
    private static final String REVIEWS = "/google/maps-reviews";
    private static final String PLACE = "ChIJ3S-JXmauEmsRUcIaWtf4MzE";

    @TempDir
    Path dir;

    /** Requests seen by the mocked Monid, as {@code METHOD path}, across both processes. */
    private final List<String> seen = Collections.synchronizedList(new ArrayList<>());

    private MonidToolProvider.Builder process(MonidReplay.Resolver monid) {
        return process(monid, Duration.ZERO);
    }

    private MonidToolProvider.Builder process(MonidReplay.Resolver monid, Duration delay) {
        return MonidToolProvider.builder("journal-test-key").receiptExecutor(Runnable::run)
                .pollInterval(Duration.ofMillis(2)).journal(dir)
                .httpClient(new MonidReplay((method, path, body) -> {
                    seen.add(method + " " + path);
                    if (path.equals("/v1/inspect")) return MonidGenericToolsTest.fixture("inspect-crawl4ai-maps-reviews.json");
                    return monid.answer(method, path, body);
                }, delay));
    }

    private long count(String request) {
        return seen.stream().filter(request::equals).count();
    }

    /** The recorded run, as run {@code runId}, with the input Monid stores for it. */
    private static String run(String runId, String status, String place) {
        return MonidGenericToolsTest.fixture("run-crawl4ai-maps-reviews.json")
                .replace("01MA5ATDQW1AB2VDKY0A1FKPHD", runId)
                .replace("\"status\": \"COMPLETED\"", "\"status\": \"" + status + "\"")
                .replaceFirst("\\{", "{\"input\":{\"body\":{\"place\":\"" + place + "\"}},");
    }

    private static String listed(String... runIds) {
        List<String> items = new ArrayList<>();
        for (String id : runIds) {
            items.add("{\"runId\":\"" + id + "\",\"provider\":\"crawl4ai\",\"endpoint\":\"" + REVIEWS
                    + "\",\"status\":\"COMPLETED\",\"createdAt\":\"" + Instant.now() + "\"}");
        }
        return "{\"items\":[" + String.join(",", items) + "]}";
    }

    private static MonidException failure(CompletableFuture<?> future) {
        CompletionException ex = assertThrows(CompletionException.class, future::join);
        return assertInstanceOf(MonidException.class, ex.getCause());
    }

    @Test
    void aRequestLostInTransitIsFoundAfterARestartBeforeAnythingIsSentAgain() {
        var first = process((method, path, body) -> {
            if (path.equals("/v1/run")) throw new UncheckedIOException(new IOException("connection reset"));
            return null;
        }).build();
        assertEquals("TRANSPORT_ERROR", failure(first.run("crawl4ai", REVIEWS, Map.of("place", PLACE))).errorCode());

        // The restart: Monid did start the run, and has finished it.
        var second = process((method, path, body) -> switch (path) {
            case "/v1/runs" -> listed("RUN_LOST");
            case "/v1/runs/RUN_LOST" -> run("RUN_LOST", "COMPLETED", PLACE);
            case "/v1/run" -> fail("nothing may be sent again");
            default -> null;
        }).build();
        assertEquals(1, second.openFromBefore());
        var recovery = second.reconcile().join();
        assertEquals(new MonidToolProvider.Recovery(1, 1, 0, 0), recovery);
        assertEquals(0.00014, second.spentUsd(), 1e-12);
        assertEquals("RUN_LOST", second.receipts().get(0).runId());
        assertEquals(0, second.openFromBefore());

        // It was paid for, so the same call now comes from the cache.
        var again = second.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals("RUN_LOST", again.get("runId"));
        assertEquals(1, count("POST /v1/run"));
        assertEquals(0.00014, second.spentUsd(), 1e-12);
    }

    @Test
    void aRunStillGoingAtShutdownIsResumedAfterARestartNotPaidForAgain() {
        var first = process((method, path, body) -> switch (path) {
            case "/v1/run" -> "{\"runId\":\"RUN_SLOW\",\"status\":\"RUNNING\"}";
            case "/v1/runs/RUN_SLOW" -> "{\"runId\":\"RUN_SLOW\",\"status\":\"RUNNING\"}";
            default -> null;
        }).runTimeout(Duration.ofMillis(4)).build();
        assertEquals("TIMEOUT", failure(first.run("crawl4ai", REVIEWS, Map.of("place", PLACE))).errorCode());

        // No reconcile: the same call after the restart finds the run in the journal and polls it.
        var second = process((method, path, body) -> switch (path) {
            case "/v1/runs/RUN_SLOW" -> run("RUN_SLOW", "COMPLETED", PLACE);
            case "/v1/run" -> fail("nothing may be sent again");
            default -> null;
        }).build();
        var result = second.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals("RUN_SLOW", result.get("runId"));
        assertEquals(1, count("POST /v1/run"));
        assertEquals(0.00014, second.spentUsd(), 1e-12);
        assertEquals(0, second.openFromBefore());

        // A third start finds nothing open.
        var third = process((method, path, body) -> null).build();
        assertEquals(0, third.openFromBefore());
        assertEquals(new MonidToolProvider.Recovery(0, 0, 0, 0), third.reconcile().join());
    }

    @Test
    void aRunCountedBeforeARestartIsNeitherAdoptedNorCountedAgain() {
        var lose = new AtomicBoolean();
        var first = process((method, path, body) -> switch (path) {
            case "/v1/run" -> {
                if (lose.get()) throw new UncheckedIOException(new IOException("connection reset"));
                yield run("RUN_PAID", "COMPLETED", PLACE);
            }
            default -> null;
        }).cacheTtl(Duration.ZERO).build();
        first.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals(0.00014, first.spentUsd(), 1e-12);
        // The same call again, and this time the request is lost.
        lose.set(true);
        failure(first.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));

        // After the restart Monid lists only the run already counted, with the same input.
        var second = process((method, path, body) -> switch (path) {
            case "/v1/runs" -> listed("RUN_PAID");
            case "/v1/runs/RUN_PAID" -> run("RUN_PAID", "COMPLETED", PLACE);
            default -> null;
        }).build();
        var recovery = second.reconcile().join();
        // RUN_PAID is the first request's run, not the lost one's: it is ruled out unread, and the lost request never started.
        assertEquals(new MonidToolProvider.Recovery(1, 0, 1, 0), recovery);
        assertEquals(0, count("GET /v1/runs/RUN_PAID"));
        assertEquals(0, second.spentUsd());
        assertTrue(second.receipts().isEmpty());
    }

    @Test
    void aCrashWhileSendingLeavesARunThatIsLookedForAndResumed() throws Exception {
        var never = new CountDownLatch(1);
        var first = process((method, path, body) -> {
            if (path.equals("/v1/run")) {
                // The process ends before Monid answers: this request never returns while the test runs.
                try {
                    never.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new UncheckedIOException(new IOException("process ended"));
            }
            return null;
        }, Duration.ofMillis(1)).build();
        first.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        for (int i = 0; i < 500 && count("POST /v1/run") == 0; i++) Thread.sleep(5);
        assertEquals(1, count("POST /v1/run"));

        var done = new AtomicBoolean();
        var second = process((method, path, body) -> switch (path) {
            case "/v1/runs" -> listed("RUN_MID");
            case "/v1/runs/RUN_MID" -> run("RUN_MID", done.get() ? "COMPLETED" : "RUNNING", PLACE);
            case "/v1/run" -> fail("nothing may be sent again");
            default -> null;
        }).build();
        // Found, but still running: it stays open.
        assertEquals(new MonidToolProvider.Recovery(1, 0, 0, 1), second.reconcile().join());
        assertEquals(0, second.spentUsd());
        done.set(true);
        assertEquals("RUN_MID", second.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join().get("runId"));
        assertEquals(1, count("POST /v1/run"));
        assertEquals(0.00014, second.spentUsd(), 1e-12);
        never.countDown();
    }

    @Test
    void whatAnOpenRunMayCostIsHeldAgainstTheBudgetAfterARestart() {
        var first = process((method, path, body) -> {
            if (path.equals("/v1/run")) throw new UncheckedIOException(new IOException("connection reset"));
            return null;
        }).build();
        failure(first.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));

        // Monid cannot be asked yet, so the lost request stays open, and what it may cost stays held.
        var second = process((method, path, body) -> null).sessionBudget(0.0003).build();
        assertEquals(0.0003 - 0.000175, second.availableUsd(), 1e-12);
        MonidException refused = failure(second.run("crawl4ai", REVIEWS, Map.of("place", "Rome")));
        assertEquals("COST_LIMIT", refused.errorCode());
        assertEquals(1, count("POST /v1/run"));
    }

    @Test
    void theJournalHoldsNeitherTheInputNorTheKeyAndForgetsOldLines() throws IOException {
        var first = process((method, path, body) -> {
            if (path.equals("/v1/run")) throw new UncheckedIOException(new IOException("connection reset"));
            return null;
        }).build();
        failure(first.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
        String journal = Files.readString(dir.resolve(MonidJournal.FILE), StandardCharsets.UTF_8);
        assertTrue(journal.contains("\"op\":\"send\""), journal);
        assertFalse(journal.contains(PLACE), journal);
        assertFalse(journal.contains("journal-test-key"), journal);
        assertFalse(journal.contains("Bearer"), journal);

        // Two days on, the open line is too old to look for, and the file is rewritten empty.
        Clock later = Clock.fixed(Instant.now().plus(Duration.ofDays(2)), ZoneOffset.UTC);
        var second = process((method, path, body) -> null).clock(later).build();
        assertEquals(0, second.openFromBefore());
        assertFalse(Files.exists(dir.resolve(MonidJournal.FILE)));
    }

    @Test
    void aTornLastLineIsSkipped() throws IOException {
        Files.writeString(dir.resolve(MonidJournal.FILE), "{\"op\":\"send\",\"key\":\"crawl4ai /google/maps-reviews ab\",\"provider\":\"crawl4ai\","
                + "\"endpoint\":\"/google/maps-reviews\",\"match\":\"x\",\"cap\":0.0002,\"at\":\"" + Instant.now() + "\"}\n{\"op\":\"do");
        var provider = process((method, path, body) -> null).build();
        assertEquals(1, provider.openFromBefore());
    }
}
