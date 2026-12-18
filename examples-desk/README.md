# Expense desk

A small JavaFX app with its own table of expense claims and an assistant beside it. The assistant's answers stream in as OpenUI Lang and render as native controls, and they work on the app's real data: buttons in an answer approve claims, a form in an answer sends a question to the person who filed a claim, and the table and the answer stay in step both ways.

<img alt="The expense table on the left with Hotel Arden selected. On the right, the assistant's answer lists the pending claims, offers an approval limit and has a form with Hotel Arden already chosen and a question typed in." src="../docs/media/desk.png" width="880">

## Run it

```sh
./gradlew :examples-desk:run
```

It needs no API key and starts by asking for a review of the pending claims. The assistant answers from two recorded replies, "Review pending claims" and "Spend by category", streamed a few characters at a time at about the pace of a hosted model. Type into the question field while the answer is still arriving.

To ask a model instead, set `OPENAI_API_KEY`, and `OPENAI_BASE_URL` and `OPENAI_MODEL` if you are not using OpenAI, then pass `--live`:

```sh
./gradlew :examples-desk:run --args=--live
```

Without a display, `./gradlew -q -Pmonocle :examples-desk:run --args=--smoke` streams the review, approves claims from the answer, checks the ledger and prints `SMOKE OK`. `./gradlew :examples-desk:screenshot` writes the image above.

## How it fits together

| File | What it does |
| --- | --- |
| [`Ledger`](src/main/java/dev/openuifx/desk/Ledger.java) | The app's data, and the tools that let `Query` and `Mutation` read and change it |
| [`ExpenseChip`](src/main/java/dev/openuifx/desk/ExpenseChip.java) | A custom component that shows one live claim and selects it in the table |
| [`DeskLibrary`](src/main/java/dev/openuifx/desk/DeskLibrary.java) | The standard library plus `ExpenseChip`, the prompt and the view |
| [`DeskView`](src/main/java/dev/openuifx/desk/DeskView.java) | The window, and every connection between the table and the answer |
| [`ScriptedAssistant`](src/main/java/dev/openuifx/desk/ScriptedAssistant.java) | The offline replies in [`replies/`](src/main/resources/dev/openuifx/desk/replies) |
| [`Assistant`](src/main/java/dev/openuifx/desk/Assistant.java) | The interface both assistants implement, and the live one |

The answer reads the ledger with a query and changes it with mutations. Each names a tool that `Ledger.tools()` serves with `ToolProvider.of`, so a tool is a plain Java method:

<!-- excerpt: examples-desk/src/main/resources/dev/openuifx/desk/replies/review.openui -->
```openui
pending = Query("pending_expenses", {revision: $revision},
  {rows: [], count: 0, total: "$0.00"})
approve = Mutation("approve_up_to", {limit: $limit})
ask = Mutation("ask_submitter", {id: $claim, question: $question})
```

The app talks back through the view's state. The row selected in the table becomes the answer's `$claim`, so the form starts on that claim, and a claim picked in the form is selected in the table. When the ledger changes for any reason, the app bumps `$revision`, and every query that passes it fetches again:

<!-- excerpt: examples-desk/src/main/java/dev/openuifx/desk/DeskView.java -->
```java
// Buttons in the answer such as "Review pending claims" ask the next question.
answer.setAssistantListener((message, context, form) -> ask(message));
// A claim picked in the answer's form is selected in the table.
answer.addStateListener(state -> {
    if (state.get("$claim") instanceof String id) ledger.find(id).ifPresent(this::reveal);
});
// Approving a row in the table refreshes every query in the answer that reads $revision.
ledger.expenses().addListener((ListChangeListener<Expense>) change ->
        answer.setState(Map.of("$revision", (double) ++revision)));
```

`ExpenseChip(id)` goes further. The model writes only the id, and the chip binds its text to the claim's status property, so it changes the moment someone approves the claim in the table. [Custom components](../docs/custom-components.md) explains the renderer contract it follows.

Pushing text into the view is the same for both assistants. `push` and `finish` accept calls from any thread, so the scripted assistant calls them from its timer thread and the live one from the HTTP client:

<!-- excerpt: examples-desk/src/main/java/dev/openuifx/desk/DeskView.java -->
```java
assistant.ask(text, answer::push, answer::finish, status::setText);
```

[`DeskTest`](src/test/java/dev/openuifx/desk/DeskTest.java) runs the app headless. It streams the scripted answer, approves claims from the answer and from the table, and types into the question field one key per chunk while the answer streams, then sends the question.
