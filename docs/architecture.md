# Architecture

How a string of OpenUI Lang becomes JavaFX controls, and which file to open when you want to change something. If you haven't rendered anything yet, start with [getting started](getting-started.md).

## The pipeline in brief

```text
text → parser → language rules → session and evaluation → reconciler → component registry → JavaFX nodes
```

1. Text. The host calls `OpenUIView.push` or `setText` from any thread. `Program` keeps the text of one message.
2. Parser. The official Kotlin `openui-lang` 1.3.0 parser reads the text, a chunk at a time while streaming.
3. Language rules. `LanguageRules` corrects the few inputs where 1.3.0 differs from the written spec. `InlineTail` speeds up one large streaming shape and gives the same result.
4. Session and evaluation. `Session` holds state, forms, actions and tools. `Values` turns the evaluated program into a tree of keyed `UINode`s.
5. Reconciler. `Reconciler` compares the tree with the last frame and skips, updates or creates each node by key.
6. Component registry. `ComponentRegistry` maps each component name to an `FxComponent`. `StandardComponents` fills it.
7. JavaFX nodes. The renderers build and patch controls, which `OpenUIView` shows.

The view never rebuilds what it can patch, so a field keeps its focus and caret while the model writes.

### Reading the code

Read the core in the order a chunk travels through it. Paths under `adapter/` are in `openui-fx/src/main/java/dev/openuifx/adapter/`.

1. [`OpenUIView`](../openui-fx/src/main/java/dev/openuifx/OpenUIView.java) queues calls from any thread and runs one frame per pulse in `flush()`.
2. [`Session`](../openui-fx/src/main/java/dev/openuifx/adapter/Session.java) owns one message. `render()` ties the steps below together.
3. [`Program`](../openui-fx/src/main/java/dev/openuifx/adapter/Program.java) feeds text to the parser, holds patches until `finish` and re-parses the whole text at the end.
4. [`ParserText`](../openui-fx/src/main/java/dev/openuifx/adapter/ParserText.java) rewrites the few inputs the parser misreads. [`TailScanner`](../openui-fx/src/main/java/dev/openuifx/adapter/TailScanner.java) reads that text and tells `Program` how much of an unfinished tail is safe to show. [`HeldValues`](../openui-fx/src/main/java/dev/openuifx/adapter/HeldValues.java) holds values computed from a statement that is still streaming.
5. [`LanguageRules`](../openui-fx/src/main/java/dev/openuifx/adapter/LanguageRules.java) corrects the parser result where it differs from the spec. `InlineTail` is a speed path beside it.
6. [`Values`](../openui-fx/src/main/java/dev/openuifx/adapter/Values.java) turns evaluated values into keyed `UINode`s and `Props`.
7. [`Reconciler`](../openui-fx/src/main/java/dev/openuifx/adapter/Reconciler.java) skips, updates or creates each node by key.
8. [`ComponentRegistry`](../openui-fx/src/main/java/dev/openuifx/api/ComponentRegistry.java), [`FxComponent`](../openui-fx/src/main/java/dev/openuifx/api/FxComponent.java) and [`StandardComponents`](../openui-fx-components/src/main/java/dev/openuifx/components/StandardComponents.java) are the renderer contract and the standard set.
9. Then, as needed: `Tools` for queries and mutations, `Fields` for forms, `StreamingEdits` for typing into a field that is still streaming.

## Layers

| Layer | Where | Role | Public |
| --- | --- | --- | --- |
| Language | `com.openui:openui-lang` | Parser, evaluator and `Library` from the OpenUI Lang reference implementation, ported to the JVM. No JavaFX. | Yes, as a dependency |
| Bridge | `dev.openuifx.adapter` in `openui-fx` | Turns parse results into a keyed tree, keeps state, runs actions and tools, and reconciles nodes. | No |
| Host API | `dev.openuifx` in `openui-fx` | `OpenUIView`, the bundled catalogs, `LibrarySpec` and message helpers. | Yes |
| Component API | `dev.openuifx.api` in `openui-fx` | `FxComponent`, `ComponentRegistry`, `RenderContext`, `UINode`, `Props`, `Theme`, `ToolProvider`. | Yes |
| Native controls | `openui-fx-components` | One `FxComponent` per standard component, plus the stylesheet and fonts. | Yes |
| Data | `openui-fx-monid` | A `ToolProvider` that serves `Query()` from Monid. | Yes |

