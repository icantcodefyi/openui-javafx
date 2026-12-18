package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.monid.MonidToolProvider;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static dev.openuifx.examples.SheetUI.*;

/** Native Playground. The same scene is used by the desktop launcher and Screenshots. */
public final class Playground extends Application {
    enum Mode { REPLAY, GALLERY, LIVE, PASTE }
    record Demo(String name, String file) {
        String source() {
            try (var in = Objects.requireNonNull(Playground.class.getResourceAsStream("demos/" + file + ".openui"))) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    static final List<Demo> DEMOS = List.of(
            new Demo("Cloud operations", "01-ops-dashboard"),
            new Demo("Flight booking", "02-flight-booking"),
            new Demo("Kyoto itinerary", "03-trip-itinerary"),
            new Demo("Revenue report", "04-analytics-report"),
            new Demo("Access policy", "05-settings-panel"),
            new Demo("Workstations", "06-product-catalog"),
            new Demo("Live data via Monid", "07-monid-live-data"));
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    static final String MOD = System.getProperty("os.name").startsWith("Mac") ? "⌘" : "Ctrl+";
    private static final long DEMO_HOLD_NANOS = 2_400_000_000L;

    private final BorderPane root = style(new BorderPane(), "sheet");
    private final BorderPane center = new BorderPane();
    private final Plot plot = new Plot();
    private final InstrumentStrip strip = new InstrumentStrip();
    private final SourceTape tape = new SourceTape(this::toggleTape);
    private final Button find = navButton("Find component", MOD + "K", "Search · " + MOD + "K", this::find, "nav", "footer-nav");
    private final Button theme = navButton("Graphite", MOD + "D", "Switch paper and graphite · " + MOD + "D", this::theme, "nav", "theme");
    private final Circle stateDot = style(new Circle(3), "status-dot");
    private final Label state = label("", "micro");
    private final Label sheetNum = label("", "micro", "muted");
    private final Label sheetTitle = label("", "sheet-heading");
    private final Label progress = label("", "micro");
    private final Label notice = label("", "notice-text");
    private final HBox noticeBar = style(row(8, expand(notice), button("Dismiss", "Dismiss notice", this::dismissNotice)), "notice");
    private final VBox bottomDock = new VBox();
    private final HBox transportBar;
    private final Button play = style(button("Pause", "Play or pause · Space", this::toggle), "primary", "transport-btn");
    private final Button step = style(button("Step", "Pause and advance one chunk · .", this::step), "transport-btn");
    private final Button restartBtn = style(button("Restart", "Restart sheet · " + MOD + "R", this::restart), "transport-btn");
    private final Button presentBtn = style(button("Present", "Presentation reel 01→07 · " + MOD + "P", this::togglePresentation), "transport-btn");
    private final Button showSource = button("Source", "Show source inspector", this::toggleTape);
    private final MenuButton speeds = style(new MenuButton("1×"), "speed");
    private final TextField search = style(new TextField(), "entry");
    private final Button clearSearch = style(button("×", "Clear filter", () -> search.clear()), "clear-search");
    private final VBox index = new VBox();
    private final VBox controlsGuide;
    private final List<Button> demos = new ArrayList<>();
    private final Map<Mode, Button> modes = new EnumMap<>(Mode.class);
    private final Map<String, String> gallery = ComponentGalleryBuilder.snippets();
    private final List<String> allComponents = gallery.keySet().stream().sorted().toList();
    private final ListView<String> names = style(new ListView<>(), "catalog");
    private final DemoTools tools = new DemoTools();
    private final Random chunks = new Random(42);
    private final TapePosition position = new TapePosition(this::seek);
    private final LiveLog live;
    private final PasteBench bench = new PasteBench(this, this::toggleTape);
    private final VBox pasteGuide = style(new VBox(5,
            label("CONTROLS", "micro", "muted"),
            keymapRow(MOD + "↵", "Render"),
            keymapRow("⇧" + MOD + "↵", "Stream / stop"),
            keymapRow(MOD + "R", "Restart stream"),
            keymapRow("Esc", "Stop")), "sidebar-guide");
    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) { pulse(now); }
    };
    private VBox legendPane;
    private boolean dark, paused, presenting;
    private Mode mode;
    private OpenUIView view;
    private StreamMeter meter;
    private String source = "", component = "BarChart";
    private int sheet, cursor;
    private double speed = 1;
    private final CheckMenuItem unsettled = new CheckMenuItem("Show unsettled values");
    private long nextTick, demoHoldUntil;
    private boolean pendingMountHighlight;

