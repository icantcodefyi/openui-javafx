# Monid data layer (`openui-fx-monid`)

`openui-fx-monid` connects OpenUI Lang `Query()` statements to the [Monid](https://monid.ai) gateway. A model can find any Monid endpoint, read its input fields and price, run it, and bind the rows and the receipt to native JavaFX tables and charts. The same module has a JavaFX panel that does the same steps by hand.

Runs cost real money, so the provider checks every price before it calls. It refuses a run whose price is open-ended or above the per-call cap, when you set one, and it stops at a session budget. Every run gives a receipt with the cost from Monid's own billing record.

The model that writes the program can come through Monid too. `MonidModel` asks Gemini through `litescrape /google/gemini`, so one Monid key writes the view and runs the endpoints it binds. See [One key for the model and the data](#one-key-for-the-model-and-the-data).

The [answer desk](../examples-monid/README.md) is an app built on this. Monid's search finds and prices the endpoints for a question, Gemini through Monid picks from them and writes the answer, and each answer shows every call as it runs, then a receipt with its total. With JDK 17 and JBang, run

```sh
jbang answers@icantcodefyi/openui-javafx
```

Without `MONID_API_KEY`, the desk replays four recorded answers. With a key, it makes paid live calls. To check a recorded answer and its receipt without a display, run `jbang answers-smoke@icantcodefyi/openui-javafx`.

To try it without a key, open **Monid tools** (`⌘5` / `Ctrl+5`) in the [Playground](playground.md). It replays calls recorded from the real API: nine endpoints across maps, search, news, Hacker News, weather, crypto prices, a page reader and Gemini.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="media/monid-tools-dark.png">
  <img alt="The Monid tools sheet: a form for crawl4ai /google/maps-reviews with the request and its exact price beside Run, five review rows, and a receipt with the billed cost, the estimate and the run id. The sidebar shows the wallet and a receipt for each run." src="media/monid-tools.png" width="880">
</picture>

## Quick start

Use the same version for both modules. The example uses `0.7.1`.

```kotlin
dependencies {
    implementation("io.github.icantcodefyi:openui-fx-components:0.7.1")
    implementation("io.github.icantcodefyi:openui-fx-monid:0.7.1")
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

The prompt teaches the model to discover, inspect and then run. For a model without function calls it lists seven endpoints that work well, with the fields their rows carry. It gives no prices, since prices change: the provider checks each one before a run. `systemPromptSnippet(endpoints)` takes your own list instead, such as the tools [`MonidToolFinder`](#finding-tools-for-a-question) found for a question.

## Any endpoint: discover, inspect, run

Four tools reach the whole Monid catalogue.

| Tool | Arguments | Result |
| --- | --- | --- |
| `monid_discover` | `query`, `limit` (1 to 20, default 10) | `{query, count, hidden, rows: [{provider, providerName, endpoint, description, price, priceUsd, priceType, status, p50Ms}]}` |
| `monid_inspect` | `provider`, `endpoint` | `{provider, endpoint, description, summary, price, priceUsd, priceNotes, docUrl, p50Ms, count, fields, rows}`. Each field has `name`, `in`, `type`, `required`, `description`, and `options`, `default`, `minimum` or `maximum` when the schema gives them. |
| `monid_run` | `provider`, `endpoint`, `input` | `{status, runId, count, rows, item, output, cost, costUsd, receipt}` |
| `monid_wallet` | none | `{balance, held, available, currency, text}` |

`monid_discover` leaves out endpoints whose cheapest call is above what a call may spend (the per-call cap, or what is left of the session budget when there is none), endpoints Monid marks as down, and endpoints that may change something (see [Read-only runs](#read-only-runs)). `hidden` counts the results filtered locally. `price` is a label such as `$0.00014 per call` or `$0.0002 per result + $0.00005 per call`.

`monid_run` takes the endpoint's body as `input`, or a map with `body`, `queryParams` and `pathParams`. Whole numbers are sent as JSON integers. When the output holds a list, each item becomes a flat row: `author: {name}` becomes `author_name`, a list of plain values becomes comma-separated text, and anything deeper becomes JSON text. An output that is a single object comes back as `item`.

Here a program runs two endpoints and shows what each cost. It is the first program the Playground sheet renders:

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

A result also keeps the endpoint's raw `output`, so a program can bind a long field whole, such as `page.output.content` from `keenable /v1/fetch`. Table cells in `rows` and `item` are cut at 400 characters.

The second program on the sheet reads three providers at once, for about $0.0021:

<!-- file: examples/src/main/resources/dev/openuifx/examples/monid/briefing.openui -->
```openui
root = Stack([header, storiesCard, weatherCard, coinsCard], "column", "m")

stories = Query("monid_run",
  {provider: "litescrape", endpoint: "/hackernews/stories",
   input: {queryParams: {feed: "top", limit: 8}}},
  {count: 0, rows: [], cost: ""})
weather = Query("monid_run",
  {provider: "crawl4ai", endpoint: "/open-meteo/forecast",
   input: {place: "Sydney", days: 7}},
  {count: 0, rows: [], cost: ""})
coins = Query("monid_run",
  {provider: "crawl4ai", endpoint: "/coingecko/markets",
   input: {limit: 8}},
  {count: 0, rows: [], cost: ""})

header = CardHeader(
  "Morning briefing",
  "Three Monid endpoints, three providers, one key")

storiesCard = Card([
  InlineHeader("Hacker News front page",
    "litescrape /hackernews/stories  /  billed " + stories.cost),
  HorizontalBarChart(stories.rows.title,
    [Series("Points", stories.rows.score)], "grouped", "Points"),
  Table([
    Col("Story", stories.rows.title),
    Col("Points", stories.rows.score, "number"),
    Col("Comments", stories.rows.descendants, "number"),
    Col("By", stories.rows.by)
  ])
])

weatherCard = Card([
  InlineHeader("Sydney, next seven days",
    "crawl4ai /open-meteo/forecast  /  billed " + weather.cost),
  LineChart(weather.rows.date,
    [Series("High", weather.rows.temp_max), Series("Low", weather.rows.temp_min)],
    "natural", "Day", "°C"),
  Table([
    Col("Day", weather.rows.date),
    Col("Weather", weather.rows.weather),
    Col("Rain chance %", weather.rows.precipitation_chance, "number")
  ])
])

coinsCard = Card([
  InlineHeader("Largest coins by market cap",
    "crawl4ai /coingecko/markets  /  billed " + coins.cost),
  Table([
    Col("Coin", coins.rows.name),
    Col("Symbol", coins.rows.symbol),
    Col("Price USD", coins.rows.price, "number"),
    Col("24 h %", coins.rows.change_24h, "number"),
    Col("Market cap USD", coins.rows.market_cap, "number")
  ])
])
```

The third, `research.openui`, puts a Google search, Google News headlines and a page read as Markdown side by side.

The same calls are plain Java methods that return a `CompletableFuture`: `discover(query, limit)`, `inspect(provider, endpoint)`, `run(provider, endpoint, input)`, `wallet()`, and `quote(provider, endpoint, input)`, which runs the price check without running the endpoint.

## Prices, budget and receipts

Before a run, the provider reads the endpoint's price from `/v1/inspect`. Inspections are free and kept until `clearCache()`. It works out the most one call can cost for this input:

- `PER_CALL` is the amount. The figure is exact.
- `PER_RESULT` is the amount times the count the input asks for, from `limit`, `maxResults`, `maxItems` or a similar field in the body or the query parameters, or from the schema's default for it, plus any `flatFee`. The figure is an estimate. With no count anywhere, the price is open-ended.
- `TIERED` uses the tier whose condition the input meets, such as `price: true`, or the default tier. The figure is exact.
- `PER_UNIT_MATRIX` uses the variant the input selects, such as a `route`. When the input selects none, it takes the dearest variant and calls the figure an estimate.

The run is refused with `MonidException` code `COST_LIMIT`, and nothing is sent, when the price is open-ended, when the figure is above `maxCost`, or when it would take the session past `sessionBudget`. The message says which and gives the figures.

There is no per-call cap unless you set one: a call may use what is left of the session budget, which stays the hard limit. The provider sends Monid a `maxCost` of the figure plus a quarter, at least $0.00001 more, so a small price change does not block the run, and never more than the cap or what is left of the budget. That amount is reserved until the run is billed, so calls made at once can never take the session past its budget, even if a price rises after the quote.

```java
var monid = MonidToolProvider.builder(apiKey)
        .maxCost(0.002)                          // optional: the most one call may cost, in USD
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

`addRunListener` hears about each run as it happens: `PRICED` with the quote and the amount reserved, just before it is sent; `REFUSED` when a check stops it; then `FINISHED` with the receipt, or `FAILED`. Events share an id per run, so an app can show a row that reads "running" and fill in the billed cost when it settles.

Each finished run produces a `MonidReceipt`: provider, endpoint, status, the billed cost, the estimate from the price check, time, run id, and whether it came from the cache. The billed cost comes from Monid's record, `billing.actualCost`, then `billing.reportedCost`, then `cost`. A cached result has its own receipt with a cost of zero. Listeners run on the JavaFX application thread when the toolkit is running. The result carries the receipt as `receipt`, so a program can bind `places.cost` or `places.receipt.runId`. `spentUsd()` and `receipts()` give the session totals.

### Restarts

Runs in flight live in memory, so a crash or a quit could lose track of a run Monid is still billing. Give the builder a directory and the provider keeps them on disk too:

```java
var monid = MonidToolProvider.builder(apiKey).journal(Path.of(appDataDir)).build();
monid.reconcile().thenAccept(r -> log.append(r + "\n"));   // checked, settled, cleared, still open
```

`monid-runs.jsonl` gets a line before each run is sent, one when Monid gives it a run id, and one when it settles. Lines hold the provider, endpoint, a digest of the input, the reservation and the run id; never the input, the key or the rows. On the next start, runs that were open hold their reservation against the budget again, and `reconcile()` resolves them without sending anything. It reads each one with `GET /v1/runs/:runId`, or, when its run id never came back, looks for it as a [lost request](#prices-budget-and-receipts) is looked for. A run that ended is counted once and its result cached. A run still going stays open, and the next identical call resumes it instead of paying again. A request Monid never received is cleared. A run already counted is never counted again, and lines older than a day are dropped. A write that fails stops the run before it is sent, with code `JOURNAL_ERROR`.

## Finding tools for a question

`MonidToolFinder` finds the endpoints for a question at the moment it is asked, so an app needs no list of its own:

```java
var finder = new MonidToolFinder(monid, new MonidModel(monid));
finder.find("Should I visit Lisbon next week?").thenAccept(found ->
        model.ask(MonidModel.systemPrompt(found.promptSection()), null, found.question()));
```

Monid's search matches endpoint descriptions, so a whole question finds poor matches. The finder first asks the model, for $0.00015, for two to four short catalogue searches, such as "daily weather forecast" and "news headlines search". It runs each with `/v1/discover`, takes the best matches from each in turn, leaves out Monid's free presets and endpoints that answer with a model, and reads each one's price and fields with `/v1/inspect`. It keeps up to six endpoints that only read, whose price an input can bound, and whose cheapest call the budget can pay for. `promptSection()` lists them with their price and fields for the model. Without a planner, the question itself is the search. When discover fails or finds nothing usable, it falls back to the seven endpoints of the snippet, priced the same way, and `fallback()` says why.

## Read-only runs

By default the provider runs only endpoints that read. Monid's inspect replies carry no read-only flag today, so the provider reads every sign there is:

- a `readOnly: false` or `sideEffects` field, if Monid adds one;
- a `DELETE`, `PUT` or `PATCH` method;
- a category or tag such as `payments` or `send`;
- a verb such as `send`, `create`, `delete`, `purchase` or `upload` in the endpoint path, so `agentmail /send-messages` and `lob /letters/send` are refused.

A refused run fails with code `SIDE_EFFECTS`, and nothing is sent. `monid_inspect` returns `readOnly`. By default the provider sends `"readonly": true` to `/v1/discover` and checks the results again locally. With `allowSideEffects(true)` it omits the filter to search all endpoints.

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

Failures complete the future with `MonidException`. Its `errorCode` is one of `COST_LIMIT` (a refused price, the budget, a `402`, or Monid's own `MAX_COST_EXCEEDED`), `SIDE_EFFECTS` (an endpoint that may change something), `RATE_LIMITED` (`429`), `UNAUTHORIZED` (`401`, `403`), `NOT_FOUND` (`404`), `TIMEOUT`, `RUN_PENDING` (a status check failed; calling again resumes the run), `RUN_UNVERIFIED` (a lost request could not be matched to a run), `JOURNAL_ERROR` (the journal could not be written, so nothing was sent), `UPSTREAM_ERROR`, `INVALID_ARGS`, `INVALID_RESPONSE` or `TRANSPORT_ERROR`. Successful results are cached in memory by request. Failures are not.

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

For a set of recorded endpoints, `MonidReplay.recordings` builds the resolver. It answers inspect and run for each recording, and answers a search with the recorded endpoints that share a word with it:

```java
var replay = MonidReplay.recordings(List.of(
        new MonidReplay.Recording("crawl4ai", "/open-meteo/forecast", inspectJson, runJson)),
        (method, path, body) -> null);   // everything else: 404
```

The Playground's **Monid tools** sheet works this way. Its recordings, under `examples/src/main/resources/dev/openuifx/examples/monid/` and listed in `replay.json`, came from the live API. There is an inspection and one run of each of nine read-only endpoints:

| Endpoint | Recorded input | Billed |
| --- | --- | --- |
| `crawl4ai /google/maps-places` | coffee near Sydney NSW, 8 places | $0.00013 |
| `crawl4ai /google/maps-reviews` | 5 reviews of the Sydney Opera House | $0.00014 |
| `litescrape /google/search` | "javafx charts library" | $0.00015 |
| `crawl4ai /google/news` | JavaFX headlines | $0.00012 |
| `litescrape /hackernews/stories` | the front page | $0.00015 |
| `crawl4ai /open-meteo/forecast` | Sydney, 7 days | $0.00095 |
| `crawl4ai /coingecko/markets` | the 8 largest coins | $0.00099 |
| `keenable /v1/fetch` | openjdk.org/projects/openjfx as Markdown | $0.001 |
| `litescrape /google/gemini` | the morning briefing prompt | $0.00015 |

Rows were trimmed to eight or fewer, reviewer names were replaced, and account fields such as `tenantId` were removed. There are also two discover replies for Google Maps searches and the wallet. Each endpoint answers every run with its recorded result, whatever the input, under a run id of its own, and the wallet falls by what the session spends.

The sheet opens with the search done and the reviews endpoint filled in. Press Run to get the rows and a receipt. Search for *weather*, *hacker news*, *crypto*, *news*, *search*, *fetch* or *gemini* to find the others; each form starts with the input its run was recorded with. Below the panel, four buttons pick the OpenUI program: **Places and reviews**, **Morning briefing**, **Research desk**, and **Written by Gemini**, which asks Gemini through Monid for the briefing and renders its reply. The sidebar shows the wallet, the session's spend and a receipt for each run.

## Playground modes

Sheet 07, **Live data via Monid**, binds `Query("monid_run")` to two paid read-only endpoints, `crawl4ai /google/maps-places` ($0.00013 a run) and `litescrape /hackernews/stories` ($0.00015), and replays their recorded runs through the provider. Switch the city to watch the places query run again and update the chart and table.

For live calls, export `MONID_API_KEY` with your model settings before you start the Playground:

```sh
MONID_API_KEY="your-monid-key" \
OPENAI_API_KEY="your-llm-key" \
OPENAI_MODEL="gpt-4o-mini" \
./gradlew :examples:run
```

**Monid tools** then calls the live API. In **Live** (`⌘3` / `Ctrl+3`), a `[ MONID ]` tag shows in the toolbar, every streamed view gets the provider, and the prompt snippet goes into the system prompt. Each run a view makes adds a receipt line to the session log.

With `MONID_API_KEY` alone, Live mode writes views with Gemini through Monid. **Settings** switches between **OpenAI-compatible** and **Gemini via Monid**. The log shows the price check before the call, a line when the reply arrives with its length and time, and a receipt for the call and for every run the view makes:

```text
TOOL  /  model litescrape /google/gemini · $0.00015 exact · waiting for the whole reply
TOOL  /  model reply · 2,042 characters, whole, after 19.1 s · prompt 31,159 of 32,000 characters, without its examples and cards sections
RECEIPT  /  litescrape /google/gemini  /  billed $0.00015  /  estimated $0.00015  /  19.1 s  /  run 01MA5M1V
```

```sh
MONID_API_KEY="your-monid-key" ./gradlew :examples:run
``` Ask for *"Coffee places in Melbourne with ratings and a chart of review counts"*, or *"Find an endpoint for Google Maps reviews and show its price"*.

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

## One key for the model and the data

`MonidModel` reaches a text model through Monid, so an app needs no model key of its own. It uses `litescrape /google/gemini`, which returns a completed reply from Gemini for $0.00015 a call. We chose it from Monid's catalogue on price, speed and fit:

| Endpoint | Price | Typical time | Why not |
| --- | --- | --- | --- |
| `litescrape /google/gemini` | $0.00015 per call, exact | 13 to 31 s in our runs | Chosen. One prompt of up to 32,000 characters. |
| `dataforseo /ai/chatgpt-response`, `/ai/claude-response`, `/ai/gemini-response` | $0.0006 plus token cost | 3 to 5 s | Rejected a 41,000-character `system_message` (`Invalid Field`); answers are capped at 1,024 tokens. |
| `mrscraper /gemini/ask` | $0.001 per call | 14 s | Seven times the price for the same consumer Gemini. |
| `serpapi /google/gemini` | $0.015 per call | | A hundred times the price. |

```java
var monid = MonidToolProvider.builder(apiKey).timeout(Duration.ofSeconds(90)).build();
var model = new MonidModel(monid);
var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
view.setToolProvider(monid);

model.ask(MonidModel.systemPrompt(), null, "Coffee places in Sydney with a chart of review counts")
     .thenAccept(reply -> Platform.runLater(() -> {
         view.push(reply.text());
         view.finish();
     }));
```

Each call goes through `MonidToolProvider.run`, so it is priced before it is sent, counts against the session budget and leaves a receipt. `model.quote()` gives the price check alone. Give the provider a request timeout of 90 seconds: Gemini can take up to 50 seconds to answer, and Monid holds the request open until it does.

The Live system prompt and the Monid snippet together are about 42,000 characters, more than the endpoint takes. `MonidModel.prompt` leaves out sections in a fixed order until the prompt fits: the worked examples, then the card blocks, then forms. Today it drops the first two and sends about 31,200 characters. A follow-up carries the previous program when it fits. The endpoint keeps no conversation, so a longer program is left out and the model starts afresh.

The endpoint does not stream. The whole reply arrives at once, and the view renders it in one pass through the same parser a stream uses. The Playground says so on the log line for each reply. The answer desk shows the wait instead: each step as it happens, the model call with its price and a running count of seconds, then the reply pushed into the view a piece at a time, with its queries held until all of it is in.

We tried it on four prompts through the real API, with the system prompt above. Each reply was a complete program, between 13 and 31 seconds, for $0.00015. Two calls sent at the same moment failed with a 503 from the scraper and were not billed; sent again one at a time, they worked.

| Prompt | Result |
| --- | --- |
| Coffee places in Melbourne with ratings and a chart of review counts | A chart and a table bound to `Query("monid_run", crawl4ai /google/maps-places)`. No errors. |
| Compare this week's top posts in r/java and r/kotlin with a chart of upvotes | Two `reddit_top` queries, a grouped chart and tabs with a table each. No errors. |
| Create an engineering sprint dashboard with velocity bar chart, blockers callout, and status table | Metrics, a callout, a chart and a table with status tags. One error: `wrap` passed one place early, as `justify`. The renderer reports it and draws the rest. |
| Morning briefing: the top Hacker News stories by score, the 7-day forecast for Sydney, and the top crypto coins by market cap | Three tabs bound to three endpoints from three providers. No errors. |

The replies are under `examples/src/test/resources/dev/openuifx/examples/monid/`, and a test renders each one.

## Running tests

Unit tests use recorded replies and no network. One test renders each Gemini reply above and checks its errors. The panel tests run JavaFX under Monocle, so no window opens. The live tests run only when `MONID_API_KEY` is set. They search, inspect and read the wallet, which are free. One paid run, about $0.00014, also needs `MONID_LIVE_PAID=1`:

```sh
./gradlew :openui-fx-monid:test
MONID_API_KEY="your-monid-key" ./gradlew :openui-fx-monid:test --rerun-tasks
MONID_API_KEY="your-monid-key" MONID_LIVE_PAID=1 ./gradlew :openui-fx-monid:test --rerun-tasks
```