The core module renders nothing by itself. It knows how to parse, evaluate and reconcile, and asks the registry for every node. The components module supplies the registry. You can replace any renderer, or all of them, without touching the core.

## One frame

```mermaid
flowchart LR
    subgraph any["Any thread"]
        model["Model stream"]
    end
    subgraph fx["JavaFX application thread"]
        queue["OpenUIView<br/>input queue"]
        program["Program<br/>incremental parser"]
        session["Session<br/>state store, forms, drafts"]
        values["Values<br/>keyed UINode tree"]
        reconciler["Reconciler<br/>skip, update or create"]
        registry["ComponentRegistry<br/>FxComponent"]
        nodes["JavaFX nodes"]
        tools["Tools"]
    end
    host["Host callbacks<br/>assistant, URL, action"]
    provider["ToolProvider"]

    model -- "push, setText, applyPatch" --> queue
    queue -- "next pulse" --> program
    program -- "ParseResult" --> session
    session -- "evaluateRoot" --> values
    values --> reconciler
    reconciler -- "create, update" --> registry
    registry --> nodes
    nodes -- "ctx.write, form edits" --> session
    nodes -- "ctx.dispatch" --> session
    session -- "@ToAssistant, @OpenUrl" --> host
    session -- "Query, Mutation" --> tools
    tools -- "call" --> provider
    provider -- "future completes" --> tools
    tools -- "data" --> session
```

1. The host calls `push(delta)`. The view appends it to a buffer and schedules one pulse. Many pushes before the pulse become one parse.
2. On the pulse, `OpenUIView.flush()` runs queued commands in order: pushes, `setText`, `applyPatch`, `setState`, `finish`, `reset`.
3. `Program` feeds the new text to the streaming parser and keeps the latest `ParseResult`.
4. `Session.render()` evaluates the root against the state store and query data. `Values` wraps the result as a tree of `UINode`s, each with a stable key.
5. `Reconciler` walks the tree. For each node it reuses, updates or creates a JavaFX node through the registry.
6. The view swaps the root node if it changed, then updates `errorsProperty()`, `streamingProperty()` and the other observable properties, and notifies listeners.

Nothing else runs between pulses unless a control edits state, a tool returns data, or the theme changes. Each of those schedules another pulse.

## Parser adapter: Program and Session

`Program` owns one message's text and one incremental parser. `push` appends, `set` replaces, `patch` merges an edit, and `finish` closes the stream. While streaming, the last statement may be cut off. `Program` keeps track of the open call and of strings that end mid-value, so components can tell a complete URL from a truncated one (`RenderContext.isTruncated`). While the stream goes on, `RenderContext.isSettled` tells whether later text can still change a string. `Program` answers it only when a component asks, by parsing the shown text once more with a marker where a string could still grow. Patches sent during a stream wait until `finish`. It also strips the `]]>openui:` envelope of stored responses.

`Session` owns everything for one message: the program, the state store, forms, drafts, actions, tools and the reconciler. `reset()` replaces all of it. A `push` after `finish` also resets the session and starts a new message. To restore state for that message, call `reset()`, then `setState`, then push.

## Evaluation: Values

The language library evaluates expressions, references, `$state` reads and built-in functions such as `@Filter`. `Values` is the boundary between those immutable language values and the component API:

- `Props` exposes evaluated arguments as Java types: `String`, `Double`, `Boolean`, `List`, `Map`, `UINode`, `ActionRef` and `Binding`.
- A `$variable` in a bindable position arrives as a `Binding`, so the component can read and write it.
- Each component call becomes a `UINode` whose key is its path from the root, plus the statement name when it has one. In `root = Card([header, body])`, the body's key looks like `root#root.children[ref1]#body`. Array positions of references are counted among references only, so inserting a literal before them does not move their keys.
- The evaluator shares one value for every use of a statement. A program can reference the same statement exponentially often, so conversion stops after 100,000 containers.

