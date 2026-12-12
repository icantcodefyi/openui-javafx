package dev.openuifx.examples;

import dev.openuifx.components.support.ComponentFonts;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.transform.Transform;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Off-screen, fixed-step submission reel. Run with ./gradlew :examples:video. */
public final class VideoRenderer {
    private static final int FPS = 30, WIDTH = 1920, HEIGHT = 1080;
    private static final int INTRO = 4 * FPS, DASHBOARD = 315, FORM = 450, CUT = 150, DARK = 75;
    private static final String[] GALLERY = {"BarChart", "EditableTable", "PieChart", "RadarChart", "SwitchGroup"};
    private static final int FLIP = 60, END = 195;
    private static final PseudoClass FOCUSED = PseudoClass.getPseudoClass("focused");
    private final Playground app = new Playground();
    private final Scene scene = app.scene(1280, 720);
    private final BorderPane frame = new BorderPane();
    private final Text caption = new Text();
    private final WritableImage image = new WritableImage(WIDTH, HEIGHT);
    private final byte[] pixels = new byte[WIDTH * HEIGHT * 4];
    private final SnapshotParameters snapshot = new SnapshotParameters();
    private final Rectangle caret = new Rectangle(1.5, 18, Color.web("#E0482C"));
    private final MenuButton speeds;
    private TextField name, email;
    private int typingStart;

    private VideoRenderer() {
        snapshot.setTransform(Transform.scale(1.5, 1.5));
        snapshot.setViewport(new Rectangle2D(0, 0, WIDTH, HEIGHT));
        var playground = scene.getRoot();
        scene.setRoot(frame);
        frame.setCenter(playground);
        frame.setBottom(VideoCards.caption(caption));
        caret.setManaged(false);
        caret.setVisible(false);
        frame.getChildren().add(caret);
        button("Wrap").fire();
        app.restart();
        speeds = (MenuButton) frame.lookup(".speed");
        // Keep the real focus styling in sync with the windowless scene's focus owner.
        scene.focusOwnerProperty().addListener((obs, old, next) -> {
            if (old instanceof TextField) old.pseudoClassStateChanged(FOCUSED, false);
            if (next instanceof TextField) next.pseudoClassStateChanged(FOCUSED, true);
        });
    }

