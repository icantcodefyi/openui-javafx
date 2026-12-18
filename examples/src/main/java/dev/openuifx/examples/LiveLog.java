package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.monid.MonidChatTools;
import dev.openuifx.monid.MonidModel;
import dev.openuifx.monid.MonidReceipt;
import dev.openuifx.monid.MonidToolProvider;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static dev.openuifx.examples.SheetUI.*;

/** A numbered, session-local transcript. Only completed exchanges enter model history. */
final class LiveLog {
    private static final String[][] EXAMPLES = {
            {"Rainfall + readings", "Plot weekly rainfall for two stations and add a table of daily readings."},
            {"Sprint board", "Create an engineering sprint dashboard with velocity bar chart, blockers callout, and status table."},
            {"Cloud compare", "Compare three cloud database tiers in a table with a cost calculator form."}
    };

    private final Playground app;
    private final ToolProvider monidProvider;
    /** The Monid tools the model may call before it answers, or null without a Monid provider. */
    private final OpenAICompatibleSseClient.Tools chatTools;
    /** Gemini through Monid, which writes views with the Monid key alone, or null without a Monid provider. */
    private final MonidModel monidModel;
    /** Whether views are written by {@link #monidModel} instead of the OpenAI-compatible endpoint. */
    private boolean viaMonid;
    private final Button sourceEndpoint;
    private final Button sourceMonid;
    private final OpenAICompatibleSseClient client = new OpenAICompatibleSseClient();
    private final List<OpenAICompatibleSseClient.Message> history = new ArrayList<>();
    private final List<OpenUIView> views = new ArrayList<>();
    private final VBox log = new VBox(16);
    private final TextField input = style(new TextField(), "entry", "prompt");
    private final TextField base = style(new TextField(OpenAICompatibleSseClient.defaultBaseUrl()), "entry");
    private final TextField model = style(new TextField(OpenAICompatibleSseClient.defaultModel()), "entry");
    private final PasswordField key = style(new PasswordField(), "entry");
    private final Label hostLabel = label("", "micro");
    private final Label modelLabel = label("", "muted");
    private final Label keyBadge = label("", "micro");
    private final Label monidBadge = label("[ MONID ]", "micro", "ok-text");
    private final Circle statusDot = style(new Circle(3), "status-dot", "idle-dot");
    private final Label statusText = label("", "micro", "muted");
    private final Button send = style(button("Send", "Send prompt", this::submit), "primary");
    private final Button clearBtn;
    private final Button settingsBtn;
    private final VBox fields;
    private final VBox envBlock;
    private CompletableFuture<Void> request;
    private final StringBuilder raw = new StringBuilder();
    private boolean dirty;
    private String source = "";
    private int generation;