## Reconciliation: Reconciler

The reconciler keeps a map from key to mounted node. Every frame it walks the new tree and, for each `UINode`:

- **Skips** it if the type and renderer match, the evaluated arguments are the same, and nothing it read through `RenderContext` has changed: bound `$state`, form values, form errors, the theme, or the streaming flag. Its mounted children are kept as they are and `FxComponent.skipped` is called.
- **Updates** it in place if the key, type and renderer match. The renderer's `update` returns `true`.
- **Creates** a new node for a new key, a new type, a new renderer, or when `update` returns `false`.

Nodes whose keys are not visited are dropped with the old map. If a renderer throws, the frame keeps the last good node, or shows a `Render error` notice, and adds a `RenderError` to `getErrors()`.

Two budgets keep a hostile or broken reply from freezing the UI: at most 10,000 components and 256 levels of nesting per frame. Past either, the reconciler shows a `Render limit reached` notice and reports an error.

Because keys are stable and updates patch in place, a text field keeps focus, caret and selection while the model keeps writing. The [typing test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) checks this.

## Components: ComponentRegistry and FxComponent

`ComponentRegistry` maps component names to renderers. `StandardComponents.createRegistry()` fills it with all 82 standard components, and `register` replaces or adds one.

Each family in `openui-fx-components` has a class that registers its components, such as `layout/LayoutComponents.java`, and holds the helpers they share. The layout, card and Cartesian chart families keep one class per component, such as `layout/TabsComponent.java` or `charts/BarChartComponent.java`.

| Method | When | Must |
| --- | --- | --- |
| `create(node, ctx)` | First time a key appears, or after `update` declines. | Return a new node. Render children with `ctx.render(child)`. |
| `update(existing, node, ctx)` | Same key, type and renderer, inputs changed. | Patch in place and return `true`, or return `false`. Never steal focus or reset caret, scroll or selection. |
| `recreate(previous, node, ctx)` | `update` returned `false`. | Return a replacement. The default calls `create`. |
| `skipped(existing, node)` | Nothing changed. | Nothing. It is an observation hook. |

There is no dispose step. A node that leaves the tree is no longer referenced by the view. Renderers that start timers or add listeners outside the node stop them when the node's `sceneProperty()` becomes `null`. [Custom components](custom-components.md) walks through a complete renderer.

## Form state and drafts

`$variables` live in the session's state store. Declarations such as `$stars = 0` set defaults. `ctx.write(binding, value)` stores a user edit, which survives later reparses of the same message. `getState()` returns a snapshot, `setState` restores one, and `addStateListener` reports edits.

Each `Form(...)` gets a `Fields` scope, the `FormScope` that `ctx.form()` returns. Fields register their rules there, and the form is validated right before the first step that submits it (`@ToAssistant`, a custom action or a mutation run), after any `@Set` and `@Reset` steps before that one. Form values are kept in the same store under the form's name.

While streaming, a user can type into a field whose name or `$binding` is still incomplete, such as `Input("pass` that may become `passenger`. `StreamingEdits` holds such edits as drafts, keyed by form, field and path, and applies them once the name is complete. Drafts hold plain values, never controls, so they survive when a tab or accordion remounts its panel. At `finish`, remaining drafts are committed or dropped.

## Actions and tools

A button's `action` argument arrives as an `ActionRef`. `ctx.dispatch(action)` runs its steps in order:

- `@Set` and `@Reset` write state.
- `@Run(query)` refreshes a query. `@Run(mutation)` calls the tool and waits. The remaining steps continue only if it succeeds.
- `@ToAssistant` sends a message with optional context and the form state to `AssistantListener`s.
- `@OpenUrl` passes a URL through the URL policy to `UrlOpener`s.
- Custom steps reach `setActionHandler` and every action reaches `ActionListener`s.

Actions do not run while the reply is still streaming.

