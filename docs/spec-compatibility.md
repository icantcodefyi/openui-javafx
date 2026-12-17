# OpenUI Lang 1.0 compatibility

## Fixture parity

OPENUI/FX passes both levels of the [upstream fixtures](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0) at revision `d347e541969ff2757e9f699977e5177bbfa3eb97`. The [fixture guide](../openui-fx/src/test/resources/conformance/README.md) limits the suite to cases the reference implementation passes. The written rules cover additional inputs.

| Level | Passed | What the tests compare |
| --- | ---: | --- |
| [1 · Programs](../openui-fx/src/test/java/dev/openuifx/adapter/ProgramConformanceTest.java) | 59/59 | 58 programs and one validation case with 19 inputs. Checks include canonical trees, state, diagnostics, unresolved names, orphans, edit order and a serialization round trip. |
| [2 · Interactions](../openui-fx/src/test/java/dev/openuifx/adapter/InteractionConformanceTest.java) | 12/12 | Test renderers on a JavaFX stage exercise clicks and edits, then compare state, host events and tool calls. |

## Reference runtime and production controls

[UpstreamDiffTest](../openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) matched 288,820 of 290,871 frames against TypeScript `@openuidev/lang-core` 1.3.0. The [differential report](differential-report.md) explains 1,721 computed-array differences and 330 rule 7 differences at finish and how both outcomes are checked. The original 17,286 prefixes from 58 fixtures and seven demos are a subset. All matched before the end signal. The comparison checks the evaluated root, declared state, structural errors, unresolved names and incomplete and streaming flags. It excludes editing patches and the validation-only case.

[ProductionPrefixTest](../openui-fx/src/test/java/dev/openuifx/adapter/ProductionPrefixTest.java) separately compares streaming JavaFX controls with fresh JavaFX renders. It made **89,633 identity checks** on surviving nodes, including finished renders. Of 17,286 prefixes, 11,216 matched directly and another 6,039 matched after aligning the visible tab or accordion section that auto-follow previews. The remaining differences were 30 deferred notices and one pending redefinition. No prefix showed a waiting message, since empty tables and charts say nothing the model did not write. All 65 finished views matched without alignment. [StreamingFidelityTest](../openui-fx-components/src/test/java/dev/openuifx/components/StreamingFidelityTest.java) streams the seven demos and the 58 conformance programs in random chunks with four seeds, then requires the visible and accessible text to equal a batch render.

## Written specification

The table describes tested behavior against the [pinned language specification](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md). A passing fixture establishes the behavior of that example only.

| Section | Status and scope |
| --- | --- |
| §1 Grammar | Grammar fixtures pass. Bare builtins lose their arguments except for `Action` (§1.5). |
| §2 Program model | Entry and reference fixtures pass. Computed arrays omit unresolved entries (§2.3). |
| §3 Evaluation | Evaluation fixtures pass. Nested loop variables shadow outer bindings in the template (§3.5). Strings, numbers and booleans in a children slot render as text and null renders nothing (§3.2), as the TypeScript renderer prints them. |
| §4 Streaming | Streaming fixtures pass. The adapter enforces Rule 7 at stream end. |
| §5 State and forms | State, binding, validation and interaction cases pass. |
| §6 Data and actions | Interaction cases pass. The [catalog adapter](../openui-fx/src/main/java/dev/openuifx/adapter/Catalog.java) preserves plain action arrays as data under §6.3. |
| §7 Incremental editing | Edit fixtures pass, including merged statement order. |
| §8 Errors and recovery | Error fixtures pass. Comparisons cover specified structural fields and exclude diagnostic wording. The view defers publication of diagnostics (§8.2). |
| §9 Program tree and serialization | Canonical tree checks and the fixture round trip pass. Arbitrary source fidelity is outside that check. |
| §10 Client checklist | Partially verified by the suites above and renderer failure tests. |

### Streaming diagnostics (§8.2)

Section 8.2 defers `no-root` and enum checks until stream end and runs scalar type checks during streaming. The JavaFX view deliberately defers **all** structured diagnostics in `getErrors()` and `errorsProperty()` to avoid reporting transient errors from partial prefixes. A streaming flush clears the published list. The flush after `finish()` publishes the final diagnostics. A complete replacement via `setText()` also publishes on flush.

