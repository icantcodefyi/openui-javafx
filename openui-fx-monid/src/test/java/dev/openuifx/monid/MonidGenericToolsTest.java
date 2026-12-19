package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** The generic tools against replies recorded from the real Monid API. */
class MonidGenericToolsTest {
    private static final String REVIEWS = "/google/maps-reviews";
    private static final String PLACE = "ChIJ3S-JXmauEmsRUcIaWtf4MzE";

    /** Requests seen by a replay, as {@code METHOD path body}. */
    private final List<String> seen = Collections.synchronizedList(new ArrayList<>());

    private MonidReplay recorded(MonidReplay.Resolver run) {
        return new MonidReplay((method, path, body) -> {
            seen.add(method + " " + path + " " + MonidJson.encode(body));
            return switch (path) {
                case "/v1/discover" -> fixture("discover-google-maps-reviews.json");
                case "/v1/inspect" -> REVIEWS.equals(body.get("endpoint")) ? fixture("inspect-crawl4ai-maps-reviews.json")
                        : "/google/maps-places".equals(body.get("endpoint")) ? fixture("inspect-crawl4ai-maps-places.json") : null;
                case "/v1/wallet/balance" -> "{\"balance\":{\"value\":0.99973,\"currency\":\"USD\"},\"held\":{\"value\":0.0001,\"currency\":\"USD\"}}";
                default -> run.answer(method, path, body);
            };
        });
    }

    private MonidToolProvider.Builder provider(MonidReplay.Resolver run) {
        return MonidToolProvider.builder("test-key").httpClient(recorded(run))
                .receiptExecutor(Runnable::run).pollInterval(Duration.ofMillis(1));
    }

    private long posts(String path) {
        return seen.stream().filter(s -> s.startsWith("POST " + path + " ")).count();
    }

