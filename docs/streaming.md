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

## What a frame shows of an unfinished value

A string shows as it arrives, and so do strings that `+` joins: `TextContent("Hello " + "wor` shows `Hello wor`, and a finished reference such as `"Hello " + name` joins in once its name ends. Some unfinished values would show something the answer never has, so the view waits for them:

- a number, until its argument ends, so `1 + 2` never shows `1`;
- arithmetic, comparisons and ternaries, until the argument ends;
- a function call such as `@Count([...])` or `@Sort(xs, "", "desc")`, until its `)`, so a count never passes through 1 and 2 on its way to 3;
- an index or member chain, such as `rows[1].a`, until it ends.

While it waits, the view keeps its last frame. A component inside a ternary still streams, and shows in full once its `)` arrives. A long tail is shown after 256 characters only when it holds a component call. Arithmetic and other values wait to settle however long they are. [Held tails](spec-compatibility.md#tails-held-back-while-streaming-4) lists every rule.

## Two policies for unsettled values

There are two policies, and the finished view is the same under both.

| Policy | `root = TextContent("Total " + @Sum([1,2,3]))` while it streams | Use it when |
| --- | --- | --- |
| Settled values, the default | `Total`, then `Total 6` once `)` arrives | A reader may act on a frame: totals, counts, prices, a ternary that picks a control. |
| `view.setShowUnsettledValues(true)` | `Total 0`, `Total 1`, `Total 3`, `Total 6` as each number arrives | The earliest frame matters more than a passing wrong value, or you compare frames with another renderer built on the reference parser. |

The second policy shows exactly what the parser's implicit closing (spec §4) gives for each prefix. The one exception is an escape still arriving, such as `caf\u00`, which waits for its last character, since the spec leaves its value implementation-defined. It takes effect with the next chunk.

## Layout while streaming

Reserving space for tabs and pending fields reduced cumulative vertical movement in the [paced replay](benchmarks.md#first-keyboard-interaction-and-vertical-displacement). Flight booking went from 2,294 to 202 px and the ops dashboard from 1,169 to 46 px. Their first controls received a key after 1.41 s and 4.34 s respectively, including stream pacing. As spec §4 rule 5 requires, a child whose statement has not arrived leaves no hole or skeleton. Empty tables and charts show no "awaiting" text. `setHoldPendingSlots(true)` reserves space for pending children as an opt-in, but it changed no demo's measured movement.

## Regenerate the demo loop

Run `./gradlew :examples:hero` with FFmpeg on your path to regenerate the flight booking GIF. The [renderer](../examples/src/main/java/dev/openuifx/examples/HeroRenderer.java) streams a shorter version of the flight demo into a headless JavaFX stage using Monocle.

## Tests

The [verification page](verification.md#streaming-verification) summarizes the differential, widget, typing and fuzzer checks. The [streaming report](streaming-report.md) has the details.
