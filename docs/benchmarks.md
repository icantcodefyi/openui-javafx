# Token to frame on JavaFX

For the 200-statement fleet report, a 64-character push took **0.561 ms p95 through reconciliation**, **3.406 ms p95 through layout** and **17.015 ms p95 through the software snapshot**. On the same machine the previous implementation took 5.201, 13.365 and 27.048 ms respectively.

## Reproduce

Use a full JDK 17 with the HotSpot allocation counters. From the repository root run

```sh
./gradlew :benchmarks:tokenToFrame --console=plain
```

The baseline used commit `be3f56a` and the optimized run used `4369e10`. Both used this command in separate JVMs with profiling off. For a separate Java Flight Recorder profile add `-Pprofile` and inspect `benchmarks/build/frames.jfr`. The [older streaming report](streaming-report.md) uses a different harness that runs CSS and layout only on the first mount.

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

The six [demos](../examples/src/main/resources/dev/openuifx/examples/demos) stream in 16 UTF-16 code units per push. Each [fleet report](../benchmarks/src/main/java/dev/openuifx/benchmarks/StreamingBenchmark.java) includes a header, two-series line chart, 100-row four-column table (10 rows per page), service cards with headings and body text, and a bound form. The reports have 62, 162, 295 and 662 service cards respectively. An extra note brings the third report to exactly 900 statements. Chunk size doubles from 64 to 512 to keep each report near 200 pushes. Both statement count and chunk size change across rows.

One complete warmup stream precedes three measured streams per workload. Each starts with an empty view and an untimed blank snapshot. The harness checks the received source and mounted content after each stream, then finalizes the last stream and checks diagnostics outside the push timings. Samples include early, partially resolved prefixes as well as late updates. Results describe the entire stream, including its cheaper early frames.

Each timing cell gives **p50 / p95 / max in milliseconds** over all measured pushes using nearest ranks. Ready and total use elapsed times for each push, so their percentiles need not equal sums of phase percentiles. KiB/push is mean Java heap allocation on the FX thread via `ThreadMXBean`, excluding native memory and other threads. Reuse counts successful component updates divided by creates plus successful updates. Internal controls such as table cells and chart points do not enter that ratio.

## After

| Program | Chars | Chunk | Pushes | Core | CSS + layout | Ready | Snapshot | Total | KiB/push | Reuse |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01-ops-dashboard | 1663 | 16 | 312 | 0.429 / 1.092 / 2.812 | 0.827 / 2.213 / 3.413 | 1.313 / 3.167 / 5.776 | 6.591 / 8.227 / 10.381 | 8.067 / 10.733 / 13.708 | 578.8 | 97.35% |
| 02-flight-booking | 1554 | 16 | 294 | 0.256 / 0.736 / 2.278 | 0.550 / 1.238 / 5.640 | 0.813 / 1.942 / 6.721 | 6.047 / 7.602 / 10.015 | 7.061 / 8.846 / 14.996 | 627.5 | 96.56% |
| 03-trip-itinerary | 1646 | 16 | 309 | 0.403 / 1.037 / 1.679 | 0.662 / 1.964 / 6.169 | 1.019 / 2.784 / 6.951 | 5.621 / 10.155 / 51.205 | 6.791 / 12.603 / 55.837 | 917.7 | 97.52% |
| 04-analytics-report | 1394 | 16 | 264 | 0.191 / 0.535 / 0.882 | 0.457 / 1.084 / 3.267 | 0.630 / 1.569 / 3.871 | 7.915 / 9.112 / 11.012 | 8.444 / 10.439 / 14.217 | 642.7 | 97.23% |
| 05-settings-panel | 1617 | 16 | 306 | 0.200 / 0.603 / 3.598 | 0.523 / 1.349 / 3.756 | 0.724 / 1.943 / 7.354 | 5.791 / 8.398 / 13.965 | 6.532 / 10.262 / 21.319 | 961.9 | 97.91% |
| 06-product-catalog | 1500 | 16 | 282 | 0.283 / 0.629 / 1.356 | 0.723 / 1.902 / 6.799 | 1.016 / 2.393 / 7.249 | 6.381 / 8.411 / 15.875 | 7.521 / 10.270 / 16.233 | 1164.8 | 96.82% |
| fleet-200 | 12258 | 64 | 576 | 0.222 / 0.561 / 1.772 | 1.175 / 2.895 / 4.986 | 1.387 / 3.406 / 5.458 | 9.089 / 13.637 / 15.734 | 10.547 / 17.015 / 19.441 | 2309.7 | 98.55% |
| fleet-500 | 26529 | 128 | 624 | 0.637 / 1.112 / 2.636 | 3.304 / 7.008 / 9.426 | 3.911 / 8.171 / 10.845 | 14.526 / 23.149 / 26.525 | 18.459 / 31.239 / 35.548 | 5370.5 | 98.88% |
| fleet-900 | 45979 | 256 | 540 | 1.028 / 1.862 / 6.120 | 5.673 / 12.055 / 14.960 | 6.653 / 13.789 / 21.080 | 21.552 / 36.711 / 46.815 | 28.309 / 50.293 / 67.895 | 9558.4 | 98.77% |
| fleet-2000 | 99618 | 512 | 585 | 2.149 / 5.206 / 13.528 | 13.788 / 32.065 / 79.522 | 15.928 / 37.517 / 83.755 | 39.748 / 80.394 / 128.761 | 55.984 / 116.442 / 206.099 | 20826.2 | 98.91% |