    LiveLog(Playground app, ToolProvider monidProvider) {
        this.app = app;
        this.monidProvider = monidProvider;
        boolean monidActive = monidProvider != null;
        setShown(monidBadge, monidActive);
        monidBadge.setMinWidth(Region.USE_PREF_SIZE);
        if (monidActive) {
            monidBadge.setTooltip(new Tooltip("Monid live tools active · "
                    + String.join(", ", MonidToolProvider.supportedTools())));
        }
        if (monidProvider instanceof MonidToolProvider monid) {
            monid.addReceiptListener(this::receipt);
            this.chatTools = chatTools(new MonidChatTools(monid));
        } else {
            this.chatTools = null;
        }
        this.monidModel = monidProvider instanceof MonidToolProvider monid ? new MonidModel(monid) : null;
        // With a Monid key and no model key, Gemini through Monid writes the views.
        this.viaMonid = monidModel != null && OpenAICompatibleSseClient.defaultApiKey().isBlank() && !isLocalEndpoint();
        this.sourceEndpoint = style(button("OpenAI-compatible", "Stream views from the endpoint below", () -> setViaMonid(false)), "toggle");
        this.sourceMonid = style(button("Gemini via Monid", "Write views with Gemini through Monid, on the Monid key alone", () -> setViaMonid(true)), "toggle");
        this.clearBtn = button("Clear", "Clear the session log", () -> {
            cancel();
            views.clear();
            log.getChildren().clear();
            history.clear();
            source = "";
            show();
        });

        key.setText(OpenAICompatibleSseClient.defaultApiKey());
        key.setPromptText("Optional for local Ollama / vLLM");
        base.textProperty().addListener((o, old, value) -> {
            key.clear();
            describe();
        });
        input.setPromptText("Describe a native view to stream…");
        input.setOnAction(e -> submit());
        input.textProperty().addListener((o, a, b) -> updateButtons());
        hostLabel.setWrapText(true);
        hostLabel.setMaxWidth(184);
        modelLabel.setWrapText(true);
        modelLabel.setMaxWidth(184);
        base.setAccessibleText("Base URL");
        model.setAccessibleText("Model");
        key.setAccessibleText("API key");
        var source = new VBox(8, label("WRITTEN BY", "micro", "muted"), row(6, sourceEndpoint, sourceMonid),
                wrapMuted("Gemini via Monid needs only MONID_API_KEY: " + MonidModel.PROVIDER + " " + MonidModel.ENDPOINT
                        + ", priced before each call. The reply arrives whole after 10 to 40 seconds, then renders."));
        setShown(source, monidModel != null);
        fields = style(new VBox(8,
                label("ENDPOINT SETTINGS", "micro", "heavy"),
                source,
                label("BASE URL", "micro", "muted"), base,
                label("MODEL", "micro", "muted"), model,
                label("API KEY", "micro", "muted"), key,
                label("Changing the base URL clears the stored key.", "muted"),
                row(8, gap(), button("Done", null, () -> {
                    app.plot().closeSettings();
                    if (log.getChildren().isEmpty()) show();
                }))), "fields");
        fields.setPrefWidth(344);
        this.settingsBtn = button("Settings", "Configure endpoint and API key", () -> app.plot().settings(fields));
        this.envBlock = style(new VBox(6,
                label("ENVIRONMENT", "micro", "muted"),
                label("OPENAI_BASE_URL", "micro", "env-var"),
                label("OPENAI_API_KEY", "micro", "env-var"),
                label("OPENAI_MODEL", "micro", "env-var"),
                label("MONID_API_KEY", "micro", "env-var"),
                wrapMuted("Works with OpenAI, OpenUI Gateway, and local Ollama. With only MONID_API_KEY, Gemini writes the views through Monid.")), "sidebar-guide");
        model.textProperty().addListener((o, old, next) -> describe());
        key.textProperty().addListener((o, old, next) -> describe());
        describe();
        status(statusText, statusDot, "IDLE", "idle");
        updateButtons();
    }

    /** The Monid function tools for the client. Cancelling a call cancels it at Monid too. */
    static OpenAICompatibleSseClient.Tools chatTools(MonidChatTools tools) {
        return new OpenAICompatibleSseClient.Tools() {
            @Override public String json() { return MonidChatTools.toolsJson(); }
            @Override public CompletableFuture<OpenAICompatibleSseClient.ToolOutcome> call(String name, String arguments) {
                var call = tools.call(name, arguments);
                var outcome = call.thenApply(r -> new OpenAICompatibleSseClient.ToolOutcome(r.content(), r.line(), r.ok()));
                outcome.whenComplete((r, e) -> { if (outcome.isCancelled()) call.cancel(true); });
                return outcome;
            }
        };
    }

    /**
     * Serves a view's queries only once its reply has streamed to the end. A reply that was
     * stopped or cut off keeps its preview, but its queries never run, so Stop never starts a paid call.
     */
    static ToolProvider afterAnswer(ToolProvider tools, BooleanSupplier answered) {
        return new ToolProvider() {
            @Override public CompletableFuture<?> call(String tool, Map<String, Object> args) {
                return answered.getAsBoolean() ? tools.call(tool, args) : new CompletableFuture<>();
            }
            @Override public java.util.Set<String> toolNames() { return tools.toolNames(); }
        };
    }

    private String hostOf(String url) {
        try {
            URI uri = URI.create(url.strip());
            if (uri.getHost() == null) return url.strip();
            return uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost();
        } catch (IllegalArgumentException ignored) {
            return url.strip();
        }
    }

    private boolean isLocalEndpoint() {
        String h = hostOf(base.getText()).toLowerCase();
        return h.startsWith("localhost") || h.startsWith("127.0.0.1") || h.startsWith("[::1]");
    }

    private boolean missingRemoteKey() {
        return key.getText().isBlank() && !isLocalEndpoint();
    }

    private void setViaMonid(boolean on) {
        viaMonid = on && monidModel != null;
        describe();
        if (log.getChildren().isEmpty()) show();
    }

    boolean viaMonid() { return viaMonid; }

