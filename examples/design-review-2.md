# Playground UX & Visual Teardown (Pass 2 — Independent Audit)

Independent audit of `examples` (`Playground.java`, `InstrumentStrip.java`, `SourceTape.java`, `Plot.java`, `LiveLog.java`, `SheetUI.java`, `playground.css`, `demos/*.openui`, `Screenshots.java`) against `docs/brand/BRAND.md` and the 1-minute Buildathon demo bar.

Evaluated across all eight rendered scenes (`docs/app-{replay,stream,gallery,live}-{light,dark}.png`) plus code-level walkthroughs of first launch, mid-stream, completion, scrubbing, gallery empty search, live without API key, live errors, live settings overlay, dark mode popups, and compact width (`< 1180 px`).

---

## P0 — Must fix (breaks first impression, demo impact, or correctness)

### P0.1 · Streaming moment is visually passive on the canvas
- **Where:** `app-stream-{light,dark}.png`, `Plot.java`, `StreamMeter.java`, `Playground.java`
- **Problem:** Mid-stream at 40 %, `SourceTape` highlights line 13 (`byRegion = TabItem("re▍`) with a vermilion border and tint, but the drafting canvas on the left gives **zero live indication** of which component is being plotted or that a pen is actively drawing. Worse, `StreamMeter` only triggers `plot.mount()` when `type.equals("Card")` — and Demo 01 has no `Card` until line 26 (`handover`), so the opening demo's first 80 % streams without a single mount rule animation.
- **Fix:** Track live mounted JavaFX nodes per OpenUI statement ID (`#id` suffix in `UINode.key()`) across `create`/`update` in `StreamMeter`. During active streaming, draw a crisp technical-drawing **plotter registration overlay** in `Plot` directly around the component currently being plotted (matching the vermilion line in `SourceTape`, falling back to its nearest mounted ancestor or most recently mounted/updated component): hairline corner brackets, a left-to-right 180 ms top pen rule on first mount (per `BRAND.md`), and a micro mono tag (`PLOTTING · <id>`) in vermilion. Remove it cleanly on completion.

### P0.2 · Stuck vermilion rule bar bleeds across Gallery and Live views
- **Where:** `app-gallery-{light,dark}.png`, `app-live-{light,dark}.png`, `Plot.java:55-58`, `Playground.java:244,334`
- **Problem:** `Plot.mount()` shows a full-width 2 px vermilion bar at the top edge of `Plot` and starts a 180 ms `ScaleTransition`. In `inspect()` (Gallery) this bar is triggered synchronously, never finishes before snapshot, and **remains stuck visible across both Gallery and Live** (since `switchMode()` never resets `Plot`). In `app-live-{light,dark}.png` it reads as an unexplained bright orange divider above "Session log".
- **Fix:** Replace the global viewport bar with per-component pen-plotter registration in `Plot` that is strictly scoped to active streaming and explicitly cleared on `switchMode()`, completion, and Gallery static inspection.

### P0.3 · Source panel wraps almost every line awkwardly with no hanging indent
- **Where:** `app-replay-{light,dark}.png`, `app-stream-{light,dark}.png`, `SourceTape.java`, `demos/*.openui`
- **Problem:** At 1380 px, `SourceTape` gets ~330 px of text width (~45 mono chars). Nearly every line in `01-ops-dashboard.openui` (lines 1, 4–10, 14, 16, 18–20) wraps jaggedly to 2–3 lines flush against the gutter with zero indentation, and line 20 (`"number")`) is sliced in half at the bottom edge. Code looks cramped and amateurish in a side-by-side demo video.
- **Fix:**
  1. Disable destructive forced wrapping by default in `SourceTape` (enable clean horizontal scrolling with a `Wrap` toggle button in the Source header), tighten mono size to `11.5 px` and gutter to `28 px` with tabular alignment, and show `LINE 13 / 33 · byRegion` in the footer during streaming.
  2. Format all six bundled `demos/*.openui` files cleanly (≤ 54 chars per line where idiomatic) so at standard launch width (`1380 × 860`) every demo reads cleanly with **zero wrapping and zero horizontal clipping**.

