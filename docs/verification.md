# Verification

This page lists what the build checks and how to run it. The [spec compatibility](spec-compatibility.md) page lists where OpenUI/FX follows the written spec over the TypeScript reference. [Benchmarks](benchmarks.md#summary) has the timing results.

## Coverage and limits

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/coverage-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/coverage.svg">
  <img alt="59 of 59 Level 1 fixtures, 12 of 12 Level 2 fixtures, 82 of 82 standard components and 3,365 tests passed" src="svg/coverage.svg" width="880">
</picture>

Level 1 checks how programs evaluate. Level 2 checks interactions such as typing in a field or clicking a button. The build also renders and updates every standard component. A separate [typing test](#streaming-verification) checks focus, caret and selection across 70 renders.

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

**3,365 tests passed locally** across `openui-fx` (1,002), `openui-fx-components` (2,199), `openui-fx-monid` (67), `examples` (77), `examples-hello` (1), `examples-desk` (4), `examples-monid` (12) and `examples-swing` (3). Three live Monid tests were skipped because `MONID_API_KEY` was unset. Three serializer round trips were skipped because their conformance inputs have no root to render. [CI](../.github/workflows/ci.yml) counts each execution separately. Linux runs two geometry tests under Monocle and repeats them under Xvfb with Openbox as a non-blocking check.

[CI](../.github/workflows/ci.yml) installs tagged builds from JitPack in a clean Gradle project. A [weekly check](../.github/workflows/upstream.yml) runs the latest upstream fixtures.

### Quick check

`./gradlew quickCheck` takes 20 to 35 seconds on a warm build, depending on how busy the machine is, and always runs headless. It runs the Level 1 and Level 2 fixtures, the upstream comparison for every 8th program, the streaming, torture, policy and typing tests, the node identity and streaming form tests, the guide snippets and the rating example, then the smoke run. It prints the fixture counts, the sampled comparison and `SMOKE OK`. The full build runs all of these and the rest.

### Tests that measure time

Nearly every test in the build checks behaviour, so a busy machine slows it down without failing it. The test harnesses wait up to 60 seconds for the JavaFX thread. One check in the build reads the clock: the fuzzer counts a single flush over 2 s as a stall, and `-Pfuzz.stallMs` changes that limit. Four other checks bound wall-clock time: two shared-subtree frames under 5 s each, a 2,000-card first frame under 5 s and appends to a 5,000-item column under 250 ms at the 95th percentile. They carry the `timing` tag and run in `./gradlew timingTest`, not in `build`. CI runs them in a separate step. The tests they came from still run the same work and check its result, and a 120 s timeout catches exponential work.

## Conformance fixtures

The [conformance fixtures](../openui-fx/src/test/resources/conformance/README.md) come from `spec/fixtures/1.0` at [revision d347e54](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0). That revision holds the OpenUI Lang 1.1 spec. Level 1 covers 58 programs and one validation case with 19 inputs. Level 2 checks interactions, state, host events and tools on a JavaFX stage. See the [compatibility matrix](spec-compatibility.md) and [parser notes](../openui-fx/README.md#compatibility-with-openui-lang-130).

## Streaming verification

The [differential test](differential-report.md) compared **291,490 frames across 317 programs** covering all 82 components. Of these, 289,439 matched TypeScript exactly. The test checks both outcomes for 1,721 frames with unresolved computed-array entries (§2.3) and 330 unfinished redefinitions at EOF (§4 rule 7).

The widget test uses a subset of those frames, the 17,416 prefixes from the 58 fixtures and seven demos, plus 794 from ten string and data-order cases. It checked node identity 90,766 times. All 75 finished views matched fresh renders with the same sections open. The [typing test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) sent 20 key events across 70 renders, 59 with selected text. Focus, caret, selection and cabin choice survived through `finish()`.

A [fuzzer](streaming-report.md#streaming-interaction-fuzzer) streams random and real programs in random chunks while it types, clicks, toggles, focuses and calls `setState` between them. A ten-minute run covers about 5,500 cases and over a million user events. It found 27 bugs, and reviewing one fix found a 28th. Each is now fixed and pinned by a regression test. Two five-minute runs on the current code, 2,927 and 2,963 cases from different seeds, had no failures, and no known seed is open.

The [streaming report](streaming-report.md) describes the checks. Gradle writes `upstream-diff.json`, `prefix-production.json`, `prefix-streaming.json` and `typing-during-streaming.json` to the repository’s `build/reports/` directory.

Across 82 samples, [AccessibilityTest](../openui-fx-components/src/test/java/dev/openuifx/components/AccessibilityTest.java) found names for all 40 focusable controls and descriptions for all 19 images and charts. See `openui-fx-components/build/reports/accessibility.json`.

## Standard components

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/components-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/components.svg">
  <img alt="All 82 standard OpenUI components grouped by family" src="svg/components.svg" width="880">
</picture>

[StandardComponentsCoverageTest](../openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsCoverageTest.java) compares the registry with the expected set of names. [StandardComponentsRenderTest](../openui-fx-components/src/test/java/dev/openuifx/components/StandardComponentsRenderTest.java) creates each sample and updates it in place with the same props. The catalog includes data components such as `Series` and `Point`. The [components page](components.md) lists every prop and the test that checks it.

`ChatComponents.createRegistry()` registers 84 components. It shares 80 names with the standard registry, omits `Stack` and `Modal`, and adds `FollowUpBlock`, `FollowUpItem`, `SectionBlock` and `SectionItem`. Together the two registries cover 86 distinct names. `ChatLibrary.prompt()` matches the upstream chat prompt. See [embedding the view](embedding.md#render-a-chat-reply).

To inspect the light and dark component previews, run `./gradlew :openui-fx-components:test --rerun-tasks` and open `openui-fx-components/build/gallery/`. Run `./gradlew :examples:playgroundScreenshots` to regenerate the two flight booking screenshots in `docs/media/`. The separate `:examples:screenshots` task renders all demos in `docs/`.

## Check the packaged app and dependencies

Run `./gradlew :examples:run --args=--smoke` to replay Cloud operations offline, check the shift log controls and exit. A successful run prints `SMOKE OK`. Release builds repeat this check with the packaged launcher before archiving.

The independent [consumer-check](../consumer-check/) project uses the same dependency coordinates with a local test version. From the repository root, run

```sh
./gradlew publishToMavenLocal -PreleaseVersion=consumer-test
./gradlew -p consumer-check build run
```

It streams two chunks into an offscreen scene and checks the resulting label. On Linux without a display, prefix each JavaFX run with `xvfb-run -a`. CI uses Xvfb on Ubuntu and the native desktop on macOS and Windows.
