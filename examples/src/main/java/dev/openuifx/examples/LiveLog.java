package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static dev.openuifx.examples.SheetUI.*;

/** A numbered, session-local transcript. Only completed exchanges enter model history. */
final class LiveLog {
    private final Playground app;
    private final OpenAICompatibleSseClient client = new OpenAICompatibleSseClient();
    private final List<OpenAICompatibleSseClient.Message> history = new ArrayList<>();
    private final List<OpenUIView> views = new ArrayList<>();
    private final VBox log = new VBox(16);
    private final TextField input = style(new TextField(), "entry", "prompt");
    private final TextField base = style(new TextField(OpenAICompatibleSseClient.defaultBaseUrl()), "entry");
    private final TextField model = style(new TextField(OpenAICompatibleSseClient.defaultModel()), "entry");
    private final PasswordField key = style(new PasswordField(), "entry");
    private final Label endpoint = label("", "muted");
    private final Label status = label("", "micro", "signal");
    private final Button send = style(button("Send", "Send prompt", this::submit), "primary");
    private final VBox fields;
    private CompletableFuture<Void> request;
    private final StringBuilder raw = new StringBuilder();
    private boolean dirty;
    private String source = "";
    private int generation;

    LiveLog(Playground app) {
        this.app = app;
        key.setText(OpenAICompatibleSseClient.defaultApiKey());
        key.setPromptText("Optional for local servers");
        base.textProperty().addListener((o, old, value) -> key.clear());
        input.setPromptText("Describe a view to render…");
        input.setOnAction(e -> submit());
        endpoint.setWrapText(true);
        endpoint.setMaxWidth(180);
        base.setAccessibleText("Base URL");
        model.setAccessibleText("Model");
        key.setAccessibleText("API key");
        fields = style(new VBox(8, label("BASE URL", "micro"), base, label("MODEL", "micro"), model,
                label("API KEY", "micro"), key, label("Changing the URL clears the key.", "muted"),
                button("Done", null, () -> app.plot().closeSettings())), "fields");
        fields.setPrefWidth(344);
        model.textProperty().addListener((o, old, next) -> describe());
        key.textProperty().addListener((o, old, next) -> describe());
        describe();
    }

    private void describe() {
        endpoint.setText(model.getText() + "\n" + (key.getText().isBlank() ? "No API key" : "Key configured"));
    }

    VBox connection() { return style(new VBox(12, endpoint, status), "inset"); }
    Button settingsButton() {
        return button("Settings", null, () -> app.plot().settings(fields));
    }
    Button clearButton() {
        return button("Clear", "Clear the session log", () -> {
            cancel();
            views.clear();
            log.getChildren().clear();
            history.clear();
            source = "";
            show();
        });
    }
    HBox composer() {
        return style(row(8, label(">", "micro", "signal"), expand(input), send), "composer");
    }

    void show() {
        var plot = app.plot();
        if (log.getChildren().isEmpty()) {
            var example = button("Use example", null, () -> {
                input.setText("Plot weekly rainfall for two stations and add a table of daily readings.");
                input.requestFocus();
                input.end();
            });
            plot.content.getChildren().setAll(style(new VBox(12, label("01    /    INPUT", "micro", "signal"),
                    label("Start a session", "heading"),
                    hint(), example), "empty"));
            status.setText("IDLE");
        } else plot.content.getChildren().setAll(log);
        app.liveTitle("LIVE", source);
    }

    private Label hint() {
        var message = label("Check the endpoint in Settings, then enter a prompt below.", "muted");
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
        if (!valid(url) || model.getText().isBlank()) {
            app.plot().content.getChildren().setAll(log);
            log.getChildren().add(error("Set an HTTP(S) base URL and a model in Settings."));
            return;
        }
        app.plot().closeSettings();
        int token = ++generation;
        input.clear();
        send.setText("Stop");
        status.setText("CONNECTING");
        source = "";
        app.liveTitle("LIVE", source);
        var view = app.liveView();
        views.add(view);
        view.setAssistantListener(this::followUp);
        var text = label(prompt, "log-prompt");
        text.setWrapText(true);
        log.getChildren().addAll(label("%02d    /    %s".formatted(views.size(), origin), "micro", "signal"),
                text, label("OUTPUT    /    " + model.getText(), "micro", "muted"), view);
        app.plot().content.getChildren().setAll(log);
        app.plot().paper.setVvalue(1);
        var messages = new ArrayList<>(history);
        messages.add(new OpenAICompatibleSseClient.Message("user", prompt));
        raw.setLength(0);
        dirty = false;
        try {
            request = client.streamCompletion(url, key.getText().strip(), model.getText().strip(), messages,
                    delta -> {
                        if (generation != token) return;
                        raw.append(delta);
                        status.setText("STREAMING");
                        dirty = true;
                    }, () -> {
                        if (generation != token) return;
                        finish(null);
                        if (!view.getErrors().isEmpty() || view.getChildren().isEmpty()) {
                            status.setText("ERROR");
                            log.getChildren().add(error(view.getErrors().isEmpty()
                                    ? "No OpenUI root received. Check the model and try again."
                                    : view.getErrors().get(0).toString()));
                        } else {
                            history.add(messages.get(messages.size() - 1));
                            history.add(new OpenAICompatibleSseClient.Message("assistant", source));
                        }
                    }, error -> { if (generation == token) finish(error); });
        } catch (IllegalArgumentException ex) {
            finish("Check the endpoint and API key format in Settings.");
        }
    }

    private static boolean valid(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static String clean(String raw) {
        String text = raw.stripLeading();
        if (text.startsWith("```")) {
            int newline = text.indexOf('\n');
            if (newline < 0) return "";
            text = text.substring(newline + 1);
        }
        return text.replaceFirst("`{1,3}\\s*$", "").stripTrailing();
    }

    private Label error(String message) {
        var error = label(message, "error");
        error.setWrapText(true);
        return error;
    }

    /** Multiple SSE events may arrive in one FX pulse. Reconcile their combined text once. */
    void drain(boolean finish) {
        if (!dirty && !finish) return;
        String next = clean(raw.toString());
        String delta = next.startsWith(source) ? next.substring(source.length())
                : next.length() > source.length() ? next.substring(source.length()) : "";
        app.receive(delta, next, finish);
        source = next;
        dirty = false;
    }

    private void finish(String error) {
        request = null;
        send.setText("Send");
        drain(true);
        if (error != null) log.getChildren().add(error(error));
        status.setText(error == null ? "COMPLETE" : "STOPPED");
        if (log.getScene() != null) app.plot().paper.setVvalue(1);
    }
}
