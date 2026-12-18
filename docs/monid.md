# Monid data layer (`openui-fx-monid`)

`openui-fx-monid` connects OpenUI Lang `Query()` statements to the [Monid](https://monid.ai) gateway. A model can find any Monid endpoint, read its input fields and price, run it, and bind the rows and the receipt to native JavaFX tables and charts. The same module has a JavaFX panel that does the same steps by hand.

Runs cost real money, so the provider checks every price before it calls. It refuses a run whose price is open-ended or above the per-call cap, and it stops at a session budget. Every run gives a receipt with the cost from Monid's own billing record.

To try it without a key, open **Monid tools** (`⌘5` / `Ctrl+5`) in the [Playground](playground.md). It replays calls recorded from the real API.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="media/monid-tools-dark.png">
  <img alt="The Monid tools sheet: a form for crawl4ai /google/maps-reviews with the request and its exact price beside Run, five review rows, and a receipt with the billed cost, the estimate and the run id. The sidebar shows the wallet and a receipt for each run." src="media/monid-tools.png" width="880">
</picture>

## Quick start

Use the same version for both modules. The example uses `0.5.0`.

```kotlin
dependencies {
    implementation("io.github.icantcodefyi:openui-fx-components:0.5.0")
    implementation("io.github.icantcodefyi:openui-fx-monid:0.5.0")
}
```

Inside this repository, depend on `project(":openui-fx-monid")`.

Register `MonidToolProvider` on an `OpenUIView` and append `MonidToolProvider.systemPromptSnippet()` to your system prompt:

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.monid.MonidToolProvider;

var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
MonidToolProvider.fromEnv().ifPresent(view::setToolProvider);

String systemPrompt = StandardLibrary.prompt() + MonidToolProvider.systemPromptSnippet();
```

The prompt teaches the model to discover, inspect and then run, and names two endpoints that work well.

## Any endpoint: discover, inspect, run

Four tools reach the whole Monid catalogue.

| Tool | Arguments | Result |
| --- | --- | --- |
| `monid_discover` | `query`, `limit` (1 to 20, default 10) | `{query, count, hidden, rows: [{provider, providerName, endpoint, description, price, priceUsd, priceType, status, p50Ms}]}` |
| `monid_inspect` | `provider`, `endpoint` | `{provider, endpoint, description, summary, price, priceUsd, priceNotes, docUrl, p50Ms, count, fields, rows}`. Each field has `name`, `in`, `type`, `required`, `description`, and `options`, `default`, `minimum` or `maximum` when the schema gives them. |
| `monid_run` | `provider`, `endpoint`, `input` | `{status, runId, count, rows, item, output, cost, costUsd, receipt}` |
| `monid_wallet` | none | `{balance, held, available, currency, text}` |

`monid_discover` leaves out endpoints whose cheapest call is above the per-call cap, endpoints Monid marks as down, and endpoints that may change something (see [Read-only runs](#read-only-runs)). `hidden` counts them. `price` is a label such as `$0.00014 per call` or `$0.0002 per result + $0.00005 per call`.

`monid_run` takes the endpoint's body as `input`, or a map with `body`, `queryParams` and `pathParams`. Whole numbers are sent as JSON integers. When the output holds a list, each item becomes a flat row: `author: {name}` becomes `author_name`, a list of plain values becomes comma-separated text, and anything deeper becomes JSON text. An output that is a single object comes back as `item`.

Here a model's program runs two endpoints and shows what each cost. It is the program the Playground sheet renders:

<!-- file: examples/src/main/resources/dev/openuifx/examples/monid/any-endpoint.openui -->
```openui
root = Stack([header, placesCard, reviewsCard], "column", "m")

places = Query("monid_run",
  {provider: "crawl4ai", endpoint: "/google/maps-places",
   input: {query: "coffee", location: "Sydney NSW", limit: 8}},
  {count: 0, rows: [], cost: "", receipt: {runId: "", ms: 0}})
reviews = Query("monid_run",
  {provider: "crawl4ai", endpoint: "/google/maps-reviews",
   input: {place: "ChIJ3S-JXmauEmsRUcIaWtf4MzE", limit: 5}},
  {count: 0, rows: [], cost: "", receipt: {runId: "", ms: 0}})

header = CardHeader(
  "Any Monid endpoint from OpenUI Lang",
  "Query(\"monid_run\")  /  rows and receipt bound in place")

placesCard = Card([
  InlineHeader("Coffee near Sydney Harbour",
    "crawl4ai /google/maps-places  /  billed " + places.cost),
  HorizontalBarChart(places.rows.name,
    [Series("Reviews", places.rows.review_count)],
    "grouped", "Reviews"),
  Table([
    Col("Name", places.rows.name),
    Col("Rating", places.rows.rating, "number"),
    Col("Reviews", places.rows.review_count, "number"),
    Col("Street", places.rows.street),
    Col("Category", places.rows.category)
  ]),
  TextContent("Run " + places.receipt.runId + " in " + places.receipt.ms + " ms", "small")
])

reviewsCard = Card([
  InlineHeader("Sydney Opera House reviews",
    "crawl4ai /google/maps-reviews  /  billed " + reviews.cost),
  Table([
    Col("Rating", reviews.rows.rating, "number"),
    Col("Review", reviews.rows.text)
  ]),
  TextContent("Run " + reviews.receipt.runId + " in " + reviews.receipt.ms + " ms", "small")
])
```

The same calls are plain Java methods that return a `CompletableFuture`: `discover(query, limit)`, `inspect(provider, endpoint)`, `run(provider, endpoint, input)`, `wallet()`, and `quote(provider, endpoint, input)`, which runs the price check without running the endpoint.

## Prices, budget and receipts

Before a run, the provider reads the endpoint's price from `/v1/inspect`. Inspections are free and kept until `clearCache()`. It works out the most one call can cost for this input:

- `PER_CALL` is the amount. The figure is exact.
- `PER_RESULT` is the amount times the count the input asks for, from `limit`, `maxResults`, `maxItems` or a similar field in the body or the query parameters, or from the schema's default for it, plus any `flatFee`. The figure is an estimate. With no count anywhere, the price is open-ended.
- `TIERED` uses the tier whose condition the input meets, such as `price: true`, or the default tier. The figure is exact.
- `PER_UNIT_MATRIX` uses the variant the input selects, such as a `route`. When the input selects none, it takes the dearest variant and calls the figure an estimate.

The run is refused with `MonidException` code `COST_LIMIT`, and nothing is sent, when the price is open-ended, when the figure is above `maxCost`, or when it would take the session past `sessionBudget`. The message says which and gives the figures. The cap is also sent to Monid as `maxCost`, lowered to what is left of the budget.

```java
var monid = MonidToolProvider.builder(apiKey)
        .maxCost(0.002)                          // the most one call may cost, in USD
        .sessionBudget(0.05)                     // the most all runs together may cost
        .pollInterval(Duration.ofSeconds(2))     // how often to ask about a 202 run
        .runTimeout(Duration.ofMinutes(3))       // how long to wait for one run
        .timeout(Duration.ofSeconds(45))         // per HTTP request
        .cacheTtl(Duration.ofMinutes(15))
        .build();

monid.addReceiptListener(receipt -> log.append(receipt + "\n"));
```

When Monid answers a run with `202`, the provider polls `GET /v1/runs/:runId` until the run completes or fails. Reaching `runTimeout` stops polling but keeps the run id, and calling the same run again resumes polling that run id instead of starting a second paid run.

Two identical calls made at once share one paid run, but each caller gets its own future. Cancelling one leaves the others waiting. When the last caller cancels:

- before the run was sent, nothing is sent and its reservation in the budget is freed;
- after it was sent, the provider stops it with `POST /v1/runs/:runId/stop` and watches it until Monid says how it ended. The reservation stays until then. The receipt says what Monid billed, marked stopped. A run that finished before the stop arrived is kept in the cache, since it was paid for.

An identical call made while a cancelled run is still being stopped waits for the stop to settle, then starts again with the real cost counted, so it can never take the session past its budget. If the stop cannot be confirmed, the run id is kept, and that call resumes the run instead of starting another.

If the request to start a run fails in transit, Monid may still have started it. Monid's run request takes no idempotency key, so the next identical call reads `GET /v1/runs` for runs of the same endpoint created within a minute, and reads each one's stored input with `GET /v1/runs/:runId`. It resumes a run only when that input equals its own. When there is no such run, it sends the request again. When a candidate's input cannot be read, it never guesses: the call fails with `RUN_UNVERIFIED`, naming the candidate runs, and nothing is sent again.

Each finished run produces a `MonidReceipt`: provider, endpoint, status, the billed cost, the estimate from the price check, time, run id, and whether it came from the cache. The billed cost comes from Monid's record, `billing.actualCost`, then `billing.reportedCost`, then `cost`. A cached result has its own receipt with a cost of zero. Listeners run on the JavaFX application thread when the toolkit is running. The result carries the receipt as `receipt`, so a program can bind `places.cost` or `places.receipt.runId`. `spentUsd()` and `receipts()` give the session totals.

## Read-only runs

By default the provider runs only endpoints that read. Monid's inspect replies carry no read-only flag today, so the provider reads every sign there is:

- a `readOnly: false` or `sideEffects` field, if Monid adds one;
- a `DELETE`, `PUT` or `PATCH` method;
- a category or tag such as `payments` or `send`;
- a verb such as `send`, `create`, `delete`, `purchase` or `upload` in the endpoint path, so `agentmail /send-messages` and `lob /letters/send` are refused.

A refused run fails with code `SIDE_EFFECTS`, and nothing is sent. `monid_inspect` returns `readOnly`, and discover leaves those endpoints out. To allow them, build the provider with `allowSideEffects(true)`.

## Native panel

`MonidToolPanel` is a JavaFX control for the same steps by hand:

```java
var panel = new MonidToolPanel(monid);
panel.search("google maps reviews");
```

It has a search field and a table of discover results sorted by price, with columns for status and typical time when Monid gives one. Choosing a row reads the endpoint and builds a `MonidSchemaForm`. The form has a spinner for integers and numbers, a combo box for a fixed set of values, a check box for a flag, and a text field for text and for lists written comma-separated. Required fields are marked, and Run checks every field first. An optional field left empty is not sent.

Beside Run, the panel shows the price for the current input, marked exact or estimated, and says when the run would be refused. Run stays disabled while the chosen endpoint is read, and a slow reply for an endpoint chosen earlier never replaces the current one. Ticking a flag that moves the endpoint into a dearer tier updates it at once. Below, it shows the request it will send. After a run, the rows fill a table and the receipt shows the billed cost next to the estimate.

`MonidSchemaForm` also works alone. Build it from `MonidSchemaForm.fields(inspection)`, call `validate()`, then pass `input()` to `run`.

## Presets

Six free tools from Monid's `sft` provider stay available under short names. They return normalized rows ready for charts:

| OpenUI tool | Monid endpoint (`sft`) | Arguments | Normalized output |
| --- | --- | --- | --- |
| `reddit_top` | `/free/reddit/subreddit-posts` | `subreddit` (required, accepts `java` or `r/java`), `sort` (`top` \| `hot` \| `new`, default `top`), `limit` (1–25, default 8), `postedWithin` (only when `sort` is `top`, `yesterday` \| `this-week` \| `this-month` \| `this-year` \| `all-time`) | `{subreddit, sort, count, rows: [{rank, id, title, shortTitle, subreddit, author, upvotes, comments, postedAt, date, url, text}]}` |
| `reddit_post` | `/free/reddit/post` | `url` (or `post` / `id`, required) | `{id, title, subreddit, author, upvotes, upvoteRatio, comments, postedAt, date, url, text, thumbnailUrl}` |
| `reddit_comments` | `/free/reddit/comments` | `url` (or `post` / `id`, required), `limit` (1–25, default 10) | `{count, rows: [{id, author, text, upvotes, replies, depth, postedAt, date}]}` |
| `reddit_search` | `/free/reddit/search` | `query` (required), `limit` (1–10, default 8), `postedWithin` (optional) | `{query, count, rows: [{rank, id, title, shortTitle, subreddit, author, upvotes, comments, postedAt, date, url, text}]}` |
| `youtube_search` | `/free/youtube/search` | `query` (required), `limit` (1–10, default 8) | `{query, count, rows: [{rank, id, title, shortTitle, channel, author, views, likes, comments, durationSeconds, duration, postedAt, date, url, thumbnailUrl, text}]}` |
| `youtube_video` | `/free/youtube/video` | `id` (or `video` / `url`, required) | `{id, title, channel, author, views, likes, comments, durationSeconds, duration, postedAt, date, url, thumbnailUrl, text}` |

```openui
$sub = "java"
posts = Query("reddit_top", {subreddit: $sub, limit: 8}, {subreddit: "java", count: 0, rows: []})
chart = BarChart(posts.rows.shortTitle, [Series("Upvotes", posts.rows.upvotes)], "grouped", "Post", "Upvotes")
tbl = Table([Col("Title", posts.rows.title), Col("Author", posts.rows.author), Col("Upvotes", posts.rows.upvotes, "number")])
root = Stack([chart, tbl])
```

Unknown tool names return `null` per the `ToolProvider` contract, so you can compose `MonidToolProvider` with your own tools.

## Keys and errors

The key comes from `MONID_API_KEY` through `fromEnv()`, or from the builder. It is sent only in the `Authorization` header. It never appears in `toString()`, logs or error messages.

Failures complete the future with `MonidException`. Its `errorCode` is one of `COST_LIMIT` (a refused price, the budget, a `402`, or Monid's own `MAX_COST_EXCEEDED`), `SIDE_EFFECTS` (an endpoint that may change something), `RATE_LIMITED` (`429`), `UNAUTHORIZED` (`401`, `403`), `NOT_FOUND` (`404`), `TIMEOUT`, `RUN_PENDING` (a status check failed; calling again resumes the run), `RUN_UNVERIFIED` (a lost request could not be matched to a run), `UPSTREAM_ERROR`, `INVALID_ARGS`, `INVALID_RESPONSE` or `TRANSPORT_ERROR`. Successful results are cached in memory by request. Failures are not.

## Replay without a key

`MonidReplay` is an `HttpClient` that answers Monid requests from recorded JSON. Give it to the builder and the whole provider runs offline, price checks, budget and receipts included:

```java
var monid = MonidToolProvider.builder("replay")
        .httpClient(new MonidReplay((method, path, body) -> switch (path) {
            case "/v1/discover" -> Files.readString(Path.of("discover.json"));
            case "/v1/inspect" -> Files.readString(Path.of("inspect.json"));
            case "/v1/run" -> Files.readString(Path.of("run.json"));
            default -> null;   // 404
        }, Duration.ofMillis(350)))
        .build();
```

The Playground's **Monid tools** sheet works this way. Its recordings, under `examples/src/main/resources/dev/openuifx/examples/monid/`, came from the live API: two discover queries, the inspections of `crawl4ai /google/maps-reviews` and `crawl4ai /google/maps-places`, one run of each ($0.00014 and $0.00013), and the wallet. Reviewer names were replaced and account fields removed. The replay answers every run of those two endpoints with the recorded result, and the wallet falls by what the session spends.

The sheet opens with the search done and the reviews endpoint filled in. Press Run to get the rows and a receipt. Below the panel, the OpenUI program above runs both endpoints through `Query("monid_run")`. The sidebar shows the wallet, the session's spend and a receipt for each run.

## Playground modes

Sheet 07, **Live data via Monid**, replays the presets: switch the subreddit to watch `Query("reddit_top")` run again and update the chart and table.

For live calls, export `MONID_API_KEY` with your model settings before you start the Playground:

```sh
MONID_API_KEY="your-monid-key" \
OPENAI_API_KEY="your-llm-key" \
OPENAI_MODEL="gpt-4o-mini" \
./gradlew :examples:run
```

**Monid tools** then calls the live API. In **Live** (`⌘3` / `Ctrl+3`), a `[ MONID ]` tag shows in the toolbar, every streamed view gets the provider, and the prompt snippet goes into the system prompt. Each run a view makes adds a receipt line to the session log. Ask for *"Coffee places in Melbourne with ratings and a chart of review counts"*, or *"Find an endpoint for Google Maps reviews and show its price"*.

## Live mode: the model calls the tools

In Live mode the model does not have to know an endpoint in advance. The chat request carries `monid_discover`, `monid_inspect` and `monid_run` as OpenAI-compatible function tools. The model can search the catalogue, read an endpoint's fields and price, and run it once with a small `limit` to see the real field names. Then it writes the program and binds the same call with `Query("monid_run", ...)`. That second run comes from the cache and costs nothing.

Each call runs off the JavaFX thread through the same provider, so a model's run passes the same price check, budget and read-only check, and leaves a receipt. The model gets compact JSON back: at most five rows, long text cut, no raw output. Each call adds a line to the session log above the output:

```text
TOOL  /  discover “coffee near sydney” · 5 endpoints · 3 hidden
TOOL  /  inspect crawl4ai /google/maps-places · $0.00013 exact
TOOL  /  run crawl4ai /google/maps-places · 5 rows · billed $0.00013
```

Several calls in one reply run at once. After four rounds of calls the model is asked to answer. Only the answer's text reaches the view: text in a reply is held until a line starts an OpenUI statement, so a preamble before tool calls, such as `Checking limit=5`, never reaches it. Stop cancels the calls still running, and a call nobody waits for is not sent or is stopped at Monid; a call still running after four minutes is cancelled the same way.

The view runs a reply's `Query` statements only when the reply has streamed to the end. Pressing Stop keeps what has streamed so far on screen, but its queries never run, so Stop never starts a paid call. Without a Monid key, Live mode sends no tools. When an endpoint answers `400` and names tools, the request is sent once more without them.

The tools work in any app. `MonidChatTools.toolsJson()` is the `tools` array, and `new MonidChatTools(monid).call(name, argumentsJson)` runs one call and gives its result for the `tool` message and its log line. The Playground's loop is `OpenAICompatibleSseClient.streamCompletion` with a `Tools` argument.

## Running tests

Unit tests use recorded replies and no network. The panel tests run JavaFX under Monocle, so no window opens. The live tests run only when `MONID_API_KEY` is set. They search, inspect and read the wallet, which are free. One paid run, about $0.00014, also needs `MONID_LIVE_PAID=1`:

```sh
./gradlew :openui-fx-monid:test
MONID_API_KEY="your-monid-key" ./gradlew :openui-fx-monid:test --rerun-tasks
MONID_API_KEY="your-monid-key" MONID_LIVE_PAID=1 ./gradlew :openui-fx-monid:test --rerun-tasks
```
