# Show your first OpenUI card

Use JDK 17 and a desktop session. From a checkout, run the [hello app](../examples-hello/src/main/java/dev/openuifx/hello/HelloStream.java) with the Gradle wrapper.

```sh
./gradlew :examples-hello:run
```

A card appears with the heading **First stream**. Every 300 ms the app adds a chunk. The label shows **Hello** before the closing quote arrives, then **Hello from JavaFX!**. The program is bundled with the app. No API key is needed.

## Install in your own project

Choose a [release tag](https://github.com/icantcodefyi/openui-javafx/releases) and keep the leading `v`. The examples target the next tag, `v0.4.4`. [JitPack](https://docs.jitpack.io/building/#multi-module-projects) builds each tag on the first request. The components module brings in the core renderer and parser. Your app supplies JavaFX Controls.

### Gradle

Use this `build.gradle.kts` for a Java application with Gradle 8.14.3.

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
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.4")
}
application { mainClass.set("dev.openuifx.hello.HelloStream") }
```

### Maven

Add these entries under `<project>` in `pom.xml`. Merge them with existing sections if present.

```xml
<properties>
  <maven.compiler.release>17</maven.compiler.release>
  <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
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
    <version>v0.4.4</version>
  </dependency>
</dependencies>
<build>
  <plugins>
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
```

If you supply every renderer yourself, use `com.github.icantcodefyi.openui-javafx:openui-fx:v0.4.4` and build your own `ComponentRegistry`.

## Run the app

Save this as `src/main/java/dev/openuifx/hello/HelloStream.java`. Run `./gradlew run` or `mvn javafx:run` from your project.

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
    @Override public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setPadding(new Insets(16));
        stage.setScene(new Scene(view, 420, 180));
        stage.setTitle("OPENUI/FX");
        stage.show();

        var chunks = List.of(
            "root = Card([header, body])\n",
            "header = CardHeader(\"First stream\")\n",
            "body = TextContent(\"Hello",
            " from",
            " JavaFX!\")"
        );
        var next = chunks.iterator();
        var timer = new Timeline(new KeyFrame(Duration.millis(300), e -> view.push(next.next())));
        timer.setCycleCount(chunks.size());
        timer.setOnFinished(e -> view.finish());
        timer.play();
    }

    public static void main(String[] args) { launch(args); }
}
```

## Embed the view

`OpenUIView` extends `VBox`. Add it to an existing layout or put it in a `ScrollPane` with `setFitToWidth(true)` for long messages.

- Create the view, register callbacks and read properties on the JavaFX application thread. Observe `streamingProperty()` for progress and `errorsProperty()` for diagnostics.
- Call `push(delta)` from any thread. The view batches consecutive chunks until the next pulse. Call `finish()` once at the end. The next push starts a new message. For tests, call `flush()` on the FX thread to apply pending changes immediately.
- Use `setText(program)` for a complete message, `applyPatch(patch)` for an edit and `reset()` to clear the session. All three accept calls from any thread. During streaming, patches merge in order at `finish()`. Replacing the stream with `setText` or `reset` discards waiting patches.

The [flight booking test](../openui-fx/src/test/java/dev/openuifx/adapter/TypingDuringStreamingTest.java) keeps the same passenger field mounted as chunks arrive. It checks focus, caret and selection through `finish()`. If a renderer replaces a field, the new control can lose those details.

For an OpenAI-compatible stream, send `StandardLibrary.prompt()` as the system message. Pass each decoded `choices[0].delta.content` string to `view.push`. Call `view.finish()` on completion. The [hello source](../examples-hello/src/main/java/dev/openuifx/hello/HelloStream.java) shows how to replace the timer with the [Playground SSE client](../examples/src/main/java/dev/openuifx/examples/OpenAICompatibleSseClient.java). The client lives in the examples module.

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

Return `true` to keep the mounted node. Return `false` only when it needs replacement.

### Generate a prompt for a custom library

The checkout includes `dev.openuifx.LibrarySpec`. Use the same spec for your model and your view so that they agree on argument order. The JavaFX registry supplies renderers. The spec supplies names, types and descriptions.

For example, register a renderer named `Badge` using the label implementation above. Then add its schema to the standard library and allow it inside cards.

```java
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.LibrarySpec;
import java.util.Map;
```

```java
var badge = (OpenUIObject) OpenUIValue.Companion.fromJson("""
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

`view.setParseResultListener` receives new parse results after the view displays them. Use `view.setEditListener` to save component and action edits without echoing restored state or declared defaults. `OpenUISerializer.serialize(spec.library(), root)` accepts an evaluated `OpenUIElement` or a lang-core JSON element tree. Parsing and evaluating the output of an evaluated tree gives the same tree. Bindings come back as `$variable` and actions as `Action([...])` calls, but computed values such as `@Count(rows)` are written as their results, and `Query` and `Mutation` statements are not written. Use the JSON tree when you need to keep the expressions.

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

`setAssistantListener` replaces the default callback and leaves added listeners in place. The same pattern applies to `addActionListener` and `addUrlOpener`.

`@ToAssistant` delivers the message, optional JSON context and form state on the FX thread. Start the next request asynchronously. See the [core guide](../openui-fx/README.md) for URL handlers, custom actions and query status.
