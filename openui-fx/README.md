# OpenUI for JavaFX

`OpenUIView` is a JavaFX region built on `VBox`. It renders an OpenUI Lang message as native JavaFX nodes. The core supplies the parser adapter, store, form scopes, reconciliation, host events, tools and styles. The separate `openui-fx-components` module supplies the standard renderers.

## Embed a view

Construct the view on the JavaFX application thread. With the components module on the classpath, register the controls once and share the immutable catalog between views.

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.StandardComponents;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

var registry = new ComponentRegistry();
StandardComponents.registerAll(registry);
String systemPrompt = StandardLibrary.prompt();
var view = new OpenUIView(StandardLibrary.load(), registry);
view.setState(Map.of("$city", "Paris"));
view.addStateListener(snapshot -> System.out.println(snapshot.get("$city")));
view.addActionListener(event -> System.out.println(event.type()));
view.setAssistantListener((message, context, formState) ->
    System.out.println(message + " " + formState));
view.setUrlOpener(url -> getHostServices().showDocument(url));
view.setToolProvider((tool, args) -> switch (tool) {
    case "tickets" -> CompletableFuture.completedFuture(Map.of("count", 7));
    default -> null;
});

view.push("root = Stack([title])\ntitle = TextContent(\"Hel");
view.push("lo\")");
view.finish();
```

Add `view` to a scene, for example as the content of a width-fitting `ScrollPane`. The URL example assumes a JavaFX `Application`. Send `systemPrompt` with the user request and stream the model’s text into `view.push`. See the [model callback example](../docs/embedding.md#connect-your-own-model-client). For a custom library, build the prompt and the parser from the same `LibrarySpec`.

### Host APIs

- `LibrarySpec.extend()` returns a builder. Add, override or remove components, then call `build()`. Generate the prompt and parser from that result and register matching JavaFX renderers.
- `OpenUISerializer.serialize(library, root, state)` writes OpenUI Lang from an element tree. Omit `state` if the program has no initial state. For an evaluated tree, parsing and evaluating the output gives the same tree: a two-way binding is written as its `$variable`, an action as `Action([...])` with one call per step, and a second, different element under a taken statement id gets a free name such as `item_2`. Computed values are written as values, not as the expressions that made them. Queries and mutations are not part of the element tree and are not written.
- `ValidationRules.parse(List.of("required", "minLength:3"))` converts compact strings into structured rules.
- `OpenUIMessage.parse(raw, streaming)` reads framed content, context and attributes. Use `encode()` to write a message. `ResponseBundle.parse(raw, streaming)` extracts the program and script metadata without running scripts. Pass the whole prefix during streaming.
- By default a call to a name the library does not define is dropped, as spec §8.4 says, and reported as an `UnknownComponent` diagnostic. `view.setUnknownComponentRenderer(name -> node)` shows a node where the call was written instead, among its siblings. `OpenUIView::unknownComponentNotice` gives the gray `Unsupported component` notice. Return `null` to show nothing for a name, or pass `null` to drop calls again. See [custom components](../docs/custom-components.md).
- `view.setParseResultListener(...)` receives each new parse result after reconciliation, once the view's window is showing. A result produced while it is hidden is delivered when it shows. `view.setEditListener(...)` receives a state snapshot once per frame with component or action writes. Defaults and `setState` are silent. Pass `null` to detach either listener.

### Input and lifecycle

- `push(delta)`, `finish()`, `setText(full)`, `applyPatch(patch)` and `reset()` accept calls from any thread. Calls are queued in order. Consecutive deltas share a buffer. An on-demand `AnimationTimer` drains it once per pulse. `flush()` on the FX thread applies queued work immediately for a snapshot or test.
- `setText` installs a completed program and preserves user edits. `applyPatch` merges a completed edit by statement name with the official merger, including deletion and reachability pruning. `getText()` returns the last applied source. During streaming, patches wait for `finish()` and merge in order against the completed source. Replacing the stream with `setText` or `reset` discards them. Use `reset()` for an unrelated message. A push after finish starts a new message automatically.
- The entry is `root` if present. Otherwise the parser picks the first value statement that directly calls the library’s root component (`Stack` by default), per [§2.2](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md#22-entry). OpenUI/FX extends §7 by pruning from that fallback when a patch replaces it without defining `root`. Other edits without `root` retain orphans, as in [editing/006](src/test/resources/conformance/editing/README.md).
- Queue `setState(snapshot)` from any thread before the first push or at runtime. It merges only the supplied top-level keys, replacing a supplied named form in full. An empty map changes nothing. Unrelated streaming edits survive the merge. Restored form entries reapply when state declarations change. Unbound fields store only `value`. Submission adds `componentType` for registered fields. To restore values for the same program, pass the immutable `getState()` snapshot back unchanged, including `$` prefixes and nested form entries. It contains data values only. Focus, selection ranges and scroll position are local to the UI. Defaults fill missing keys and `@Reset` restores the declared default. For another stream, call `reset()`, then `setState`, then `push`.
- `addStateListener` receives an immutable snapshot on the FX thread once per frame changed by user edits or actions, including `@Set` and `@Reset`. Streaming edits appear in snapshots for both page fields and named forms. A partial name or binding waits for resolution. When a binding arrives later, the edit moves to its final target. Defaults, `setState` and view resets are silent. Pass the same callback to `removeStateListener` to unsubscribe.
- For a stored or streamed message, `getText()` returns the program that `ResponseBundle.parse` (built on `OpenUIMessage.parse`) selects: the latest `]]>openui:content` section without its `]]>openui:context`, `]]>openui:end` or scripts trailers. This holds whether or not the message begins with a header. While streaming, a marker line that is still arriving is held back, and a retry section replaces the earlier attempt together with the state and tool results it declared. The renderer ignores metadata, context and scripts.
- Custom `FxComponent` renderers may skip `update` for unchanged inputs. Inputs include whether a string or action is unfinished, so a component whose action becomes incomplete is updated even when its props are otherwise equal. Use `RenderContext.read` and `form()` for tracked values. A theme change refreshes the tree. The optional `skipped` hook counts reuse without patching the node. If an update throws, the view keeps the last good node and retries with a fresh instance on the next change.
- Configure callbacks and read snapshots on the FX thread. Observe `streamingProperty()` and `errorsProperty()`, or read `isStreaming()` and `getErrors()`. Published diagnostics clear during streaming. Use `getStreamingErrors()` for a snapshot of provisional errors after a streaming flush. `unresolvedReferencesProperty()`, `contentProperty()` and `incompleteProperty()` tell an unusable reply from an empty one (see [Detect an unusable reply](../docs/embedding.md#detect-an-unusable-reply)).
- Each setter replaces its default callback or clears it with `null`. Independent observers run after that default in registration order. Use `addActionListener`, `addAssistantListener` or `addUrlOpener` and the matching `remove…` method with the same instance.
- `setActionListener` receives all host events with type, message, params, form name and form state. `setAssistantListener` receives the message, arbitrary context and form snapshot for `@ToAssistant`. Register a named custom action with `setActionHandler(name, params -> ...)`.
- `setUrlOpener` receives links allowed by the URL policy. By default, URLs must use HTTP or HTTPS and have a host. `setUrlPolicy(Predicate<String>)` replaces that check for `@OpenUrl`, Markdown links and external images. The predicate receives the trimmed URL. Pass `null` to restore the default. Changing the policy refreshes rendered links on the next frame. After `finish()`, clicking a button with an incomplete or unknown action records a `RuntimeError` and skips every step, including earlier complete steps. This covers unclosed calls, arrays, objects and strings, dangling operators or commas, and incomplete references such as `@Run(del`. The check uses the frame on screen, so it also applies when a complete program is replaced by an unfinished one, and to a handler a custom component kept from an earlier frame. Button labels supply a fallback message only when the action argument is absent. No URL opens automatically.
- `ToolProvider.call(name, args)` runs on the FX thread and should return promptly. Complete its future with JSON-compatible data from any thread. Return null for an unknown tool, and override `toolNames()` so the `tool-not-found` hint lists the tools. `ToolProvider.of(map)` does both for a map of handlers keyed by tool name. `getQueryStatus()` includes results, mutation states, `__openui_loading`, `__openui_refetching` and `__openui_errors`. Polling uses seconds and pauses while the view has no visible window. Reset invalidates pending completions without cancelling host-owned futures.

### Theme

The view loads its CSS automatically. On the FX thread, `view.setTheme(theme)` installs the CSS colors from `dev.openuifx.api.Theme` and schedules a render. The built-in light and dark themes use their stylesheet colors. With a custom theme, standard primary buttons use the accent color, and cards use the surface color, including cards in an open modal. Chart series use `palette()`. Custom renderers can read `ctx.theme()` during updates.

Call `view.setDark(false)` to restore Paper or `view.setDark(true)` to switch to Graphite.

## How a frame works

1. `adapter.Program` feeds live chunks to the Kotlin streaming parser. A partial string can render before its closing quote. The store updates pristine defaults while preserving user writes. The runtime waits for completion before starting tools.
2. `adapter.Session` evaluates the tree against the current store and tool results. `Values` exposes lazy Java props in positional order. Bindings round-trip through the evaluator. `Fields` validates registered inputs with the upstream structured validators. The nearest named form owns its fields. Page-level events carry page fields and state variables.
3. `Reconciler` keys nodes by parent path, property, statement or inline component ID and occurrence. A reference keeps its identity when an unresolved sibling appears. Nodes without an ID use their array position. A renderer implements `FxComponent.create` and `update`, calls `ctx.render(child)` for nested components, and returns false from `update` only when replacement is necessary. Avoid resetting unchanged text or replacing unchanged child lists. The runtime never requests focus. Missing renderers get inline labels. The parser drops calls to components the library does not define, and the view shows nothing for them unless the host sets an unknown-component renderer, whose node takes the call's place.
4. `ctx.dispatch` executes steps in order. A null plan uses the button label. Set expressions and mutation arguments evaluate against current state. A mutation suspends the remaining steps until success and rejects a second run while loading. The suspended steps survive `applyPatch`: each resolves its target against the program current when it runs, and a `@Run` whose statement was deleted meanwhile is skipped with a `runtime-error` diagnostic naming it. `reset()` or `setText` with a different program drops them, so a stale completion never acts on a new message. A query refresh runs independently. Requests have per-statement versions and cache keys, keeping previous data visible and ignoring stale completions. Async callbacks return to the FX thread.
5. The view loads `openui-fx.css` and picks up the optional standard component stylesheet from the classpath. The root uses `openui-fx` and `openui-root`, plus `dark` and `openui-dark` in dark mode.

### Compatibility with openui-lang 1.3.0

**Streaming rule 7** in [the written language spec](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md#4-streaming) makes a final redefinition win. Given a completed `title = Text("Hello")` followed by `title = Text("New`, the pending frame shows **Hello** and the finished frame shows **New**. Kotlin 1.3.0's incremental finish keeps the first value. This adapter performs one batch parse of the accumulated source on the end signal. The regression runs through a mounted JavaFX label.

Kotlin 1.3.0 checks action unions more strictly than section 6.3. `adapter.Catalog` admits an array in the compiled ActionExpression union so a plain action list stays data. Only an action plan is dispatchable. The original JSON stays intact. This adapter reads Kotlin module-internal schema and function accessors, so recheck it when upgrading the pinned dependency.

Section 1.5 of the written spec reads a call without `@` as a reference, but lang-core 1.3.0 demotes only built-ins. A bare `Double(21)` or `Notify("hi")` that names a library function or action still runs there. The adapter follows the written spec: such a call is an unresolved reference, its arguments are dropped and only `Action` works without `@`. See [CustomCallsTest](src/test/java/dev/openuifx/adapter/CustomCallsTest.java).

Both 1.3.0 parsers inline a referenced literal before checking custom function arguments. With `x = 5`, `@Upper(x)` reports `type-mismatch` where §3.6 of the written spec asks for `runtime-error`. The adapter inherits this. A `$variable` argument reports `runtime-error` as written.

See the [spec compatibility matrix](../docs/spec-compatibility.md) for section coverage, the Rule 7 end-of-stream fix and this inherited deviation. The [lang-core test inventory](../docs/upstream-tests/lang-core.md#port-conventions) lists where the ported tests use the Kotlin runtime's equivalent of a TypeScript API.

### Language rules enforced by the adapter

[LanguageRulesTest](src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) checks bare builtins, omission of unresolved array entries, `Query` and `Mutation` inside arrays and objects, invalid components in computed arrays, member access on components, and nested `@Each` scope. In each case OPENUI/FX matches the written spec and the TypeScript 1.3.0 reference differs. The [comparison table](../docs/spec-compatibility.md) records both outcomes. Recheck the Kotlin token, AST and lowered-value accessors when upgrading the parser.

## Verification

Run `./gradlew :openui-fx:build` on JDK 17. Tests use JavaFX 21.0.6 and Monocle with software rendering. No display server is required. GitHub Actions runs the repository build on Ubuntu with Xvfb for modules using the desktop toolkit and publishes the JUnit totals and HTML reports.

The [pinned conformance fixtures](src/test/resources/conformance/README.md) come from `spec/fixtures/1.0` at upstream commit `d347e541969ff2757e9f699977e5177bbfa3eb97`, the revision of the OpenUI Lang 1.1 spec. Level 1 compares canonical trees, state, errors as a multiset, unresolved names and orphans as sets, merged statement order, validation and the round-trip case. Level 2 mounts a real JavaFX stage with test renderers for the fixture library, fires buttons, edits fields and compares host events, state and tool calls. These checks exercise the core independently of the visual catalog.

| Suite | Passed | Skipped | Failed |
| --- | ---: | ---: | ---: |
| Level 1, including 58 programs and one 19-vector validation case | 59 | 0 | 0 |
| Level 2, nine action and three state interactions | 12 | 0 | 0 |
| Streaming, including every split of all 58 programs | 61 | 0 | 0 |
| Actions, chat, diagnostics, embedding, program tails and runtime | 56 | 0 | 0 |
| Language rules and inline streaming | 9 | 0 | 0 |
| Serializer round trips over the demos and conformance inputs | 69 | 3 | 0 |
| Streaming torture tests | 32 | 0 | 0 |
| Layout and render boundaries | 18 | 0 | 0 |
| Generic and production prefixes, typing and differential replay | 4 | 0 | 0 |
| [lang-core ports](../docs/upstream-tests/lang-core.md) | 222 | 0 | 0 |
| [Renderer ports](../docs/upstream-tests/renderers.md) | 67 | 0 | 0 |
| **Total** | **609** | **3** | **0** |

The table counts JUnit executions. The linked inventories count upstream declarations. One Java test can cover several declarations and one declaration can generate several tests.

Streaming tests evaluate intermediate frames at every two-chunk boundary, one character at a time and with four seeded random chunk patterns. Editing cases use the merged program. Additional mounted checks cover end-of-stream redefinition, background coalescing, focus, caret, selection, scroll and edits across patches.

## Chat responses and model repair

Use `new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry())` with `ChatLibrary.prompt()`. The [upstream chat catalog](https://github.com/thesysdev/openui/blob/59610d094a9075381c594b40d3d3753655df537e/packages/react-ui/src/genui-lib/openuiChatLibrary.tsx) has a vertical `Card` root with optional sources. It shares 80 of the 82 standard components, excludes `Stack` and `Modal`, and adds `SectionBlock`, `SectionItem`, `FollowUpBlock` and `FollowUpItem`. That gives 84 chat components and 86 distinct names overall. Sections open as they stream and return to the first section on completion unless the user intervenes. User selections follow the same sections as referenced values complete or earlier sections arrive. Follow-ups emit `continue_conversation` with the suggestion text.

On the FX thread, `view.correctionMessage()` formats the last flushed errors using the [upstream renderer example](https://github.com/thesysdev/openui/blob/59610d094a9075381c594b40d3d3753655df537e/docs/content/docs/openui-lang/renderer.mdx#L75-L89). Upstream documents the format without exporting a helper. JavaFX appends a separate `[parser] Unresolved reference: name` entry per missing name and `[parser] Incomplete output.` for truncation. When the parser finds no entry and reports no errors or missing references, the correction asks for a root statement without adding a synthetic error to `getErrors()`. The result is empty while streaming or when no issues remain. This works with either catalog.

## Reproduce the libraries

The bundled JSON and prompt were generated from `@openuidev/react-ui@0.20.6` with `@openuidev/lang-core@1.3.0`, `@openuidev/react-lang@1.3.0` and `zod@4.6.7`. The zod version matters: older 4.x releases write each nullable number as `anyOf` and add an `id` to every component schema. Run this as an ES module in a temporary npm project with those packages installed. Copy the four outputs into `src/main/resources/dev/openuifx/` alongside the upstream license. Since 0.20.3 the only schema change is the optional `stackGroups` argument of `BarChart`.

```js
import { writeFileSync } from "node:fs";
import { openuiLibrary, openuiPromptOptions, openuiChatLibrary, openuiChatPromptOptions } from "@openuidev/react-ui/genui-lib";

writeFileSync("standard.json", JSON.stringify(openuiLibrary.toSpec(), null, 2) + "\n");
writeFileSync("prompt.txt", openuiLibrary.prompt(openuiPromptOptions));
writeFileSync("chat.json", JSON.stringify(openuiChatLibrary.toSpec(), null, 2) + "\n");
writeFileSync("chat-prompt.txt", openuiChatLibrary.prompt(openuiChatPromptOptions));
```
