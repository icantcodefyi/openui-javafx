///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 17+
// The release step bumps v0.4.15 here with the README. ${os.detected.jfxname} picks the
// JavaFX jars for macOS, Windows or Linux.
//REPOS mavencentral,jitpack
//DEPS com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.15
//DEPS org.openjfx:javafx-base:21.0.6:${os.detected.jfxname}
//DEPS org.openjfx:javafx-graphics:21.0.6:${os.detected.jfxname}
//DEPS org.openjfx:javafx-controls:21.0.6:${os.detected.jfxname}

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.util.Duration;

/**
 * Streams the Playground's flight booking demo into an OpenUIView at about 35 tokens a second.
 * Type into the form while it streams: focus, caret and text survive every chunk.
 *
 * <pre>
 * jbang openui@icantcodefyi/openui-javafx           # open the window
 * jbang openui@icantcodefyi/openui-javafx --dark    # Graphite theme
 * jbang openui-smoke@icantcodefyi/openui-javafx     # stream headless through Monocle, print OK
 * </pre>
 */
public class OpenUIDemo extends Application {
    /** examples/src/main/resources/dev/openuifx/examples/demos/02-flight-booking.openui */
    static final String PROGRAM = """
            root = Stack([fares, travel], "column", "m")
            fares = Card([
              CardHeader(
                "San Francisco to Tokyo",
                "SFO → HND  /  One way  /  USD per person"),
              Tabs([calendar, cabins])
            ])
            calendar = TabItem("week", "Economy fares", [
              BarChart(
                ["5 Nov", "6 Nov", "7 Nov", "8 Nov", "9 Nov"],
                [Series("USD", [940, 890, 915, 1040, 960])],
                "grouped", "", "USD", 190)
            ])
            cabins = TabItem("compare", "6 November", [
              Table([
                Col("Cabin", ["Economy", "Premium", "Business"]),
                Col("Bags", [1, 2, 2], "number"),
                Col("One way", ["$890", "$1,420", "$3,680"])
              ])
            ])

            $name = "Maya Lin"
            $cabin = "Premium"
            $email = "maya@example.org"
            last = Query("read", {sheet: "flight"},
              "Reading itinerary…")
            write = Mutation("save", {
              sheet: "flight",
              value: $name + " · " + $cabin + " · " + $email
            })
            travel = Card([
              InlineHeader("Traveler details",
                "6 November · Local draft only."),
              Form("flight", actions,
                [classField, who, contact]),
              TextContent(last, "small")
            ])
            classField = FormControl("Cabin", Select("cabin", [
              SelectItem("Economy", "Economy · $890"),
              SelectItem("Premium", "Premium · $1,420"),
              SelectItem("Business", "Business · $3,680")
            ], "Choose cabin", {required: true}, $cabin))
            who = FormControl("Name on passport",
              Input("passenger", "Full name", "text",
                {required: true, minLength: 2}, $name))
            contact = FormControl("Email",
              Input("email", "name@example.org", "email",
                {required: true, email: true}, $email))
            actions = Buttons([
              Button("Save itinerary",
                Action([@Run(write), @Run(last)]))
            ])
            """;

    /** One chunk every 40 ms of 2 to 9 characters: about 140 characters, or 35 tokens, a second. */
    private static final Duration TICK = Duration.millis(40);

    private final OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    private final Label status = new Label();
    private final Map<String, String> notes = new HashMap<>();
    private Timeline timer;
    private int sent;
    private long started;

    @Override
    public void start(Stage stage) {
        // The demo's Save button writes to and reads from this in-memory notebook.
        view.setToolProvider((tool, args) -> switch (tool) {
            case "save" -> {
                notes.put(String.valueOf(args.get("sheet")), String.valueOf(args.get("value")));
                yield CompletableFuture.completedFuture(true);
            }
            case "read" -> CompletableFuture.completedFuture(notes.getOrDefault(
                    String.valueOf(args.get("sheet")), "Nothing saved yet. Press Save itinerary."));
            default -> null;
        });
        List<String> args = getParameters().getRaw();
        view.setDark(args.contains("--dark"));
        view.setPadding(new Insets(16));

        var replay = new Button("Replay");
        replay.setOnAction(e -> play());
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var bar = new HBox(12, status, spacer, replay);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 16, 8, 16));
        var scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        var root = new BorderPane(scroll, null, null, bar, null);
        var scene = new Scene(root, 720, 760);

        if (args.contains("--smoke")) {
            smoke(root);
            Platform.exit();
            return;
        }
        stage.setTitle("OpenUI/FX streaming demo");
        stage.setScene(scene);
        stage.show();
        play();
    }

    private void play() {
        if (timer != null) timer.stop();
        view.reset();
        sent = 0;
        started = System.nanoTime();
        var random = new Random();
        timer = new Timeline(new KeyFrame(TICK, e -> {
            if (sent < PROGRAM.length()) {
                send(2 + random.nextInt(8));
                return;
            }
            timer.stop();
            view.finish();
            status.setText(String.format("Streamed %,d characters in %.1f s. Edit the form, or replay.",
                    PROGRAM.length(), (System.nanoTime() - started) / 1e9));
        }));
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
    }

    private void send(int size) {
        int end = Math.min(PROGRAM.length(), sent + size);
        view.push(PROGRAM.substring(sent, end));
        sent = end;
        status.setText(String.format("Streaming %,d of %,d characters. Type into the form.",
                sent, PROGRAM.length()));
    }

    /** Streams the whole program without the clock, types into a field midway and checks it held. */
    private void smoke(BorderPane root) {
        var random = new Random(7);
        TextField name = null;
        int chunks = 0;
        while (sent < PROGRAM.length()) {
            send(2 + random.nextInt(8));
            view.flush();
            chunks++;
            if (name == null) {
                name = passenger();
                if (name != null) name.setText("Ada Lovelace");
            }
        }
        view.finish();
        view.flush();
        root.applyCss();
        root.layout();
        if (view.isStreaming() || !view.getErrors().isEmpty() || view.lookup(".openui-placeholder") != null) {
            throw new IllegalStateException("Incomplete flight booking stream: " + view.getErrors());
        }
        if (name == null || passenger() != name || !"Ada Lovelace".equals(name.getText())
                || !"Ada Lovelace".equals(view.getState().get("$name"))) {
            throw new IllegalStateException("The passenger field lost its edit: " + view.getState());
        }
        System.out.println("OK: streamed " + PROGRAM.length() + " characters in " + chunks + " chunks");
    }

    private TextField passenger() {
        return view.lookupAll(".text-field").stream()
                .filter(node -> node instanceof TextField field && "Full name".equals(field.getPromptText()))
                .map(TextField.class::cast).findFirst().orElse(null);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
