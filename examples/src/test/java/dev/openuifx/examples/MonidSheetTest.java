package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** The Monid tools sheet replays the whole flow without a key: discover, inspect, run, receipts. */
class MonidSheetTest {
    @BeforeAll
    static void toolkit() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException already) {
            started.countDown();
        }
        assertTrue(started.await(60, TimeUnit.SECONDS));
    }

    @Test
    void replaysDiscoverInspectAndRunsWithReceipts() throws Exception {
        var app = onFx(() -> new Playground(null));
        var scene = onFx(() -> {
            Scene s = app.scene(1380, 900);
            app.switchMode(Playground.Mode.MONID);
            return s;
        });
        MonidSheet sheet = onFx(app::monidSheet);
        assertTrue(sheet.isReplay());
        sheet.primed().get(30, TimeUnit.SECONDS);

        // The OpenUI program's two monid_run queries land, each with a receipt.
        await(() -> sheet.receiptStrip().getChildren().size() == 2);
        await(() -> {
            sheet.generated().flush();
            return sheet.generated().getQueryStatus().get("places") instanceof Map<?, ?> p
                    && p.get("rows") instanceof List<?> rows && rows.size() == 8;
        });
        onFx(() -> {
            var panel = sheet.panel();
            // Without a per-call cap, every match the session budget can pay for is listed.
            assertEquals(8, panel.endpointTable().getItems().size());
            assertEquals("crawl4ai  /google/maps-reviews", textOf(panel, ".monid-endpoint"));
            assertEquals(MonidSheet.PLACE, ((TextField) panel.form().control("place")).getText());
            assertEquals("$0.00014 exact", panel.priceLabel().getText());

            OpenUIView view = sheet.generated();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            assertNull(view.lookup(".openui-unknown-component"));
            @SuppressWarnings("unchecked")
            var places = (Map<String, Object>) view.getQueryStatus().get("places");
            assertEquals(8, ((List<?>) places.get("rows")).size());
            assertEquals("$0.00013", places.get("cost"));
            return null;
        });
        await(() -> {
            OpenUIView view = sheet.generated();
            view.flush();
            view.applyCss();
            return view.lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                    .anyMatch(l -> l.getText().contains("billed $0.00013"));
        });

        // The panel sends sort as well, so it is a second run with its own receipt.
        onFx(() -> sheet.panel().runSelected()).get(30, TimeUnit.SECONDS);
        await(() -> sheet.receiptStrip().getChildren().size() == 3);
        await(() -> sheet.walletLabel().getText().equals("$0.99932"));
        onFx(() -> {
            var panel = sheet.panel();
            assertEquals(5, panel.resultTable().getItems().size());
            assertTrue(panel.receiptLabel().getText().contains("billed $0.00014   estimated $0.00014"), panel.receiptLabel().getText());
            assertEquals(0.00041, sheet.provider().spentUsd(), 1e-12);
            scene.getRoot().applyCss();
            assertNotNull(scene.getRoot().lookup(".monid-panel"));
            return null;
        });
    }

    private static String textOf(Parent root, String selector) {
        Node node = root.lookup(selector);
        return node instanceof Label l ? l.getText() : null;
    }

    private static void await(Supplier<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < end) {
            if (onFx(condition)) return;
            Thread.sleep(40);
        }
        fail("Timed out waiting for the Monid sheet");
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
        assertTrue(done.await(60, TimeUnit.SECONDS));
        if (failure.get() instanceof Error e) throw e;
        if (failure.get() instanceof Exception e) throw e;
        return result.get();
    }
}
