# Host API details

This page is reference. It holds the edge cases behind [embedding the view](embedding.md) and [custom components](custom-components.md). Read those first. The [core guide](../openui-fx/README.md#host-apis) lists the remaining host APIs.

## Troubleshooting

These add to the table in [getting started](getting-started.md#if-something-goes-wrong).

| What you see | Why | What to do |
| --- | --- | --- |
| `Toolkit already initialized` | A second test class called `Platform.startup`. | Catch the `IllegalStateException`, as `startJavaFx` does. |
| `flush() must run on the JavaFX application thread` | `flush()` ran on the test thread. | Wrap the call in `Platform.runLater`, or use `onFxThread`. |
| A gray `Unsupported component · Name` label | The registry has no renderer for that name. | Use `StandardComponents.createRegistry()`, or register a renderer. See [custom components](custom-components.md). |
| A component is missing and `getErrors()` lists `unknown-component` | The library does not define that name, so the view drops the call. | Add it to the library, or call `setUnknownComponentRenderer` to show a notice where it was written. See [unusable replies](#unusable-replies). |
| `Unsupported JavaFX configuration: classes were loaded from 'unnamed module'` | Tests put JavaFX on the class path. | Nothing. The warning is harmless in tests. |

## Input and threading

- `push`, `finish`, `setText`, `applyPatch` and `reset` accept calls from any thread. The view batches consecutive chunks until the next pulse. For tests, call `flush()` on the FX thread to apply pending changes immediately.
- During streaming, patches merge in order at `finish()`. Replacing the stream with `setText` or `reset` discards waiting patches.
- A field keeps focus, caret and selection because the renderer patches it in place. If a renderer replaces a field, the new control can lose those details.

## FXML

The core module has no compile dependency on the components module. `new OpenUIView()` finds `StandardComponents` by name, and throws an `IllegalStateException` that explains the fix when it is missing. For a custom library or registry, create the view in code with `new OpenUIView(library, registry)`, or in FXML with `<fx:factory>` on a static method of your own.

## Prompts

`StandardLibrary.prompt()` is the full standard prompt, including its examples and the extra rules for forms, state resets and query refreshes. `LibrarySpec.prompt()` generates the syntax, signature and action sections without those examples and rules. Use it for a [custom library](embedding.md#generate-a-prompt-for-a-custom-library), and pass your own `examples` and `additionalRules` in its options.

To try a real model in the hello app, copy the [Playground SSE client](../examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java) into the project and replace the timer.

## Chat replies

Send `ChatLibrary.prompt()` as the system message. Selecting a suggestion sends its exact text to the assistant listener. On the FX thread, call `chat.flush()` after `setText()` or `finish()`, then read `chat.correctionMessage()`. If it is nonempty, you can send it back to the model for a bounded retry. The view never starts a retry itself.

## Themes

The view loads its CSS automatically. On the FX thread, `view.setTheme(theme)` installs the CSS colors from `dev.openuifx.api.Theme` and schedules a render. The built-in light and dark themes use their stylesheet colors. With a custom theme, standard primary buttons use the accent color, and cards use the surface color, including cards in an open modal. Chart series use `palette()`. Custom renderers can read `ctx.theme()` during updates.

`view.setDark(true)` selects Graphite and `view.setDark(false)` selects Paper. Each call replaces the current theme, including a custom one. The next render also updates an open modal.

## State

Read `getState()` on the FX thread after pending edits have rendered. The snapshot stores data values and excludes transient UI details such as focus, caret position and scrolling. You can supply individual keys with `setState` before the first push.

You can also call `setState` after the view has rendered. It queues an update for the next frame. Each supplied key replaces its entire value, including a named form. Other keys stay unchanged. In tests, call `view.flush()` on the FX thread before checking a bound field. Restored `$` bindings override defaults until edited or reset by `@Reset`. Restored form entries apply again when the program’s state declarations change. Whitespace-only edits leave current form values alone.

State listeners receive one immutable snapshot on the FX thread when an edit or action such as `@Set` or `@Reset` changes state in a frame. Defaults, `setState` restores and clearing the view are silent. Read `getState()` for the initial values. An unbound field stores `{"value":"Paris"}`. The renderer adds `componentType` when submitting a registered field.

## Unusable replies

A model can return text that parses but shows nothing. `root = Stack([missing])` names a statement that does not exist, `root = Stack([root])` names one that needs itself to resolve, and `garbage` has no entry at all. A missing reference or a cycle alone leaves `getErrors()` empty, as §2.3 of the spec says. At stream end, valid statements without a `root`, such as `$a = 1` or `a = TextContent("hey")`, produce `no-root`. If a finished reply has text but no statement, such as `garbage` or `root =`, `getErrors()` reports `parse-failed` and `correctionMessage()` passes that error on with a hint to start with `root =`. Empty text reports no error, and `correctionMessage()` asks for a root statement. A prose reply such as `Sorry, I cannot help with that request.` also produces a correction. For an empty layout such as `root = Stack([])`, the correction explains that the root has no visible content. Read these properties on the FX thread after the final frame.

| Property | Meaning |
| --- | --- |
| `contentProperty()` / `hasContent()` | True when the tree shows something: text, data, an action, or a component that needs no arguments. False for `garbage`, `Stack([])` and `Stack([missing], "row")`. Layout options and closed modals do not count as content. |
| `unresolvedReferencesProperty()` / `getUnresolvedReferences()` | Sorted names that are unresolved where they are used (§2.3): names never defined, such as `[missing]`, and a reference that closes a cycle, such as `[a]` for `root = Stack([a])`, `a = Card("A", [b])` and `b = Card("B", [a])`. While streaming it also lists statements that have not arrived yet. |
| `cyclicReferencesProperty()` / `getCyclicReferences()` | Sorted names of every statement on a reference cycle, such as `[root]` for `root = Stack([root])`, or `[a, b]` for the program above. It tells a cycle from a missing name; the cycle adds nothing to `getErrors()`. Empty while streaming. |
| `incompleteProperty()` / `isIncomplete()` | True when the reply ended mid-statement, such as an unclosed call or string. What did arrive still renders. |

No content together with unresolved references usually means the model forgot statements, so ask it again. Cyclic references mean it wrote statements that contain each other. If neither kind of reference is present, check `correctionMessage()` to distinguish missing or malformed output from a valid empty layout.

### Components the library does not define

A model sometimes writes a component that is not in the library, such as `Fancy("x")` in `root = Stack([TextContent("a"), Fancy("x")])`. As the spec says, the view drops the call and shows the rest. `getErrors()` reports an `unknown-component` error naming it, and `correctionMessage()` passes it on, so you can ask the model to try again.

To show where the call was written instead, set a renderer. `OpenUIView::unknownComponentNotice` gives a gray `Unsupported component · Fancy` label, which the Playground uses. Any other function gets the name and returns a node, or `null` for nothing. Pass `null` as the renderer to drop unknown components again. The error is reported either way.

```java
view.setUnknownComponentRenderer(name -> new Label(name + " is not available in this app"));
```

The node takes the call's place among its siblings, while streaming and after. A call with no such place, such as one inside a ternary, gets one node below the tree once the stream ends.

A name the library defines but the registry has no renderer for shows a gray `Unsupported component` notice in place of the node.

## Library specs

`dev.openuifx.LibrarySpec` describes a library: names, types and descriptions. The JavaFX registry supplies the renderers. Use the same spec for the model's prompt and the view's parser.

Use `spec.toSpec().toJson()` to persist the definition. For a new catalog, start with `LibrarySpec.builder("RootName")`. Declare properties in positional order. A slot is a union of component references in `anyOf`, optionally under `items`. You can omit the property name when the parent has a single slot. Use `override` to replace a definition or `remove` to take components out of unions and groups. A derived library leaves the original unchanged.

## Stored messages, listeners and serialization

For a stored assistant message, use `OpenUIMessage.parse(raw, false)` to read content, attributes and context, and `message.contextData()` to read the context as plain Java maps, lists, strings, `Double`s and booleans. `OpenUIMessage.of(content, context, attributes, true)` builds a message from the same plain values, so Java code needs no `OpenUIValue.Companion` calls. For a response with scripts, use `ResponseBundle.parse(raw, false)` and pass `bundle.program()` to `view.setText` when `bundle.complete()` is true. Pass the entire accumulated string and `true` while streaming. The decoder checks script metadata without executing code. Your tool provider implements the named tools.

`view.setParseResultListener` receives new parse results after the view displays them, while its window is showing. A hidden view delivers the latest result when it shows; read `view.getParseResult()` if the view is never shown. Use `view.setEditListener` to save component and action edits without echoing restored state or declared defaults. `OpenUISerializer.serialize(spec.library(), root)` accepts an evaluated `OpenUIElement` or a lang-core JSON element tree. Parsing and evaluating the output of an evaluated tree gives the same tree. Bindings come back as `$variable` and actions as `Action([...])` calls, but computed values such as `@Count(rows)` are written as their results, and `Query` and `Mutation` statements are not written. Use the JSON tree when you need to keep the expressions.

## Tools and assistant messages

`Query` and `Mutation` call the provider on the FX thread. Return promptly and complete the future with JSON-compatible data from any thread. Return `null` for an unknown tool.

Register callbacks with `addAssistantListener`, `addActionListener` or `addUrlOpener`. To unsubscribe, pass the same instance to the matching `remove…` method.

`@ToAssistant` delivers the message, optional JSON context and state on the FX thread. Inside a form, the state is `{formName={field={value=..., componentType=...}}}`. Outside a form, it is the page state: the `$variables`, such as `{$name=Bob}`, and any unbound fields. Start the next request asynchronously.

### Numbers arrive as `Double`

The language has one number type, as JavaScript does. Every number reaches Java as a `Double`: in `getState()`, state and edit listeners, tool arguments and action parameters. `Query("getUser", {id: $id}, {})` with `$id = 1` passes `{id=1.0}`, so `"user" + args.get("id")` gives `"user1.0"`. The type does not depend on the value, so a cast to `Double` never fails when the model writes `7.5` instead of `7`. Import `dev.openuifx.OpenUIValues` to read these values as the types you need.

| Method | Gives | For `1.0` | For `1.5` | For `null` |
| --- | --- | --- | --- | --- |
| `asLong` | `Long` | `1` | throws | `null` |
| `asInt` | `Integer`, and throws outside the `int` range | `1` | throws | `null` |
| `asString` | `String`, numbers as JavaScript prints them | `"1"` | `"1.5"` | `null` |
| `wholeNumber` | `Long`, never throws | `1` | `null` | `null` |
| `text` | `String`, never `null` | `"1"` | `"1.5"` | `"null"` |

`asLong` and `asInt` accept the same values as `wholeNumber`: a number with no fractional part within ±2<sup>53</sup>. A tool's thrown exception becomes its `tool-error`, so a fractional id shows as a failed query rather than a wrong lookup. `OpenUIValues.text` prints any value as JavaScript's `String(value)` does, the same in every default locale. `OpenUIValues.toJava` converts a language value, such as a state declaration from `view.getParseResult().getStateDeclarations()`, to the same plain data `getState()` returns.

## The FxComponent contract

| Method | Called when | Return |
| --- | --- | --- |
| `create(node, ctx)` | A call appears with a new key, or the renderer changed. | A new JavaFX node. |
| `update(existing, node, ctx)` | The key and type match and an input changed. | `true` after patching `existing` in place, `false` to have it recreated. The default returns `false`. |
| `recreate(previous, node, ctx)` | `update` returned `false`. The old node is still attached. | A replacement node. The default calls `create`. |
| `skipped(existing, node)` | Nothing the node depends on changed. | Nothing. Use it for counters in tests. |

A few consequences for renderers:

- After `ctx.write(binding, value)`, nodes that read the `$variable`, such as the rating example's summary, re-render on the next frame.
- While `ctx.isSettled(url)` is false, the node is visited again on each frame, so it sees the URL settle. The built-in images use it.
- Changing the theme re-renders every node, so `update` sees the new colors.
- The reconciler drops its reference to a node that leaves the tree. There is no dispose callback.

`UINode.key()` is the identity across frames. It combines the statement name and the position inside it, so `rating` keeps its key while later statements stream in. `RenderContext.render(child)` renders a nested `UINode` and must be used for every child, so that children are reused too.

`props.children(name)` returns only the components in a slot. A container that draws a slot should use `props.content(name)` instead. When the slot's schema accepts data, as Stack's `children: any[]` does, it also returns each string, number and boolean as a node of type `UINode.TEXT` (`"#text"`) whose `text` property holds the value as JavaScript prints it, such as `42` or `true`. Nulls are left out and nested lists are flattened in order. `ctx.render` draws these nodes as wrapping labels with the style class `openui-primitive-text`. Register a renderer under `"#text"` to draw them differently. Component names are checked when the spec is built: `add` rejects the reserved names of §1.3, such as `Query`, `Action` or `Count`.

### A minimal new component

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
