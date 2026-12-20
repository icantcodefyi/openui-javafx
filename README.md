<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
    <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
  </picture>
</p>

<p align="center">
  <strong>OpenUI/FX is the first <a href="https://github.com/thesysdev/openui">OpenUI Lang</a> renderer for JavaFX.</strong><br>
  Native JavaFX controls let you fill out a form while the model writes it, even in a <a href="examples-swing/README.md">Swing app</a>.
</p>

<p align="center">
  <a href="https://icantcodefyi.github.io/openui-javafx/">Docs</a> ·
  <a href="https://youtu.be/IfsXhmiALRs">Demo video</a> ·
  <a href="https://github.com/icantcodefyi/openui-javafx/releases/latest">Download the app</a> ·
  <a href="https://central.sonatype.com/artifact/io.github.icantcodefyi/openui-fx-components">Maven Central</a> ·
  <a href="#quick-start">Quick start</a>
</p>

<p align="center">
  <a href="https://youtu.be/IfsXhmiALRs"><img src="docs/media/hero.gif" width="880" alt="A passenger types Maya Chen and selects Chen. The selection and Premium cabin choice stay in place as the fare chart streams in."></a>
</p>

Try the flight booking form without an API key.

```sh
jbang openui@icantcodefyi/openui-javafx
```

## Why OpenUI/FX

- **No WebView.** Fields, tables and charts sit directly in your JavaFX scene graph.
- **Keep typing.** Each update preserves focus, caret position and selected text.
- **Standard and chat libraries.** All 82 standard components and the chat components work in light and dark mode.
- **Checked against TypeScript.** 59/59 Level 1 and 12/12 Level 2 fixtures pass. Every one of 291,490 streamed frames is accounted for: 289,439 match TypeScript, and [2,051 follow the written spec](docs/differential-report.md#audit-a-frame) where the TypeScript reference doesn't.
- **One command.** `./gradlew judgeCheck` runs the full judging suite headlessly without an API key.
- **Desktop releases.** Get the library from Maven Central or download the notarized Mac app.

## Monid

The [Answer Desk](examples-monid/README.md) uses one [Monid key](docs/monid.md) for Gemini and live data. Gemini plans catalogue searches, then `MonidToolFinder` discovers read-only tools and inspects their inputs and prices. The desk checks unfamiliar row fields against sample data before Gemini writes the tables and charts in OpenUI Lang.

The desk reserves part of the session budget for each run and sends that amount as `maxCost`. After a restart, it uses `MonidJournal` to reconcile interrupted runs. Every answer shows an itemised receipt, like the [Lisbon example](examples-monid/src/main/resources/dev/openuifx/answers/recorded/lisbon.json) where two Gemini calls ($0.00015 each), a forecast ($0.00095) and a news search ($0.00012) cost $0.00137 in total. Without a key, it replays four recorded answers.

```sh
jbang answers@icantcodefyi/openui-javafx
```

[Watch the Monid demo (54 seconds)](https://youtu.be/96uLA0WT5WI)

<img alt="The answer desk shows a Lisbon forecast, the data sources Gemini chose and a $0.00137 receipt." src="docs/media/answer-desk.png" width="880">

## Quick start

You need JDK 17 or later. Add JavaFX Controls 21 and the renderer from Maven Central. With Gradle, apply the JavaFX plugin:

<!-- excerpt: examples-hello/build.gradle.kts -->
```kotlin
plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

repositories { mavenCentral() }

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
```

Then add the renderer to `dependencies`:

<!-- excerpt: examples-hello/build.gradle.kts -->
```kotlin
implementation("io.github.icantcodefyi:openui-fx-components:0.7.1")
```

With Maven:

```xml
<dependency>
  <groupId>io.github.icantcodefyi</groupId>
  <artifactId>openui-fx-components</artifactId>
  <version>0.7.1</version>
</dependency>
```

Create a view and push the model's text into it as it arrives:

<!-- excerpt: examples/src/test/java/dev/openuifx/examples/QuickStartTest.java -->
```java
var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
stage.setScene(new Scene(view, 420, 180));
view.push("root = Card([TextContent(\"Hello");  // call push from any thread
view.push(" from JavaFX\")])");
view.finish();
```

Send `StandardLibrary.prompt()` to the model as its system message. The examples run from a clone with no API key:

```sh
./gradlew :examples-hello:run   # the program above, streamed into a window
./gradlew :examples-desk:run    # an expense app with a streaming assistant
./gradlew :examples:run         # the Playground, which replays every demo
```

Next, [getting started](docs/getting-started.md) builds a complete Gradle or Maven project and tests it without a window, and [embedding the view](docs/embedding.md) connects a real model.

## For judges

Run `./gradlew judgeCheck` locally without a window or API key. The [verification guide](docs/verification.md) explains the reports in `build/reports/judge/`. The separate [full build](docs/verification.md#run-the-build) reported 3,534 tests, with 3,527 passed and 7 skipped.

- The [registries](docs/verification.md#standard-components) list 82 standard and 84 chat names. Render tests cover all 82 plus four chat additions.
- Across 317 programs, [2,051 frames](docs/differential-report.md) differ from TypeScript because the reference departs from the written spec: §2.3 (unresolved array entries) and §4 rule 7 (unfinished redefinitions). Copying it would mean copying those bugs.
- [Streaming tests](docs/streaming-report.md) ran 90,766 node identity checks across 18,210 prefixes. All 75 finished views matched fresh renders.
- Focus, caret and selection survived [70 renders](docs/verification.md#streaming-verification). Layout tests cover seven mid-stream states in both themes.

The local run replays [22 recorded replies](docs/verification.md#recorded-replies). Only the [live model check](docs/verification.md#live-model-check) needs a paid key. CI checks [native windows](docs/verification.md#native-windows) and [packaged apps](docs/verification.md#check-the-packaged-app-and-dependencies).

## In an app

The [expense desk](examples-desk/README.md) passes the selected claim to a streaming assistant. A custom component shows live rows, and the app’s own Java methods approve claims. Run it offline with `./gradlew :examples-desk:run`.

<img alt="Expense claims beside a streamed review with pending claims, an approval limit and a question form." src="docs/media/desk.png" width="880">

## Supported

- [OpenUI Lang 1.1](docs/spec-compatibility.md) and [streaming updates](docs/streaming.md)
- [Standard and chat components](docs/components.md) alongside [your own components](docs/custom-components.md)
- Queries, mutations and actions that call [your Java tools](docs/embedding.md#connect-tools-and-assistant-messages)

OpenUI/FX uses OpenUI’s official Kotlin parser, `com.openui:openui-lang`, and [openui#2018](https://github.com/thesysdev/openui/issues/2018) asks for public APIs the renderer still needs for streaming.

## Documentation

[Docs site](https://icantcodefyi.github.io/openui-javafx/) · [All guides](docs/README.md) · [API reference](https://javadoc.io/doc/io.github.icantcodefyi/openui-fx/0.7.1) · [Verification](docs/verification.md)

[Reading the code](docs/architecture.md#reading-the-code) follows one chunk through eight files.

## Credits and license

Built for the Renderer track of Burn The Chat and released under the [MIT License](LICENSE). [Thesys](https://github.com/thesysdev/openui) provides the spec, parser, standard schema and fixtures.

The [Playground](docs/brand/BRAND.md) bundles IBM Plex Sans and Mono under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo uses “Still Air” by [Rotordeck](https://rotordeck.com/music/) (CC0).
