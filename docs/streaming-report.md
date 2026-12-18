# Streaming verification and benchmarks

The benchmark table comes from [revision 32fea46](https://github.com/icantcodefyi/openui-javafx/commit/32fea46), when the Playground bundled six demos. The coverage section below describes the current seven-demo suite.

This report records the streaming torture test coverage, defects fixed in `openui-fx`, and measured streaming latency, allocation, node reuse, and time until the first root is ready to draw on `openui-javafx`.

## Environment

- Machine: macOS 27.3 (`aarch64`), 12 cores
- JVM: OpenJDK 17.0.19 (64-Bit Server VM)
- JavaFX: 21.0.6+3 (Monocle headless software pipeline)
- Allocation metric: `com.sun.management.ThreadMXBean.getThreadAllocatedBytes` on the FX application thread
- Component registry: full 82-component `StandardComponents.createRegistry()` wrapped with create/update counters

## Benchmark results

Measured with `./gradlew :benchmarks:run --console=plain`. Each flush times `view.push(delta); view.flush();` (and the final `view.finish(); view.flush();`) on the FX thread, covering incremental parsing, evaluation, and JavaFX node reconciliation. The first flush that mounts a root node also runs `applyCss()` and `layout()` on the scene root. “Ready to draw” sums flush times through that layout pass. The benchmark does not observe pixels reaching the display. Each row is the median of 5 timed runs for the bundled demos (after 2 warmups) and 3 timed runs for `synthetic-large` (after 1 warmup), following a global JIT warmup pass.

`synthetic-large` is a 12,258-character, 200-statement program containing a `CardHeader`, a 2-series `LineChart`, a 100-row 4-column `Table`, 62 `Card` blocks (`InlineHeader` + `TextContent`), and a bound `Form`.

Node reuse is `updates / (creates + updates)`.

| Program | Chars | Chunk | Flushes | p50 (ms) | p95 (ms) | Max (ms) | Total (ms) | Alloc/flush (KB) | Total alloc (MB) | Node reuse | Creates / Updates | Ready to draw (ms @ chunk) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `01-ops-dashboard` | 1663 | 4 | 417 | 0.239 | 0.383 | 2.810 | 96.52 | 498.6 | 203.02 | 99.1% | 20 / 2237 | 0.634 (@ 5) |
| `01-ops-dashboard` | 1663 | 16 | 105 | 0.219 | 0.378 | 0.555 | 23.20 | 511.1 | 52.40 | 97.4% | 15 / 565 | 0.287 (@ 2) |
| `01-ops-dashboard` | 1663 | 64 | 27 | 0.236 | 0.493 | 0.586 | 7.00 | 566.3 | 14.93 | 90.7% | 15 / 147 | 0.236 (@ 1) |
| `02-flight-booking` | 1554 | 4 | 390 | 0.128 | 0.165 | 0.612 | 42.89 | 279.0 | 106.27 | 99.0% | 24 / 2467 | 0.245 (@ 4) |
| `02-flight-booking` | 1554 | 16 | 99 | 0.125 | 0.199 | 0.449 | 11.19 | 291.3 | 28.16 | 96.6% | 22 / 634 | 0.201 (@ 1) |
| `02-flight-booking` | 1554 | 64 | 26 | 0.133 | 0.365 | 0.470 | 4.06 | 329.2 | 8.36 | 90.4% | 18 / 170 | 0.365 (@ 1) |
| `03-trip-itinerary` | 1646 | 4 | 413 | 0.079 | 0.274 | 3.584 | 53.40 | 308.7 | 124.49 | 99.3% | 21 / 2879 | 0.213 (@ 4) |
| `03-trip-itinerary` | 1646 | 16 | 104 | 0.076 | 0.243 | 0.379 | 12.58 | 319.4 | 32.44 | 97.6% | 18 / 724 | 0.184 (@ 1) |
| `03-trip-itinerary` | 1646 | 64 | 27 | 0.112 | 0.378 | 0.385 | 4.31 | 365.4 | 9.64 | 91.3% | 18 / 190 | 0.340 (@ 1) |
| `04-analytics-report` | 1394 | 4 | 350 | 0.193 | 0.342 | 0.682 | 60.80 | 427.9 | 146.27 | 99.2% | 19 / 2380 | 0.236 (@ 4) |
| `04-analytics-report` | 1394 | 16 | 89 | 0.190 | 0.319 | 0.463 | 15.59 | 447.6 | 38.90 | 97.3% | 17 / 612 | 0.154 (@ 1) |
| `04-analytics-report` | 1394 | 64 | 23 | 0.286 | 0.487 | 0.598 | 6.00 | 515.0 | 11.57 | 90.8% | 16 / 157 | 0.146 (@ 1) |
| `05-settings-panel` | 1617 | 4 | 406 | 0.150 | 0.233 | 0.545 | 55.83 | 387.5 | 153.63 | 99.4% | 19 / 3182 | 0.225 (@ 4) |
| `05-settings-panel` | 1617 | 16 | 103 | 0.147 | 0.241 | 0.400 | 14.37 | 399.6 | 40.20 | 97.9% | 17 / 812 | 0.157 (@ 1) |
| `05-settings-panel` | 1617 | 64 | 27 | 0.156 | 0.331 | 0.395 | 4.60 | 452.6 | 11.93 | 92.7% | 17 / 215 | 0.100 (@ 1) |
| `06-product-catalog` | 1500 | 4 | 376 | 0.152 | 0.197 | 0.472 | 46.09 | 354.9 | 130.33 | 99.1% | 26 / 2713 | 0.206 (@ 5) |
| `06-product-catalog` | 1500 | 16 | 95 | 0.153 | 0.217 | 0.397 | 12.42 | 367.7 | 34.11 | 96.9% | 22 / 685 | 0.110 (@ 2) |
| `06-product-catalog` | 1500 | 64 | 25 | 0.176 | 0.274 | 0.345 | 3.83 | 415.9 | 10.15 | 91.1% | 18 / 184 | 0.080 (@ 1) |
| `synthetic-large` | 12258 | 4 | 3066 | 0.574 | 0.737 | 3.451 | 1709.69 | 1595.7 | 4777.63 | 99.9% | 233 / 215541 | 0.189 (@ 4) |
| `synthetic-large` | 12258 | 16 | 768 | 0.580 | 1.455 | 4.201 | 475.14 | 1661.9 | 1246.43 | 99.6% | 207 / 54099 | 0.166 (@ 1) |
| `synthetic-large` | 12258 | 64 | 193 | 0.661 | 2.135 | 6.467 | 170.03 | 1925.5 | 362.91 | 98.6% | 198 / 13645 | 0.185 (@ 1) |

Observations:

- With 16-character chunks across the six demos bundled at `32fea46`, p50 flush latency is 0.076-0.219 ms and p95 is 0.199-0.378 ms (under 2.3% of a 16.67 ms 60 Hz frame budget).
- On `synthetic-large` (200 statements, 100-row table), p50 stays at 0.574-0.661 ms and p95 at 0.737-2.135 ms across chunk sizes; max flush latency stays at or below 6.467 ms.
- Reconciler reuse is 96.6-97.9% at 16-char chunks on the demos and 98.6-99.9% across all chunk sizes on `synthetic-large`.
- The first root is ready to draw after 0.080-0.634 ms (chunks 1-5 depending on chunk size and root statement length).
- Note that in live execution, `OpenUIView` coalesces all `push()` calls arriving between JavaFX pulses into a single flush per 60 Hz frame, reducing total flushes and total allocation relative to this uncoalesced per-chunk stress test.

## Streaming comparisons

The [differential replay](differential-report.md) checks 290,871 frames from 311 programs across all 82 standard components. Of these, 288,820 matched TypeScript exactly. The test checks both outcomes for 1,721 frames with unresolved computed-array entries (§2.3) and 330 unfinished redefinitions at EOF (§4 rule 7).

The [compatibility matrix](spec-compatibility.md) breaks down the differences between streaming controls and fresh renders. The widget test checks which tab or accordion section should be open before comparing the two views.

The widget test uses the production registry with each program’s own schema. The fixture library has different prop names for some controls and a fixture-only `Metric` that renders as a placeholder. The [generic renderer test](../openui-fx/src/test/java/dev/openuifx/adapter/PrefixStreamingEquivalenceTest.java) checks the underlying props too. Each frame is compared with a one-shot render of the prefix the view showed, which leaves out a tail it holds back (see [held tails](spec-compatibility.md#tails-held-back-while-streaming-4)); 4,868 frames showed a shorter prefix than the text received. It matched **17,277 of 17,286** one-shot trees, with nine pending redefinitions (rule 7). Both tests turn on the notice for unknown components, which the view drops by default. The notice takes the call's place while streaming, so the 30 notices that used to wait for the end signal match. All 65 final trees matched a one-shot render of the whole program.

No frame shows a placeholder. A child whose statement has not arrived is left out with no hole or skeleton (§4 rule 5), and empty tables, charts and images show no text the model did not write. [StreamingFidelityTest](../openui-fx-components/src/test/java/dev/openuifx/components/StreamingFidelityTest.java) streams the seven demos and 58 conformance programs in random chunks, with one seed of 1-4 characters and three of 1-48. After `finish()`, the visible and accessible text of every streamed view equals a batch render of the same text. Holding space for pending children is an opt-in (`setHoldPendingSlots(true)`); in the [paced replay](benchmarks.md#first-keyboard-interaction-and-vertical-displacement) it changed no demo's vertical movement, so the defaults measured 46, 202, 0, 9, 48, 69 and 5 px for demos 01-07.

## Per-character pushes on a long document

`./gradlew -q :benchmarks:tokenToFrame --args="--per-char 400"` streams a 400-card document (45,979 characters, `root = Stack([c0, …, c399])` followed by one `Card` statement per card) one character per `push()` and `flush()`, without layout, and sums the time per quarter of the text. Three runs after a warmup, Apple M4 Pro:

| Version | Q1 ms | Q2 ms | Q3 ms | Q4 ms | Q4 / Q1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Before | 1,913-1,973 | 6,302-6,757 | 10,978-13,965 | 15,909-19,039 | 8.1-10.0 |
| After | 1,124-1,148 | 3,491-3,506 | 5,882-5,923 | 8,242-8,324 | 7.2-7.4 |

Two costs grew with the document on every push. Each `TextContent` asked whether a string it built was truncated, which made the reconciler update every card on every push; a string from the component's own props now needs no visit, since the skip check already compares their verdicts. And the root column walked every card's subtree to find the first and last focusable child, because a card that was never laid out always reports that it needs layout. The reconciler now stamps each node it creates or updates (`FxComponent.RENDERED`), and the column reuses what it found for a card whose stamp is unchanged. The remaining growth is parsing: lang-core rebuilds the whole program on every push, and the adapter's corrections re-read the whole text while an array still names statements that have not arrived (about 60% of the profiled samples).

## Precise updates

[PreciseUpdateTest](../openui-fx-components/src/test/java/dev/openuifx/components/forms/PreciseUpdateTest.java) renders a `Form` of 20 `FormControl(…, Input(…))` fields and counts, for one change, the component updates the reconciler runs and every change to a node property: text, prompt, editable, disabled, visible, managed, style, style classes, accessible text and help, graphic and skin. A control's skin nodes are not counted.

| Change | Component updates | Property changes | Before |
| --- | --- | --- | --- |
| The user types one character in field 7 | 4: `Stack`, `Form`, `FormControl`, `Input` | 1: the field's text | 4 updates |
| A chunk extends field 20's placeholder | 4: the same path to field 20 | 1: its prompt text | 42 updates, 41 changes |
| A chunk extends a statement after the form | 3: `Stack`, `Form`, `TextContent`; all 40 field components skipped | 1: the text's accessible name | 43 updates, 41 changes |

Before, every input whose call had closed still ran on every streaming frame, because asking whether a field name was still streaming (`isProvisional`) or whether an edit waited (`resolveEdit`) opted the node out of skipping. The node now runs again only when the answer changes, or when an edit is made. Each run also set an input's accessible name to its placeholder for its `FormControl` to set back to the label; the input now keeps the name its `FormControl` gives it.

## Torture suite coverage

`openui-fx/src/test/java/dev/openuifx/adapter/StreamingTortureTest.java` runs 32 headless Monocle tests exercising `OpenUIView` directly against `StandardLibrary.load()`:

1. **Exhaustive byte-boundary splits (7 dynamic tests)**: reads all 7 bundled `examples/src/main/resources/dev/openuifx/examples/demos/*.openui` files (11,231 bytes total), splits each at every UTF-8 byte boundary (`0..length`, 11,238 splits total) using a streaming `UTF-8 CharsetDecoder`, flushes both chunks and `finish()`, and asserts exact equivalence of the final JavaFX scene tree, diagnostics, state, and source text against batch `setText()`.
2. **Seeded random chunking (7 dynamic tests)**: streams each demo across 5 seeded random chunk schedules (`maxChunk` = 1, 3, 7, 16, 64), verifying zero exceptions on every intermediate frame, final tree equivalence, and reconciler node reuse.
3. **Markdown fences and surrounding prose**: tests ```` ```openui ````, plain ```` ``` ````, multiple fenced blocks with commentary between them, unclosed final fences, prose-only output, and mixed unfenced prose across every 2-chunk char split and random small chunks.
4. **CRLF line endings**: converts all 7 demos to `\r\n`, explicitly splits between every `\r` and `\n` as well as at random small chunks, and verifies exact equivalence with LF batch output.
5. **Unicode and emoji**: streams CJK, diacritics, math symbols, 4-byte emoji, ZWJ sequences, flags, and `\uXXXX` escapes at 1 UTF-16 `char` per push (splitting surrogate pairs across `push()` calls), every 2-chunk char split, and every UTF-8 byte boundary.
6. **Abrupt truncation before `finish()`**: 12 truncated programs ending mid-string, mid-escape, mid-`\u` escape, mid-identifier, mid-argument list, mid-array, mid-object, mid-expression, empty input, and inside an unclosed fence.
7. **Unknown component names**: unknown components at root and nested beside valid siblings, verifying `.openui-placeholder` notices, `UnknownComponent` diagnostics, intact siblings, and cleanup on `reset()`.
8. **Duplicated statements and Rule 7 redefinitions**: multiple redefinitions of the same statement including an unclosed trailing redefinition (verifying pending semantics mid-stream, last-wins at `finish()`, and node reuse when type is unchanged) plus same-id type replacement.
9. **Very long strings**: ~96 KB escaped/unicode string streamed in 4 KB chunks, verifying prefix growth and `Label` node identity reuse across all chunks.
10. **Scale tests**: a 5,000-row 4-column `Table` and a 200-statement program streamed in chunks, asserting final equivalence with batch render and node reuse.
11. **Mid-stream interaction**: typing into both bound (`$state`) and unbound `Form` `Input` fields while earlier siblings, state default redefinitions, later chunks, and `finish()` arrive (asserting node identity, focus owner, text, selection anchor, and caret position are preserved); clicking a `Tab` mid-stream and asserting it remains selected across later chunks and `finish()`.
12. **Mid-stream `reset()`**: flushing mid-stream then calling `reset()`, queueing `push()` followed immediately by `reset()` before flush, and resetting after unknown-component placeholders, then streaming a new program cleanly.
13. **Background-thread concurrency**: concurrent chunked `push()` + `finish()` from a background producer thread while the FX thread flushes concurrently, plus concurrent mid-stream `reset()` and restart from a background thread.
14. **Fault isolation and lifecycle regression tests**: renderer `RuntimeException` isolation (`RenderError` placeholder without breaking siblings), empty `push("")` session start, and `streamingProperty()` observer consistency.

## Bugs found and fixed

All fixes are in `openui-fx/src/main/java/dev/openuifx/OpenUIView.java` with regression tests in `StreamingTortureTest.java`:

1. **Empty `push("")` deltas were silently dropped**: `collectDeltas()` returned early when `deltas.isEmpty()`. When an LLM stream emitted an empty initial delta (standard in OpenAI SSE streams as `{"delta":{"role":"assistant","content":""}}`) after a previous completed message, `OpenUIView` did not enter streaming mode, left the previous message mounted, and treated a subsequent `finish()` as a no-op instead of matching `setText("")`. Fixed by tracking a dedicated `hasDelta` flag so empty pushes still initiate a streaming session.
2. **`streamingProperty()` fired before rendering and diagnostics**: `flush()` called `streaming.set(session.streaming())` before `session.render()`, scene updates, and `diagnostics.setAll(problems)`. Observers listening to `streamingProperty()` saw an unmounted/stale tree on stream start and pre-finish nodes with empty `getErrors()` on stream completion. Fixed by updating `streaming` at the end of `flush()`, after the scene graph, placeholders, and diagnostics reflect the frame.
3. **Queued work was not discarded on `reset()` and null component guard**: `reset()` previously flushed buffered deltas into `session.push(...)` before running `session::reset`, wasting a parse on discarded input when resetting mid-burst. `reset()` now clears queued `deltas` and `commands` under `lock` before queueing `session::reset`. Also guarded `problem.getComponent() != null` when constructing `UnknownComponent` placeholder labels.

## Streaming interaction fuzzer

`StreamingFuzzTest` checks what the torture suite cannot list by hand: a user working in the view while the response is still arriving. Each case generates an OpenUI program from the standard or chat library, or takes one from a corpus (the seven demos, the conformance fixtures and the upstream-diff prefixes). It streams the program in random chunks and mixes in random events between the chunks:

- user events: typing, selecting text, moving focus, clicking buttons, tabs and accordion items, toggling, choosing options, moving sliders and picking dates;
- host events: `setState`, `applyPatch`, theme changes, `setText` replacements and `finish()`.

A case runs as one task on the FX thread with the animation timer paused, so only explicit flushes render. The same seed therefore replays exactly.

After every flush the runner checks these invariants:

1. No exception, render error or stalled flush.
2. A user's edit is not lost. A value the user set stays in `getState()`, and the control that received the typing still shows it. The exceptions are a later write by the host or by the user through another control, and a program change that removes the field.
3. Focus and the text selection survive updates while the control still renders.
4. After `finish()`, the tree equals a fresh render of the final program with the same state. So `finish()` converges to what `setText()` of the whole program shows.
5. No action or URL fires from content that is truncated or unsafe.
6. The state listener fires only for user edits, never for defaults or hydration, and every user edit that changes `getState()` notifies it.
7. An input whose type could still become `password` never shows its text unmasked. A type that has started and may still become `password` (`""`, `"p"`, `"pa"`) masks the field. Before the type argument appears, the field takes typing at once and masks it from the first keystroke, as it masks a restored value. When the type turns out to be something else, or the call closes without one, the same field shows the text and keeps focus. A `password` type swaps in a password field that keeps the text.

When a case fails, the shrinker removes steps and characters while the same kind of failure still happens. It then prints the smallest trace as a JUnit test that replays it. After a fix, that test goes into `StreamingFuzzRegressionTest`, and it must fail when the fix is reverted.

### How to run

`./gradlew build` runs 30 cases from the fixed seed `0x0F0E2026` in about six seconds. Longer runs take Gradle properties:

```sh
# A 25-minute run from seed 3000000
./gradlew :openui-fx:test --tests '*StreamingFuzzTest' -Pfuzz.minutes=25 -Pfuzz.seed=3000000 --rerun

# A fixed number of cases, and replaying chosen seeds
./gradlew :openui-fx:test --tests '*StreamingFuzzTest' -Pfuzz.iterations=600 --rerun
./gradlew :openui-fx:test --tests '*StreamingFuzzTest' -Pfuzz.only=2001216,2003708 --rerun
```

Case `n` of a run uses seed `fuzz.seed + n`. `-Pfuzz.shrinkBudget` limits the replays spent shrinking one failure (600 by default), and `-Pfuzz.stallMs` sets the time after which a flush counts as stalled. `-Pfuzz.trace=true` prints every step with the state after it. A long run shrinks three failures of each kind and lists the other failing seeds. The totals go to `build/reports/fuzz.json`, and each shrunk repro is appended to `build/reports/fuzz-repros.txt`. A run with `fuzz.minutes` or `fuzz.iterations` gets a 2 GB test heap from the build.

### Cases run

The first long run started from seed 2000000 and ran the code before the fixes below. In 25 minutes it ran 6,811 cases: 8,350,292 steps, 3,426,740 flushes and 1,454,987 user events. 4,768 programs were generated, 1,623 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. 47 cases failed, from 38 distinct seeds. An earlier run of this kind ran out of memory after about 13 minutes. The cause was entrance animations that never finished while the timer was paused, each keeping its view alive. The runner now stops every running animation when a case ends, and heap use stays flat.

A second long run started from seed 3000000 and ran the code before fixes 12 and 13. It ran out of memory after 22 minutes, so it wrote no totals, but it had already printed 40 failing seeds. Most were listener failures that came from a check that was too strict, and seed 3000870 found bug 13. With the final code and checks, 35 of those 40 seeds pass. That run had Gradle's default test heap. Long runs now get 2 GB, and both 10-minute runs below finished with it. No run past 20 minutes has been tried since.

A run from seed 4000000 ran the code after fix 13 for 10 minutes. It ran 4,365 cases: 5,274,559 steps, 2,183,297 flushes and 930,141 user events. 3,053 programs were generated, 1,040 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. Three cases failed. Seed 4000271 was a fault in the test fixture library: its input did not move a draft to a binding that streamed in after the typing, as the standard fields do. The fixture is fixed. The other two seeds, 4004350 and 4004051, now pass: see below.

The next work replayed the eight seeds that were still open and resolved all of them: three were renderer bugs (14 to 16), and the rest came from checks that were wrong, described below. A 10-minute run from seed 5000000 then ran 4,668 cases: 5,758,475 steps, 2,364,163 flushes and 1,016,695 user events. 3,269 programs were generated, 1,105 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. Six cases failed, and every one shrank to 10 steps or fewer. Seed 5004134 found bug 17. Seeds 5000029 and 5003865 were table edits whose column or row the program dropped, which the checks now accept as they accept a dropped field. Seeds 5000090, 5000237 and 5004430 came from a check rule added in this same round: it let a tab switch reveal a host value without a user edit, but it also matched a click that closed a modal. The rule now covers tab and accordion steps only.

A run from seed 6000000 then ran that code for 10 minutes. It ran 5,467 cases: 6,599,149 steps, 2,735,413 flushes and 1,157,155 user events. 3,830 programs were generated, 1,292 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. Four cases failed. Seed 6004376 was a check that judged a click by its label alone: a complete `@Each` button showed the label of a truncated `Button` literal in a statement that nothing rendered. The check now also requires the button to come from the statement that holds the open call. Seed 6001612 was the fixture library again: its input kept typed text after a newer host value replaced it in the state, and it now skips only the echo of its own edit, as the standard fields do. The other two seeds are listed below as open. All 18 seeds from the runs from 5000000 and 6000000 and from the earlier open list were replayed on that code, and 16 pass. The other two, 6001256 and 6004810, were renderer bugs 18 and 19 below, and both pass now.

A run from seed 7000000 then ran the code with fixes 18 and 19 for 10 minutes. It ran 5,598 cases: 6,561,155 steps, 2,699,429 flushes and 1,157,469 user events. 3,917 programs were generated, 1,333 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. Eleven cases failed, with five distinct failures. The runner prints only the first seed of each, so six of the eleven had no seed listed. Seed 7004153 found bug 20 and seed 7001603 found bug 21. The other three were checks that were wrong, described below. Seed 7000978 shrank to 588 steps with the default budget and to 12 with `-Pfuzz.shrinkBudget=6000`. A second run over the same seeds, after fixes 20 and 21 and the three check corrections, ran 5,401 cases and three failed. Seed 7000864 found bug 22. Two cases failed the final-tree check, and the first, seed 7001956, found bug 23. A third run from seed 7000000 then ran the final code for 10 minutes. It ran 5,736 cases: 6,752,664 steps, 2,785,172 flushes and 1,194,414 user events. 4,011 programs were generated, 1,369 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. No case failed. Its seeds include all 5,598 of the first run, so its eleven failing cases pass now.

Two 5-minute runs then started from seeds 8000000 and 9000000. On the code before the fixes below, the run from 8000000 ran 2,549 cases and one failed. Seed 8001755 found bug 24. With that fix, a second run from 8000000 ran 2,010 cases, and three failed the draft check, from a check that was wrong and is described below: seeds 8001407, 8001755 and 8002009. That run spent time shrinking, so it ran 405 seconds. With the check corrected, a third run from 8000000 ran 2,516 cases: 3,087,548 steps, 1,273,173 flushes and 545,495 user events. No case failed. The run from 9000000 on that code ran 2,677 cases, and three failed, each shrinking to 8 steps or fewer. Seed 9000128 found bug 25. Seeds 9000672 and 9000724 were a check that was wrong, described below. On the final code, the run from 9000000 ran 2,680 cases: 3,247,474 steps, 1,345,630 flushes and 571,456 user events. 1,871 programs were generated, 643 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. A last run from 8000000 ran the same 2,516 cases as the third. Neither run had a failure, and all six failing seeds of these runs pass.

A 5-minute run from seed 10000000 then ran the code with held tails, in-place unknown notices and the narrower skip rules. It ran 2,920 cases: 3,653,755 steps, 1,507,383 flushes and 650,411 user events. Two cases failed, and both fail the same way on `1557c5f`, before those changes. Seed 10000229 was a check that was wrong: EditableTable's Save Changes button sends `Save Changes`, which ends with the open literal `"s` at the end of the text, and the check took the message for that literal cut short. The check now skips messages the renderer writes itself. With that correction a second run from 10000000 ran 2,915 cases: 3,648,843 steps, 1,505,220 flushes and 649,516 user events, and one failed. Seed 10002779 found bug 26.

Two 5-minute runs then started from seeds 11000000 and 12000000. With fix 26, the run from 11000000 ran 3,279 cases and one failed. Seed 11002411 shrank to 593 steps with the default budget and to 89 with `-Pfuzz.shrinkBudget=6000`, and found bug 28. With that fix, the run from 12000000 ran 3,214 cases and three failed, each shrinking to 14 steps or fewer. All three were checks that were wrong, described below. On the final code the run from 11000000 ran 3,433 cases: 3,929,120 steps, 1,635,166 flushes and 668,067 user events. 2,399 programs were generated, 820 were upstream-diff prefixes, and the rest came from the demos and conformance fixtures. The run from 12000000 ran 3,198 cases: 3,740,464 steps, 1,532,627 flushes and 666,474 user events, with 2,240 generated programs and 757 upstream-diff prefixes. Neither run had a failure, and all five failing seeds of these runs and of the run from 10000000 pass.

### Bugs found and fixed

Each fix has a test in `StreamingFuzzRegressionTest`, except fix 27, whose test is in `StreamingDialogImageAndWidthTest` because the fuzzer's checks cannot see it. Every one of these tests fails with its fix reverted.

1. Typing a non-date into a DatePicker editor threw `DateTimeParseException` when focus moved on.
2. A DatePicker kept a stale date after `finish()` when the host value was not a date. A range picker did the same, because it handled only a map, a list or null.
3. A streamed date replaced the text being typed into the DatePicker editor. The new value now waits until the editor commits.
4. A table cell or an `Input` reset the selection when the host value differed from the shown text only by line breaks, which a single-line control drops.
5. After the host replaced a whole toggle group, the next toggle brought back a sibling's earlier value.
6. A toggle group that was remounted while streaming forgot which items the user had toggled.
7. A host `setState` issued before a user edit was applied at the next flush and replaced the newer edit. This affected `$variables`, form fields, fields outside a form, and groups that share one `$variable`.
8. A draft typed while its binding was still streaming replaced a later choice that the user made in another control bound to the same `$variable`.
9. A binding name that was still streaming announced an empty state to the listener.
10. A component assigned to a `$variable` leaked `UINode` objects through `getState()`.
11. A field whose value was a complete literal counted as provisional while an unrelated literal with the same text streamed at the end of the response.
12. A response that ended between a button's label and its action, as in `Button("Delete", `, sent the label to the assistant when clicked. The button now counts as missing its action.
13. An input threw a `NullPointerException` from JavaFX CSS when it unmasked, after its type streamed past a possible `password`, if styles had already been applied. The skin is now swapped in one step instead of being set to null in between.
14. A range DatePicker that a redefinition made `"single"` dropped focus while the user typed into its end date. The end picker left the scene with focus. Focus now moves to the start picker (seed 3001471).
15. A second `OptionCards` or `Chips` on the same field, whose type had not streamed in yet, narrowed the user's multiple choice to one value. Only a control whose own type turns from `"multiple"` to `"single"` narrows the value now (seed 3006798).
16. A complete field name counted as provisional again when a later call of the same component streamed an open literal with the same text, as in a second `CheckBoxGroup("phone2`. The user's toggle left `getState()`. A name seen complete now stays complete for its control while the stream only grows (seed 2004131).
17. A range DatePicker that became single kept only its start date, so an end date the user picked alone was lost. It now keeps the end date when there is no start date (seed 5004134).
18. Text typed into an input without a binding disappeared from `getState()` when its `$binding` then streamed in and its accordion section closed before the binding name completed. The draft waited, hidden, for a control to move it, and nothing moved it until `finish()`. A hidden field now hands its draft to the binding once the name completes, as a shown one does (seed 6004810).
19. The state listener fired with no user edit. A draft that reached its binding counted as an edit even when the binding already held the same value, so a host `setState` of another key in the same flush notified the listener. A draft that reaches its key now counts only if it changes what `getState()` shows for that key (seed 6001256).
20. A response that ended inside a string in a mutation's arguments, as in `m = Mutation("save", {value: "Rocket `, let a complete button run that mutation with the cut-off text. The action is now skipped with a diagnostic, as other actions built from truncated text are (seed 7004153).
21. A container that a redefinition gave another type, such as a `Card` redefined as a `Stack`, showed none of the children it reused. The old column still held them, and the new column dropped every child another column held. The new column now takes them over (seed 7001603). This affected any redefinition between `Card`, `Stack` and the other components drawn with the same column, streamed or not.
22. Two text fields that took the same `$binding` while it streamed each held a draft. Both reached the binding in one render, and the field drawn last won, even when its draft was the older one. The newer draft now wins in either order (seed 7000864).
23. An `EditableTable` number cell drawn from the state printed `1.036016125E8` where the user had typed `103601612.5`, so the finished view differed from a fresh render. Cells now print numbers as JavaScript does (seed 7001956).
24. An `EditableTable` number cell that the host set to `" "` kept the typed `" 12.5"` after the user left it, while the state and a fresh render held 12.5. Typing `12.5` after a `0` left `"012.5"` the same way. react-ui saves `parseFloat` of the edit when the cell loses focus and then shows the number. A number cell now shows its parsed number once it loses focus (seed 8001755).
25. A response that ended inside a name in a button's action slot, as in `Button("s0", Act`, gave the button an unresolved action, so a click after `finish()` sent its label. The probe from fix 12 added its marker action after the name, in the next argument. It now puts the marker in place of the cut name, so the button counts as missing its action (seed 9000128).
26. Text typed into a DatePicker in a `Modal` while its `$d2` default streamed was replaced by that date at `finish()`. A modal's stage cannot change modality once shown, so at the end of the stream the modal moves its scene to a new, window-modal stage. While the scene has no window its focused control loses focus, and the picker applied the date that was waiting for the user to leave. The user had not left. The modal now marks the scene while it moves, and controls that act on losing focus ignore that moment (seed 10002779).
27. The same move made an `EditableTable` number cell in a `Modal` show its parsed number, so `" 12.5"` became `12.5` while the user was still typing. The state already held 12.5, so no fuzzer check could see it. It was found by reviewing the other blur handlers for fix 26, and the cell now ignores the move too.
28. A DatePicker that JavaFX focused at a pulse, before CSS gave it a skin, never turned on its editor's mirrored focus. The component judged typing by the editor's focus alone, so a host value replaced text the user was typing into the picker. It now also counts the picker's own focus (seed 11002411).

Most failures in the long runs came from the checks being too strict, not from the renderer. For example, a newer host write correctly replaces a draft, a redefinition can drop a field, and a choice group that moves to its binding keeps only the items the user toggled. Each of these rules is now part of the checks, and each has a comment in `FuzzRunner`.

Six of the eight seeds that were open before came, at least in part, from checks that were wrong. Each corrected rule has a comment in `FuzzRunner` and a test in `StreamingFuzzRegressionTest` that fails with the old check:

- Seeds 3000899 and 4004350: a checkbox toggled while its name literal streamed keeps its value under the completed name, `""` becoming `"v0"`, while the next item streams in under the old empty name. The check took the new item for the toggled one. It now follows the name the toggled control carries.
- Seed 3006798, once bug 15 was fixed: OptionCards whose own redefinition makes them `"single"` keep the user's last choice, as a range picker made single keeps a date.
- Seed 4004051: unparsed text in a DatePicker editor goes when the editor commits on losing focus, and a host value that waited for the commit shows. The check judged the text by where focus was at the next flush, and focus had come back by then.
- Seed 3003494: a tab switch mounted a text area whose binding still streamed, which hides its draft until the binding completes. The host's older value showed meanwhile, and the check counted that as a user edit that must notify the listener. The draft reaches the binding once its name completes.
- Seed 3002081: each modal is its own window, and windows stack in the order they open. The check's fresh render opens modals from state declarations before those its copied state opens, so two open modals could stack differently with the same content. The check now compares the open modal windows without their stacking order.

The eight seeds that this list held before (3000899, 4004350, 3001471, 3002081, 3003494, 3006798, 2004131 and 4004051) now pass.

Three failures of the run from 7000000 also came from checks that were wrong. Each corrected rule has a comment in `FuzzRunner` and a test in `StreamingFuzzRegressionTest` that fails with the old check:

- Seed 7003391: a redefinition put an input for another field where the focused password input had been. The focus check took the new field for the old one because it renders under the same key. Like the draft check, it now treats a control for another field as a dropped control.
- Seed 7000808: text typed into a field whose name was streaming gave way to a later edit the user made in another input, once the field's binding arrived and named the same `$variable`. The renderer keeps the newer edit (bug 8). The check of drafts in provisional fields now accepts it, as the check of other edits already did.
- Seed 7000978: the same, after a host `setState` of another key. A host write made the check stop tracking drafts, so it no longer knew the draft had been typed. It now remembers every draft for this rule.

The runs from 8000000 and 9000000 found two more checks that were wrong. Each corrected rule has a comment in `FuzzRunner` and a test in `StreamingFuzzRegressionTest` that fails with the old check:

- Seeds 8001407, 8001755 and 8002009: after fix 24, a number cell the user left shows `12.5` where they typed `" 12.5"`. The draft check wanted the typed text. It now accepts the same number written plainly in a number cell without focus.
- Seeds 9000672 and 9000724: a toggle or slide on a control whose `$binding` still streamed changes nothing in `getState()` until the name completes. It then reaches the binding and replaces an older edit there, as a newer typed draft does (bug 22). The check did not record such an edit, so it reported the older value as lost. It now records the control and the step, and accepts the newer value once that control binds the same `$variable`.

The runs from 12000000 found two more checks that were wrong. Each corrected rule has a comment in `FuzzRunner` and a test in `StreamingFuzzRegressionTest` that fails with the old check:

- Seeds 12000334 and 12001150: a patch applied at `finish()`, or a root redefinition while streaming, renamed the `Form` around a field the user had typed into. Form values are kept under the form's name (§5.3), so the field shows the new form's empty value, and the typed text stays in `getState()` under the old name. The check compared only the field name. It now treats a control in a form with another name as a control for another field.
- Seed 12000596: the user typed into a form field and deleted the text again, and the field then took a `$s3` binding that streamed. Once the name completed, the user's `""` reached `$s3` and the listener fired. The check counted only non-empty values as the user's, so it took this for hydration. It now accepts a binding's new value when it equals the last value the user gave the control that took that binding.

Seed 26010 failed the listener check on `main` and found one more check that was wrong. Its corrected rule has a comment in `FuzzRunner` and a test in `StreamingFuzzRegressionTest` that fails with the old check:

- Seed 26010: the user typed into a `TextArea` whose name streamed, and a host `setState` followed. Once the name completed, the draft showed under the form's name. Once the `$s1` binding streamed, the draft moved to `$s1` and left the form entry, and the listener fired. That is the user's edit, and `Input` does the same. The host write had made the check forget the draft. Only an expected value could explain the form entry leaving, and a draft hidden while it was typed has none. So the check took the move for hydration. It now also accepts a form entry that leaves when a typed draft it held shows elsewhere in the state.

With that correction, two 5-minute runs started from seeds 2490 and 21398. The run from 2490 ran 2,927 cases: 3,494,317 steps, 1,440,220 flushes and 613,794 user events, with 2,048 generated programs and 694 upstream-diff prefixes. The run from 21398 ran 2,963 cases: 3,563,484 steps, 1,475,625 flushes and 619,467 user events, with 2,072 generated programs and 701 upstream-diff prefixes. Neither run had a failure.

The replay of seed 7000978 in `StreamingFuzzRegressionTest` then failed the stall check once, on a macOS CI runner for `b20d25c`. Its last flush took 2.47 s, and the same commit passed in the next run. That flush laid out the first emoji in the JVM, the 🚀 the user typed, and the first glyph of a script that no bundled font covers makes JavaFX load a system fallback font once per JVM: Apple Color Emoji on macOS. That cost belongs to the toolkit, not the renderer. Which flush pays it depends on what ran earlier in the JVM and on the machine's font cache. Before a case starts, the runner now lays out every non-ASCII character the case can show, in the default font and each bundled face, outside the timed flushes. On a laptop that flush took 110 to 200 ms in a fresh JVM before this change, and takes 4 ms with it. With `-Pfuzz.stallMs=50` the replay fails the same way on every run without the warm-up, and passes with it.

No seed is open. Every failing seed of the runs from 7000000 to 12000000 passes, and so does seed 26010. A longer run may still find more.

Replay any seed with `-Pfuzz.only=<seed>`.

## Upstream conformance automation

`.github/workflows/upstream.yml` runs weekly (`0 6 * * 1` UTC) and on manual dispatch (`workflow_dispatch`). It shallow-clones `thesysdev/openui` `main`, replaces `openui-fx/src/test/resources/conformance` with upstream `spec/fixtures/1.0` in the CI workspace, runs `ProgramConformanceTest`, `InteractionConformanceTest`, and `StreamingTest`, uploads test reports, and opens a GitHub issue via `gh issue create` (deduplicated by upstream short SHA) if any test fails.

## How to reproduce

The build ran 2,974 tests across `openui-fx` (956), `openui-fx-components` (1,954), `examples` (56), `openui-fx-monid` (7) and `examples-hello` (1), with no failures. One live Monid test was skipped without `MONID_API_KEY`, and three serializer round trips were skipped because their conformance inputs have no root.

```sh
./gradlew build
```

Run only the streaming torture suite:

```sh
./gradlew :openui-fx:test --tests "dev.openuifx.adapter.StreamingTortureTest" --rerun-tasks
```

Run the headless streaming benchmark and print the markdown table:

```sh
./gradlew :benchmarks:run --console=plain
```
