# Custom components

This guide adds a `Rating` component to the standard library. The model can write it, the view renders it as native buttons, and a test checks it. The code on this page is the [rating example](../examples/src/main/java/dev/openuifx/examples/rating/) in the repository, and a test keeps the two in sync.

The finished component handles:

- streaming, so the row is created once and patched as arguments arrive;
- state, so a click writes to a bound `$variable` or to the enclosing form;
- an action, so a click can run `@ToAssistant`, `@Set` or any other step;
- theming, so the stars follow Paper, Graphite or a custom `Theme`.

This is the program the model will write:

```openui
root = Card([header, rating, summary])
header = CardHeader("How was your stay?")
rating = Rating("stay", "Your rating", 5, $stars, @ToAssistant("Rated the stay"))
summary = TextContent("Stars: " + $stars)
$stars = 0
```

## Two halves

A component has two parts that share one name.

| Part | Lives in | Used by |
| --- | --- | --- |
| A JSON Schema definition | `LibrarySpec` | The prompt, so the model knows the arguments, and the parser, so it accepts the call |
| A renderer | `ComponentRegistry` | `OpenUIView`, to turn each evaluated call into a JavaFX node |

If the schema is missing, the parser drops the call, the view shows nothing for it and `getErrors()` reports an `UnknownComponent` error. If the renderer is missing, the view shows a gray `Unsupported component` notice in place of the node. To show something for a name the library does not define, pass a function to `OpenUIView.setUnknownComponentRenderer`. It gets the component name and returns a node, which appears where the call was written, among its siblings, or `null` to show nothing. `OpenUIView::unknownComponentNotice` shows the gray notice, and `null` as the function drops the call again. The `UnknownComponent` error is reported either way.

```java
view.setUnknownComponentRenderer(name -> new Label(name + " is not available in this app"));
```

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

The reconciler calls `create` the first time a `Rating` appears, then `update` with the same node on every later frame where its inputs changed. Most of the rules for a good renderer follow from that.

- **Patch, do not rebuild.** `update` changes text and styles on the existing buttons. It adds or removes stars only at the end of the row. A focused star keeps focus while the model writes the rest of the reply.
- **Keep the latest props on the node.** Click handlers are installed once, in `create`. They read `props` and `ctx` from the node, so they always act on the current arguments.
- **Read state through `ctx`.** `ctx.read(binding)` and `ctx.form().value(name)` record what the node depends on. When neither the arguments nor those values change, the reconciler skips the node entirely.
- **Write state through `ctx`.** `ctx.write(binding, value)` updates the `$variable`, and dependent nodes such as the summary re-render on the next frame. `ctx.form().setValue` makes the value part of the form that `@ToAssistant` sends.
- **Respect half-written input.** While streaming, `$st` may still grow into `$stars`. `ctx.isProvisional` says so, and the stars stay disabled until the name is complete. Check `ctx.isStreaming()` first, because `isProvisional` makes the node re-render every frame.
- **Fetch only what has settled.** Before loading a URL from an argument, check `ctx.isSettled(url)`. It turns true while the reply is still streaming, once no later text can change the string, and the node is visited again while it is false. The built-in images use it.
- **Run actions after the reply.** `ctx.dispatch(action)` runs the plan and attaches the enclosing form's state. The built-in buttons wait for `isStreaming()` to turn false, and so does this one.
- **Use theme tokens.** `ctx.theme()` returns the view's `Theme`. Changing the theme re-renders every node, so `update` sees the new colors. Stylesheets can use the same tokens as lookups, such as `-fx-text-fill: -oui-accent`.
- **Return `false` only when you cannot patch.** The reconciler then calls `create` again and swaps the node, which loses focus and selection.

There is no dispose callback. The reconciler drops its reference to a node that leaves the tree. If a node starts a timer or listens to something outside itself, stop it when `node.sceneProperty()` becomes `null`.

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

The test runs on the JavaFX thread without showing a window. `flush()` applies queued chunks and renders at once, so each step can be checked. The first test streams the program seven characters at a time and checks that the row node is never replaced. The others check the provisional name, the state and action round trip, and the theme.

