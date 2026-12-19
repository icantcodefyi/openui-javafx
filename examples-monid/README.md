# Answer desk

A small JavaFX app that answers questions with live data, on one [Monid](../docs/monid.md) key. You type a question, and the app finds the tools for it in Monid's catalogue at that moment: Gemini through Monid (`litescrape /google/gemini`) turns the question into a few catalogue searches, `/v1/discover` runs them, and `/v1/inspect` reads each match's price and fields. Gemini then chooses from those endpoints and writes the answer as OpenUI Lang, and the answer renders as JavaFX tables and charts whose `Query("monid_run", ...)` calls run the chosen endpoints on the same key.

Under the question, each call is listed with its price while it runs, then with what Monid billed, and the total for the answer. Gemini replies all at once after 10 to 40 seconds, so the app says what it is waiting for and counts the seconds, then shows the reply arriving a piece at a time.

[Watch it in 57 seconds](https://youtu.be/1i4Jo31YKW0).

<img alt="The answer desk replaying &quot;Should I visit Lisbon next week?&quot;: a receipt reading This answer cost $0.00137, with one Gemini call that chose the searches, one that wrote the view and two data calls, then the searches and the tools they found, above a Lisbon forecast chart and table. The sidebar shows the wallet, the session budget and the answers so far." src="../docs/media/answer-desk.png" width="880">

## Run it

With JDK 17 and [JBang](https://www.jbang.dev/download/), run

```sh
jbang answers@icantcodefyi/openui-javafx
```

Without `MONID_API_KEY`, the desk replays four recorded answers for free. With a key, it answers live and bills your wallet.

To check the first answer and its receipt without a display, run

```sh
jbang answers-smoke@icantcodefyi/openui-javafx
```

This always uses a recording and prints `SMOKE OK` with the question, tool count, call count and cost.

From a checkout, use `./gradlew :examples-monid:run` or `./gradlew -q -Pmonocle :examples-monid:run --args=--smoke`. `./gradlew :examples-monid:screenshot` writes the image above.

## The recorded answers

Each was asked live on 19 December 2026 (UTC). Gemini chose the searches, and then the data endpoints from what the searches found. Each answer made two Gemini calls.

| Question | Searches | Data endpoints the answer ran | Billed |
| --- | --- | --- | --- |
| Should I visit Lisbon next week? | daily weather forecast, news headlines, flight prices, hotel prices | `crawl4ai /open-meteo/forecast`, `crawl4ai /google/news` | $0.00137 |
| What are people saying about the new Pixel? | Reddit and other forums, news headlines, product reviews, search trends | `scrapecreators /reddit/search`, `crawl4ai /google/news` | $0.0023 |
| Best-rated ramen near Shibuya | local places, restaurant ratings and reviews, Reddit recommendations, ramen web search | `litescrape /google/local` | $0.00045 |
| Is Rust worth learning in 2027? | job postings, Reddit discussions, Hacker News discussions, developer trends | `crawl4ai /indeed/jobs`, `litescrape /reddit/search` | $0.00054 |

The files in [`recorded/`](src/main/resources/dev/openuifx/answers/recorded) hold every request the app sent and every reply, with account fields such as `tenantId` removed: the searches, the price checks, both Gemini calls and the data runs. A replay sends the same requests through the same `MonidToolProvider` as a live run, so finding tools, price checks, the budget and receipts all work as they did live, with no network. A search replays with the endpoints its recording priced. To record them again with your key, run `./gradlew --no-daemon :examples-monid:recordAnswers`; it runs headless, gives each question a budget of $0.01, and cost about half a cent for all four.

## Money

The app reuses the provider's safety rather than adding its own. Each call is priced before it is sent, and one whose price is open-ended, or that would take the session past its $0.05 budget, is refused. There is no smaller cap per call: a call may use what is left of the budget. The most a call may cost is reserved while it runs. Stop cancels the call in progress at Monid, and Stop while the answer appears keeps its data from being fetched. Only read-only endpoints run.

Live, the app keeps runs in progress in a journal in its data folder (`~/Library/Application Support/Answer Desk` on macOS, `%APPDATA%\Answer Desk` on Windows, `~/.local/share/answer-desk` on Linux, or `ANSWER_DESK_HOME`). If it quits during a run, the next start asks Monid how each open run ended before anything is sent, counts the ones that finished once, and says what it found.

## How it fits together

| File | What it does |
| --- | --- |
| [`AnswerView`](src/main/java/dev/openuifx/answers/AnswerView.java) | The window, the prompt that tells Gemini how to answer, each step as it happens, and the receipt strip |
| [`AnswerDesk`](src/main/java/dev/openuifx/answers/AnswerDesk.java) | Starts the app live or as a replay, and the smoke, screenshot and record runs |
| [`Tape`](src/main/java/dev/openuifx/answers/Tape.java) | Records Monid traffic, and answers from a recording |
| [`RecordedAnswer`](src/main/java/dev/openuifx/answers/RecordedAnswer.java) | One recorded answer: the question, the traffic and what each run cost |

[`AnswerDeskTest`](src/test/java/dev/openuifx/answers/AnswerDeskTest.java) runs the app headless on the recordings. It replays each answer and checks its receipts against what Monid billed and that its data came from the tools Monid's search found. It also checks that each step shows while it runs, that the answer appears in pieces before its data is fetched, that Stop bills nothing and fetches nothing, that a failed search falls back to a short list, that a replay will not answer an unrecorded question, and that the budget refuses the model call.
