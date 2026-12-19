package dev.openuifx.answers;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.monid.MonidChatTools;
import dev.openuifx.monid.MonidException;
import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidRunEvent;
import dev.openuifx.monid.MonidToolFinder;
import dev.openuifx.monid.MonidToolProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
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
import javafx.util.Duration;

/**
 * The window: a question, the receipt for its answer, the answer itself, and the session's
 * answers and spend beside it.
 *
 * <p>The window shows each step as it happens. Monid's search
 * finds the endpoints for the question and reads their prices ({@link MonidToolFinder}, free).
 * Live, the desk samples unfamiliar endpoints for their row keys.
 * Gemini through Monid then chooses from those endpoints and writes an OpenUI Lang program whose
 * {@code Query("monid_run", ...)} calls fetch the data; it replies all at once, so the window
 * counts the seconds and then shows the program arriving piece by piece. Last, the program's
 * queries run on the same {@link MonidToolProvider}, so the model call and the data runs share one
 * key, one budget and one receipt. Every run is listed with its price before it is sent, and with
 * what Monid billed once it settles.
 */
public final class AnswerView extends BorderPane {
    /** What the app adds to the standard prompt: how to answer a question with live data. */
    static final String DESK_PROMPT = """

            ## Answer desk
            The program you write is the answer to a person's question in a desktop app. Answer it with live data from Monid.
            - Choose one to three of the endpoints found for this request above that hold the evidence for this question, the cheapest that fit. Bind each with `Query("monid_run", {provider, endpoint, input}, {count: 0, rows: [], cost: ""})`, with an input that follows the endpoint's fields. Do not use the free presets (`reddit_top`, `reddit_search`, `youtube_search` and the rest).
            - You write the program before the data arrives, so do not state facts about the data. Start with a `CardHeader` that restates the question, then a `TextContent` of one or two sentences saying what each part shows and what to look for to decide.
            - When the question has more than one side, such as prices and the news about them, use an endpoint for each.
            - Use only endpoints whose required fields you can fill from the question itself, such as a place name or a search term. Skip any that needs an id, a URL, a host or a board you would have to guess: a program cannot look one up first. Never send an empty string.
            - Ask for small results: a `limit` of 5 to 8.
            - Show rows in a `Table`, and add a chart where numbers compare, such as ratings, temperatures, scores or prices.
            - Do not show costs or receipts. The app shows a receipt for every Monid call under the question.
            """;

    /** The model's endpoint, so its receipt reads as the call that wrote the view. */
    private static final String MODEL = MonidModel.PROVIDER + " " + MonidModel.ENDPOINT;
    /** How long the finished reply takes to appear, at most. */
    static final Duration REVEAL = Duration.millis(1300);
    private static final Duration FRAME = Duration.millis(16);

    /** Where an answer is. */
    enum Phase { IDLE, FINDING, SAMPLING, ASKING, WRITING, FETCHING }

    /** One Monid run of an answer: priced and running, then billed, refused or failed. */
    static final class Call {
        final String provider;
        final String endpoint;
        /** What the call did: chose the searches, sampled rows, wrote the view, or fetched data. */
        final String role;
        final long started = System.nanoTime();
        MonidRunEvent priced;
        MonidReceipt receipt;
        MonidRunEvent ended;

        Call(String provider, String endpoint, String role) {
            this.provider = provider;
            this.endpoint = endpoint;
            this.role = role;
        }

        boolean running() { return receipt == null && ended == null; }
    }

    /** One answer in this session: its question, the tools found for it, its calls and their total. */
    static final class Answer {
        final String question;
        final List<MonidReceipt> receipts = new ArrayList<>();
        final Map<Long, Call> calls = new LinkedHashMap<>();
        final Label line = new Label();
        MonidToolFinder.Found found;
        long askedAt;
        long repliedMs;

        Answer(String question) { this.question = question; }

        double totalUsd() { return receipts.stream().mapToDouble(MonidReceipt::costUsd).sum(); }

        long running() { return calls.values().stream().filter(Call::running).count(); }
    }

