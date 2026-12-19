<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

OpenUI/FX turns [OpenUI Lang](https://github.com/thesysdev/openui), the text a model writes to describe an interface, into native JavaFX controls as it streams in, so people can use a form while the model is still writing it. It is the first OpenUI renderer for JavaFX desktop apps, and it also runs inside Swing apps ([example](examples-swing)).

It is built on OpenUI's official Kotlin parser, `com.openui:openui-lang`, so it reads the language the way OpenUI does. Where that parser and the written spec disagree, it follows the spec, in one documented step ([spec compatibility](docs/spec-compatibility.md)). A few things a streaming renderer needs have no public API in the parser yet, and [openui#2018](https://github.com/thesysdev/openui/issues/2018) asks for them.

Try it: `jbang openui@icantcodefyi/openui-javafx`

## Quick start

You need JDK 17 or later. Add JavaFX Controls 21 and the renderer from Maven Central. With Gradle:

<!-- excerpt: examples-hello/build.gradle.kts -->
```kotlin
implementation("io.github.icantcodefyi:openui-fx-components:0.6.1")
```

With Maven:

```xml
<dependency>
  <groupId>io.github.icantcodefyi</groupId>
  <artifactId>openui-fx-components</artifactId>
  <version>0.6.1</version>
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

- All 59 Level 1 and 12 Level 2 conformance fixtures from the upstream spec pass.
- 82 standard components and 84 chat components render and update in place.
- 291,490 streamed states from 317 programs were compared with the TypeScript reference. 289,439 are equal, and the rest follow the written spec where it differs from the reference.
- Where lang-core 1.3.0 departs from the [spec](https://github.com/thesysdev/openui/blob/main/spec/language.md), this follows the spec: an unfinished redefinition at the end of the stream wins (§4 rule 7), `@Count([a, b])` counts only the defined `a` (§2.3), a nested `@Each` shadows the outer loop variable (§3.5), and a query shows its default while the answer streams (§6.1). [Spec compatibility](docs/spec-compatibility.md) lists each case.
- 18,210 streamed prefixes ran through the real view, with node identity checked 90,766 times. All 75 finished views match fresh renders.
- 3,438 tests pass.

None of these opens a window. For a quick pass, `./gradlew quickCheck` runs the conformance fixtures, a sample of the upstream comparison, the streaming and identity tests and the smoke run in about half a minute on a warm build.

```sh
./gradlew -Pmonocle :openui-fx:test --rerun --tests '*ConformanceTest' --tests '*UpstreamDiffTest' --tests '*ProductionPrefixTest'
./gradlew -q -Pmonocle :examples:run --args=--smoke
./gradlew build -Pmonocle -q
```

The first prints `Level 1 fixtures: 59 of 59 passed`, `Level 2 fixtures: 12 of 12 passed`, `291490 states compared with upstream lang-core, 289439 equal` and a `Production prefixes` line with `compared=18210` and `identities=90766`. The second replays a demo and prints `SMOKE OK`. The third runs every test and prints nothing when they pass. [Verification](docs/verification.md) explains each check.

The [answer desk](examples-monid/README.md) is a small desktop app that runs on one [Monid](docs/monid.md) key. You type a question, Monid's search finds and prices the endpoints for it, Gemini through Monid chooses from them and writes the answer as OpenUI Lang, and the answer renders as JavaFX tables and charts filled by paid Monid runs. Under each answer, every Monid call is listed with its price as it runs and then with what Monid billed: the four answers recorded for the app cost between $0.00045 and $0.0023 each. Run it with `./gradlew :examples-monid:run`; without `MONID_API_KEY` it replays those answers and says so.

<img alt="The answer desk replaying &quot;Should I visit Lisbon next week?&quot;: a receipt reading This answer cost $0.00137, with one Gemini call that chose the searches, one that wrote the view and two data calls, then the searches and the tools they found, above a Lisbon forecast chart and table. The sidebar shows the wallet, the session budget and the answers so far." src="docs/media/answer-desk.png" width="880">

A model can also fetch live data in any app. With Monid, a program finds any of Monid's data endpoints, reads its fields and price, runs it, and binds the rows and the receipt to native tables and charts. The provider checks every price before a run and stops at a session budget. In Live mode the model can call discover, inspect and run itself before it writes the view. With only a Monid key, the model is Gemini through Monid, so one key pays for the view and its data, each with a receipt. `MonidToolPanel` does the same steps by hand with a form built from the endpoint's schema. The Playground's Monid tools sheet replays recorded runs of nine endpoints, from maps and news to weather, crypto prices and Gemini, so it needs no key.

<img alt="The Monid tools sheet: a form built from an endpoint schema, its exact price beside Run, Google Maps reviews in a table and the billed receipt" src="docs/media/monid-tools.png" width="880">

[Reading the code](docs/architecture.md#reading-the-code) walks the core in eight files, in the order a chunk travels through them.

<img alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" src="docs/media/hero.gif" width="880">

*The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.*

[Watch the demo](https://youtu.be/kqVMOjtfrvI), or download the Playground from the [latest release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS, Windows or Linux. It replays the demos without an API key.

## In an app

The [expense desk](examples-desk/README.md) is a small JavaFX app with a table of expense claims and an assistant beside it. Answers stream in as OpenUI Lang, approve claims through the app's own Java methods, pick up the selected row as state and show live rows with a custom component. `./gradlew :examples-desk:run` runs it offline with recorded replies.

<img alt="The expense desk: a table of claims on the left and a streamed answer with pending claims, an approval limit and a question form on the right" src="docs/media/desk.png" width="880">

## Supported

- OpenUI Lang 1.1, read by the official parser. See [spec compatibility](docs/spec-compatibility.md).
- Every standard component and the chat library. See [components](docs/components.md).
- Typing, focus and selection survive while new text arrives. See [how streaming works](docs/streaming.md).
- Queries, mutations and actions call your own [tools](docs/embedding.md#connect-tools-and-assistant-messages).
- Your own [custom components](docs/custom-components.md) next to the standard ones.

## Documentation

The [documentation index](docs/README.md) lists every guide, including [architecture](docs/architecture.md), [verification](docs/verification.md) and the [API reference](https://javadoc.io/doc/io.github.icantcodefyi/openui-fx/0.6.1).

## Credits and license

[Thesys](https://github.com/thesysdev/openui) provides the OpenUI Lang specification, parser, standard schema and fixtures. The [brand guide](docs/brand/BRAND.md) documents the Playground’s visual style. IBM Plex Sans and Mono are bundled under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo's music is "Still Air" by [Rotordeck](https://rotordeck.com/music/), released under CC0.

OpenUI/FX is licensed under the [MIT License](LICENSE). The project was built for the Renderer track of Burn The Chat.
