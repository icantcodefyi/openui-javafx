# OpenUI Lang 1.0 compatibility

## Fixture parity

OPENUI/FX passes both levels of the [upstream fixtures](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0) at revision `d347e541969ff2757e9f699977e5177bbfa3eb97`. The [fixture guide](../openui-fx/src/test/resources/conformance/README.md) limits the suite to cases the reference implementation passes. The written rules cover additional inputs.

| Level | Passed | What the tests compare |
| --- | ---: | --- |
| [1 · Programs](../openui-fx/src/test/java/dev/openuifx/adapter/ProgramConformanceTest.java) | 59/59 | 58 programs and one validation case with 19 inputs. Checks include canonical trees, state, diagnostics, unresolved names, orphans, edit order and a serialization round trip. |
| [2 · Interactions](../openui-fx/src/test/java/dev/openuifx/adapter/InteractionConformanceTest.java) | 12/12 | Test renderers on a JavaFX stage exercise clicks and edits, then compare state, host events and tool calls. |

## Reference runtime and production controls

[UpstreamDiffTest](../openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) matched 290,541 of 290,871 frames against TypeScript `@openuidev/lang-core` 1.3.0. The [differential report](differential-report.md) explains the 330 rule 7 differences at finish and how both outcomes are checked. The original 17,286 prefixes from 58 fixtures and seven demos are a subset. All matched before the end signal. The comparison checks the evaluated root, declared state, structural errors, unresolved names and incomplete and streaming flags. It excludes editing patches and the validation-only case.

[ProductionPrefixTest](../openui-fx/src/test/java/dev/openuifx/adapter/ProductionPrefixTest.java) separately compares streaming JavaFX controls with fresh JavaFX renders. It made **89,634 identity checks** on surviving nodes, including finished renders. Of 17,286 prefixes, 9,895 matched directly and another 5,884 matched after aligning the visible tab or accordion section. The remaining differences were 1,476 waiting messages, 30 deferred notices and one pending redefinition. All 65 finished views matched with sections aligned.

## Written specification

The table describes tested behavior against the [pinned language specification](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md). A passing fixture establishes the behavior of that example only.

| Section | Status and scope |
| --- | --- |
| §1 Grammar | Grammar fixtures pass. Missing `@` can retain arguments (§1.5). |
| §2 Program model | Entry and reference fixtures pass. Computed arrays have a known omission-rule exception (§2.3). |
| §3 Evaluation | Evaluation fixtures pass. Reusing a nested loop variable can bind the wrong value (§3.5). |
| §4 Streaming | Streaming fixtures pass. The adapter enforces Rule 7 at stream end. |
| §5 State and forms | State, binding, validation and interaction cases pass. |
| §6 Data and actions | Interaction cases pass. The [catalog adapter](../openui-fx/src/main/java/dev/openuifx/adapter/Catalog.java) preserves plain action arrays as data under §6.3. |
| §7 Incremental editing | Edit fixtures pass, including merged statement order. |
| §8 Errors and recovery | Error fixtures pass. Comparisons cover specified structural fields and exclude diagnostic wording. The view defers publication of diagnostics (§8.2). |
| §9 Program tree and serialization | Canonical tree checks and the fixture round trip pass. Arbitrary source fidelity is outside that check. |
| §10 Client checklist | Partially verified by the suites above and renderer failure tests. The grammar and evaluation exceptions below remain. |

### Streaming diagnostics (§8.2)

Section 8.2 defers `no-root` and enum checks until stream end and runs scalar type checks during streaming. The JavaFX view deliberately defers **all** structured diagnostics in `getErrors()` and `errorsProperty()` to avoid reporting transient errors from partial prefixes. A streaming flush clears the published list. The flush after `finish()` publishes the final diagnostics. A complete replacement via `setText()` also publishes on flush.

On the FX thread, `getStreamingErrors()` returns an immutable snapshot of the provisional diagnostics available after the latest streaming flush. For example, `root = TextContent(42)` already reports a type mismatch there. Outside a stream this accessor returns an empty list. Unresolved references and the incomplete flag remain observable during streaming. Cycle classification waits for stream end, and `correctionMessage()` stays empty until then.

### Rule 7 at stream end

The [mounted-label regression](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingTortureTest.java) starts with a completed title of `Second` and appends `title = TextContent("Third`. While the tail is pending, the label still reads `Second`. On finish, [Program.finish()](../openui-fx/src/main/java/dev/openuifx/adapter/Program.java) merges queued patches and batch-parses the accumulated source. The same label now reads `Third`, as §4 requires. Both Kotlin 1.3.0’s incremental finish and TypeScript 1.3.0’s `push("", true)` retain `Second` on this input. The adapter therefore differs from the streaming reference **after** the end signal.

### Known deviations from the written rules

[KnownDeviationsTest](../openui-fx/src/test/java/dev/openuifx/adapter/KnownDeviationsTest.java) pins three behaviors inherited from `com.openui:openui-lang:1.3.0` and tests the distinct-name workaround. The TypeScript column reflects separate runs of these examples with the standard library and `@openuidev/lang-core` 1.3.0.

| Input | Written rule | OPENUI/FX result | Matches TypeScript? |
| --- | --- | --- | --- |
| `[Count([1, 2]), 9]` in a column | §§1.5, 2.3 · Without `@`, the call becomes an unresolved reference and loses its arguments. The array should contain only `[9]`. | `Count` is unresolved, but its argument survives, yielding `[[1, 2], 9]`. | Yes |
| `@Count([a, b])` with only `a = 1` defined | §2.3 · Omit the unresolved element even in a computed array, giving 1. | Both positions count, giving 2. | Yes |
| Nested `@Each` loops both binding `"x"`, with inner source `x.kids` and template `TextContent(x)` | §3.5 · The inner binding should shadow the outer one and produce `a`, `b`, `c`. | Outer substitution reaches into the inner template. The text props receive the first parent object twice and the second once. | Yes |

Use `@Count` for function calls and distinct names such as `@Each(x.kids, "kid", TextContent(kid))` for nested loops. There is no `strictSpec` switch. By the time the renderer sees the evaluated props, it cannot reliably distinguish retained arguments, counted unresolved positions or substituted bindings from intentional values. Correcting them requires changes earlier in parsing or evaluation.
