# Verification

## For judges

Run `./gradlew judgeCheck` from the repository root with JDK 17. It runs locally on Monocle without a window or a key. It prints the fixture totals, frame and identity counts, fuzz results, `SMOKE OK` and a pass total. The [task](../gradle/judge.gradle.kts) writes two versions of the same report.

- `build/reports/judge/report.md` gives the result, test count, elapsed milliseconds and command to repeat each check. The smoke row counts one launch.
- `build/reports/judge/report.json` has the same checks plus the frame records, prefix and typing counters, fuzz seeds, bounds, invariants and individual regression results. A failed assertion, a missing suite or a skipped test fails the run after the report is written.

| How to check | Evidence |
| --- | --- |
| Runs locally | Both [fixture levels](#conformance-fixtures), the full [TypeScript comparison and production streams](#streaming-verification), focus and selection, both [component registries and the prop matrix](#standard-components), bounded fuzzing and the Playground smoke run. |
| Recorded model replay | [22 recorded replies](#recorded-replies) run inside `judgeCheck` with the original chunk boundaries, pulse batching and typing. |
| CI | After the local check, inspect the [native window jobs](#native-windows) and [repeat the packaged launcher check](#check-the-packaged-app-and-dependencies) for your platform. |
| Needs a paid key | The separate [live model check](#live-model-check) asks for new replies. |

[Spec compatibility](spec-compatibility.md) lists the differences from the reference. [Benchmarks](benchmarks.md#summary) has the timing results.

## Coverage and limits

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/coverage-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/coverage.svg">
  <img alt="59 of 59 Level 1 fixtures, 12 of 12 Level 2 fixtures, 82 of 82 standard components and 3,531 tests (7 skipped)" src="svg/coverage.svg" width="880">
</picture>

Level 1 checks how programs evaluate. Level 2 checks interactions such as typing in a field or clicking a button. The [render test](#standard-components) creates and updates a sample for each standard component. A separate [typing test](#streaming-verification) checks focus, caret and selection across 70 renders.

The [compatibility matrix](spec-compatibility.md) compares the written rules and TypeScript behavior for bare builtins, unresolved array entries and nested loop scope.

### Upstream test suites

These counts cover upstream test declarations at [d347e54](https://github.com/thesysdev/openui/tree/d347e54). Several cases can share one Java test. “Covered” means an existing test checks the behavior. “Not applicable” marks framework-specific or Cloud-specific cases.

| Suite | Cases | Ported | Covered | Not applicable | Parser deviations |
| --- | ---: | ---: | ---: | ---: | ---: |
| [lang-core](upstream-tests/lang-core.md) | 263 | 218 | 3 | 42 | 0 |

`./gradlew :openui-fx:test --tests 'dev.openuifx.upstream.core.*'`

| Suite | Cases | Ported | Covered | Not applicable | Deviations |
| --- | ---: | ---: | ---: | ---: | ---: |
| [React, Vue, Svelte and Angular](upstream-tests/renderers.md) | 398 | 278 | 16 | 104 | 0 |

`./gradlew :openui-fx:test --tests 'dev.openuifx.upstream.renderers.*'`

## Run the build

[CI](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml) runs on every push.

Run `./gradlew build` on a desktop or `xvfb-run -a ./gradlew build` on Linux. Core tests use Monocle. Add `-Pmonocle` (or `monocle=true` in `~/.gradle/gradle.properties`) to run the component and example tests and `:examples:run --args=--smoke` headless too, with no window on screen.

The local `./gradlew build -Pmonocle -q` run reported **3,531 tests** across `openui-fx` (1,004), `openui-fx-components` (2,292), `openui-fx-monid` (68), `examples` (147), `examples-hello` (1), `examples-desk` (4), `examples-monid` (12) and `examples-swing` (3). Of these, 3,524 passed and 7 were skipped. Three live Monid tests were skipped because `MONID_API_KEY` was unset, and the [live model test](#live-model-check) because `OPENUI_LIVE_TEST` was unset. Three serializer round trips were skipped because their conformance inputs have no root to render. [CI](../.github/workflows/ci.yml) counts each execution separately. Linux runs two geometry tests under Monocle and repeats them under Xvfb with Openbox as a non-blocking check.

[CI](../.github/workflows/ci.yml) installs tagged builds from JitPack in a clean Gradle project. A [weekly check](../.github/workflows/upstream.yml) runs the latest upstream fixtures.

### Quick check

`./gradlew quickCheck` takes 20 to 35 seconds on a warm build, depending on how busy the machine is, and always runs headless. It runs the Level 1 and Level 2 fixtures, the upstream comparison for every 8th program, the streaming, torture, policy and typing tests, the node identity and streaming form tests, the guide snippets and the rating example, then the smoke run. It prints the fixture counts, the sampled comparison and `SMOKE OK`. The full build runs all of these and the rest.

### Tests that measure time

Nearly every test in the build checks behaviour, so a busy machine slows it down without failing it. The test harnesses wait up to 60 seconds for the JavaFX thread. One check in the build reads the clock: the fuzzer counts a single flush over 2 s as a stall, and `-Pfuzz.stallMs` changes that limit. Four other checks bound wall-clock time: two shared-subtree frames under 5 s each, a 2,000-card first frame under 5 s and appends to a 5,000-item column under 250 ms at the 95th percentile. They carry the `timing` tag and run in `./gradlew timingTest`, not in `build`. CI runs them in a separate step. The tests they came from still run the same work and check its result, and a 120 s timeout catches exponential work.

## Conformance fixtures

The [conformance fixtures](../openui-fx/src/test/resources/conformance/README.md) come from `spec/fixtures/1.0` at [revision d347e54](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0). That revision holds the OpenUI Lang 1.1 spec. Level 1 covers 58 programs and one validation case with 19 inputs. Level 2 checks interactions, state, host events and tools on a JavaFX stage. See the [compatibility matrix](spec-compatibility.md) and [parser notes](../openui-fx/README.md#compatibility-with-openui-lang-130).

## Streaming verification

The [differential test](differential-report.md) compared **291,490 frames across 317 programs** covering all 82 components. Of these, 289,439 matched TypeScript exactly. The test checks both outcomes for 1,721 frames with unresolved computed-array entries (§2.3) and 330 unfinished redefinitions at EOF (§4 rule 7). [Audit any of the 2,051 differences](differential-report.md#audit-a-frame) by frame. [Separate spec checks](spec-compatibility.md#reference-runtime-and-production-controls) cover `@Count`, nested `@Each` and query defaults.

The widget test rendered 18,210 prefixes, including 17,416 from the 58 fixtures and seven demos and 794 from ten string and data-order cases. It checked node identity 90,766 times. All 75 finished views matched fresh renders with the same sections open. The [typing test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) sent 20 key events across 70 renders, 59 with selected text. Focus, caret, selection and cabin choice survived through `finish()`.

A [fuzzer](streaming-report.md#streaming-interaction-fuzzer) streams random and real programs in random chunks while it types, clicks, toggles, focuses and calls `setState` between them. A ten-minute run covers about 5,500 cases and over a million user events. It found 27 bugs, and reviewing one fix found a 28th. Each is now fixed and pinned by a regression test. Two five-minute runs on the current code, 2,927 and 2,963 cases from different seeds, had no failures, and no known seed is open.

The bounded [fuzz test](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingFuzzTest.java) runs 30 consecutive seeds. It counts attempted user events separately from flushes. After the first flush, a flush over 2,000 ms fails the trace. A case has a 120 s timeout. [Saved regressions](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingFuzzRegressionTest.java) replay separately. In the judge JSON, see `evidence.fuzz` and `evidence.regressions`. The longer runs above are historical.

The [streaming report](streaming-report.md) describes the checks. Gradle writes `upstream-diff.json`, `prefix-production.json`, `prefix-streaming.json` and `typing-during-streaming.json` to the repository’s `build/reports/` directory.

Across 82 samples, [AccessibilityTest](../openui-fx-components/src/test/java/dev/openuifx/components/AccessibilityTest.java) found names for all 40 focusable controls and descriptions for all 19 images and charts. See `openui-fx-components/build/reports/accessibility.json`.

## Live model check

[LiveModelStreamTest](../examples/src/test/java/dev/openuifx/examples/LiveModelStreamTest.java) sends prompts to a real model through the Playground's own SSE client with the standard library's system prompt. It streams each reply into an `OpenUIView` under Monocle, one frame per SSE delta, the way Live mode does. It calls a model, so it runs only when `OPENUI_LIVE_TEST=1` and `OPENAI_API_KEY` are set. CI never runs it.

```sh
OPENUI_LIVE_TEST=1 OPENAI_API_KEY=... OPENAI_BASE_URL=https://api.anthropic.com/v1 OPENAI_MODEL=claude-sonnet-5-5 \
  ./gradlew :examples:test -Pmonocle --tests '*LiveModelStreamTest'
```

The prompts ask for a form, a table, charts, pricing cards, a set of settings controls, a dashboard, an FAQ with an accordion and tabs, an itinerary and a long guide. One asks for cards with buttons that ask the assistant for more. The test presses the first button and sends its `@ToAssistant` message as the next turn, with the conversation so far. Every frame must render without an exception or a render error, and content, once shown, must stay on screen. A control must keep its instance from one frame to the next. In the form, the test types into the first field with key events while the reply streams, then selects part of the text and types over it. The text, the field and its focus must survive to the end. Every other finished view must match a one-shot render of the whole text.

### Results

On December 19, 2026, the test ran through Anthropic's OpenAI-compatible endpoint. All 11 replies from `claude-sonnet-5-5` passed: 3,218 frames, 44,977 characters and 11,737 identity checks. First token is when the first delta arrived after the request was sent. First content is the first frame that showed something. The render columns time `push`, `flush`, CSS and layout for one frame. Sonnet wrote the form's `buttons` argument last, and a `Form` waits for it, so the whole form with its six fields first renders in one frame near the end. That is the form's slowest frame.

| Reply | Deltas | Characters | Controls | Identity checks | First token | First content | First control | Render median | p95 | Max |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| form | 91 | 1,487 | 9 | 123 | 0.7 s | 0.9 s | 3.5 s | 1.5 ms | 5.5 ms | 121.7 ms |
| table | 79 | 944 | 2 | 146 | 0.6 s | 0.8 s | 0.9 s | 1.3 ms | 11.0 ms | 13.4 ms |
| chart | 134 | 1,771 | 0 | 0 | 4.5 s | 4.7 s | – | 1.0 ms | 4.3 ms | 37.7 ms |
| cards | 111 | 1,685 | 3 | 106 | 3.3 s | 3.4 s | 4.9 s | 0.9 ms | 2.3 ms | 3.7 ms |
| follow-up-1 | 205 | 2,774 | 3 | 203 | 0.6 s | 0.8 s | 3.4 s | 1.0 ms | 2.4 ms | 7.3 ms |
| follow-up-2 | 261 | 3,345 | 6 | 486 | 5.3 s | 5.5 s | 7.7 s | 1.0 ms | 2.2 ms | 6.5 ms |
| controls | 89 | 1,281 | 7 | 47 | 0.6 s | 0.8 s | 3.6 s | 0.8 ms | 1.7 ms | 22.6 ms |
| dashboard | 264 | 3,449 | 2 | 88 | 3.8 s | 4.0 s | 11.7 s | 1.2 ms | 3.6 ms | 19.0 ms |
| faq | 222 | 3,025 | 3 | 154 | 2.5 s | 2.7 s | 7.5 s | 0.6 ms | 1.4 ms | 5.1 ms |
| itinerary | 177 | 1,981 | 4 | 75 | 0.6 s | 1.0 s | 5.9 s | 0.7 ms | 1.7 ms | 3.7 ms |
| long | 1,585 | 23,235 | 32 | 10,309 | 12.0 s | 12.7 s | 25.9 s | 1.2 ms | 3.9 ms | 8.0 ms |

`claude-haiku-5-5` answered the same prompts. Its dashboard reply found the bug below. After the fix, all 11 of its replies pass when replayed.

One renderer bug was found. Haiku's dashboard defined an `AreaChart` over `weeks`, then streamed the 12-week array a few elements per delta. `CategoryAxis.setCategories` turns auto-ranging off without invalidating the axis range, so once the chart's width had settled the axis kept the ticks of an earlier frame, `["W1", ..., "W9", "W"]`. The finished chart had no labels for W10 to W12 and spaced its points for ten categories. Category charts now invalidate the axis range with each new category list. [StreamedCategoryAxisTest](../openui-fx-components/src/test/java/dev/openuifx/components/charts/StreamedCategoryAxisTest.java) replays Haiku's chunks into area, line, bar and horizontal bar charts. [StreamingTableChartTest](../openui-fx-components/src/test/java/dev/openuifx/components/charts/StreamingTableChartTest.java) had a node budget that relied on the stale axis, so it now compares the stream with a fresh render.

### Recorded replies

The test can save each reply as its text and the arrival time of each delta, with no request headers. 22 replies, 11 from each model, are in [`examples/src/test/resources/dev/openuifx/examples/live`](../examples/src/test/resources/dev/openuifx/examples/live). [RecordedModelStreamTest](../examples/src/test/java/dev/openuifx/examples/RecordedModelStreamTest.java) replays them offline in every build with the same checks. It replays each reply three ways: one frame per delta, one frame per 16 ms pulse as Live mode batches deltas, and while typing into the first field. Set `OPENUI_LIVE_RECORD` to a folder to save new replies, and `OPENUI_LIVE_ONLY` to a comma-separated list of prompt names to send only those.

## Monid replay

Run `./gradlew :examples-monid:run` without `MONID_API_KEY`. The [answer desk](../examples-monid/README.md#the-recorded-answers) labels each replay and shows the price of each call and the final bill. The four recorded answers cost $0.00045 to $0.0023 each. For new answers, Monid finds endpoints and prices, then Gemini chooses the endpoints and writes OpenUI Lang for the tables and charts. One paid key covers the model and the data.

In the Playground, open [Monid tools](monid.md) without a key to replay nine recorded endpoints, including maps, news, weather, crypto prices and Gemini. `MonidToolPanel` builds a form from each endpoint’s schema. In Live mode, Gemini can discover, inspect and run tools before writing the view. The provider checks each price against the session budget.

## Standard components

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/components-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/components.svg">
  <img alt="All 82 standard OpenUI components grouped by family" src="svg/components.svg" width="880">
</picture>

[StandardComponentsCoverageTest](../openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsCoverageTest.java) compares the registry with the expected set of names. [StandardComponentsRenderTest](../openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsRenderTest.java) creates each sample and updates it in place with the same props. The catalog includes data components such as `Series` and `Point`. The [prop matrix test](../openui-fx-components/src/test/java/dev/openuifx/components/matrix/ComponentPropMatrixTest.java) compares its cases with the catalog props and nested fields, then renders the variants in the [components guide](components.md).

[ComponentGoldenSnapshotTest](../openui-fx-components/src/test/java/dev/openuifx/components/golden/ComponentGoldenSnapshotTest.java) renders all 82 standard components, their key prop variants and seven mid-stream states in light and dark mode in the regular `test` task. It compares node types, style classes, properties, visibility and layout bounds with golden files in `openui-fx-components/src/test/resources/dev/openuifx/components/golden/`. Refresh those baselines after an intentional change with `./gradlew :openui-fx-components:test -Pmonocle --tests '*ComponentGoldenSnapshotTest' -PupdateGoldens`. Run `./gradlew componentContactSheet` to render headless PNG tiles and light and dark contact sheets into `build/reports/components/` (copies are checked in at [components-light.png](media/components-light.png) and [components-dark.png](media/components-dark.png)).

[ChatLibraryTest](../openui-fx/src/test/java/dev/openuifx/adapter/ChatLibraryTest.java) checks the 84 names in `ChatComponents.createRegistry()` against the chat catalog. It shares 80 names with the standard registry, omits `Stack` and `Modal`, and adds `FollowUpBlock`, `FollowUpItem`, `SectionBlock` and `SectionItem`. The render test checks the four additions alongside the standard samples. Together the two registries cover 86 distinct names. `ChatLibrary.prompt()` matches the upstream chat prompt. See [embedding the view](embedding.md#render-a-chat-reply).

To inspect the light and dark component previews, run `./gradlew :openui-fx-components:test --rerun-tasks` and open `openui-fx-components/build/gallery/`. Run `./gradlew :examples:playgroundScreenshots` to regenerate the two flight booking screenshots in `docs/media/`. The separate `:examples:screenshots` task renders all demos in `docs/`.

## Native windows

[JavaFX CI](../.github/workflows/ci.yml) runs on pushes and pull requests. Open a [workflow run](https://github.com/icantcodefyi/openui-javafx/actions/workflows/ci.yml) and select the build job for each OS.

- Linux uses the native JavaFX toolkit with an Xvfb display. macOS and Windows use their desktop toolkits. The component tests and the Playground and expense desk launches exercise those toolkits. Core tests and the Swing smoke run use Monocle.
- The Playground opens a stage, replays Cloud operations, checks the shift log field and button, then switches to Paste and stream. The expense desk opens a stage, streams a review, approves claims and checks that two remain pending.
- Linux also checks modal sizing, Tab navigation and gallery scrolling under Monocle. The repeat under Xvfb with Openbox is non-blocking. Check that step separately even when the job is green.

## Check the packaged app and dependencies

The local judge task uses `:examples:smoke`, the headless equivalent of `./gradlew -Pmonocle :examples:run --args=--smoke`. To check the bundled runtime too, open the [Release Playground run](https://github.com/icantcodefyi/openui-javafx/actions/workflows/release.yml) for the tag. Its [package jobs](../.github/workflows/release.yml) build with `jpackage` and run the resulting launcher with `--smoke` on macOS arm64, Windows x64 and Linux x64 (Xvfb). Each launcher must exit successfully within 90 seconds before its image is archived.

Download and extract the [Playground release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS, Windows or Linux. It replays the demos without an API key. From the extraction directory run the matching command. This opens a window and closes it after the replay. Check for exit code zero. The Playground prints `SMOKE OK` when a console is attached.

| Platform | Command |
| --- | --- |
| macOS | `"./OPENUI-FX Playground.app/Contents/MacOS/OPENUI-FX Playground" --smoke` |
| Linux | `"./OPENUI-FX Playground/bin/OPENUI-FX Playground" --smoke` |
| Windows PowerShell | `& ".\OPENUI-FX Playground\OPENUI-FX Playground.exe" --smoke` |

The independent [consumer-check](../consumer-check/) project uses the same dependency coordinates with a local test version. From the repository root, run

```sh
./gradlew publishToMavenLocal -PreleaseVersion=consumer-test
./gradlew -p consumer-check build run
```

It streams two chunks into an offscreen scene and checks the resulting label. On Linux without a display, prefix each JavaFX run with `xvfb-run -a`. CI uses Xvfb on Ubuntu and the native desktop on macOS and Windows.
