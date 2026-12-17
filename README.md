<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

OpenUI/FX renders streaming [OpenUI Lang](https://github.com/thesysdev/openui) as native JavaFX controls, so you can fill out a form while the model is still writing it.

[Watch the demo (78 s)](https://youtu.be/FmYyGC1DYoM)

<img alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" src="docs/media/hero.gif" width="880">

*The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.*

## Run the Playground

[Download v0.4.1](https://github.com/icantcodefyi/openui-javafx/releases/tag/v0.4.1) for macOS (Apple silicon), Windows x64 or Linux x64. The [releases page](https://github.com/icantcodefyi/openui-javafx/releases) lists all builds.

To run from source, use JDK 17 and a desktop session. Gradle downloads JavaFX 21.0.6 and the parser on the first build.

```sh
git clone https://github.com/icantcodefyi/openui-javafx.git
cd openui-javafx && ./gradlew :examples:run
```

Open **Replay** and choose the [flight booking form](docs/02-flight-booking.png). No API key is required. See [Playground modes](#playground-modes) for more ways to try it.

## Coverage and limits

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/coverage-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/coverage.svg">
  <img alt="59 of 59 Level 1 fixtures, 12 of 12 Level 2 fixtures, 82 of 82 standard components and 495 tests passed" src="docs/svg/coverage.svg" width="880">
</picture>

Level 1 checks how programs evaluate. Level 2 checks interactions such as typing in a field or clicking a button. The build also renders and updates every standard component. A separate [typing test](#streaming-verification) checks focus, caret and selection across 70 renders.

The fixtures cover a subset of the written rules. For example, nested loops that reuse a variable name can bind the wrong value. The [compatibility matrix](docs/spec-compatibility.md) lists known deviations and workarounds.

## Embed a view

With the [Gradle or Maven dependency](docs/getting-started.md) installed, create a view on the JavaFX thread and add it to your scene.

```java
var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
stage.setScene(new Scene(view, 640, 360));
stage.show();

view.push("root = Stack([hdr, frm])\n");
view.push("hdr = TextContent(\"He");
view.push("llo\")\nfrm = Form(\"f\", Buttons([]), [f1])\n");
view.push("f1 = FormControl(\"City\", Input(\"city\"))\n");
view.finish();
```

These calls share a pulse when run together. For a live response, pass each incoming chunk to `push` and call `finish` at the end. Both methods accept calls from any thread. Use `setText` for a complete program, `applyPatch` for an edit and `reset` to clear a session.

Call `view.setDark(true)` on the FX thread to switch to Graphite. The [core guide](openui-fx/README.md) shows how to connect actions, tools and URL handlers and read `errorsProperty()` and `streamingProperty()`.

For chat replies, use the [chat library](#standard-components). If a reply has errors, `view.correctionMessage()` gives the host a repair request to send back to the model.

<details>
<summary>Standalone Gradle project and complete Java example</summary>

In a standalone Gradle project, add the following to `build.gradle.kts`. The components dependency brings in the core renderer. Set `openuiVersion` to the published Git tag, including the leading `v`.

```kotlin
plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

repositories {
    mavenCentral()
    maven("https://jitpack.io") {
        content { includeGroup("com.github.icantcodefyi.openui-javafx") }
    }
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }

val openuiVersion = "v0.4.1"
dependencies {
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:$openuiVersion")
}

application { mainClass.set("HelloStream") }
```

Save this as `src/main/java/HelloStream.java` and run `./gradlew run`. See [Getting started](docs/getting-started.md) for Maven instructions.

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.stage.Stage;

public class HelloStream extends Application {
    @Override public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        var scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        stage.setScene(new Scene(scroll, 640, 360));
        stage.show();

        view.push("root = Stack([hdr, frm])\n");
        view.push("hdr = TextContent(\"He");
        view.push("llo\")\nfrm = Form(\"f\", Buttons([]), [f1])\n");
        view.push("f1 = FormControl(\"City\", Input(\"city\"))\n");
        view.finish();
    }
}
```

</details>

## How streaming works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/streaming-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/streaming.svg">
  <img alt="The same JavaFX label shows He before the closing quote and Hello after the next chunk" src="docs/svg/streaming.svg" width="880">
</picture>

The [streaming example test](openui-fx-components/src/test/java/dev/openuifx/components/ComponentBehaviorTest.java) calls `view.flush()` on the FX thread after each chunk in the example above. The label shows `He` before the closing quote arrives. It changes to `Hello` as the form appears. The next chunk adds the City field, which stays in place after `finish()`.

1. `OpenUIView` buffers incoming chunks. An on-demand `AnimationTimer` drains the queue on the FX thread.
2. `StreamParser` reads the partial program. `Session` evaluates props, bindings and form fields into a tree keyed by statement identity and location.
3. The [reconciler](openui-fx/src/main/java/dev/openuifx/adapter/Reconciler.java) calls `update` when the key, component type and renderer match. It calls `create` for a new node or when `update` returns `false`.

Run `./gradlew :examples:hero` with FFmpeg on your path to regenerate the flight booking GIF. The [renderer](examples/src/main/java/dev/openuifx/examples/HeroRenderer.java) streams a shorter version of the flight demo into a headless JavaFX stage using Monocle.

## Verification

[![CI](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml/badge.svg)](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml)

Run `./gradlew build` on a desktop or `xvfb-run -a ./gradlew build` on Linux with Xvfb installed. The core tests use Monocle. Component snapshots use the desktop toolkit.

The local run passed **495 tests** with no failures. Setting `MONID_API_KEY` enables one additional live integration test. The [CI workflow](.github/workflows/ci.yml) reports JUnit results by task. Linux also runs the two geometry tests under Monocle and, as a non-blocking check, under Xvfb with Openbox. The summary counts each execution separately.

| Module | Passed | What the tests cover |
| --- | ---: | --- |
| `openui-fx` | 220 | Conformance, streaming, TypeScript comparisons, keyboard input, actions, parser deviations, error handling, embedding, the chat library and correction messages |
| `openui-fx-components` | 223 | All 82 standard and 4 chat component samples, registry coverage, focus, Markdown, forms, dialogs, charts, image policy, layout, accessibility and snapshots |
| `openui-fx-monid` | 6 | Requests, authentication, errors, caching, response normalization and the prompt snippet |
| `examples` | 45 | Playground demos, pasted programs, streaming events, code fences, diagnostics and narrow layouts |
| `examples-hello` | 1 | The example renders without placeholders |

### Conformance fixtures

The [OpenUI 1.0 fixtures](openui-fx/src/test/resources/conformance/README.md) come from [upstream revision d347e54](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0). Level 1 covers 58 programs and one validation case with 19 inputs. Level 2 uses test renderers on a JavaFX stage to check clicks, typing, state, host events and tool calls.

The [parser adapter notes](openui-fx/README.md#compatibility-with-openui-lang-130) explain why the renderer parses the accumulated source again at stream end and how it handles lists of actions with `com.openui:openui-lang:1.3.0`.

A [weekly workflow](.github/workflows/upstream.yml) reruns conformance against the latest upstream fixtures. See the [spec compatibility matrix](docs/spec-compatibility.md) for fixture coverage, reference comparisons and known deviations.

### Streaming verification

The default build checks every prefix of **58 Level 1 programs and all seven Playground demos**. The three suites write `upstream-diff.json`, `prefix-production.json` and `typing-during-streaming.json` under `build/reports/`.

- [Upstream comparison](openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) matched **17,286 of 17,286** streaming states against TypeScript `@openuidev/lang-core` 1.3.0. Each comparison covers the evaluated root, declared state, structural diagnostics, unresolved names and incomplete and streaming flags. The [compressed corpus and regeneration instructions](tools/upstream-diff/) keep Node out of the Gradle build.
- [Production widgets](openui-fx/src/test/java/dev/openuifx/adapter/ProductionPrefixTest.java) compared **17,286 prefixes** and made **89,634 identity checks** on surviving nodes, including the final renders. It compares real controls, text, input values, selections, table cells and chart data with a fresh render. Of those prefixes, 9,895 matched directly and 5,884 more matched after opening the streaming view’s tab or accordion section in the fresh view. The test independently verifies which section should be open. The remaining differences were 1,476 waiting messages, 30 deferred unknown-component notices and one pending redefinition. All 65 finished views matched with the same sections open.
- [Typing during streaming](openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) delivered **20 JavaFX key events** to the focused passenger field in a Monocle stage. Across **70 renders**, 59 with selected text, it verified focus, caret, selection, text, binding, control identity, cabin choice and active tab, then checked them again after `finish()`.

The widget test uses the production registry with each program’s own schema. The fixture library has different prop names for some controls and a fixture-only `Metric` that renders as a placeholder. The [generic renderer test](openui-fx/src/test/java/dev/openuifx/adapter/PrefixStreamingEquivalenceTest.java) checks the underlying props too. It matched **17,247 of 17,286** one-shot trees, with nine pending redefinitions (rule 7) and 30 deferred notices. All 65 final trees matched.

[AccessibilityTest](openui-fx-components/src/test/java/dev/openuifx/components/AccessibilityTest.java) audits all 82 component samples after layout. All **40 focusable controls** had names and all **19 images and charts** had descriptions (`openui-fx-components/build/reports/accessibility.json`).

## Time per streamed push

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/pipeline-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/pipeline.svg">
  <img alt="At 2,000 statements, p95 per push was 2.943 ms through reconciliation, 4.297 ms through layout and 10.069 ms through the software snapshot" src="docs/svg/pipeline.svg" width="880">
</picture>

In the [2,000-statement benchmark](docs/benchmarks.md) on an Apple M4 Pro, p95 time through layout fell from **6.126 to 4.297 ms**. Core processing took **2.943 ms** at p95. The FX thread allocated **4,260.2 KiB per push**, down 57% from 9,926.9 KiB.

These headless runs used Monocle and software rendering. Including a 960 × 720 snapshot brought p95 to **10.069 ms**. At 5,000 statements, a separate single-JVM run measured **8.378 ms** through layout with 1,024-character chunks. See the [benchmark notes](docs/benchmarks.md) for the method and results at other sizes.

### Reproduce the measurements

Run `./gradlew -q :benchmarks:tokenToFrame --args="200 2000"` to measure time through layout and the software snapshot. Use `--args=5000` for the larger report.

`./gradlew :benchmarks:run` measures parsing, evaluation and reconciliation per chunk. The earlier [streaming report](docs/streaming-report.md) recorded p95 below 0.4 ms per flush on the six demos and 99.6% node reuse on a 200-statement program at 16 characters per push.

## Check the packaged app and dependencies

Run `./gradlew :examples:run --args=--smoke` to replay Cloud operations offline, check the shift log controls and exit. A successful run prints `SMOKE OK`. Release builds repeat this check with the packaged launcher before archiving.

The independent [consumer-check](consumer-check/) project uses the same dependency coordinates with a local test version. From the repository root, run

```sh
./gradlew publishToMavenLocal -PreleaseVersion=consumer-test
./gradlew -p consumer-check build run
```

It streams two chunks into an offscreen scene and checks the resulting label. On Linux without a display, prefix each JavaFX run with `xvfb-run -a`. CI uses Xvfb on Ubuntu and the native desktop on macOS and Windows.

## Standard components

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/components-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/components.svg">
  <img alt="All 82 standard OpenUI components grouped by family" src="docs/svg/components.svg" width="880">
</picture>

[StandardComponentsCoverageTest](openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsCoverageTest.java) compares the registry with the expected set of names. [StandardComponentsRenderTest](openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsRenderTest.java) creates each sample and updates it in place with the same props. The catalog includes data components such as `Series` and `Point`.

The upstream chat library is supported too. `ChatComponents.createRegistry()` adds `FollowUpBlock`, `FollowUpItem`, `SectionBlock` and `SectionItem` (86 components in all). `ChatLibrary.prompt()` matches the upstream chat prompt. See [getting started](docs/getting-started.md).

To inspect the light and dark component previews, run `./gradlew :openui-fx-components:test --rerun-tasks` and open `openui-fx-components/build/gallery/`. Run `./gradlew :examples:screenshots` to regenerate the Playground captures in `docs/`.

## Playground modes

Three modes work without an API key.

- **Replay** lets you step through seven programs. Pause *Cloud operations* and press **Step** to watch the chart fill in. Try the [flight booking form](docs/02-flight-booking.png), [Kyoto itinerary](docs/03-trip-itinerary.png) or [recorded Monid data](docs/monid.md).
- **Gallery** shows each component beside its source. Search for `BarChart` and switch between Paper and Graphite.
- **Paste & stream** (⌘4 on macOS, Ctrl+4 elsewhere) accepts your own program. Choose **Render** to see it all at once or **Stream** to send as little as one character at a time. Diagnostics appear below the source.

[Live mode](#live-mode) connects to a streaming model endpoint.

## Live mode

Set the endpoint and model in **Live → Settings** or supply environment variables before starting the Playground. The [SSE client](examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java) reads OpenAI-style `choices[0].delta.content` events from `/chat/completions`. Live mode sends a follow-up turn for `@ToAssistant` actions.

| Variable | Default | Purpose |
| --- | --- | --- |
| `OPENAI_BASE_URL` | `https://api.openai.com/v1` | API base URL |
| `OPENAI_API_KEY` | Empty | Bearer token if the server requires one |
| `OPENAI_MODEL` | `gpt-4o-mini` | Model identifier on that server |

For example, with a local Ollama server and `llama3.1` installed, run

```sh
OPENAI_BASE_URL=http://localhost:11434/v1 OPENAI_MODEL=llama3.1 ./gradlew :examples:run
```

## Monid

`openui-fx-monid` connects `Query()` to [Monid](https://monid.ai). Once streaming finishes, the provider fetches Reddit or YouTube data and turns the results into rows for JavaFX tables and charts. It caches responses in memory and applies a timeout and a per-call `maxCost` limit.

Set `MONID_API_KEY` to register `MonidToolProvider` in Live mode and add the tool catalog to the system prompt. To try it offline, replay **Live data via Monid**. The [Monid guide](docs/monid.md) lists the tools and configuration options.

```java
MonidToolProvider.fromEnv().ifPresent(view::setToolProvider);
String prompt = StandardLibrary.prompt() + MonidToolProvider.systemPromptSnippet();
```

## Custom components

Override a renderer by registering it under an existing name before creating the view. A new component name also needs a definition in the LibrarySpec JSON passed to `new OpenUIView(librarySpecJson, registry)`. The [standard library prompt](openui-fx/src/main/resources/dev/openuifx/prompt.txt) is available from `StandardLibrary.prompt()`. Include the new signature when prompting the model.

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

## Credits and license

[Thesys](https://github.com/thesysdev/openui) provides the OpenUI Lang specification, parser, standard schema and fixtures. The [brand guide](docs/brand/BRAND.md) documents the Playground’s visual style. IBM Plex Sans and Mono are bundled under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo's music is "Still Air" by [Rotordeck](https://rotordeck.com/music/), released under CC0.

OpenUI/FX is licensed under the [MIT License](LICENSE). The project was built for the Renderer track of Burn The Chat.