    @Test
    @SuppressWarnings("unchecked")
    void discoverListsEndpointsWithPricesAndHidesOnesOverTheCap() {
        var monid = provider((m, p, b) -> null).maxCost(0.002).build();
        var result = (Map<String, Object>) monid.call("monid_discover", Map.of("query", "google maps reviews", "limit", 8.0)).join();
        assertTrue(seen.get(0).contains("\"limit\":8"), seen.get(0));
        assertTrue(seen.get(0).contains("\"readonly\":true"), seen.get(0));
        var rows = (List<Map<String, Object>>) result.get("rows");
        // serpapi charges $0.015 a call, above this provider's cap of $0.002.
        assertEquals(1, result.get("hidden"));
        assertEquals(7, rows.size());
        assertTrue(rows.stream().noneMatch(r -> "serpapi".equals(r.get("provider"))));
        var crawl = rows.stream().filter(r -> REVIEWS.equals(r.get("endpoint")) && "crawl4ai".equals(r.get("provider"))).findFirst().orElseThrow();
        assertEquals("$0.00014 per call", crawl.get("price"));
        assertEquals(0.00014, (Double) crawl.get("priceUsd"), 1e-12);
        assertEquals("stable", crawl.get("status"));
        var apify = rows.stream().filter(r -> "apify".equals(r.get("provider"))).findFirst().orElseThrow();
        assertEquals("$0.0002 per result + $0.00005 per call", apify.get("price"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void withoutACapACallMayUseWhatTheBudgetHasLeft() {
        String serpapi = "{\"provider\":\"serpapi\",\"endpoint\":\"/google/maps-reviews\",\"price\":{\"type\":\"PER_CALL\","
                + "\"amount\":{\"value\":0.015,\"currency\":\"USD\"}},\"input\":{\"body\":{\"type\":\"object\","
                + "\"properties\":{\"place\":{\"type\":\"string\"}},\"required\":[\"place\"]}}}";
        String billed = fixture("run-crawl4ai-maps-reviews.json").replace("\"value\": 140", "\"value\": 15000")
                .replace("\"value\":140", "\"value\":15000");
        var monid = MonidToolProvider.builder("test-key").receiptExecutor(Runnable::run).sessionBudget(0.02)
                .httpClient(new MonidReplay((method, path, body) -> {
                    seen.add(method + " " + path + " " + MonidJson.encode(body));
                    return switch (path) {
                        case "/v1/discover" -> fixture("discover-google-maps-reviews.json");
                        case "/v1/inspect" -> "serpapi".equals(body.get("provider")) ? serpapi : null;
                        case "/v1/run" -> billed;
                        default -> null;
                    };
                })).build();
        assertFalse(monid.hasCallCap());
        assertEquals(0.02, monid.maxCost(), 1e-12);
        // serpapi's $0.015 endpoint is not hidden: the budget can pay for it.
        var found = (Map<String, Object>) monid.call("monid_discover", Map.of("query", "google maps reviews")).join();
        assertEquals(0, found.get("hidden"));
        assertTrue(((List<Map<String, Object>>) found.get("rows")).stream().anyMatch(r -> "serpapi".equals(r.get("provider"))));

        monid.run("serpapi", "/google/maps-reviews", Map.of("place", "Rome")).join();
        String sent = seen.stream().filter(x -> x.startsWith("POST /v1/run ")).findFirst().orElseThrow();
        assertEquals(0.01875, ((Number) MonidJson.parseObject(sent.substring(sent.indexOf('{'))).get("maxCost")).doubleValue(), 1e-12);
        // A second call would take the session past its $0.02 budget, which stays the hard limit.
        MonidException refused = failure(monid.run("serpapi", "/google/maps-reviews", Map.of("place", "Paris")));
        assertEquals("COST_LIMIT", refused.errorCode());
        assertTrue(refused.getMessage().contains("past its budget"), refused.getMessage());
        assertEquals(1, posts("/v1/run"));
    }

    @Test
    void runListenersSeeEachRunPricedBeforeItIsSentThenSettled() {
        var events = Collections.synchronizedList(new ArrayList<MonidRunEvent>());
        var monid = provider((m, p, b) -> {
            if ("/v1/run".equals(p)) {
                // Priced and reported before the request leaves.
                assertEquals(MonidRunEvent.Kind.PRICED, events.get(events.size() - 1).kind());
                return fixture("run-crawl4ai-maps-reviews.json");
            }
            return null;
        }).maxCost(0.0001).build();
        monid.addRunListener(events::add);
        failure(monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
        assertEquals(MonidRunEvent.Kind.REFUSED, events.get(0).kind());
        assertTrue(events.get(0).message().contains("per-call cap"));

        var open = provider((m, p, b) -> "/v1/run".equals(p) ? fixture("run-crawl4ai-maps-reviews.json") : null).build();
        events.clear();
        open.addRunListener(events::add);
        open.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        open.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals(List.of(MonidRunEvent.Kind.PRICED, MonidRunEvent.Kind.FINISHED, MonidRunEvent.Kind.FINISHED),
                events.stream().map(MonidRunEvent::kind).toList());
        MonidRunEvent priced = events.get(0);
        assertEquals("$0.00014", priced.quoteText());
        assertEquals(0.000175, priced.capUsd(), 1e-12);
        assertEquals(priced.id(), events.get(1).id());
        assertEquals(0.00014, events.get(1).receipt().costUsd(), 1e-12);
        // The second came from the cache: finished at once, for nothing.
        assertTrue(events.get(2).receipt().cached());
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectReadsFieldsFromTheInputSchema() {
        var monid = provider((m, p, b) -> null).build();
        var result = (Map<String, Object>) monid.call("monid_inspect", Map.of("provider", "crawl4ai", "endpoint", REVIEWS)).join();
        assertEquals("$0.00014 per call", result.get("price"));
        assertEquals(7866L, result.get("p50Ms"));
        var fields = (List<Map<String, Object>>) result.get("fields");
        var place = fields.stream().filter(f -> "place".equals(f.get("name"))).findFirst().orElseThrow();
        assertEquals(true, place.get("required"));
        assertEquals("string", place.get("type"));
        assertEquals("body", place.get("in"));
        var limit = fields.stream().filter(f -> "limit".equals(f.get("name"))).findFirst().orElseThrow();
        assertEquals("integer", limit.get("type"));
        assertEquals(100.0, limit.get("maximum"));
        var sort = fields.stream().filter(f -> "sort".equals(f.get("name"))).findFirst().orElseThrow();
        assertEquals(List.of("relevant", "newest"), sort.get("options"));
        // Inspections are free and kept: a second call does not reach Monid.
        monid.inspect("crawl4ai", REVIEWS).join();
        assertEquals(1, posts("/v1/inspect"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void runFlattensRowsAndReportsTheBilledCostOnAReceipt() {
        var monid = provider((m, p, b) -> "/v1/run".equals(p) ? fixture("run-crawl4ai-maps-reviews.json") : null).build();
        var receipts = new ArrayList<MonidReceipt>();
        monid.addReceiptListener(receipts::add);
        var args = Map.<String, Object>of("provider", "crawl4ai", "endpoint", REVIEWS, "input", Map.of("place", PLACE, "limit", 5.0));
        var result = (Map<String, Object>) monid.call("monid_run", args).join();

        String sent = seen.stream().filter(s -> s.startsWith("POST /v1/run ")).findFirst().orElseThrow();
        assertTrue(sent.contains("\"place\":\"" + PLACE + "\""), sent);
        assertTrue(sent.contains("\"limit\":5,") || sent.contains("\"limit\":5}"), "limit must encode as a JSON integer: " + sent);
        // maxCost is the $0.00014 price with a quarter for headroom, not a fixed cap.
        assertEquals(0.000175, ((Number) MonidJson.parseObject(sent.substring(sent.indexOf('{'))).get("maxCost")).doubleValue(), 1e-12);

        var rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(5, rows.size());
        assertEquals(5, result.get("count"));
        assertEquals("Reviewer 1", rows.get(0).get("author_name"));
        assertEquals(5L, ((Number) rows.get(0).get("rating")).longValue());
        assertEquals("$0.00014", result.get("cost"));

        // The cost comes from billing.reportedCost (140 micro-dollars), and the estimate from the price check.
        assertEquals(1, receipts.size());
        MonidReceipt receipt = receipts.get(0);
        assertEquals(0.00014, receipt.costUsd(), 1e-12);
        assertEquals(0.00014, receipt.estimateUsd(), 1e-12);
        assertEquals("01MA5ATDQW1AB2VDKY0A1FKPHD", receipt.runId());
        assertEquals("COMPLETED", receipt.status());
        assertFalse(receipt.cached());
        var bound = (Map<String, Object>) result.get("receipt");
        assertEquals("$0.00014", bound.get("cost"));
        assertEquals("01MA5ATDQW1AB2VDKY0A1FKPHD", bound.get("runId"));
        assertEquals(0.00014, monid.spentUsd(), 1e-12);

        // The same call again is served from the cache, at no cost, with its own receipt.
        var again = (Map<String, Object>) monid.call("monid_run", args).join();
        assertEquals(1, posts("/v1/run"));
        assertEquals(2, receipts.size());
        assertTrue(receipts.get(1).cached());
        assertEquals(0, receipts.get(1).costUsd());
        assertEquals(true, ((Map<String, Object>) again.get("receipt")).get("cached"));
        assertEquals(0.00014, monid.spentUsd(), 1e-12);
    }

    @Test
    @SuppressWarnings("unchecked")
    void pollsAnAcceptedRunUntilItCompletes() {
        var polls = new AtomicInteger();
        var monid = provider((method, path, body) -> {
            if (path.equals("/v1/run")) return "{\"runId\":\"RUN1\",\"status\":\"RUNNING\"}";
            if (path.equals("/v1/runs/RUN1")) {
                return polls.incrementAndGet() < 3 ? "{\"runId\":\"RUN1\",\"status\":\"RUNNING\"}"
                        : fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN1");
            }
            return null;
        }).build();
        var result = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals(3, polls.get());
        assertEquals("RUN1", result.get("runId"));
        assertEquals(5, ((List<?>) result.get("rows")).size());
    }

    @Test
    void aRunStillRunningAfterTheTimeoutIsResumedNotPaidForTwice() {
        var done = new AtomicInteger();
        var monid = provider((method, path, body) -> {
            if (path.equals("/v1/run")) return "{\"runId\":\"RUN2\",\"status\":\"RUNNING\"}";
            if (path.equals("/v1/runs/RUN2")) {
                return done.get() == 0 ? "{\"runId\":\"RUN2\",\"status\":\"RUNNING\"}"
                        : fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN2");
            }
            return null;
        }).runTimeout(Duration.ofMillis(3)).build();
        MonidException timeout = failure(monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
        assertEquals("TIMEOUT", timeout.errorCode());
        assertTrue(timeout.getMessage().contains("RUN2"));
        done.set(1);
        var result = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals("RUN2", result.get("runId"));
        assertEquals(1, posts("/v1/run"));
        assertEquals(0.00014, monid.spentUsd(), 1e-12);
    }

    @Test
    void aFailedStatusCheckKeepsTheRunSoARetryDoesNotPayTwice() {
        var reachable = new AtomicInteger();
        var monid = provider((method, path, body) -> {
            if (path.equals("/v1/run")) return "{\"runId\":\"RUN4\",\"status\":\"RUNNING\"}";
            if (path.equals("/v1/runs/RUN4")) {
                return reachable.get() == 0 ? null
                        : fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN4");
            }
            return null;
        }).build();
        MonidException lost = failure(monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
        assertEquals("RUN_PENDING", lost.errorCode());
        assertTrue(lost.getMessage().contains("RUN4"));
        reachable.set(1);
        var result = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals("RUN4", result.get("runId"));
        assertEquals(1, posts("/v1/run"));
    }

    @Test
    void aPostLostInTransitIsFoundBeforePayingAgain() {
        var monid = provider((method, path, body) -> switch (path) {
            case "/v1/run" -> throw new UncheckedIOException(new IOException("connection reset"));
            case "/v1/runs" -> "{\"items\":[{\"runId\":\"RUN5\",\"provider\":\"crawl4ai\",\"endpoint\":\"" + REVIEWS
                    + "\",\"status\":\"RUNNING\",\"createdAt\":\"" + java.time.Instant.now() + "\"}]}";
            // Monid's run record carries the input it was started with.
            case "/v1/runs/RUN5" -> withInput(fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN5"), PLACE);
            default -> null;
        }).build();
        assertEquals("TRANSPORT_ERROR", failure(monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE))).errorCode());
        var result = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        assertEquals("RUN5", result.get("runId"));
        assertEquals(1, posts("/v1/run"));
        assertEquals(0.00014, monid.spentUsd(), 1e-12);
    }

    @Test
    void aLostPostWithNoRunAtMonidIsSentAgain() {
        var attempts = new AtomicInteger();
        var monid = provider((method, path, body) -> switch (path) {
            case "/v1/run" -> {
                if (attempts.getAndIncrement() == 0) throw new UncheckedIOException(new IOException("connection refused"));
                yield fixture("run-crawl4ai-maps-reviews.json");
            }
            case "/v1/runs" -> "{\"items\":[]}";
            default -> null;
        }).build();
        failure(monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
        assertEquals(5, ((List<?>) monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join().get("rows")).size());
        assertEquals(2, posts("/v1/run"));
    }

    @Test
    void aLostPostNeverAdoptsARunStartedWithOtherInput() {
        var posted = new AtomicInteger();
        var monid = provider((method, path, body) -> switch (path) {
            case "/v1/run" -> {
                if (posted.getAndIncrement() == 0) throw new UncheckedIOException(new IOException("connection reset"));
                yield fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN_ROME");
            }
            // The only run of this endpoint in the window is another call's: Paris, not Rome.
            case "/v1/runs" -> "{\"items\":[{\"runId\":\"RUN_PARIS\",\"provider\":\"crawl4ai\",\"endpoint\":\"" + REVIEWS
                    + "\",\"status\":\"COMPLETED\",\"createdAt\":\"" + java.time.Instant.now() + "\"}]}";
            case "/v1/runs/RUN_PARIS" -> withInput(fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN_PARIS"), "Paris");
            default -> null;
        }).build();
        failure(monid.run("crawl4ai", REVIEWS, Map.of("place", "Rome")));
        var rome = monid.run("crawl4ai", REVIEWS, Map.of("place", "Rome")).join();
        // Paris's run was read and ruled out by its input, so Rome was sent again and got its own run.
        assertEquals("RUN_ROME", rome.get("runId"));
        assertEquals(2, posts("/v1/run"));
        assertTrue(seen.contains("GET /v1/runs/RUN_PARIS {}"), seen.toString());
    }

    @Test
    void aLostPostWhoseCandidateCannotBeCheckedFailsWithoutPayingAgain() {
        var monid = provider((method, path, body) -> switch (path) {
            case "/v1/run" -> throw new UncheckedIOException(new IOException("connection reset"));
            case "/v1/runs" -> "{\"items\":[{\"runId\":\"RUN_MAYBE\",\"provider\":\"crawl4ai\",\"endpoint\":\"" + REVIEWS
                    + "\",\"status\":\"RUNNING\",\"createdAt\":\"" + java.time.Instant.now() + "\"}]}";
            // The record cannot be read, so its input cannot be compared.
            default -> null;
        }).build();
        failure(monid.run("crawl4ai", REVIEWS, Map.of("place", "Rome")));
        MonidException unverified = failure(monid.run("crawl4ai", REVIEWS, Map.of("place", "Rome")));
        assertEquals("RUN_UNVERIFIED", unverified.errorCode());
        assertTrue(unverified.getMessage().contains("RUN_MAYBE"), unverified.getMessage());
        assertEquals(1, posts("/v1/run"));
        // Asked again, it still checks first rather than resending.
        assertEquals("RUN_UNVERIFIED", failure(monid.run("crawl4ai", REVIEWS, Map.of("place", "Rome"))).errorCode());
        assertEquals(1, posts("/v1/run"));
    }

    @Test
    void aRetryWhileACancelledRunIsStoppingWaitsAndStaysInTheBudget() throws Exception {
        var stopAnswered = new java.util.concurrent.CountDownLatch(1);
        var stopped = new java.util.concurrent.atomic.AtomicBoolean();
        var started = new AtomicInteger();
        // A budget for one run at $0.00014, not two.
        var monid = MonidToolProvider.builder("k").receiptExecutor(Runnable::run).pollInterval(Duration.ofMillis(5))
                .sessionBudget(0.0002)
                .httpClient(new MonidReplay((method, path, body) -> {
                    seen.add(method + " " + path + " " + MonidJson.encode(body));
                    if (path.equals("/v1/inspect")) return fixture("inspect-crawl4ai-maps-reviews.json");
                    if (path.equals("/v1/run")) return "{\"runId\":\"RUN7_" + started.incrementAndGet() + "\",\"status\":\"RUNNING\"}";
                    if (path.equals("/v1/runs/RUN7_1/stop")) {
                        await(stopAnswered);
                        stopped.set(true);
                        return "{\"runId\":\"RUN7_1\",\"status\":\"STOPPING\"}";
                    }
                    if (path.startsWith("/v1/runs/RUN7_")) {
                        return stopped.get() ? "{\"runId\":\"RUN7_1\",\"status\":\"STOPPED\",\"billing\":{\"reportedCost\":{\"value\":140,\"unit\":\"MICRO_DOLLAR\"}}}"
                                : "{\"runId\":\"RUN7_1\",\"status\":\"RUNNING\"}";
                    }
                    return null;
                }, Duration.ofMillis(1))).build();
        var first = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        for (int i = 0; i < 200 && posts("/v1/run") == 0; i++) Thread.sleep(5);
        Thread.sleep(20);
        first.cancel(true);
        // Retried before Monid has answered the stop: it waits, and starts nothing.
        var retry = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        Thread.sleep(60);
        assertFalse(retry.isDone());
        assertEquals(1, posts("/v1/run"));
        stopAnswered.countDown();
        // The stopped run cost its full price, so a second run would pass the budget.
        MonidException refused = assertInstanceOf(MonidException.class,
                assertThrows(java.util.concurrent.ExecutionException.class, () -> retry.get(5, java.util.concurrent.TimeUnit.SECONDS)).getCause());
        assertEquals("COST_LIMIT", refused.errorCode());
        assertEquals(1, posts("/v1/run"));
        assertEquals(0.00014, monid.spentUsd(), 1e-12);
        assertTrue(monid.spentUsd() <= monid.sessionBudget());
    }

    @Test
    void cancellingWhileTheEndpointIsReadSendsNothingAndFreesTheReservation() throws Exception {
        var inspected = new java.util.concurrent.CountDownLatch(1);
        var monid = MonidToolProvider.builder("k").receiptExecutor(Runnable::run).sessionBudget(0.0002)
                .httpClient(new MonidReplay((method, path, body) -> {
                    seen.add(method + " " + path + " " + MonidJson.encode(body));
                    if (path.equals("/v1/inspect")) {
                        await(inspected);
                        return fixture("inspect-crawl4ai-maps-reviews.json");
                    }
                    return path.equals("/v1/run") ? fixture("run-crawl4ai-maps-reviews.json") : null;
                }, Duration.ofMillis(1))).build();
        var cancelled = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        Thread.sleep(20);
        cancelled.cancel(true);
        inspected.countDown();
        Thread.sleep(60);
        assertEquals(0, posts("/v1/run"));
        assertEquals(0, monid.spentUsd());
        // Nothing stays reserved: the budget still has room for the one run it allows.
        var result = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(5, ((List<?>) result.get("rows")).size());
        assertEquals(1, posts("/v1/run"));
    }

    @Test
    void oneCallerCancellingLeavesAnotherOnTheSameRun() throws Exception {
        var finished = new java.util.concurrent.atomic.AtomicBoolean();
        var monid = MonidToolProvider.builder("k").receiptExecutor(Runnable::run).pollInterval(Duration.ofMillis(10))
                .httpClient(recorded((method, path, body) -> switch (path) {
                    case "/v1/run" -> "{\"runId\":\"RUN8\",\"status\":\"RUNNING\"}";
                    case "/v1/runs/RUN8" -> finished.get()
                            ? fixture("run-crawl4ai-maps-reviews.json").replace("01MA5ATDQW1AB2VDKY0A1FKPHD", "RUN8")
                            : "{\"runId\":\"RUN8\",\"status\":\"RUNNING\"}";
                    default -> null;
                })).build();
        var leaving = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        var staying = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        assertNotSame(leaving, staying);
        Thread.sleep(30);
        leaving.cancel(true);
        Thread.sleep(30);
        assertFalse(staying.isDone());
        assertEquals(0, posts("/v1/runs/RUN8/stop"));
        finished.set(true);
        assertEquals("RUN8", staying.get(5, java.util.concurrent.TimeUnit.SECONDS).get("runId"));
        assertEquals(1, posts("/v1/run"));
        assertEquals(0, posts("/v1/runs/RUN8/stop"));
    }

    @Test
    void callsAtOnceNeverSendMoreMaxCostThanTheBudgetHolds() throws Exception {
        var self = new java.util.concurrent.atomic.AtomicReference<MonidToolProvider>();
        var bothSent = new java.util.concurrent.CountDownLatch(2);
        var inFlight = new java.util.concurrent.atomic.DoubleAdder();
        var worst = new java.util.concurrent.atomic.AtomicReference<Double>(0.0);
        var monid = provider((method, path, body) -> {
            if (!path.equals("/v1/run")) return null;
            double cap = ((Number) body.get("maxCost")).doubleValue();
            inFlight.add(cap);
            // Monid may bill up to every in-flight run's maxCost on top of what is already spent.
            worst.accumulateAndGet(self.get().spentUsd() + inFlight.sum(), Math::max);
            bothSent.countDown();
            try { bothSent.await(300, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            inFlight.add(-cap);
            return fixture("run-crawl4ai-maps-reviews.json");
        }).sessionBudget(0.0003).build();
        self.set(monid);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
            var second = pool.submit(() -> monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE + "x")));
            for (var call : List.of(first, second)) {
                try { call.get().join(); } catch (CompletionException e) { assertEquals("COST_LIMIT", ((MonidException) e.getCause()).errorCode()); }
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(posts("/v1/run") >= 1);
        assertTrue(worst.get() <= 0.0003 + 1e-12, "worst case " + worst.get());
        assertTrue(monid.spentUsd() <= 0.0003 + 1e-12);
    }

    @Test
    void identicalCallsAtOnceShareOnePaidRun() throws Exception {
        var monid = provider((method, path, body) -> path.equals("/v1/run")
                ? fixture("run-crawl4ai-maps-reviews.json") : null).build();
        int callers = 16;
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(callers);
        try {
            List<java.util.concurrent.Future<CompletableFuture<Map<String, Object>>>> calls = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                calls.add(pool.submit(() -> {
                    start.await();
                    return monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
                }));
            }
            start.countDown();
            for (var call : calls) call.get().join();
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, posts("/v1/run"));
    }

    @Test
    void cancellingStopsTheRunAtMonidAndRecordsWhatItCost() throws Exception {
        var stopped = new java.util.concurrent.atomic.AtomicBoolean();
        var monid = MonidToolProvider.builder("k").receiptExecutor(Runnable::run).pollInterval(Duration.ofMillis(20))
                .httpClient(recorded((method, path, body) -> switch (path) {
                    case "/v1/run" -> "{\"runId\":\"RUN6\",\"status\":\"RUNNING\"}";
                    case "/v1/runs/RUN6/stop" -> {
                        stopped.set(true);
                        yield "{\"runId\":\"RUN6\",\"status\":\"STOPPED\"}";
                    }
                    case "/v1/runs/RUN6" -> stopped.get()
                            ? "{\"runId\":\"RUN6\",\"status\":\"STOPPED\",\"billing\":{\"reportedCost\":{\"value\":20,\"unit\":\"MICRO_DOLLAR\"}}}"
                            : "{\"runId\":\"RUN6\",\"status\":\"RUNNING\"}";
                    default -> null;
                })).build();
        var pending = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        Thread.sleep(60);
        pending.cancel(true);
        for (int i = 0; i < 50 && monid.receipts().isEmpty(); i++) Thread.sleep(10);
        assertTrue(stopped.get());
        MonidReceipt receipt = monid.receipts().get(0);
        assertEquals("STOPPED", receipt.status());
        assertEquals("RUN6", receipt.runId());
        assertEquals(0.00002, monid.spentUsd(), 1e-12);
    }

    @Test
    void cancellingStopsPolling() throws Exception {
        var stopped = new java.util.concurrent.atomic.AtomicBoolean();
        var monid = MonidToolProvider.builder("k").receiptExecutor(Runnable::run).pollInterval(Duration.ofMillis(20))
                .httpClient(recorded((method, path, body) -> {
                    if (path.equals("/v1/runs/RUN3/stop")) stopped.set(true);
                    return path.startsWith("/v1/run")
                            ? "{\"runId\":\"RUN3\",\"status\":\"" + (stopped.get() ? "STOPPED" : "RUNNING") + "\"}" : null;
                })).build();
        var pending = monid.run("crawl4ai", REVIEWS, Map.of("place", PLACE));
        // Wait for real polling rather than a fixed time, so a slow CI machine cannot cancel first.
        for (int i = 0; i < 500 && seen.stream().filter(s -> s.startsWith("GET /v1/runs/RUN3")).count() < 2; i++) Thread.sleep(10);
        pending.cancel(true);
        for (int i = 0; i < 500 && monid.receipts().isEmpty(); i++) Thread.sleep(10);
        assertFalse(monid.receipts().isEmpty(), "the stopped run should leave a receipt");
        long before = seen.stream().filter(s -> s.startsWith("GET /v1/runs/RUN3")).count();
        Thread.sleep(80);
        assertEquals(before, seen.stream().filter(s -> s.startsWith("GET /v1/runs/RUN3")).count());
        assertTrue(before >= 2);
    }

    @Test
    void refusesRunsOverTheCapOpenEndedOrPastTheBudget() {
        var runs = new AtomicInteger();
        MonidReplay.Resolver ok = (method, path, body) -> {
            runs.incrementAndGet();
            return fixture("run-crawl4ai-maps-reviews.json");
        };
        // Over the per-call cap.
        var capped = provider(ok).maxCost(0.0001).build();
        MonidException overCap = failure(capped.run("crawl4ai", REVIEWS, Map.of("place", PLACE)));
        assertEquals("COST_LIMIT", overCap.errorCode());
        assertTrue(overCap.getMessage().contains("$0.00014"), overCap.getMessage());
        assertTrue(overCap.getMessage().contains("$0.0001"), overCap.getMessage());
        assertEquals(0, runs.get());

        // Past the session budget: the first run fits, the second does not.
        var budgeted = provider(ok).sessionBudget(0.0002).build();
        budgeted.run("crawl4ai", REVIEWS, Map.of("place", PLACE)).join();
        MonidException overBudget = failure(budgeted.run("crawl4ai", REVIEWS, Map.of("place", PLACE, "limit", 3.0)));
        assertEquals("COST_LIMIT", overBudget.errorCode());
        assertTrue(overBudget.getMessage().contains("budget"), overBudget.getMessage());
        assertEquals(1, runs.get());

        // An open-ended per-result price with no count anywhere.
        var openEnded = MonidToolProvider.builder("k").receiptExecutor(Runnable::run).httpClient(new MonidReplay((m, p, b) ->
                p.equals("/v1/inspect") ? "{\"provider\":\"x\",\"endpoint\":\"/y\",\"input\":{\"body\":{\"properties\":{\"q\":{\"type\":\"string\"}}}},"
                        + "\"price\":{\"type\":\"PER_RESULT\",\"amount\":{\"value\":0.0001,\"currency\":\"USD\"}}}" : ok.answer(m, p, b))).build();
        MonidException open = failure(openEnded.run("x", "/y", Map.of("q", "coffee")));
        assertEquals("COST_LIMIT", open.errorCode());
        assertTrue(open.getMessage().contains("open-ended"), open.getMessage());
        assertEquals(1, runs.get());
    }

    @Test
    void pricesEveryTypeAndSaysWhetherTheFigureIsExact() {
        var perCall = MonidJson.parseObject("{\"type\":\"PER_CALL\",\"amount\":{\"value\":0.00014,\"currency\":\"USD\"}}");
        assertEquals(new MonidPricing.Quote(0.00014, true), MonidPricing.quote(perCall, Map.of(), Map.of()));
        assertEquals("$0.00014 exact", MonidPricing.quote(perCall, Map.of(), Map.of()).label());

        var perResult = MonidJson.parseObject("{\"type\":\"PER_RESULT\",\"amount\":{\"value\":0.0002,\"currency\":\"USD\"},\"flatFee\":{\"value\":5e-05,\"currency\":\"USD\"}}");
        var tenResults = MonidPricing.quote(perResult, Map.of("maxItems", 10), Map.of());
        assertEquals(0.00205, tenResults.usd(), 1e-12);
        assertFalse(tenResults.exact());
        assertEquals(0.00105, MonidPricing.quote(perResult, Map.of(), Map.of("limit", 5)).usd(), 1e-12);
        assertNull(MonidPricing.quote(perResult, Map.of(), Map.of()).usd());

        var tiered = MonidJson.parseObject(fixture("inspect-crawl4ai-maps-places.json")).get("price");
        assertEquals(new MonidPricing.Quote(0.00013, true), MonidPricing.quote(tiered, Map.of("query", "coffee"), Map.of()));
        // Billed live as $0.00086: the default and the price tier add up.
        assertEquals(0.00086, MonidPricing.quote(tiered, Map.of("price", true), Map.of()).usd(), 1e-12);
        var model = MonidJson.parseObject("{\"type\":\"TIERED\",\"amount\":{\"value\":0.1},\"tiers\":["
                + "{\"when\":{\"model\":\"h3\"},\"role\":\"primary\",\"price\":{\"type\":\"PER_CALL\",\"amount\":{\"value\":0.1}}},"
                + "{\"when\":{\"model\":\"h35\"},\"role\":\"primary\",\"price\":{\"type\":\"PER_CALL\",\"amount\":{\"value\":0.3}}},"
                + "{\"when\":{\"texture\":true},\"price\":{\"type\":\"PER_CALL\",\"amount\":{\"value\":0.1}}}]}");
        assertEquals(new MonidPricing.Quote(0.4, true), MonidPricing.quote(model, Map.of("model", "h35", "texture", true), Map.of()));
        assertEquals(new MonidPricing.Quote(0.1, true), MonidPricing.quote(model, Map.of(), Map.of("model", "h3")));
        assertEquals(new MonidPricing.Quote(0.1, false), MonidPricing.quote(model, Map.of(), Map.of()));
        var metered = MonidJson.parseObject("{\"type\":\"TIERED\",\"amount\":{\"value\":0.03},\"tiers\":["
                + "{\"label\":\"Output images\",\"selector\":{\"key\":\"usage.output_image_count\",\"in\":\"output\"},"
                + "\"role\":\"primary\",\"price\":{\"type\":\"PER_UNIT\",\"amount\":{\"value\":0.03}}}]}");
        assertNull(MonidPricing.quote(metered, Map.of(), Map.of()).usd());
        assertEquals("From $0.00013 per call", MonidPricing.label(tiered));

        var matrix = MonidJson.parseObject("{\"type\":\"PER_UNIT_MATRIX\",\"amount\":{\"value\":0.00085},\"variants\":["
                + "{\"when\":{\"route\":\"a\"},\"price\":{\"type\":\"PER_CALL\",\"amount\":{\"value\":0.00085}}},"
                + "{\"when\":{\"route\":\"b\"},\"price\":{\"type\":\"PER_CALL\",\"amount\":{\"value\":0.00089}}}]}");
        assertEquals(new MonidPricing.Quote(0.00089, false), MonidPricing.quote(matrix, Map.of(), Map.of()));
        assertEquals(new MonidPricing.Quote(0.00085, true), MonidPricing.quote(matrix, Map.of("route", "a"), Map.of()));
        assertEquals("$0.00085 to $0.00089 per call", MonidPricing.label(matrix));
        assertEquals("Free", MonidPricing.label(MonidJson.parseObject("{\"type\":\"PER_CALL\",\"amount\":{\"value\":0}}")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void quoteWalletAndErrors() {
        var monid = provider((m, p, b) -> null).build();
        var quote = monid.quote("crawl4ai", "/google/maps-places", Map.of("query", "coffee", "price", true)).join();
        assertEquals(0.00086, (Double) quote.get("usd"), 1e-12);
        assertEquals(true, quote.get("exact"));
        assertEquals(true, quote.get("allowed"));

        var wallet = (Map<String, Object>) monid.call("monid_wallet", Map.of()).join();
        assertEquals(0.99973, (Double) wallet.get("balance"), 1e-12);
        assertEquals(0.99963, (Double) wallet.get("available"), 1e-12);
        assertEquals("$0.99973", wallet.get("text"));
        assertTrue(seen.contains("GET /v1/wallet/balance {}"));

        assertEquals("NOT_FOUND", failure(monid.inspect("nobody", "/nothing")).errorCode());
        assertEquals("INVALID_ARGS", failure(monid.call("monid_run", Map.of("provider", "a", "endpoint", "/b", "input", "text"))).errorCode());
        assertEquals("INVALID_ARGS", failure(monid.call("monid_discover", Map.of())).errorCode());
        assertTrue(MonidToolProvider.supportedTools().containsAll(List.of("monid_discover", "monid_inspect", "monid_run", "monid_wallet")));
    }

    /** A recorded run reply with the input Monid stores for it: {@code {body: {place}}}. */
    private static String withInput(String run, String place) {
        return run.replaceFirst("\\{", "{\"input\":{\"body\":{\"place\":\"" + place + "\"}},");
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, java.util.concurrent.TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static MonidException failure(CompletableFuture<?> future) {
        CompletionException ex = assertThrows(CompletionException.class, future::join);
        return assertInstanceOf(MonidException.class, ex.getCause());
    }

    static String fixture(String name) {
        try (InputStream in = MonidGenericToolsTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