On the FX thread, `getStreamingErrors()` returns an immutable snapshot of the provisional diagnostics available after the latest streaming flush. For example, `root = TextContent(42)` already reports a type mismatch there. Outside a stream this accessor returns an empty list. Unresolved references and the incomplete flag remain observable during streaming. Cycle classification waits for stream end, and `correctionMessage()` stays empty until then.

### Rule 7 at stream end

The [mounted-label regression](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingTortureTest.java) starts with a completed title of `Second` and appends `title = TextContent("Third`. While the tail is pending, the label still reads `Second`. On finish, [Program.finish()](../openui-fx/src/main/java/dev/openuifx/adapter/Program.java) merges queued patches and batch-parses the accumulated source. The same label now reads `Third`, as §4 requires. Both Kotlin 1.3.0’s incremental finish and TypeScript 1.3.0’s `push("", true)` retain `Second` on this input. The adapter therefore differs from the streaming reference **after** the end signal.

### Adapter corrections (matches written spec; reference differs)

[LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) exercises the adapter before Kotlin 1.3.0 lowers statements. These are the results of the same examples with the standard library in TypeScript `@openuidev/lang-core` 1.3.0.

| Input | Written rule and OPENUI/FX | TypeScript reference |
| --- | --- | --- |
| `[Count([1, 2]), 9]` in a column | §§1.5, 2.3 give `[9]`. The unresolved name is still `Count`. | `[[1, 2], 9]` with `Count` unresolved |
| `@Count([a, b])` with only `a = 1` defined | §2.3 gives 1. Explicit nulls still count and a later definition restores the omitted entry. | 2 |
| Nested `@Each` loops binding `"x"` with inner source `x.kids` and template `TextContent(x)` | §3.5 gives `a`, `b`, `c`. The inner source and following sibling use the parent binding. | The first parent object twice and the second once |
| `LibrarySpec.fromJson(StandardLibrary.spec()).extend().add("Query", definition, "Card.children")` | §1.3 forbids reserved names for components. `add` throws `IllegalArgumentException` naming `Query`, and likewise for `true`, `false`, `null`, `Mutation`, `Action` and the built-in function and action names. | `createLibrary` checks only functions and actions, and `extend` checks no names, so the component is accepted |
| `add("$Bad", …)`, `function("$badFn", …)` or `action("$badAct", …)` on a `LibrarySpec` builder | §1.3 reserves every `$name` for state variables. Each call throws `IllegalArgumentException` saying the name is reserved. | `createLibrary` accepts all three |
| `q1 = Query("t1", {tag: $tag}, …)` and `q3 = Query("t3", {x: q1.v, other: $other}, …)`. `t1` fails, then `$other` changes | §6.1: a failed query keeps its readers waiting until it is retried. `t3` runs once the retry succeeds, with the new `q1.v`. | `q3` reads the result `q1` had before it failed and calls `t3` with it at once |

The adapter discards balanced argument tokens, removes unresolved direct array references while preserving diagnostic metadata, and renames colliding loop bindings within their templates. The [differential replay](differential-report.md) retains both results for every affected prefix.

### Inherited from lang-core 1.3.0 (written spec differs)

§3.6 checks literal arguments of a custom function when parsing and reports `runtime-error` for arguments known only when the call runs. A reference is not a literal in the grammar, but both the Kotlin and TypeScript 1.3.0 parsers inline a referenced literal statement first. With `x = 5`, `Text(@Upper(x))` therefore reports `type-mismatch` from the parser instead of `runtime-error`. The call evaluates to null either way. OPENUI/FX inherits this, and [LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) pins the observed code. A `$variable` argument reports `runtime-error` as written.

§1.3 says an exponent marker with no digits after it, as in `1e` or `1E-`, is not a usable number, but gives it no value. Both 1.3.0 lexers read it as JavaScript's `+"1e"`, which is NaN. A stream cut at `root = TextContent("Total " + 1e` therefore shows `Total NaN` until the exponent's digits arrive, in TypeScript as in OPENUI/FX, and a batch parse of the same text gives the same. The finished stream equals the batch parse. [IncompleteExponentTest](../openui-fx/src/test/java/dev/openuifx/adapter/IncompleteExponentTest.java) pins the reference's output.

