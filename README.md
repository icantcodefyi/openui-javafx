<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OPENUI/FX — A JavaFX renderer for OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

[![CI](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml/badge.svg)](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml)

OPENUI/FX turns a stream of [OpenUI Lang](https://github.com/thesysdev/openui) into JavaFX nodes. A label can display a partial string before its closing quote arrives. Each new chunk updates the same label in the scene graph. No WebView is involved.

<img alt="Sheet 01 streaming: the chart is plotted point by point while the source on the right is parsed" src="docs/media/hero.gif" width="880">

[Watch the demo (78 s)](https://youtu.be/FmYyGC1DYoM) · [Download the Playground](https://github.com/icantcodefyi/openui-javafx/releases) · [Getting started](docs/getting-started.md) · [Streaming report](docs/streaming-report.md)

## Run the Playground

Look for prebuilt Playground archives for macOS (Apple silicon), Windows x64 and Linux x64 on the [releases page](https://github.com/icantcodefyi/openui-javafx/releases). To run from source, use a JDK 17 installation and a desktop session. The Gradle wrapper downloads JavaFX 21.0.6 and the parser on the first build. Replay and Gallery run without an API key.

```sh
git clone https://github.com/icantcodefyi/openui-javafx.git
cd openui-javafx
./gradlew :examples:run
```

In **Replay**, pause *Cloud operations* and press **Step**. Watch the source advance on the right as the chart fills in. When the replay finishes, select **Request path** to inspect the table above. There are seven bundled programs, including a [flight booking form](docs/02-flight-booking.png), a [Kyoto itinerary](docs/03-trip-itinerary.png) and an offline [Monid live-data sheet](docs/monid.md).

In **Gallery**, search for `BarChart` to see a component beside its source. Switch between Paper and Graphite to check the same data in both themes.

To try your own OpenUI Lang, open **Paste & stream** (`⌘4`, or `Ctrl+4` on Windows and Linux). Type or paste a program, then **Render** it at once or **Stream** it at a chunk size and speed you choose, down to one character at a time. Problems are listed under the source, with line numbers where the statement can be located. It runs without an API key.

**Live** connects to a streaming endpoint [configured below](#live-mode).

## Embed a view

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

val openuiVersion = "v0.4.0"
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

These calls share a pulse when run together. For a live response, pass each incoming chunk to `push` and call `finish` at the end. Both methods accept calls from any thread. Use `setText` for a complete program, `applyPatch` for an edit and `reset` to clear a session.

Call `view.setDark(true)` on the FX thread to switch to Graphite. The [core guide](openui-fx/README.md) shows how to connect actions, tools and URL handlers and read `errorsProperty()` and `streamingProperty()`.

## How a frame reaches the screen

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/pipeline-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/pipeline.svg">
  <img alt="FIG. 1 — Streaming pipeline from token stream through StreamParser, evaluated tree, keyed reconciler, to JavaFX scene graph" src="docs/svg/pipeline.svg" width="880">
</picture>

1. `OpenUIView` buffers consecutive deltas. An on-demand `AnimationTimer` drains the queue on the FX thread.
2. `StreamParser` reads the partial program. `Session` evaluates props, bindings and form fields into a tree keyed by statement identity and location.
3. The [reconciler](openui-fx/src/main/java/dev/openuifx/adapter/Reconciler.java) calls `update` when the key, component type and renderer match. It calls `create` for a new node or when `update` returns `false`.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/streaming-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/streaming.svg">
  <img alt="FIG. 2 — Incremental streaming timeline showing chunks arriving, partial string rendering, form appearing before its fields, and forward references resolving" src="docs/svg/streaming.svg" width="880">
</picture>

The [streaming example test](openui-fx-components/src/test/java/dev/openuifx/components/ComponentBehaviorTest.java) calls `view.flush()` after each chunk on the FX thread to make the intermediate frames observable. The label reads `He` before the closing quote. It changes to `Hello` as the form appears. The next chunk supplies the City field. The test checks that `finish()` keeps that field mounted.

## Verification

Run `./gradlew :examples:run --args=--smoke` to replay Cloud operations offline, check the shift log controls and exit. A successful run prints `SMOKE OK`. Release builds repeat this check with the packaged launcher before archiving.

The independent [consumer-check](consumer-check/) project uses the same dependency coordinates with a local test version. From the repository root, run

```sh
./gradlew publishToMavenLocal -PreleaseVersion=consumer-test
./gradlew -p consumer-check build run
```

It streams two chunks into an offscreen scene and checks the resulting label. On Linux without a display, prefix each JavaFX run with `xvfb-run -a`. CI uses Xvfb on Ubuntu and the native desktop on macOS and Windows.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/coverage-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/coverage.svg">
  <img alt="Local build results — 59/59 Level 1, 12/12 Level 2, 82/82 component samples" src="docs/svg/coverage.svg" width="880">
</picture>

Run `./gradlew build` on a desktop or `xvfb-run -a ./gradlew build` on Linux with Xvfb installed. The core tests use Monocle. Component snapshots use the desktop toolkit.

The local build passed **458 tests** with no failures. One more live Monid integration test runs when `MONID_API_KEY` is set, for **459**. The [CI workflow](.github/workflows/ci.yml) reports JUnit results by task. Linux also runs the two geometry tests under Monocle and, as a non-blocking check, under Xvfb with Openbox. The summary counts each execution separately.

| Module | Passed | What the tests exercise |
| --- | ---: | --- |
| `openui-fx` | 209 | 59 Level 1 cases, 12 Level 2 cases, 61 streaming tests, 2 prefix equivalence tests, 1 TypeScript comparison, 1 Monocle keyboard test, 11 runtime tests, 7 render-limit, shared-subtree and error-boundary tests, 11 action-sequence tests (including targets redefined mid-run), 5 content and cycle diagnostics, 3 embedding API tests (state restore, listeners, patches during streaming), 4 pinned parser deviations and a 32-test streaming torture suite (every byte-boundary split of all seven demos, fenced and truncated model output, a 5,000-row table, typing and tab selection mid-stream, concurrent pushes) |
| `openui-fx-components` | 197 | 82 render samples, 2 registry and resource checks, 22 core behavior tests, 21 per-family behavior tests, 12 node-identity and focus tests, 5 incremental Markdown tests, 27 streaming form tests (streamed defaults, focused `@Set`, password masking, long-form culling), 17 modal, theme, image-policy, narrow-layout, resize and Tab traversal tests (range slider endpoints, chart curve geometries, markdown link activation/tables/nesting, changed-prop updates, binding round-trips, streaming and malformed inputs), 5 accessibility checks and 4 visual and font checks |
| `openui-fx-monid` | 6 | Request shape, auth header, error mapping, caching, output normalization and prompt snippet (+1 live integration test when `MONID_API_KEY` is set) |
| `examples` | 45 | Playground demos, Paste & stream, fence and SSE delta parsing, diagnostics, offline Monid replay with live subreddit switching, Live Monid wiring, gallery and transport |
| `examples-hello` | 1 | The hello app (about 40 lines of application code) renders without placeholders |

### Streaming verification

The default build checks every character of **58 Level 1 programs and all seven Playground demos**. The three suites below write `upstream-diff.json`, `prefix-production.json` and `typing-during-streaming.json` under `build/reports/`.

- [Upstream comparison](openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) matched **17,286 of 17,286** streaming states against TypeScript `@openuidev/lang-core` 1.3.0. Each comparison covers the evaluated root, declared state, structural diagnostics, unresolved names and incomplete and streaming flags. The [compressed corpus and regeneration instructions](tools/upstream-diff/) keep Node out of the Gradle build.
- [Production widgets](openui-fx/src/test/java/dev/openuifx/adapter/ProductionPrefixTest.java) compared **17,286 prefixes** and made **89,640 identity checks** on surviving nodes, including the final renders. It compares real controls, text, input values, selections, table cells and chart data with a fresh render. Of those prefixes, 9,895 matched directly and 5,884 more matched after opening the streaming view’s tab or accordion section in the fresh view. The test independently verifies which section should be open. The remaining differences were 1,476 waiting messages, 30 deferred unknown-component notices and one pending redefinition. All 65 finished views matched with the same sections open.
- [Typing during streaming](openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) delivered **20 JavaFX key events** to the focused passenger field in a Monocle stage. Across **70 renders**, 59 with selected text, it verified focus, caret, selection, text, binding, control identity, cabin choice and active tab, then checked them again after `finish()`.

The widget test uses the production registry with each program’s own schema. The fixture library has different prop names for some controls and a fixture-only `Metric` that renders as a placeholder. The [generic renderer test](openui-fx/src/test/java/dev/openuifx/adapter/PrefixStreamingEquivalenceTest.java) checks the underlying props too. It matched **17,247 of 17,286** one-shot trees, with nine pending redefinitions (rule 7) and 30 deferred notices. All 65 final trees matched.

[AccessibilityTest](openui-fx-components/src/test/java/dev/openuifx/components/AccessibilityTest.java) audits all 82 component samples on a laid-out scene graph: **40/40 focusable controls named, 19/19 images and charts described** (`openui-fx-components/build/reports/accessibility.json`).

On an Apple M4 Pro, [p95 per streamed push](docs/benchmarks.md) grows slowly with answer size: a 200-statement report is ready to draw (reconciled, styled and laid out) in **1.9 ms**, and a 2,000-statement report in **4.6 ms**, or **10.3 ms** including a 960 × 720 software snapshot. These are headless Monocle runs with synthetic chunks that grow from 64 to 512 characters with the report; [the benchmark notes](docs/benchmarks.md) give the method and the Markdown streaming numbers. Long vertical stacks skip layout and drawing for children well outside the viewport (a 160 px band around it stays live, and the focused field and its neighbours stay attached), so those costs stay close to flat.

`./gradlew :benchmarks:run` measures parse, evaluate and reconcile time per chunk. The earlier [streaming report](docs/streaming-report.md) recorded p95 below 0.4 ms per flush on the six demos and 99.6% node reuse on a 200-statement program at 16 characters per push. A [weekly workflow](.github/workflows/upstream.yml) reruns conformance against the latest upstream fixtures.

The [OpenUI 1.0 fixtures](openui-fx/src/test/resources/conformance/README.md) come from [upstream revision d347e54](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0). Level 1 covers 58 programs and one validation case with 19 inputs. Level 2 uses test renderers on a JavaFX stage to check clicks, typing, state, host events and tool calls.

The [parser adapter notes](openui-fx/README.md#compatibility-with-openui-lang-130) explain why the renderer parses the accumulated source again at stream end and how it handles lists of actions with `com.openui:openui-lang:1.3.0`.

See the [spec compatibility matrix](docs/spec-compatibility.md) for fixture coverage, reference comparisons and known deviations.

## Standard components

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/components-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/components.svg">
  <img alt="FIG. 3 — Standard library catalog of 82 registered OpenUI components" src="docs/svg/components.svg" width="880">
</picture>

[StandardComponentsCoverageTest](openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsCoverageTest.java) compares the registry with the expected set of names. [StandardComponentsRenderTest](openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsRenderTest.java) creates each sample and updates it in place with the same props. The catalog includes data components such as `Series` and `Point`.

To inspect the light and dark sheets, run `./gradlew :openui-fx-components:test --rerun-tasks` and open `openui-fx-components/build/gallery/`. Run `./gradlew :examples:screenshots` to regenerate the Playground captures in `docs/`.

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

`openui-fx-monid` wires OpenUI Lang `Query()` directly to the [Monid](https://monid.ai) tool gateway so a model's layout fills native JavaFX tables and charts with live data. Queries run once the streamed program is complete. Curated free `sft` tools (`reddit_top`, `reddit_post`, `reddit_comments`, `reddit_search`, `youtube_search`, `youtube_video`) normalize provider payloads into flat rows with an in-memory cache, per-call `maxCost` cap, timeout and clear `429` error handling. In Playground **Live** mode, setting `MONID_API_KEY` automatically registers `MonidToolProvider`, displays a `[ MONID ]` status tag and appends the tool catalog to the system prompt; sheet **07 · Live data via Monid** replays recorded fixtures offline without a key. See [docs/monid.md](docs/monid.md) for the full tool list and configuration options.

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

[Thesys](https://github.com/thesysdev/openui) provides the OpenUI Lang specification, parser, standard schema and fixtures. The [brand guide](docs/brand/BRAND.md) describes the drawing conventions. IBM Plex Sans and Mono are bundled under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo's music is "Still Air" by [Rotordeck](https://rotordeck.com/music/), released under CC0.

OPENUI/FX is licensed under the [MIT License](LICENSE). Built for the Renderer track of Burn The Chat.
