package dev.openuifx.answers;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidToolProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * The window: a question, the receipt for its answer, the answer itself, and the session's
 * answers and spend beside it.
 *
 * <p>Each question is one {@link MonidModel} call: Gemini through Monid reads the question and
 * writes an OpenUI Lang program whose {@code Query("monid_run", ...)} calls fetch the data. The
 * program renders here as JavaFX controls and its queries run on the same {@link MonidToolProvider},
 * so the model call and the data runs share one key, one budget and one receipt list.
 */
public final class AnswerView extends BorderPane {
    /** What the app adds to the standard prompt: how to answer a question with live data. */
    static final String DESK_PROMPT = """

            ## Answer desk
            The program you write is the answer to a person's question in a desktop app. Answer it with live data from Monid.
            - Choose one to three `monid_run` endpoints from the known endpoints above, or `litescrape` `/reddit/search` below, that hold the evidence for this question. Bind each with `Query("monid_run", {provider, endpoint, input}, {count: 0, rows: [], cost: ""})`. Do not use the free presets (`reddit_top`, `reddit_search`, `youtube_search` and the rest).
            - You write the program before the data arrives, so do not state facts about the data. Start with a `CardHeader` that restates the question, then a `TextContent` of one or two sentences saying what each part shows and what to look for to decide.
            - When the question has more than one side, such as prices and the news about them, use an endpoint for each.
            - Do not use `/google/maps-reviews`: it needs a place id from another run, and a program cannot pass one on.
            - Ask for small results: a `limit` of 5 to 8.
            - Show rows in a `Table`, and add a chart where numbers compare, such as ratings, temperatures, scores or prices.
            - Do not show costs or receipts. The app shows a receipt for every Monid call under the question.
            More endpoints:
            - `litescrape` `/reddit/search` `{queryParams: {q: "pixel 10", limit: 8, sort: "relevance", time: "month"}}` -> rows with title, subreddit, score, num_comments, published_at, link. $0.00015 per call.
            """;

    /** The model's endpoint, so its receipt reads as the call that wrote the view. */
    private static final String MODEL = MonidModel.PROVIDER + " " + MonidModel.ENDPOINT;

    /** One answer in this session: its question, its receipts and their total. */
    static final class Answer {
        final String question;
        final List<MonidReceipt> receipts = new ArrayList<>();
        final Label line = new Label();

        Answer(String question) { this.question = question; }

        double totalUsd() { return receipts.stream().mapToDouble(MonidReceipt::costUsd).sum(); }
    }

    private final MonidToolProvider monid;
    private final MonidModel model;
    private final List<RecordedAnswer> recorded;
    private final boolean replay;
    private final OpenUIView answer = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    private final TextField question = new TextField();
    private final Button ask = new Button("Ask");
    private final Button stop = new Button("Stop");
    private final Label status = new Label();
    private final Label total = new Label();
    private final Label totalNote = new Label();
    private final GridPane calls = new GridPane();
    private final VBox receipt;
    private final Label wallet = new Label();
    private final Label session = new Label();
    private final VBox history = new VBox(8);
    private final Label noHistory = new Label("No answers yet.");
    private final AtomicInteger running = new AtomicInteger();
    private CompletableFuture<MonidModel.Reply> writing;
    private Answer current;
    private boolean written;

    /**
     * @param monid    the provider every call goes through: live, or replaying {@code recorded}
     * @param recorded the recorded answers, offered as suggestions
     * @param replay   whether {@code monid} replays {@code recorded} instead of calling Monid
     */
    public AnswerView(MonidToolProvider monid, List<RecordedAnswer> recorded, boolean replay) {
        this.monid = monid;
        this.model = new MonidModel(monid);
        this.recorded = List.copyOf(recorded);
        this.replay = replay;

        answer.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        answer.setToolProvider(counting(monid));
        monid.addReceiptListener(this::receipt);

        receipt = receiptStrip();
        getStyleClass().add("answers");
        getStylesheets().add(AnswerView.class.getResource("answers.css").toExternalForm());
        setTop(header());
        setCenter(main());
        setRight(sidebar());
        refreshWallet();
        updateSession();
    }

