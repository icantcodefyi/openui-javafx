package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Interactive JavaFX Playground for {@code openui-javafx}.
 *
 * <p>Run with: {@code ./gradlew :examples:run}
 *
 * <p>Modes:
 * <ul>
 *   <li><b>Offline Replay:</b> Streams 6 bundled OpenUI Lang programs at realistic random chunk sizes (no API key required).</li>
 *   <li><b>Live LLM Mode:</b> Streams from any OpenAI-compatible Chat Completions SSE endpoint
 *       ({@code OPENAI_BASE_URL}, {@code OPENAI_API_KEY}, {@code OPENAI_MODEL}); {@code @ToAssistant} actions trigger follow-up turns.</li>
 *   <li><b>82-Component Gallery:</b> Live categorized showcase of every standard OpenUI component.</li>
 * </ul>
 */
public final class Playground extends Application {

    enum Mode { REPLAY, LIVE, GALLERY }

    private record DemoEntry(String title, String resourcePath) {
        @Override public String toString() { return title; }
    }

    private static final List<DemoEntry> DEMOS = List.of(
            new DemoEntry("1. Cloud Ops & SRE Dashboard", "/dev/openuifx/examples/demos/01-ops-dashboard.openui"),
            new DemoEntry("2. Flight Booking Form (Validation)", "/dev/openuifx/examples/demos/02-flight-booking.openui"),
            new DemoEntry("3. Kyoto 5-Day Trip Itinerary", "/dev/openuifx/examples/demos/03-trip-itinerary.openui"),
            new DemoEntry("4. Q4 Product Analytics Report", "/dev/openuifx/examples/demos/04-analytics-report.openui"),
            new DemoEntry("5. Security & API Settings Panel", "/dev/openuifx/examples/demos/05-settings-panel.openui"),
            new DemoEntry("6. Developer Hardware Storefront", "/dev/openuifx/examples/demos/06-product-catalog.openui")
    );

    private final Random random = new Random(42);
    private final OpenAICompatibleSseClient sseClient = new OpenAICompatibleSseClient();
    private final List<OpenAICompatibleSseClient.Message> chatHistory = new ArrayList<>();

    private OpenUIView uiView;
    private BorderPane rootPane;
    private TextArea codeView;
    private Label streamStatsLabel;
    private Label eventToastLabel;
    private HBox replayControlsBar;
    private HBox galleryControlsBar;
    private VBox liveChatBar;
    private ComboBox<DemoEntry> demoPicker;
    private ComboBox<String> galleryPicker;
    private Slider speedSlider;
    private Button playPauseBtn;
    private TextField chatInput;
    private TextField modelField;
    private TextField baseUrlField;

    private Mode currentMode = Mode.REPLAY;
    private Timeline replayTimeline;
    private String replaySource = "";
    private int replayCursor = 0;
    private boolean replayPaused = false;
    private boolean darkMode = false;
    private final StringBuilder liveSourceBuffer = new StringBuilder();
    private int livePushedLength = 0;
    private boolean liveStreaming = false;

    @Override
    public void start(Stage stage) {
        Scene scene = scene();
        stage.setTitle("OpenUI Playground");
        stage.setScene(scene);
        stage.show();
        startDemoReplay(DEMOS.get(0));
    }

    Scene scene() {
        uiView = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        uiView.setAssistantListener(this::handleAssistantAction);
        uiView.setActionListener(event -> showEventToast(event.type() + ": "
                + (event.humanFriendlyMessage() != null ? event.humanFriendlyMessage() : event.params())));
        uiView.setUrlOpener(url -> getHostServices().showDocument(url));

        rootPane = new BorderPane();
        rootPane.getStyleClass().add("openui-root");

        rootPane.setTop(buildTopBar());
        rootPane.setCenter(buildSplitContent());
        rootPane.setBottom(buildBottomBar());

        Scene scene = new Scene(rootPane, 1380, 860);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());

