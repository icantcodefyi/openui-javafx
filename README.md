<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/svg/header-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/svg/header.svg">
  <img alt="OpenUI/FX, a JavaFX renderer for streaming OpenUI Lang" src="docs/svg/header.svg" width="880">
</picture>

OpenUI/FX turns [OpenUI Lang](https://github.com/thesysdev/openui), the text a model writes to describe an interface, into native JavaFX controls as it streams in, so people can use a form while the model is still writing it. It is the first OpenUI renderer for JavaFX desktop apps, and it also runs inside Swing apps ([example](examples-swing)).

It is built on OpenUI's official Kotlin parser, `com.openui:openui-lang`, so it reads the language the way OpenUI does. The [compatibility table](docs/spec-compatibility.md) lists the parser differences the renderer corrects and the ones it inherits. A few things a streaming renderer needs have no public API in the parser yet, and [openui#2018](https://github.com/thesysdev/openui/issues/2018) asks for them.

Try it: `jbang openui@icantcodefyi/openui-javafx`

## Quick start

You need JDK 17 or later. Add JavaFX Controls 21 and the renderer from Maven Central. With Gradle:

<!-- excerpt: examples-hello/build.gradle.kts -->
```kotlin
implementation("io.github.icantcodefyi:openui-fx-components:0.6.2")
```

With Maven:

```xml
<dependency>
  <groupId>io.github.icantcodefyi</groupId>
  <artifactId>openui-fx-components</artifactId>
  <version>0.6.2</version>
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

`./gradlew judgeCheck` runs locally with no window or API key. It prints the fixture counts, frame and identity counts, fuzz results, `SMOKE OK` and a pass total. Open `build/reports/judge/report.md` for timings and commands or `build/reports/judge/report.json` for the data behind each check.

- **Runs locally.** The [upstream fixtures](docs/verification.md#conformance-fixtures) passed 59 of 59 Level 1 cases and 12 of 12 Level 2 interactions.
- **Runs locally.** The [registry tests](docs/verification.md#standard-components) check 82 standard names and 84 chat names. The render test creates and updates samples for the 82 standard components and four chat additions. [Golden layouts](docs/verification.md#standard-components) check every standard component, its key variants and seven mid-stream states in light and dark mode, and a [contact sheet](docs/media/components-light.png) shows them all.
- **Runs locally.** Of 291,490 frames across 317 programs, 289,439 match TypeScript. The report traces [the other 2,051](docs/differential-report.md#audit-a-frame) to unresolved array entries (§2.3) and unfinished redefinitions (§4 rule 7). Separate [spec checks](docs/spec-compatibility.md#reference-runtime-and-production-controls) cover `@Count`, nested `@Each` and query defaults.
- **Runs locally.** The view rendered 18,210 prefixes and passed 90,766 node identity checks. All 75 finished views matched fresh renders. The [typing test](docs/verification.md#streaming-verification) checked focus, caret and selection across 70 renders. The fuzzer runs a fixed set of seeds and replays saved regressions.
- **Recorded model replay.** [22 replies](docs/verification.md#recorded-replies) run offline, one frame per delta, batched by pulse and with typing.
- **Needs a paid key.** The separate [live test](docs/verification.md#live-model-check) requests new replies.
- **Runs locally.** The full build passed [3,526 tests](docs/verification.md#run-the-build) with `./gradlew build -Pmonocle -q`. For a shorter sample, run `./gradlew quickCheck`.
- **CI.** [JavaFX CI](.github/workflows/ci.yml) builds and runs the Playground and expense desk with native windows under Xvfb on Linux and on macOS and Windows desktops. [Release Playground](.github/workflows/release.yml) runs each packaged launcher with `--smoke` before archiving. [Repeat that check on a download](docs/verification.md#check-the-packaged-app-and-dependencies).

[Reading the code](docs/architecture.md#reading-the-code) walks the core in eight files, in the order a chunk travels through them.

<img alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" src="docs/media/hero.gif" width="880">

*The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.*

[Watch the demo](https://youtu.be/kqVMOjtfrvI), or download the Playground from the [latest release](https://github.com/icantcodefyi/openui-javafx/releases) for macOS, Windows or Linux. It replays the demos without an API key.

## Monid

`jbang answers@icantcodefyi/openui-javafx` replays four recorded answers with no key.

[Watch the Monid demo](https://youtu.be/1i4Jo31YKW0) (57 seconds).

The [answer desk](examples-monid/README.md) needs one paid [Monid](docs/monid.md) key for new answers. Type a question and Monid finds endpoints and prices. Gemini chooses the endpoints and writes OpenUI Lang for the tables and charts. Each call shows its price and the final bill. The four recorded answers cost between $0.00045 and $0.0023 each. Run it from source with `./gradlew :examples-monid:run`. Without `MONID_API_KEY` it replays those answers and says so.

<img alt="The answer desk replaying &quot;Should I visit Lisbon next week?&quot;: a receipt reading This answer cost $0.00137, with one Gemini call that chose the searches, one that wrote the view and two data calls, then the searches and the tools they found, above a Lisbon forecast chart and table. The sidebar shows the wallet, the session budget and the answers so far." src="docs/media/answer-desk.png" width="880">

In the Playground’s Live mode, Gemini can discover, inspect and run Monid tools before writing the view. One key pays for the model and the data. The provider checks prices against a session budget. To try the same steps by hand, `MonidToolPanel` builds a form from the endpoint’s schema. The Monid tools sheet replays nine recorded endpoints without a key, including maps, news, weather, crypto prices and Gemini.

<img alt="The Monid tools sheet: a form built from an endpoint schema, its exact price beside Run, Google Maps reviews in a table and the billed receipt" src="docs/media/monid-tools.png" width="880">

## In an app

The [expense desk](examples-desk/README.md) is a small JavaFX app with a table of expense claims and an assistant beside it. Answers stream in as OpenUI Lang, approve claims through the app's own Java methods, pick up the selected row as state and show live rows with a custom component. `./gradlew :examples-desk:run` runs it offline with recorded replies.

<img alt="The expense desk: a table of claims on the left and a streamed answer with pending claims, an approval limit and a question form on the right" src="docs/media/desk.png" width="880">

## Supported

- OpenUI Lang 1.1, read by the official parser. See [spec compatibility](docs/spec-compatibility.md).
- The standard and chat libraries. See the [component and prop matrix](docs/components.md).
- Typing, focus and selection survive while new text arrives. See [how streaming works](docs/streaming.md).
- Queries, mutations and actions call your own [tools](docs/embedding.md#connect-tools-and-assistant-messages).
- Your own [custom components](docs/custom-components.md) next to the standard ones.

## Documentation

The [documentation index](docs/README.md) lists every guide, including [architecture](docs/architecture.md), [verification](docs/verification.md) and the [API reference](https://javadoc.io/doc/io.github.icantcodefyi/openui-fx/0.6.2).

## Credits and license

[Thesys](https://github.com/thesysdev/openui) provides the OpenUI Lang specification, parser, standard schema and fixtures. The [brand guide](docs/brand/BRAND.md) documents the Playground’s visual style. IBM Plex Sans and Mono are bundled under the [SIL Open Font License](openui-fx-components/src/main/resources/dev/openuifx/components/fonts/OFL.txt). The demo's music is "Still Air" by [Rotordeck](https://rotordeck.com/music/), released under CC0.

OpenUI/FX is licensed under the [MIT License](LICENSE). The project was built for the Renderer track of Burn The Chat.