### P0.4 · Opaque instrument readouts (`PASS 146`) and inconsistent label typography
- **Where:** `InstrumentStrip.java`, `SheetUI.java:20`, `app-replay-{light,dark}.png`
- **Problem:**
  - `PASS 146` means nothing to a judge (sounds like 146 passing tests, not 146 incremental reconciliation frames).
  - `REUSED 797` and `RECREATED 4` are the strongest proof of in-place reconciliation, yet don't surface the punchline ratio (`99.5%` in-place reuse).
  - `TOK/S` is not letter-spaced (`SheetUI.label()` only tracks strings matching `[A-Z ]+`, skipping `/`), so `TOK/S` sits at a different visual width/rhythm than `FIRST PAINT`, `STATEMENTS`, `REUSED`, `RECREATED`, `PASS`. The same bug breaks `PLOT /` vs `COMPLETE` and `COMPONENTS / 82`.
  - Title block prints `OPENUI / JAVAFX` (violating `BRAND.md`: wordmark is `OPENUI/FX` with vermilion slash) and `2026-12-12` (dead boilerplate date) instead of the active sheet identity.
- **Fix:**
  - Clarify every readout while keeping metrics 100 % real:
    - `TOK/S` (with hairline baseline axis on the sparkline)
    - `FIRST PAINT`
    - `STATEMENTS`
    - `REUSED` (with subtle mono reuse percentage when active, e.g. `797  99%`)
    - `RECREATED`
    - `FRAMES` (replaces `PASS`; tooltip explains incremental root reconciliation commits)
  - Make `SheetUI.label()` apply uniform micro tracking across uppercase legends containing `/`, `·`, digits, or hyphens (and expose a clean tracked-legend helper for dynamic labels).
  - Update the title block to use the authentic `OPENUI/FX` (vermilion `/`), active sheet number + name (`01/06 · CLOUD OPS`), and playback speed (`SPEED 1×` in Replay, `STATIC 1:1` in Gallery, model name in Live).

### P0.5 · Broken edge states: `@ToAssistant` destroys Replay scrubber, scrubbing to 0 freezes transport, and Live SSE `clean()` can throw `StringIndexOutOfBoundsException`
- **Where:** `Playground.java:314-318,365-376`, `LiveLog.java:203-209`
- **Problem:**
  1. Clicking any `@ToAssistant` control in Replay calls `center.setBottom(notice)`, **permanently overwriting the `TAPE` scrubber bar** with no dismiss button.
  2. Dragging the `TapePosition` slider back to `0.0` resets `cursor = 0` but skips `advance(0)` and never calls `transport()`, leaving the header stuck on `COMPLETE` and `100%`.
  3. In `LiveLog.drain()`, `next.substring(source.length())` assumes `clean(raw)` is strictly monotonic; if trailing markdown fence stripping shrinks `next` below `source.length()`, it throws `StringIndexOutOfBoundsException`.
- **Fix:** Show assistant notices in a dismissible banner stacked cleanly above (or overlaid on) the transport bar without replacing `TAPE`; always call `transport()` in `seek()`; guard delta slicing in `LiveLog.drain()`.

---

## P1 — High impact (brand fidelity, hierarchy, usability across all modes)

### P1.1 · Header transport feels like generic web buttons, not a technical instrument
- **Where:** `Playground.java:297,392-402`, `app-replay-{light,dark}.png`, `app-stream-{light,dark}.png`
- **Problem:**
  - Left header `PLOT / COMPLETE` shows `COMPLETE` in vermilion (`.signal`) even after streaming finishes, competing with the vermilion `Play` button.
  - At 100 %, `Play` (vermilion primary) and `Restart` (secondary) perform the **exact same action** (`restart()`), confusing the user.
  - Status is plain text instead of `BRAND.md`'s written instrument bracket format (`● [ STREAMING ]`, `○ [ COMPLETE ]`, `‖ [ PAUSED ]`).
  - Header omits the active sheet name (`01 · Cloud operations`), so the canvas header doesn't stand on its own when presenting or hiding the sidebar.
  - Buttons use bare words (`Play`, `Step`, `Restart`) with no hairline vector instrument glyphs and muddy disabled contrast for `Step` in dark mode.
