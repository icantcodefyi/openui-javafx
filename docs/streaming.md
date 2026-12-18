# How streaming works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/streaming-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/streaming.svg">
  <img alt="The same JavaFX label shows He before the closing quote and Hello after the next chunk" src="svg/streaming.svg" width="880">
</picture>

This program streams a heading and a form in four chunks. Set up the project as in [getting started](getting-started.md), with `mainClass` set to `HelloStream`. Save this as `src/main/java/HelloStream.java` and run `./gradlew run`.

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.stage.Stage;

public class HelloStream extends Application {
    @Override public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        var scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        stage.setScene(new Scene(scroll, 640, 360));
        stage.show();

        view.push("root = Stack([hdr, frm])\n");
        view.push("hdr = TextContent(\"He");
        view.push("llo\")\nfrm = Form(\"f\", Buttons([]), [f1])\n");
        view.push("f1 = FormControl(\"City\", Input(\"city\"))\n");
        view.finish();
    }
}
```

The [streaming example test](../openui-fx-components/src/test/java/dev/openuifx/components/ComponentBehaviorTest.java) calls `view.flush()` on the FX thread after each chunk of this example. The label shows `He` before the closing quote arrives. It changes to `Hello` as the form appears. The next chunk adds the City field, which stays in place after `finish()`.

1. `OpenUIView` buffers incoming chunks. An on-demand `AnimationTimer` drains the queue on the FX thread.
2. `StreamParser` reads the partial program. `Session` evaluates props, bindings and form fields into a tree keyed by statement identity and location.
3. The [reconciler](../openui-fx/src/main/java/dev/openuifx/adapter/Reconciler.java) skips unchanged elements. It calls `update` when the key, component type and renderer match. It calls `create` for a new node or when `update` returns `false`.

The [architecture guide](architecture.md) follows one frame through each layer.

## Layout while streaming

Reserving space for tabs and pending fields reduced cumulative vertical movement in the [paced replay](benchmarks.md#first-keyboard-interaction-and-vertical-displacement). Flight booking went from 2,294 to 202 px and the ops dashboard from 1,169 to 46 px. Their first controls received a key after 1.41 s and 4.34 s respectively, including stream pacing. As spec §4 rule 5 requires, a child whose statement has not arrived leaves no hole or skeleton. Empty tables and charts show no "awaiting" text. `setHoldPendingSlots(true)` reserves space for pending children as an opt-in, but it changed no demo's measured movement.

## Regenerate the demo loop

Run `./gradlew :examples:hero` with FFmpeg on your path to regenerate the flight booking GIF. The [renderer](../examples/src/main/java/dev/openuifx/examples/HeroRenderer.java) streams a shorter version of the flight demo into a headless JavaFX stage using Monocle.

## Tests

The [verification page](verification.md#streaming-verification) summarizes the differential, widget, typing and fuzzer checks. The [streaming report](streaming-report.md) has the details.
