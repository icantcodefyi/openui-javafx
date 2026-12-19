package dev.openuifx.monid;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static dev.openuifx.monid.MonidGenericToolsTest.fixture;
import static org.junit.jupiter.api.Assertions.*;

/** The panel and the schema form, headless, against recorded Monid replies. */
class MonidToolPanelTest {
    private final List<String> runs = Collections.synchronizedList(new ArrayList<>());

    @BeforeAll
    static void toolkit() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException already) {
            started.countDown();
        }
        assertTrue(started.await(30, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    private MonidToolProvider monid() {
        return MonidToolProvider.builder("test-key").maxCost(0.002).httpClient(new MonidReplay((method, path, body) -> switch (path) {
            case "/v1/discover" -> {
                assertEquals(true, body.get("readonly"));
                yield fixture("discover-google-maps-reviews.json");
            }
            case "/v1/inspect" -> "/google/maps-reviews".equals(body.get("endpoint"))
                    ? fixture("inspect-crawl4ai-maps-reviews.json") : fixture("inspect-crawl4ai-maps-places.json");
            case "/v1/wallet/balance" -> "{\"balance\":{\"value\":0.99973,\"currency\":\"USD\"},\"held\":{\"value\":0,\"currency\":\"USD\"}}";
            case "/v1/run" -> {
                runs.add(MonidJson.encode(body));
                yield fixture("run-crawl4ai-maps-reviews.json");
            }
            default -> null;
        })).build();
    }

    @Test
    void searchPickFillRunAndReadTheReceipt() throws Exception {
        var monid = monid();
        MonidToolPanel panel = onFx(() -> {
            var p = new MonidToolPanel(monid);
            new Scene(p, 1000, 900);
            return p;
        });

        join(onFx(() -> panel.search("google maps reviews")));
        onFx(() -> {
            var rows = panel.endpointTable().getItems();
            assertEquals(7, rows.size());
            // Sorted by price, cheapest first; the $0.015 endpoint is hidden as over the cap.
            var sorted = new ArrayList<>(panel.endpointTable().getItems());
            for (int i = 1; i < sorted.size(); i++) {
                assertTrue((Double) sorted.get(i - 1).get("priceUsd") <= (Double) sorted.get(i).get("priceUsd"));
            }
            return null;
        });

        join(onFx(() -> panel.select("crawl4ai", "/google/maps-reviews")));
        onFx(() -> {
            var form = panel.form();
            assertInstanceOf(TextField.class, form.control("place"));
            assertInstanceOf(Spinner.class, form.control("limit"));
            assertInstanceOf(ComboBox.class, form.control("sort"));
            assertEquals("$0.00014 exact", panel.priceLabel().getText());
            assertFalse(panel.runButton().isDisabled());
            return null;
        });

        // Run with the required place empty: refused by the form, nothing sent.
        CompletableFuture<?> invalid = onFx(panel::runSelected);
        assertTrue(invalid.isCompletedExceptionally());
        assertTrue(runs.isEmpty());
        onFx(() -> {
            assertTrue(panel.statusLabel().getText().contains("place is required"), panel.statusLabel().getText());
            ((TextField) panel.form().control("place")).setText("ChIJ3S-JXmauEmsRUcIaWtf4MzE");
            ((Spinner<?>) panel.form().control("limit")).getEditor().setText("5");
            assertTrue(panel.requestPreview().getText().contains("\"place\":\"ChIJ3S-JXmauEmsRUcIaWtf4MzE\""));
            assertTrue(panel.requestPreview().getText().contains("\"limit\":5"));
            return null;
        });

        join(onFx(panel::runSelected));
        assertEquals(1, runs.size());
        Thread.sleep(50);
        onFx(() -> {
            assertEquals(5, panel.resultTable().getItems().size());
            assertTrue(panel.resultTable().getColumns().stream().anyMatch(c -> c.getText().equals("author_name")));
            assertTrue(panel.resultTable().getColumns().stream().noneMatch(c -> c.getText().equals("review_id")));
            String receipt = panel.receiptLabel().getText();
            assertTrue(receipt.contains("billed $0.00014"), receipt);
            assertTrue(receipt.contains("estimated $0.00014"), receipt);
            assertTrue(receipt.contains("01MA5ATDQW1AB2VDKY0A1FKPHD"), receipt);
            return null;
        });
        join(onFx(panel::refreshWallet));
        Thread.sleep(50);
        onFx(() -> {
            assertTrue(panel.walletLabel().getText().startsWith("Wallet $0.99973"), panel.walletLabel().getText());
            return null;
        });
    }

    @Test
    void formMarksRequiredFieldsAndPricesTiersAsTheyChange() throws Exception {
        var monid = MonidToolProvider.builder("k").maxCost(0.0005).httpClient(new MonidReplay((m, p, b) ->
                fixture("inspect-crawl4ai-maps-places.json"))).build();
        MonidToolPanel panel = onFx(() -> new MonidToolPanel(monid));
        join(onFx(() -> panel.select("crawl4ai", "/google/maps-places")));
        onFx(() -> {
            var form = panel.form();
            assertEquals("$0.00013 exact", panel.priceLabel().getText());
            // Ticking price adds the $0.00073 tier to the $0.00013 base, over this provider's $0.0005 cap.
            ((CheckBox) form.control("price")).setSelected(true);
            assertEquals("$0.00086 exact, over the $0.0005 cap", panel.priceLabel().getText());
            assertTrue(panel.runButton().isDisabled());
            ((CheckBox) form.control("price")).setSelected(false);
            assertFalse(panel.runButton().isDisabled());

            ((Spinner<?>) form.control("limit")).getEditor().setText("500");
            List<String> errors = form.validate();
            assertTrue(errors.contains("query is required."), errors.toString());
            assertTrue(errors.contains("limit must be at most 100."), errors.toString());
            assertTrue(form.control("query").getPseudoClassStates().stream().anyMatch(c -> c.getPseudoClassName().equals("invalid")));
            ((TextField) form.control("query")).setText("coffee");
            ((Spinner<?>) form.control("limit")).getEditor().setText("8");
            assertTrue(form.validate().isEmpty());
            assertEquals(Map.of("body", Map.of("query", "coffee", "limit", 8L, "min_rating", 0L)), form.input());
            return null;
        });
    }

    @Test
    void aSlowInspectionForAnEarlierChoiceDoesNotReplaceTheCurrentOne() throws Exception {
        var slow = new CountDownLatch(1);
        var monid = MonidToolProvider.builder("k").httpClient(new MonidReplay((method, path, body) -> {
            if (!path.equals("/v1/inspect")) return null;
            if ("/google/maps-reviews".equals(body.get("endpoint"))) {
                try {
                    assertTrue(slow.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return fixture("inspect-crawl4ai-maps-reviews.json");
            }
            return fixture("inspect-crawl4ai-maps-places.json");
        }, java.time.Duration.ofMillis(1))).build();
        MonidToolPanel panel = onFx(() -> new MonidToolPanel(monid));
        join(onFx(() -> panel.select("crawl4ai", "/google/maps-places")));
        onFx(() -> {
            assertFalse(panel.runButton().isDisabled());
            return null;
        });
        // The slow endpoint is chosen: Run waits for its fields instead of running the last one.
        CompletableFuture<?> older = onFx(() -> panel.select("crawl4ai", "/google/maps-reviews"));
        onFx(() -> {
            assertTrue(panel.runButton().isDisabled());
            assertNull(panel.form());
            return null;
        });
        // Then the fast one again, before the slow reply is in.
        join(onFx(() -> panel.select("crawl4ai", "/google/maps-places")));
        slow.countDown();
        assertThrows(java.util.concurrent.CancellationException.class, () -> older.get(10, TimeUnit.SECONDS));
        Thread.sleep(50);
        onFx(() -> {
            assertNotNull(panel.form().control("query"), "the current endpoint's form stays");
            assertNull(panel.form().control("place"));
            assertFalse(panel.runButton().isDisabled());
            assertEquals("$0.00013 exact", panel.priceLabel().getText());
            return null;
        });
    }

    private static <T> T onFx(Supplier<T> work) throws Exception {
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Throwable>();
        var done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(work.get());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS));
        if (failure.get() instanceof Error e) throw e;
        if (failure.get() instanceof Exception e) throw e;
        return result.get();
    }

    private static void join(CompletableFuture<?> future) throws Exception {
        future.get(30, TimeUnit.SECONDS);
    }
}