    private void describe() {
        sourceEndpoint.pseudoClassStateChanged(ON, !viaMonid);
        sourceMonid.pseudoClassStateChanged(ON, viaMonid);
        keyBadge.getStyleClass().removeAll("signal", "ochre-text", "ok-text", "muted");
        if (viaMonid) {
            hostLabel.setText("api.monid.ai");
            modelLabel.setText("Gemini via " + MonidModel.PROVIDER + " " + MonidModel.ENDPOINT);
            keyBadge.setText("[ MONID KEY ]");
            keyBadge.getStyleClass().add("ok-text");
            return;
        }
        hostLabel.setText(hostOf(base.getText()));
        modelLabel.setText(model.getText().isBlank() ? "No model set" : model.getText().strip());
        if (!key.getText().isBlank()) {
            keyBadge.setText("[ KEY SET ]");
            keyBadge.getStyleClass().add("ok-text");
        } else if (isLocalEndpoint()) {
            keyBadge.setText("[ LOCAL · NO KEY ]");
            keyBadge.getStyleClass().add("muted");
        } else {
            keyBadge.setText("[ NO API KEY ]");
            keyBadge.getStyleClass().add("ochre-text");
        }
    }

    private void updateButtons() {
        clearBtn.setDisable(log.getChildren().isEmpty() && request == null);
        send.setDisable(request == null && input.getText().isBlank());
    }

    void setGuideVisible(boolean visible) {
        setShown(envBlock, visible);
    }

    VBox connection() {
        var configure = button("Configure…", "Open endpoint settings", () -> app.plot().settings(fields));
        configure.setMaxWidth(Double.MAX_VALUE);
        var top = style(new VBox(8,
                hostLabel,
                modelLabel,
                keyBadge,
                row(6, statusDot, statusText),
                configure), "inset");
        return new VBox(0, top, gap(), envBlock);
    }

    private static Label wrapMuted(String text) {
        var l = label(text, "muted", "guide-copy");
        l.setWrapText(true);
        return l;
    }

    Button settingsButton() { return settingsBtn; }
    Button clearButton() { return clearBtn; }
    Label monidBadge() { return monidBadge; }

    HBox composer() {
        return style(row(8, label(">", "micro", "signal"), expand(input), send), "composer");
    }

    void show() {
        var plot = app.plot();
        if (log.getChildren().isEmpty()) {
            var prompts = new FlowPane(8, 8);
            for (String[] ex : EXAMPLES) {
                prompts.getChildren().add(button(ex[0], ex[1], () -> {
                    input.setText(ex[1]);
                    input.requestFocus();
                    input.end();
                }));
            }
            var card = style(new VBox(12,
                    label("01  /  LIVE SESSION", "micro", "muted"),
                    label("Stream any OpenUI view from an LLM", "heading"),
                    hint()), "empty");
            if (missingRemoteKey() && !viaMonid) {
                var keyRow = style(row(12,
                        expand(wrapMuted("No API key configured for " + hostOf(base.getText())
                                + ". Add a key in Settings or switch Base URL to local Ollama.")),
                        button("Configure key", "Open endpoint settings", () -> app.plot().settings(fields))), "key-callout");
                card.getChildren().add(keyRow);
            }
            card.getChildren().addAll(label("SAMPLE PROMPTS", "micro", "muted"), prompts);
            plot.content.getChildren().setAll(card);
            status(statusText, statusDot, "IDLE", "idle");
        } else {
            plot.content.getChildren().setAll(log);
        }
        app.liveTitle("LIVE", modelTitle(), source);
        updateButtons();
    }

    private String modelTitle() {
        if (viaMonid) return "GEMINI VIA MONID";
        return model.getText().isBlank() ? "SESSION" : model.getText().strip().toUpperCase(Locale.ROOT);
    }

    private Label hint() {
        var message = label(viaMonid
                ? "Gemini writes each view through Monid (" + MonidModel.PROVIDER + " " + MonidModel.ENDPOINT
                  + ", $0.00015 a call), and the view's Query calls run on the same Monid key. The reply arrives whole after 10 to 40 seconds, then renders. It is not streamed."
                : "Connect any OpenAI-compatible /v1/chat/completions endpoint. Responses stream directly into native JavaFX controls.", "muted");
        message.setWrapText(true);
        return message;
    }

    void theme(boolean dark) {
        views.forEach(v -> v.setDark(dark));
    }

    void cancel() {
        if (request == null) return;
        generation++;
        request.cancel(true);
        finish("Stopped. Send a new prompt to continue.");
    }

