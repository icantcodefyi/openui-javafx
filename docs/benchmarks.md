# Token to frame on JavaFX

## Summary

At 2,000 statements on an Apple M4 Pro, [skipping unchanged components](#skipping-unchanged-components) brought median p95 through layout from **4.449 to 3.978 ms**. Core p95 was **2.355 ms**. The FX thread allocated **3,779.3 KiB per push**, down from 4,280.0 KiB. The timing ranges overlapped across three runs per version.

The [earlier pipeline benchmark](#focused-fleet-comparison) also measured total time through a 960 × 720 software snapshot. Its p95 was **10.069 ms**, including layout.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/pipeline-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/pipeline.svg">
  <img alt="In the earlier benchmark at 2,000 statements, p95 per push was 2.943 ms through reconciliation, 4.297 ms through layout and 10.069 ms through the software snapshot" src="svg/pipeline.svg" width="880">
</picture>

At 5,000 statements, a separate single-JVM run measured **8.378 ms** through layout with 1,024-character chunks.

Updates stay local. In a 20-field form, a keystroke runs **4 component updates**, the path from the root to the field, and changes **1 property**, the field's text. A streamed chunk after the form skips all 40 field components. See [precise updates](streaming-report.md#precise-updates). With 20 inputs bound to their own `$v1` to `$v20` and 20 readers, one edit reruns **1 of the 20 readers**, whether the user types or the host calls `setState`. The first edit after the readers are created is the exception, see [edit locality](#edit-locality).

Streamed in 4-character chunks, the flight booking demo shows its first control with the 20th chunk, after **1.67 ms** of work on the FX thread, and a chunk takes **0.110 ms p50 and 0.303 ms p95** through layout. See [streaming latency](#streaming-latency).

### Reproduce the measurements

Run `./gradlew -q :benchmarks:tokenToFrame --args=2000` to measure time through layout and the software snapshot. Use `--args=5000` for the larger report.

After the language rules pass in `50f5a21`, a [profile-guided pass](#profile-guided-pass-on-3678700) cut 2,000-statement core p95 from 6.111 to 3.373 ms and ready p95 from 7.523 to 4.761 ms, measured in the same session. `./gradlew -q :benchmarks:coldStart` times fresh JVMs to the first frame, and `./gradlew -q :benchmarks:memoryPerView` reports retained heap per view.

Run `./gradlew -q -Pmonocle :benchmarks:tokenToFrame --args="--table-chart 400 8"` to stream a 400-row literal into a Table and a BarChart, the case in [table and bar chart over one long literal](#table-and-bar-chart-over-one-long-literal), where ready p95 fell from 7.296 to 1.986 ms.

Run `./gradlew -q :benchmarks:latency` for [edit locality](#edit-locality) timings and [streaming latency](#streaming-latency) per demo.

`./gradlew :benchmarks:run` measures parsing, evaluation and reconciliation per chunk. The earlier [streaming report](streaming-report.md) recorded p95 below 0.4 ms per flush on the six demos and 99.6% node reuse on a 200-statement program at 16 characters per push.

## Edit locality

[EditLocalityTest](../examples/src/test/java/dev/openuifx/examples/EditLocalityTest.java) renders a form of 20 inputs, `Input("f7", …, $v7)` and so on, and 20 readers, `r7 = TextContent("Field 7: " + $v7)` and so on, in a second `Stack`. After the first full render it changes one variable, by typing into its field and by `view.setState(Map.of("$v13", …))`. It wraps every renderer to count the components the reconciler creates and updates, records which readers it updates, and listens to each reader's text.

| Change | Created | Component updates | Readers updated | Readers whose text changed |
| --- | ---: | --- | ---: | ---: |
| First keystroke in field 7 | 0 | 25: 2 `Stack`, `Form`, `FormControl`, `Input`, 20 `TextContent` | 20 | 1 |
| Second keystroke in field 7 | 0 | 6: 2 `Stack`, `Form`, `FormControl`, `Input`, 1 `TextContent` | 1 | 1 |
| Then a keystroke in field 15 | 0 | 6, the same path to field 15 and reader 15 | 1 | 1 |
| First host `setState` of `$v13` | 0 | 25, as the first keystroke | 20 | 1 |
| Second host `setState` of `$v13` | 0 | 6 | 1 | 1 |

From the second change on, a change reruns the path to the field, the path to its reader and nothing else. The other 19 readers and 19 fields are skipped. The test asserts this exactly.

The first change after the readers are created reruns all 20 `TextContent` updates. Nineteen of them change nothing on screen. The cause is in `TextContent`, not in the reconciler's dependency tracking. Its `create` first renders an empty placeholder through `MarkdownBuilder`, which asks the render context `isTruncated("")`. The reconciler skips a node only when every question it asked can be answered again from its props, and `""` is not one of the reader's prop strings. So the node is marked for one more visit, which happens on the next frame. That visit asks only about the reader's real text, and from then on the reader is skipped. The fix belongs in the component: build the box without asking about the placeholder. The same extra visit is why [PreciseUpdateTest](../openui-fx-components/src/test/java/dev/openuifx/components/forms/PreciseUpdateTest.java) measures a later edit.

`./gradlew -q :benchmarks:latency` also times these edits, with 2,000 warmup and 2,000 measured changes that cycle through the fields. This is the median of three runs:

| Change, through flush, CSS and layout | p50 (ms) | p95 (ms) |
| --- | ---: | ---: |
| Keystroke into one of 20 fields | 0.329 | 0.411 |
| Host `setState` of one of 20 variables | 0.331 | 0.425 |

## Streaming latency

`./gradlew -q :benchmarks:latency` streams each demo into a fresh, unshown 960 × 1800 view in 4-character chunks, about one token each, with Monocle and software rendering. It pushes each chunk as soon as the last one has gone through flush, CSS and layout, so the times are the renderer's own work and leave out the model's pace. "First control" is the end of the first frame with a visible JavaFX control inside the scene, a label included. "First focusable" is the first frame with a visible, enabled control that takes focus, such as a tab or a field. The cold time is the first stream of that demo in the JVM. The warm time is the median of 30 streams after 30 warmup streams. The chunk percentiles pool every push and the final `finish()` of the 30 measured streams.

These are the medians of three runs on an Apple M4 Pro with macOS 27.3, OpenJDK 17.0.19 and JavaFX 21.0.6.

| Demo | Chunks | First control: chunk, cold / warm (ms) | First focusable: chunk, cold / warm (ms) | Chunk p50 (ms) | Chunk p95 (ms) |
| --- | ---: | --- | --- | ---: | ---: |
| 01 Ops dashboard | 417 | 27, 97.93 / 1.02 | 174, 353.39 / 21.74 | 0.139 | 0.499 |
| 02 Flight booking | 390 | 20, 1.92 / 1.67 | 57, 5.27 / 3.60 | 0.110 | 0.303 |
| 03 Trip itinerary | 413 | 22, 1.66 / 1.60 | 55, 3.72 / 3.40 | 0.110 | 0.331 |
| 04 Analytics report | 350 | 22, 1.69 / 1.49 | 149, 22.04 / 17.88 | 0.144 | 0.480 |
| 05 Settings panel | 406 | 23, 1.91 / 1.61 | 60, 3.80 / 3.47 | 0.133 | 0.327 |
| 06 Product catalog | 376 | 26, 1.77 / 1.68 | 59, 3.58 / 3.48 | 0.136 | 0.561 |
| 07 Monid live data | 456 | 95, 4.11 / 1.77 | 220, 24.30 / 12.20 | 0.075 | 0.303 |

The ops dashboard runs first, so its cold times include loading the JavaFX and component classes for the whole JVM. In a real stream the wait for the first control is the model's: at 40 tokens a second, the flight booking demo's 20th chunk arrives after about half a second, and the renderer adds under 2 ms to that. The slowest single chunk in any run was 1,504 ms, once, in the Monid demo. The benchmark does not record why, and that run is the one with the 2.973 ms p95 the median sets aside. Every other demo and run stayed under 46 ms.

## Profile-guided pass on `3678700`

This pass profiled the renderer at `3678700` with Java Flight Recorder, fixed the largest costs and compared the result against the unmodified jars. Behaviour is unchanged. The full build passes, the smoke run passes and the differential summaries match the documented counts.

All numbers come from an Apple M4 Pro with 12 logical processors and 24 GiB RAM, macOS 27.3 (`aarch64`), Homebrew OpenJDK 17.0.19+0, JavaFX 21.0.6, Monocle 17.0.10 in headless mode, Prism software rendering and a 2 GiB maximum heap. Both versions ran from prebuilt jars with the same JVM flags. Runs alternated with the baseline first. Other builds and fuzz runs shared the machine, with load averages between 4 and 7, so treat small differences as noise.

### Hotspots

Profiles used 1 ms execution sampling and dense allocation sampling on the JavaFX thread.

| Workload | Finding | Evidence |
| --- | --- | --- |
| 2,000-statement fleet | `LanguageRules.apply` ran on every push | 48.7% of 2,379 FX-thread samples |
| 2,000-statement fleet | Bare-call regular expression inside it | 52.8% of the samples in `apply` |
| 2,000-statement fleet | Preprocessing, tokenizing, splitting and parsing the whole source again on each push whenever the source held `[` and an unresolved name | About 25% of FX-thread time and about 49% of FX-thread allocation |
| 2,000-statement fleet | `SidewaysScroller.computePrefHeight` measured the table grid again for every height query | About 8% of FX-thread samples. A scroll pane asks for minimum and preferred height at two widths, with and without its vertical bar, and JavaFX caches only width-independent heights |
| 5,000-child unfinished expression | Detaching about 4,990 labels on the second push, one list change per node, with a linear `contains` per insert | JavaFX scene and stylesheet bookkeeping cost about 16 µs per detached node |
| Cold start | Parsing the component stylesheet text | 63.5 ms for text CSS and 20.7 ms for JavaFX binary CSS, loading the stylesheet alone in a fresh JVM |
| Memory per view | Per-node JavaFX overhead dominates. Each `ViewportVBox` also kept seven identity maps at default capacity | Heap histogram |
| Markdown streaming | `MarkdownBuilder.update` costs 0.07–0.09 ms per append. The remaining time is the forced `applyCss` in the test | No change made |

`3678700` was slower on the fleet than the focused comparison below because `50f5a21` added the language rules pass. Those results came from another session with a different load, so do not compare them directly with this section.

### Changes

- `LanguageRules` scans for bare builtin calls and the trailing `$name` reference without regular expressions. A unit test checks the scanners against the original expressions on 20,000 random inputs.
- `LanguageRules` keeps the rows and parsed statements of the previous prefix on the calling thread. On the next push it tokenizes again only from the start of the previous last row, and only when the text before that row is unchanged. It parses only new or changed rows and reuses a rewritten statement while every definition it looked up has the same presence. A finished parse releases the memo. A test compares the memo with a fresh pass on every prefix of every conformance fixture and demo, including interleaved programs.
- `SidewaysScroller` remembers its height for the last two widths until the next `requestLayout`, like the size cache in `Parent`.
- `ViewportVBox` remembers attached child heights at probe widths in the same way. It removes and inserts contiguous runs of children with one list change each, checks survivor order with an identity set, stops the search for the last focusable child at the first one, and creates its identity maps small.
- Every library module compiles its stylesheets to JavaFX binary CSS with `Css2Bin` at build time. JavaFX loads `name.bss` in place of `name.css` when both exist. The text files still ship.

### Fleet, 2,000 statements

Run `./gradlew -q :benchmarks:tokenToFrame --args=2000` in three fresh JVMs per version. Each cell is the median of the three runs. Times are milliseconds.

| Renderer | Core p50 | Core p95 | CSS + layout p50 | CSS + layout p95 | Ready p50 | Ready p95 | Snapshot p95 | Total p95 | KiB/push | First content p50 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Before (`3678700`) | 3.513 | 6.111 | 1.201 | 2.647 | 4.944 | 7.523 | 7.306 | 13.426 | 7589.0 | 32.479 |
| After | 1.995 | 3.373 | 0.884 | 1.726 | 3.079 | 4.761 | 7.302 | 10.800 | 5230.7 | 32.292 |

Core p95 fell 45%, ready p95 fell 37% and FX-thread allocation fell 31%. The ranges do not overlap. Ready p95 was 7.575, 7.484 and 7.523 ms before and 5.087, 4.573 and 4.761 ms after. Reuse held at 98.91%. Snapshot time and first content did not change. In a profile after the change, FX-thread samples for the same workload fell from 2,379 to 1,206. Most of the remaining language rules cost is the lazy `getMeta` build and the second `buildResult`, which the library does not let a caller skip. `Parser.collectQueryDeps` alone accounts for 17.6% of FX-thread allocation.

### Large unfinished expression

Run `./gradlew -q :benchmarks:tokenToFrame --args=--unfinished` in eight fresh JVMs per version. The table gives medians. Times are milliseconds.

| Renderer | First render | p50 | p95 | Max update |
| --- | ---: | ---: | ---: | ---: |
| Before (`3678700`) | 863.6 | 3.56 | 9.36 | 160.0 |
| After | 876.5 | 3.20 | 8.39 | 131.1 |

The first render and the percentiles overlap between versions. The largest update, which is the push that detaches the offscreen labels, fell in seven of eight paired runs. The harness calls `applyCss()` on the scene root, which forces style updates on every attached node, so it overstates CSS cost compared with a normal pulse.

### Live heap

Run `./gradlew -q :benchmarks:tokenToFrame --args=--heap` in five fresh JVMs per version. The median increase from the blank stage to a finished 2,000-statement document was 64.86 MiB before and 64.21 MiB after.

### Cold start

Run `./gradlew -q :benchmarks:coldStart --args="9 01-ops-dashboard"`. The parent JVM starts nine child JVMs with the same flags and classpath. Each child measures from process start to the first software-rendered frame of the demo in a 960 × 720 scene. The table gives the mean of two nine-JVM medians per version in milliseconds.

| Renderer | JVM to main | Toolkit | Library | Registry | View | Parse + mount | CSS | Layout | Paint | Total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Before (`3678700`) | 37.0 | 70.0 | 28.5 | 39.2 | 109.5 | 94.6 | 60.1 | 36.6 | 64.2 | 543.0 |
| After | 36.5 | 69.6 | 28.4 | 38.9 | 94.5 | 98.0 | 64.5 | 36.8 | 64.7 | 536.0 |

Binary stylesheets save about 15 ms in View, where the scene first loads the stylesheets. About half of that returns in Parse + mount and CSS, because inline `setStyle` values still load and warm up the CSS parser. Total time fell about 1%, and the ranges overlap. Totals ranged 536.6–561.1 ms before and 522.4–556.0 ms after. Font loading is about 27 ms of Registry. It must finish before the first CSS pass.

### Memory per view

Run `./gradlew -q :benchmarks:memoryPerView`. On a shown stage the benchmark mounts ten views of each program in a scroll pane, applies CSS, lays out and paints them. It then reports retained Java heap after GC divided by ten. Each cell is the median of three runs in KiB.

| Program | Before (`3678700`) | After |
| --- | ---: | ---: |
| Empty view | 77.2 | 74.1 |
| 01-ops-dashboard | 1197.3 | 1188.4 |
| 02-flight-booking | 1229.7 | 1223.8 |
| 03-trip-itinerary | 1255.7 | 1248.8 |
| 04-analytics-report | 1558.8 | 1551.8 |
| 05-settings-panel | 825.1 | 819.2 |
| 06-product-catalog | 1078.4 | 1072.5 |
| 07-monid-live-data | 1386.4 | 1372.0 |
| fleet-200 | 7306.9 | 7243.0 |

The saving is 3 KiB for an empty view and 0.4–1% for the programs. Most of the remaining heap is JavaFX node state. About nine decorative `Line` nodes per card come from the drafting overlay. Removing them would change the gallery pixels that the snapshot tests compare, so they stay.

## Large unfinished expression

Run `./gradlew -q :benchmarks:tokenToFrame --args=--unfinished`. A 960 × 720 scene hosts the view directly. The initial push opens a Stack with 5,000 complete `TextContent("x")` children and one unfinished string. The next 100 pushes each add one character and include flush, CSS and layout. These times exclude snapshots and the initial render from the percentiles.

| Apple M4 Pro, JDK 17.0.19, JavaFX 21.0.6, Monocle | First render | p50 | p95 | Max update |
| --- | ---: | ---: | ---: | ---: |
| Before | 1,608 ms | 31.14 ms | 63.37 ms | 315.11 ms |
| After | 835 ms | 2.62 ms | 7.86 ms | 144.66 ms |

These are individual local runs. In a warmed scroll pane, parsing took about 2.2 ms, static evaluation under 0.01 ms and reconciliation about 1.4 ms. In a direct scene after parser reuse, CSS and layout still took roughly 10 and 15 ms respectively. Columns of at least 512 labels now cull outside the scene bounds with 160 px of overscan. A detached label remains in the logical children list and rejoins the scene when it comes into view. Initial measurement and detaching offscreen nodes can still cause a slow update. The parser reuses immutable siblings in flat static lists while the final quoted argument grows and falls back on an escape or structural change.

## Long card lists

Run `./gradlew -q :benchmarks:tokenToFrame --args="--long-list 2000"`. One `setText` renders `root = Stack(@Each(items, "it", Card([CardHeader(it.t), TextContent(it.b)])))` over 2,000 `{t, b}` objects, then CSS and layout run, in a 960 × 720 scroll pane and with the view as the scene root. Each cell is the median of six samples, three in each of two fresh JVMs, alternating with the baseline. Times are milliseconds on the M4 Pro described [above](#profile-guided-pass-on-3678700).

| Renderer | Host | setText + flush | CSS | Ready |
| --- | --- | ---: | ---: | ---: |
| Before (`5937201`) | Scroll pane | 236.9 | 1,861.1 | 2,124.5 |
| After | Scroll pane | 72.4 | 11.9 | 97.3 |
| Before (`5937201`) | Scene root | 243.5 | 2,724.9 | 2,990.1 |
| After | Scene root | 72.2 | 12.0 | 88.5 |

A profile put 63% of FX-thread samples in `StyleManager$RefList.add`. JavaFX 21 records every Parent it styles under a node with stylesheets, here the view, in a list that it searches linearly before each insert, so styling 2,000 cards at once was quadratic. `ViewportVBox` attached every new offscreen row, hidden, to measure it. It now measures up to 256 new rows together as before and, past that, 48 per pass, with the rest using the running height estimate until a later pulse measures them. A card that holds only text, such as a header and a paragraph, now counts as a text row, so a column of 512 or more of them without a scroll pane culls outside the scene and decides this before its rows join the scene. Cards with controls or links stay in the scene for focus traversal.

Streaming the same program in 512-character pushes did not get slower. Ready p95 was 9.83 and 10.36 ms before and 8.27 and 8.74 ms after. On the [large unfinished expression](#large-unfinished-expression-1), first render fell from 710 and 806 ms to 231 and 228 ms, and the largest update from 160 and 180 ms to 24 ms. p50 rose from 3.0 and 3.6 ms to 4.4 and 4.6 ms, because that loop never yields to a pulse, so each push also measures the next 48 rows. p95 overlapped, at 9.0 and 10.3 ms before and 10.6 and 9.8 ms after. `LongCardListTest` checks the attached row count, not time.

## Table and bar chart over one long literal

Run `./gradlew -q -Pmonocle :benchmarks:tokenToFrame --args="--table-chart 400 8"`. The program states `root` first, then a Table with four columns and a BarChart, which both pluck their data from `rows`, a literal of 400 objects that streams last as one growing statement. That is 24,800 characters in 3,100 pushes of 8 characters. Each push runs flush, then `applyCss()` and `layout()` on the 960 × 720 scroll pane. Each JVM warms up once and pools three streams. The table gives the median of three fresh JVMs per version, alternating with the baseline first, on the M4 Pro described [above](#profile-guided-pass-on-3678700). Times are milliseconds per push, p50 / p95 / max.

| Renderer | Flush | CSS + layout | Ready | Ready, FX-thread CPU | Nodes |
| --- | ---: | ---: | ---: | ---: | ---: |
| Before (`19bf04b`) | 0.358 / 3.659 / 7.738 | 0.539 / 3.686 / 6.620 | 0.885 / 7.296 / 13.315 | 0.883 / 7.210 / 10.563 | 1,027 |
| After | 0.265 / 0.948 / 2.674 | 0.367 / 1.117 / 3.775 | 0.641 / 1.986 / 4.738 | 0.640 / 1.953 / 3.933 | 659 |

Ready p95 fell 73% and the slowest push fell from 13.3 to 4.7 ms. The ranges do not overlap: ready p95 was 7.286, 7.410 and 7.296 ms before and 1.986, 1.924 and 2.110 ms after. An earlier pair of runs shared the machine with other builds at load averages near 20. Scheduling then set the slowest wall times, over 100 ms in both versions, but FX-thread CPU p95 still fell from 12.7 to 4.7 ms and the CPU maximum from 23.6 to 8.4 ms.

The table was not the cost. It shows one page of 10 rows, so its grid held 44 children at every size and took 0.2% of FX-thread samples. A profile put the time in the BarChart. `BarChart` could not update its series in place, so every push that changed the data, about one in eight, replaced all series and created up to 400 bars again, each a `StackPane` with a `Text` readout. The new bars then needed styles, and `XYChart.setData` removed the old ones one at a time. CSS processing took 55% of samples.

- Bar charts now update in place when the number and names of series are unchanged and the categories are distinct before and after. A bar is kept while its category stays at the same position, and its value and readout change in place. Bars after the first changed category are removed and added again, as a rebuild would add them, so style classes such as `data7` come out the same. A stacked chart, a palette or theme change, and duplicate categories still rebuild.
- A bar creates its readout the first time it is at least 8 px wide. A readout shows only where it fits with 4 px to spare on each side, so a narrower bar never shows one. 400 bars in 960 px are about 1 px wide, so the chart keeps one node per bar instead of two.

The harness's `applyCss()` on the root restyles every attached node on every push, so it charges the bars even when they did not change. A normal pulse styles only changed nodes. Two costs remain. JavaFX's `CategoryAxis.setCategories` checks the whole list for duplicates in quadratic time whenever the categories grow. Appending to the list instead skips that check but changes which tick labels the axis creates, so the code still sets a new list. `openui-lang` 1.3.0 also parses the unfinished `rows` statement in full on every push, because [`InlineTail`](#large-unfinished-expression-1) covers only lists of component calls. That parse is part of the flush, whose p95 is now 0.95 ms.

Rendering the stream, a 30-row version, small grouped, stacked and `stackGroups` charts with in-place edits, and all demos gave the same pixels before and after in all 1,223 sampled frames. `StreamingTableChartTest` checks structure: bars kept across pushes, fewer than 1,200 bars created over the stream, no readout on a narrow bar, 44 grid children and fewer than 800 nodes. It also checks that in-place results match a fresh render.

## Skipping unchanged components

On the 2,000-statement fleet, median ready p95 fell **10.6%** and FX-thread allocation per push fell **11.7%**. Reuse includes both successful in-place updates and unchanged nodes retained without an update.

| Renderer | Core p95 (ms) | Ready p95 (ms) | KiB/push | Reuse |
| --- | ---: | ---: | ---: | ---: |
| Before (`afd2b09`) | 2.872 | 4.449 | 4280.0 | 98.91% |
| With skipping | 2.355 | 3.978 | 3779.3 | 98.91% |

Run `./gradlew -q :benchmarks:tokenToFrame --args=2000` in three fresh JVMs per version on the M4 Pro described below, alternating versions with the baseline first. Each run warms up once and measures 585 pushes of up to 512 characters across three streams. The table reports the median of each statistic. Individual ready p95s were 4.358, 4.449 and 5.667 ms before and 3.912, 5.050 and 3.978 ms after. The ranges overlap.

For the 200-row typing case, changing the bound input from empty to `hello` reduced text renderer updates from **200 to 0**. The root stack updates once and none of the 200 row stacks update. The test measures calls, not elapsed time. Run `./gradlew :openui-fx:test --tests '*RendererTest.typingSkipsUnchangedRows'` to reproduce the current count.

## Focused fleet comparison

At 2,000 statements the median run's p95 time through layout fell from **6.126 to 4.297 ms** and FX-thread allocation fell **57%**. At 200 statements the difference through layout was small and total p95 increased slightly. The snapshot still dominates elapsed time.

| Statements | Renderer | Core p50 | Core p95 | CSS + layout p95 | Ready p95 | Snapshot p95 | Total p95 | KiB/push | First content p50 |
| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 200 | Before | 0.410 | 0.937 | 1.491 | 2.449 | 7.948 | 9.828 | 1531.8 | 22.443 |
| 200 | After | 0.416 | 0.812 | 1.573 | 2.377 | 8.080 | 9.990 | 1050.7 | 22.911 |
| 2,000 | Before | 1.738 | 4.656 | 1.432 | 6.126 | 7.153 | 12.011 | 9926.9 | 30.633 |
| 2,000 | After | 1.421 | 2.943 | 1.433 | 4.297 | 6.539 | 10.069 | 4260.2 | 30.697 |
| 5,000 | After, one JVM | 3.524 | 6.280 | 2.146 | 8.378 | 6.606 | 14.241 | 9746.0 | 54.367 |

Times are milliseconds on the M4 Pro described below. Run the first command three times per version, with profiling off. Use renderer baseline `6296d2e` and optimized `e355080` with the same benchmark source (the timing loop from `84a9c10`). The current harness also includes the isolated heap command. The 5,000-statement extension uses 1,024-character chunks and 735 measured pushes in a separate JVM.

```sh
./gradlew -q :benchmarks:tokenToFrame --args="200 2000"
./gradlew -q :benchmarks:tokenToFrame --args=5000
./gradlew -q :benchmarks:tokenToFrame --args=--heap
```

Each cell is the median of the corresponding statistic from three fresh JVMs per renderer, baseline runs first. Each JVM warms up once and pools three streams per size. This order skips the demos and intermediate sizes in the older full run, changing JIT warmup. Compare within this table. The three 2,000-statement ready p95s were 6.307, 4.163 and 6.126 ms before and 4.297, 4.259 and 4.427 ms after. Reuse held at 98.55% and 98.91% for 200 and 2,000 respectively.

First content measures elapsed time from the start of each warmed stream through the first snapshot with `view.hasContent()` true. It includes earlier empty frames and chunk creation. It is a proxy for visible content, excluding JVM startup, blank stage creation and display presentation. There was no clear improvement here.

### Profile and changes

On the unmodified renderer the default full run with `-Pprofile` yielded 471 JFR execution samples with the timed FrameBenchmark.measure call sites on stack (JDK 17 `jfr print --events jdk.ExecutionSample --stack-depth 64`). Of these, 180 covered flush, 105 CSS, 128 layout and 58 snapshot. The synchronous snapshot waits on another thread, so these counts understate painting and cannot estimate wall-time shares. Across all workloads including warmup, the 180 core stacks broke down as follows.

| Core work | Samples |
| --- | ---: |
| Values conversion and property reads | 77 |
| Reconciler and component updates excluding separately counted work | 45 |
| ViewportVBox | 33 |
| StreamParser.build, triggered lazily by getMeta | 23 |
| Separate evaluateRoot call | 1 |
| Other | 1 |

Content and Markdown had no separate core execution samples at this resolution. Some resolution happens within the parser build. The parser already stores completed statements incrementally. Caching by statement text alone would miss changes to dependencies. At the time of this comparison, component updates still ran each frame to preserve custom renderer callbacks, state and form registration.

JFR allocation samples pointed to the two identity maps created for each prop read. Returning absent slots and strings directly, delaying the property cache and sizing conversion collections for small inputs reduced 2,000-statement allocation to 4476.5 KiB/push in one intermediate run (3.275 ms core p95). Reusing checked immutable child lists, skipping paths in element-free arrays and keeping row caches on identity-prefix appends brought it to 4260.2 KiB/push. These latter changes were measured together. No speedup is attributed to an individual change in that group.

### Live heap

The heap command streams one 2,000-statement document in a fresh JVM, finalizes it and takes a snapshot with the stage still shown. It reads used Java heap after requesting GC at the blank and loaded stages. Median of three alternating runs per renderer with the same heap harness gave **25.79 → 89.08 MiB** before and **25.75 → 88.71 MiB** after (median paired increases 63.28 and 62.96 MiB). Treat retained heap as essentially unchanged. This includes JavaFX caches, queued work and other live JVM objects, excludes native memory and does not isolate the view's object graph. Measuring after all timing streams instead kept prior queued work alive and overstated single-document memory.

## Historical full run

The following measurements predate the focused comparison. The current default command also includes a seventh demo.

For the 200-statement fleet report, a 64-character push took **0.580 ms p95 through reconciliation**, **1.887 ms p95 through layout** (**1.236 ms p95** for CSS + layout alone) and **9.375 ms p95 through the software snapshot**. At 2,000 statements (662 service cards), CSS + layout stayed flat at **1.178 ms p95** (down from 32.583 ms) and total frame time through the software snapshot fell from **114.983 ms** to **10.293 ms p95** (**9.999 ms p95** when following the streaming tail at the bottom of the scroll pane).

### Reproduce

Use a full JDK 17 with the HotSpot allocation counters. From the repository root run

```sh
./gradlew :benchmarks:tokenToFrame --console=plain
```

The baseline below was reproduced on commit `b404667` and the optimized run includes viewport culling, layout-invalidation fixes, component reuse, CSS selector tightening, and opaque table-grid caching. Both used this command in separate JVMs with profiling off. For a separate Java Flight Recorder profile add `-Pprofile` and inspect `benchmarks/build/frames.jfr`. The [older streaming report](streaming-report.md) uses a different harness that runs CSS and layout only on the first mount.

Measured on 17 December 2026 on an Apple M4 Pro, 12 logical processors, 24 GiB RAM, macOS 27.3 (`aarch64`), Homebrew OpenJDK 17.0.19+0, JavaFX 21.0.6+3, Monocle 17.0.10, Prism software rendering and a 2 GiB maximum heap. The task prints JVM and OS details and queries `sysctl` for the CPU and memory on macOS.

## What one sample measures

The [harness](../benchmarks/src/main/java/dev/openuifx/benchmarks/FrameBenchmark.java) mounts the full standard registry in a fit-to-width scroll pane on a shown headless stage. Each nonempty text chunk gets its own flush on the JavaFX application thread. All timings use wall time from `System.nanoTime()`.

| Column | Timed work |
| --- | --- |
| Core | `push(delta)` and `flush()`, including incremental parsing, evaluation, reconciliation and native node changes |
| CSS + layout | `applyCss()` and `layout()` on the scene root |
| Ready | From push through layout |
| Snapshot | Synchronous `Scene.snapshot` into a reused 960 × 720 image, including any extra JavaFX preparation, software drawing and pixel transfer |
| Total | From push until the snapshot returns |

The benchmark measures a viewport of the growing answer. It never waits for a display refresh. The FX thread drives the loop synchronously, so queued animations, asynchronous callbacks, pulse scheduling, network delay and chunk creation are outside the measurement. The normal animation timer can combine several pushes. Here every push pays for its own frame. A chunk represents a provider delta and can contain multiple model tokens.

The seven [demos](../examples/src/main/resources/dev/openuifx/examples/demos) stream in 16 UTF-16 code units per push. Each [fleet report](../benchmarks/src/main/java/dev/openuifx/benchmarks/StreamingBenchmark.java) includes a header, two-series line chart, 100-row four-column table (10 rows per page), service cards with headings and body text, and a bound form. The reports have 62, 162, 295 and 662 service cards respectively. An extra note brings the third report to exactly 900 statements. Chunk size doubles from 64 to 512 to keep each report near 200 pushes. Both statement count and chunk size change across rows. An additional `fleet-2000-bottom` workload streams the 2,000-statement report while keeping the scroll pane pinned to the bottom (`vvalue = 1.0`) so most earlier content sits offscreen above the viewport.

One complete warmup stream precedes three measured streams per workload. Each starts with an empty view and an untimed blank snapshot. The harness checks the received source and mounted content after each stream, then finalizes the last stream and checks diagnostics outside the push timings. Samples include early, partially resolved prefixes as well as late updates. Results describe the entire stream, including its cheaper early frames.

Each timing cell gives **p50 / p95 / max in milliseconds** over all measured pushes using nearest ranks. Ready and total use elapsed times for each push, so their percentiles need not equal sums of phase percentiles. KiB/push is mean Java heap allocation on the FX thread via `ThreadMXBean`, excluding native memory and other threads. Reuse counts successful component updates divided by creates plus successful updates. Internal controls such as table cells and chart points do not enter that ratio.

## Historical after

| Program | Chars | Chunk | Pushes | Core | CSS + layout | Ready | Snapshot | Total | KiB/push | Reuse |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01-ops-dashboard | 1663 | 16 | 312 | 0.308 / 0.886 / 2.806 | 0.259 / 1.570 / 2.530 | 0.608 / 2.441 / 3.932 | 5.872 / 7.561 / 8.441 | 6.709 / 9.317 / 11.493 | 449.7 | 97.35% |
| 02-flight-booking | 1554 | 16 | 294 | 0.091 / 0.533 / 1.703 | 0.141 / 1.152 / 4.080 | 0.249 / 1.690 / 4.824 | 3.481 / 5.918 / 7.729 | 3.865 / 7.360 / 11.557 | 307.0 | 96.56% |
| 03-trip-itinerary | 1646 | 16 | 309 | 0.095 / 0.310 / 1.058 | 0.123 / 0.709 / 2.411 | 0.216 / 1.003 / 2.879 | 4.362 / 6.413 / 8.346 | 4.570 / 7.565 / 10.877 | 301.2 | 97.52% |
| 04-analytics-report | 1394 | 16 | 264 | 0.130 / 0.431 / 0.689 | 0.161 / 0.891 / 2.393 | 0.303 / 1.231 / 2.818 | 6.520 / 8.437 / 9.944 | 6.821 / 9.256 / 12.207 | 447.9 | 97.23% |
| 05-settings-panel | 1617 | 16 | 306 | 0.070 / 0.276 / 0.608 | 0.114 / 0.782 / 2.298 | 0.189 / 1.010 / 2.618 | 3.789 / 7.321 / 9.030 | 3.896 / 7.946 / 9.774 | 374.0 | 97.91% |
| 06-product-catalog | 1500 | 16 | 282 | 0.071 / 0.276 / 0.478 | 0.327 / 0.791 / 1.880 | 0.394 / 1.040 / 2.327 | 3.889 / 5.931 / 8.297 | 4.046 / 6.709 / 8.974 | 639.4 | 96.82% |
| fleet-200 | 12258 | 64 | 576 | 0.291 / 0.580 / 2.310 | 0.529 / 1.236 / 3.158 | 0.844 / 1.887 / 3.349 | 6.343 / 7.857 / 10.538 | 7.174 / 9.375 / 11.256 | 1043.8 | 98.55% |
| fleet-500 | 26529 | 128 | 624 | 0.368 / 0.912 / 2.705 | 0.500 / 0.877 / 4.112 | 0.883 / 1.810 / 4.578 | 6.042 / 7.516 / 9.388 | 6.895 / 8.646 / 12.434 | 1700.4 | 98.88% |
| fleet-900 | 45979 | 256 | 540 | 0.652 / 1.493 / 3.568 | 0.629 / 1.044 / 3.799 | 1.313 / 2.618 / 4.445 | 6.023 / 7.479 / 9.291 | 7.290 / 9.364 / 10.820 | 2674.4 | 98.77% |
| fleet-2000 | 99618 | 512 | 585 | 1.446 / 3.404 / 7.934 | 0.883 / 1.178 / 4.892 | 2.339 / 4.615 / 9.047 | 5.486 / 6.387 / 8.502 | 7.884 / 10.293 / 15.304 | 5086.8 | 98.91% |
| fleet-2000-bottom | 99618 | 512 | 585 | 1.580 / 2.634 / 9.555 | 0.706 / 0.949 / 4.867 | 2.340 / 3.535 / 10.309 | 6.028 / 7.340 / 13.954 | 8.418 / 9.999 / 16.937 | 5040.8 | 98.91% |

## Before (`b404667`)

| Program | Chars | Chunk | Pushes | Core | CSS + layout | Ready | Snapshot | Total | KiB/push | Reuse |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01-ops-dashboard | 1663 | 16 | 312 | 0.531 / 1.176 / 3.933 | 0.756 / 2.139 / 11.194 | 1.382 / 3.301 / 11.952 | 6.600 / 8.272 / 11.486 | 8.029 / 11.050 / 23.437 | 605.8 | 97.35% |
| 02-flight-booking | 1554 | 16 | 294 | 0.335 / 0.759 / 1.720 | 0.592 / 1.319 / 4.030 | 0.928 / 2.071 / 5.504 | 6.071 / 8.498 / 17.338 | 7.062 / 10.441 / 19.418 | 627.6 | 96.56% |
| 03-trip-itinerary | 1646 | 16 | 309 | 0.352 / 0.805 / 1.368 | 0.555 / 1.363 / 2.572 | 0.936 / 2.127 / 3.361 | 5.154 / 8.035 / 9.223 | 6.023 / 10.111 / 11.175 | 921.6 | 97.52% |
| 04-analytics-report | 1394 | 16 | 264 | 0.213 / 0.547 / 0.736 | 0.443 / 1.111 / 3.242 | 0.652 / 1.588 / 3.771 | 7.904 / 8.651 / 10.339 | 8.500 / 10.330 / 12.577 | 669.2 | 97.23% |
| 05-settings-panel | 1617 | 16 | 306 | 0.192 / 0.592 / 0.722 | 0.482 / 1.339 / 2.796 | 0.664 / 1.908 / 3.443 | 5.665 / 8.193 / 9.783 | 6.264 / 10.227 / 11.874 | 963.9 | 97.91% |
| 06-product-catalog | 1500 | 16 | 282 | 0.261 / 0.524 / 3.339 | 0.708 / 1.338 / 9.569 | 0.990 / 1.846 / 12.909 | 6.169 / 7.966 / 18.468 | 7.209 / 9.794 / 26.710 | 1171.1 | 96.82% |
| fleet-200 | 12258 | 64 | 576 | 0.453 / 0.779 / 3.146 | 1.517 / 3.107 / 4.943 | 1.970 / 4.085 / 5.659 | 9.511 / 13.942 / 17.792 | 11.569 / 17.541 / 22.146 | 2345.9 | 98.55% |
| fleet-500 | 26529 | 128 | 624 | 0.771 / 1.471 / 3.634 | 3.429 / 7.796 / 14.058 | 4.198 / 9.296 / 15.404 | 14.929 / 24.317 / 37.759 | 19.193 / 33.272 / 47.846 | 5407.8 | 98.88% |
| fleet-900 | 45979 | 256 | 540 | 1.131 / 2.294 / 7.558 | 6.037 / 12.914 / 28.749 | 7.290 / 14.900 / 33.343 | 21.473 / 36.976 / 50.888 | 28.629 / 51.943 / 69.432 | 9597.6 | 98.77% |
| fleet-2000 | 99618 | 512 | 585 | 2.279 / 4.917 / 11.028 | 14.546 / 32.583 / 50.399 | 16.882 / 36.881 / 54.662 | 40.877 / 78.377 / 134.814 | 57.793 / 114.983 / 159.989 | 20868.9 | 98.91% |

## Where the time went

A Java Flight Recorder profile of `b404667` showed three linear bottlenecks as answers grew to 662 cards (12,845 live JavaFX nodes):

1. **Offscreen CSS, layout, and Prism software rasterization**: All 662 cards stayed attached in the root `VBox`, so every `applyCss()` cascaded `UPDATE` across all 12,845 nodes, `VBox.layoutChildren()` re-measured every card, and `ScrollPaneSkin`'s `viewport` cache re-rasterized offscreen text (`CTFontDrawGlyphs`) and regions on every push.
2. **Unconditional `Card` overlay invalidation and +2 px/push drift**: `DraftingOverlay`'s corner `Line` nodes were managed children of `Pane`, so their stroke bounds participated in `StackPane` preferred size and grew cards by 2 px on every forced `overlay.requestLayout()`.
3. **Per-push subtree rebuilds in components**: `Tabs`, `Accordion`, `Steps`, `RadioGroup`, `ContextCardItem`, `Tag`, `Callout` icons, and non-line/area charts (`HorizontalBarChart`, `PieChart`, `SingleStackedBarChart`, `RadarChart`, `RadialChart`, `ScatterChart`) recreated child controls, legends, or canvas drawings on every push; `Table` rebuilt its 10-row grid whenever later pages grew; `setVariantClass` allocated and scanned every variant name on every update.

The renderer now uses `ViewportVBox` for vertical flex containers inside a `ScrollPane`, measuring newly added or dirtied offscreen children once, caching their exact styled heights, and detaching clean offscreen nodes outside the viewport + overscan band while keeping the focused subtree attached to preserve focus and typed input. After a width change, detached rows with variable heights use the mean height of attached variable-height rows until measured at the new width. Scrollbar geometry can shift as those estimates are replaced. `DraftingOverlay` marks its decorative lines unmanaged with zero preferred size and caches its last laid-out dimensions, removing the unconditional `overlay.requestLayout()` and the +2 px/push height drift. Stable opaque `Table` grids use `CacheHint.SPEED` during streaming, category `LineChart`/`AreaChart` series update point values in place, remaining chart/tab/accordion/steps/radio/tag/card components reuse or memoize unchanged subtrees, and direct-child CSS selectors replace redundant descendant walks in `openui-fx-components.css`.

All 10 light/dark gallery PNGs from `ComponentGallerySnapshotTest` remain bit-for-bit identical to `b404667`. Across the 788 streamed frames of the six demos and `fleet-200`, all 788 CRC32 pixel checksums match between unculled clean layout (without the +2 px/push card drift) and the full optimized renderer.

At 2,000 statements, CSS + layout p95 fell from **32.583 ms** to **1.178 ms** (27.7×), snapshot p95 fell from **78.377 ms** to **6.387 ms** (12.3×), total p95 fell from **114.983 ms** to **10.293 ms** (11.2×), and FX-thread allocation fell from **20,869** to **5,087 KiB/push** (4.1×) while component reuse held at 98.91%. All six demos also improved in every phase.

## Markdown streaming

[MarkdownStreamingTest](../openui-fx-components/src/test/java/dev/openuifx/components/MarkdownStreamingTest.java) measures the cost of extending one trailing paragraph after 300 or 600 completed paragraphs. The renderer keeps unchanged blocks attached to their original JavaFX nodes.

| Completed paragraphs | Before median (ms) | Before p95 (ms) | Incremental median (ms) | Incremental p95 (ms) |
| ---: | ---: | ---: | ---: | ---: |
| 300 | 7.108 | 14.486 | 1.229 | 1.608 |
| 600 | 9.919 | 12.070 | 1.755 | 2.759 |

Run the following command three times for each renderer. For the baseline, use the same test and component Gradle configuration with `MarkdownBuilder.java` from `96229b6`.

```sh
./gradlew :openui-fx-components:test --rerun -Pmonocle --tests '*MarkdownStreamingTest.reportAppendTimings' --console=plain
```

Each run starts a fresh test JVM on an Apple M4 Pro with macOS 27.3, OpenJDK 17.0.19, JavaFX 21.0.6 and Monocle 17.0.10 in headless software mode. The test mounts a Markdown `VBox` in an unshown 960 × 720 scene with the component stylesheet. Every completed paragraph contains bold and italic text. After initial CSS and layout, the test appends 16 plain ASCII characters at a time, with 20 warmup and 100 measured appends per size.

The timer covers `MarkdownBuilder.update`, `applyCss` and `layout` on the JavaFX application thread. It excludes string construction, OpenUI Lang processing, painting and snapshots. The table gives the median of the three run medians and the median of the three nearest-rank p95 values. Timing varies between JVM runs, so the test logs these measurements without a pass threshold.

## Other projects’ published results

Each row reports the project’s own published measurements on its own hardware and workloads. Update schedules and timing boundaries differ. These figures provide context only. They cannot establish a controlled speed ranking. For main-thread comparisons, the closest OPENUI/FX measurement is **Core**, which includes JavaFX node reconciliation. **Total** also pays for a software snapshot on every push.

| Project | Workload and measurement | Published result |
| --- | --- | --- |
| [OPENUI/FX](#focused-fleet-comparison) | Fleet, all pushes, core through JavaFX reconciliation | 200 statements at 0.416 ms p50 and 0.812 ms p95 core (2.377 ms ready p95, 9.990 ms total p95), 2,000 at 1.421 ms p50 and 2.943 ms p95 core (4.297 ms ready p95, 10.069 ms total p95) |
| [openui-godot](https://github.com/yigitcankzl/openui-godot) | [40 sampled 12-character updates](https://github.com/yigitcankzl/openui-godot/blob/master/docs/BENCH.md#streaming-frame-work), including parse, evaluation, reconciliation and placeholders on a Ryzen 9 7940HS | 200 statements at 4.14 ms p50 and 5.03 ms p95, 2,000 at 47.36 ms p50 |
| [openui-gtk](https://github.com/yigitcankzl/openui-gtk) | [Frame cost](https://github.com/yigitcankzl/openui-gtk/blob/main/docs/BENCH.md#frame-cost-020) through GTK calls around 900 statements, 64-byte chunks, coalesced updates on shared Linux under Xvfb | Flat, nested, form and table workloads at 11–29 ms median and 64–75 ms p95. Chart workload at 81 ms median and 115 ms p95 |
| [openUI.WPF](https://github.com/Nandan-D14/openUI.WPF) | [501 native controls](https://github.com/Nandan-D14/openUI.WPF#verified-benchmarks--test-suite), reactive changes and a separate 200-character streaming test | Under 11 ms incremental update, 96.9% control reuse in streaming |
| [openui-qt](https://github.com/0xNoramiya/openui-qt) | [Core benchmarks](https://github.com/0xNoramiya/openui-qt/blob/main/docs/STREAMING.md#benchmarks) on a Ryzen 5 6600H, four-character chunks, excluding Qt rendering | Parser means of 25.1 µs for a dashboard and 1.238 ms for about 500 statements. Including evaluation and state, 37.2 µs and 1.439 ms respectively |

## First keyboard interaction and vertical displacement

Run `./gradlew -q :benchmarks:firstInteraction` for one paced pass in filename order. This sample used macOS arm64, OpenJDK 17.0.19, JavaFX 21.0.6 and Monocle software rendering. A fresh shown 960 × 1800 scene per demo fits on a 1280 × 2048 virtual screen. The offline tool provider returns `"ok"`. The driver schedules four UTF-16 code units every 25 ms (40 approximate tokens/s, no model tokenizer), starting immediately. It waits off the FX thread so input and pulses can run between pushes.

The original sample at `2cdbfbb` and the current sample used the same benchmark. First key delivery stayed within one 25 ms chunk interval on every demo.

| Demo | First control | First key before (ms) | First key now (ms) | Movement before (px) | Movement now (px) | Held slots, opt-in (px) | Reduction |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 01 Ops dashboard | Tab button | 4,335.2 | 4,344.5 | 1,169 | 46 | 46 | 96.1% |
| 02 Flight booking | Tab button | 1,410.8 | 1,411.1 | 2,294 | 202 | 202 | 91.2% |
| 03 Trip itinerary | Tab button | 1,362.6 | 1,354.2 | 118 | 0 | 0 | 100.0% |
| 04 Analytics report | Tab button | 3,705.9 | 3,703.2 | 1,301 | 9 | 9 | 99.3% |
| 05 Settings panel | Tab button | 1,483.7 | 1,484.8 | 798 | 48 | 48 | 94.0% |
| 06 Product catalog | Tab button | 1,465.9 | 1,457.1 | 1,602 | 69 | 69 | 95.7% |
| 07 Monid live data | Combo box | 5,502.0 | 5,482.3 | 66 | 5 | 5 | 92.4% |

Reduction compares the current default with the original sample. Run `./gradlew -q :benchmarks:firstInteraction --args=--hold` for the held-slot column.

A separate 2,000-statement check with `./gradlew -q :benchmarks:tokenToFrame --args=2000` measured 4.967 → 4.451 ms ready p95 and 11.406 → 10.536 ms total p95. Reuse held at 98.91%. These are single JVM runs per version with 585 measured pushes each, so the difference is not evidence of a repeatable speedup.

The largest shifts occurred when a newly added tab took over the panel and then reverted at finish, and when an unresolved form appeared above its status line. While auto-follow previews other tabs, the renderer holds the measured height of the first panel. Taller previews scroll. Selecting a tab or finishing the stream restores natural sizing. An accordion opens its newest section while streaming. If the user did not choose one, it opens the first section at finish, as the same answer rendered at once does. That accounts for 45 of the 48 px in 05.

Spec §4 rule 5 leaves a child that names a statement the stream has not defined yet out of its container, with no hole or skeleton, so the renderer shows none by default. A host can opt in with `OpenUIView.setHoldPendingSlots(true)`. A vertical `Stack` or `Card` then holds a quiet, non-interactive block in place of each such child, sized from what the source says so far, until the content renders or the stream finishes. In this sample the blocks appeared in every demo but changed no demo's movement, which is why they are off.

Charts reserve an empty plot box while waiting for samples and ignore incomplete one- and two-digit heights during streaming. Tables reserve the header band while waiting for columns. Neither shows a message the model did not write. Images keep the same box through loading and decoding. [StreamingGeometryTest](../openui-fx-components/src/test/java/dev/openuifx/components/StreamingGeometryTest.java) checks all seven budgets without pacing or window animations, including the final layout.

The clock starts immediately before the first push. After each flush, CSS and layout, the probe requests focus on a visible, enabled, focus-traversable control. It stops the clock when the focused control receives a JavaFX Robot Shift press. This measures keyboard delivery including stream pacing, without activating a button or changing the form. Window creation is excluded.

For each push and the final finish, the benchmark walks JavaFX controls including labels and skin controls. It excludes invisible or fully transparent subtrees and requires layout bounds to intersect the scene. It sums the absolute change in scene-space top Y for each control object present in consecutive samples. A group moving together contributes once per control. New, replaced and removed controls contribute no movement on that transition. These single-run measurements can vary with pulse timing and machine load.