    public Playground() {
        this(MonidToolProvider.fromEnv().orElse(null));
    }

    Playground(ToolProvider liveMonidProvider) {
        this.live = new LiveLog(this, liveMonidProvider);
        transportBar = style(row(12, label("TAPE", "micro"), expand(position), progress), "transport");
        noticeBar.setVisible(false);
        noticeBar.setManaged(false);
        sheetNum.setMinWidth(Region.USE_PREF_SIZE);
        sheetTitle.setMinWidth(Region.USE_PREF_SIZE);
        state.setMinWidth(Region.USE_PREF_SIZE);
        step.setGraphic(glyph(ICON_STEP, false));
        restartBtn.setGraphic(glyph(ICON_RESET, true));
        presentBtn.setGraphic(glyph(ICON_PRESENT, true));
        for (double value : new double[]{.5, 1, 1.5, 2, 3, 4}) {
            var item = new MenuItem(speedLabel(value));
            item.setOnAction(e -> {
                speed = value;
                speeds.setText(speedLabel());
                transport();
            });
            speeds.getItems().add(item);
        }
        // The view holds back values that could still change, such as a total over numbers still
        // arriving. This shows every value as soon as the parser can close it, as the reference does.
        unsettled.setOnAction(e -> { if (view != null) view.setShowUnsettledValues(unsettled.isSelected()); });
        speeds.getItems().addAll(new SeparatorMenuItem(), unsettled);
        speeds.setTooltip(new Tooltip("Playback speed"));
        controlsGuide = buildControlsGuide();
    }

    private VBox buildControlsGuide() {
        return style(new VBox(5,
                label("CONTROLS", "micro", "muted"),
                keymapRow("Space", "Play / pause"),
                keymapRow(".", "Step chunk"),
                keymapRow(MOD + "R", "Restart sheet"),
                keymapRow(MOD + "P", "Demo reel"),
                keymapRow(MOD + "[ ]", "Switch sheet")), "sidebar-guide");
    }

    private static HBox keymapRow(String keys, String desc) {
        var k = label(keys, "micro", "keymap-key");
        k.setMinWidth(52);
        return row(6, k, label(desc, "muted", "guide-copy"));
    }

    @Override public void start(Stage stage) {
        var rawArgs = getParameters() != null ? getParameters().getRaw() : List.<String>of();
        boolean launchDemo = rawArgs.contains("--demo");
        boolean launchDark = rawArgs.contains("--dark");
        stage.setTitle("OPENUI/FX  Playground");
        BrandMark.applyIcons(stage);
        stage.setScene(scene());
        if (launchDark) theme();
        if (launchDemo) enterPresentation();
        else restart();
        stage.setMinWidth(960);
        stage.setMinHeight(620);
        stage.show();
        if (rawArgs.contains("--smoke")) {
            smoke();
            Platform.runLater(stage::close);
        } else {
            timer.start();
        }
    }

    private void smoke() {
        // Replay the seeded chunks without waiting for the transport clock.
        while (cursor < source.length()) advance(chunkEnd(cursor));
        root.applyCss();
        root.layout();
        if (view.getScene() != root.getScene() || view.isStreaming()
                || !view.getErrors().isEmpty() || view.lookup(".openui-placeholder") != null) {
            throw new IllegalStateException("Incomplete Cloud operations replay: " + view.getErrors());
        }
        if (!(view.lookup(".text-field") instanceof TextField note)
                || !note.getText().contains("noon deployment")
                || view.lookupAll(".button").stream().noneMatch(node ->
                    node instanceof Button button && "Log handover".equals(button.getText()))) {
            throw new IllegalStateException("Missing shift log controls");
        }
        switchMode(Mode.PASTE);
        root.applyCss();
        root.layout();
        if (view.getScene() != root.getScene() || !view.getErrors().isEmpty()
                || view.lookup(".openui-placeholder") != null) {
            throw new IllegalStateException("Incomplete Paste & stream example: " + view.getErrors());
        }
        System.out.println("SMOKE OK");
    }

    @Override public void stop() {
        timer.stop();
        live.cancel();
    }

    Scene scene() { return scene(1380, 860); }

