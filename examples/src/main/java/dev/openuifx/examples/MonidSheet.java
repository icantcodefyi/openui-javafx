package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.OpenUIValues;
import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidReplay;
import dev.openuifx.monid.MonidToolPanel;
import dev.openuifx.monid.MonidToolProvider;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static dev.openuifx.examples.SheetUI.*;

/**
 * The Monid tools sheet: the native discover, inspect and run panel, OpenUI programs bound to
 * {@code monid_run}, one of them written by Gemini through Monid, and the wallet and receipts in
 * the sidebar. Without {@code MONID_API_KEY} every call is answered from replies recorded from the
 * real API: nine endpoints, listed in {@code monid/replay.json}.
 */
final class MonidSheet {
    static final String QUERY = "google maps reviews";
    static final String PLACE = "ChIJ3S-JXmauEmsRUcIaWtf4MzE";
    /** The request the recorded Gemini reply answered. A replay answers it whatever is asked, so it is fixed. */
    static final String GEMINI_PROMPT = "Morning briefing: the top Hacker News stories by score, the 7-day forecast for Sydney, and the top crypto coins by market cap.";
    private static final int MAX_RECEIPTS = 8;
    private static final PseudoClass ON = PseudoClass.getPseudoClass("on");

    /** The programs under the panel, by button label. The last one is written by the model. */
    enum Program {
        PLACES("Places and reviews", "monid/any-endpoint.openui"),
        BRIEFING("Morning briefing", "monid/briefing.openui"),
        RESEARCH("Research desk", "monid/research.openui"),
        GEMINI("Written by Gemini", null);

        final String title;
        final String file;

        Program(String title, String file) {
            this.title = title;
            this.file = file;
        }
    }

