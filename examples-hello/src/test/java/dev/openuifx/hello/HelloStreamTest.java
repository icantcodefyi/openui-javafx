package dev.openuifx.hello;

import dev.openuifx.OpenUIView;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HelloStreamTest {
    @Test void streamsCardWithoutPlaceholders() throws Exception {
        var finished = new CompletableFuture<OpenUIView>();
        Platform.startup(() -> {
            try {
                var stage = new Stage();
                new HelloStream().start(stage);
                var view = (OpenUIView) stage.getScene().getRoot();
                view.streamingProperty().addListener((observable, wasStreaming, streaming) -> {
                    if (!streaming) finished.complete(view);
                });
            } catch (Throwable failure) {
                finished.completeExceptionally(failure);
            }
        });
        try {
            // Let the pulse that cleared the streaming flag finish mounting the card.
            finished.thenAcceptAsync(view -> {
                assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
                assertNull(view.lookup(".openui-placeholder"));
                assertNotNull(view.lookup(".openui-card"));
                // TextContent renders markdown, as upstream; its accessible text is the source text.
                assertEquals("Hello from JavaFX!", view.lookup(".openui-text-content").getAccessibleText());
            }, Platform::runLater).get(15, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }
}
