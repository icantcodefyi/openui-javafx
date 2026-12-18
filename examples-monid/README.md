# Answer desk

A small JavaFX app that answers questions with live data, on one [Monid](../docs/monid.md) key. You type a question. Gemini through Monid (`litescrape /google/gemini`) chooses the data endpoints and writes the answer as OpenUI Lang, and the answer renders as JavaFX tables and charts whose `Query("monid_run", ...)` calls run paid Monid endpoints on the same key. Under the question, a receipt lists each call, what Monid billed for it and the total for the answer.

<img alt="The answer desk replaying &quot;Should I visit Lisbon next week?&quot;: a receipt reading This answer cost $0.00122, with one Gemini call that wrote the view and two data calls, above a Lisbon forecast chart and table. The sidebar shows the wallet, the session budget and the answers so far." src="../docs/media/answer-desk.png" width="880">

## Run it

```sh
./gradlew :examples-monid:run
```

Without `MONID_API_KEY` the app replays four answers recorded live, and the header says it is a replay. It can only answer those four questions, and it bills nothing. With a key it answers any question and bills your wallet:

```sh
MONID_API_KEY="your-monid-key" ./gradlew :examples-monid:run
```

Without a display, `./gradlew -q -Pmonocle :examples-monid:run --args=--smoke` replays the first answer, checks that its receipts match the recording and prints `SMOKE OK`. `./gradlew :examples-monid:screenshot` writes the image above.

## The recorded answers

Each was asked live on 18 December 2026 (UTC). Gemini chose the endpoints.

| Question | Endpoints the answer ran | Billed |
| --- | --- | --- |
| Should I visit Lisbon next week? | `litescrape /google/gemini`, `crawl4ai /open-meteo/forecast`, `crawl4ai /google/news` | $0.00122 |
| What are people saying about the new Pixel? | `litescrape /google/gemini`, `litescrape /reddit/search` | $0.0003 |
| Best-rated ramen near Shibuya | `litescrape /google/gemini`, `crawl4ai /google/maps-places` | $0.00028 |
| Is Rust worth learning in 2027? | `litescrape /google/gemini`, `crawl4ai /google/news`, `litescrape /reddit/search` | $0.00042 |

The files in [`recorded/`](src/main/resources/dev/openuifx/answers/recorded) hold every request the app sent and every reply, with account fields such as `tenantId` removed. A replay sends the same requests through the same `MonidToolProvider` as a live run, so price checks, the budget and receipts all work as they did live. To record them again with your key, run `./gradlew --no-daemon :examples-monid:recordAnswers`; it runs headless and costs about a fifth of a cent.

## Money

The app reuses the provider's safety rather than adding its own. Each call is priced before it is sent and refused above $0.002 or past the session's $0.05 budget. The most a call may cost is reserved while it runs. Stop cancels the model call at Monid. Only read-only endpoints run.

## How it fits together

| File | What it does |
| --- | --- |
| [`AnswerView`](src/main/java/dev/openuifx/answers/AnswerView.java) | The window, the prompt that tells Gemini how to answer, and the receipt strip |
| [`AnswerDesk`](src/main/java/dev/openuifx/answers/AnswerDesk.java) | Starts the app live or as a replay, and the smoke, screenshot and record runs |
| [`Tape`](src/main/java/dev/openuifx/answers/Tape.java) | Records Monid traffic, and answers from a recording |
| [`RecordedAnswer`](src/main/java/dev/openuifx/answers/RecordedAnswer.java) | One recorded answer: the question, the traffic and what each run cost |

[`AnswerDeskTest`](src/test/java/dev/openuifx/answers/AnswerDeskTest.java) runs the app headless on the recordings. It replays each answer and checks its receipts against what Monid billed, and checks that a replay will not answer an unrecorded question, that Stop bills nothing and that the budget refuses the model call.