- **Fix:** Show active sheet index + title (`01  Cloud operations`) paired with a brand-faithful status readout (`● [ STREAMING ]` in vermilion only while actively streaming; `‖ [ PAUSED ]` in ochre; `○ [ COMPLETE ]` in muted ink). Give transport buttons crisp 1.5 px drawn vector glyphs (`Play`/`Pause`/`Replay`, `Step`, `Reset`), relabel `Play` → `Replay` at 100 % (and disable redundant `Reset` or keep `Reset` for mid-stream seek-to-0 while primary is `Pause`/`Play`/`Replay`), and add a `Present` (`⌘P`) affordance for recording the demo video.

### P1.2 · Double vermilion active bars and ragged shortcuts in the left sidebar
- **Where:** `Playground.java:119-169`, `playground.css:69-85`, `app-replay-{light,dark}.png`, `app-gallery-{light,dark}.png`
- **Problem:**
  - Both the active Mode (`Replay ⌘1`) and the active Demo (`01 Cloud operations`) use the exact same vermilion border + peach fill (`-selection`), violating `BRAND.md`'s "vermilion is used once per view" rule and flattening primary vs secondary navigation hierarchy.
  - Shortcuts (`⌘1`, `⌘2`, `⌘3`, `⌘K`, `⌘D`) sit 16 px after variable-length labels instead of aligning flush-right, producing a ragged staircase.
  - Below `06 Workstations` (Replay) and `IDLE` (Live), **300–430 px of dead empty space** separates the index from an unbordered floating `Find component ⌘K` button.
- **Fix:**
  - Style active Mode (`Replay` / `Gallery` / `Live`) with an architectural **ink** left bar + subtle paper surface, reserving the **vermilion** pen bar strictly for the active sheet (`01 Cloud operations`) or selected component (`BarChart`).
  - Right-align all keyboard shortcut badges cleanly in a dedicated right column inside every sidebar button.
  - Fill the lower sidebar intentionally without clutter: in Replay, show a quiet hairline-separated **SHORTCUTS** instrument keymap (`Space`, `→` step, `⌘R`, `⌘P`, `⌘K`, `⌘D`) so judges immediately discover every control; in Live, show the actual endpoint host, key state (`[ KEY SET ]` vs `[ NO API KEY ]`), a direct `Configure…` action, and env-var reference. Anchor `Find component ⌘K` with a crisp hairline top rule above `Graphite ⌘D`.

### P1.3 · Unstyled JavaFX Modena popups (`1× ▾` speed menu and all tooltips)
- **Where:** `playground.css` (missing `.context-menu`, `.menu-item`, `.tooltip`)
- **Problem:** In Graphite dark mode, clicking `1× ▾` opens a blinding default white rounded JavaFX popup, and hovering any readout/button shows a glossy drop-shadowed Modena tooltip — directly violating `BRAND.md` ("Corners 0-2 px. Hairline 1 px rules instead of shadows. No gradients, glow or emoji.").
- **Fix:** Style `.context-menu`, `.menu-item`, and `.tooltip` in both Paper and Graphite themes with 0 px corners, 1 px `-rule` / `-ink` hairline borders, flat surfaces, and IBM Plex Mono/Sans typography.

### P1.4 · Live mode empty state, no-API-key UX, error UX, and settings overlay polish
- **Where:** `LiveLog.java`, `Plot.java:42-49`, `app-live-{light,dark}.png`
- **Problem:**
  - `IDLE` is colored vermilion (`.signal`), implying active streaming when idle.
  - Default endpoint `https://api.openai.com/v1` with `No API key` gives no clear warning before clicking `Send`, guaranteeing a 401 on first try.
  - `Clear` and `Send` stay enabled when there is nothing to clear or send.
  - Errors render as a bare red `Label` with no framed callout or quick `Open Settings` action.
  - The Settings overlay (`Plot.settings()`) sits flush against the top-right corner with no margin or scrim, colliding with the `+` registration tick.
  - Empty state offers only 1 example prompt and leaves the right Source pane blank (`No source yet`) without context.