`Query(...)` and `Mutation(...)` statements call the view's `ToolProvider`. The provider is called on the FX thread and returns a `CompletableFuture` that may complete on any thread. `Tools` keeps the last result of each query, shows its defaults while loading, refreshes queries on their interval while the view is showing, and reports failures in `getErrors()`. Queries start once the stream finishes. `MonidToolProvider` in `openui-fx-monid` is one implementation.

## Theming

Two layers share the same tokens.

- CSS. `OpenUIView` adds `openui-fx.css`, and `openui-fx-components.css` when the components module is present. Colors are lookups such as `-oui-accent`, `-oui-fg`, `-oui-muted`, `-oui-surface` and `-oui-border`. The built-in Paper and Graphite themes set them in the stylesheet, and the `dark` style class switches between them.
- Java. `Theme` exposes the same colors plus a chart palette. `view.setTheme(theme)` writes a custom theme's tokens as an inline style on the view, and `ctx.theme()` returns it to renderers that draw on a canvas or set colors in code.

A theme change re-renders every node, so renderers that read `ctx.theme()` in `update` stay in step.

## Threading

| Call | Thread |
| --- | --- |
| `push`, `finish`, `setText`, `applyPatch`, `reset`, `setState` | Any. They queue work in submission order. |
| Constructor and everything else on `OpenUIView` | JavaFX application thread. |
| `flush()` | JavaFX application thread. It throws elsewhere. |
| `FxComponent` methods, `RenderContext` | JavaFX application thread, during a frame or an event handler. |
| Listeners: state, edit, parse, assistant, action, URL | JavaFX application thread. |
| `ToolProvider.call` | JavaFX application thread. Return quickly and complete the future from any thread. |

The view renders at most once per pulse. A host that streams 1,000 small deltas a second still triggers one parse and one reconciliation per frame. While the view's window is hidden or the view is detached, query refresh timers pause.

## Where to change what

| To change | Look at |
| --- | --- |
| How a standard component looks or behaves | `openui-fx-components/src/main/java/dev/openuifx/components/<family>/`, such as `forms/TextInputComponents.java` |
| Colors, spacing and fonts of all components | `openui-fx-components/src/main/resources/dev/openuifx/components/openui-fx-components.css` |
| Add a component, or override one in your app | `LibrarySpec.extend().add(...)` and `ComponentRegistry.register(...)`. See [custom components](custom-components.md). |
| The system prompt or the component catalog | `openui-fx/src/main/resources/dev/openuifx/standard.json`, `prompt.txt`, `chat.json` |
| How streaming text is parsed, patches and truncation | `openui-fx/.../adapter/Program.java` |
| How values, bindings and keys reach components | `openui-fx/.../adapter/Values.java` |
| When nodes are reused, updated or created, and render budgets | `openui-fx/.../adapter/Reconciler.java` |
| State, forms, validation and action steps | `openui-fx/.../adapter/Session.java` and `Fields.java` |
| Edits made while a field name is still streaming | `openui-fx/.../adapter/StreamingEdits.java` |
| Query and Mutation calls, caching and refresh | `openui-fx/.../adapter/Tools.java` |
| The public view API and frame scheduling | `openui-fx/src/main/java/dev/openuifx/OpenUIView.java` |
| Theme tokens | `openui-fx/.../api/Theme.java` and `Themes.java` |
| Live data from Monid | `openui-fx-monid/` and [the Monid guide](monid.md) |

## Why the official parser

OpenUI/FX uses the official JVM parser, `com.openui:openui-lang`, instead of writing its own. OpenUI's Solid and official Compose renderers make the same choice: build on the reference implementation for parity with it. A bug fixed upstream is fixed here by a version bump, and the upstream fixtures and differential tests compare like with like. Where the reference differs from the written spec, the adapter corrects it in one place, `LanguageRules`, and [spec compatibility](spec-compatibility.md) lists each difference. Where 1.3.0 has no public accessor for data the renderer needs, `LangInternals` reads the internal member, also in one place.

### The internal boundary

