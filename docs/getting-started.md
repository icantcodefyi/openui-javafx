# Getting started

This guide runs a small app that streams OpenUI Lang into a JavaFX window, then shows the files behind it and a test that runs without a window. You need JDK 17 or newer and Git. Gradle or Maven downloads JavaFX and the renderer.

## 1. Run the example

```sh
git clone https://github.com/icantcodefyi/openui-javafx.git
cd openui-javafx/examples-hello
./gradlew run
```

On Windows, run `gradlew.bat run`. With Maven, run `mvn javafx:run` in the same folder.

A card appears with the heading **First stream**. Every 300 ms the app adds a chunk. The label shows **Hello** before the closing quote arrives, then **Hello from JavaFX!**. No API key is needed.

`examples-hello` is a standalone project. It gets the renderer from JitPack, as your own project would, so you can copy the folder to start one. Leave out `checkout.gradle.kts`, which only the repository build uses. CI builds it with Gradle and with Maven on every push, and a test checks that this page shows the same files.

## 2. The build

The renderer is published on [JitPack](https://jitpack.io/#icantcodefyi/openui-javafx). Versions are Git tags and keep the leading `v`. This guide uses `v0.4.16`. The `openui-fx-components` artifact brings in the core renderer and the parser. Your build adds JavaFX Controls.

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
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.16")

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

The folder includes the Gradle wrapper, so `./gradlew` works without installing Gradle.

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
    <openui.version>v0.4.16</openui.version>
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

## 3. Stream into a window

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

Three calls do the work:

- `new OpenUIView(library, registry)` creates a JavaFX node. `OpenUIView` extends `VBox`, so it goes anywhere a node can. `StandardComponents.createView()` is a shorter way to write the same line.
- `view.push(chunk)` appends model output. Call it from any thread. The view renders on the next JavaFX pulse.
- `view.finish()` ends the message. The next `push` starts a new one.

## 4. Test without a window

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
| `The JavaFX toolkit is not running` | `push` or `setText` ran before JavaFX started, for example in `main` or a plain unit test. | Create the view in `Application.start`, or call `Platform.startup` first, as in the test. |
| `Toolkit already initialized` | A second test class called `Platform.startup`. | Catch the `IllegalStateException`, as `startJavaFx` does. |
| `flush() must run on the JavaFX application thread` | `flush()` ran on the test thread. | Wrap the call in `Platform.runLater`, or use `onFxThread`. |
| A gray `Unsupported component · Name` label | The registry has no renderer for that name. | Use `StandardComponents.createRegistry()`, or register a renderer. See [custom components](custom-components.md). |
| A component is missing and `getErrors()` lists `unknown-component` | The library does not define that name, so the view drops the call. | Add it to the library, or call `setUnknownComponentRenderer` to show a notice where it was written. See [custom components](custom-components.md). |
| A window opens during tests, or `Unable to open DISPLAY` on Linux | Monocle is missing from the test runtime or its properties are not set. | Add `org.testfx:openjfx-monocle:17.0.10` and the three system properties shown above. Version 17.0.10 works with JavaFX 21 on JDK 17. |
| `Unsupported JavaFX configuration: classes were loaded from 'unnamed module'` | Tests put JavaFX on the class path. | Nothing. The warning is harmless in tests. |
| An empty view and no errors | The reply has no `root = ...` statement, or the view is not in a shown scene. | On the FX thread, call `view.flush()` and read `view.correctionMessage()`. See [detect an unusable reply](embedding.md#detect-an-unusable-reply). |

## Next steps

- [Embedding the view](embedding.md) connects a real model, renders chat replies, restores state, adds tools and themes the view.
- [Architecture](architecture.md) explains how text becomes controls and where to change what.
- [Custom components](custom-components.md) builds a rating widget with streaming updates, state, an action, theming and a test.
- The [API reference](https://javadoc.jitpack.io/com/github/icantcodefyi/openui-javafx/openui-fx/v0.4.16/javadoc/) lists every public type. Replace `openui-fx` with `openui-fx-components` or `openui-fx-monid`, and `v0.4.16` with another tag, for other modules and versions.
