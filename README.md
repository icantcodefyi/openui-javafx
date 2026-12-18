<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

OpenUI/FX renders streaming [OpenUI Lang](https://github.com/thesysdev/openui) as native JavaFX controls, so you can fill out a form while the model is still writing it.

[Watch the demo (84 s)](https://youtu.be/ijBRuiuPQaE)

<img alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" src="docs/media/hero.gif" width="880">

*The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.*

## Run the Playground

Download the [latest release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS (Apple silicon), Windows x64 or Linux x64.

To run from source, use JDK 17 and a desktop session. Gradle downloads JavaFX 21.0.6 and the parser on the first build.

```sh
git clone https://github.com/icantcodefyi/openui-javafx.git
cd openui-javafx && ./gradlew :examples:run
```

Open **Replay** and choose the [flight booking form](docs/02-flight-booking.png). No API key is required. See [Playground modes](#playground-modes) for more ways to try it.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/media/playground-dark.png">
  <source media="(prefers-color-scheme: light)" srcset="docs/media/playground-light.png">
  <img alt="The Playground shows San Francisco to Tokyo fares, a traveler form and the OpenUI Lang source for both" src="docs/media/playground-light.png" width="880">
</picture>

## What it looks like in code

This shorter version shows three fares and asks for the passenger’s name.

```openui
root = Stack([heading, chart, traveler])
heading = CardHeader("San Francisco to Tokyo", "One way in USD")
chart = BarChart(["5 Nov", "6 Nov", "7 Nov"], [fares])
fares = Series("USD", [940, 890, 915])
traveler = Form("flight", Buttons([]), [name])
name = FormControl("Name on passport", Input("passenger"))
```

With the [dependency installed](docs/getting-started.md), pass the source above as a Java string named `program`. Run this on the JavaFX thread in `start(Stage stage)`.

```java
var view = new OpenUIView(StandardLibrary.load(),
        StandardComponents.createRegistry());
stage.setScene(new Scene(view, 640, 480));
stage.show();
view.setText(program);
```

For a stream, replace `setText(program)` with `view.push(chunk)` for each chunk. Call `view.finish()` once at the end.

## Coverage and limits

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/coverage-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/coverage.svg">
  <img alt="59 of 59 Level 1 fixtures, 12 of 12 Level 2 fixtures, 82 of 82 standard components and 2,781 tests passed" src="docs/svg/coverage.svg" width="880">
</picture>

Level 1 checks how programs evaluate. Level 2 checks interactions such as typing in a field or clicking a button. The build also renders and updates every standard component. A separate [typing test](#streaming-verification) checks focus, caret and selection across 70 renders.

The [compatibility matrix](docs/spec-compatibility.md) compares the written rules and TypeScript behavior for bare builtins, unresolved array entries and nested loop scope.

### Upstream test suites

These counts cover upstream test declarations at [d347e54](https://github.com/thesysdev/openui/tree/d347e54). Several cases can share one Java test. “Covered” means an existing test checks the behavior. “Not applicable” marks framework-specific or Cloud-specific cases.

| Suite | Cases | Ported | Covered | Not applicable | Parser deviations |
| --- | ---: | ---: | ---: | ---: | ---: |
| [lang-core](docs/upstream-tests/lang-core.md) | 263 | 218 | 3 | 42 | 0 |

`./gradlew :openui-fx:test --tests 'dev.openuifx.upstream.core.*'`

| Suite | Cases | Ported | Covered | Not applicable | Deviations |
| --- | ---: | ---: | ---: | ---: | ---: |
| [React, Vue, Svelte and Angular](docs/upstream-tests/renderers.md) | 398 | 278 | 16 | 104 | 0 |

`./gradlew :openui-fx:test --tests 'dev.openuifx.upstream.renderers.*'`

## Embed a view

Send the model the prompt of the library the view parses. `StandardLibrary.prompt()` is the full standard prompt, including its examples and the extra rules for forms, state resets and query refreshes. `LibrarySpec.prompt()` generates the syntax, signature and action sections without those examples and rules. Use it for a [custom library](#custom-components) and pass your own `examples` and `additionalRules` in its options. On the JavaFX thread, pass a method reference such as `client::stream` to `Model.render`. The client should send the system prompt with the user request, call `onChunk` for each text delta and call `onDone` at the end.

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

You can call `push`, `finish` and `setText` from any thread. Use `applyPatch` for an edit and `reset` to clear the session.

Call `view.setDark(true)` on the FX thread to switch to Graphite. The [host API guide](openui-fx/README.md#host-apis) covers parse and edit listeners, serialization, validation rules and message bundles.

For chat replies, use the [chat library](#standard-components). If a reply has errors, `view.correctionMessage()` gives the host a repair request to send back to the model.

<details>
<summary>Standalone Gradle project and complete Java example</summary>

In a standalone Gradle project, add the following to `build.gradle.kts`. The components dependency brings in the core renderer. Set `openuiVersion` to the published Git tag, including the leading `v`. The example uses `v0.4.7`.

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

val openuiVersion = "v0.4.7"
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

The [streaming example test](openui-fx-components/src/test/java/dev/openuifx/components/ComponentBehaviorTest.java) calls `view.flush()` on the FX thread after each chunk in the standalone Java example. The label shows `He` before the closing quote arrives. It changes to `Hello` as the form appears. The next chunk adds the City field, which stays in place after `finish()`.

1. `OpenUIView` buffers incoming chunks. An on-demand `AnimationTimer` drains the queue on the FX thread.
2. `StreamParser` reads the partial program. `Session` evaluates props, bindings and form fields into a tree keyed by statement identity and location.
3. The [reconciler](openui-fx/src/main/java/dev/openuifx/adapter/Reconciler.java) skips unchanged elements. It calls `update` when the key, component type and renderer match. It calls `create` for a new node or when `update` returns `false`.

Reserving space for tabs and pending fields reduced cumulative vertical movement in the [paced replay](docs/benchmarks.md#first-keyboard-interaction-and-vertical-displacement). Flight booking went from 2,294 to 202 px and the ops dashboard from 1,169 to 46 px. Their first controls received a key after 1.41 s and 4.34 s respectively, including stream pacing. As spec §4 rule 5 requires, a child whose statement has not arrived leaves no hole or skeleton. Empty tables and charts show no "awaiting" text. `setHoldPendingSlots(true)` reserves space for pending children as an opt-in, but it changed no demo's measured movement.

Run `./gradlew :examples:hero` with FFmpeg on your path to regenerate the flight booking GIF. The [renderer](examples/src/main/java/dev/openuifx/examples/HeroRenderer.java) streams a shorter version of the flight demo into a headless JavaFX stage using Monocle.

## Verification

[![CI](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml/badge.svg)](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml)

Run `./gradlew build` on a desktop or `xvfb-run -a ./gradlew build` on Linux. Core tests use Monocle. Add `-Pmonocle` (or `monocle=true` in `~/.gradle/gradle.properties`) to run the component and example tests and `:examples:run --args=--smoke` headless too, with no window on screen.

**2,788 tests passed locally** across `openui-fx` (810), `openui-fx-components` (1,920), `openui-fx-monid` (6), `examples` (51) and `examples-hello` (1). One live Monid test was skipped because `MONID_API_KEY` was unset. Three serializer round trips were skipped because their conformance inputs have no root to render. [CI](.github/workflows/ci.yml) counts each execution separately. Linux runs two geometry tests under Monocle and repeats them under Xvfb with Openbox as a non-blocking check.

[CI](.github/workflows/ci.yml) installs tagged builds from JitPack in a clean Gradle project. A [weekly check](.github/workflows/upstream.yml) runs the latest upstream fixtures.

### Conformance fixtures

The [OpenUI 1.0 fixtures](openui-fx/src/test/resources/conformance/README.md) come from [revision d347e54](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0). Level 1 covers 58 programs and one validation case with 19 inputs. Level 2 checks interactions, state, host events and tools on a JavaFX stage. See the [compatibility matrix](docs/spec-compatibility.md) and [parser notes](openui-fx/README.md#compatibility-with-openui-lang-130).

### Streaming verification

The [differential test](docs/differential-report.md) compared **290,871 frames across 311 programs** covering all 82 components. Of these, 288,820 matched TypeScript exactly. The test checks both outcomes for 1,721 frames with unresolved computed-array entries (§2.3) and 330 unfinished redefinitions at EOF (§4 rule 7).

The widget test uses a subset of those frames, the 17,286 prefixes from the 58 fixtures and seven demos. It checked node identity 89,633 times. All 65 finished views matched fresh renders with the same sections open. The [typing test](openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) sent 20 key events across 70 renders, 59 with selected text. Focus, caret, selection and cabin choice survived through `finish()`.

A [fuzzer](docs/streaming-report.md#streaming-interaction-fuzzer) streams random and real programs in random chunks while it types, clicks, toggles, focuses and calls `setState` between them. A ten-minute run covers about 5,500 cases and over a million user events. It found 27 bugs, and reviewing one fix found a 28th. Each is now fixed and pinned by a regression test. Two five-minute runs on the current code, 3,433 and 3,198 cases from different seeds, had no failures, and no known seed is open.

The [streaming report](docs/streaming-report.md) describes the checks. Gradle writes `upstream-diff.json`, `prefix-production.json`, `prefix-streaming.json` and `typing-during-streaming.json` to the repository’s `build/reports/` directory.

Across 82 samples, [AccessibilityTest](openui-fx-components/src/test/java/dev/openuifx/components/AccessibilityTest.java) found names for all 40 focusable controls and descriptions for all 19 images and charts. See `openui-fx-components/build/reports/accessibility.json`.

## Time per streamed push

At 2,000 statements on an Apple M4 Pro, [skipping unchanged components](docs/benchmarks.md#skipping-unchanged-components) brought median p95 through layout from **4.449 to 3.978 ms**. Core p95 was **2.355 ms**. The FX thread allocated **3,779.3 KiB per push**, down from 4,280.0 KiB. The timing ranges overlapped across three runs per version.

The [earlier pipeline benchmark](docs/benchmarks.md#focused-fleet-comparison) also measured total time through a 960 × 720 software snapshot. Its p95 was **10.069 ms**, including layout.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/pipeline-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/pipeline.svg">
  <img alt="In the earlier benchmark at 2,000 statements, p95 per push was 2.943 ms through reconciliation, 4.297 ms through layout and 10.069 ms through the software snapshot" src="docs/svg/pipeline.svg" width="880">
</picture>

At 5,000 statements, a separate single-JVM run measured **8.378 ms** through layout with 1,024-character chunks.

Updates stay local. In a 20-field form, a keystroke runs **4 component updates**, the path from the root to the field, and changes **1 property**, the field's text. A streamed chunk after the form skips all 40 field components. See [precise updates](docs/streaming-report.md#precise-updates).

### Reproduce the measurements

Run `./gradlew -q :benchmarks:tokenToFrame --args=2000` to measure time through layout and the software snapshot. Use `--args=5000` for the larger report.

After the language rules pass in `50f5a21`, a [profile-guided pass](docs/benchmarks.md#profile-guided-pass-on-3678700) cut 2,000-statement core p95 from 6.111 to 3.373 ms and ready p95 from 7.523 to 4.761 ms, measured in the same session. `./gradlew -q :benchmarks:coldStart` times fresh JVMs to the first frame, and `./gradlew -q :benchmarks:memoryPerView` reports retained heap per view.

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

`ChatComponents.createRegistry()` registers 84 components. It shares 80 names with the standard registry, omits `Stack` and `Modal`, and adds `FollowUpBlock`, `FollowUpItem`, `SectionBlock` and `SectionItem`. Together the two registries cover 86 distinct names. `ChatLibrary.prompt()` matches the upstream chat prompt. See [getting started](docs/getting-started.md).

To inspect the light and dark component previews, run `./gradlew :openui-fx-components:test --rerun-tasks` and open `openui-fx-components/build/gallery/`. Run `./gradlew :examples:playgroundScreenshots` to regenerate the two flight booking screenshots in `docs/media/`. The separate `:examples:screenshots` task renders all demos in `docs/`.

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

Override a renderer by registering it under an existing name before creating the view. For a new name, use `spec.extend().add("StatusReadout", definition, "Stack.children", "Card.children").build()` with an OpenUI component definition. The targets after the definition name the slots that may hold the component. Without targets, no slot accepts it. Use the extended spec for both `prompt()` and `library()`. The [getting started guide](docs/getting-started.md#generate-a-prompt-for-a-custom-library) shows a complete definition.

The [custom components guide](docs/custom-components.md) builds a tested rating widget, and the [architecture guide](docs/architecture.md) explains how text becomes controls and where to change what.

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
