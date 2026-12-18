# Getting started

This guide takes you from an empty folder to a streaming render, in a window and in a test without one. It takes about five minutes. You need JDK 17 or newer. Gradle or Maven downloads JavaFX and the renderer.

The files below are the [examples-hello](../examples-hello/) project. CI builds a copy of that folder with Gradle and with Maven on every push, and a test checks that this page shows the same files. To try it from a checkout instead, run `./gradlew :examples-hello:run`.

## 1. Create the project

Make a folder with this layout. Pick Gradle or Maven.

```text
hello-openui/
  settings.gradle.kts          (Gradle)
  build.gradle.kts             (Gradle)
  pom.xml                      (Maven)
  src/main/java/dev/openuifx/hello/HelloStream.java
  src/test/java/dev/openuifx/hello/HelloStreamTest.java
```

The renderer is published on [JitPack](https://jitpack.io/#icantcodefyi/openui-javafx). Versions are Git tags and keep the leading `v`. This guide uses `v0.4.8`. The `openui-fx-components` artifact brings in the core renderer and the parser. Your build adds JavaFX Controls.

### Gradle

<!-- file: examples-hello/settings.gradle.kts -->
```kotlin
rootProject.name = "hello-openui"
```

<!-- file: examples-hello/build.gradle.kts -->
```kotlin
plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

repositories {
    mavenCentral()
    maven("https://jitpack.io") {
        content { includeGroup("com.github.icantcodefyi.openui-javafx") }
    }
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }

dependencies {
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.8")

    // Tests render without a window through Monocle, a headless JavaFX platform.
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.testfx:openjfx-monocle:17.0.10")
}

application { mainClass.set("dev.openuifx.hello.HelloStream") }

tasks.test {
    useJUnitPlatform()
    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
}
```

If you have no Gradle wrapper yet, run `gradle wrapper --gradle-version 8.14.3` once in the folder. Any Gradle 8 installation can create it. After that, use `./gradlew`.

### Maven

<!-- file: examples-hello/pom.xml -->
```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example</groupId>
  <artifactId>hello-openui</artifactId>
  <version>1.0-SNAPSHOT</version>

  <properties>
    <maven.compiler.release>17</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <openui.version>v0.4.8</openui.version>
  </properties>

  <repositories>
    <repository>
      <id>jitpack.io</id>
      <url>https://jitpack.io</url>
    </repository>
  </repositories>

  <dependencies>
    <dependency>
      <groupId>org.openjfx</groupId>
      <artifactId>javafx-controls</artifactId>
      <version>21.0.6</version>
    </dependency>
    <dependency>
      <groupId>com.github.icantcodefyi.openui-javafx</groupId>
      <artifactId>openui-fx-components</artifactId>
      <version>${openui.version}</version>
    </dependency>
    <dependency>
      <groupId>org.junit.jupiter</groupId>
      <artifactId>junit-jupiter</artifactId>
      <version>5.11.4</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.testfx</groupId>
      <artifactId>openjfx-monocle</artifactId>
      <version>17.0.10</version>
      <scope>test</scope>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-surefire-plugin</artifactId>
        <version>3.5.2</version>
        <configuration>
          <systemPropertyVariables>
            <glass.platform>Monocle</glass.platform>
            <monocle.platform>Headless</monocle.platform>
            <prism.order>sw</prism.order>
          </systemPropertyVariables>
        </configuration>
      </plugin>
      <plugin>
        <groupId>org.openjfx</groupId>
        <artifactId>javafx-maven-plugin</artifactId>
        <version>0.0.8</version>
        <configuration>
          <mainClass>dev.openuifx.hello.HelloStream</mainClass>
        </configuration>
      </plugin>
    </plugins>
  </build>
</project>
```

The surefire settings run tests on Monocle, a JavaFX platform without a window. The `openui.version` property sets the renderer version in one place.

## 2. Stream into a window

<!-- file: examples-hello/src/main/java/dev/openuifx/hello/HelloStream.java -->
```java
package dev.openuifx.hello;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.List;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.util.Duration;

public final class HelloStream extends Application {
    // What a model might send. The third chunk opens a string that the last one closes.
    static final List<String> CHUNKS = List.of(
            "root = Card([header, body])\n",
            "header = CardHeader(\"First stream\")\n",
            "body = TextContent(\"Hello",
            " from",
            " JavaFX!\")");

    @Override
    public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setPadding(new Insets(16));
        stage.setScene(new Scene(view, 420, 180));
        stage.setTitle("Hello OpenUI/FX");
        stage.show();

        // Stand-in for a model: push one chunk every 300 ms, then finish.
        var next = CHUNKS.iterator();
        var timer = new Timeline(new KeyFrame(Duration.millis(300), e -> view.push(next.next())));
        timer.setCycleCount(CHUNKS.size());
        timer.setOnFinished(e -> view.finish());
        timer.play();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
```

Run `./gradlew run` or `mvn javafx:run`. A card appears with the heading **First stream**. Every 300 ms the app adds a chunk. The label shows **Hello** before the closing quote arrives, then **Hello from JavaFX!**. No API key is needed.

Three calls do the work:

- `new OpenUIView(library, registry)` creates a JavaFX node. `OpenUIView` extends `VBox`, so it goes anywhere a node can.
- `view.push(chunk)` appends model output. Call it from any thread. The view renders on the next JavaFX pulse.
- `view.finish()` ends the message. The next `push` starts a new one.

From v0.4.5, `StandardComponents.createView()` does the same as the first line.

## 3. Test without a window

<!-- file: examples-hello/src/test/java/dev/openuifx/hello/HelloStreamTest.java -->
```java
package dev.openuifx.hello;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class HelloStreamTest {
    @BeforeAll
    static void startJavaFx() throws InterruptedException {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @Test
    void textGrowsAsChunksArrive() throws Exception {
        List<String> seen = onFxThread(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var texts = new ArrayList<String>();
            for (String chunk : HelloStream.CHUNKS) {
                view.push(chunk);
                view.flush(); // render now instead of on the next pulse
                // TextContent renders markdown. Its accessible text is the source so far, trimmed.
                Node text = view.lookup(".openui-text-content");
                if (text != null) texts.add(text.getAccessibleText());
            }
            view.finish();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> view.getErrors().toString());
            return texts;
        });
        assertEquals(List.of("Hello", "Hello from", "Hello from JavaFX!"), seen);
    }

    private static <T> T onFxThread(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
```

Run `./gradlew test` or `mvn test`. The test feeds the same chunks to a view that is not on screen. `view.flush()` renders immediately, so each step can be checked: the text reads `Hello` while the string is still open.

Four habits keep JavaFX tests simple:

- Start the toolkit once per JVM. `Platform.startup` throws if it is already running, so the test catches that.
- Touch the view only on the JavaFX thread. `onFxThread` runs a block there and waits for the result.
- Call `flush()` instead of sleeping. It applies queued chunks and renders in one step.
- Find controls by style class. Standard components use `openui-` classes, such as `.openui-text-content` for `TextContent` and `.openui-card` for `Card`.

## If something goes wrong

| What you see | Why | What to do |
| --- | --- | --- |
| `JavaFX runtime components are missing` | The IDE ran `main` of a class that extends `Application`, with JavaFX on the class path. | Run `./gradlew run` or `mvn javafx:run`. In the IDE, launch from a separate class whose `main` calls `Application.launch(HelloStream.class, args)`. |
| `Toolkit not initialized`, or from v0.4.5 `The JavaFX toolkit is not running` | `push` or `setText` ran before JavaFX started, for example in `main` or a plain unit test. | Create the view in `Application.start`, or call `Platform.startup` first, as in the test. |
| `Toolkit already initialized` | A second test class called `Platform.startup`. | Catch the `IllegalStateException`, as `startJavaFx` does. |
| `flush requires the FX thread`, or from v0.4.5 `flush() must run on the JavaFX application thread` | `flush()` ran on the test thread. | Wrap the call in `Platform.runLater`, or use `onFxThread`. |
| A gray `Unsupported component · Name` label | The library does not define that name, or the registry has no renderer for it. | Use `StandardComponents.createRegistry()`, or register a renderer. To show something else for names the model invents, call `setUnknownComponentRenderer`. See [custom components](custom-components.md). |
| A window opens during tests, or `Unable to open DISPLAY` on Linux | Monocle is missing from the test runtime or its properties are not set. | Add `org.testfx:openjfx-monocle:17.0.10` and the three system properties shown above. Version 17.0.10 works with JavaFX 21 on JDK 17. |
| `Unsupported JavaFX configuration: classes were loaded from 'unnamed module'` | Tests put JavaFX on the class path. | Nothing. The warning is harmless in tests. |
| An empty view and no errors | The reply has no `root = ...` statement, or the view is not in a shown scene. | On the FX thread, call `view.flush()` and read `view.correctionMessage()`. |

## Next steps

- [Architecture](architecture.md) explains how text becomes controls and where to change what.
- [Custom components](custom-components.md) builds a rating widget with streaming updates, state, an action, theming and a test.
- The [API reference](https://javadoc.jitpack.io/com/github/icantcodefyi/openui-javafx/openui-fx/v0.4.8/javadoc/) lists every public type. Replace `openui-fx` with `openui-fx-components` or `openui-fx-monid`, and `v0.4.8` with another tag, for other modules and versions.

The rest of this page covers common host tasks.

## Embed the view

`OpenUIView` extends `VBox`. Add it to an existing layout or put it in a `ScrollPane` with `setFitToWidth(true)` for long messages.

- Create the view, register callbacks and read properties on the JavaFX application thread. Observe `streamingProperty()` for progress and `errorsProperty()` for diagnostics.
- Call `push(delta)` from any thread. The view batches consecutive chunks until the next pulse. Call `finish()` once at the end. The next push starts a new message. For tests, call `flush()` on the FX thread to apply pending changes immediately.
- Use `setText(program)` for a complete message, `applyPatch(patch)` for an edit and `reset()` to clear the session. All three accept calls from any thread. During streaming, patches merge in order at `finish()`. Replacing the stream with `setText` or `reset` discards waiting patches.

The [flight booking test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) keeps the same passenger field mounted as chunks arrive. It checks focus, caret and selection through `finish()`. If a renderer replaces a field, the new control can lose those details.

For an OpenAI-compatible stream, send `StandardLibrary.prompt()` as the system message. Pass each decoded `choices[0].delta.content` string to `view.push`. Call `view.finish()` on completion. To try this in the hello app, copy the [Playground SSE client](../examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java) into your project and replace the timer.

```java
var client = new OpenAICompatibleSseClient();
client.streamCompletion(
        OpenAICompatibleSseClient.defaultBaseUrl(),
        OpenAICompatibleSseClient.defaultApiKey(),
        OpenAICompatibleSseClient.defaultModel(),
        List.of(new OpenAICompatibleSseClient.Message("system", StandardLibrary.prompt()),
                new OpenAICompatibleSseClient.Message("user", "Show a greeting card")),
        view::push, view::finish,
        error -> { view.reset(); System.err.println(error); });
```

### Connect your own model client

Send the model the prompt of the library the view parses. `StandardLibrary.prompt()` is the full standard prompt, including its examples and the extra rules for forms, state resets and query refreshes. `LibrarySpec.prompt()` generates the syntax, signature and action sections without those examples and rules. Use it for a [custom library](#generate-a-prompt-for-a-custom-library) and pass your own `examples` and `additionalRules` in its options. On the JavaFX thread, pass a method reference such as `client::stream` to `Model.render`. The client should send the system prompt with the user request, call `onChunk` for each text delta and call `onDone` at the end.

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.function.Consumer;

interface Model {
    void stream(String systemPrompt, String request, Consumer<String> onChunk, Runnable onDone);

    static OpenUIView render(Model model, String request) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        model.stream(StandardLibrary.prompt(), request, view::push, view::finish);
        return view;
    }
}
```

The [host API guide](../openui-fx/README.md#host-apis) covers parse and edit listeners, serialization, validation rules and message bundles.

### Render a chat reply

For a chat response, pair the chat prompt with the chat registry. The standard library has 82 components. Chat shares 80, omits `Stack` and `Modal`, and adds four for a total of 84. Use a vertical `Card` as the root.

```java
var chat = new OpenUIView(dev.openuifx.ChatLibrary.load(),
        dev.openuifx.components.ChatComponents.createRegistry());
chat.setAssistantListener((message, context, form) -> System.out.println(message));
chat.setText("""
        root = Card([sections, suggestions])
        sections = SectionBlock([intro])
        intro = SectionItem("intro", "Overview", [body])
        body = TextContent("Your train arrives at noon.")
        suggestions = FollowUpBlock([next])
        next = FollowUpItem("Show connecting trains")
        """);
```

Send `ChatLibrary.prompt()` as the system message. Selecting the suggestion sends its exact text to the assistant listener. On the FX thread, call `chat.flush()` after `setText()` or `finish()`, then read `chat.correctionMessage()`. If nonempty, you can send it back to the model for a bounded retry. The view never starts a retry itself.

### Theme

The view loads its CSS automatically. On the FX thread, `view.setTheme(theme)` installs the CSS colors from `dev.openuifx.api.Theme` and schedules a render. The built-in light and dark themes use their stylesheet colors. With a custom theme, standard primary buttons use the accent color, and cards use the surface color, including cards in an open modal. Chart series use `palette()`. Custom renderers can read `ctx.theme()` during updates.

On the FX thread, call `view.setDark(true)` for Graphite or `view.setDark(false)` for Paper. Each call replaces the current theme, including a custom one. The next render also updates an open modal.

### Restore state and observe edits

Read `getState()` on the FX thread after pending edits have rendered. To restore the same program on a reused view, call `reset()`, pass the snapshot to `setState(snapshot)`, then push the program. Keep `$` prefixes and nested form entries intact. The snapshot stores data values and excludes transient UI details such as focus, caret position and scrolling. You can also supply individual keys before the first push.

```java
view.setState(java.util.Map.of("$city", "Paris"));
java.util.function.Consumer<java.util.Map<String, Object>> save = snapshot -> System.out.println(snapshot);
view.addStateListener(save);
// When the host stops observing, call view.removeStateListener(save).
```

You can call `setState` after the view has rendered. It queues an update for the next frame. Each supplied key replaces its entire value, including a named form. Other keys stay unchanged. In tests, call `view.flush()` on the FX thread before checking a bound field. Restored `$` bindings override defaults until edited or reset by `@Reset`. Restored form entries apply again when the program’s state declarations change. Whitespace-only edits leave current form values alone.

Listeners receive one immutable snapshot on the FX thread when an edit or action such as `@Set` or `@Reset` changes state in a frame. Defaults, `setState` restores and clearing the view are silent. Read `getState()` for the initial values. An unbound field stores `{"value":"Paris"}`. The renderer adds `componentType` when submitting a registered field.

### Detect an unusable reply

A model can return text that parses but shows nothing. `root = Stack([missing])` names a statement that does not exist, `root = Stack([root])` names one that needs itself to resolve, and `garbage` has no entry at all. A missing reference alone leaves `getErrors()` empty. At stream end, valid statements without a `root`, such as `$a = 1` or `a = TextContent("hey")`, produce `no-root`. If the parser finds no statement at all (empty text, `garbage` or `root =`), `getErrors()` stays empty and `correctionMessage()` asks for a root statement. A prose reply such as `Sorry, I cannot help with that request.` also produces a correction. For an empty layout such as `root = Stack([])`, the correction explains that the root has no visible content. Read these properties on the FX thread after the final frame.

| Property | Meaning |
| --- | --- |
| `contentProperty()` / `hasContent()` | True when the tree shows something: text, data, an action, or a component that needs no arguments. False for `garbage`, `Stack([])` and `Stack([missing], "row")`. Layout options and closed modals do not count as content. |
| `unresolvedReferencesProperty()` / `getUnresolvedReferences()` | Sorted names that are used but never defined, such as `[missing]`. While streaming it also lists statements that have not arrived yet, and names in a cycle. |
| `cyclicReferencesProperty()` / `getCyclicReferences()` | Sorted names that are defined but cannot resolve because they reach themselves, such as `[root]` for `root = Stack([root])`, or `[a, b]` for `a = Stack([b])` and `b = Stack([a])`. Each cycle also adds a `RuntimeError` to `getErrors()` that lists its path, such as `Reference cycle: a → b → a`. Empty while streaming. |
| `incompleteProperty()` / `isIncomplete()` | True when the reply ended mid-statement, such as an unclosed call or string. What did arrive still renders. |

No content together with unresolved references usually means the model forgot statements, so ask it again. Cyclic references mean it wrote statements that contain each other. If neither kind of reference is present, check `correctionMessage()` to distinguish missing or malformed output from a valid empty layout.

Up to v0.3.0, a name in a cycle was listed as unresolved, as if it were never defined, and the cycle produced no error.

```java
// On the FX thread after setText(reply) or finish()
view.flush();
String correction = view.correctionMessage();
if (!view.hasContent() && !correction.isEmpty()) {
    System.out.println(correction);
}
```

### Override a component

Import `dev.openuifx.api.*`, `javafx.scene.Node` and `javafx.scene.control.Label`. Replace the first line of `start` with this code to render `TextContent` as a plain label.

```java
ComponentRegistry registry = StandardComponents.createRegistry();
registry.register("TextContent", new FxComponent() {
    @Override public Node create(UINode node, RenderContext ctx) {
        return new Label(node.props().string("text"));
    }

    @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Label label)) return false;
        label.setText(node.props().string("text"));
        return true;
    }
});
var view = new OpenUIView(StandardLibrary.load(), registry);
```

Return `true` to keep the mounted node. Return `false` only when it needs replacement. [Custom components](custom-components.md) walks through a complete renderer with state, an action and a test.

### Generate a prompt for a custom library

The checkout includes `dev.openuifx.LibrarySpec`. Use the same spec for your model and your view so that they agree on argument order. The JavaFX registry supplies renderers. The spec supplies names, types and descriptions.

For example, register a renderer named `Badge` using the label implementation above. Then add its schema to the standard library and allow it inside cards.

```java
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import java.util.Map;
```

```java
var badge = OpenUIValues.object("""
    {"type":"object","properties":{"text":{"type":"string"}},
     "required":["text"],"description":"A short status label."}
    """);
