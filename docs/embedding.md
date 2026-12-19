# Embedding the view

Once the [getting started](getting-started.md) example runs, this page shows how to put the view in your own app. The [expense desk](../examples-desk/README.md) does all of it in one small app. [Host API details](host-api.md) has the edge cases.

## Add the view to a layout

`OpenUIView` extends `VBox`, so it goes anywhere a node can. For long messages, put it in a `ScrollPane` with `setFitToWidth(true)`.

- Call `push(delta)` from any thread as text arrives, and `finish()` once at the end. The next `push` starts a new message.
- Call `setText(program)` for a complete message, `applyPatch(patch)` for an edit and `reset()` to clear. These also work from any thread.
- Do everything else on the JavaFX thread: create the view, register callbacks and read properties. `streamingProperty()` shows progress and `errorsProperty()` shows diagnostics.

The view batches chunks and renders once per pulse. A field the user is typing in keeps its focus, caret and selection while new text arrives. The [flight booking test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) checks this.

### From FXML

`new OpenUIView()` uses the standard library and, when `openui-fx-components` is on the class path, the standard components. FXML calls that constructor, so no factory is needed:

```xml
<?import dev.openuifx.OpenUIView?>
<?import javafx.scene.layout.VBox?>
<VBox xmlns:fx="http://javafx.com/fxml" fx:controller="app.ChatController">
    <OpenUIView fx:id="view"/>
</VBox>
```

### In a Swing app

Host the view in a `JFXPanel`, from the `javafx.swing` module. Creating the first panel starts JavaFX. Create the view on the FX thread with `Platform.runLater`, then call `panel.setScene`. Swing code may call `push`, `finish` and `setState` directly. Tools and listeners run on the FX thread, so they use `SwingUtilities.invokeLater` to change a Swing component or model. A tool can return `CompletableFuture.supplyAsync(work, SwingUtilities::invokeLater)` and the view takes the result back to the FX thread. The [Swing tickets example](../examples-swing/README.md) shows both directions and tests them headless.

## Connect your own model client

Send the model `StandardLibrary.prompt()` as the system message, pass each text delta to `view.push`, and call `view.finish()` at the end. With any client that streams text, that is three lines:

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.function.Consumer;

interface Model {
    void stream(String systemPrompt, String request, Consumer<String> onChunk, Runnable onDone);

    static OpenUIView render(Model model, String request) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        model.stream(StandardLibrary.prompt(), request, view::push, view::finish);
        return view;
    }
}
```

Call `Model.render` on the JavaFX thread. For an OpenAI-compatible API, copy the [Playground SSE client](../examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java) into your project. It passes each `choices[0].delta.content` string on:

```java
var client = new OpenAICompatibleSseClient();
client.streamCompletion(
        OpenAICompatibleSseClient.defaultBaseUrl(),
        OpenAICompatibleSseClient.defaultApiKey(),
        OpenAICompatibleSseClient.defaultModel(),
        List.of(new OpenAICompatibleSseClient.Message("system", StandardLibrary.prompt()),
                new OpenAICompatibleSseClient.Message("user", "Show a greeting card")),
        view::push, view::finish,
        error -> { view.reset(); System.err.println(error); });
```

## Render a chat reply

For a chat assistant, use the chat library with the chat registry, and send `ChatLibrary.prompt()` as the system message. The root is a vertical `Card`.

```java
var chat = new OpenUIView(dev.openuifx.ChatLibrary.load(),
        dev.openuifx.components.ChatComponents.createRegistry());
chat.addAssistantListener((message, context, form) -> System.out.println(message));
chat.setText("""
        root = Card([sections, suggestions])
        sections = SectionBlock([intro])
        intro = SectionItem("intro", "Overview", [body])
        body = TextContent("Your train arrives at noon.")
        suggestions = FollowUpBlock([next])
        next = FollowUpItem("Show connecting trains")
        """);
