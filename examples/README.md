# OPENUI/FX Playground

Interactive native JavaFX playground for streaming, inspecting, and testing OpenUI Lang views.

## Run

```bash
./gradlew :examples:run
```

## Presentation mode (60-second demo reel)

Hides sidebar and toolbar chrome, locks speed to `1×`, and automatically plays demo sheets `01 → 06` with a brief hold between sheets for clean screen recording:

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
| `⌘R` / `Ctrl+R` | Restart active sheet |
| `⌘[` / `⌘]` | Previous / next sheet or component |
| `⌘P` / `Ctrl+P` | Toggle presentation mode (`01 → 06`) |
| `⌘1` / `⌘2` / `⌘3` | Switch Replay / Gallery / Live |
| `⌘K` / `Ctrl+K` | Search 82 components |
| `⌘D` / `Ctrl+D` | Toggle Paper / Graphite theme |
| `Esc` | Close settings or exit presentation mode |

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