    /** Asks a question: cancels the answer in progress, then has Gemini through Monid write the next one. */
    public void ask(String text) {
        String q = text == null ? "" : text.strip();
        if (q.isEmpty()) return;
        if (writing != null && !writing.isDone()) writing.cancel(true);
        question.setText(q);
        question.deselect();
        answer.reset();
        written = false;
        if (replay && recorded.stream().noneMatch(r -> r.question().equals(q))) {
            current = null;
            showReceipt();
            status.setText("This is a replay, so it can only answer the recorded questions below. "
                    + "Set MONID_API_KEY to ask anything; each answer is billed to that key.");
            return;
        }
        current = new Answer(q);
        current.line.getStyleClass().add("answers-history-line");
        current.line.setWrapText(true);
        history.getChildren().remove(noHistory);
        history.getChildren().add(0, current.line);
        var mine = current;
        updateHistory(mine);
        showReceipt();
        status.setText("Gemini is choosing the data and writing the view through Monid (" + MODEL
                + "). The reply comes back whole, " + (replay ? "here from a recording." : "usually in 10 to 40 seconds."));
        var call = model.ask(MonidModel.systemPrompt() + DESK_PROMPT, null, q);
        writing = call;
        updateButtons();
        call.whenComplete((reply, failure) -> Platform.runLater(() -> {
            if (writing != call || call.isCancelled() || current != mine) return;
            updateButtons();
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                status.setText("Gemini through Monid failed: " + cause.getMessage());
                return;
            }
            written = true;
            status.setText(running.get() > 0 ? "Fetching the data the view asked for." : "");
            answer.push(reply.text());
            answer.finish();
        }));
    }

    /** Stops the model call in progress. Monid stops the run; its reservation stays until Monid says what it cost. */
    public void stop() {
        if (writing != null && !writing.isDone()) {
            writing.cancel(true);
            status.setText("Stopped. Nothing more is sent for this question.");
        }
        updateButtons();
    }

    public OpenUIView answer() { return answer; }

    public MonidToolProvider monid() { return monid; }

    /** The answer on screen, or null before the first question. */
    Answer current() { return current; }

    Label totalLabel() { return total; }

    Label statusLabel() { return status; }

    GridPane calls() { return calls; }

    /** Whether the model has written the view and every query it made has its result. */
    boolean settled() {
        return written && running.get() == 0 && !answer.isStreaming();
    }

    // ---- Receipts --------------------------------------------------------------------------

    /** Counts the view's calls in progress, so the app knows when an answer has all its data. */
    private ToolProvider counting(MonidToolProvider provider) {
        return new ToolProvider() {
            @Override public CompletableFuture<?> call(String tool, Map<String, Object> args) {
                CompletableFuture<?> result = provider.call(tool, args);
                if (result == null) return null;
                running.incrementAndGet();
                result.whenComplete((r, f) -> running.decrementAndGet());
                return result;
            }

            @Override public Set<String> toolNames() { return provider.toolNames(); }
        };
    }

    private void receipt(MonidReceipt r) {
        if (current != null) {
            current.receipts.add(r);
            updateHistory(current);
            showReceipt();
        }
        updateSession();
        refreshWallet();
    }

    private void showReceipt() {
        calls.getChildren().clear();
        if (current == null) {
            total.setText("No answer yet");
            totalNote.setText("Each answer lists every Monid call it made and what Monid billed for it.");
            return;
        }
        var receipts = current.receipts;
        total.setText("This answer cost " + money(current.totalUsd()));
        long data = receipts.stream().filter(r -> !isModel(r)).count();
        totalNote.setText(receipts.isEmpty() ? "Waiting for the first Monid call to finish."
                : receipts.size() + (receipts.size() == 1 ? " Monid call" : " Monid calls") + ": "
                  + (receipts.stream().anyMatch(AnswerView::isModel) ? "1 to write the view" : "")
                  + (data > 0 ? (receipts.size() > data ? ", " : "") + data + " for data" : "")
                  + "  ·  " + cents(current.totalUsd()) + (replay ? "  ·  replayed, nothing billed now" : ""));
        for (int i = 0; i < receipts.size(); i++) {
            MonidReceipt r = receipts.get(i);
            var what = cell(isModel(r) ? "wrote the view" : "data", "answers-muted");
            var endpoint = cell(r.provider() + " " + r.endpoint(), "answers-endpoint");
            var cost = cell(r.cached() ? "cached, $0" : r.costText(), "answers-cost");
            var detail = cell(!"COMPLETED".equals(r.status()) ? r.status().toLowerCase(Locale.ROOT)
                    : replay ? "recorded" : seconds(r.durationMs()), "answers-muted");
            calls.addRow(i, endpoint, what, cost, detail);
        }
    }

    private static boolean isModel(MonidReceipt r) {
        return MODEL.equals(r.provider() + " " + r.endpoint());
    }

    private void updateHistory(Answer a) {
        a.line.setText(a.question + "\n" + money(a.totalUsd()) + " · " + a.receipts.size()
                + (a.receipts.size() == 1 ? " call" : " calls"));
    }

    private void updateSession() {
        session.setText("This session " + money(monid.spentUsd()) + " of a " + money(monid.sessionBudget())
                + " budget\nAt most " + money(monid.maxCost()) + " a call");
    }

    private void refreshWallet() {
        monid.wallet().whenComplete((w, failure) -> Platform.runLater(() -> wallet.setText(failure != null
                ? "Wallet unavailable"
                : (replay ? "Replay wallet " : "Wallet ") + w.get("text"))));
    }

    private void updateButtons() {
        boolean busy = writing != null && !writing.isDone();
        stop.setDisable(!busy);
    }

    // ---- Layout ----------------------------------------------------------------------------

    private HBox header() {
        var title = label("Answer desk", "answers-title");
        var subtitle = label("Ask a question. Gemini through Monid picks the data and writes the view, "
                + "and every call is billed to one Monid key.", "answers-muted");
        var mode = label(replay ? "Replay: recorded answers, no key, nothing billed" : "Live: billed to your Monid wallet",
                replay ? "answers-replay" : "answers-live");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var bar = new HBox(16, new VBox(2, title, subtitle), spacer, mode);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("answers-header");
        return bar;
    }

    private VBox main() {
        question.setPromptText(replay ? "Pick a recorded question below" : "Ask anything that live data can answer");
        question.setOnAction(e -> ask(question.getText()));
        ask.setDefaultButton(true);
        ask.setOnAction(e -> ask(question.getText()));
        stop.setOnAction(e -> stop());
        stop.setDisable(true);
        HBox.setHgrow(question, Priority.ALWAYS);
        var input = new HBox(8, question, ask, stop);

        var suggestions = new FlowPane(12, 4);
        for (RecordedAnswer r : recorded) {
            var link = new Hyperlink(r.question());
            link.setOnAction(e -> ask(r.question()));
            suggestions.getChildren().add(link);
        }

        status.getStyleClass().add("answers-muted");
        status.setWrapText(true);
        status.managedProperty().bind(status.textProperty().isNotEmpty());

        answer.getStyleClass().add("answers-view");
        var scroll = new ScrollPane(answer);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("answers-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        var pane = new VBox(10, input, suggestions, receipt, status, scroll);
        pane.getStyleClass().add("answers-main");
        return pane;
    }

    private VBox receiptStrip() {
        total.getStyleClass().add("answers-total");
        totalNote.getStyleClass().add("answers-muted");
        totalNote.setWrapText(true);
        calls.setHgap(16);
        calls.setVgap(3);
        var grow = new ColumnConstraints();
        grow.setHgrow(Priority.ALWAYS);
        calls.getColumnConstraints().addAll(new ColumnConstraints(), grow);
        showReceipt();
        var strip = new VBox(4, total, totalNote, calls);
        strip.getStyleClass().add("answers-receipt");
        return strip;
    }

    private VBox sidebar() {
        wallet.getStyleClass().add("answers-wallet");
        session.getStyleClass().add("answers-muted");
        session.setWrapText(true);
        noHistory.getStyleClass().add("answers-muted");
        history.getChildren().add(noHistory);
        var note = label(replay
                ? "These answers were recorded live on " + recordedOn() + " and replay through the same Monid client: "
                  + "price checks, budget and receipts included. Set MONID_API_KEY to ask your own questions."
                : "Each run is priced before it is sent and refused above the cap or past the budget. "
                  + "Stop cancels the run at Monid.", "answers-muted");
        note.setWrapText(true);
        var pane = new VBox(14,
                new VBox(4, label("Spend", "answers-heading"), wallet, session),
                new VBox(8, label("Answers", "answers-heading"), history),
                note);
        pane.getStyleClass().add("answers-side");
        pane.setPrefWidth(280);
        pane.setMinWidth(280);
        return pane;
    }

    private String recordedOn() {
        return recorded.isEmpty() ? "Monid" : recorded.get(0).recordedAt().substring(0, 10);
    }

    private static Label label(String text, String style) {
        var label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        return label;
    }

    private static Label cell(String text, String style) {
        var label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    static String money(double usd) {
        return MonidReceipt.formatUsd(usd);
    }

    /** The cost in cents, such as {@code 0.058¢}, so a fraction of a cent reads as one. */
    static String cents(double usd) {
        return String.format(Locale.ROOT, "%.3f", usd * 100).replaceAll("0+$", "").replaceAll("\\.$", "") + "¢";
    }

    private static String seconds(long ms) {
        return ms < 1000 ? ms + " ms" : String.format(Locale.ROOT, "%.1f s", ms / 1000.0);
    }
}