## Before

| Program | Chars | Chunk | Pushes | Core | CSS + layout | Ready | Snapshot | Total | KiB/push | Reuse |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01-ops-dashboard | 1663 | 16 | 312 | 0.673 / 1.441 / 3.258 | 0.954 / 2.240 / 3.623 | 1.764 / 3.659 / 6.555 | 6.287 / 8.078 / 13.590 | 8.073 / 11.490 / 20.145 | 1668.4 | 97.35% |
| 02-flight-booking | 1554 | 16 | 294 | 0.494 / 0.987 / 1.514 | 0.854 / 1.692 / 3.412 | 1.371 / 2.842 / 4.636 | 5.713 / 7.320 / 8.640 | 7.321 / 9.990 / 12.202 | 1765.8 | 96.56% |
| 03-trip-itinerary | 1646 | 16 | 309 | 0.275 / 1.022 / 1.911 | 0.427 / 1.529 / 2.661 | 0.703 / 2.608 / 3.505 | 4.945 / 7.607 / 8.909 | 5.685 / 10.144 / 11.581 | 1665.9 | 97.52% |
| 04-analytics-report | 1394 | 16 | 264 | 0.649 / 1.347 / 2.215 | 0.831 / 1.966 / 2.902 | 1.515 / 3.563 / 4.165 | 7.887 / 8.538 / 10.403 | 9.554 / 11.747 / 13.943 | 2209.2 | 97.23% |
| 05-settings-panel | 1617 | 16 | 306 | 0.540 / 1.067 / 1.963 | 0.991 / 1.837 / 2.978 | 1.532 / 2.917 / 3.917 | 5.642 / 7.805 / 9.478 | 7.244 / 10.756 / 13.099 | 2397.0 | 97.91% |
| 06-product-catalog | 1500 | 16 | 282 | 0.517 / 0.790 / 2.527 | 1.101 / 1.703 / 3.075 | 1.618 / 3.069 / 5.209 | 5.988 / 7.528 / 8.181 | 7.560 / 9.841 / 13.390 | 2405.3 | 96.82% |
| fleet-200 | 12258 | 64 | 576 | 1.918 / 5.201 / 9.311 | 3.550 / 8.152 / 11.263 | 5.481 / 13.365 / 20.575 | 9.274 / 13.701 / 26.390 | 14.895 / 27.048 / 39.853 | 8571.6 | 98.55% |
| fleet-500 | 26529 | 128 | 624 | 5.732 / 17.107 / 28.384 | 8.081 / 18.901 / 32.993 | 14.011 / 35.825 / 54.395 | 14.273 / 23.020 / 26.018 | 28.037 / 59.116 / 77.377 | 17951.1 | 98.88% |
| fleet-900 | 45979 | 256 | 540 | 13.905 / 39.980 / 44.966 | 16.042 / 36.432 / 51.537 | 30.001 / 76.181 / 87.562 | 21.596 / 38.787 / 43.477 | 51.999 / 115.543 / 127.965 | 30337.8 | 98.77% |
| fleet-2000 | 99618 | 512 | 585 | 45.668 / 142.095 / 166.424 | 38.686 / 92.489 / 110.752 | 83.803 / 232.888 / 267.706 | 39.787 / 77.039 / 95.332 | 123.162 / 310.790 / 346.214 | 64045.8 | 98.91% |