    private void submit() {
        if (request != null) { cancel(); return; }
        if (!input.getText().isBlank()) send(input.getText().strip(), "INPUT");
    }

    private void followUp(String message, Object context, Map<String, Object> fields) {
        if (request != null) return;
        String prompt = message + (context == null ? "" : "\nContext   " + context)
                + (fields == null || fields.isEmpty() ? "" : "\nFields   " + fields);
        send(prompt, "@ToAssistant");
    }

    private void send(String prompt, String origin) {
        String url = base.getText().strip();
        if (!viaMonid && (!valid(url) || model.getText().isBlank())) {
            app.plot().content.getChildren().setAll(log);
            log.getChildren().add(errorBox("Set an HTTP(S) base URL and a model in Settings."));
            updateButtons();
            return;
        }
        app.plot().closeSettings();
        int token = ++generation;
        input.clear();
        send.setText("Stop");
        send.setDisable(false);
        status(statusText, statusDot, "CONNECTING", "warn");
        source = "";
        app.liveTitle("LIVE", modelTitle(), source);
        var view = app.liveView();
        var answered = new AtomicBoolean();
        if (monidProvider != null) view.setToolProvider(afterAnswer(monidProvider, answered::get));
        views.add(view);
        view.setAssistantListener(this::followUp);
        var text = label(prompt, "log-prompt");
        text.setWrapText(true);
        var output = label("OUTPUT  /  " + (viaMonid ? "Gemini via Monid" : model.getText()), "micro", "muted");
        log.getChildren().addAll(label("%02d  /  %s".formatted(views.size(), origin), "micro", "signal"),
                text, output, view);
        app.plot().content.getChildren().setAll(log);
        app.plot().paper.setVvalue(1);
        updateButtons();
        var messages = new ArrayList<>(history);
        messages.add(new OpenAICompatibleSseClient.Message("user", prompt));
        raw.setLength(0);
        dirty = false;
        if (viaMonid) {
            ask(prompt, messages, view, output, token, answered);
            return;
        }
        try {
            String extraPrompt = monidProvider != null ? MonidToolProvider.systemPromptSnippet() : "";
            request = client.streamCompletion(url, key.getText().strip(), model.getText().strip(), messages,
                    extraPrompt, chatTools,
                    step -> {
                        if (generation != token) return;
                        status(statusText, statusDot, "CALLING TOOLS", "warn");
                        step(output, step);
                    },
                    delta -> {
                        if (generation != token) return;
                        raw.append(delta);
                        status(statusText, statusDot, "STREAMING", "active");
                        dirty = true;
                    }, () -> {
                        if (generation != token) return;
                        completed(view, messages, answered);
                    }, error -> { if (generation == token) finish(error); });
            // The button reads Stop now that there is a request to stop.
            if (request != null) updateButtons();
        } catch (IllegalArgumentException ex) {
            finish("Check the endpoint and API key format in Settings.");
        }
    }

    private void completed(OpenUIView view, List<OpenAICompatibleSseClient.Message> messages, AtomicBoolean answered) {
        // Only a reply that ran to the end may run its queries; a stopped one keeps its preview.
        answered.set(true);
        finish(null);
        if (!view.getErrors().isEmpty() || view.getChildren().isEmpty()) {
            status(statusText, statusDot, "ERROR", "error");
            log.getChildren().add(errorBox(view.getErrors().isEmpty()
                    ? "No OpenUI root received. Check the model and try again."
                    : view.getErrors().get(0).toString()));
        } else {
            history.add(messages.get(messages.size() - 1));
            history.add(new OpenAICompatibleSseClient.Message("assistant", source));
        }
    }

