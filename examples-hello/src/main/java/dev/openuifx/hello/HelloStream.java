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
    @Override public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        // To restore a saved message, call view.setState(savedSnapshot) before the first push.
        view.setPadding(new Insets(16));
        stage.setScene(new Scene(view, 420, 180));
        stage.setTitle("OPENUI/FX");
        stage.show();

        var chunks = List.of(
            "root = Card([header, body])\n",
            "header = CardHeader(\"First stream\")\n",
            "body = TextContent(\"Hello",
            " from",
            " JavaFX!\")"
        );
        var next = chunks.iterator();
        var timer = new Timeline(new KeyFrame(Duration.millis(300), e -> view.push(next.next())));
        timer.setCycleCount(chunks.size());
        timer.setOnFinished(e -> view.finish());
        timer.play();

        /*
         * For a live stream, copy OpenAICompatibleSseClient.java from examples,
         * import dev.openuifx.examples.OpenAICompatibleSseClient and replace the timer above.
         *
         * var client = new OpenAICompatibleSseClient();
         * client.streamCompletion(
         *     OpenAICompatibleSseClient.defaultBaseUrl(),
         *     OpenAICompatibleSseClient.defaultApiKey(),
         *     OpenAICompatibleSseClient.defaultModel(),
         *     List.of(new OpenAICompatibleSseClient.Message("system", StandardLibrary.prompt()),
         *             new OpenAICompatibleSseClient.Message("user", "Show a greeting card")),
         *     view::push, view::finish,
         *     error -> { view.reset(); System.err.println(error); });
         */
    }

    public static void main(String[] args) { launch(args); }
}
