<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

OpenUI/FX renders streaming [OpenUI Lang](https://github.com/thesysdev/openui) as native JavaFX controls, so you can fill out a form while the model is still writing it.

<img alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" src="docs/media/hero.gif" width="880">

*The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.*

[Watch the demo (84 s)](https://youtu.be/ijBRuiuPQaE). To try it without building, download the Playground from the [latest release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS (Apple silicon), Windows x64 or Linux x64, open **Replay** and pick a demo. No API key is needed. See the [Playground guide](docs/playground.md) for the other modes and for running from source.

## Verify it yourself

These commands need JDK 17 or later and run headless, with no window.

```sh
./gradlew -Pmonocle :openui-fx:test --tests '*ConformanceTest' --tests '*UpstreamDiffTest'
./gradlew -q -Pmonocle :examples:run --args=--smoke
./gradlew build -Pmonocle -q
```

The first takes about 15 seconds after the first download. It prints `Level 1 fixtures: 59 of 59 passed`, `Level 2 fixtures: 12 of 12 passed` and `291322 states compared with upstream lang-core, 289271 equal`. That last count compares parser output with TypeScript lang-core, prefix by prefix, with nothing held back. It does not check the frames the view shows. The other 2,051 states follow the written spec where the reference does not, as the [differential report](docs/differential-report.md) explains. The second replays the Cloud operations demo and prints `SMOKE OK`. The third runs every test and prints nothing when they pass.

The third command also checks the frames the view shows. The prefix comparison streams the 58 fixtures, seven demos and eight string and data-order cases one character at a time, 17,735 prefixes. It compares each frame with a batch render of the text the view showed: 17,726 are equal, and the other 9 are a redefinition still pending under spec §4 rule 7. In 5,847 of those prefixes the view held back a tail that had not settled, such as a total whose data is still streaming in a later statement. With the standard components, the same prefixes pass 89,816 node identity checks. The frame-fidelity check streams the fixtures, the demos and a dashboard written root first and data last in random chunks. Each finished view must show the same text as a batch render. At most 13 of 7,163 frames may show a value that the answer never holds, all from charts redrawn while a series streams or a test placeholder. Before totals waited for their data, the dashboard alone showed 10 such frames. [Verification](docs/verification.md) has the counts.

## Quick start

The renderer is on [JitPack](https://jitpack.io/#icantcodefyi/openui-javafx). Add `maven("https://jitpack.io")` to your repositories, JavaFX Controls 21, and this dependency. It brings in the core renderer and the official parser.

<!-- excerpt: examples-hello/build.gradle.kts -->
```kotlin
implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.12")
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
| Language | OpenUI Lang 1.1, as in the [spec at d347e54](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md), through the official Kotlin parser. | [Spec compatibility](docs/spec-compatibility.md) |
| Components | All 82 standard components and the 84 in the chat library. | [Components](docs/components.md) |
| Streaming | Renders on the next pulse. Focus, caret and selection survive, and unchanged controls are reused. | [How streaming works](docs/streaming.md) |
| Tools | `Query`, `Mutation` and `@Run` call your `ToolProvider`, including dependent queries. | [Tools](docs/embedding.md#connect-tools-and-assistant-messages), [Monid](docs/monid.md) |
| Host APIs | Push, patch, state restore, listeners, themes, prompts, serialization and repair messages. | [Host APIs](openui-fx/README.md#host-apis) |
| Custom components | Register an `FxComponent` and extend the spec. | [Custom components](docs/custom-components.md) |

## Documentation

Start with [getting started](docs/getting-started.md) and [embedding the view](docs/embedding.md). The [documentation index](docs/README.md) lists every guide, including [architecture](docs/architecture.md), [spec compatibility](docs/spec-compatibility.md), [verification](docs/verification.md) and the [API reference](https://javadoc.jitpack.io/com/github/icantcodefyi/openui-javafx/openui-fx/v0.4.12/javadoc/).

## Credits and license

[Thesys](https://github.com/thesysdev/openui) provides the OpenUI Lang specification, parser, standard schema and fixtures. The [brand guide](docs/brand/BRAND.md) documents the Playground’s visual style. IBM Plex Sans and Mono are bundled under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo's music is "Still Air" by [Rotordeck](https://rotordeck.com/music/), released under CC0.

OpenUI/FX is licensed under the [MIT License](LICENSE). The project was built for the Renderer track of Burn The Chat.
