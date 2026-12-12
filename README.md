# openui-javafx

**Native JavaFX 21 renderer for [OpenUI Lang](https://github.com/thesysdev/openui) — zero WebView, 82/82 standard library components, 60fps incremental streaming.**

Built for the **Burn The Chat** buildathon (Renderer Track). Turn any streaming LLM response into crisp, interactive, native desktop controls on macOS, Windows, and Linux — complete with charts, validated forms, reactive `$state` bindings, tables, modals, and Light/Dark theming.

![Streaming Demo](docs/demo-streaming.gif)

| Light Theme — Ops Dashboard | Dark Theme — Product Analytics |
| :---: | :---: |
| ![Light Mode](docs/playground-light.png) | ![Dark Mode](docs/playground-dark.png) |

---

## One-Command Quick Start

Requires **Java 17+** (Gradle wrapper and JavaFX 21 are downloaded automatically — no API key needed for Offline Replay or the 82-Component Gallery):

```bash
git clone https://github.com/thesysdev/openui-javafx.git && cd openui-javafx && ./gradlew :examples:run
```

The Playground opens with three built-in modes:
1. **Offline Replay** — 6 bundled OpenUI Lang apps (SRE Ops Dashboard, Flight Booking Form, Kyoto Itinerary, Q4 Analytics Report, Workspace Security Settings, Developer Hardware Storefront) streamed with realistic variable chunk sizes and typing cursor.
2. **Live LLM (SSE)** — Connect any OpenAI-compatible `/v1/chat/completions` endpoint (OpenAI, OpenUI Gateway, Nebius, Ollama); clicking `@ToAssistant(...)` actions automatically sends follow-up turns.
3. **82-Component Gallery** — Categorized interactive showcase of all 82 standard components.

---

## Embed in 10 Lines

```java
ComponentRegistry registry = StandardComponents.createRegistry();
OpenUIView view = new OpenUIView(registry);
view.setAssistantListener(event -> streamNextTurn(event.message(), view::push, view::finish));

Scene scene = new Scene(new ScrollPane(view), 1024, 720);
scene.getStylesheets().add(StandardComponents.stylesheetUrl());

// As SSE token deltas arrive from your LLM:
Platform.runLater(() -> view.push(delta));
// When the stream finishes:
Platform.runLater(view::finish);
```

Toggle dark mode on any root container by adding the `.openui-dark` CSS class alongside `.openui-root`.

---

## How Streaming Reconciliation Works

Unlike markdown-to-HTML renderers or embedded browsers, `openui-javafx` reconciles directly against the live JavaFX scene graph:

1. **Incremental parsing**: Every token chunk is fed into `com.openui:openui-lang`'s `StreamParser.push(delta)` producing a partial, well-typed component tree with stable `(type, key)` identities.
2. **Keyed in-place patching**: Each `FxComponent` implements `create(node, ctx)` once and `update(existing, node, ctx)` on every subsequent token snapshot. Text labels, chart series, and child lists are diffed and patched in place without recreating nodes.
3. **Zero focus/caret loss**: `Input` and `TextArea` never overwrite an actively focused control or clobber caret position; `Tabs` and `Accordion` auto-follow newly streaming sections until the user clicks one; `Button` / `IconButton` show a pending state while `ctx.isStreaming()` is true.
4. **Two-way `$state` & `FormScope`**: Reactive bindings (`$var`) survive reparses via `ctx.read/write(Binding)`, while form inputs register validation rules and display inline `FormScope.error(field)` messages automatically.

---

## Component Coverage — 82 / 82 Standard Library

Every component from upstream [`openuiLibrary.tsx`](https://github.com/thesysdev/openui/blob/main/packages/react-ui/src/genui-lib/openuiLibrary.tsx) is implemented as a native JavaFX control with exact positional prop parity and automated JUnit coverage (`StandardComponentsCoverageTest` + `StandardComponentsRenderTest`):

| Group | Count | Components |
| :--- | :---: | :--- |
| **Layout** | 10 / 10 | `Stack`, `Tabs`, `TabItem`, `Accordion`, `AccordionItem`, `Steps`, `StepsItem`, `Carousel`, `Separator`, `Modal` |
| **Content** | 11 / 11 | `Card`, `CardHeader`, `TextContent`, `MarkDownRenderer`, `Callout`, `TextCallout`, `Image`, `ImageBlock`, `ImageGallery`, `CodeBlock`, `InlineHeader` |
| **Tables** | 3 / 3 | `Table`, `Col`, `EditableTable` |
| **Charts (2D)** | 6 / 6 | `BarChart`, `LineChart`, `AreaChart`, `RadarChart`, `HorizontalBarChart`, `Series` |
| **Charts (1D)** | 4 / 4 | `PieChart`, `RadialChart`, `SingleStackedBarChart`, `Slice` |
| **Charts (Scatter)** | 3 / 3 | `ScatterChart`, `ScatterSeries`, `Point` |
| **Forms** | 19 / 19 | `Form`, `FormControl`, `Label`, `Input`, `TextArea`, `Select`, `SelectItem`, `DatePicker`, `Slider`, `CheckBoxGroup`, `CheckBoxItem`, `RadioGroup`, `RadioItem`, `SwitchGroup`, `SwitchItem`, `Chips`, `ChipItem`, `OptionCards`, `OptionCard` |
| **Buttons** | 3 / 3 | `Button`, `Buttons`, `IconButton` |
| **Data Display** | 6 / 6 | `TagBlock`, `Tag`, `Icon`, `EntityList`, `ListBlock`, `ListItem` |
| **Cards & Primitives** | 17 / 17 | `SnippetCardBlock`, `SnippetCardItem`, `OverviewCardBlock`, `OverviewCardItem`, `ContextCardBlock`, `ContextCardItem`, `CompositeCardBlock`, `CompositeCardItem`, `VisualCardBlock`, `VisualCardItem`, `Text`, `BoldText`, `IconText`, `ImageText`, `ImageTextLarge`, `MetricIndicatorInline`, `MetricIndicatorWithStrikethrough` |
| **Total** | **82 / 82** | **100% Native JavaFX (Zero WebView)** |

---

## Custom Component Registration

Override any standard component or add domain-specific JavaFX controls by implementing `FxComponent`:

```java
ComponentRegistry registry = StandardComponents.createRegistry();

registry.register("SparkBadge", new FxComponent() {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        Label badge = new Label();
        badge.getStyleClass().addAll("openui-tag", "openui-tag-success", "openui-tag-label");
        update(badge, node, ctx);
        return badge;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Label badge)) return false;
        badge.setText(node.props().string("label"));
        return true;
    }
});
```

---

## Live Mode Environment Variables

Live Mode uses a zero-dependency `java.net.http.HttpClient` SSE client compatible with OpenAI, OpenUI Gateway, Nebius, and Ollama:

| Variable | Default | Description |
| :--- | :--- | :--- |
| `OPENAI_BASE_URL` | `https://api.openai.com/v1` | Base URL for `/chat/completions` (e.g. `http://localhost:11434/v1` for Ollama) |
| `OPENAI_API_KEY` | *(empty)* | Bearer token (optional for local Ollama servers) |
| `OPENAI_MODEL` | `gpt-4o-mini` | Model identifier (e.g. `gpt-4o`, `llama3.1`, `Qwen/Qwen2.5-72B-Instruct`) |

Example with Ollama locally:

```bash
OPENAI_BASE_URL=http://localhost:11434/v1 OPENAI_MODEL=llama3.1 ./gradlew :examples:run
```

---

## Project Structure & Testing

```text
openui-javafx/
├── openui-fx/              # Core runtime, OpenUIView, reconciler, prompt & conformance
├── openui-fx-components/   # All 82 native JavaFX components + openui-fx-components.css
└── examples/               # Interactive Playground (Replay, Live SSE, 82-Component Gallery)
```

Run the full component + playground verification suite:

```bash
./gradlew :openui-fx-components:build :examples:test
```

---

## License

MIT — see [LICENSE](LICENSE).
