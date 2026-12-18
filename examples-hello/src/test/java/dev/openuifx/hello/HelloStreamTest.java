package dev.openuifx.hello;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class HelloStreamTest {
    @BeforeAll
    static void startJavaFx() throws InterruptedException {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @Test
    void textGrowsAsChunksArrive() throws Exception {
        List<String> seen = onFxThread(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var texts = new ArrayList<String>();
            for (String chunk : HelloStream.CHUNKS) {
                view.push(chunk);
                view.flush(); // render now instead of on the next pulse
                // TextContent renders markdown. Its accessible text is the source so far, trimmed.
                Node text = view.lookup(".openui-text-content");
                if (text != null) texts.add(text.getAccessibleText());
            }
            view.finish();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            return texts;
        });
        assertEquals(List.of("Hello", "Hello from", "Hello from JavaFX!"), seen);
    }

    private static <T> T onFxThread(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