var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
        .add("Badge", badge, "Card.children")
        .build();
String systemMessage = spec.prompt(Map.of("bindings", true));
var view = new OpenUIView(spec.library(), registry);
view.setText("root = Stack([Card([Badge(\"New\")])])");
```

Send `systemMessage` as the system message. Use `spec.toSpec().toJson()` to persist the definition. For a new catalog start with `LibrarySpec.builder("RootName")`. Declare properties in positional order. A slot is a union of component references in `anyOf`, optionally under `items`. You can omit the property name when the parent has a single slot. Use `override` to replace a definition or `remove` to take components out of unions and groups. A derived library leaves the original unchanged.

For a stored assistant message, use `OpenUIMessage.parse(raw, false)` to read content, attributes and context. For a response with scripts, use `ResponseBundle.parse(raw, false)` and pass `bundle.program()` to `view.setText` when `bundle.complete()` is true. Pass the entire accumulated string and `true` while streaming. The decoder checks script metadata without executing code. Your tool provider implements the named tools.

`view.setParseResultListener` receives new parse results after the view displays them, while its window is showing. A hidden view delivers the latest result when it shows; read `view.getParseResult()` if the view is never shown. Use `view.setEditListener` to save component and action edits without echoing restored state or declared defaults. `OpenUISerializer.serialize(spec.library(), root)` accepts an evaluated `OpenUIElement` or a lang-core JSON element tree. Parsing and evaluating the output of an evaluated tree gives the same tree. Bindings come back as `$variable` and actions as `Action([...])` calls, but computed values such as `@Count(rows)` are written as their results, and `Query` and `Mutation` statements are not written. Use the JSON tree when you need to keep the expressions.

### Connect tools and assistant messages

Import `dev.openuifx.api.ToolProvider`, `dev.openuifx.api.AssistantListener`, `java.util.Map` and `java.util.concurrent.CompletableFuture`. Install the callbacks after creating `view`.

```java
ToolProvider tools = (tool, args) -> switch (tool) {
    case "tickets" -> CompletableFuture.completedFuture(Map.of("count", 7));
    default -> null;
};
view.setToolProvider(tools);

