# Getting started

You'll run a small app that streams OpenUI Lang into a JavaFX window, look at its files, and test it without a window. You need JDK 17 or newer and Git.

## 1. Run the example

```sh
git clone https://github.com/icantcodefyi/openui-javafx.git
cd openui-javafx/examples-hello
./gradlew run
```

On Windows, run `gradlew.bat run`. With Maven, run `mvn javafx:run` in the same folder.

A card titled "First stream" appears. Every 300 ms the app adds a chunk, and the text reads "Hello" before its closing quote arrives, then "Hello from JavaFX!". No API key is needed.

`examples-hello` gets the renderer from Maven Central, as your own project would, so you can copy the folder to start one. Leave out `checkout.gradle.kts`, which only the repository build uses. CI builds the folder with Gradle and Maven on every push, and a test checks that this page shows the same files.

## 2. The build

Add JavaFX Controls and `io.github.icantcodefyi:openui-fx-components` from [Maven Central](https://central.sonatype.com/namespace/io.github.icantcodefyi). It brings in the core renderer and the parser.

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

repositories { mavenCentral() }

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }

dependencies {
    implementation("io.github.icantcodefyi:openui-fx-components:0.4.17")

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

The same project as a `pom.xml`. The surefire settings run tests on Monocle, and the `openui.version` property sets the renderer version in one place.

<details>
<summary>pom.xml</summary>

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
    <openui.version>0.4.17</openui.version>
  </properties>

  <dependencies>
    <dependency>
      <groupId>org.openjfx</groupId>
      <artifactId>javafx-controls</artifactId>
      <version>21.0.6</version>
    </dependency>
    <dependency>
      <groupId>io.github.icantcodefyi</groupId>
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

</details>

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

- `new OpenUIView(library, registry)` creates the view. It extends `VBox`, so it goes anywhere a node can. `StandardComponents.createView()` is a shorter way to write the same line.
- `view.push(chunk)` adds model output. Call it from any thread. The view renders on the next JavaFX pulse.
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

Run `./gradlew test` or `mvn test`. The test feeds the same chunks to a view that is not on screen, and checks the text after each one.

Four habits keep JavaFX tests simple:

- Start the toolkit once per JVM. `Platform.startup` throws if it is already running, so the test catches that.
- Touch the view only on the JavaFX thread. `onFxThread` runs a block there and waits for the result.
- Call `flush()` instead of sleeping. It applies queued chunks and renders in one step.
- Find controls by style class, such as `.openui-text-content` for `TextContent` and `.openui-card` for `Card`.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| `JavaFX runtime components are missing` | The IDE ran `main` on a class that extends `Application`. Run `./gradlew run` or `mvn javafx:run`, or launch from a separate class whose `main` calls `Application.launch(HelloStream.class, args)`. |
| `The JavaFX toolkit is not running` | Create the view in `Application.start`, or call `Platform.startup` first, as the test does. |
| A window opens during tests, or `Unable to open DISPLAY` on Linux | Add `org.testfx:openjfx-monocle:17.0.10` and the three system properties shown above. That version works with JavaFX 21 on JDK 17. |
| An empty view and no errors | The reply has no `root = ...` statement, or the view is not in a shown scene. On the FX thread, call `view.flush()` and read `view.correctionMessage()`. See [detect an unusable reply](embedding.md#detect-an-unusable-reply). |

[Host API details](host-api.md#troubleshooting) lists a few more messages.

## Next steps

- [Embedding the view](embedding.md) connects a real model, shows chat replies, keeps state and calls your tools.
- [Custom components](custom-components.md) adds a widget of your own.
- [Architecture](architecture.md) explains how text becomes controls.
- The [API reference](https://javadoc.io/doc/io.github.icantcodefyi/openui-fx/0.4.17) lists every public type. For other modules, replace `openui-fx` in the address with `openui-fx-components` or `openui-fx-monid`.