- **Fix:** Show actual endpoint host and `[ NO API KEY ]` warning in Connection + empty state with an immediate `Configure endpoint` button alongside 2–3 clickable example prompts (including an Ollama local tip); color `IDLE` muted and `STREAMING` vermilion; disable `Clear` when log is empty and `Send` when input is blank; frame errors in a hairline error block with a `Settings` action; inset the Settings panel 16 px inside a subtle translucent scrim.

### P1.5 · Gallery empty-search state and component browsing
- **Where:** `Playground.java:171-187,325-335`
- **Problem:** Searching a non-matching term renders a bare `Label("Try a shorter component name.")` floating on an empty dot grid with no query echo and no `Clear filter` button. The toolbar label `COMPONENT` wastes space instead of showing index position or navigation (`Prev` / `Next`).
- **Fix:** Render a framed technical empty state (`NO MATCH FOR "<query>"` + `Clear filter` button), add a quick clear action when search has text, and show `04 / 82` with `‹` / `›` stepping controls in the Gallery toolbar.

---

## P2 — Craft & visual polish

### P2.1 · Scrollbar arrows and registration crosshair collisions
- **Where:** `app-replay-{light,dark}.png`, `playground.css:103-108`, `Plot.java:79-85`
- **Problem:** Default JavaFX scrollbar increment/decrement arrows appear as tiny unstyled triangles right beside the top-right and bottom-right `+` registration crosshairs; the bottom-left `+` slightly overlaps scrolled content borders.
- **Fix:** Hide `.scroll-bar .increment-button` / `.decrement-button` (zero padding/size) so scrollbars read as clean hairline drafting thumbs, and inset plot content slightly from the corner ticks.

### P2.2 · Tape scrubber polish and keyboard stepping
- **Where:** `TapePosition.java`, `Playground.java:195-216`
- **Problem:** The graduated tape has no filled progress bar behind the vermilion thumb (harder to read progress at a glance in video) and no keyboard shortcut for single-step (`Right` / `.`) or switching sheets (`⌘[`, `⌘]` or `Alt+1..6`).
- **Fix:** Draw a subtle ink progress fill on the tape track from `0` to the vermilion thumb, and add `.` / `Shift+Space` or `Right` (when not in text input) for stepping and `⌘]` / `⌘[` for next/previous demo sheet.

### P2.3 · Compact width (`< 1180 px`) and `Screenshots` gradle property forwarding
- **Where:** `examples/build.gradle.kts`, `playground.css:145-152`, `InstrumentStrip.java:33-34`
- **Problem:** `examples/build.gradle.kts` didn't forward `-Dsheet.width` / `-Dsheet.height` to the forked `Screenshots` JVM, making compact verification harder. At `960 × 620`, `InstrumentStrip` cells + title block (`minWidth 254`) are tight against 960 px.
- **Fix:** Forward `sheet.width` and `sheet.height` system properties in `examples/build.gradle.kts`, tune compact title-block/cell minimums and toolbar spacing so `960 × 620` has zero clipping or overflow.

### P2.4 · Demo presentation mode (`--demo` / `⌘P`) for 60-second video recording
- **Where:** `Playground.java`, `examples/README.md` (new)
- **Problem:** Recording a clean 60-second competition video requires manually clicking through sheets 01→06 while sidebar/transport clutter eats screen space.
- **Fix:** Add `--demo` launch argument and `⌘P` (`Ctrl+P`) toggle that enters Presentation Mode: hides the left sidebar and extra toolbar noise, keeps the clean plotting canvas + live source tape + bottom instrument strip + a minimal top strip (`OPENUI/FX · 01/06 Cloud operations · [ STREAMING ] · ESC to exit`), forces `1×` speed, and auto-advances sheets `01 → 06` with a brief hold between sheets (~1.8 s) so the entire 6-sheet showcase plays cleanly in ~60 s. Document usage concisely in `examples/README.md`.
