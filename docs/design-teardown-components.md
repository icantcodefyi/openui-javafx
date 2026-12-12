# OPENUI/FX component review

Baseline `c748f35` · JDK 17 · JavaFX 21.0.6 · macOS

The strong parts are the plotted lines, numbered captions and the brackets around status text. You can recognize the renderer from a crop of the latency plot. Crop out the chrome around the alerts and you get the same four tinted stripes as any dashboard template. The most damaging mistakes are in the evidence offered to a judge.

I inspected the ten component sheets, sixteen demo captures and both versions of the five README plates at 1200 px and at reduced width. I checked JavaFX selectors, data normalization, schema signatures and JUnit XML separately. The sheets sample compositions and states. The parameterized render test covers the full registry.

## P0 · Correct the evidence

- **The test total is stale.** The coverage plates and alt text say 239. The baseline build reports 246 tests (143 core, 92 components, 11 examples), zero failed or skipped. The first gallery sheet even calls all 239 “conformance checks”. The fixture suites have 59 program/validation and 12 interaction cases. A “calibration certificate” suggests someone certified this. Label the result as a local build and identify the suites.
- **The streaming plate teaches invalid standard-library calls.** `Text("He…")` puts the string in the variant slot. `Form([f1])` skips the name and action group. `Input("city", $city)` puts a binding in the placeholder slot. Draw a stream a developer can actually push and test the intermediate frames. The README’s first code sample also depends on undefined callbacks, tools and a delta.
- **“Positional prop parity” has no supporting test.** The coverage test compares name sets. The render test calls create and update with the same sample. Some names represent data, including Series and Point. Level 2 uses fixture renderers. Give each check its actual scope.

## P1 · Make data and actions readable

- **The dark bars are still Modena.** The radius was reset but the gradient was left intact. In the two-region replay the bars fill nearly the entire plot. On the workstation sheet there are 20 major labels plus a picket fence of minor marks. Use flat fills, breathing room between groups and legible major ticks. Let the reader recover an exact bar value without estimating between gridlines. The scatter plot spends its lower half on empty space.
- **A series name can produce a blank plot.** Before values arrive the renderer accepts an empty series as data. A one-sample area has no marker. A table with no columns leaves only its frame. Show a compact, explicit waiting state until the first usable value and distinguish a finished empty result. Do not dim editable fields during the stream.
- **Small text fails contrast.** Relative luminance gives 3.89:1 for paper on vermilion and 3.09:1 on dark-theme vermilion. The stacked bar picks both. Paper on ochre is 3.46:1. The warning tag is 4.22:1 even on the lightest surface. Separate text ink from signal strokes and measure the better foreground for each segment. Restore graphite secondary ink to `#A8A499`.
- **Focus and selection compete.** The form sheet spends red on chips, selected cards, radio, switch, slider value and errors simultaneously. Dark control outlines almost disappear. The secondary button changes padding on hover, including icon buttons. Keep selection in ink, reserve the pen for focus, and keep button dimensions fixed.
- **Callouts read like a template.** Each message has three severity cues and a thick stripe. In a long warning the icon floats halfway down the paragraph. Align it to the first line. Give a text-only warning a written severity and keep the rule thin.
- **The quick start hides the first useful action.** The asset inventory under the screenshot reads like a handoff note. “Any” compatible server and “only prerequisite” overpromise. Lead with a reproducible replay, explain display requirements and link to the actual integration points.

## P2 · Finish the sheets

- The interaction matrix touches its frame. The typography panel has two adjacent separators. The stacked strip inherits the height of its scatter neighbor and leaves half a panel blank. The gallery describes its own “clean” writing and “zero” defects instead of showing real data.
- At GitHub width the pipeline and timeline use tiny type for the only explanation of several actions. Drop redundant slogans, raise type sizes and give the live example a text equivalent. Keep the registration marks and title blocks.
- The gallery’s missing-image examples deliberately use empty sources. Distinguish unavailable images from real pictures and avoid repeating captions. App navigation, live settings and the source editor belong to the separate shell review.

## Verification

Run `./gradlew :openui-fx-components:test :examples:screenshots build`. Inspect `openui-fx-components/build/gallery` and `docs/*.png`. Render each SVG with `rsvg-convert -w 1200`. Sum the tests, errors, failures and skipped attributes on the suite roots under `*/build/test-results/test/TEST-*.xml`. The baseline counts above refer to the original revision.

## Results after the fixes

- Round 1 removed the bar gradients and minor tick clutter, added value labels and exposed a sizing problem. At gallery width, horizontal bars were too thin for their labels.
- Round 2 reduced the horizontal gap. All five regional values fit. The state sheet exposed a numeric column header wrapping at a normal width, which prompted a wider minimum for numeric columns.
- Round 3 added a finished-empty chart and table next to each other. The chart took nearly the whole row. Giving the table the same growth priority restored the balance in the final render. The short stacked strip now has its underlying counts directly below it.
- The final build ran 251 tests across nine suites. All passed. Five new tests exercise the README stream, the first usable area sample, table loading states, control geometry and flat bar fills. Both README Java blocks compiled with JDK 17. The light and dark catalog listings match the 82 registry names.
- Dark ink on the two vermilion segment fills measures 4.51:1 and 5.66:1. On ochre it measures 5.06:1. A value label hides when its measured bounds exceed a bar. Very small bars still require reading the scale. These checks cover the bundled palettes and sampled states on macOS. Custom themes and other platforms need separate visual checks.