## Where the time went

A separate Java Flight Recorder sample showed repeated CSS work when the active variant class was removed and added again. Appending a child also detached existing siblings from the scene through `setAll`. Table updates rebuilt the grid and category charts replaced all series even when the data stayed the same.

The renderer now keeps the active style class, requests layout for the card's corner overlay, and only changes the tail of the child list when the prefix matches. It keeps unchanged chart series and visible scalar table cells. Component-valued cells still go through reconciliation. The parser already processes deltas incrementally.

For a separate visual check, we compared CRC32 checksums of the 960 × 720 BGRA pixels after every push and finalization in one stream of each demo and the 200-statement report. All 788 checksums matched the baseline. The [component tests](../openui-fx-components/src/test/java/dev/openuifx/components/ComponentBehaviorTest.java) also compare streaming card geometry with a forced CSS refresh and cover scene attachment, chart updates and pagination.

At 200 statements, mean FX-thread allocation fell from 8,572 to 2,310 KiB per push while component reuse held at 98.55%. At 2,000 statements, total p95 fell from 310.790 to 116.442 ms. Small workloads varied. The trip itinerary and product catalog had higher snapshot-inclusive p95 after the changes. The table includes those regressions and all observed maxima. A single pair of JVM runs cannot separate small differences from machine load or JIT and GC effects.

## Other projects’ published results

Each row reports the project’s own published measurements on its own hardware and workloads. Update schedules and timing boundaries differ. These figures provide context only. They cannot establish a controlled speed ranking. For main-thread comparisons, the closest OPENUI/FX measurement is **Core**, which includes JavaFX node reconciliation. **Total** also pays for a software snapshot on every push.

| Project | Workload and measurement | Published result |
| --- | --- | --- |
| [OPENUI/FX](#after) | Fleet, all pushes, core through JavaFX reconciliation | 200 statements at 0.222 ms p50 and 0.561 ms p95, 2,000 at 2.149 ms p50 |
| [openui-godot](https://github.com/yigitcankzl/openui-godot) | [40 sampled 12-character updates](https://github.com/yigitcankzl/openui-godot/blob/master/docs/BENCH.md#streaming-frame-work), including parse, evaluation, reconciliation and placeholders on a Ryzen 9 7940HS | 200 statements at 4.14 ms p50 and 5.03 ms p95, 2,000 at 47.36 ms p50 |
| [openui-gtk](https://github.com/yigitcankzl/openui-gtk) | [Frame cost](https://github.com/yigitcankzl/openui-gtk/blob/main/docs/BENCH.md#frame-cost-020) through GTK calls around 900 statements, 64-byte chunks, coalesced updates on shared Linux under Xvfb | Flat, nested, form and table workloads at 11–29 ms median and 64–75 ms p95. Chart workload at 81 ms median and 115 ms p95 |
| [openUI.WPF](https://github.com/Nandan-D14/openUI.WPF) | [501 native controls](https://github.com/Nandan-D14/openUI.WPF#verified-benchmarks--test-suite), reactive changes and a separate 200-character streaming test | Under 11 ms incremental update, 96.9% control reuse in streaming |
| [openui-qt](https://github.com/0xNoramiya/openui-qt) | [Core benchmarks](https://github.com/0xNoramiya/openui-qt/blob/main/docs/STREAMING.md#benchmarks) on a Ryzen 5 6600H, four-character chunks, excluding Qt rendering | Parser means of 25.1 µs for a dashboard and 1.238 ms for about 500 statements. Including evaluation and state, 37.2 µs and 1.439 ms respectively |