To run the tests in your own project without a display, add Monocle as shown in [getting started](getting-started.md#4-test-without-a-window).

## The FxComponent contract

| Method | Called when | Return |
| --- | --- | --- |
| `create(node, ctx)` | A call appears with a new key, or the renderer changed. | A new JavaFX node. |
| `update(existing, node, ctx)` | The key and type match and an input changed. | `true` after patching `existing` in place, `false` to have it recreated. The default returns `false`. |
| `recreate(previous, node, ctx)` | `update` returned `false`. The old node is still attached. | A replacement node. The default calls `create`. |
| `skipped(existing, node)` | Nothing the node depends on changed. | Nothing. Use it for counters in tests. |

`UINode.key()` is the identity across frames. It combines the statement name and the position inside it, so `rating` keeps its key while later statements stream in. `RenderContext.render(child)` renders a nested `UINode` and must be used for every child, so that children are reused too.

`props.children(name)` returns only the components in a slot. A container that draws a slot should use `props.content(name)` instead. When the slot's schema accepts data, as Stack's `children: any[]` does, it also returns each string, number and boolean as a node of type `UINode.TEXT` (`"#text"`) whose `text` property holds the value as JavaScript prints it, such as `42` or `true`. Nulls are left out and nested lists are flattened in order. `ctx.render` draws these nodes as wrapping labels with the style class `openui-primitive-text`. Register a renderer under `"#text"` to draw them differently. Component names are checked when the spec is built: `add` rejects the reserved names of §1.3, such as `Query`, `Action` or `Count`.

## Replace a built-in renderer

Register a renderer under an existing name, such as `TextContent`, before creating the view. The schema stays the same, so no prompt change is needed. See [Override a component](embedding.md#override-a-component).

## A minimal new component

For a new name, use `spec.extend().add("StatusReadout", definition, "Stack.children", "Card.children").build()` with an OpenUI component definition. The targets after the definition name the slots that may hold the component. Without targets, no slot accepts it. Use the extended spec for both `prompt()` and `library()`. The [embedding guide](embedding.md#generate-a-prompt-for-a-custom-library) shows a complete definition. This registry adds the matching renderer.

```java
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import java.util.Objects;
import javafx.scene.Node;
import javafx.scene.control.Label;

final class StatusComponents {
    static ComponentRegistry createRegistry() {
        ComponentRegistry registry = StandardComponents.createRegistry();
        registry.register("StatusReadout", new FxComponent() {
            @Override
            public Node create(UINode node, RenderContext ctx) {
                Label label = new Label();
                label.getStyleClass().add("openui-label");
                update(label, node, ctx);
                return label;
            }

            @Override
            public boolean update(Node existing, UINode node, RenderContext ctx) {
                if (!(existing instanceof Label label)) return false;
                String text = node.props().string("label");
                if (!Objects.equals(label.getText(), text)) label.setText(text);
                return true;
            }
        });
        return registry;
    }
}
```

`create` is the only method without a default, so a component that only displays its arguments can be a lambda:

```java
registry.register("Badge", (node, ctx) -> new Label(node.props().string("text")));
```

The default `update` returns `false`, so the reconciler builds a new `Label` whenever the arguments change and skips the node when they don't. That is fine for a label. A component that takes input, holds focus or scrolls should implement `update` and patch its node, as `Rating` does.

## Custom functions and actions

A library can also declare functions the model calls in expressions, and action steps it hands back to the host. Declare them on the spec builder, then pass the function implementations to `spec.library(...)`. `OpenUIFunctionImpl` has one method, so a Java lambda is enough. `OpenUIValues` reads the JSON signatures and wraps the result, so Java code needs no Kotlin `Companion` calls:

```java
LibrarySpec spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
        .function("Double", OpenUIValues.object("""
                {"params": {"properties": {"n": {"type": "number"}}, "required": ["n"]},
                 "returns": {"type": "number"}, "description": "Twice n"}"""))
        .action("Notify", OpenUIValues.object("""
                {"params": {"properties": {"msg": {"type": "string"}}, "required": ["msg"]},
                 "description": "Shows a notice"}"""))
        .build();
Library library = spec.library(Map.of(
        "Double", args -> OpenUIValues.of(args.get("n").numberOrNull() * 2)));
OpenUIView view = new OpenUIView(library, StandardComponents.createRegistry());
view.setActionHandler("Notify", params -> System.out.println(params.get("msg")));
```

Each builder method that takes an `OpenUIObject` also takes a plain `Map`, such as `.function("Double", Map.of("params", ..., "returns", Map.of("type", "number")))`. Function and action names start with an uppercase letter, as prompt.md §3.1 requires, and a component's required props come before its optional ones; `build()` throws otherwise.

The model writes `@Double(21)` and `Button("Notify", @Notify("Saved"))`. The implementation gets its arguments keyed by param name, after defaults apply. It must be pure and synchronous, because the view may call it on every frame. `spec.library(...)` throws if a key names a function that the spec does not declare. A declared function with no implementation evaluates to null.

Section 1.5 of the spec says built-ins and custom functions need the `@`. OpenUI/FX enforces it for library functions and actions too: `Double(21)` and `Notify("hi")` without the `@` are unresolved references named `Double` and `Notify`, and their arguments are lost. lang-core 1.3.0 enforces it only for built-ins and still runs both, so prompts should keep the `@` for either renderer. See [spec compatibility](spec-compatibility.md#adapter-corrections-matches-written-spec-reference-differs).

## Checklist

- The schema and the renderer use the same name, and the view uses the extended spec.
- `update` patches in place and returns `true` for its own node type.
- Handlers read the latest props stored on the node.
- State is read and written through `ctx`.
- Actions wait until streaming ends.
- Colors come from `ctx.theme()` or `-oui-` lookups.
- A test streams the program in small chunks and checks that the node is reused.