    private final MonidToolProvider monid;
    private final MonidModel model;
    private final MonidToolFinder finder;
    private final List<RecordedAnswer> recorded;
    private final boolean replay;
    private final OpenUIView answer = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    private final TextField question = new TextField();
    private final Button ask = new Button("Ask");
    private final Button stop = new Button("Stop");
    private final Label status = new Label();
    private final Label tools = new Label();
    private final Label total = new Label();
    private final Label totalNote = new Label();
    private final GridPane calls = new GridPane();
    private final VBox receipt;
    private final Label wallet = new Label();
    private final Label session = new Label();
    private final VBox history = new VBox(8);
    private final Label noHistory = new Label("No answers yet.");
    private final AtomicInteger running = new AtomicInteger();
    private final Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));
    private CompletableFuture<MonidModel.Reply> writing;
    private Timeline reveal;
    private Answer current;
    private Phase phase = Phase.IDLE;
    /** Whether the reply has arrived in full, so its queries may run. Stop keeps them from running. */
    private volatile boolean answered;
    private boolean written;

    /**
     * @param monid    the provider every call goes through: live, or replaying {@code recorded}
     * @param recorded the recorded answers, offered as suggestions
     * @param replay   whether {@code monid} replays {@code recorded} instead of calling Monid
     */
    public AnswerView(MonidToolProvider monid, List<RecordedAnswer> recorded, boolean replay) {
        this.monid = monid;
        this.model = new MonidModel(monid);
        this.finder = new MonidToolFinder(monid, model);
        this.recorded = List.copyOf(recorded);
        this.replay = replay;

        answer.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        answer.setToolProvider(counting(monid));
        monid.addRunListener(this::onRun);
        ticker.setCycleCount(Animation.INDEFINITE);

        receipt = receiptStrip();
        getStyleClass().add("answers");
        getStylesheets().add(AnswerView.class.getResource("answers.css").toExternalForm());
        setTop(header());
        setCenter(main());
        setRight(sidebar());
        refreshWallet();
        updateSession();
    }

    /**
     * Asks a question: cancels the answer in progress, finds the tools for this one, then has
     * Gemini through Monid choose from them and write the answer.
     */
    public void ask(String text) {
        String q = text == null ? "" : text.strip();
        if (q.isEmpty()) return;
        if (writing != null && !writing.isDone()) writing.cancel(true);
        stopReveal();
        question.setText(q);
        question.deselect();
        answered = false;
        answer.reset();
        written = false;
        tools.setText("");
        if (replay && recorded.stream().noneMatch(r -> r.question().equals(q))) {
            current = null;
            phase = Phase.IDLE;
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

        var asking = new CompletableFuture<MonidModel.Reply>();
        var pending = new java.util.concurrent.atomic.AtomicReference<CompletableFuture<?>>();
        writing = asking;
        phase = Phase.FINDING;
        refresh();
        ticker.play();
        updateButtons();
        CompletableFuture<MonidToolFinder.Found> finding = finder.find(q);
        asking.whenComplete((r, f) -> {
            if (!asking.isCancelled()) return;
            finding.cancel(true);
            var call = pending.get();
            if (call != null) call.cancel(true);
        });
        finding.thenAccept(found -> Platform.runLater(() -> {
            if (writing != asking || asking.isDone() || current != mine) return;
            mine.found = found;
            showTools(found);
            var samples = sampleRows(found);
            pending.set(samples);
            samples.whenComplete((keys, error) -> Platform.runLater(() -> {
                if (writing != asking || asking.isDone() || current != mine) return;
                phase = Phase.ASKING;
                mine.askedAt = System.nanoTime();
                refresh();
                var call = model.ask(writingPrompt(found, keys), null, q);
                pending.set(call);
                call.whenComplete((reply, failure) -> {
                    if (failure != null) asking.completeExceptionally(failure);
                    else asking.complete(reply);
                });
            }));
        }));
        asking.whenComplete((reply, failure) -> Platform.runLater(() -> {
            if (writing != asking || asking.isCancelled() || current != mine) return;
            updateButtons();
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                phase = Phase.IDLE;
                status.setText("Gemini through Monid failed: " + cause.getMessage());
                return;
            }
            mine.repliedMs = (System.nanoTime() - mine.askedAt) / 1_000_000;
            phase = Phase.WRITING;
            refresh();
            reveal(reply.text(), mine);
        }));
    }

    private CompletableFuture<String> sampleRows(MonidToolFinder.Found found) {
        // The bundled answers predate sampling. Keep their original calls and receipts.
        if (replay || found.fallback() || !found.planned()) return CompletableFuture.completedFuture("");
        // Planning already inspected Gemini. Leave enough for it to write the answer.
        var quote = model.quote().exceptionally(e -> Map.of()).getNow(Map.of());
        if (!(quote.get("usd") instanceof Number price)) return CompletableFuture.completedFuture("");
        phase = Phase.SAMPLING;
        refresh();
        return new MonidChatTools(monid).sampleRows(found, 3, price.doubleValue());
    }

    private static String writingPrompt(MonidToolFinder.Found found, String keys) {
        String section = found.promptSection();
        if (keys != null && !keys.isEmpty()) {
            String sampled = MonidModel.systemPrompt(section
                    + "\nUse these observed row keys for the corresponding Query bindings:" + keys) + DESK_PROMPT;
            try {
                MonidModel.prompt(sampled, null, found.question());
                return sampled;
            } catch (MonidException tooLong) {
                // Keep the original prompt if the samples would put it over Gemini's limit.
            }
        }
        return MonidModel.systemPrompt(section) + DESK_PROMPT;
    }

    /**
     * Shows the finished reply arriving, a piece each frame, through the same parser a stream
     * uses. Its queries run once the whole reply is in.
     */
    private void reveal(String text, Answer mine) {
        int frames = (int) Math.max(1, REVEAL.toMillis() / FRAME.toMillis());
        int chunk = Math.max(24, (int) Math.ceil(text.length() / (double) frames));
        int[] at = {0};
        reveal = new Timeline(new KeyFrame(FRAME, e -> {
            if (current != mine) {
                stopReveal();
                return;
            }
            int next = Math.min(text.length(), at[0] + chunk);
            answer.push(text.substring(at[0], next));
            at[0] = next;
            if (next == text.length()) {
                stopReveal();
                answered = true;
                answer.finish();
                written = true;
                phase = Phase.FETCHING;
                updateButtons();
                refresh();
            }
        }));
        reveal.setCycleCount(Animation.INDEFINITE);
        reveal.play();
        updateButtons();
    }

    private void stopReveal() {
        if (reveal != null) reveal.stop();
        reveal = null;
    }

    /**
     * Stops the answer in progress. While finding tools, sampling or writing, the desk cancels
     * pending calls. Each reservation stays until Monid says what the run cost. While
     * the reply appears, what has appeared stays, and its queries never run.
     */
    public void stop() {
        if (writing != null && !writing.isDone()) {
            writing.cancel(true);
            phase = Phase.IDLE;
            status.setText("Stopped. Nothing more is sent for this question.");
        } else if (reveal != null) {
            stopReveal();
            phase = Phase.IDLE;
            answer.finish();
            status.setText("Stopped. The answer shows as far as it got, and its data is not fetched.");
        }
        updateButtons();
    }

    /**
     * Resolves the runs a previous session left open, when the provider keeps a journal, and says
     * what it found.
     */
    public void recover() {
        int open = monid.openFromBefore();
        if (open == 0) return;
        status.setText("Checking " + plural(open, "Monid run") + " left open when the desk last closed.");
        monid.reconcile().whenComplete((r, failure) -> Platform.runLater(() -> {
            updateSession();
            refreshWallet();
            if (current != null) return;
            if (failure != null) {
                status.setText("Could not check the runs left open last time. Asking the same again checks them first.");
                return;
            }
            List<String> parts = new ArrayList<>();
            if (r.settled() > 0) parts.add(r.settled() + " had finished and " + (r.settled() == 1 ? "is" : "are") + " now counted");
            if (r.cleared() > 0) parts.add(r.cleared() + " never started, so nothing was charged");
            if (r.open() > 0) parts.add(r.open() + " " + (r.open() == 1 ? "is" : "are") + " still open, and asking the same again resumes "
                    + (r.open() == 1 ? "it" : "them") + " instead of paying twice");
            status.setText("Runs left open last time: " + String.join("; ", parts) + ".");
        }));
    }

    public OpenUIView answer() { return answer; }

    public MonidToolProvider monid() { return monid; }

    /** The answer on screen, or null before the first question. */
    Answer current() { return current; }

    Label totalLabel() { return total; }

    Label statusLabel() { return status; }

    Label toolsLabel() { return tools; }

    GridPane calls() { return calls; }

    Phase phase() { return phase; }

    /** Whether the model has written the view and every query it made has its result. */
    boolean settled() {
        return written && running.get() == 0 && !answer.isStreaming();
    }

    // ---- Calls -----------------------------------------------------------------------------

    /**
     * Counts the view's calls in progress, so the app knows when an answer has all its data, and
     * holds them back until the reply is in, so Stop never starts a paid call.
     */
    private ToolProvider counting(MonidToolProvider provider) {
        return new ToolProvider() {
            @Override public CompletableFuture<?> call(String tool, Map<String, Object> args) {
                if (!answered) return provider.toolNames().contains(tool) ? new CompletableFuture<>() : null;
                CompletableFuture<?> result = provider.call(tool, args);
                if (result == null) return null;
                running.incrementAndGet();
                result.whenComplete((r, f) -> {
                    running.decrementAndGet();
                    Platform.runLater(AnswerView.this::refresh);
                });
                return result;
            }

            @Override public Set<String> toolNames() { return provider.toolNames(); }
        };
    }

    private void onRun(MonidRunEvent e) {
        if (current != null) {
            Call call = current.calls.computeIfAbsent(e.id(), id -> new Call(e.provider(), e.endpoint(),
                    isModel(e.provider(), e.endpoint()) ? (phase == Phase.FINDING ? "chose the searches" : "wrote the view")
                            : phase == Phase.SAMPLING ? "sample" : "data"));
            switch (e.kind()) {
                case PRICED -> call.priced = e;
                case FINISHED -> {
                    call.receipt = e.receipt();
                    if (e.receipt() != null) current.receipts.add(e.receipt());
                }
                case REFUSED, FAILED -> call.ended = e;
            }
            updateHistory(current);
            showReceipt();
            refresh();
        }
        if (e.kind() == MonidRunEvent.Kind.FINISHED) {
            updateSession();
            refreshWallet();
        }
    }

    private void tick() {
        if (current == null || phase != Phase.ASKING && phase != Phase.FINDING && phase != Phase.SAMPLING && current.running() == 0) {
            ticker.stop();
            return;
        }
        showReceipt();
        refresh();
    }

    /** The status line for where the answer is. */
    private void refresh() {
        if (current == null) return;
        switch (phase) {
            case FINDING -> {
                Call plan = current.calls.values().stream().filter(c -> c.role.equals("chose the searches") && c.running()).findFirst().orElse(null);
                status.setText(plan != null
                        ? "Finding tools: asking Gemini through Monid (" + plan.priced.quoteText() + ") what to search Monid's catalogue for, "
                          + seconds((System.nanoTime() - plan.started) / 1_000_000) + " so far."
                        : "Finding tools: searching Monid's catalogue and reading each match's price. Both are free.");
            }
            case SAMPLING -> status.setText("Sampling unfamiliar tools through Monid to check their row fields.");
            case ASKING -> {
                Call model = current.calls.values().stream().filter(c -> isModel(c.provider, c.endpoint) && c.running()).findFirst().orElse(null);
                String price = model != null && model.priced != null ? ", " + model.priced.quoteText() + " a call" : "";
                status.setText("Asking Gemini through Monid (" + MODEL + price + ") to choose from these tools and write the answer. "
                        + (replay ? "Replaying the recorded reply." : "It sends the reply all at once, usually after 10 to 40 seconds: "
                        + seconds((System.nanoTime() - current.askedAt) / 1_000_000) + " so far."));
            }
            case WRITING -> status.setText("Gemini replied after " + seconds(current.repliedMs) + ". Writing the answer.");
            case FETCHING -> {
                long data = current.calls.values().stream().filter(c -> !isModel(c.provider, c.endpoint) && c.running()).count();
                if (written && data == 0 && running.get() == 0) {
                    phase = Phase.IDLE;
                    status.setText("");
                } else {
                    status.setText("Fetching the data the answer asked for" + (data > 0 ? ": " + plural((int) data, "run") + " in progress." : "."));
                }
            }
            case IDLE -> { }
        }
    }

    private void showTools(MonidToolFinder.Found found) {
        if (found.tools().isEmpty()) {
            tools.setText("Monid found no tools for this question, so the answer cannot fetch data.");
        } else if (found.fallback()) {
            tools.setText("Monid's search could not be used (" + found.reason() + "), so Gemini chooses from a short list, priced now: "
                    + found.summary() + ".");
        } else {
            tools.setText("Searched Monid for " + String.join(", ", found.searches().stream().map(q -> "\u201c" + q + "\u201d").toList())
                    + " and found " + plural(found.tools().size(), "tool") + ", priced now: " + found.summary() + ".");
        }
    }

    private void showReceipt() {
        calls.getChildren().clear();
        if (current == null) {
            total.setText("No answer yet");
            totalNote.setText("Each answer lists every Monid call it made and what Monid billed for it.");
            return;
        }
        var receipts = current.receipts;
        long open = current.running();
        total.setText("This answer cost " + money(current.totalUsd()) + (open > 0 ? " so far" : ""));
        long gemini = current.calls.values().stream().filter(c -> c.receipt != null && isModel(c.provider, c.endpoint)).count();
        long data = receipts.size() - gemini;
        List<String> parts = new ArrayList<>();
        if (gemini > 0) parts.add(gemini + " to Gemini");
        if (data > 0) parts.add(data + " for data");
        if (open > 0) parts.add(open + " running");
        totalNote.setText(receipts.isEmpty() && open == 0 ? "Waiting for the first Monid call."
                : receipts.isEmpty() ? plural((int) open, "Monid call") + " running, each priced before it was sent."
                : receipts.size() + (receipts.size() == 1 ? " Monid call" : " Monid calls") + ": " + String.join(", ", parts)
                  + "  ·  " + cents(current.totalUsd()) + (replay ? "  ·  replayed, nothing billed now" : ""));
        int row = 0;
        for (Call c : current.calls.values()) {
            if (c.priced == null && c.receipt == null && c.ended == null) continue;
            var endpoint = cell(c.provider + " " + c.endpoint, "answers-endpoint");
            Label what;
            Label cost;
            Label detail;
            if (c.receipt != null) {
                MonidReceipt r = c.receipt;
                what = cell(c.role, "answers-muted");
                cost = cell(r.cached() ? "cached, $0" : r.costText(), "answers-cost");
                detail = cell(!"COMPLETED".equals(r.status()) ? r.status().toLowerCase(Locale.ROOT)
                        : replay ? "recorded" : seconds(r.durationMs()), "answers-muted");
            } else if (c.ended != null) {
                boolean refused = c.ended.kind() == MonidRunEvent.Kind.REFUSED;
                what = cell(c.role, "answers-muted");
                cost = cell(refused ? "not sent" : c.priced != null ? c.priced.quoteText() : "", "answers-cost");
                detail = cell(refused ? "refused" : c.ended.message().startsWith("Stopped") ? "stopped" : "failed", "answers-muted");
            } else {
                what = cell(c.role.equals("wrote the view") ? "writing the view" : c.role.equals("chose the searches") ? "choosing searches" : c.role, "answers-muted");
                cost = cell(c.priced != null ? c.priced.quoteText() : "", "answers-cost");
                detail = cell("running, " + seconds((System.nanoTime() - c.started) / 1_000_000), "answers-muted");
            }
            calls.addRow(row++, endpoint, what, cost, detail);
        }
    }

    private static boolean isModel(String provider, String endpoint) {
        return MODEL.equals(provider + " " + endpoint);
    }

    private void updateHistory(Answer a) {
        a.line.setText(a.question + "\n" + money(a.totalUsd()) + " · " + a.receipts.size()
                + (a.receipts.size() == 1 ? " call" : " calls"));
    }

    private void updateSession() {
        session.setText("This session " + money(monid.spentUsd()) + " of a " + money(monid.sessionBudget())
                + " budget\n" + (monid.hasCallCap() ? "At most " + money(monid.maxCost()) + " a call"
                : "A call may use what is left: " + money(monid.availableUsd())));
    }

    private void refreshWallet() {
        monid.wallet().whenComplete((w, failure) -> Platform.runLater(() -> wallet.setText(failure != null
                ? "Wallet unavailable"
                : (replay ? "Replay wallet " : "Wallet ") + w.get("text"))));
    }

    private void updateButtons() {
        boolean busy = writing != null && !writing.isDone() || reveal != null;
        stop.setDisable(!busy);
    }

    // ---- Layout ----------------------------------------------------------------------------

    private HBox header() {
        var title = label("Answer desk", "answers-title");
        var subtitle = label("Ask a question. Monid finds the tools for it, Gemini through Monid picks from them and writes the view, "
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

        for (Label l : List.of(status, tools)) {
            l.getStyleClass().add("answers-muted");
            l.setWrapText(true);
            l.setMinHeight(Region.USE_PREF_SIZE);
            l.managedProperty().bind(l.textProperty().isNotEmpty());
        }

        answer.getStyleClass().add("answers-view");
        var scroll = new ScrollPane(answer);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("answers-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        var pane = new VBox(10, input, suggestions, receipt, status, tools, scroll);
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
                  + "the tool search, price checks, budget and receipts included. Set MONID_API_KEY to ask your own questions."
                : "Each run is priced before it is sent and refused past the session budget. Stop cancels the run at Monid."
                  + (monid.hasJournal() ? " Runs in progress are kept on disk, so a restart never pays twice for one." : ""),
                "answers-muted");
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

    private static String plural(int n, String noun) {
        return n + " " + noun + (n == 1 ? "" : "s");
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
