package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidReplay;
import dev.openuifx.monid.MonidToolPanel;
import dev.openuifx.monid.MonidToolProvider;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static dev.openuifx.examples.SheetUI.*;

/**
 * The Monid tools sheet: the native discover, inspect and run panel, an OpenUI program bound to
 * {@code monid_run}, and the wallet and receipts in the sidebar. Without {@code MONID_API_KEY}
 * every call is answered from replies recorded from the real API.
 */
final class MonidSheet {
    static final String QUERY = "google maps reviews";
    static final String PLACE = "ChIJ3S-JXmauEmsRUcIaWtf4MzE";
    private static final int MAX_RECEIPTS = 8;

    private final Playground app;
    private final MonidToolProvider monid;
    private final boolean replay;
    private final MonidToolPanel panel;
    private final String program = resource(MonidSheet.class, "monid/any-endpoint.openui");
    private final Label wallet = label("", "readout");
    private final Label spend = label("", "muted", "guide-copy");
    private final VBox receipts = new VBox(6);
    private final Label noReceipts = label("No runs yet", "muted", "guide-copy");
    private final VBox content;
    private OpenUIView generated;
    private CompletableFuture<?> primed;

    MonidSheet(Playground app, MonidToolProvider live) {
        this.app = app;
        this.replay = live == null;
        this.monid = live != null ? live : replayProvider();
        this.panel = new MonidToolPanel(monid);
        panel.lookupAll(".button").forEach(b -> b.getStyleClass().add("key"));
        panel.runButton().getStyleClass().add("primary");
        panel.lookupAll(".text-field").forEach(f -> f.getStyleClass().add("entry"));
        receipts.getChildren().add(noReceipts);
        // The sidebar shows the wallet, so the panel's own line is not needed here.
        panel.walletLabel().setVisible(false);
        panel.walletLabel().setManaged(false);
        monid.addReceiptListener(this::receipt);
        content = new VBox(16, style(new VBox(panel), "monid-card"));
        updateSpend();
        noReceipts.setWrapText(true);
    }

    /** A provider whose transport answers from the recorded replies, after a short pause. */
    static MonidToolProvider replayProvider() {
        var provider = new AtomicReference<MonidToolProvider>();
        var transport = new MonidReplay((method, path, body) -> switch (path) {
            case "/v1/discover" -> fixture(String.valueOf(body.get("query")).toLowerCase(Locale.ROOT).contains("review")
                    ? "discover-google-maps-reviews.json" : "discover-google-maps-places.json");
            case "/v1/inspect" -> switch (String.valueOf(body.get("endpoint"))) {
                case "/google/maps-reviews" -> fixture("inspect-crawl4ai-maps-reviews.json");
                case "/google/maps-places" -> fixture("inspect-crawl4ai-maps-places.json");
                default -> null;
            };
            case "/v1/run" -> switch (String.valueOf(body.get("endpoint"))) {
                case "/google/maps-reviews" -> fixture("run-crawl4ai-maps-reviews.json");
                case "/google/maps-places" -> fixture("run-crawl4ai-maps-places.json");
                default -> null;
            };
            // The recorded balance, less what this session has spent.
            case "/v1/wallet/balance" -> fixture("wallet.json").replace("0.99973",
                    String.format(Locale.ROOT, "%.6f", 0.99973 - provider.get().spentUsd()));
            default -> null;
        }, Duration.ofMillis(350));
        provider.set(MonidToolProvider.builder("replay").httpClient(transport).build());
        return provider.get();
    }

    private static String fixture(String name) {
        return resource(MonidSheet.class, "monid/" + name);
    }

    MonidToolProvider provider() { return monid; }
    MonidToolPanel panel() { return panel; }
    OpenUIView generated() { return generated; }
    boolean isReplay() { return replay; }
    VBox receiptStrip() { return receipts; }
    Label walletLabel() { return wallet; }

    /** The sidebar: wallet, session spend and the receipt strip. */
    VBox sidebar() {
        var walletBox = style(new VBox(6, wallet, spend), "inset");
        var receiptBox = style(new VBox(8, label("RECEIPTS", "micro", "muted"), receipts), "sidebar-guide");
        var copy = replay
                ? "Replaying calls recorded from the Monid API. Set MONID_API_KEY to run them live."
                : "Live. Runs are billed to your Monid wallet.";
        var note = label(copy, "muted", "guide-copy");
        note.setWrapText(true);
        note.setMaxWidth(188);
        return new VBox(0, walletBox, receiptBox, gap(), style(new VBox(note), "sidebar-guide"));
    }

    Node badge() {
        return label(replay ? "[ REPLAY ]" : "[ LIVE ]", "micro", replay ? "muted" : "ok-text");
    }

    Button refreshButton() {
        return button("Refresh wallet", "Read the wallet balance", () -> panel.refreshWallet().thenAccept(this::showWallet));
    }

    /** Puts the sheet on the plot. The first time, searches and opens the recorded endpoint. */
    void show(boolean dark) {
        if (generated == null) {
            generated = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            generated.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            generated.setToolProvider(monid);
            content.getChildren().add(generated);
            generated.push(program);
            generated.finish();
            generated.flush();
        }
        theme(dark);
        app.plot().content.getChildren().setAll(content);
        app.liveTitle("MONID", replay ? "RECORDED REPLAY" : "LIVE", program);
        if (primed == null) primed = prime();
    }

    void theme(boolean dark) {
        if (generated != null) generated.setDark(dark);
        // Table cells keep the colours they resolved first, as the catalog list does, so the theme is a pseudo-class.
        panel.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("graphite"), dark);
    }

    /** Searches, opens the Google Maps reviews endpoint and fills in the recorded place. */
    CompletableFuture<?> prime() {
        panel.refreshWallet().thenAccept(this::showWallet);
        return panel.search(QUERY)
                .thenCompose(found -> panel.select("crawl4ai", "/google/maps-reviews"))
                .thenAccept(info -> {
                    if (panel.form().control("place") instanceof TextField place) place.setText(PLACE);
                    if (panel.form().control("limit") instanceof javafx.scene.control.Spinner<?> limit) limit.getEditor().setText("5");
                    panel.lookupAll(".text-field").forEach(f -> {
                        if (!f.getStyleClass().contains("entry") && f instanceof TextInputControl) f.getStyleClass().add("entry");
                    });
                });
    }

    CompletableFuture<?> primed() { return primed; }

    private void receipt(MonidReceipt r) {
        receipts.getChildren().remove(noReceipts);
        String time = r.cached() ? "cached" : r.durationMs() < 1000 ? r.durationMs() + " ms" : String.format(Locale.ROOT, "%.1f s", r.durationMs() / 1000.0);
        var line = new VBox(1,
                label(r.costText() + "  " + time, "micro", "COMPLETED".equals(r.status()) ? "ok-text" : "signal"),
                label(r.provider() + " " + r.endpoint(), "muted", "guide-copy"));
        receipts.getChildren().add(0, line);
        if (receipts.getChildren().size() > MAX_RECEIPTS) receipts.getChildren().remove(MAX_RECEIPTS, receipts.getChildren().size());
        updateSpend();
        panel.refreshWallet().thenAccept(this::showWallet);
    }

    private void updateSpend() {
        spend.setText("Session " + money(monid.spentUsd()) + " of " + money(monid.sessionBudget())
                + "\nCap " + money(monid.maxCost()) + " a call");
    }

    private void showWallet(Map<String, Object> w) {
        javafx.application.Platform.runLater(() -> wallet.setText(String.valueOf(w.get("text"))));
    }

    private static String money(double usd) {
        return MonidReceipt.formatUsd(usd);
    }
}
