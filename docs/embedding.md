# Embedding the view

This page covers common host tasks once the [getting started](getting-started.md) example runs: connecting a model, chat replies, themes, state, tools and checking a reply. The [core guide](../openui-fx/README.md#host-apis) lists the remaining host APIs. The [expense desk](../examples-desk/README.md) puts most of them together in one small app.

## Add the view to a layout

`OpenUIView` extends `VBox`. Add it to an existing layout or put it in a `ScrollPane` with `setFitToWidth(true)` for long messages.

- Create the view, register callbacks and read properties on the JavaFX application thread. Observe `streamingProperty()` for progress and `errorsProperty()` for diagnostics.
- Call `push(delta)` from any thread. The view batches consecutive chunks until the next pulse. Call `finish()` once at the end. The next push starts a new message. For tests, call `flush()` on the FX thread to apply pending changes immediately.
- Use `setText(program)` for a complete message, `applyPatch(patch)` for an edit and `reset()` to clear the session. All three accept calls from any thread. During streaming, patches merge in order at `finish()`. Replacing the stream with `setText` or `reset` discards waiting patches.

The [flight booking test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) keeps the same passenger field mounted as chunks arrive. It checks focus, caret and selection through `finish()`. If a renderer replaces a field, the new control can lose those details.

For an OpenAI-compatible stream, send `StandardLibrary.prompt()` as the system message. Pass each decoded `choices[0].delta.content` string to `view.push`. Call `view.finish()` on completion. To try this in the hello app, copy the [Playground SSE client](../examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java) into your project and replace the timer.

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

### From FXML

`new OpenUIView()` uses the standard library and, when `openui-fx-components` is on the classpath, its standard components. FXML calls this constructor, so the view needs no factory:

```xml
<?import dev.openuifx.OpenUIView?>
<?import javafx.scene.layout.VBox?>
<VBox xmlns:fx="http://javafx.com/fxml" fx:controller="app.ChatController">
    <OpenUIView fx:id="view"/>
</VBox>
```

The core module has no compile dependency on the components module; the constructor finds `StandardComponents` by name and throws an `IllegalStateException` that explains the fix when it is missing. For a custom library or registry, create the view in code with `new OpenUIView(library, registry)`, or in FXML with `<fx:factory>` on a static method of your own.

### In a Swing app

Host the view in a `JFXPanel`, from the `javafx.swing` module. Creating the first panel starts JavaFX. Create the view on the FX thread with `Platform.runLater`, then call `panel.setScene`. Swing code may call `push`, `finish` and `setState` directly. Tools and listeners run on the FX thread, so they use `SwingUtilities.invokeLater` to change a Swing component or model. A tool can return `CompletableFuture.supplyAsync(work, SwingUtilities::invokeLater)` and the view takes the result back to the FX thread. The [Swing tickets example](../examples-swing/README.md) shows both directions and tests them headless.

## Connect your own model client

Send the model the prompt of the library the view parses. `StandardLibrary.prompt()` is the full standard prompt, including its examples and the extra rules for forms, state resets and query refreshes. `LibrarySpec.prompt()` generates the syntax, signature and action sections without those examples and rules. Use it for a [custom library](#generate-a-prompt-for-a-custom-library) and pass your own `examples` and `additionalRules` in its options. On the JavaFX thread, pass a method reference such as `client::stream` to `Model.render`. The client should send the system prompt with the user request, call `onChunk` for each text delta and call `onDone` at the end.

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

The [host API guide](../openui-fx/README.md#host-apis) covers parse and edit listeners, serialization, validation rules and message bundles.

## Render a chat reply

For a chat response, pair the chat prompt with the chat registry. The standard library has 82 components. Chat shares 80, omits `Stack` and `Modal`, and adds four for a total of 84. Use a vertical `Card` as the root.

```java
var chat = new OpenUIView(dev.openuifx.ChatLibrary.load(),
        dev.openuifx.components.ChatComponents.createRegistry());
chat.setAssistantListener((message, context, form) -> System.out.println(message));
chat.setText("""
        root = Card([sections, suggestions])
        sections = SectionBlock([intro])
        intro = SectionItem("intro", "Overview", [body])
        body = TextContent("Your train arrives at noon.")
        suggestions = FollowUpBlock([next])
        next = FollowUpItem("Show connecting trains")
        """);
```

Send `ChatLibrary.prompt()` as the system message. Selecting the suggestion sends its exact text to the assistant listener. On the FX thread, call `chat.flush()` after `setText()` or `finish()`, then read `chat.correctionMessage()`. If nonempty, you can send it back to the model for a bounded retry. The view never starts a retry itself.

## Theme

The view loads its CSS automatically. On the FX thread, `view.setTheme(theme)` installs the CSS colors from `dev.openuifx.api.Theme` and schedules a render. The built-in light and dark themes use their stylesheet colors. With a custom theme, standard primary buttons use the accent color, and cards use the surface color, including cards in an open modal. Chart series use `palette()`. Custom renderers can read `ctx.theme()` during updates.

On the FX thread, call `view.setDark(true)` for Graphite or `view.setDark(false)` for Paper. Each call replaces the current theme, including a custom one. The next render also updates an open modal.

## Restore state and observe edits

Read `getState()` on the FX thread after pending edits have rendered. To restore the same program on a reused view, call `reset()`, pass the snapshot to `setState(snapshot)`, then push the program. Keep `$` prefixes and nested form entries intact. The snapshot stores data values and excludes transient UI details such as focus, caret position and scrolling. You can also supply individual keys before the first push.

```java
view.setState(java.util.Map.of("$city", "Paris"));
java.util.function.Consumer<java.util.Map<String, Object>> save = snapshot -> System.out.println(snapshot);
view.addStateListener(save);
// When the host stops observing, call view.removeStateListener(save).
```

You can call `setState` after the view has rendered. It queues an update for the next frame. Each supplied key replaces its entire value, including a named form. Other keys stay unchanged. In tests, call `view.flush()` on the FX thread before checking a bound field. Restored `$` bindings override defaults until edited or reset by `@Reset`. Restored form entries apply again when the program’s state declarations change. Whitespace-only edits leave current form values alone.

Listeners receive one immutable snapshot on the FX thread when an edit or action such as `@Set` or `@Reset` changes state in a frame. Defaults, `setState` restores and clearing the view are silent. Read `getState()` for the initial values. An unbound field stores `{"value":"Paris"}`. The renderer adds `componentType` when submitting a registered field.

## Detect an unusable reply

A model can return text that parses but shows nothing. `root = Stack([missing])` names a statement that does not exist, `root = Stack([root])` names one that needs itself to resolve, and `garbage` has no entry at all. A missing reference or a cycle alone leaves `getErrors()` empty, as §2.3 of the spec says. At stream end, valid statements without a `root`, such as `$a = 1` or `a = TextContent("hey")`, produce `no-root`. If a finished reply has text but no statement, such as `garbage` or `root =`, `getErrors()` reports `parse-failed` and `correctionMessage()` passes that error on with a hint to start with `root =`. Empty text reports no error, and `correctionMessage()` asks for a root statement. A prose reply such as `Sorry, I cannot help with that request.` also produces a correction. For an empty layout such as `root = Stack([])`, the correction explains that the root has no visible content. Read these properties on the FX thread after the final frame.

| Property | Meaning |
| --- | --- |
| `contentProperty()` / `hasContent()` | True when the tree shows something: text, data, an action, or a component that needs no arguments. False for `garbage`, `Stack([])` and `Stack([missing], "row")`. Layout options and closed modals do not count as content. |
| `unresolvedReferencesProperty()` / `getUnresolvedReferences()` | Sorted names that are unresolved where they are used (§2.3): names never defined, such as `[missing]`, and a reference that closes a cycle, such as `[a]` for `root = Stack([a])`, `a = Card("A", [b])` and `b = Card("B", [a])`. While streaming it also lists statements that have not arrived yet. |
| `cyclicReferencesProperty()` / `getCyclicReferences()` | Sorted names of every statement on a reference cycle, such as `[root]` for `root = Stack([root])`, or `[a, b]` for the program above. It tells a cycle from a missing name; the cycle adds nothing to `getErrors()`. Empty while streaming. |
| `incompleteProperty()` / `isIncomplete()` | True when the reply ended mid-statement, such as an unclosed call or string. What did arrive still renders. |

No content together with unresolved references usually means the model forgot statements, so ask it again. Cyclic references mean it wrote statements that contain each other. If neither kind of reference is present, check `correctionMessage()` to distinguish missing or malformed output from a valid empty layout.

```java
// On the FX thread after setText(reply) or finish()
view.flush();
String correction = view.correctionMessage();
if (!view.hasContent() && !correction.isEmpty()) {
    System.out.println(correction);
}
```

### Components the library does not define

A model sometimes writes a component that is not in the library, such as `Fancy("x")` in `root = Stack([TextContent("a"), Fancy("x")])`. As the spec says, the view drops the call and shows the rest. `getErrors()` reports an `unknown-component` error naming it, and `correctionMessage()` passes it on, so you can ask the model to try again.

To show where the call was written instead, set a renderer. `OpenUIView::unknownComponentNotice` gives a gray `Unsupported component · Fancy` label, which the Playground uses. Any other function gets the name and returns a node, or `null` for nothing. Pass `null` as the renderer to drop unknown components again.

```java
view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
```

The node takes the call's place among its siblings, while streaming and after. A call with no such place, such as one inside a ternary, gets one node below the tree once the stream ends.

## Override a component

Import `dev.openuifx.api.*`, `javafx.scene.Node` and `javafx.scene.control.Label`. Replace the first line of `HelloStream.start` with this code to render `TextContent` as a plain label.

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

Return `true` to keep the mounted node. Return `false` only when it needs replacement. [Custom components](custom-components.md) walks through a complete renderer with state, an action and a test.

## Generate a prompt for a custom library

The checkout includes `dev.openuifx.LibrarySpec`. Use the same spec for your model and your view so that they agree on argument order. The JavaFX registry supplies renderers. The spec supplies names, types and descriptions.

For example, register a renderer named `Badge` using the label implementation above. Then add its schema to the standard library and allow it inside cards.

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

Send `systemMessage` as the system message. Use `spec.toSpec().toJson()` to persist the definition. For a new catalog start with `LibrarySpec.builder("RootName")`. Declare properties in positional order. A slot is a union of component references in `anyOf`, optionally under `items`. You can omit the property name when the parent has a single slot. Use `override` to replace a definition or `remove` to take components out of unions and groups. A derived library leaves the original unchanged.

For a stored assistant message, use `OpenUIMessage.parse(raw, false)` to read content, attributes and context, and `message.contextData()` to read the context as plain Java maps, lists, strings, `Double`s and booleans. `OpenUIMessage.of(content, context, attributes, true)` builds a message from the same plain values, so Java code needs no `OpenUIValue.Companion` calls. For a response with scripts, use `ResponseBundle.parse(raw, false)` and pass `bundle.program()` to `view.setText` when `bundle.complete()` is true. Pass the entire accumulated string and `true` while streaming. The decoder checks script metadata without executing code. Your tool provider implements the named tools.

`view.setParseResultListener` receives new parse results after the view displays them, while its window is showing. A hidden view delivers the latest result when it shows; read `view.getParseResult()` if the view is never shown. Use `view.setEditListener` to save component and action edits without echoing restored state or declared defaults. `OpenUISerializer.serialize(spec.library(), root)` accepts an evaluated `OpenUIElement` or a lang-core JSON element tree. Parsing and evaluating the output of an evaluated tree gives the same tree. Bindings come back as `$variable` and actions as `Action([...])` calls, but computed values such as `@Count(rows)` are written as their results, and `Query` and `Mutation` statements are not written. Use the JSON tree when you need to keep the expressions.

## Connect tools and assistant messages

Import `dev.openuifx.api.ToolProvider`, `dev.openuifx.api.AssistantListener`, `java.util.Map` and `java.util.concurrent.CompletableFuture`. Install the callbacks after creating `view`.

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

`Query` and `Mutation` call the provider on the FX thread. Return promptly and complete the future with JSON-compatible data from any thread. Return `null` for an unknown tool.

### Numbers arrive as `Double`

The language has one number type, as JavaScript does. Every number reaches Java as a `Double`: in `getState()`, state and edit listeners, tool arguments and action parameters. `Query("getUser", {id: $id}, {})` with `$id = 1` passes `{id=1.0}`, so `"user" + args.get("id")` gives `"user1.0"`. The type does not depend on the value, so a cast to `Double` never fails when the model writes `7.5` instead of `7`. Import `dev.openuifx.OpenUIValues` to read these values as the types you need.

```java
ToolProvider users = ToolProvider.of(Map.of("getUser", args -> {
    long id = OpenUIValues.asLong(args.get("id"));          // 1, and an IllegalArgumentException for 1.5 or "1"
    String key = "user" + OpenUIValues.asString(args.get("id"));   // "user1", as String(1) in JavaScript
    return CompletableFuture.completedFuture(Map.of("id", id, "key", key));
}));
```

| Method | Gives | For `1.0` | For `1.5` | For `null` |
| --- | --- | --- | --- | --- |
| `asLong` | `Long` | `1` | throws | `null` |
| `asInt` | `Integer`, and throws outside the `int` range | `1` | throws | `null` |
| `asString` | `String`, numbers as JavaScript prints them | `"1"` | `"1.5"` | `null` |
| `wholeNumber` | `Long`, never throws | `1` | `null` | `null` |
| `text` | `String`, never `null` | `"1"` | `"1.5"` | `"null"` |

`asLong` and `asInt` accept the same values as `wholeNumber`: a number with no fractional part within ±2<sup>53</sup>. A tool's thrown exception becomes its `tool-error`, so a fractional id shows as a failed query rather than a wrong lookup. `OpenUIValues.text` prints any value as JavaScript's `String(value)` does, the same in every default locale. `OpenUIValues.toJava` converts a language value, such as a state declaration from `view.getParseResult().getStateDeclarations()`, to the same plain data `getState()` returns.

`setAssistantListener` replaces the default callback and leaves added listeners in place. The same pattern applies to `addActionListener` and `addUrlOpener`.

`@ToAssistant` delivers the message, optional JSON context and state on the FX thread. Inside a form, the state is `{formName={field={value=..., componentType=...}}}`. Outside a form, it is the page state: the `$variables`, such as `{$name=Bob}`, and any unbound fields. Start the next request asynchronously. See the [core guide](../openui-fx/README.md) for URL handlers, custom actions and query status.
