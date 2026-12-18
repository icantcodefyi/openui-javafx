# Monid data layer (`openui-fx-monid`)

`openui-fx-monid` connects OpenUI Lang `Query()` statements directly to the [Monid](https://monid.ai) tool gateway (`POST https://api.monid.ai/v1/run`). A model streams a native JavaFX layout with `Query(...)` bindings, and `MonidToolProvider` fetches live data asynchronously, normalizes nested provider responses into flat rows, and updates mounted JavaFX tables and charts in place.

Queries run once streaming finishes. The provider fetches Reddit or YouTube data and turns the results into rows for JavaFX tables and charts. It caches responses in memory and applies a timeout and a per-call `maxCost` limit. To try it offline, replay **Live data via Monid** in the [Playground](playground.md).

## Quick start

Use the same published tag for both modules. The example uses `v0.4.11`.

```kotlin
dependencies {
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:v0.4.11")
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-monid:v0.4.11")
}
```

Inside this repository, depend on `project(":openui-fx-monid")`.

Register `MonidToolProvider` on an `OpenUIView` and append `MonidToolProvider.systemPromptSnippet()` to your LLM system prompt:

```java
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.monid.MonidToolProvider;

var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
MonidToolProvider.fromEnv().ifPresent(view::setToolProvider);

String systemPrompt = StandardLibrary.prompt() + MonidToolProvider.systemPromptSnippet();
```

When a model streams an OpenUI program like:

```openui
$sub = "java"
posts = Query("reddit_top", {subreddit: $sub, limit: 8}, {subreddit: "java", count: 0, rows: []})
chart = BarChart(posts.rows.shortTitle, [Series("Upvotes", posts.rows.upvotes)], "grouped", "Post", "Upvotes")
tbl = Table([Col("Title", posts.rows.title), Col("Author", posts.rows.author), Col("Upvotes", posts.rows.upvotes, "number")])
root = Stack([chart, tbl])
```

`OpenUIView` renders the shell immediately with the default `rows: []` and invokes `MonidToolProvider` on the FX thread. The provider starts an asynchronous HTTP request. The view reconciles the `BarChart` and `Table` in place when Monid responds. Changing `$sub` through a `Select` re-runs the `Query` automatically.

## Curated tools

All six tools use Monid's free `sft` (*Simple Free Tools*) provider ($0/call, subject to Monid's workspace free-tier rate limits) and return flat, JSON-compatible maps ready for OpenUI Lang array plucking:

| OpenUI tool | Monid endpoint (`sft`) | Arguments | Normalized output |
| --- | --- | --- | --- |
| `reddit_top` | `/free/reddit/subreddit-posts` | `subreddit` (required, accepts `java` or `r/java`), `sort` (`top` \| `hot` \| `new`, default `top`), `limit` (1–25, default 8), `postedWithin` (only when `sort` is `top`, `yesterday` \| `this-week` \| `this-month` \| `this-year` \| `all-time`) | `{subreddit, sort, count, rows: [{rank, id, title, shortTitle, subreddit, author, upvotes, comments, postedAt, date, url, text}]}` |
| `reddit_post` | `/free/reddit/post` | `url` (or `post` / `id`, required) | `{id, title, subreddit, author, upvotes, upvoteRatio, comments, postedAt, date, url, text, thumbnailUrl}` |
| `reddit_comments` | `/free/reddit/comments` | `url` (or `post` / `id`, required), `limit` (1–25, default 10) | `{count, rows: [{id, author, text, upvotes, replies, depth, postedAt, date}]}` |
| `reddit_search` | `/free/reddit/search` | `query` (required), `limit` (1–10, default 8), `postedWithin` (optional) | `{query, count, rows: [{rank, id, title, shortTitle, subreddit, author, upvotes, comments, postedAt, date, url, text}]}` |
| `youtube_search` | `/free/youtube/search` | `query` (required), `limit` (1–10, default 8) | `{query, count, rows: [{rank, id, title, shortTitle, channel, author, views, likes, comments, durationSeconds, duration, postedAt, date, url, thumbnailUrl, text}]}` |
| `youtube_video` | `/free/youtube/video` | `id` (or `video` / `url`, required) | `{id, title, channel, author, views, likes, comments, durationSeconds, duration, postedAt, date, url, thumbnailUrl, text}` |

Unknown tool names return `null` per the `ToolProvider` contract so you can compose `MonidToolProvider` with your own local tools.

## Configuration and guardrails

Use `MonidToolProvider.builder(apiKey)` to customize defaults:

```java
var monid = MonidToolProvider.builder(apiKey)
        .maxCost(0.002)                     // Per-call USD cap sent in every /v1/run request
        .timeout(Duration.ofSeconds(45))    // Per-request HTTP timeout
        .cacheTtl(Duration.ofMinutes(15))   // In-memory TTL cache for normalized public output
        .maxCacheEntries(128)               // Bounded cache capacity
        .build();
```

- **Credentials**: read from `MONID_API_KEY` via `fromEnv()` or passed to the constructor/builder. The key is sent only in the `Authorization: Bearer` header and is never logged or exposed in `toString()` or exception messages.
- **Caching**: successful normalized results are cached in memory by canonical `(tool, requestBody)` key. Failed calls are never cached.
- **Error mapping**: HTTP `429` or `providerResponse.httpStatus == 429` throws `MonidException` with `errorCode = "RATE_LIMITED"`; `401`/`403` maps to `"UNAUTHORIZED"`; `402`, `status = "BLOCKED"`, or `errorCode = "MAX_COST_EXCEEDED"` maps to `"COST_LIMIT"`; `404` maps to `"NOT_FOUND"`; timeouts map to `"TIMEOUT"`.

## Playground: offline replay and live mode

### Offline replay (no key required)

Run the Playground and open sheet **07 · Live data via Monid**:

```sh
./gradlew :examples:run
```

Sheet `07-monid-live-data.openui` replays recorded real Monid JSON fixtures stored under `examples/src/main/resources/dev/openuifx/examples/monid/` through `MonidToolProvider.parseAndNormalize(...)`. Switch the **Subreddit** selector between `r/java`, `r/kotlin`, and `r/programming` to watch `Query("reddit_top")` re-run and update both the upvotes `BarChart` and the top-posts `Table` live.

### Live mode with Monid

Export `MONID_API_KEY` alongside your LLM settings before launching the Playground:

```sh
MONID_API_KEY="your-monid-key" \
OPENAI_API_KEY="your-llm-key" \
OPENAI_MODEL="gpt-4o-mini" \
./gradlew :examples:run
```

Switch to **Live** (`⌘3` / `Ctrl+3`). A `[ MONID ]` status tag appears in the session toolbar, `MonidToolProvider` is attached to every streamed view, and `MonidToolProvider.systemPromptSnippet()` is appended to the system prompt automatically. Ask for live views such as *"Show the top r/java posts in a table and upvotes bar chart with a subreddit selector"* or *"Search YouTube for Java 21 virtual threads and chart views"*.

## Running tests

Unit tests run without network access using a fake `HttpClient`. One live integration test (`MonidLiveIntegrationTest`) runs only when `MONID_API_KEY` is set and is skipped otherwise:

```sh
# Offline unit tests (integration test skipped)
./gradlew :openui-fx-monid:test

# Include the live integration test against Monid's free sft gateway
MONID_API_KEY="your-monid-key" ./gradlew :openui-fx-monid:test --rerun-tasks
```