    public static void main(String[] args) throws Exception {
        Path media = Files.createDirectories(Path.of(args[0]));
        var results = VideoCards.Results.read(args);
        System.out.println(results);
        // Stage the encodes so a failed assertion never replaces the committed media.
        var output = Files.createTempDirectory(media, "render-");
        Path video = output.resolve("openui-fx-demo.mp4");
        Path poster = output.resolve("poster.png"), hero = output.resolve("hero.gif");
        try {
            render(video, results);
            check(ffmpeg("-i", video.toString(), "-frames:v", "1", "-update", "1", poster.toString()));
            check(ffmpeg("-ss", Integer.toString(INTRO / FPS), "-t", "9.5", "-i", video.toString(), "-filter_complex",
                    "fps=12,scale=1100:-1:flags=lanczos,split[a][b];[a]palettegen[p];[b][p]paletteuse=dither=none",
                    "-loop", "0", hero.toString()));
            require(Files.size(hero) <= 6_000_000, "README loop exceeds 6 MB");
            require(Files.size(video) <= 25_000_000, "Demo exceeds 25 MB");
            for (var file : List.of(video, poster, hero)) {
                Files.move(file, media.resolve(file.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            for (var file : List.of(video, poster, hero, output)) Files.deleteIfExists(file);
        }
    }

    private static void render(Path video, VideoCards.Results results) throws Exception {
        Platform.startup(ComponentFonts::ensureLoaded);
        try {
            var reel = fx(VideoRenderer::new);
            var encoder = ffmpeg("-f", "rawvideo", "-pix_fmt", "bgra", "-s", WIDTH + "x" + HEIGHT,
                    "-r", Integer.toString(FPS), "-i", "pipe:0", "-c:v", "libx264", "-preset", "fast",
                    "-crf", "16", "-pix_fmt", "yuv420p", "-movflags", "+faststart", video.toString());
            try (var pipe = encoder.getOutputStream()) {
                reel.card(pipe, INTRO, VideoCards::title);
                reel.play(pipe, DASHBOARD, 14, reel::dashboard);
                reel.play(pipe, FORM, 12, reel::form);
                for (int sheet = 2; sheet < 6; sheet++) {
                    int index = sheet;
                    reel.play(pipe, CUT, 7, f -> reel.cut(index, f));
                }
                reel.play(pipe, DARK, 0, reel::graphite);
                reel.play(pipe, GALLERY.length * FLIP, 0, reel::gallery);
                reel.card(pipe, END, () -> VideoCards.end(results));
            } finally {
                check(encoder);
            }
        } finally {
            Platform.exit();
        }
    }

    private static Process ffmpeg(String... args) throws IOException {
        var builder = new ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-y");
        builder.command().addAll(List.of(args));
        return builder.redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }

    private static void check(Process process) throws InterruptedException, IOException {
        if (process.waitFor() != 0) throw new IOException("FFmpeg exited with " + process.exitValue());
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get();
    }

    private void card(OutputStream pipe, int frames, Supplier<Pane> create) throws Exception {
        fx(() -> {
            var card = create.get();
            var title = new Scene(card, 1280, 720);
            title.getStylesheets().setAll(scene.getStylesheets());
            card.applyCss();
            card.layout();
            capture(title);
            return null;
        });
        for (int i = 0; i < frames; i++) pipe.write(pixels);
    }

    // The transport always sees exactly 30 ticks/sec. Pace against the wall clock too,
    // so StreamMeter's real first-layout and token timings include the replay intervals.
    private void play(OutputStream pipe, int frames, int preRoll, IntConsumer action) throws Exception {
        long start = System.nanoTime();
        // Start each cut with the first visible controls, after the partial root declaration.
        for (int i = 0; i < frames + preRoll; i++) {
            int f = i;
            long offset = i * 1_000_000_000L / FPS;
            TimeUnit.NANOSECONDS.sleep(start + offset - System.nanoTime());
            fx(() -> {
                action.accept(f);
                layout();
                if (f >= preRoll) capture(scene);
                return null;
            });
            if (f >= preRoll) pipe.write(pixels);
        }
        System.out.println(fx(() -> caption.getText() + "  " + app.measurements()));
    }

    private void capture(Scene source) {
        source.getRoot().snapshot(snapshot, image);
        image.getPixelReader().getPixels(0, 0, WIDTH, HEIGHT, PixelFormat.getByteBgraPreInstance(), pixels, 0, WIDTH * 4);
    }

    private void layout() {
        frame.applyCss();
        frame.layout();
        app.measuredLayout();
    }

    private void stream(int f) {
        if (app.fraction() < 1) app.pulse(1_000_000_000L + f * 1_000_000_000L / FPS);
    }

    private void dashboard(int f) {
        if (f == 0) app.enterPresentation();
        stream(f);
        app.plot().paper.setVvalue(ease(f, 106, 138) - ease(f, 230, 256));
        caption.setText(f < 90 ? "01   OpenUI Lang streams in on the right. Native controls appear on the left."
                : app.fraction() < 1 ? "01   The plotting bracket follows the active source statement."
                : "01   The strip measures first paint, node reuse and recreation.");
    }

    private static double ease(int frame, int from, int to) {
        double t = Math.max(0, Math.min(1, (double) (frame - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    private void speed(String label) {
        speeds.getItems().stream().filter(i -> i.getText().equals(label)).findFirst().orElseThrow().fire();
    }

    private void form(int f) {
        if (f == 0) next();
        if (f == 100) button("ECONOMY FARES").fire();
        if (f == 202) speed("0.5×");
        stream(f);
        caption.setText("02   A flight search becomes an editable booking form.");
        app.plot().paper.setVvalue(ease(f, 192, 221));
        if (f >= 188 && f < 265) {
            caption.setText("02   Typing while the form streams — focus and caret stay in place.");
            if (name == null) {
                var field = (TextField) frame.lookup(".openui-input");
                if (field == null || !"Maya Lin".equals(field.getText())) return;
                require(app.fraction() < 1, "Name arrived too late");
                name = field;
                name.requestFocus();
                name.selectRange(0, 4);
                typingStart = f;
                System.out.println("Typing at " + f + ", progress " + app.fraction());
            }
            int elapsed = f - typingStart;
            if (elapsed % 5 == 0 && elapsed < 15) {
                require(app.fraction() < 1, "Typing must overlap the stream");
                name.replaceSelection("Nia".substring(elapsed / 5, elapsed / 5 + 1));
            }
            int length = Math.min(3, elapsed / 5 + 1);
            require(name.getText().equals("Nia".substring(0, length) + " Lin")
                    && name.getCaretPosition() == length, "Edit lost at frame " + f);
            showCaret(name);
        }
        if (f == 265) {
            email = frame.lookupAll(".openui-input").stream().map(TextField.class::cast)
                    .filter(t -> t != name).findFirst().orElseThrow();
            email.requestFocus();
            email.selectAll();
            email.replaceSelection("nia@");
        }
        if (f >= 265 && f < 340) {
            caption.setText("02   Submit an incomplete email address. The form checks it locally.");
            if (f < 285) showCaret(email);
            if (f == 285) save();
            if (f == 310) require(frame.lookup(".openui-input-error") != null, "Expected email validation");
        }
        if (f >= 340) {
            caption.setText("02   Correct the address and save the itinerary locally.");
            if (f == 340) {
                email.requestFocus();
                email.end();
            }
            String domain = "example.org";
            int i = (f - 340) / 4;
            if (i < domain.length() && f % 4 == 0) email.appendText(domain.substring(i, i + 1));
            if (f < 394) showCaret(email);
            if (f == 394) save();
            if (f == 425) require(frame.lookup(".openui-input-error") == null && frame.lookupAll(".label").stream()
                    .anyMatch(n -> ((Label) n).getText().contains("Saved locally · Nia Lin · Premium · nia@example.org")), "Save did not complete");
        }
    }

    // A windowless scene has a focus owner but no native blinking caret. Project
    // the skin's actual insertion position into the capture, without moving it.
    private void showCaret(TextField field) {
        layout();
        require(scene.getFocusOwner() == field && field.getScene() == scene, "Field lost focus");
        var bounds = ((TextFieldSkin) field.getSkin()).getCharacterBounds(field.getCaretPosition());
        var point = field.localToScene(bounds.getMinX(), field.getHeight() / 2);
        caret.relocate(point.getX(), point.getY() - 9);
        caret.setVisible(true);
    }

    private void save() {
        caret.setVisible(false);
        var save = button("Save itinerary");
        save.requestFocus();
        save.fire();
    }

    private void cut(int index, int f) {
        if (f == 0) {
            if (index == 2) speed("2×");
            next();
            caption.setText(switch (index) {
                case 2 -> "03   Kyoto itinerary — tabs, steps and a daily budget at 2×.";
                case 3 -> "04   Revenue report — two series share a native area chart.";
                case 4 -> "05   Access policy — seat allocation and membership controls.";
                default -> "06   Workstations — compare build times and shortlist a model.";
            });
        }
        stream(f);
        if ((index == 2 || index == 4) && f >= 78) {
            // Reserve enough room for the expanded billing answer on the policy sheet.
            scrollToSecondCard(ease(f, 78, 110), index == 4 ? 6 : 24);
        }
        if (index == 5 && f == 100) button("BUILD TIME").fire();
    }

    // The third card can grow beneath the viewport. Anchor to the second
    // card's position in content coordinates instead of the moving bottom.
    private void scrollToSecondCard(double progress, int topMargin) {
        layout();
        var plot = app.plot();
        var card = plot.content.lookupAll(".openui-card").stream().skip(1).findFirst().orElseThrow();
        double y = plot.content.sceneToLocal(card.localToScene(0, 0)).getY();
        double range = plot.content.getHeight() - plot.paper.getViewportBounds().getHeight();
        if (range > 0) plot.paper.setVvalue(progress * Math.min(1, (y - topMargin) / range));
    }

    private void graphite(int f) {
        if (f == 0) {
            app.theme();
            caption.setText("06   Switch from Paper to Graphite on the same sheet.");
        }
    }

    private void gallery(int f) {
        if (f == 0) {
            app.exitPresentation();
            app.switchMode(Playground.Mode.GALLERY);
            caption.setText("Gallery   Inspect the native control beside its OpenUI Lang source.");
        }
        if (f % FLIP == 0) {
            var list = (ListView<?>) frame.lookup(".catalog");
            int idx = list.getItems().indexOf(GALLERY[f / FLIP]);
            require(idx >= 0, "Missing gallery component");
            list.getSelectionModel().select(idx);
            list.scrollTo(Math.max(0, idx - 3));
        }
        if (GALLERY[f / FLIP].equals("SwitchGroup") && f % FLIP == 30) {
            frame.lookup(".openui-choice-item-last .openui-switch-track").fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
        }
    }

    private void next() {
        int index = app.sheetIndex() + 1;
        scene.getRoot().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED,
                "", "", KeyCode.CLOSE_BRACKET, false, true, false, true));
        require(app.sheetIndex() == index, "Could not advance sheet");
    }

    private Button button(String title) {
        return frame.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> title.equals(b.getText())).findFirst().orElseThrow(() -> new IllegalStateException(title));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
