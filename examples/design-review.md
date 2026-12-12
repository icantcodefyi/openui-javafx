# Playground design review

## Before

Eight off-screen scenes at 1380 × 860, covering the same four states in light and dark.

- **P1 · The wrong thing wins.** A navy slab of unhighlighted source on the left takes the first glance. The actual demo starts flush against a divider two toolbars down. “Error Rate” sits alone on a second row. The chart barely makes it into frame.
- **P1 · The replay lies about its state.** At 100% the header says “Done”, the button still says “Pause” and the footer says “Streaming”. “Speed” has no units. A judge has no way to tell if controls survive a frame or if a new tree replaces them.
- **P1 · The gallery advertises itself.** The first screen spends three cards claiming coverage, 60 fps and native rendering. Nothing measures that frame rate. Finding a particular control means guessing its category, scrolling and then hunting through the entire program.
- **P1 · Live looks broken.** Two empty rectangles fill almost the entire window. The prompt is squeezed beneath endpoint settings in the small pane. Switching from replay can leave the old result on screen. An action can replace the only visible turn.
- **P2 · Details fight the platform.** Near-black text on the dark toolbar, a bright default scrollbar, a tab strip, badges, pills and button variants all compete. The launch behavior and real controls are worth keeping.

A first-time judge should see the plot develop before reading anything. A returning developer should be able to stop at a specific chunk, identify the active statement, then find and copy an isolated example. Use those tasks to check every pass.

## Pass 1 · Sheet hierarchy

The plot now reads first, with the active statement beside it. At 40% there is a complete two-series chart and an explanation of the spike. But the old graph persists under blank Gallery and Live metrics. The tape has no scale. Gallery repeats the search action at the foot of the index. Clear the trace explicitly, graduate the tape, give the readouts stable widths and remove the duplicate action.

## Pass 2 · Integrated themes

The first pass with Plex exposed a clipped “FIRST PAI…” label. Hair spaces in the mono face consume a full character. The virtualized list kept its old colors after the rest of the scene switched to graphite. A theme change during capture also introduced extra renderer updates. Use explicit tracking on static labels, refresh virtual cells and run each theme independently. At compact widths reduce margins before sacrificing the source pane.

## Pass 3 · Virtualized rows and narrow windows

A refresh alone left a light rectangle in the graphite gallery. The list skin creates cells outside the normal lookup path. Give the list its own theme state. Put the Live settings overlay in the scene so it shares the sheet palette, closes on Escape and can be exercised without a window. Check the next pass at 960 × 620 as well as launch size.

## Pass 4 · Compact transport

The 960 × 620 run confirmed the graphite cell fix. The sparkline crossed the first rule by six pixels with a two-digit rate and would get worse at 4×. Scale its x coordinates to the actual remaining cell width. A long string also drove the short-window rate nearly to zero. Use a trailing second of lexical tokens and freeze the average at completion. Require a positive root layout height before reporting first paint.

## Pass 5 · Opening frame and exports

The integrated component theme fixed the dim chart. The outer card around the opening plot still pushed all four service rows out of view when the last tab mounted. A single Stack now lays out the header, chart, annotation and tabs directly. The table fits at launch size. Standalone exports were capturing the query defaults. Snapshot one FX turn later so the session notebook has answered.

## Reading the instrument

- TOK/S counts OpenUI lexer tokens, excluding newlines and EOF. The trace samples the trailing second about eight times per second. The final value is the overall average over active elapsed time. A quoted string is a single token. Replay speed controls delivery, so this is not a renderer benchmark.
- FIRST PAINT uses the first post-layout observation of a positive-height rendered root. It includes time waiting for enough input to draw. It cannot measure when the physical display presents that frame.
- STATEMENTS shows parsed statements excluding an incomplete tail, over the known total. Replay can pre-parse its complete source. Live can only include known unresolved references and the partial tail in its denominator.
- REUSED counts successful in-place component updates. RECREATED counts calls to create at a key previously mounted in this message, including tab remounts. PASS counts successful root renders. These numbers include user- and tool-triggered reconciliations. They exclude internal JavaFX skin nodes.