    Scene scene(int width, int height) {
        legendPane = legend();
        root.setLeft(legendPane);
        // TODO remove the system fallback when the component library always bundles Plex.
        if (Playground.class.getResource("/dev/openuifx/components/fonts/IBMPlexMono-Regular.ttf") == null)
            root.getStyleClass().add("system-fonts");
        center.setCenter(plot);
        root.setCenter(center);
        root.setRight(tape);
        root.setBottom(strip);
        Scene scene = new Scene(root, width, height);
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("compact"), width < 1180);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("playground.css")).toExternalForm());
        tape.prefWidthProperty().bind(scene.widthProperty().multiply(.30));
        ((Region) bench.pane()).prefWidthProperty().bind(scene.widthProperty().multiply(.34));
        scene.widthProperty().addListener((o, old, w) -> updateResponsive(w.doubleValue(), scene.getHeight()));
        scene.heightProperty().addListener((o, old, h) -> updateResponsive(scene.getWidth(), h.doubleValue()));
        updateResponsive(width, height);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        scene.addPostLayoutPulseListener(this::measuredLayout);
        return scene;
    }

    private VBox legend() {
        var brand = style(BrandMark.lockup(), "toolbar");
        var legend = style(new VBox(0, brand), "legend");
        for (Mode m : Mode.values()) {
            String name = switch (m) {
                case REPLAY -> "Replay";
                case GALLERY -> "Gallery";
                case LIVE -> "Live";
                case PASTE -> "Paste & stream";
            };
            String sc = MOD + (m.ordinal() + 1);
            Button b = navButton(name, sc, name + " · " + sc, () -> switchMode(m), "nav", "mode-nav");
            modes.put(m, b);
            legend.getChildren().add(b);
        }
        for (int i = 0; i < DEMOS.size(); i++) {
            int n = i;
            Button b = style(button(DEMOS.get(i).name, null, () -> {
                sheet = n;
                restart();
            }), "nav", "demo");
            b.setGraphic(label("%02d".formatted(n + 1), "micro", "muted"));
            b.setMaxWidth(Double.MAX_VALUE);
            demos.add(b);
        }
        names.setPlaceholder(label("No matches", "muted"));
        names.setFixedCellSize(32);
        names.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty ? null : new Tooltip(item));
            }
        });
        names.getSelectionModel().selectedItemProperty().addListener((o, old, name) -> {
            if (name != null && mode == Mode.GALLERY) inspect(name);
        });
        search.setPromptText("Find component   " + MOD + "K");
        search.setAccessibleText("Search all components");
        search.textProperty().addListener((o, a, b) -> {
            clearSearch.setVisible(!b.isEmpty());
            clearSearch.setManaged(!b.isEmpty());
            filter();
        });
        search.setOnAction(e -> names.requestFocus());
        clearSearch.setVisible(false);
        clearSearch.setManaged(false);

        legend.getChildren().addAll(expand(index), find, theme);
        return legend;
    }

    private void filter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        var matches = allComponents.stream().filter(s -> s.toLowerCase(Locale.ROOT).contains(query)).toList();
        names.getItems().setAll(matches);
        if (matches.isEmpty()) {
            meter = null;
            plot.clearHighlight();
            strip.clear();
            strip.title("GALLERY", "0 MATCHES", "1:1");
            toolbar(label("No matching components", "heading"));
            var card = style(new VBox(10,
                    label("00  /  NO MATCHES", "micro", "muted"),
                    label("No component matches \"" + search.getText().strip() + "\"", "heading"),
                    label("Try a broader term such as Chart, Table, Card, or Form.", "muted"),
                    button("Clear filter", "Reset search query", () -> {
                        search.clear();
                        search.requestFocus();
                    })), "empty");
            plot.content.getChildren().setAll(card);
            tape.show("", false);
        } else {
            String selected = matches.contains(component) ? component : matches.get(0);
            names.getSelectionModel().select(selected);
            if (meter == null) inspect(selected);
        }
    }

    private void find() {
        if (presenting) exitPresentation();
        if (mode != Mode.GALLERY) switchMode(Mode.GALLERY);
        search.requestFocus();
        search.selectAll();
    }

    private void shortcut(KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE) {
            if (plot.closeSettings()) { e.consume(); return; }
            if (presenting) { exitPresentation(); e.consume(); return; }
            if (mode == Mode.PASTE && bench.streaming()) { bench.stop(); e.consume(); return; }
        }
        if (e.isShortcutDown()) {
            switch (e.getCode()) {
                case DIGIT1 -> { if (presenting) exitPresentation(); switchMode(Mode.REPLAY); }
                case DIGIT2 -> { if (presenting) exitPresentation(); switchMode(Mode.GALLERY); }
                case DIGIT3 -> { if (presenting) exitPresentation(); switchMode(Mode.LIVE); }
                case DIGIT4 -> { if (presenting) exitPresentation(); switchMode(Mode.PASTE); }
                case ENTER -> {
                    if (mode != Mode.PASTE) return;
                    if (!e.isShiftDown()) bench.render();
                    else if (bench.streaming()) bench.stop();
                    else bench.stream();
                }
                case D -> theme();
                case K -> find();
                case P -> togglePresentation();
                case R -> {
                    if (mode == Mode.REPLAY) restart();
                    else if (mode == Mode.PASTE) bench.stream();
                    else return;
                }
                case OPEN_BRACKET -> { if (!stepSheet(-1)) return; }
                case CLOSE_BRACKET -> { if (!stepSheet(1)) return; }
                default -> { return; }
            }
        } else if ((e.getCode() == KeyCode.SPACE || e.getCode() == KeyCode.PERIOD) && mode == Mode.REPLAY) {
            for (var n = root.getScene().getFocusOwner(); n != null; n = n.getParent())
                if (n instanceof OpenUIView || n instanceof TextInputControl) return;
            if (e.getCode() == KeyCode.SPACE) toggle();
            else step();
        } else return;
        e.consume();
    }

    private boolean stepSheet(int delta) {
        if (mode == Mode.REPLAY) {
            sheet = Math.floorMod(sheet + delta, DEMOS.size());
            restart();
            return true;
        }
        if (mode == Mode.GALLERY && !names.getItems().isEmpty()) {
            int idx = names.getSelectionModel().getSelectedIndex();
            int next = Math.floorMod(idx + delta, names.getItems().size());
            names.getSelectionModel().select(next);
            names.scrollTo(next);
            return true;
        }
        return false;
    }

    private void updateResponsive(double width, double height) {
        boolean compact = width < 1180;
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("compact"), compact);
        boolean showTitle = presenting || !compact;
        sheetNum.setVisible(showTitle);
        sheetNum.setManaged(showTitle);
        sheetTitle.setVisible(showTitle);
        sheetTitle.setManaged(showTitle);
        presentBtn.setContentDisplay(compact ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT);
        boolean tall = height >= 730;
        controlsGuide.setVisible(tall);
        controlsGuide.setManaged(tall);
        live.setGuideVisible(tall);
        pasteGuide.setVisible(tall);
        pasteGuide.setManaged(tall);
        bench.compact(compact);
    }

    void togglePresentation() {
        if (presenting) exitPresentation();
        else enterPresentation();
    }

    void enterPresentation() {
        presenting = true;
        demoHoldUntil = 0;
        speed = 1;
        speeds.setText(speedLabel());
        sheet = 0;
        root.setLeft(null);
        if (root.getRight() == null) toggleTape();
        tape.setPresentation(true);
        if (mode != Mode.REPLAY) switchMode(Mode.REPLAY);
        else restart();
        if (root.getScene() != null) updateResponsive(root.getScene().getWidth(), root.getScene().getHeight());
    }

    void exitPresentation() {
        if (!presenting) return;
        presenting = false;
        demoHoldUntil = 0;
        root.setLeft(legendPane);
        tape.setPresentation(false);
        if (mode == Mode.REPLAY) {
            buildReplayToolbar();
            transport();
        }
        if (root.getScene() != null) updateResponsive(root.getScene().getWidth(), root.getScene().getHeight());
    }

    boolean isPresenting() { return presenting; }

    void theme() {
        dark = !dark;
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("graphite"), dark);
        updateNavLabel(theme, dark ? "Paper" : "Graphite", MOD + "D");
        plot.dark(dark);
        names.pseudoClassStateChanged(PseudoClass.getPseudoClass("graphite"), dark);
        names.refresh();
        if (view != null && mode != Mode.LIVE) view.setDark(dark);
        live.theme(dark);
    }

    private void toggleTape() {
        boolean open = root.getRight() == null;
        root.setRight(open ? sourcePane() : null);
        showSource.setManaged(!open);
        showSource.setVisible(!open);
    }

    private Node sourcePane() { return mode == Mode.PASTE ? bench.pane() : tape; }
    private SourceTape activeTape() { return mode == Mode.PASTE ? bench.tape() : tape; }

    void toolbar(Node... items) {
        var bar = style(row(6, items), "toolbar");
        if (!presenting) {
            bar.getChildren().add(showSource);
            showSource.setManaged(root.getRight() == null);
            showSource.setVisible(showSource.isManaged());
        }
        center.setTop(bar);
    }

    private void dismissNotice() {
        noticeBar.setVisible(false);
        noticeBar.setManaged(false);
        notice.setText("");
    }

    private void showNotice(String text) {
        notice.setText(text);
        noticeBar.setVisible(true);
        noticeBar.setManaged(true);
    }

    void switchMode(Mode next) {
        if (mode == Mode.LIVE && next != mode) live.cancel();
        plot.closeSettings();
        plot.clearHighlight();
        dismissNotice();
        if (mode == next && (mode == Mode.LIVE || mode == Mode.PASTE)) return;
        if (mode == Mode.PASTE && next != mode) bench.leave();
        mode = next;
        if (root.getRight() != null) root.setRight(sourcePane());
        find.setVisible(mode != Mode.GALLERY);
        find.setManaged(find.isVisible());
        modes.forEach((m, b) -> b.pseudoClassStateChanged(ACTIVE, next == m));
        index.getChildren().clear();
        bottomDock.getChildren().clear();
        center.setBottom(null);
        strip.clear();
        meter = null;
        plot.paper.setVvalue(0);
        switch (mode) {
            case REPLAY -> {
                index.getChildren().add(label("DEMO SHEETS", "micro", "section"));
                index.getChildren().addAll(demos);
                index.getChildren().addAll(gap(), controlsGuide);
                restart();
            }
            case GALLERY -> {
                if (root.getRight() == null) toggleTape();
                var searchBox = style(new StackPane(search, clearSearch), "search");
                StackPane.setAlignment(clearSearch, Pos.CENTER_RIGHT);
                index.getChildren().addAll(label("COMPONENTS / " + gallery.size(), "micro", "section"),
                        searchBox, expand(names));
                filter();
            }
            case LIVE -> {
                index.getChildren().addAll(label("CONNECTION", "micro", "section"), expand(live.connection()));
                toolbar(label("Session log", "heading"), live.monidBadge(), gap(), live.clearButton(), live.settingsButton());
                center.setBottom(live.composer());
                live.show();
            }
            case PASTE -> {
                if (root.getRight() == null) toggleTape();
                index.getChildren().addAll(label("YOUR PROGRAM", "micro", "section"),
                        style(wrapped("Paste OpenUI Lang on the right. Render it at once, or stream it "
                                + "as a model would."), "inset"), gap(), pasteGuide);
                bench.show();
            }
        }
    }

    private static Label wrapped(String text) {
        var label = label(text, "muted", "guide-copy");
        label.setWrapText(true);
        label.setMaxWidth(224);
        return label;
    }

    void dock(Node bar) {
        bottomDock.getChildren().setAll(noticeBar, bar);
        center.setBottom(bottomDock);
    }

    OpenUIView pasteView(String source, String pace) {
        plot.clearHighlight();
        dismissNotice();
        strip.clear();
        plot.content.getChildren().setAll(begin(source));
        plot.paper.setVvalue(0);
        strip.title("BENCH", "PASTE & STREAM", pace);
        return view;
    }

    void pasteEmpty(String pace) {
        meter = null;
        plot.clearHighlight();
        dismissNotice();
        strip.clear();
        strip.title("BENCH", "PASTE & STREAM", pace);
        plot.content.getChildren().setAll(style(new VBox(10,
                label("00  /  EMPTY SHEET", "micro", "muted"),
                label("Paste a program to plot it", "heading"),
                label("Or restore the example above the editor.", "muted")), "empty"));
    }

    void pasteTitle(String pace) {
        if (mode == Mode.PASTE) strip.title("BENCH", "PASTE & STREAM", pace);
    }

    void pausePaste() {
        if (meter != null) meter.pause();
        plot.clearHighlight();
    }

    private void buildReplayToolbar() {
        var statusCluster = style(row(6, stateDot, state), "status-cluster");
        if (presenting) {
            var exit = style(button("ESC · Exit", "Exit presentation mode · Esc", this::exitPresentation), "exit-present");
            var divider = style(new Region(), "v-rule");
            toolbar(BrandMark.lockup(), divider, sheetNum, sheetTitle, gap(), statusCluster, exit);
        } else {
            toolbar(sheetNum, sheetTitle, statusCluster, gap(), play, step, restartBtn, speeds, presentBtn);
        }
    }

    void restart() {
        if (mode != Mode.REPLAY) { switchMode(Mode.REPLAY); return; }
        plot.clearHighlight();
        dismissNotice();
        for (int i = 0; i < demos.size(); i++) demos.get(i).pseudoClassStateChanged(ACTIVE, i == sheet);
        source = DEMOS.get(sheet).source();
        chunks.setSeed(42);
        cursor = 0;
        paused = false;
        nextTick = 0;
        demoHoldUntil = 0;
        sheetNum.setText("%02d".formatted(sheet + 1));
        sheetTitle.setText(DEMOS.get(sheet).name);
        buildReplayToolbar();
        bottomDock.getChildren().setAll(noticeBar, transportBar);
        center.setBottom(bottomDock);
        plot.content.getChildren().setAll(begin(source));
        plot.paper.setVvalue(0);
        transport();
    }

    private static String speedLabel(double value) {
        return (value == (int) value ? String.valueOf((int) value) : String.valueOf(value)) + "×";
    }
    private String speedLabel() { return speedLabel(speed); }

    private OpenUIView begin(String replay) {
        pendingMountHighlight = false;
        meter = new StreamMeter((id, node) -> pendingMountHighlight = true);
        view = meter.view();
        // Show where the model wrote a component the library lacks, instead of dropping it.
        view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        if (mode == Mode.REPLAY || mode == Mode.PASTE) view.setToolProvider(tools);
        view.setDark(dark);
        view.setShowUnsettledValues(unsettled.isSelected());
        view.setAssistantListener((message, context, fields) -> {
            String text = message + (fields == null || fields.isEmpty() ? "" : "   " + fields);
            showNotice(text);
        });
        view.setUrlOpener(url -> getHostServices().showDocument(url));
        activeTape().show("", true);
        meter.start(replay);
        return view;
    }

    private void inspect(String name) {
        component = name;
        plot.clearHighlight();
        dismissNotice();
        bottomDock.getChildren().setAll(noticeBar);
        center.setBottom(bottomDock);
        int idx = allComponents.indexOf(name) + 1;
        var prev = style(button("‹", "Previous component · " + MOD + "[", () -> stepSheet(-1)), "icon-key");
        var next = style(button("›", "Next component · " + MOD + "]", () -> stepSheet(1)), "icon-key");
        toolbar(label(name, "heading"), gap(),
                label("%02d / %02d".formatted(idx, allComponents.size()), "micro", "muted"), prev, next);
        source = gallery.get(name);
        plot.content.getChildren().setAll(begin(""));
        plot.paper.setVvalue(0);
        receive(source, source, true);
        strip.title("GALLERY", name.toUpperCase(Locale.ROOT), "1:1");
    }

    void pulse(long now) {
        if (mode == Mode.LIVE) live.drain(false);
        if (mode == Mode.PASTE) bench.tick(now);
        if (mode == Mode.REPLAY && !paused) {
            if (cursor < source.length() && now >= nextTick) {
                long period = (long) (50_000_000 / speed);
                // A 4× tape can deliver more than one chunk between screen refreshes.
                if (nextTick == 0 || now - nextTick > 250_000_000) nextTick = now;
                int end = cursor;
                while (nextTick <= now && end < source.length()) {
                    end = chunkEnd(end);
                    nextTick += period;
                }
                advance(end);
            } else if (presenting && cursor == source.length() && sheet + 1 < DEMOS.size()) {
                if (demoHoldUntil == 0) {
                    demoHoldUntil = now + DEMO_HOLD_NANOS;
                } else if (now >= demoHoldUntil) {
                    sheet++;
                    restart();
                }
            }
        }
        strip.refresh(meter, timed());
    }

    private int chunkEnd(int start) {
        int end = Math.min(source.length(), start + 4 + chunks.nextInt(14));
        return Character.isHighSurrogate(source.charAt(end - 1)) && end < source.length() ? end + 1 : end;
    }

    private void advance(int end) {
        String delta = source.substring(cursor, end);
        cursor = end;
        receive(delta, source.substring(0, end), end == source.length());
        transport();
    }

    private void seek(double fraction) {
        int end = (int) Math.round(fraction * source.length());
        if (end == cursor) return;
        demoHoldUntil = 0;
        if (end < cursor) {
            cursor = 0;
            paused = false;
            plot.clearHighlight();
            strip.clear();
            plot.content.getChildren().setAll(begin(source));
        }
        if (end > cursor) advance(end);
        else {
            tape.show("", true);
            transport();
        }
        if (cursor < source.length() && !paused) toggle();
    }

    private void toggle() {
        if (cursor == source.length()) { restart(); return; }
        paused = !paused;
        nextTick = 0;
        demoHoldUntil = 0;
        if (paused) meter.pause(); else meter.resume();
        transport();
    }

    private void step() {
        if (cursor == source.length()) return;
        if (!paused) toggle();
        advance(chunkEnd(cursor));
    }

    private void transport() {
        boolean done = cursor == source.length();
        if (done) meter.resume();
        state.getStyleClass().removeAll("signal", "ochre-text", "muted");
        stateDot.getStyleClass().removeAll("active-dot", "warn-dot", "idle-dot");
        if (done) {
            state.setText("[ COMPLETE ]");
            state.getStyleClass().add("muted");
            stateDot.getStyleClass().add("idle-dot");
            play.setText("Replay");
            play.setGraphic(glyph(ICON_RESET, true));
        } else if (paused) {
            state.setText("[ PAUSED ]");
            state.getStyleClass().add("ochre-text");
            stateDot.getStyleClass().add("warn-dot");
            play.setText("Play");
            play.setGraphic(glyph(ICON_PLAY, false));
        } else {
            state.setText("[ STREAMING ]");
            state.getStyleClass().add("signal");
            stateDot.getStyleClass().add("active-dot");
            play.setText("Pause");
            play.setGraphic(glyph(ICON_PAUSE, false));
        }
        step.setDisable(done);
        restartBtn.setDisable(cursor == 0 || done);
        double fraction = (double) cursor / source.length();
        position.move(fraction);
        progress.setText("%3d%%".formatted((int) (100 * fraction)));
        strip.title("SHEET %02d/%02d".formatted(sheet + 1, DEMOS.size()),
                DEMOS.get(sheet).name.toUpperCase(Locale.ROOT), speedLabel());
    }

    OpenUIView liveView() { return begin(""); }
    Plot plot() { return plot; }
    void liveTitle(String text, String detail, String code) {
        meter = null;
        plot.clearHighlight();
        strip.clear();
        tape.show(code, false);
        strip.title(text, detail, "1:1");
    }

    void receive(String delta, String text, boolean finish) {
        if (!delta.isEmpty()) view.push(delta);
        reflect(delta, text, finish);
    }

    /** Commits the frame and updates the instruments for a delta the view already holds. */
    void reflect(String delta, String text, boolean finish) {
        if (finish) view.finish();
        view.flush();
        meter.read(delta, text, finish);
        activeTape().show(text, !finish);
        strip.refresh(meter, timed());
        if (finish) {
            plot.clearHighlight();
        } else {
            syncPlotHighlight();
        }
    }

    private boolean timed() {
        return mode != Mode.GALLERY && (mode != Mode.PASTE || bench.timed());
    }

    private void syncPlotHighlight() {
        if (meter == null || mode == Mode.GALLERY) return;
        String activeId = activeTape().activeStatement();
        if (activeId == null || activeId.isEmpty()) activeId = meter.lastTouchedStatement();
        Node target = meter.nodeForStatement(activeId);
        if (target != null && activeId != null && !activeId.isEmpty()) {
            boolean fresh = pendingMountHighlight;
            pendingMountHighlight = false;
            plot.highlight(target, activeId, fresh);
        } else {
            plot.clearHighlight();
        }
    }

    void measuredLayout() {
        if (meter != null) {
            meter.layout(view);
            strip.refresh(meter, timed());
            if (mode == Mode.REPLAY && cursor < source.length() || mode == Mode.PASTE && bench.streaming()) {
                syncPlotHighlight();
            }
        }
    }

    int sheetIndex() { return sheet; }
    double fraction() { return (double) cursor / source.length(); }

    String measurements() {
        return "tokens/s=%d layout=%dms statements=%d pending=%d reused=%d created=%d recreated=%d passes=%d"
                .formatted(meter.rate, meter.firstPaint, meter.resolved, meter.pending, meter.reused,
                        meter.created, meter.recreated, meter.passes);
    }

    public static void main(String[] args) { launch(args); }
}