```

Selecting a suggestion sends its text to the assistant listener. The chat library shares 80 of the 82 standard components, leaves out `Stack` and `Modal`, and adds four of its own, for 84.

## Theme

On the JavaFX thread, call `view.setDark(true)` for the dark Graphite theme or `view.setDark(false)` for the light Paper theme. For your own colors, pass a `dev.openuifx.api.Theme` to `view.setTheme(theme)`. Each call replaces the current theme and re-renders.

## Restore state and observe edits

Values the user enters live in the view's state. Save a snapshot when it changes, and pass it back to restore it:

```java
view.setState(java.util.Map.of("$city", "Paris"));
java.util.function.Consumer<java.util.Map<String, Object>> save = snapshot -> System.out.println(snapshot);
view.addStateListener(save);
// When the host stops observing, call view.removeStateListener(save).
```

To restore a whole session on a reused view, call `reset()`, then `setState(snapshot)`, then push the program. Keep the snapshot as `getState()` returned it, `$` prefixes and nested form entries included. [Host API details](host-api.md#state) has the merge rules.

## Detect an unusable reply

A model can return text that shows nothing: a missing `root`, a reference to a statement it never wrote, or plain prose. After the reply ends, ask the view for a correction and send it back to the model if you want a retry. The view never retries by itself.

```java
// On the FX thread after setText(reply) or finish()
view.flush();
String correction = view.correctionMessage();
if (!view.hasContent() && !correction.isEmpty()) {
    System.out.println(correction);
}
```

A component the library does not define is dropped and reported as an `unknown-component` error. To show a gray notice in its place instead, call `view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice)`. [Host API details](host-api.md#unusable-replies) lists every case and the properties that tell them apart.

## Override a component

To change how a standard component looks, register your own renderer under its name. Import `dev.openuifx.api.*`, `javafx.scene.Node` and `javafx.scene.control.Label`, then replace the first line of `HelloStream.start` with this:

```java
ComponentRegistry registry = StandardComponents.createRegistry();
registry.register("TextContent", new FxComponent() {
    @Override public Node create(UINode node, RenderContext ctx) {
        return new Label(node.props().string("text"));
    }

    @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Label label)) return false;
        label.setText(node.props().string("text"));
        return true;
    }
});
var view = new OpenUIView(StandardLibrary.load(), registry);
```

`update` returns `true` to keep the mounted node and `false` only when it must be replaced. [Custom components](custom-components.md) builds a complete renderer.

## Generate a prompt for a custom library

When you add a component, build the model's prompt and the view's parser from the same `LibrarySpec`, so they agree on argument order. This adds a `Badge`, using the label renderer above under that name, and allows it inside cards:

```java
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import java.util.Map;
```

```java
var badge = OpenUIValues.object("""
    {"type":"object","properties":{"text":{"type":"string"}},
     "required":["text"],"description":"A short status label."}
    """);
var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
        .add("Badge", badge, "Card.children")
        .build();
String systemMessage = spec.prompt(Map.of("bindings", true));
var view = new OpenUIView(spec.library(), registry);
view.setText("root = Stack([Card([Badge(\"New\")])])");
```

Send `systemMessage` as the system message. [Host API details](host-api.md#library-specs) covers the rest of the builder, stored messages and serialization.

## Connect tools and assistant messages

`Query` and `Mutation` statements call your `ToolProvider`, and `@ToAssistant` reaches your `AssistantListener`. Import `dev.openuifx.api.ToolProvider`, `dev.openuifx.api.AssistantListener`, `java.util.Map` and `java.util.concurrent.CompletableFuture`, then install both after creating `view`:

```java
ToolProvider tools = (tool, args) -> switch (tool) {
    case "tickets" -> CompletableFuture.completedFuture(Map.of("count", 7));
    default -> null;
};
view.setToolProvider(tools);

AssistantListener assistant = (message, context, formState) -> System.out.println(message);
view.addAssistantListener(assistant);
// To unsubscribe later, call view.removeAssistantListener(assistant).
```

The provider runs on the JavaFX thread, so return quickly. Complete the future from any thread with JSON-compatible data, and return `null` for a tool you don't know. The assistant listener gets the message, optional context and the form state. Start the next model request asynchronously.

Every number arrives as a `Double`, because the language has one number type. Use `OpenUIValues` to read the type you want:

```java
ToolProvider users = ToolProvider.of(Map.of("getUser", args -> {
    long id = OpenUIValues.asLong(args.get("id"));          // 1, and an IllegalArgumentException for 1.5 or "1"
    String key = "user" + OpenUIValues.asString(args.get("id"));   // "user1", as String(1) in JavaScript
    return CompletableFuture.completedFuture(Map.of("id", id, "key", key));
}));
```

[Host API details](host-api.md#numbers-arrive-as-double) lists each conversion. The [core guide](../openui-fx/README.md#host-apis) covers URL handlers, custom actions and query status.
