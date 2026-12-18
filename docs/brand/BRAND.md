# OPENUI/FX brand sheet

## Idea

The renderer plots interfaces the way a pen plotter draws a sheet: line by line, as the
answer arrives. Everything in the identity comes from technical drawing and lab instruments:
paper, ink, hairline rules, a title block, and one signal colour for the pen.

## Mark

Two nested frames. The outer frame is a finished component; the inner one is still being
drawn, and the vermilion stroke ending in a dot is the pen. It is a component tree, mid-stream.

| File | Use |
| --- | --- |
| `mark-ink.svg` / `mark-light-ink.svg` | Transparent mark for light / dark backgrounds |
| `mark-paper.svg` / `mark-graphite.svg` | Mark on its own sheet |
| `icon.svg`, `icons/icon-*.png`, `icons/openui-fx.icns` | App and window icon (no registration ticks; reads at 16 px) |
| `lockup-light.svg` / `lockup-dark.svg` | Mark + wordmark, transparent |
| `social-preview.png` | GitHub social preview, 1280 x 640 |

Keep clear space of one frame-stroke width x 4 around the mark. Do not rotate it, round its
corners, add shadows, or recolour the pen stroke.

## Wordmark

`OPENUI/FX` set in IBM Plex Mono SemiBold, tracked +1.5. The slash is the only part in
vermilion. The repository and package keep the plain name `openui-javafx`.

## Colour

| Token | Paper (light) | Graphite (dark) |
| --- | --- | --- |
| background | `#F3F0E8` | `#141413` |
| surface | `#FBF9F4` | `#1C1C1A` |
| ink | `#1A1A18` | `#ECE8DE` |
| secondary ink | `#5C5A54` | `#A8A499` |
| rule | `#CFCABD` | `#3A3934` |
| pen (accent) | `#E0482C` | `#F0603F` |
| ok / warn / error | `#2F7D4F` / `#B7791F` / `#C2362B` | lighter equivalents, AA on graphite |

Vermilion is used once per view: the active item, the primary action, the focus rule, or the
thing currently streaming. Never as a background fill for large areas.

## Type

- IBM Plex Sans for reading text.
- IBM Plex Mono for numbers, code, labels, table numerics and axis ticks.
- Micro-labels: Plex Mono, uppercase, 10-11 px, tracked +2. Example: the playground's `[ STREAMING ]`.

## Drawing rules

- Corners 0-2 px. Hairline 1 px rules instead of shadows. No gradients, glow or emoji.
- 8 px grid.
- Charts look pen-plotted: 1.5 px lines, hollow square markers, dotted gridlines.
- In the examples app, status is written, not painted: `[ HEALTHY ]` with a small dot, not a coloured pill.
- The renderer adds no words to what the model wrote: no figure captions, no `[ WARNING ]` tags. A callout's
  variant shows as its border and title colour, and screen readers hear it as the role description.
- Motion: a newly mounted component draws its top rule left to right (about 180 ms). Existing
  components never re-animate.

## Voice

Write like the engineer who built it. Short, specific, checkable. Numbers over adjectives.
No "seamless", "blazing", "powerful", "unlock", "elevate".