Kotlin's `internal` compiles to public JVM classes, so Java can use parts of `openui-lang` that are not its API: the lexer, the statement splitter, the AST walker, the built-in tables and the evaluated value classes' constructors. Only three adapter classes touch them. `LangInternals` reads internal members of the parse result and values, `LangSyntax` wraps the lexer, the statement splitter and the AST helpers in adapter types, and `LanguageRules` corrects the parser output. Everything else, the examples included, goes through these classes. [LangInternalsBoundaryTest](../openui-fx/src/test/java/dev/openuifx/adapter/LangInternalsBoundaryTest.java) fails the build when any other main source names an internal type, constructor, field or file facade of 1.3.0.

The adapter reads internals because a streaming renderer needs more than a parse result's public face. It must read source token for token as the parser does, rebuild a library with custom functions, swap the root of a parse result, and write an `@Set` value back as source. `openui-lang` 1.3.0 has no public accessor for any of these, and [openui#2018](https://github.com/thesysdev/openui/issues/2018) asks for them. It departs from the reference only where the reference disagrees with the written spec, such as counting unresolved entries in a computed array, because the conformance fixtures and the spec, not one implementation, define the language. Each departure is listed in [spec compatibility](spec-compatibility.md) and tested both ways.

Internal declarations can change in any `openui-lang` release without notice. An upgrade can break these three classes even when the public API is unchanged. So the published `openui-fx` asks for `openui-lang` 1.3.0 strictly: a Gradle build that resolves another version fails at dependency resolution, not at run time. Before the first internal call in any of the three classes, `LangInternals` checks that the `openui-lang` on the class path has every internal member they use. If one is missing, as when a host resolves another version, each call throws one `IllegalStateException` that names the required version, the version found and the missing members, instead of a `NoSuchMethodError` deep in a frame. [LangInternalsGuardTest](../openui-fx/src/test/java/dev/openuifx/adapter/LangInternalsGuardTest.java) runs it against doctored jars, and reads the compiled adapter to check that the list holds exactly the members it uses. To upgrade, update the list in the boundary test from the new sources jar and the member list in `LangInternals`, compile, and run the full suite with the upstream differential tests.

### What it reads, and what would replace it

`MEMBERS` in `LangInternals` lists the 101 internal members the three classes use. Most are the lexer, statement parser and lowering types behind `LangSyntax` and `LanguageRules`. Those `LangInternals` reads for the rest of the adapter fall into six groups. Each would become an ordinary call if `openui-lang` made it public.

| Members | Used by | Why the renderer needs it |
| --- | --- | --- |
| `Library` schema, functions and parameter maps | `Catalog`, `Diagnostics`, `UnknownSlots`, `Session`, `OpenUISerializer` | Rebuild a library with a host's custom components and functions, report an unknown component by name, and know the custom function and action names, which come from the schema's `functions` and `actions` sections. |
| `ParserPreprocess.preprocess` | `LangSyntax`, `Definitions`, `ActionSource` | Read a streaming tail exactly as the parser will, so the view and the parser agree on what has arrived. |
| `ParseResult` and `Program` fields and constructors | `InlineTail`, `LanguageRules` | Swap the root of a parse result without parsing the whole message again, which keeps long tables fast. |
| `AstNode.Comp` mapped keys and values | `LanguageRules` | Rebuild a lowered call with the props its arguments were mapped to. `PendingSlots` and `UnknownSlots` read calls as parsed, before mapping, and match arguments by position. |
| `MaterializeCtx`, `Lowered.Value`, `OpenUIElement` constructors | `LanguageRules` | Evaluate a corrected expression the same way the reference does, where 1.3.0 differs from the spec. |
| `AstData.toData` | `OpenUISerializer` | Write an `@Set` value back as source. The plan's public `toJson()` holds the same data, but `fromJson` stops at 128 levels, which a value 42 objects deep already passes. |

## Tests to run after a change

- `./gradlew :openui-fx:test` covers parsing, evaluation, reconciliation, streaming and the upstream suites.
- `./gradlew :openui-fx-components:test` renders and updates every standard component.
- `./gradlew build` runs everything, including the getting-started project and the rating example.
- `./gradlew :examples:run --args=--smoke` replays a demo in the Playground and prints `SMOKE OK`.