        return scene;
    }

    void snapshot(Mode mode, boolean dark, double progress) {
        if (dark) {
            rootPane.getStyleClass().add("openui-dark");
            uiView.setDark(true);
        }
        if (mode != Mode.REPLAY) {
            var toggles = rootPane.lookupAll(".openui-tab-trigger");
            toggles.stream().filter(t -> ((ToggleButton)t).getText().startsWith(mode==Mode.LIVE ? "Live" : "82")).forEach(t -> ((ToggleButton)t).fire());
        } else {
            switchMode(mode);
            while (replayCursor < progress * replaySource.length()) tickReplay();
            if (progress == 1) tickReplay();
            stopReplay();
        }
        uiView.flush();
    }

    private VBox buildTopBar() {
        Label brand = new Label("openui-javafx");
        brand.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-text-fill: -oui-accent;");
        Label badge = new Label("82/82 Native JavaFX");
        badge.getStyleClass().addAll("openui-tag", "openui-tag-info", "openui-tag-label");

        ToggleGroup modeGroup = new ToggleGroup();
        ToggleButton btnReplay = makeModeToggle("Offline Replay", Mode.REPLAY, modeGroup, true);
        ToggleButton btnLive = makeModeToggle("Live LLM (SSE)", Mode.LIVE, modeGroup, false);
        ToggleButton btnGallery = makeModeToggle("82-Component Gallery", Mode.GALLERY, modeGroup, false);
        HBox modeBar = new HBox(4, btnReplay, btnLive, btnGallery);
        modeBar.getStyleClass().add("openui-tabs-bar");

        ToggleButton themeBtn = new ToggleButton("Dark Mode");
        themeBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-small");
        themeBtn.setOnAction(e -> {
            darkMode = themeBtn.isSelected();
            themeBtn.setText(darkMode ? "Light Mode" : "Dark Mode");
            if (darkMode) {
                if (!rootPane.getStyleClass().contains("openui-dark")) rootPane.getStyleClass().add("openui-dark");
            } else {
                rootPane.getStyleClass().remove("openui-dark");
            }
            uiView.setDark(darkMode);
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row1 = new HBox(12, brand, badge, modeBar, spacer, themeBtn);
        row1.setAlignment(Pos.CENTER_LEFT);
        row1.setPadding(new Insets(10, 16, 8, 16));
        row1.setStyle("-fx-background-color: -oui-surface; -fx-border-color: transparent transparent -oui-border transparent; -fx-border-width: 0 0 1 0;");

        // Contextual sub-bars
        replayControlsBar = buildReplayBar();
        galleryControlsBar = buildGalleryBar();
        galleryControlsBar.setVisible(false);
        galleryControlsBar.setManaged(false);

        return new VBox(0, row1, replayControlsBar, galleryControlsBar);
    }

    private ToggleButton makeModeToggle(String text, Mode mode, ToggleGroup group, boolean selected) {
        ToggleButton tb = new ToggleButton(text);
        tb.setToggleGroup(group);
        tb.setSelected(selected);
        tb.getStyleClass().add("openui-tab-trigger");
        if (selected) tb.getStyleClass().add("openui-tab-trigger-active");
        tb.selectedProperty().addListener((obs, o, n) -> {
            if (n) {
                if (!tb.getStyleClass().contains("openui-tab-trigger-active")) {
                    tb.getStyleClass().add("openui-tab-trigger-active");
                }
                switchMode(mode);
            } else {
                tb.getStyleClass().remove("openui-tab-trigger-active");
            }
        });
        return tb;
    }

    private HBox buildReplayBar() {
        demoPicker = new ComboBox<>();
        demoPicker.getItems().addAll(DEMOS);
        demoPicker.getSelectionModel().selectFirst();
        demoPicker.getStyleClass().add("openui-select");
        demoPicker.setPrefWidth(290);
        demoPicker.setOnAction(e -> {
            DemoEntry sel = demoPicker.getValue();
            if (sel != null) startDemoReplay(sel);
        });

        playPauseBtn = new Button("Pause");
        playPauseBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-small");
        playPauseBtn.setOnAction(e -> togglePauseReplay());

        Button restartBtn = new Button("Replay");
        restartBtn.getStyleClass().addAll("openui-btn", "openui-btn-primary", "openui-btn-small");
        restartBtn.setOnAction(e -> {
            DemoEntry sel = demoPicker.getValue();
            if (sel != null) startDemoReplay(sel);
        });

        Button instantBtn = new Button("Render Instant");
        instantBtn.getStyleClass().addAll("openui-btn", "openui-btn-tertiary", "openui-btn-small");
        instantBtn.setOnAction(e -> finishReplayInstantly());

        Label speedLbl = new Label("Speed:");
        speedLbl.getStyleClass().add("openui-form-hint");
        speedSlider = new Slider(15, 160, 65);
        speedSlider.setPrefWidth(130);

        HBox bar = new HBox(10, new Label("Demo:"), demoPicker, playPauseBtn, restartBtn, instantBtn, speedLbl, speedSlider);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 16, 8, 16));
        bar.setStyle("-fx-background-color: -oui-surface-sunk; -fx-border-color: transparent transparent -oui-border transparent; -fx-border-width: 0 0 1 0;");
        return bar;
    }

    private HBox buildGalleryBar() {
        Map<String, String> categories = ComponentGalleryBuilder.categories();
        galleryPicker = new ComboBox<>();
        galleryPicker.getItems().addAll(categories.keySet());
        galleryPicker.getSelectionModel().selectFirst();
        galleryPicker.getStyleClass().add("openui-select");
        galleryPicker.setPrefWidth(260);
        galleryPicker.setOnAction(e -> renderSelectedGallery());

        Button streamGalleryBtn = new Button("Stream This Group");
        streamGalleryBtn.getStyleClass().addAll("openui-btn", "openui-btn-primary", "openui-btn-small");
        streamGalleryBtn.setOnAction(e -> {
            String key = galleryPicker.getValue();
            String src = ComponentGalleryBuilder.categories().getOrDefault(key, "");
            startTextReplay(src);
        });

        HBox bar = new HBox(10, new Label("Category:"), galleryPicker, streamGalleryBtn);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 16, 8, 16));
        bar.setStyle("-fx-background-color: -oui-surface-sunk; -fx-border-color: transparent transparent -oui-border transparent; -fx-border-width: 0 0 1 0;");
        return bar;
    }

    private SplitPane buildSplitContent() {
        // Left: OpenUI Lang source viewer + optional Live Chat bar
        Label codeHdr = new Label("OpenUI Lang Stream");
        codeHdr.setStyle("-fx-font-weight: 700; -fx-text-fill: #E2E8F0; -fx-font-size: 12.5px;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        streamStatsLabel = new Label("Idle");
        streamStatsLabel.setStyle("-fx-font-family: 'JetBrains Mono', 'SF Mono', monospace; -fx-font-size: 11px; -fx-text-fill: #94A3B8;");

        HBox codeTop = new HBox(8, codeHdr, sp, streamStatsLabel);
        codeTop.setAlignment(Pos.CENTER_LEFT);
        codeTop.setPadding(new Insets(8, 12, 8, 12));
        codeTop.setStyle("-fx-background-color: #1E293B;");

        codeView = new TextArea();
        codeView.setEditable(false);
        codeView.setWrapText(true);
        codeView.setStyle(
                "-fx-font-family: 'JetBrains Mono', 'SF Mono', 'Menlo', monospace; " +
                "-fx-font-size: 12px; " +
                "-fx-control-inner-background: #0F172A; " +
                "-fx-text-fill: #E2E8F0; " +
                "-fx-background-color: #0F172A; " +
                "-fx-border-width: 0;"
        );
        VBox.setVgrow(codeView, Priority.ALWAYS);

        liveChatBar = buildLiveChatBar();
        liveChatBar.setVisible(false);
        liveChatBar.setManaged(false);

        VBox leftPane = new VBox(0, codeTop, codeView, liveChatBar);

        // Right: Live native JavaFX OpenUIView inside smooth ScrollPane
        ScrollPane rightScroll = new ScrollPane(uiView);
        rightScroll.setFitToWidth(true);
        rightScroll.setStyle("-fx-background-color: -oui-bg; -fx-background: -oui-bg;");

        SplitPane split = new SplitPane(leftPane, rightScroll);
        split.setOrientation(Orientation.HORIZONTAL);
        split.setDividerPositions(0.35);
        return split;
    }

    private VBox buildLiveChatBar() {
        baseUrlField = new TextField(OpenAICompatibleSseClient.defaultBaseUrl());
        baseUrlField.getStyleClass().add("openui-input");
        baseUrlField.setPromptText("OPENAI_BASE_URL");
        HBox.setHgrow(baseUrlField, Priority.ALWAYS);

        modelField = new TextField(OpenAICompatibleSseClient.defaultModel());
        modelField.getStyleClass().add("openui-input");
        modelField.setPromptText("OPENAI_MODEL");
        modelField.setPrefWidth(150);

        HBox cfgRow = new HBox(6, baseUrlField, modelField);

        chatInput = new TextField();
        chatInput.getStyleClass().add("openui-input");
        chatInput.setPromptText("Ask for any dashboard, form, itinerary, or chart...");
        HBox.setHgrow(chatInput, Priority.ALWAYS);

        Button sendBtn = new Button("Stream UI");
        sendBtn.getStyleClass().addAll("openui-btn", "openui-btn-primary", "openui-btn-small");
        sendBtn.setOnAction(e -> sendLivePrompt(chatInput.getText()));
        chatInput.setOnAction(e -> sendLivePrompt(chatInput.getText()));

        HBox inputRow = new HBox(6, chatInput, sendBtn);
        VBox box = new VBox(6, cfgRow, inputRow);
        box.setPadding(new Insets(10));
        box.setStyle("-fx-background-color: -oui-surface; -fx-border-color: -oui-border transparent transparent transparent; -fx-border-width: 1 0 0 0;");
        return box;
    }

    private HBox buildBottomBar() {
        eventToastLabel = new Label("Ready — Offline Replay active (no API key needed).");
        eventToastLabel.getStyleClass().add("openui-form-hint");
        HBox bar = new HBox(eventToastLabel);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6, 16, 6, 16));
        bar.setStyle("-fx-background-color: -oui-surface; -fx-border-color: -oui-border transparent transparent transparent; -fx-border-width: 1 0 0 0;");
        return bar;
    }

    // ── Mode switching ───────────────────────────────────────────────────────

    private void switchMode(Mode mode) {
        stopReplay();
        this.currentMode = mode;

        replayControlsBar.setVisible(mode == Mode.REPLAY);
        replayControlsBar.setManaged(mode == Mode.REPLAY);
        galleryControlsBar.setVisible(mode == Mode.GALLERY);
        galleryControlsBar.setManaged(mode == Mode.GALLERY);
        liveChatBar.setVisible(mode == Mode.LIVE);
        liveChatBar.setManaged(mode == Mode.LIVE);

        switch (mode) {
            case REPLAY -> {
                DemoEntry sel = demoPicker.getValue();
                if (sel != null) startDemoReplay(sel);
            }
            case GALLERY -> renderSelectedGallery();
            case LIVE -> {
                showEventToast("Live Mode — reads OPENAI_BASE_URL / OPENAI_API_KEY / OPENAI_MODEL. Enter a prompt below.");
                streamStatsLabel.setText("Live SSE Ready");
            }
        }
    }

    // ── Offline Replay ───────────────────────────────────────────────────────

    private void startDemoReplay(DemoEntry demo) {
        String text = loadResourceText(demo.resourcePath());
        showEventToast("Streaming demo: " + demo.title());
        startTextReplay(text);
    }

    private void startTextReplay(String source) {
        stopReplay();
        replaySource = source;
        replayCursor = 0;
        replayPaused = false;
        playPauseBtn.setText("Pause");
        uiView.reset();
        codeView.setText("\u258B");

        replayTimeline = new Timeline(new KeyFrame(Duration.millis(28), e -> tickReplay()));
        replayTimeline.setCycleCount(Timeline.INDEFINITE);
        replayTimeline.play();
    }

    private void tickReplay() {
        if (replayPaused) return;
        if (replayCursor >= replaySource.length()) {
            stopReplay();
            uiView.finish();
            codeView.setText(replaySource);
            streamStatsLabel.setText("Done · " + replaySource.length() + " chars");
            return;
        }

        int speed = (int) Math.max(10, speedSlider.getValue());
        int maxChunk = Math.max(4, speed / 3);
        int chunkSize = 2 + random.nextInt(maxChunk);
        int next = Math.min(replaySource.length(), replayCursor + chunkSize);
        String delta = replaySource.substring(replayCursor, next);
        replayCursor = next;

        uiView.push(delta);
        codeView.setText(replaySource.substring(0, replayCursor) + "\u258B");
        codeView.setScrollTop(Double.MAX_VALUE);
        int pct = (int) ((replayCursor * 100.0) / Math.max(1, replaySource.length()));
        streamStatsLabel.setText("Streaming " + pct + "% · " + replayCursor + "/" + replaySource.length() + " chars");
    }

    private void togglePauseReplay() {
        if (replayTimeline == null) return;
        replayPaused = !replayPaused;
        playPauseBtn.setText(replayPaused ? "Resume" : "Pause");
    }

    private void finishReplayInstantly() {
        if (replaySource.isEmpty()) return;
        stopReplay();
        if (replayCursor < replaySource.length()) {
            uiView.push(replaySource.substring(replayCursor));
            replayCursor = replaySource.length();
        }
        uiView.finish();
        codeView.setText(replaySource);
        streamStatsLabel.setText("Done · " + replaySource.length() + " chars");
    }

    private void stopReplay() {
        if (replayTimeline != null) {
            replayTimeline.stop();
            replayTimeline = null;
        }
    }

    // ── Component Gallery ────────────────────────────────────────────────────

    private void renderSelectedGallery() {
        String key = galleryPicker.getValue();
        String src = ComponentGalleryBuilder.categories().getOrDefault(key, "");
        uiView.reset();
        uiView.push(src);
        uiView.finish();
        codeView.setText(src);
        streamStatsLabel.setText("Gallery · " + key);
        showEventToast("Inspecting " + key + " — click 'Stream This Group' to watch incremental rendering.");
    }

    // ── Live LLM Mode ────────────────────────────────────────────────────────

    private void sendLivePrompt(String prompt) {
        if (prompt == null || prompt.isBlank() || liveStreaming) return;
        chatInput.clear();
        chatHistory.add(new OpenAICompatibleSseClient.Message("user", prompt.trim()));
        liveSourceBuffer.setLength(0);
        livePushedLength = 0;
        liveStreaming = true;
        uiView.reset();
        codeView.setText("\u258B");
        streamStatsLabel.setText("Connecting SSE...");
        showEventToast("Streaming live response for: \"" + prompt.trim() + "\"");

        sseClient.streamCompletion(
                baseUrlField.getText().trim(),
                OpenAICompatibleSseClient.defaultApiKey(),
                modelField.getText().trim(),
                chatHistory,
                delta -> {
                    liveSourceBuffer.append(delta);
                    String clean = stripCodeFences(liveSourceBuffer.toString());
                    if (clean.length() > livePushedLength) {
                        uiView.push(clean.substring(livePushedLength));
                        livePushedLength = clean.length();
                    }
                    codeView.setText(clean + "\u258B");
                    codeView.setScrollTop(Double.MAX_VALUE);
                    streamStatsLabel.setText("Live SSE · " + clean.length() + " chars");
                },
                () -> {
                    liveStreaming = false;
                    String finalSrc = stripCodeFences(liveSourceBuffer.toString());
                    if (finalSrc.length() > livePushedLength) {
                        uiView.push(finalSrc.substring(livePushedLength));
                        livePushedLength = finalSrc.length();
                    }
                    uiView.finish();
                    codeView.setText(finalSrc);
                    chatHistory.add(new OpenAICompatibleSseClient.Message("assistant", finalSrc));
                    streamStatsLabel.setText("Live Done · " + finalSrc.length() + " chars");
                    showEventToast("Live turn complete. Interactive controls & @ToAssistant actions are ready.");
                },
                err -> {
                    liveStreaming = false;
                    streamStatsLabel.setText("Error");
                    showEventToast("Live SSE error: " + err);
                }
        );
    }

    private void handleAssistantAction(String message, Object context, Map<String, Object> formState) {
        String summary = message + (formState == null || formState.isEmpty() ? "" : " | form=" + formState);
        showEventToast("@ToAssistant dispatched: " + summary);
        if (currentMode == Mode.LIVE) {
            sendLivePrompt(summary);
        }
    }

    private void showEventToast(String message) {
        if (eventToastLabel != null) {
            eventToastLabel.setText(message);
        }
    }

    private static String stripCodeFences(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl >= 0) s = s.substring(nl + 1);
        }
        if (s.endsWith("```")) {
            s = s.substring(0, s.length() - 3);
        }
        return s.trim();
    }

    private static String loadResourceText(String path) {
        try (InputStream in = Playground.class.getResourceAsStream(path)) {
            if (in == null) return "root = Stack([TextContent(\"Missing demo: " + path + "\")])";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "root = Stack([TextContent(\"Failed to load demo: " + e.getMessage() + "\")])";
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
