package dev.openuifx.hello;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.List;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.util.Duration;

public final class HelloStream extends Application {
    // What a model might send. The third chunk opens a string that the last one closes.
    static final List<String> CHUNKS = List.of(
            "root = Card([header, body])\n",
            "header = CardHeader(\"First stream\")\n",
            "body = TextContent(\"Hello",
            " from",
            " JavaFX!\")");

    @Override
    public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setPadding(new Insets(16));
        stage.setScene(new Scene(view, 420, 180));
        stage.setTitle("Hello OpenUI/FX");
        stage.show();

        // Stand-in for a model: push one chunk every 300 ms, then finish.
        var next = CHUNKS.iterator();
        var timer = new Timeline(new KeyFrame(Duration.millis(300), e -> view.push(next.next())));
        timer.setCycleCount(CHUNKS.size());
        timer.setOnFinished(e -> view.finish());
        timer.play();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