    /**
     * Asks Gemini through Monid for the view: first the price check, shown as a line, then one
     * call. The endpoint answers with the whole reply, so it is pushed into the view in one piece
     * through the same path a stream takes.
     */
    private void ask(String prompt, List<OpenAICompatibleSseClient.Message> messages, OpenUIView view, Label output, int token,
                     AtomicBoolean answered) {
        String previous = null;
        for (int i = history.size() - 1; i >= 0 && previous == null; i--) {
            if ("assistant".equals(history.get(i).role())) previous = history.get(i).content();
        }
        String last = previous;
        var result = new CompletableFuture<Void>();
        var inner = new AtomicReference<CompletableFuture<?>>();
        request = result;
        status(statusText, statusDot, "PRICING", "warn");
        CompletableFuture<MonidModel.Reply> reply = monidModel.quote().thenCompose(quote -> {
            boolean allowed = !Boolean.FALSE.equals(quote.get("allowed"));
            javafx.application.Platform.runLater(() -> {
                if (generation != token) return;
                step(output, new OpenAICompatibleSseClient.ToolOutcome("", "model " + MonidModel.PROVIDER + " " + MonidModel.ENDPOINT
                        + " · " + quote.get("text") + (allowed ? " · waiting for the whole reply" : " · refused"), allowed));
                status(statusText, statusDot, "WAITING", "warn");
            });
            var ask = monidModel.ask(MonidModel.systemPrompt(), last, prompt);
            inner.set(ask);
            return ask;
        });
        result.whenComplete((ignored, failure) -> {
            if (!result.isCancelled()) return;
            var running = inner.get();
            if (running != null) running.cancel(true);
            reply.cancel(true);
        });
        reply.whenComplete((answer, failure) -> javafx.application.Platform.runLater(() -> {
            if (generation != token || result.isDone()) return;
            result.complete(null);
            if (failure != null) {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                finish("Gemini via Monid failed. " + cause.getMessage());
                return;
            }
            var r = answer.receipt();
            String sent = String.format(Locale.ROOT, "%,d", answer.prompt().text().length());
            String left = answer.prompt().dropped().isEmpty() ? "" : ", without its " + String.join(" and ", answer.prompt().dropped().stream()
                    .map(h -> h.replace("#", "").strip().toLowerCase(Locale.ROOT)).toList()) + " sections";
            step(output, new OpenAICompatibleSseClient.ToolOutcome("", "model reply · " + String.format(Locale.ROOT, "%,d", answer.text().length())
                    + " characters, whole, after " + (r.cached() ? "cache" : String.format(Locale.ROOT, "%.1f s", r.durationMs() / 1000.0))
                    + " · prompt " + sent + " of " + String.format(Locale.ROOT, "%,d", MonidModel.MAX_PROMPT) + " characters" + left
                    + (answer.prompt().withPrevious() ? ", with the previous view" : ""), true));
            raw.append(answer.text());
            dirty = true;
            completed(view, messages, answered);
        }));
    }

    /** A line above the output for each Monid call the model makes before it answers. */
    private void step(Label output, OpenAICompatibleSseClient.ToolOutcome step) {
        int at = log.getChildren().indexOf(output);
        if (at < 0) return;
        var line = label("TOOL  /  " + step.line(), "micro", step.ok() ? "muted" : "signal");
        line.getStyleClass().add("receipt-line");
        line.setWrapText(true);
        log.getChildren().add(at, line);
    }

    /** A receipt line in the session log for each Monid run the streamed views make. */
    void receipt(MonidReceipt r) {
        if (views.isEmpty()) return;
        String time = r.cached() ? "cached" : r.durationMs() < 1000 ? r.durationMs() + " ms"
                : String.format(java.util.Locale.ROOT, "%.1f s", r.durationMs() / 1000.0);
        String estimate = r.estimateUsd() == null || r.cached() ? "" : "  /  estimated " + r.estimateText();
        var line = label("RECEIPT  /  " + r.provider() + " " + r.endpoint() + "  /  billed " + r.costText()
                + estimate + "  /  " + time + (r.runId().isEmpty() ? "" : "  /  run " + r.runId()), "micro",
                "COMPLETED".equals(r.status()) ? "ok-text" : "signal");
        line.getStyleClass().add("receipt-line");
        line.setWrapText(true);
        log.getChildren().add(line);
    }

    private static final javafx.css.PseudoClass ON = javafx.css.PseudoClass.getPseudoClass("on");

    private static boolean valid(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private HBox errorBox(String message) {
        var error = label(message, "error");
        error.setWrapText(true);
        return style(row(12, expand(error), button("Open Settings", null, () -> app.plot().settings(fields))), "error-box");
    }

    /** Multiple SSE events may arrive in one FX pulse. Reconcile their combined text once. */
    void drain(boolean finish) {
        if (!dirty && !finish) return;
        String next = Fences.clean(raw.toString(), finish);
        app.receive(next.substring(source.length()), next, finish);
        source = next;
        dirty = false;
    }

    private void finish(String error) {
        request = null;
        send.setText("Send");
        drain(true);
        if (error != null) log.getChildren().add(errorBox(error));
        status(statusText, statusDot, error == null ? "COMPLETE" : "STOPPED", error == null ? "idle" : "error");
        updateButtons();
        if (log.getScene() != null) app.plot().paper.setVvalue(1);
    }
}
