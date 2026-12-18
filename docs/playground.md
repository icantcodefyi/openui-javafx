# Playground

The Playground is a desktop app for trying OpenUI/FX. There are two ways to run it without building:

- **Download the Playground** from the [latest release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS (Apple silicon), Windows x64 or Linux x64.
- **Stream one demo with [JBang](https://www.jbang.dev/download/)**. You don't need to clone or build anything:

  ```sh
  jbang openui@icantcodefyi/openui-javafx
  ```

  JBang fetches the 0.4.19 renderer from Maven Central and the JavaFX build for your platform. Then it streams the flight booking form at about 35 tokens a second, and you can type into the form while it streams. Add `--dark` for the Graphite theme. To check it without a window, run `jbang openui-smoke@icantcodefyi/openui-javafx`. That command streams the same program through Monocle and prints `OK`. The [script](../jbang/OpenUIDemo.java) needs Java 17 or later, and JBang downloads one if none is installed.

## Run from source

Use JDK 17 and a desktop session. Gradle downloads JavaFX 21.0.6 and the parser on the first build.

```sh
git clone https://github.com/icantcodefyi/openui-javafx.git
cd openui-javafx && ./gradlew :examples:run
```

Open **Replay** and choose the [flight booking form](media/02-flight-booking.png). No API key is required.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="media/playground-dark.png">
  <source media="(prefers-color-scheme: light)" srcset="media/playground-light.png">
  <img alt="The Playground shows San Francisco to Tokyo fares, a traveler form and the OpenUI Lang source for both" src="media/playground-light.png" width="880">
</picture>

## Modes

Four modes work without an API key.

- **Replay** lets you step through seven programs. Pause *Cloud operations* and press **Step** to watch the chart fill in. The speed menu has **Show unsettled values**, which shows each value as soon as the parser can close it instead of waiting until it can no longer change. See [two policies for unsettled values](streaming.md#two-policies-for-unsettled-values). Try the [flight booking form](media/02-flight-booking.png), [Kyoto itinerary](media/03-trip-itinerary.png) or [recorded Monid data](monid.md).
- **Gallery** shows each component beside its source. Search for `BarChart` and switch between Paper and Graphite.
- **Paste & stream** (⌘4 on macOS, Ctrl+4 elsewhere) accepts your own program. Choose **Render** to see it all at once or **Stream** to send as little as one character at a time. Diagnostics appear below the source.
- **Monid tools** (⌘5 on macOS, Ctrl+5 elsewhere) searches Monid's endpoints, builds a form from the one you pick, shows its price beside Run, and lists a receipt for each run. Without `MONID_API_KEY` it replays calls recorded from the real API. See [Monid](monid.md).

[Live mode](#live-mode) connects to a streaming model endpoint.

## The flight booking form in code

This shorter version shows three fares and asks for the passenger’s name.

```openui
root = Stack([heading, chart, traveler])
heading = CardHeader("San Francisco to Tokyo", "One way in USD")
chart = BarChart(["5 Nov", "6 Nov", "7 Nov"], [fares])
fares = Series("USD", [940, 890, 915])
traveler = Form("flight", Buttons([]), [name])
name = FormControl("Name on passport", Input("passenger"))
```

With the [dependency installed](getting-started.md), pass the source above as a Java string named `program`. Run this on the JavaFX thread in `start(Stage stage)`.

```java
var view = new OpenUIView(StandardLibrary.load(),
        StandardComponents.createRegistry());
stage.setScene(new Scene(view, 640, 480));
stage.show();
view.setText(program);
```

For a stream, replace `setText(program)` with `view.push(chunk)` for each chunk. Call `view.finish()` once at the end.

## Live mode

Set the endpoint and model in **Live → Settings** or supply environment variables before starting the Playground. The [SSE client](../examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java) reads OpenAI-style `choices[0].delta.content` events from `/chat/completions`. Live mode sends a follow-up turn for `@ToAssistant` actions.

| Variable | Default | Purpose |
| --- | --- | --- |
| `OPENAI_BASE_URL` | `https://api.openai.com/v1` | API base URL |
| `OPENAI_API_KEY` | Empty | Bearer token if the server requires one |
| `OPENAI_MODEL` | `gpt-4o-mini` | Model identifier on that server |

For example, with a local Ollama server and `llama3.1` installed, run

```sh
OPENAI_BASE_URL=http://localhost:11434/v1 OPENAI_MODEL=llama3.1 ./gradlew :examples:run
```

Set `MONID_API_KEY` as well to fetch live Reddit and YouTube data. See the [Monid guide](monid.md).
