package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ComponentFonts;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static dev.openuifx.examples.VideoRenderer.*;

/** Fixed-step Paper demo. Run ./gradlew :examples:hero with ffmpeg on PATH. */
public final class HeroRenderer {
    private static final int WIDTH = 880, HEIGHT = 480, END = 160;
    private static final String NAME = "Maya Chen";
    private static final String START = """
            root = Card([route, who, seat, fares])
            route = CardHeader("San Francisco to Tokyo",
              "6 November  ·  One way  ·  SFO → HND")
            $name = ""
            who = FormControl("Name on passport",
              Input("passenger", "Full name",
                "text", null, $name))
            """;
    private static final String SEATS = """

            $cabin = "Economy"
            seat = FormControl("Cabin",
              RadioGroup("cabin", [
                RadioItem("Economy", "", "Economy"),
                RadioItem("Premium", "", "Premium")
              ], "Economy", null, $cabin))
            """;
    private static final String FARES = """

            fares = BarChart(
              ["5 Nov", "6 Nov", "7 Nov", "8 Nov", "9 Nov"],
              [Series("USD", [940, 890, 915, 1040, 960])],
              "grouped", "", "USD", 132)
            """;
    private final OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    private final Text code = new Text();
    private final Label status = new Label("OpenUI Lang");
    private final Rectangle progress = new Rectangle(0, 3, Color.web("#E0482C"));
    private final Rectangle caret = new Rectangle(2, 18, Color.web("#E0482C"));
    private final Polygon pointer = new Polygon(0,0, 1,19, 6,15, 10,23, 14,21, 10,13, 17,13);
    private final Pane root = new Pane();
    private final Scene scene = new Scene(root, WIDTH, HEIGHT);
    private final WritableImage image = new WritableImage(WIDTH, HEIGHT);
    private final byte[] pixels = new byte[WIDTH * HEIGHT * 4];
    private final TextField field;
    private RadioButton premium;
    private String source = "";

    private HeroRenderer() {
        var left = new VBox(view);
        left.setPadding(new Insets(16));
        left.setPrefSize(444, HEIGHT);
        left.setStyle("-fx-background-color: #F3F0E8");
        status.setStyle("-fx-font: bold 16px 'IBM Plex Sans'; -fx-text-fill: #1A1A18");
        code.setFont(Font.font("IBM Plex Mono", 13));
        code.setFill(Color.web("#393831"));
        var right = new VBox(12, status, progress, code);
        right.setPadding(new Insets(20));
        right.setPrefSize(WIDTH - 444, HEIGHT);
        right.setStyle("-fx-background-color: #FFFEFA");
        pointer.setStroke(Color.WHITE);
        pointer.setStrokeWidth(1.5);
        pointer.setManaged(false);
        caret.setManaged(false);
        root.getChildren().addAll(new HBox(left, right), caret, pointer);
        var stage = new Stage();
        stage.setScene(scene);
        stage.show();
        stage.requestFocus();
        stream(0);
        field = (TextField) view.lookup(".openui-input");
        root.requestFocus();
        field.setStyle("-fx-highlight-fill: #F7BBA9");
    }

    private void stream(int frame) {
        String next = START + SEATS.substring(0, SEATS.length() * Math.min(frame, 85) / 85)
                + FARES.substring(0, FARES.length() * Math.max(0, frame - 85) / (END - 85));
        view.push(next.substring(source.length()));
        source = next;
        if (frame == END) view.finish();
        view.flush();
        code.setText(source);
        progress.setWidth(396.0 * frame / END);
        root.applyCss();
        root.layout();
    }

    private byte[] capture(int frame) {
        if (frame > 0 && frame <= END) stream(frame);
        if (frame == 12) field.requestFocus();
        int typed = Math.max(0, Math.min((frame - 16) / 5, NAME.length()));
        if (typed > 0 && frame == 16 + typed * 5) {
            String character = NAME.substring(typed - 1, typed);
            field.fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, character, "", KeyCode.UNDEFINED,
                    false, false, false, false));
        }
        if (frame >= 70 && frame <= 79 && frame % 3 == 1) field.selectBackward();
        if (frame == 90) {
            premium = (RadioButton) view.lookupAll(".radio-button").stream().skip(1).findFirst().orElseThrow();
        }
        if (frame == 118) {
            premium.requestFocus();
            premium.fire();
        }
        if (frame >= 12 && frame < 118) {
            require(field.isFocused() && field == view.lookup(".openui-input")
                    && field.getText().equals(NAME.substring(0, typed)), "Lost input at " + frame);
            if (frame < 70) require(field.getCaretPosition() == typed, "Lost caret");
            if (frame >= 79) require("Chen".equals(field.getSelectedText()), "Lost selection");
        }
        if (frame >= 118) require(premium.isSelected() && "Premium".equals(view.getState().get("$cabin"))
                && NAME.equals(view.getState().get("$name")), "Lost booking");
        var target = field.localToScene(32, field.getHeight() / 2);
        var start = frame < 90 ? target.add(78, 60) : target;
        if (frame >= 90) target = premium.localToScene(8, premium.getHeight() / 2);
        double t = Math.min(1, frame < 90 ? frame / 12.0 : (frame - 90) / 24.0);
        pointer.relocate(start.getX() + (target.getX() - start.getX()) * t,
                start.getY() + (target.getY() - start.getY()) * t);
        pointer.setVisible(frame < 17 || frame >= 90 && frame < 124);
        // A wall-clock blink is unreliable in a faster-than-real-time capture.
        // Draw the caret at the skin's insertion point on the film clock.
        var skin = (TextFieldSkin) field.getSkin();
        skin.setCaretAnimating(false);
        caret.setVisible(field.isFocused() && frame >= 12);
        if (caret.isVisible()) {
            root.layout();
            var bounds = skin.getCharacterBounds(field.getCaretPosition());
            var point = field.localToScene(bounds.getMinX(), field.getHeight() / 2);
            caret.relocate(Math.round(point.getX()), Math.round(point.getY()) - 9);
        }
        scene.snapshot(image);
        image.getPixelReader().getPixels(0, 0, WIDTH, HEIGHT, PixelFormat.getByteBgraInstance(), pixels, 0, WIDTH * 4);
        return pixels;
    }

    public static void main(String[] args) throws Exception {
        Path target = Path.of(args[0]);
        Path temp = Files.createTempFile(target.getParent(), "flight-", ".gif");
        Platform.startup(ComponentFonts::ensureLoaded);
        try {
            var demo = fx(HeroRenderer::new);
            // Let Paper finish its entrance animation before the loop starts.
            Thread.sleep(450);
            var encoder = ffmpeg("-f", "rawvideo", "-pix_fmt", "bgra", "-s", WIDTH + "x" + HEIGHT,
                    "-r", "20", "-i", "pipe:0", "-filter_complex",
                    "split[a][b];[a]palettegen[p];[b][p]paletteuse=dither=none", "-loop", "0", temp.toString());
            try (var pipe = encoder.getOutputStream()) {
                for (int i = 0; i < END + 30; i++) {
                    int frame = i;
                    pipe.write(fx(() -> demo.capture(frame)));
                }
            } finally {
                check(encoder);
            }
            require(Files.size(temp) < 4_000_000, "README loop exceeds 4 MB");
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Platform.exit();
            Files.deleteIfExists(temp);
        }
    }
}
