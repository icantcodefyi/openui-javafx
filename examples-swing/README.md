# Swing tickets

A plain Swing window with a list of support tickets and an assistant's answer beside it. The answer is an `OpenUIView` inside a `JFXPanel`, so it sits in a Swing layout like any other component.

## Run it

```sh
./gradlew :examples-swing:run
```

It needs no API key. Press **Ask the assistant** and a recorded answer streams in a few characters at a time. Select a ticket in the list and the answer shows it. Press **Close the selected ticket** in the answer and the list marks it closed.

Without a display, `./gradlew -q -Pmonocle :examples-swing:run --args=--smoke` runs the same steps and prints `SMOKE OK`. See [testing without a display](#testing-without-a-display) for what it leaves out.

## Two threads

Swing code runs on the event dispatch thread (EDT), and JavaFX code on the JavaFX application thread. Each side changes only its own objects and hands work to the other.

| From | To | How |
| --- | --- | --- |
| EDT | JavaFX | `Platform.runLater`, to create the view and give the panel its scene |
| Any thread | The view | `push`, `finish`, `setState` and `reset`, which queue their work for the FX thread |
| JavaFX | EDT | `SwingUtilities.invokeLater`, for tools that read or change the Swing model |
| Model thread | EDT | `SwingUtilities.invokeLater`, to enable the button again |

Creating the first `JFXPanel` starts JavaFX. The view is made on the FX thread, then the Swing listeners are added on the EDT:

<!-- excerpt: examples-swing/src/main/java/dev/openuifx/swing/TicketsApp.java -->
```java
var host = new JFXPanel();  // creating the first JFXPanel starts JavaFX
// JavaFX nodes are made on the FX thread, then the Swing listeners are added on the EDT.
Platform.runLater(() -> {
    var answer = new TicketAnswer(tickets);
    var scroll = new ScrollPane(answer.view());
    scroll.setFitToWidth(true);
    host.setScene(new Scene(scroll));
    SwingUtilities.invokeLater(() -> wire(list, ask, answer));
});
```

The answer reads the list with a `Query` and changes it with a `Mutation`. Each names a tool. The view calls tools on the FX thread, so each one moves to the EDT and completes its future there. The view takes the result back to the FX thread itself:

<!-- excerpt: examples-swing/src/main/java/dev/openuifx/swing/TicketAnswer.java -->
```java
// The view calls tools on the FX thread. Each one hops to the EDT to use the Swing model.
view.setToolProvider(ToolProvider.of(Map.of(
        "open_tickets", args -> onSwing(this::openTickets),
        "close_ticket", args -> onSwing(() -> close(OpenUIValues.text(args.get("id")))))));
```

<!-- excerpt: examples-swing/src/main/java/dev/openuifx/swing/TicketAnswer.java -->
```java
private static CompletableFuture<Object> onSwing(Supplier<Object> work) {
    return CompletableFuture.supplyAsync(work, SwingUtilities::invokeLater);
}
```

The selection goes the other way, as the answer's `$ticket` state. `setState` accepts calls from any thread, so the list's listener calls it directly:

<!-- excerpt: examples-swing/src/main/java/dev/openuifx/swing/TicketAnswer.java -->
```java
void select(Ticket ticket) {
    selected = ticket == null ? "none" : ticket.id();
    view.setState(Map.of("$ticket", selected));
}
```

## Files

| File | What it does |
| --- | --- |
| [`TicketsApp`](src/main/java/dev/openuifx/swing/TicketsApp.java) | The window, `wire`, which connects the list and the button to the answer, and the smoke run |
| [`TicketAnswer`](src/main/java/dev/openuifx/swing/TicketAnswer.java) | The recorded answer, the two tools and the stream. It needs no window |
| [`TicketAnswerTest`](src/test/java/dev/openuifx/swing/TicketAnswerTest.java) | Streams the answer, selects tickets and closes one, headless |

## Testing without a display

The test and the smoke run use `java.awt.headless=true` and JavaFX on Monocle. Headless Swing cannot create a `JFrame`, and a `JFXPanel` throws `HeadlessException` when it gets a scene, because it sets up drag and drop. So both show the view in a JavaFX stage instead. Everything else is what the window uses: the list model, `JList` and `JButton` on the EDT, and `wire`. The test also checks that the list model changes only on the EDT.
