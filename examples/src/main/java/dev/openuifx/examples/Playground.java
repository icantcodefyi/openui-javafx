package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static dev.openuifx.examples.SheetUI.*;

/** Native Playground. The same scene is used by the desktop launcher and Screenshots. */
public final class Playground extends Application {
    enum Mode { REPLAY, GALLERY, LIVE }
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
            new Demo("Workstations", "06-product-catalog"));
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    private static final String MOD = System.getProperty("os.name").startsWith("Mac") ? "⌘" : "Ctrl+";

    private final BorderPane root = style(new BorderPane(), "sheet");
    private final BorderPane center = new BorderPane();
    private final Plot plot = new Plot();
    private final InstrumentStrip strip = new InstrumentStrip();
    private final SourceTape tape = new SourceTape(this::toggleTape);
    private final Button find = style(button("Find component", "Search · " + MOD + "K", this::find), "nav");
    private final Label state = label("", "micro", "signal");
    private final Label progress = label("", "micro");
    private final Label notice = label("", "notice-text");
    private final HBox noticeBar = style(row(8, expand(notice), button("Dismiss", "Dismiss notice", this::dismissNotice)), "notice");
    private final VBox bottomDock = new VBox();
    private final HBox transportBar;
    private final Button play = style(button("Pause", "Play or pause · Space", this::toggle), "primary");
    private final Button step = button("Step", "Pause and advance one chunk", this::step);
    private final Button theme = button("", "Switch paper and graphite · " + MOD + "D", this::theme);
    private final Button showSource = button("Source", "Show source inspector", this::toggleTape);
    private final TextField search = style(new TextField(), "entry");
    private final VBox index = new VBox();
    private final List<Button> demos = new ArrayList<>();
    private final Map<Mode, Button> modes = new EnumMap<>(Mode.class);
    private final Map<String, String> gallery = ComponentGalleryBuilder.snippets();
    private final ListView<String> names = style(new ListView<>(), "catalog");
    private final DemoTools tools = new DemoTools();
    private final Random chunks = new Random(42);
    private final TapePosition position = new TapePosition(this::seek);
    private final LiveLog live = new LiveLog(this);
    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) { pulse(now); }
    };
    private boolean dark, paused;
    private Mode mode;
    private OpenUIView view;
    private StreamMeter meter;
    private String source = "", component = "BarChart";
    private int sheet, cursor;
    private double speed = 1;
    private long nextTick;
    private boolean pendingMountHighlight;

    Playground() {
        transportBar = style(row(12, label("TAPE", "micro"), expand(position), progress), "transport");
        noticeBar.setVisible(false);
        noticeBar.setManaged(false);
    }

    @Override public void start(Stage stage) {
        stage.setTitle("OPENUI/FX  Playground");
        BrandMark.applyIcons(stage);
        stage.setScene(scene());
        restart();
        stage.setMinWidth(960);
        stage.setMinHeight(620);
        stage.show();
        timer.start();
    }

    @Override public void stop() {
        timer.stop();
        live.cancel();
    }

    Scene scene() { return scene(1380, 860); }

    Scene scene(int width, int height) {
        root.setLeft(legend());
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
        tape.prefWidthProperty().bind(scene.widthProperty().multiply(.29));
        scene.widthProperty().addListener((o, old, w) -> {
            boolean compact = w.doubleValue() < 1180;
            root.pseudoClassStateChanged(PseudoClass.getPseudoClass("compact"), compact);
        });
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        scene.addPostLayoutPulseListener(this::measuredLayout);
        theme.setText("Graphite   " + MOD + "D");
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
            };
            Button b = style(button(name, name + " · " + MOD + (m.ordinal() + 1), () -> switchMode(m)), "nav");
            b.setGraphic(label(MOD + (m.ordinal() + 1), "shortcut"));
            b.setContentDisplay(ContentDisplay.RIGHT);
            b.setMaxWidth(Double.MAX_VALUE);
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
        search.textProperty().addListener((o, a, b) -> filter());
        search.setOnAction(e -> names.requestFocus());
        theme.getStyleClass().add("theme");
        theme.setMaxWidth(Double.MAX_VALUE);

        find.setGraphic(label(MOD + "K", "shortcut"));
        find.setContentDisplay(ContentDisplay.RIGHT);
        find.setMaxWidth(Double.MAX_VALUE);
        legend.getChildren().addAll(expand(index), find, theme);
        return legend;
    }

    private void filter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        var matches = gallery.keySet().stream().filter(s -> s.toLowerCase(Locale.ROOT).contains(query)).sorted().toList();
        names.getItems().setAll(matches);
        if (matches.isEmpty()) {
            meter = null;
            strip.clear();
            strip.title("GALLERY", "1:1");
            toolbar(label("No results", "heading"));
            plot.content.getChildren().setAll(label("Try a shorter component name.", "muted"));
            tape.show("", false);
        } else {
            String selected = matches.contains(component) ? component : matches.get(0);
            names.getSelectionModel().select(selected);
            if (meter == null) inspect(selected);
        }
    }

    private void find() {
        if (mode != Mode.GALLERY) switchMode(Mode.GALLERY);
        search.requestFocus();
        search.selectAll();
    }

    private void shortcut(KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE && plot.closeSettings()) {
            e.consume();
            return;
        }
        if (e.isShortcutDown()) {
            switch (e.getCode()) {
                case DIGIT1 -> switchMode(Mode.REPLAY);
                case DIGIT2 -> switchMode(Mode.GALLERY);
                case DIGIT3 -> switchMode(Mode.LIVE);
                case D -> theme();
                case K -> find();
                case R -> { if (mode == Mode.REPLAY) restart(); else return; }
                default -> { return; }
            }
        } else if (e.getCode() == KeyCode.SPACE && mode == Mode.REPLAY) {
            for (var n = root.getScene().getFocusOwner(); n != null; n = n.getParent())
                if (n instanceof OpenUIView || n instanceof TextInputControl) return;
            toggle();
        } else return;
        e.consume();
    }

    void theme() {
        dark = !dark;
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("graphite"), dark);
        theme.setText((dark ? "Paper" : "Graphite") + "   " + MOD + "D");
        plot.dark(dark);
        names.pseudoClassStateChanged(PseudoClass.getPseudoClass("graphite"), dark);
        names.refresh();
        if (view != null && mode != Mode.LIVE) view.setDark(dark);
        live.theme(dark);
    }

    private void toggleTape() {
        boolean open = root.getRight() == null;
        root.setRight(open ? tape : null);
        showSource.setManaged(!open);
        showSource.setVisible(!open);
    }

    private void toolbar(javafx.scene.Node... items) {
        var bar = style(row(8, items), "toolbar");
        bar.getChildren().add(showSource);
        showSource.setManaged(root.getRight() == null);
        showSource.setVisible(showSource.isManaged());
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
        if (mode == next && mode == Mode.LIVE) return;
        mode = next;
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
                restart();
            }
            case GALLERY -> {
                if (root.getRight() == null) toggleTape();
                index.getChildren().addAll(label("COMPONENTS / " + gallery.size(), "micro", "section"),
                        style(new StackPane(search), "search"), expand(names));
                filter();
            }
            case LIVE -> {
                index.getChildren().addAll(label("CONNECTION", "micro", "section"), live.connection());
                toolbar(label("Session log", "heading"), gap(), live.clearButton(), live.settingsButton());
                center.setBottom(live.composer());
                live.show();
            }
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
        var speeds = new MenuButton(speedLabel());
        style(speeds, "speed");
        for (double value : new double[]{.5, 1, 1.5, 2, 3, 4}) {
            var item = new MenuItem(speedLabel(value));
            item.setOnAction(e -> {
                speed = value;
                speeds.setText(speedLabel());
                transport();
            });
            speeds.getItems().add(item);
        }
        toolbar(label("PLOT /", "micro", "muted"), state, gap(), play, step, button("Restart", "Restart · " + MOD + "R", this::restart), speeds);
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
        if (mode == Mode.REPLAY) view.setToolProvider(tools);
        view.setDark(dark);
        view.setAssistantListener((message, context, fields) -> {
            String text = message + (fields == null || fields.isEmpty() ? "" : "   " + fields);
            showNotice(text);
        });
        view.setUrlOpener(url -> getHostServices().showDocument(url));
        tape.show("", true);
        meter.start(replay);
        return view;
    }

    private void inspect(String name) {
        component = name;
        plot.clearHighlight();
        dismissNotice();
        bottomDock.getChildren().setAll(noticeBar);
        center.setBottom(bottomDock);
        toolbar(label(name, "heading"), gap(), label("COMPONENT", "micro", "muted"));
        source = gallery.get(name);
        plot.content.getChildren().setAll(begin(""));
        plot.paper.setVvalue(0);
        receive(source, source, true);
        strip.title("GALLERY", name.toUpperCase(Locale.ROOT), "1:1");
    }

    void pulse(long now) {
        if (mode == Mode.LIVE) live.drain(false);
        if (mode == Mode.REPLAY && !paused && cursor < source.length() && now >= nextTick) {
            long period = (long) (50_000_000 / speed);
            // A 4× tape can deliver more than one chunk between screen refreshes.
            if (nextTick == 0 || now - nextTick > 250_000_000) nextTick = now;
            int end = cursor;
            while (nextTick <= now && end < source.length()) {
                end = chunkEnd(end);
                nextTick += period;
            }
            advance(end);
        }
        strip.refresh(meter, mode != Mode.GALLERY);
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
        state.setText(done ? "COMPLETE" : paused ? "PAUSED" : "STREAMING");
        play.setText(done || paused ? "Play" : "Pause");
        step.setDisable(done);
        double fraction = (double) cursor / source.length();
        position.move(fraction);
        progress.setText("%3d%%".formatted((int) (100 * fraction)));
        strip.title("SHEET %02d/%02d".formatted(sheet + 1, DEMOS.size()),
                DEMOS.get(sheet).name.toUpperCase(Locale.ROOT), speedLabel());
    }

    OpenUIView liveView() { return begin(""); }
    Plot plot() { return plot; }
    void liveTitle(String text, String code) {
        meter = null;
        plot.clearHighlight();
        strip.clear();
        tape.show(code, false);
        strip.title(text, "SESSION", "1:1");
    }

    void receive(String delta, String text, boolean finish) {
        if (!delta.isEmpty()) view.push(delta);
        if (finish) view.finish();
        view.flush();
        meter.read(delta, text, finish);
        tape.show(text, !finish);
        strip.refresh(meter, mode != Mode.GALLERY);
        if (finish) {
            plot.clearHighlight();
        } else {
            syncPlotHighlight();
        }
    }

    private void syncPlotHighlight() {
        if (meter == null || mode == Mode.GALLERY) return;
        String activeId = tape.activeStatement();
        if (activeId == null || activeId.isEmpty()) activeId = meter.lastTouchedStatement();
        javafx.scene.Node target = meter.nodeForStatement(activeId);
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
            strip.refresh(meter, mode != Mode.GALLERY);
            if (mode == Mode.REPLAY && cursor < source.length()) {
                syncPlotHighlight();
            }
        }
    }

    double fraction() { return (double) cursor / source.length(); }

    String measurements() {
        return "tokens/s=%d layout=%dms statements=%d pending=%d reused=%d created=%d recreated=%d passes=%d"
                .formatted(meter.rate, meter.firstPaint, meter.resolved, meter.pending, meter.reused,
                        meter.created, meter.recreated, meter.passes);
    }

    public static void main(String[] args) { launch(args); }
}
