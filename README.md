<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

OpenUI/FX renders streaming [OpenUI Lang](https://github.com/thesysdev/openui) as native JavaFX controls, so you can fill out a form while the model is still writing it.

<img alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" src="docs/media/hero.gif" width="880">

*The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.*

[Watch the demo (84 s)](https://youtu.be/ijBRuiuPQaE). To try it without building, download the Playground from the [latest release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS (Apple silicon), Windows x64 or Linux x64, open **Replay** and pick a demo. No API key is needed. See the [Playground guide](docs/playground.md) for the other modes and for running from source.

## Quick start

The renderer is on [JitPack](https://jitpack.io/#icantcodefyi/openui-javafx). Add `maven("https://jitpack.io")` to your repositories, JavaFX Controls 21, and this dependency. It brings in the core renderer and the official parser.

<!-- excerpt: examples-hello/build.gradle.kts -->
```kotlin
implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.9")
```

Then create a view and push text into it. Here a timer stands in for the model.

<!-- excerpt: examples-hello/src/main/java/dev/openuifx/hello/HelloStream.java -->
```java
var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
view.setPadding(new Insets(16));
stage.setScene(new Scene(view, 420, 180));
stage.setTitle("Hello OpenUI/FX");
stage.show();

// Stand-in for a model: push one chunk every 300 ms, then finish.
var next = CHUNKS.iterator();
var timer = new Timeline(new KeyFrame(Duration.millis(300), e -> view.push(next.next())));
timer.setCycleCount(CHUNKS.size());
timer.setOnFinished(e -> view.finish());
timer.play();
```

With a real model, send `StandardLibrary.prompt()` as the system message, call `view.push(delta)` for each text delta from any thread, and `view.finish()` at the end. [Getting started](docs/getting-started.md) has the full project for Gradle and Maven, and a test that runs without a window.

## Supported

| Area | Status | Details |
| --- | --- | --- |
| Language | Yes. OpenUI Lang 1.1, as in the [spec at d347e54](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md), through the official Kotlin parser, with corrections where it differs from the written spec. | [Spec compatibility](docs/spec-compatibility.md) |
| Components | Yes. All 82 standard components, and the 84 in the chat library. | [Components](docs/components.md) |
| Streaming | Yes. Text renders on the next JavaFX pulse after it arrives. Focus, caret and selection survive, and unchanged controls are reused. | [How streaming works](docs/streaming.md) |
| Queries and mutations | Yes. `Query`, `Mutation` and `@Run` call your `ToolProvider`, including dependent queries. A Monid provider is included. | [Tools](docs/embedding.md#connect-tools-and-assistant-messages), [Monid](docs/monid.md) |
| Host APIs | Yes. Push, patch, state restore, listeners, themes, prompts from a `LibrarySpec`, serialization and a repair message for bad replies. | [Host APIs](openui-fx/README.md#host-apis) |
| Custom components | Yes. Register an `FxComponent` and extend the spec. | [Custom components](docs/custom-components.md) |

## Results

- 59 of 59 Level 1 and 12 of 12 Level 2 spec fixtures pass. [Fixture parity](docs/spec-compatibility.md#fixture-parity)
- 288,820 of 290,871 streamed frames match the TypeScript reference exactly. The other 2,051 are cases where the written spec and the reference differ, and both outcomes are checked. [Differential report](docs/differential-report.md)
- A keystroke in a 20-field form runs 4 component updates and changes 1 property. [Precise updates](docs/streaming-report.md#precise-updates)

## Where we follow the spec over the reference

The TypeScript reference differs from the written spec in a few places, such as unresolved entries in computed arrays, library calls without `@`, nested loop scope, reserved names and failed dependent queries. OpenUI/FX corrects these in one layer, and the compatibility page lists the reference result next to each one. A few differences it inherits from lang-core 1.3.0 are listed too. See [spec compatibility](docs/spec-compatibility.md#adapter-corrections-matches-written-spec-reference-differs).

## Architecture

```text
text → official Kotlin parser → language rules → session → reconciler → JavaFX nodes
```

The reconciler keeps each control by key and only patches what changed. Every control comes from an `FxComponent` in a registry, so any of them can be replaced. See [architecture](docs/architecture.md).

## Documentation

- [Getting started](docs/getting-started.md) and [embedding the view](docs/embedding.md)
- [Custom components](docs/custom-components.md)
- [Architecture](docs/architecture.md)
- [How streaming works](docs/streaming.md) and the [streaming report](docs/streaming-report.md)
- [Spec compatibility](docs/spec-compatibility.md)
- [Verification](docs/verification.md): test counts, conformance, fuzzing and how to run the build
- [Benchmarks](docs/benchmarks.md)
- [API reference](https://javadoc.jitpack.io/com/github/icantcodefyi/openui-javafx/openui-fx/v0.4.9/javadoc/) (Javadoc on JitPack)
- [Playground](docs/playground.md) and [Monid](docs/monid.md)

## Credits and license

[Thesys](https://github.com/thesysdev/openui) provides the OpenUI Lang specification, parser, standard schema and fixtures. The [brand guide](docs/brand/BRAND.md) documents the Playground’s visual style. IBM Plex Sans and Mono are bundled under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo's music is "Still Air" by [Rotordeck](https://rotordeck.com/music/), released under CC0.

OpenUI/FX is licensed under the [MIT License](LICENSE). The project was built for the Renderer track of Burn The Chat.
