package dev.openuifx.examples.rating;

import static org.junit.jupiter.api.Assertions.*;

import dev.openuifx.OpenUIView;
import dev.openuifx.api.Themes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RatingComponentTest {
    static final String PROGRAM = """
            root = Card([header, rating, summary])
            header = CardHeader("How was your stay?")
            rating = Rating("stay", "Your rating", 5, $stars, @ToAssistant("Rated the stay"))
            summary = TextContent("Stars: " + $stars)
            $stars = 0
            """;

    @BeforeAll
    static void startJavaFx() throws InterruptedException {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    @Test
    void streamsIntoOneMountedRow() throws Exception {
        onFxThread(() -> {
            OpenUIView view = RatingLibrary.createView();
            var rows = new ArrayList<Node>();
            for (int i = 0; i < PROGRAM.length(); i += 7) {
                view.push(PROGRAM.substring(i, Math.min(PROGRAM.length(), i + 7)));
                view.flush();
                Node row = view.lookup(".openui-rating");
                if (row != null && !rows.contains(row)) rows.add(row);
            }
            view.finish();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            assertEquals(1, rows.size(), "the row is created once and then updated in place");
            assertSame(rows.get(0), view.lookup(".openui-rating"));
            assertEquals(5, stars(view).size());
            return null;
        });
    }

    @Test
    void starsWaitForTheVariableName() throws Exception {
        onFxThread(() -> {
            OpenUIView view = RatingLibrary.createView();
            view.push("root = Card([rating])\nrating = Rating(\"stay\", \"Your rating\", 5, $st");
            view.flush();
            assertTrue(stars(view).stream().allMatch(Button::isDisabled), "$st may still become $stars");

            view.push("ars)\n");
            view.flush();
            assertTrue(stars(view).stream().noneMatch(Button::isDisabled));
            return null;
        });
    }

    @Test
    void clickWritesStateAndRunsTheAction() throws Exception {
        onFxThread(() -> {
            OpenUIView view = RatingLibrary.createView();
            var messages = new ArrayList<String>();
            view.setAssistantListener((message, context, form) -> messages.add(message));
            view.setText(PROGRAM);
            view.flush();

            stars(view).get(3).fire();
            view.flush();

            assertEquals(4.0, view.getState().get("$stars"));
            assertEquals("Stars: 4", ((Label) view.lookup(".openui-text-content")).getText());
            assertEquals(List.of("Rated the stay"), messages);
            assertEquals("★★★★☆",
                    stars(view).stream().map(Button::getText).reduce("", String::concat));
            return null;
        });
    }

    @Test
    void starsFollowTheTheme() throws Exception {
        onFxThread(() -> {
            OpenUIView view = RatingLibrary.createView();
            new Scene(view, 400, 200);
            view.setState(java.util.Map.of("$stars", 2.0));
            view.setText(PROGRAM);
            view.flush();
            assertTrue(stars(view).get(0).getStyle().contains(Themes.LIGHT.accent()));

            view.setDark(true);
            view.flush();
            assertTrue(stars(view).get(0).getStyle().contains(Themes.DARK.accent()));
            assertTrue(stars(view).get(4).getStyle().contains(Themes.DARK.muted()));
            return null;
        });
    }

    @Test
    void promptDescribesTheBinding() {
        assertTrue(RatingLibrary.spec().prompt().contains(
                "Rating(name: string, label?: string, max?: number, value?: $binding<number>, action?: ActionExpression)"));
    }

    private static List<Button> stars(OpenUIView view) {
        return view.lookupAll(".openui-rating-star").stream().map(Button.class::cast).toList();
    }

    private static <T> T onFxThread(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
