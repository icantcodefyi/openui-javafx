# How streaming works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="svg/streaming-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="svg/streaming.svg">
  <img alt="The same JavaFX label shows He before the closing quote and Hello after the next chunk" src="svg/streaming.svg" width="880">
</picture>

The view renders each chunk as it arrives and patches the controls already on screen, so people can use a form while the model is still writing it. This page shows what a frame looks like while the text is unfinished.

This program streams a heading and a form in four chunks. To run it, set up the project as in [getting started](getting-started.md), with `mainClass` set to `HelloStream`, save this as `src/main/java/HelloStream.java` and run `./gradlew run`.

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

The label shows `He` before the closing quote arrives, then `Hello` as the form appears. The next chunk adds the City field, which stays in place after `finish()`. The [streaming example test](../openui-fx-components/src/test/java/dev/openuifx/components/ComponentBehaviorTest.java) checks each of these frames.

1. `OpenUIView` buffers incoming chunks. An on-demand `AnimationTimer` drains the queue on the FX thread.
2. `StreamParser` reads the partial program. `Session` evaluates props, bindings and form fields into a tree keyed by statement identity and location.
3. The [reconciler](../openui-fx/src/main/java/dev/openuifx/adapter/Reconciler.java) skips unchanged elements. It calls `update` when the key, component type and renderer match. It calls `create` for a new node or when `update` returns `false`.

The [architecture guide](architecture.md) follows one frame through each layer.

## What a frame shows of an unfinished value

Text shows as it arrives. A value that would flash a wrong number on its way to the right one waits until it can no longer change.

A string shows as it arrives, and so do strings that `+` joins: `TextContent("Hello " + "wor` shows `Hello wor`, and a finished reference such as `"Hello " + name` joins in once its name ends. The view waits for:

- a number, until its argument ends, so `1 + 2` never shows `1`;
- arithmetic, comparisons and ternaries, until the argument ends;
- a function call such as `@Count([...])` or `@Sort(xs, "", "desc")`, until its `)`, so a count never passes through 1 and 2 on its way to 3;
- an index or member chain, such as `rows[1].a`, until it ends;
- a value computed from a statement that is still streaming or not written yet, until that statement ends.

The last rule covers the order OpenUI's prompt asks for, root first and data last:

```openui
root = Card([header, body])
body = TextContent("Body " + total)
total = @Sum(prices)
prices = [1, 2, 3.5, 40]
```

`body` is finished long before `prices`, and the parser closes the list at each prefix, so the sum would pass through 0, 1, 3 and 6.5 on its way to 46.5. The view shows `Body` until `prices` ends, then `Body 46.5`. [Details](#details) covers how far a hold reaches.

## Images while streaming

An image starts loading while the reply streams, as soon as its URL can no longer change. That is once the stream has passed the end of its string: the closing quote and the token after it, so no `+` can extend it. In `Image("Ridge", "https://example.com/ridge.png")` the request goes out when `)` arrives. A URL joined from parts waits for its last part, and one computed from a statement still streaming or not written yet waits for that statement. A partial URL is never requested, and a URL is requested once, so `finish()` does not load it again. A Markdown image loads once its `)` arrives. [StreamingImageLoadTest](../openui-fx-components/src/test/java/dev/openuifx/components/StreamingImageLoadTest.java) streams images, image blocks, galleries and list items in random chunks and checks every request.

## Two policies for unsettled values

There are two policies, and the finished view is the same under both.

| Policy | `root = TextContent("Total " + @Sum([1,2,3]))` while it streams | Use it when |
| --- | --- | --- |
| Settled values, the default | `Total`, then `Total 6` once `)` arrives | A reader may act on a frame: totals, counts, prices, a ternary that picks a control. |
| `view.setShowUnsettledValues(true)` | `Total 0`, `Total 1`, `Total 3`, `Total 6` as each number arrives | The earliest frame matters more than a passing wrong value, or you compare frames with another renderer built on the reference parser. |

Under the default, a value waits only on what evaluation reaches. `TextContent(true ? "Ready" : later)` shows `Ready` before `later` arrives, and so does `name || later` once `name` is a finished, non-empty string. A condition still arriving holds the value, and so does a taken branch that names one.

The second policy shows exactly what the parser's implicit closing (spec §4) gives for each prefix, including totals over data still arriving. The exceptions are an escape still arriving, such as `caf\u00`, which waits for its last character, since the spec leaves its value implementation-defined, and half a surrogate pair. A change takes effect at once: the next `flush()` shows the text read so far under the new policy, with no new chunk.

## Layout while streaming

Reserving space for tabs and pending fields reduced cumulative vertical movement in the [paced replay](benchmarks.md#first-keyboard-interaction-and-vertical-displacement). Flight booking went from 2,294 to 202 px and the ops dashboard from 1,169 to 46 px. Their first controls received a key after 1.41 s and 4.34 s respectively, including stream pacing. As spec §4 rule 5 requires, a child whose statement has not arrived leaves no hole or skeleton. Empty tables and charts show no "awaiting" text. `setHoldPendingSlots(true)` reserves space for pending children as an opt-in, but it changed no demo's measured movement.

## Regenerate the demo loop

Run `./gradlew :examples:hero` with FFmpeg on your path to regenerate the flight booking GIF. The [renderer](../examples/src/main/java/dev/openuifx/examples/HeroRenderer.java) streams a shorter version of the flight demo into a headless JavaFX stage using Monocle.

## Details

A value counts as computed when it goes through a function call, an operator, a comparison or a ternary before it reaches a component. It shows only the strings a `+` joined before the waiting operand. A required text prop with nothing settled yet, such as the text of `Tag(@Count(open) + " open")`, shows an empty string, so the component stays on screen while its data arrives. Items need no commas between them (spec §1.5): the held value ends where the next operand starts, so in `Stack([TextContent("Keep") total + 1])` only `total + 1` waits. Components that read the data directly still stream: a table's rows, a column plucked with `rows.id`, an `@Each` over the list, and a stack's children each appear as they arrive.

A string shows its text as the parser reads it. A string with only JSON escapes decodes them, raw line breaks included. A string with an escape JSON does not know, such as `\d` in a regular expression, keeps its text as written, as the parser keeps it. A frame shows a string as the parser would read the text so far. Half a surrogate pair at the end of a chunk waits for its other half.

While it waits, the view keeps its last frame. A component inside a ternary still streams, and shows in full once its `)` arrives. A long tail is shown after 256 characters only when it holds a component call. Arithmetic and other values wait to settle however long they are. [Held tails](spec-compatibility.md#tails-held-back-while-streaming-4) lists every rule.

## Tests

The [verification page](verification.md#streaming-verification) summarizes the differential, widget, typing and fuzzer checks. The [streaming report](streaming-report.md) has the details.
