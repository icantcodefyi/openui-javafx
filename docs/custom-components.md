# Custom components

This guide adds a `Rating` component that the model can write and the view renders as a row of star buttons. You write three files: a schema, a renderer and a test. They are the [rating example](../examples/src/main/java/dev/openuifx/examples/rating/) in the repository, and a test keeps this page in sync with them.

The model will write this:

```openui
root = Card([header, rating, summary])
header = CardHeader("How was your stay?")
rating = Rating("stay", "Your rating", 5, $stars, @ToAssistant("Rated the stay"))
summary = TextContent("Stars: " + $stars)
$stars = 0
```

A component has two parts that share one name: a schema in a `LibrarySpec`, which tells the model and the parser about it, and a renderer in a `ComponentRegistry`, which turns each call into a JavaFX node. Without the schema the parser drops the call and reports an `UnknownComponent` error. Without the renderer the view shows a gray `Unsupported component` notice. [Host API details](host-api.md#components-the-library-does-not-define) explains both cases.

## 1. Describe the component

<!-- file: examples/src/main/java/dev/openuifx/examples/rating/RatingLibrary.java -->
```java
package dev.openuifx.examples.rating;

import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.StandardComponents;

/** The standard library plus {@code Rating}, for both the model prompt and the view. */
public final class RatingLibrary {
    private RatingLibrary() {}

    /** Schema for the model. Property order is argument order. */
    private static final String RATING = """
            {"type": "object",
             "description": "Star rating from 1 to max. Bind value to a $variable to read the choice.",
             "properties": {
               "name": {"type": "string"},
               "label": {"type": "string"},
               "max": {"type": "number"},
               "value": {"type": "number", "x-openui-binding": true},
               "action": {"$ref": "#/$defs/ActionExpression"}
             },
             "required": ["name"]}
            """;

    /** The standard spec with Rating allowed in cards and form controls. */
    public static LibrarySpec spec() {
        var rating = OpenUIValues.object(RATING);
        return LibrarySpec.fromJson(StandardLibrary.spec()).extend()
                .add("Rating", rating, "Card.children", "FormControl.input")
                .build();
    }

    /** The standard renderers plus the rating renderer. */
    public static ComponentRegistry registry() {
        return StandardComponents.createRegistry().register("Rating", new RatingComponent());
    }

    /** A view that parses and renders Rating. Send {@code spec().prompt()} to the model. */
    public static OpenUIView createView() {
        return new OpenUIView(spec().library(), registry());
    }
}
```

- Properties are positional. `Rating("stay", "Your rating", 5, $stars, ...)` fills `name`, `label`, `max`, `value` and `action` in that order.
- `"x-openui-binding": true` marks `value` as bindable. The prompt shows it as `$binding<number>`, and the renderer receives a `Binding` instead of a number.
- `{"$ref": "#/$defs/ActionExpression"}` accepts one action step, such as `@ToAssistant("Hi")`, or `Action([...])` for several.
- `"Card.children"` and `"FormControl.input"` are slots. They add `Rating` to the unions the model may use in those places.

Send `RatingLibrary.spec().prompt()` as the system message. Build the view from the same spec, so the model and the parser agree.

## 2. Render it

<!-- file: examples/src/main/java/dev/openuifx/examples/rating/RatingComponent.java -->
```java
package dev.openuifx.examples.rating;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.Theme;
import dev.openuifx.api.UINode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

/**
 * Renders {@code Rating(name, label?, max?, value?, action?)} as a row of star buttons.
 *
 * <p>The value comes from a {@code $variable} when one is bound, otherwise from the
 * enclosing form, otherwise from a literal. A click writes it back the same way and
 * then runs the action.
 */
public final class RatingComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        var stars = new Stars();
        update(stars, node, ctx);
        return stars;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Stars stars)) return false;
        stars.show(node.props(), ctx);
        return true;
    }

    /** The mounted node. It keeps the latest props so its click handlers never go stale. */
    private static final class Stars extends HBox {
        private final Label caption = new Label();
        private Props props;
        private RenderContext ctx;

        Stars() {
            super(2);
            setAlignment(Pos.CENTER_LEFT);
            getStyleClass().add("openui-rating");
            caption.getStyleClass().add("openui-rating-label");
            getChildren().add(caption);
        }

        void show(Props props, RenderContext ctx) {
            this.props = props;
            this.ctx = ctx;
            String label = props.string("label");
            caption.setText(label == null ? "" : label);
            caption.setVisible(label != null);
            caption.setManaged(label != null);

            // While the max argument streams in, add or remove stars only at the end.
            // Existing buttons stay mounted, so a focused star keeps focus.
            int max = Math.max(1, Math.min(10, toInt(props.number("max"), 5)));
            while (getChildren().size() - 1 < max) getChildren().add(star(getChildren().size()));
            getChildren().remove(max + 1, getChildren().size());

            // Until the model finishes the $variable name, a click would write to the
            // wrong variable, so the stars wait. They enable as soon as the name is complete.
            // Check isStreaming first: isProvisional opts the node out of skipping.
            Binding binding = props.binding("value");
            boolean nameIncomplete = binding != null && ctx.isStreaming()
                    && ctx.isProvisional(binding.stateName());

            Theme theme = ctx.theme();
            int value = currentValue();
            for (int i = 1; i <= max; i++) {
                var star = (Button) getChildren().get(i);
                boolean filled = i <= value;
                star.setText(filled ? "★" : "☆");
                star.setStyle("-fx-text-fill: " + (filled ? theme.accent() : theme.muted()) + ";");
                star.setAccessibleText(i + " of " + max + " stars");
                star.setDisable(nameIncomplete);
            }
        }

        private Button star(int stars) {
            var star = new Button();
            star.getStyleClass().add("openui-rating-star");
            star.setOnAction(event -> choose(stars));
            return star;
        }

        private int currentValue() {
            Binding binding = props.binding("value");
            if (binding != null) return toInt(ctx.read(binding), 0);
            String name = props.string("name");
            Object field = name == null ? null : ctx.form().value(name);
            return field != null ? toInt(field, 0) : toInt(props.number("value"), 0);
        }

        private void choose(int stars) {
            Double value = (double) stars;
            Binding binding = props.binding("value");
            if (binding != null) ctx.write(binding, value);
            String name = props.string("name");
            if (name != null) ctx.form().setValue(name, value);
            // Like built-in buttons, actions run only once the reply has finished.
            ActionRef action = props.action("action");
            if (action != null && !ctx.isStreaming()) ctx.dispatch(action);
        }

        private static int toInt(Object value, int fallback) {
            return value instanceof Number number ? (int) Math.round(number.doubleValue()) : fallback;
        }
    }
}
```

The view calls `create` the first time a `Rating` appears, then `update` with the same node on every later frame where its inputs changed. A good renderer follows from that:

- Patch, don't rebuild. `update` changes text and styles on the existing buttons and adds or removes stars only at the end, so a focused star keeps focus while the reply streams. Return `false` only when you cannot patch: the view then builds a new node, which loses focus and selection.
- Keep the latest props on the node. Click handlers are installed once and read `props` and `ctx` from the node, so they always act on the current arguments.
- Read and write state through `ctx`. `ctx.read(binding)` and `ctx.form().value(name)` record what the node depends on, so the view can skip it when nothing changed. `ctx.write(binding, value)` updates the `$variable`, and `ctx.form().setValue` puts the value in the form that `@ToAssistant` sends.
- Wait for half-written input. While streaming, `$st` may still grow into `$stars`. `ctx.isProvisional` says so, and the stars stay disabled until the name is complete. Check `ctx.isStreaming()` first, because `isProvisional` makes the node re-render every frame. In the same way, check `ctx.isSettled(url)` before loading a URL from an argument. It turns true, even mid-stream, once no later text can change the string.
- Run actions after the reply. `ctx.dispatch(action)` runs the steps with the enclosing form's state. Built-in buttons wait for `isStreaming()` to turn false, and so does this one.
- Use theme colors. `ctx.theme()` returns the view's `Theme`, and a theme change re-renders every node. Stylesheets can use the same colors as lookups, such as `-fx-text-fill: -oui-accent`.

There is no dispose callback. If a node starts a timer or listens to something outside itself, stop it when `node.sceneProperty()` becomes `null`.

## 3. Test it

<!-- file: examples/src/test/java/dev/openuifx/examples/rating/RatingComponentTest.java -->
```java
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
            assertEquals("Stars: 4", view.lookup(".openui-text-content").getAccessibleText());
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
```

The tests run on the JavaFX thread without a window, and `flush()` renders at once so each step can be checked. The first streams the program seven characters at a time and checks that the row is never replaced. The others check the half-written name, the state and action round trip, and the theme. To run them without a display in your own project, add Monocle as in [getting started](getting-started.md#4-test-without-a-window).

## Replace a built-in renderer

Register a renderer under an existing name, such as `TextContent`, before creating the view. The schema stays the same, so the prompt does not change. See [override a component](embedding.md#override-a-component).

## A component that only displays

`create` is the only method without a default, so a component that only shows its arguments can be a lambda:

```java
registry.register("Badge", (node, ctx) -> new Label(node.props().string("text")));
```

The default `update` returns `false`, so the view builds a new `Label` whenever the arguments change and skips the node when they don't. That is fine for a label. A component that takes input, holds focus or scrolls should patch its node in `update`, as `Rating` does.

## More

[Host API details](host-api.md#the-fxcomponent-contract) has the full `FxComponent` contract, how slots pass plain values to containers, a minimal component with its own schema, and custom functions and actions the model can call.

## Checklist

- The schema and the renderer use the same name, and the view uses the extended spec.
- `update` patches in place and returns `true` for its own node type.
- Handlers read the latest props stored on the node.
- State is read and written through `ctx`.
- Actions wait until streaming ends.
- Colors come from `ctx.theme()` or `-oui-` lookups.
- A test streams the program in small chunks and checks that the node is reused.