    private final Playground app;
    private final MonidToolProvider monid;
    private final MonidModel model;
    private final boolean replay;
    private final MonidToolPanel panel;
    private String program = resource(MonidSheet.class, Program.PLACES.file);
    private Program shown = Program.PLACES;
    private final List<Button> programButtons = new ArrayList<>();
    private final Label programNote = label("", "muted", "guide-copy");
    private CompletableFuture<?> writing;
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
        this.model = new MonidModel(monid);
        this.panel = new MonidToolPanel(monid);
        Map<String, Map<String, Object>> presets = new LinkedHashMap<>();
        for (Map<String, Object> r : recordingIndex()) {
            if (r.get("input") instanceof Map<?, ?> input) presets.put(r.get("provider") + " " + r.get("endpoint"), cast(input));
        }
        panel.setInputPresets((provider, endpoint) -> presets.get(provider + " " + endpoint));
        panel.lookupAll(".button").forEach(b -> b.getStyleClass().add("key"));
        panel.runButton().getStyleClass().add("primary");
        panel.lookupAll(".text-field").forEach(f -> f.getStyleClass().add("entry"));
        receipts.getChildren().add(noReceipts);
        // The sidebar shows the wallet, so the panel's own line is not needed here.
        panel.walletLabel().setVisible(false);
        panel.walletLabel().setManaged(false);
        monid.addReceiptListener(this::receipt);
        var chooser = new javafx.scene.layout.FlowPane(8, 8);
        for (Program p : Program.values()) {
            var b = style(button(p.title, p == Program.GEMINI
                    ? "Ask Gemini through Monid to write the program, then run it" : "Show this OpenUI program", () -> choose(p)), "toggle");
            b.setUserData(p);
            programButtons.add(b);
            chooser.getChildren().add(b);
        }
        programNote.setWrapText(true);
        content = new VBox(16, style(new VBox(panel), "monid-card"),
                new VBox(8, label("OPENUI PROGRAMS ON MONID DATA", "micro", "muted"), chooser, programNote));
        markProgram();
        updateSpend();
        noReceipts.setWrapText(true);
    }

    /** The recorded endpoints: provider, endpoint, inspect and run file names, and the input the run was recorded with. */
    static List<Map<String, Object>> recordingIndex() {
        List<Map<String, Object>> out = new ArrayList<>();
        Object parsed = OpenUIValues.toJava(OpenUIValues.fromJson(fixture("replay.json")));
        for (Object o : (List<?>) parsed) out.add(cast(o));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object map) {
        return (Map<String, Object>) map;
    }

    /**
     * A provider whose transport answers from the recorded replies, after a short pause. Searches
     * about Google Maps get the two discover replies recorded for them; other searches list the
     * recorded endpoints that match.
     */
    static MonidToolProvider replayProvider() {
        return replayProvider(Duration.ofMillis(350));
    }

    /**
     * The same, answering after {@code delay}. Coffee places in Melbourne and Brisbane have
     * recordings of their own, for the city switch in sheet 07; every other place gets Sydney's.
     */
    static MonidToolProvider replayProvider(Duration delay) {
        var provider = new AtomicReference<MonidToolProvider>();
        List<MonidReplay.Recording> recordings = new ArrayList<>();
        for (Map<String, Object> r : recordingIndex()) {
            recordings.add(new MonidReplay.Recording(String.valueOf(r.get("provider")), String.valueOf(r.get("endpoint")),
                    fixture(String.valueOf(r.get("inspect"))), fixture(String.valueOf(r.get("run")))));
        }
        var recorded = MonidReplay.recordings(recordings, (method, path, body) -> switch (path) {
            case "/v1/discover" -> {
                String query = String.valueOf(body.get("query")).toLowerCase(Locale.ROOT);
                yield query.contains("review") ? fixture("discover-google-maps-reviews.json")
                        : query.contains("maps") || query.contains("places") ? fixture("discover-google-maps-places.json") : null;
            }
            // The recorded balance, less what this session has spent.
            case "/v1/wallet/balance" -> fixture("wallet.json").replace("0.99973",
                    String.format(Locale.ROOT, "%.6f", 0.99973 - provider.get().spentUsd()));
            default -> null;
        });
        var transport = new MonidReplay((method, path, body) -> {
            String input = String.valueOf(body.get("input"));
            if (path.equals("/v1/run") && "/google/maps-places".equals(body.get("endpoint"))) {
                if (input.contains("Melbourne")) return fixture("run-crawl4ai-maps-places-melbourne.json");
                if (input.contains("Brisbane")) return fixture("run-crawl4ai-maps-places-brisbane.json");
            }
            return recorded.answer(method, path, body);
        }, delay);
        provider.set(MonidToolProvider.builder("replay").httpClient(transport).build());
        return provider.get();
    }

    private static String fixture(String name) {
        return resource(MonidSheet.class, "monid/" + name);
    }

    MonidToolProvider provider() { return monid; }
    MonidToolPanel panel() { return panel; }
    OpenUIView generated() { return generated; }
    MonidModel model() { return model; }
    Program shownProgram() { return shown; }
    Label programNote() { return programNote; }
    CompletableFuture<?> writing() { return writing; }
    boolean isReplay() { return replay; }
    VBox receiptStrip() { return receipts; }
    Label walletLabel() { return wallet; }

    /** The sidebar: wallet, session spend and the receipt strip. */
    VBox sidebar() {
        var walletBox = style(new VBox(6, wallet, spend), "inset");
        var receiptBox = style(new VBox(8, label("RECEIPTS", "micro", "muted"), receipts), "sidebar-guide");
        var copy = replay
                ? "Replaying calls recorded from the Monid API: Google Maps, Google search and news, Hacker News, "
                  + "Open-Meteo, CoinGecko, Firecrawl and Gemini. Each endpoint answers with its recorded run, "
                  + "whatever the input. Set MONID_API_KEY to run them live."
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

    /** Shows a program under the panel. The Gemini one is asked for each time and billed like any run. */
    void choose(Program p) {
        if (writing != null && !writing.isDone()) writing.cancel(true);
        shown = p;
        markProgram();
        if (p != Program.GEMINI) {
            programNote.setText("");
            load(resource(MonidSheet.class, p.file));
            return;
        }
        programNote.setText("Asking Gemini through Monid (" + MonidModel.PROVIDER + " " + MonidModel.ENDPOINT
                + ") to write this view: “" + GEMINI_PROMPT + "” The reply comes back whole, usually in 10 to 40 seconds.");
        var ask = model.ask(MonidModel.systemPrompt(), null, GEMINI_PROMPT);
        writing = ask;
        ask.whenComplete((reply, failure) -> Platform.runLater(() -> {
            if (writing != ask || ask.isCancelled()) return;
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                programNote.setText("Gemini through Monid failed: " + cause.getMessage());
                return;
            }
            var r = reply.receipt();
            programNote.setText("Written by Gemini through Monid for “" + GEMINI_PROMPT + "”  /  billed " + r.costText()
                    + "  /  " + (r.cached() ? "cached" : String.format(Locale.ROOT, "%.1f s", r.durationMs() / 1000.0))
                    + "  /  whole reply, rendered in one pass" + (replay ? "  /  recorded reply" : ""));
            load(reply.text());
        }));
    }

    private void load(String source) {
        program = source;
        generated.reset();
        generated.push(source);
        generated.finish();
        generated.flush();
        app.liveTitle("MONID", replay ? "RECORDED REPLAY" : "LIVE", program);
    }

    private void markProgram() {
        programButtons.forEach(b -> b.pseudoClassStateChanged(ON, b.getUserData() == shown));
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
                + (monid.hasCallCap() ? "\nCap " + money(monid.maxCost()) + " a call" : "\nA call may use what is left"));
    }

    private void showWallet(Map<String, Object> w) {
        javafx.application.Platform.runLater(() -> wallet.setText(String.valueOf(w.get("text"))));
    }

    private static String money(double usd) {
        return MonidReceipt.formatUsd(usd);
    }
}