AssistantListener assistant = (message, context, formState) -> System.out.println(message);
view.addAssistantListener(assistant);
// To unsubscribe later, call view.removeAssistantListener(assistant).
```

`Query` and `Mutation` call the provider on the FX thread. Return promptly and complete the future with JSON-compatible data from any thread. Return `null` for an unknown tool.

#### Numbers arrive as `Double`

The language has one number type, as JavaScript does. Every number reaches Java as a `Double`: in `getState()`, state and edit listeners, tool arguments and action parameters. `Query("ticket", {id: 7}, {})` passes `{id=7.0}`, and `$count = 0` reads back as `0.0`. The type does not depend on the value, so a cast to `Double` never fails when the model writes `7.5` instead of `7`. Import `dev.openuifx.OpenUIValues` to print or count with these values.

```java
ToolProvider tickets = ToolProvider.of(Map.of("ticket", args -> {
    String path = "/tickets/" + OpenUIValues.text(args.get("id"));   // "/tickets/7", as String(7) in JavaScript
    Long id = OpenUIValues.wholeNumber(args.get("id"));               // 7, or null for 7.5 or "7"
    return CompletableFuture.completedFuture(Map.of("path", path, "id", id == null ? -1 : id));
}));
```

`OpenUIValues.text` prints any value as JavaScript's `String(value)` does, the same in every default locale. `OpenUIValues.toJava` converts a language value, such as a state declaration from `view.getParseResult().getStateDeclarations()`, to the same plain data `getState()` returns.

`setAssistantListener` replaces the default callback and leaves added listeners in place. The same pattern applies to `addActionListener` and `addUrlOpener`.

`@ToAssistant` delivers the message, optional JSON context and form state on the FX thread. Start the next request asynchronously. See the [core guide](../openui-fx/README.md) for URL handlers, custom actions and query status.
