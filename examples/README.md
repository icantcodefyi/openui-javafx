# OPENUI/FX Playground

Interactive native JavaFX playground for streaming, inspecting, and testing OpenUI Lang views.

## Run

```bash
./gradlew :examples:run
```

## Monid tools

Press **`⌘5`** (`Ctrl+5`) to search Monid's data endpoints, fill in a form built from the one you pick, and run it. The price shows beside Run, and each run adds a receipt to the sidebar. Without `MONID_API_KEY` the sheet replays calls recorded from the real API. See [docs/monid.md](../docs/monid.md).

## Paste & stream

Try your own OpenUI Lang. Click **Paste & stream** in the sidebar or press **`⌘4`** (`Ctrl+4`), then type or paste into the source pane. It starts with a small example.

- **Render** draws the whole program at once.
- **Stream** feeds it to the renderer in chunks, the way a model sends it. Pick the chunk size (1 to 256 characters) and the rate (20 to 3200 characters per second). You can change both while it runs.
- **Stop** keeps the partial view. **Restart** streams again from the start.

Diagnostics appear under the source with line numbers. Click one to select its line. No API key is needed.

## Presentation mode (60-second demo reel)

Hides sidebar and toolbar chrome, locks speed to `1×`, and plays all seven demos in order with a brief pause between them for clean screen recording:

```bash
# Paper (light) theme
./gradlew :examples:run --args="--demo"

# Graphite (dark) theme
./gradlew :examples:run --args="--demo --dark"
```

You can also toggle presentation mode at any time inside the app with **`⌘P`** (`Ctrl+P` on Linux/Windows) or the **Present** toolbar button. Press **`Esc`** (or **`⌘P`**) to exit.

## Keyboard shortcuts

| Key | Action |
| --- | --- |
| `Space` | Play / pause replay |
| `.` | Step one chunk |
| `⌘R` / `Ctrl+R` | Restart active sheet or pasted stream |
| `⌘[` / `⌘]` | Previous / next sheet or component |
| `⌘P` / `Ctrl+P` | Toggle presentation mode (all seven demos) |
| `⌘1` / `⌘2` / `⌘3` / `⌘4` / `⌘5` | Switch Replay / Gallery / Live / Paste & stream / Monid tools |
| `⌘Enter` / `Ctrl+Enter` | Render pasted source |
| `⇧⌘Enter` / `Ctrl+Shift+Enter` | Stream or stop pasted source |
| `⌘K` / `Ctrl+K` | Search 82 components |
| `⌘D` / `Ctrl+D` | Toggle Paper / Graphite theme |
| `Esc` | Close settings, exit presentation mode or stop a pasted stream |

## Live LLM mode

Configure an OpenAI-compatible `/v1/chat/completions` endpoint in **Settings** or via environment variables:

```bash
export OPENAI_BASE_URL="https://api.openai.com/v1"   # or http://localhost:11434/v1 for Ollama
export OPENAI_API_KEY="sk-..."                       # optional for local servers
export OPENAI_MODEL="gpt-4o-mini"
./gradlew :examples:run
```

## Regenerate screenshots

```bash
./gradlew :examples:screenshots
```