### Dependent queries (§6.1)

[DependentQueryTest](../openui-fx/src/test/java/dev/openuifx/adapter/DependentQueryTest.java) runs `q1 = Query("t1", {tag: $tag}, {v: 0})` and `q2 = Query("t2", {x: q1.v, tag: $tag}, {out: 0})`, and expects the same tool calls as the TypeScript 1.3.0 query manager. When `$tag` changes after `q1` has a result, `q1` refetches and `q2` runs at once with `q1`'s previous result, because that result stays visible while the refetch is in flight. So `t2` gets `{x: 1, tag: "b"}` once. If the refetch fails, `q2` keeps its result and does not run again. While `@Run(q1)` retries, `q2` waits and only `q1` counts as loading. When the retry succeeds, `q2` runs with the new result. If the result and the arguments are unchanged, `q2` does not run again.

Where the Kotlin runtime's public API differs from the TypeScript one, such as mutation results, the ported upstream tests use the Java equivalent. The [lang-core test inventory](upstream-tests/lang-core.md#port-conventions) lists those conventions.

## Component library

The bundled [standard catalog, chat catalog and prompts](../openui-fx/README.md#reproduce-the-libraries) are generated from `@openuidev/react-ui` 0.20.6 and match its output byte for byte. [ComponentPropMatrixTest](../openui-fx-components/src/test/java/dev/openuifx/components/matrix/ComponentPropMatrixTest.java) renders every prop of all 82 standard components and the chat additions. These React behaviors from 0.20.4 to 0.20.6 have JavaFX tests:

- `BarChart` `stackGroups` puts series with the same stack ID in one bar in grouped mode, with positive values stacked up and negative values down from zero. A stacked or `null` variant follows React. See [StackGroupsAndMissingValuesTest](../openui-fx-components/src/test/java/dev/openuifx/components/charts/StackGroupsAndMissingValuesTest.java).
- A missing chart value is never drawn as 0. Line and area paths break at the gap, a radar series draws an open line with its fill wedged from the centre, and a bar is left out. A literal 0 still plots. The same test covers this.
- `Slider` rules check each number of the value and report the first that fails, so `{max: 50}` rejects `[20, 80]` and `{numeric: true}` accepts `[40]`. See [SliderRangeTest](../openui-fx-components/src/test/java/dev/openuifx/components/SliderRangeTest.java).
- `TextContent` renders GFM task list items with their bullet and a disabled checkbox. See [MarkdownAndLinksTest](../openui-fx-components/src/test/java/dev/openuifx/components/MarkdownAndLinksTest.java).

### Known differences from react-ui 0.20.6

| Area | React reference | OPENUI/FX |
| --- | --- | --- |
| Field validation timing | `Input` and `TextArea` validate on blur. `Select`, `RadioGroup`, `CheckBoxGroup`, `Slider`, `DatePicker`, `Chips` and `OptionCards` validate when a value is committed. | Every field validates when a submitting action runs. Editing a field clears its error. Rules and messages are the same. |
| `MarkDownRenderer` syntax | Parses CommonMark without `remark-gfm`, so pipe tables, `~~strikethrough~~` and task lists stay literal text. | Parses the same Markdown subset as `TextContent`, including those three. |
| `TextContent` math | `$$…$$` renders with KaTeX through `remark-math` and `rehype-katex`. | Shows the source text. |
| `TextContent` line breaks | `remark-breaks` turns a single newline inside a paragraph into a line break. | Joins the lines of a paragraph with a space. |
| Line and area dots | No dots by default. Only a point between two gaps gets a dot, plus a dot that follows the hover. | A marker at every point that has a value. |
| Chart hover | A tooltip lists each series at the hovered category and says `No data` for a missing value. | No hover tooltip. Bars show their value inside when it fits, and every chart describes its values to screen readers, leaving out missing ones. |
| Value axis labels | Large values are abbreviated, as in `12K`. Since 0.20.4 small decimals take their precision from the tick spacing. | JavaFX `NumberAxis` labels. They also take decimals from the tick unit, so small decimals do not repeat, but large values are not abbreviated. |
