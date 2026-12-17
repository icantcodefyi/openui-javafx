# Team contract (read first)

Product: **openui-javafx**, a native JavaFX renderer for OpenUI Lang, for the Burn The Chat buildathon, Renderer track
(judged equally on spec coverage, streaming quality, code quality "native to the platform and easy to pick up").
Deadline Dec 20 2026; we aim to finish Dec 12.

Modules and owners:
- `openui-fx` (core) — owner: CORE agent. Implements the `dev.openuifx.api` contract on top of
  `com.openui:openui-lang:1.3.0` (Kotlin headless parser+runtime, sources on Maven Central):
  `OpenUIView` (a JavaFX Region; `push(String delta)`, `finish()`, `reset()`), streaming session,
  keyed reconciler, Props/RenderContext/FormScope impls, actions (@ToAssistant, @OpenUrl, @Set, @Reset, @Run, custom),
  Query/Mutation via a host `ToolProvider`, `AssistantListener` callback, theme + `openui-fx.css`,
  `LibrarySpec` loading (the 82-component standard library schema JSON), prompt generation helper,
  official conformance harness (spec/fixtures/1.0, all program + interaction cases) in JUnit, GitHub Actions CI.
- `openui-fx-components` + `examples` + README/docs — owner: UI agent. `StandardComponents.registerAll(ComponentRegistry)`
  implementing ALL 82 components of the OpenUI standard library (react-ui openuiLibrary) as native JavaFX controls
  (no WebView), the playground/demo app, offline replay of recorded streams, live LLM streaming client.

Rules:
- Only touch your own modules. The `dev.openuifx.api` package is shared: CORE may extend it compatibly
  (add methods with defaults); never break signatures without noting it in CONTRACT.md.
- Java 17, JavaFX 21, Gradle wrapper (`./gradlew`). No WebView.
- Commit often with clear messages on your own branch.

## Core integration

- `dev.openuifx.OpenUIView` accepts `StandardLibrary.load()` and a ComponentRegistry. `dev.openuifx.StandardLibrary.prompt()` returns the generated system prompt.
- New types under `dev.openuifx.api` are AssistantListener (message, context, formState), ToolProvider (tool, args → CompletableFuture), ActionEvent and Themes (LIGHT / DARK). No existing signatures change.
- `view.setText(full)` loads completed text, `push(delta)` streams until `finish()`. `view.setDark(boolean)`, `view.setTheme(Theme)`, `view.setUrlOpener(Consumer<String>)`, `view.setUrlPolicy(Predicate<String>)`, `view.setActionListener(Consumer<ActionEvent>)`, `getState()`, `getErrors()`, `errorsProperty()` and `streamingProperty()` are available.
- `ctx.form()` is always a scope. Its formName() is null outside a Form. Values are raw field values, the runtime wraps them for host events. `ctx.dispatch(null)` sends the current button label (or IconButton name) as a default assistant message. `ctx.openUrl(String)` and `ctx.allowsUrl(String)` (default methods on `RenderContext`) route external link activations through the same host URL policy and `urlOpener` path as `@OpenUrl`. CSS root classes are openui-fx and dark.
