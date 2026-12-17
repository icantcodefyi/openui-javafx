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

The widget test uses the production registry with each program’s own schema. The fixture library has different prop names for some controls and a fixture-only `Metric` that renders as a placeholder. The [generic renderer test](../openui-fx/src/test/java/dev/openuifx/adapter/PrefixStreamingEquivalenceTest.java) checks the underlying props too. It matched **17,247 of 17,286** one-shot trees, with nine pending redefinitions (rule 7) and 30 deferred notices. All 65 final trees matched.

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

## Upstream conformance automation

`.github/workflows/upstream.yml` runs weekly (`0 6 * * 1` UTC) and on manual dispatch (`workflow_dispatch`). It shallow-clones `thesysdev/openui` `main`, replaces `openui-fx/src/test/resources/conformance` with upstream `spec/fixtures/1.0` in the CI workspace, runs `ProgramConformanceTest`, `InteractionConformanceTest`, and `StreamingTest`, uploads test reports, and opens a GitHub issue via `gh issue create` (deduplicated by upstream short SHA) if any test fails.

## How to reproduce

The build passed 1,234 tests across `openui-fx` (609), `openui-fx-components` (573), `examples` (45), `openui-fx-monid` (6) and `examples-hello` (1). One live Monid test was skipped without `MONID_API_KEY`, and three serializer round trips were skipped because their conformance inputs have no root.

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
