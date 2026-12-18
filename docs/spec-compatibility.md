# OpenUI Lang 1.1 compatibility

OPENUI/FX targets OpenUI Lang 1.1, the [language spec](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md) at upstream commit `d347e54`. That revision keeps its conformance fixtures in `spec/fixtures/1.0`.

## Summary

"Reference" means TypeScript `@openuidev/lang-core` 1.3.0 and `@openuidev/react-ui` 0.20.6. The sections below give the details and the tests.

| Area | What works | What differs |
| --- | --- | --- |
| Fixtures | All 59 Level 1 and 12 Level 2 fixtures pass. | Nothing. |
| Streaming against the reference | 288,820 of 290,871 frames match exactly. | The other 2,051 follow the written spec. Both outcomes are checked. |
| §1 Grammar | All grammar fixtures. | A function or action called without `@` is unresolved, as §1.5 says. The reference runs it. Escapes decode in a string with a raw line break, a ternary goes on after a line break that follows its `:`, and `1e` reads as 1. The reference keeps the escapes, ends the statement and reads NaN. |
| §1.3 Names | Library builders check names. | Reserved, `$` and malformed names are rejected. The reference accepts most of them. |
| §2 Program model | Entries, references and cycles. | Unresolved and cycle-closing entries are left out of computed arrays (§2.3). The reference counts them. |
| §3 Evaluation | All evaluation fixtures. | Nested `@Each` bindings shadow outer ones (§3.5). Three small differences come from lang-core 1.3.0. |
| §4 Streaming | Focus, caret and selection survive every chunk. | A redefinition at the end of the stream wins (rule 7). The view holds back a tail that has not settled. |
| §5 State and forms | All state, binding and validation cases. | A form is validated right before the step that submits it, so an earlier `@Set` counts. |
| §6 Data and actions | `Query`, `Mutation`, `@Run` and dependent queries. | A failed query keeps its readers waiting until it is retried. The reference uses its old result. |
| §7 Editing | All edit fixtures. | Nothing. |
| §8 Errors | All error fixtures. | Diagnostics are published when the stream ends. An unknown component shows a notice where it was written. |
| §9 Serialization | Fixture round trip and 4,000 random trees. | Computed values are written as their results. |
| Components | All 82 standard and 84 chat components, with every prop. | Five small differences, such as TeX shown as source and Markdown markers held back while streaming. |
| Cloud prompt | `LibrarySpec.cloudPrompt` matches lang-core. | A spec's own `promptOptions` already move to `systemPromptOptions`, as in lang-core 1.3.1. |

Links: [fixtures](#fixture-parity), [streaming](#reference-runtime-and-production-controls), [corrections](#adapter-corrections-matches-written-spec-reference-differs), [inherited from lang-core](#inherited-from-lang-core-130-written-spec-differs), [dependent queries](#dependent-queries-61), [components](#known-differences-from-react-ui-0206).

## Fixture parity

OPENUI/FX passes both levels of the [upstream fixtures](https://github.com/thesysdev/openui/tree/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/fixtures/1.0) at revision `d347e541969ff2757e9f699977e5177bbfa3eb97`. The [fixture guide](../openui-fx/src/test/resources/conformance/README.md) limits the suite to cases the reference implementation passes. The written rules cover additional inputs.

| Level | Passed | What the tests compare |
| --- | ---: | --- |
| [1 · Programs](../openui-fx/src/test/java/dev/openuifx/adapter/ProgramConformanceTest.java) | 59/59 | 58 programs and one validation case with 19 inputs. Checks include canonical trees, state, diagnostics, unresolved names, orphans, edit order and a serialization round trip. |
| [2 · Interactions](../openui-fx/src/test/java/dev/openuifx/adapter/InteractionConformanceTest.java) | 12/12 | Test renderers on a JavaFX stage exercise clicks and edits, then compare state, host events and tool calls. |

## Reference runtime and production controls

[UpstreamDiffTest](../openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) matched 288,820 of 290,871 frames against TypeScript `@openuidev/lang-core` 1.3.0. The [differential report](differential-report.md) explains 1,721 computed-array differences and 330 rule 7 differences at finish and how both outcomes are checked. The original 17,286 prefixes from 58 fixtures and seven demos are a subset. All matched before the end signal. The comparison checks the evaluated root, declared state, structural errors, unresolved names and incomplete and streaming flags. It excludes editing patches and the validation-only case.

[ProductionPrefixTest](../openui-fx/src/test/java/dev/openuifx/adapter/ProductionPrefixTest.java) separately compares streaming JavaFX controls with fresh JavaFX renders. It made **89,519 identity checks** on surviving nodes, including finished renders. Of 17,286 prefixes, 11,246 matched directly and another 6,039 matched after aligning the visible tab or accordion section that auto-follow previews. The remaining difference was one pending redefinition. No prefix showed a waiting message, since empty tables and charts say nothing the model did not write. All 65 finished views matched without alignment. [StreamingFidelityTest](../openui-fx-components/src/test/java/dev/openuifx/components/StreamingFidelityTest.java) streams the seven demos and the 58 conformance programs in random chunks with four seeds, then requires the visible and accessible text to equal a batch render.

## Written specification

The table describes tested behavior against the [pinned language specification](https://github.com/thesysdev/openui/blob/d347e541969ff2757e9f699977e5177bbfa3eb97/spec/language.md). A passing fixture establishes the behavior of that example only.

| Section | Status and scope |
| --- | --- |
| §1 Grammar | Grammar fixtures pass. A built-in, library function or library action called without `@` loses its arguments, and only `Action` works without it (§1.5). |
| §2 Program model | Entry and reference fixtures pass. `Query` and `Mutation` as a direct array element report `inline-reserved` and are left out, in computed expressions too, and as an object value are null with no error (§2.1). Computed arrays omit unresolved entries, including references that close a cycle (§2.3). A reference to the entry closes a cycle only in a statement the entry reaches, whether the entry is `root` or the fallback (§2.2). `LibrarySpec.builder(null)` builds a library with no root component, and then only a `root` statement is an entry (§2.2). |
| §3 Evaluation | Evaluation fixtures pass. Nested loop variables shadow outer bindings in the template (§3.5). Strings, numbers and booleans in a children slot render as text and null renders nothing (§3.2), as the TypeScript renderer prints them. |
| §4 Streaming | Streaming fixtures pass. The adapter enforces Rule 7 at stream end. |
| §5 State and forms | State, binding, validation and interaction cases pass. |
| §6 Data and actions | Interaction cases pass. The [catalog adapter](../openui-fx/src/main/java/dev/openuifx/adapter/Catalog.java) preserves plain action arrays as data under §6.3. |
| §7 Incremental editing | Edit fixtures pass, including merged statement order. A patch that deletes every statement, such as `root = null` on a one-statement program, leaves an empty program: nothing renders and, as when a react-lang host renders the empty merged text, no `parse-failed` is reported. |
| §8 Errors and recovery | Error fixtures pass. Comparisons cover specified structural fields and exclude diagnostic wording. The view defers publication of diagnostics (§8.2). |
| §9 Program tree and serialization | Canonical tree checks and the fixture round trip pass. [SerializerRoundTripTest](../openui-fx/src/test/java/dev/openuifx/adapter/SerializerRoundTripTest.java) also writes 4,000 random expression trees and requires each to parse back to an equal tree. That test covers a member of a number literal (`1."0"`), negation of a number (`-(5)`), and fields and keys that are not names (`m."0"."1"`, `{"null": 1}`). Arbitrary source fidelity is outside that check. In an evaluated tree an object with a `k` key, such as `{k: "Str", v: "oops"}`, is data and is written as an object literal. Expression nodes are read only in a lang-core JSON tree and in `@Set` values. |
| §10 Client checklist | Partially verified by the suites above and renderer failure tests. |

### Streaming diagnostics (§8.2)

Section 8.2 defers `no-root` and enum checks until stream end and runs scalar type checks during streaming. The JavaFX view deliberately defers **all** structured diagnostics in `getErrors()` and `errorsProperty()` to avoid reporting transient errors from partial prefixes. A streaming flush clears the published list. The flush after `finish()` publishes the final diagnostics. A complete replacement via `setText()` also publishes on flush.

Two parser codes follow lang-core 1.3.0's renderer runtime and react-lang 1.3.0's `useOpenUIErrors`. A finished response that holds text but no statement reports `parse-failed`. Prose, whitespace and a lone comment all count as text. An empty response reports nothing. If the parser throws, the frame has no result and reports `parse-exception` with the message `Parser crashed: …`. In a stream the parser then stops until `finish()`, which parses the whole text again. Both renderers report neither code while streaming. [ParseFailureTest](../openui-fx/src/test/java/dev/openuifx/adapter/ParseFailureTest.java) covers both.

On the FX thread, `getStreamingErrors()` returns an immutable snapshot of the provisional diagnostics available after the latest streaming flush. For example, `root = TextContent(42)` already reports a type mismatch there. Outside a stream this accessor returns an empty list. Unresolved references and the incomplete flag remain observable during streaming. Cycle classification waits for stream end, and `correctionMessage()` stays empty until then.

### Type mismatch messages

Where a field's schema is a choice of object shapes, Kotlin 1.3.0 lists the JSON type of every choice. `Button("Click", {steps: [{type: "x"}]})` reports `field "/action" expects object | object | object | array | object but got object`. `getErrors()` and `getStreamingErrors()` name the definition the field refers to instead, as in `expects ActionExpression but got object`, and list a repeated type once. The code, path and other fields are unchanged, and `Session` keeps the reference message. See [ReadableDiagnosticsTest](../openui-fx/src/test/java/dev/openuifx/adapter/ReadableDiagnosticsTest.java).

### Rule 7 at stream end

The [mounted-label regression](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingTortureTest.java) starts with a completed title of `Second` and appends `title = TextContent("Third`. While the tail is pending, the label still reads `Second`. On finish, [Program.finish()](../openui-fx/src/main/java/dev/openuifx/adapter/Program.java) merges queued patches and batch-parses the accumulated source. The same label now reads `Third`, as §4 requires. Both Kotlin 1.3.0’s incremental finish and TypeScript 1.3.0’s `push("", true)` retain `Second` on this input. The adapter therefore differs from the streaming reference **after** the end signal.

### Tails held back while streaming (§4)

§4 has the parser close what the stream leaves open, and the reference renders every such prefix. Some closed prefixes show values the finished text never has, so the view parses only the part of the stream that has settled. [TailScanner](../openui-fx/src/main/java/dev/openuifx/adapter/TailScanner.java) reads each chunk once and holds back:

- a partial escape at the end of an open string, so `caf\` and `caf\u00` never show before `café`;
- an argument that is an unfinished expression, so `$n > 3 ? "big" : "small"` does not pass through `5`, `true` and nothing on its way to `big`, and `"Total " + 12345.678` does not show `Total 1`;
- everything that such an argument encloses, out to the outermost one, so `"M " + (3-1)` does not show `M 3` and `"Second: " + rows[1].a` does not show `Second: [object Object]`;
- a call to a function, such as `@Sort`, `@Count` or a library function, with all it holds, components included, until its `)`, so `"Top: " + @First(@Sort(xs, "", "desc"))` does not show `Top: 1` and `"Net: " + @Round(total * 0.85, 2)` does not show `Net: 0`;
- a number until its argument ends, since it may still be the first operand of arithmetic, so `1 + 2` does not show `1`, `12345.` does not go blank and `1e3` does not show `1`;
- an object entry until its value starts, so a key alone does not show as a key set to null;
- a reference or other name that the next character may still extend.

Strings that `+` joins stream as a single string does, as the reference shows them. When the first operand is a string and every operand so far is a string or a finished reference, the view shows the chain up to its last whole operand: `"Hello " + "wor` shows `Hello wor`, and `"Hello " +` or `"Hello " + na` shows `Hello` until the next operand settles. A component call inside an unfinished expression starts afresh, so a ternary that picks a component streams that component as it arrives. `@Each` and actions are not held either. As §1.5 allows, an operand that starts right after a finished one in a call or an array starts the next item, so `Stack(["First" "Hello wor` and `Input("email" "Email" "text" null $em` stream without commas. A parenthesized value, such as `root = (Card([...]))`, settles when its group closes.

The scanner splits lines the way lang-core does. A statement starts only on a line that begins with `name =` or `$name =`, so a quote in prose such as `Score = it's 100:` before a fence opens no string. A fence line ends whatever was open, and an `openui-js` block is skipped. A statement continues past a line break inside brackets, after a `?` that has no `:` yet, and onto a next line that starts with `?`. Blank and comment lines in between don't end it. [TailScannerTest](../openui-fx/src/test/java/dev/openuifx/adapter/TailScannerTest.java) feeds each case one character at a time, so a `//` split across chunks is covered too.

A `$variable` alone in a bindable argument is not held, because the component waits on a binding whose name may still grow (`isProvisional`). When the held tail starts before text already shown, the view keeps its last frame. A held tail longer than 256 characters is shown anyway if it holds a component call, so its components stream. A tail of values alone, such as a long sum, waits to settle. A ternary at statement level whose last branch is a finished component call has settled, so `$f\n  ? A()\n  : TextContent("Total " + 12345.678)` shows its text at the `)`. `OpenUIView.setShowUnsettledValues(true)` turns every hold off except a partial escape, as [How streaming works](streaming.md#two-policies-for-unsettled-values) describes. The end signal parses the whole text, so finished output is unchanged: [PrefixStreamingEquivalenceTest](../openui-fx/src/test/java/dev/openuifx/adapter/PrefixStreamingEquivalenceTest.java) compares each streamed frame with a batch render of the prefix the view showed, and each finished view with a batch render of the whole program.

### Unknown components in place (§8.4, §10)

§8.4 drops an unknown component, and the reference renders nothing for it. The view reports the `UnknownComponent` diagnostic and, as §10 suggests, lets the host show something: by default a gray `Unsupported component · Name` notice. The notice takes the place where the call was written in a children slot, so `Stack([Fancy("x"), TextContent("after")])` shows the notice before `after`, while streaming and after. A name with no such place, such as a call inside an expression, gets one notice below the tree once the stream ends.

### Adapter corrections (matches written spec; reference differs)

[LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) exercises the adapter before Kotlin 1.3.0 lowers statements. These are the results of the same examples with the standard library in TypeScript `@openuidev/lang-core` 1.3.0.

| Input | Written rule and OPENUI/FX | TypeScript reference |
| --- | --- | --- |
| `root = TextContent("first` and a raw line break, then `second\u0021")` | §1.3–1.4: a string may hold raw line breaks and decodes JSON escapes, so the text is `first`, a line break and `second!`. The adapter escapes each raw control character in a double-quoted string before the parser reads it. Raw line breaks at the end of an open string are left out, as the reference's trim leaves them out. See [StreamingPoliciesTest](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingPoliciesTest.java). | `second\u0021`. The lexer decodes with `JSON.parse`, which rejects the raw line break, and keeps the whole string as written |
| `$f = false`, then `root = $f ? TextContent("yes") :`, a line break and `TextContent("café")` | §1.4 rule 3 keeps a ternary open until the first operand after its `:`, so the root shows `café`. The adapter reads that line break as a space, unless a fence or comment line follows. See [StreamingPoliciesTest](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingPoliciesTest.java). | The statement ends at the line break, the ternary has no false branch and the reply reports `no-root` |
| `root = TextContent("Total " + 1e` | §1.3 leaves the value of a dangling exponent implementation-defined. The adapter drops the marker, as JavaScript's `parseFloat` reads `1e` as 1, so the text is `Total 1`. See [IncompleteExponentTest](../openui-fx/src/test/java/dev/openuifx/adapter/IncompleteExponentTest.java) and [StreamingPoliciesTest](../openui-fx/src/test/java/dev/openuifx/adapter/StreamingPoliciesTest.java) | `Total NaN`, from `+"1e"`, in streaming and batch parses |
| `[Count([1, 2]), 9]` in a column | §§1.5, 2.3 give `[9]`. The unresolved name is still `Count`. | `[[1, 2], 9]` with `Count` unresolved |
| `@Count([a, b])` with only `a = 1` defined | §2.3 gives 1. Explicit nulls still count and a later definition restores the omitted entry. | 2 |
| `root = TextContent(@First([Query("q", {}), "ok"]))` and `root = TextContent("" + @Count([Mutation("q", {}), 1]))` | §2.1 makes a direct element of an array literal a value position, wherever the array is, so each call reports `inline-reserved` and is left out: `ok` and `1`. The same holds for arrays in object values, ternary branches and function arguments, and a literal `null` is still kept and counted. A reserved call that is itself an operand, ternary branch or function argument is null with no error | Blank text and `2`, with no error. An array inside a computed expression keeps the call as null |
| `root = Table([Col("a", {x: Query("x", {}, {})})])` | §2.1 makes an object value a computed expression, so the call is null with no error and the column data is `{x: null}` | The same data with `inline-reserved`, because the object is lowered as a value |
| `root = TextContent("" + (@Count([root,1])))` | §2.3 gives 1. The reference that closes a cycle is unresolved there, so it is left out like a missing name. Rendering starts at the entry, so a reference to the entry closes a cycle in any value statement the entry reaches. Other cycles close where lang-core marks them. `root` is listed as unresolved. At stream end the view also classifies it as cyclic and reports `Reference cycle: root → root`, as for every cycle. | 2, `root` unresolved and no error. lang-core resolves the entry once more before the cycle closes, and keeps each closing reference as null |
| `page = Stack([TextContent("" + @Count([page, 1]))])` with no `root` statement | §2.2 makes `page` the entry, as the first call to the library's root component `Stack`, so §2.3 gives 1 as for `root`. | 2, as for `root` |
| `root = Card([TextContent("steps")])` and `unused = [root, 1]` | `unused` is an orphan that rendering never evaluates, so it closes no cycle. `root` is not unresolved, and `unused` is listed as an orphan. | The same |
| `root = Card([TextContent("" + Double(5))])` with a library function `Double` | §1.5: built-ins and custom functions need the `@`, and only `Action` works without it. `Double` is an unresolved reference, its arguments are lost and the text is empty. A library action called without `@`, such as `Button("Go", Notify("hi"))`, is likewise an unresolved reference and does nothing. Names that start with a lowercase letter are references already. See [CustomCallsTest](../openui-fx/src/test/java/dev/openuifx/adapter/CustomCallsTest.java). | `10`. lang-core demotes only built-in names, and runs any name in the library's call registry |
| Nested `@Each` loops binding `"x"` with inner source `x.kids` and template `TextContent(x)` | §3.5 gives `a`, `b`, `c`. The inner source and following sibling use the parent binding. | The first parent object twice and the second once |
| `LibrarySpec.fromJson(StandardLibrary.spec()).extend().add("Query", definition, "Card.children")` | §1.3 forbids reserved names for components. `add` throws `IllegalArgumentException` naming `Query`, and likewise for `true`, `false`, `null`, `Mutation`, `Action` and the built-in function and action names. | `createLibrary` checks only functions and actions, and `extend` checks no names, so the component is accepted |
| `add("$Bad", …)`, `function("$badFn", …)` or `action("$badAct", …)` on a `LibrarySpec` builder | §1.3 reserves every `$name` for state variables. Each call throws `IllegalArgumentException` saying the name is reserved. | `createLibrary` accepts all three |
| `add("@Count", …)`, `add("rating", …)`, `function("@Double", …)` or `action("do-it", …)` on a `LibrarySpec` builder | §1.3: a component name is an identifier with an uppercase first letter, and a call is `@` followed by an identifier. `add` requires `[A-Z][a-zA-Z0-9_]*`, and `function` and `action` require `[a-zA-Z_][a-zA-Z0-9_]*`. Otherwise each throws `IllegalArgumentException`. See [ReservedComponentNameTest](../openui-fx/src/test/java/dev/openuifx/ReservedComponentNameTest.java). | `createLibrary` checks only that a name does not collide with a built-in, a reserved call or another name |
| `Form("f", [Input("email", "Email", $email, {required: true}), Button("Go", Action([@Set($email, "ok@example.com"), @ToAssistant("Sent")]))])` with `$email = ""` | §5.4 and §6.3: the event carries the form state as of when its action runs, so an earlier `@Set` is visible. The form is validated right before the first step that submits it, so the click sends `Sent` with `ok@example.com`. If a field fails there, the steps before it have run and the rest do not. See [RuntimeTest](../openui-fx/src/test/java/dev/openuifx/adapter/RuntimeTest.java). | react-ui's `Button` validates before any step runs, so the empty field blocks the click and `$email` stays empty |
| `Chips("c", "single", [ChipItem("A", "a")], null, true)`, or `true` for a custom prop typed `anyOf: [{type: "string"}, {type: "number"}]` | §8.2: an argument that matches none of a union's options is a `type-mismatch`, with the usual recovery: the optional `defaultValue` is left out, and a required prop drops the component. A union whose options are scalars, enums or constants, or arrays of those, is checked this way, and a number or boolean is not turned into text to fit a `string` option. A union with an object option stays unchecked, as in lang-core. Runtime values and an unfinished stream are not judged. See [UnionValidationTest](../openui-fx/src/test/java/dev/openuifx/adapter/UnionValidationTest.java). | lang-core leaves every `anyOf` that is not a component slot unchecked, so both render with the value as written and no error |
| `q1 = Query("t1", {tag: $tag}, …)` and `q3 = Query("t3", {x: q1.v, other: $other}, …)`. `t1` fails, then `$other` changes | §6.1: a failed query keeps its readers waiting until it is retried. `t3` runs once the retry succeeds, with the new `q1.v`. | `q3` reads the result `q1` had before it failed and calls `t3` with it at once |

The adapter discards balanced argument tokens of bare calls, removes unresolved and cycle-closing direct array references while preserving diagnostic metadata, removes reserved calls from arrays with an `inline-reserved` error for each one a rendered statement holds, replaces a reserved call that is an object value with `null`, and renames colliding loop bindings within their templates. The [differential replay](differential-report.md) retains both results for every affected prefix.

### Inherited from lang-core 1.3.0 (written spec differs)

§3.6 checks literal arguments of a custom function when parsing and reports `runtime-error` for arguments known only when the call runs. A reference is not a literal in the grammar, but both the Kotlin and TypeScript 1.3.0 parsers inline a referenced literal statement first. With `x = 5`, `Text(@Upper(x))` therefore reports `type-mismatch` from the parser instead of `runtime-error`. The call evaluates to null either way. OPENUI/FX inherits this, and [LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) pins the observed code. A `$variable` argument reports `runtime-error` as written.

§3.1 formats numbers with ECMA-262 Number::toString, which takes the fewest digits that read back as the same number, and of two such the closer one. Kotlin 1.3.0's `numToStr` rounds to the nearest decimal at each length and misses the other neighbour, so `"" + 1 / 16777216` gives `5.960464477539063e-8` in TypeScript and `5.9604644775390625e-8` in Kotlin. The join happens inside the Kotlin evaluator, and OPENUI/FX inherits it there. Numbers the view prints itself follow JavaScript: a number child, table cells and other display text through `OpenUIValues.text`, which matches Node's `String(d)` on 906,137 doubles, every power of two among them. JSON text from lang-core's `toJson`, such as a list printed by `OpenUIValues.text`, keeps lang-core's digits. [LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) pins the evaluator's output and [OpenUIValuesTest](../openui-fx/src/test/java/dev/openuifx/OpenUIValuesTest.java) checks the view's.

In a computed expression, a component call inside an array stays in the array. [LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) pins these results, which TypeScript `@openuidev/lang-core` 1.3.0 and `@openuidev/react-lang` 1.3.0 give with the standard library.

| Input | TypeScript reference and OPENUI/FX | Written rule |
| --- | --- | --- |
| `root = TextContent("" + (@Count([Unknown(),null])))` | `2` with `unknown-component` for `Unknown` | §8.4 says an unknown component in a computed expression stays in the tree for the error to point at, and an explicit `null` is kept. Its general rule that invalid components are left out of arrays in computed expressions would give 1. The specific rule, the reference and OPENUI/FX give 2 |
| `TextContent("" + TextContent("foo").props.text)` and `TextContent("" + TextContent("foo").type)` | `foo` and `element`. lang-core evaluates a call to an element object `{type: "element", typeName, props}` and member access reads its fields | §3.1 says member access on a component instance gives null, which gives empty text for both |
| `root = TextContent("" + (@Count([TextContent(),1])))` and the same with `TextContent(42)` | `2` with no diagnostic. A standalone `root = TextContent(42)` reports `type-mismatch` | §8.4 leaves invalid components out of arrays in computed expressions too, which gives 1 with `missing-required` or `type-mismatch`. lang-core checks a call's props only in value positions, and following the rule would mean checking every component call against the schema while evaluating |

### Pinned reference results

These inputs were reported as defects. The TypeScript reference gives the same result, so [LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) pins them.

| Input | TypeScript reference and OPENUI/FX | Written rule |
| --- | --- | --- |
| `@count([1, 2])` | `unknown-function`, and the call is null | §1.5 lets either case parse after `@`. Built-in names are matched exactly, so `@count` names no built-in |
| `@Round(1, 309)` and `@Round(1e308, 2)` | `NaN` and `Infinity`. lang-core multiplies by 10 to the power of the decimals before `Math.round`, and that product overflows | §3.4 rounds with `Math.round` and does not cover overflow |

### Ported from lang-core 1.3.1

OPENUI/FX depends on lang-core 1.3.0, the latest release on Maven Central. One later fix is ported ahead of it. [#1974](https://github.com/thesysdev/openui/pull/1974): `openui generate --spec` writes a library's `promptOptions` into the spec, and OpenUI Cloud rejects them inside `chatLibrary`. `LibrarySpec.cloudPrompt` now sends them as `systemPromptOptions`, keeping only `examples`, `preamble` and `additionalRules`. The same options in the spec and in the `options` argument are fine. Different ones throw `IllegalArgumentException`. 1.3.0 left them inside `chatLibrary`. [PromptTest](../openui-fx/src/test/java/dev/openuifx/upstream/core/PromptTest.java) ports the upstream tests.

### Dependent queries (§6.1)

[DependentQueryTest](../openui-fx/src/test/java/dev/openuifx/adapter/DependentQueryTest.java) runs `q1 = Query("t1", {tag: $tag}, {v: 0})` and `q2 = Query("t2", {x: q1.v, tag: $tag}, {out: 0})`, and expects the same tool calls as the TypeScript 1.3.0 query manager. When `$tag` changes after `q1` has a result, `q1` refetches and `q2` runs at once with `q1`'s previous result, because that result stays visible while the refetch is in flight. So `t2` gets `{x: 1, tag: "b"}` once. If the refetch fails, `q2` keeps its result and does not run again. While `@Run(q1)` retries, `q2` waits and only `q1` counts as loading. When the retry succeeds, `q2` runs with the new result. If the result and the arguments are unchanged, `q2` does not run again.

Where the Kotlin runtime's public API differs from the TypeScript one, such as mutation results, the ported upstream tests use the Java equivalent. The [lang-core test inventory](upstream-tests/lang-core.md#port-conventions) lists those conventions.

## Component library

The bundled [standard catalog, chat catalog and prompts](../openui-fx/README.md#reproduce-the-libraries) are generated from `@openuidev/react-ui` 0.20.6 and match its output byte for byte. [ComponentPropMatrixTest](../openui-fx-components/src/test/java/dev/openuifx/components/matrix/ComponentPropMatrixTest.java) renders every prop of all 82 standard components and the chat additions. These React behaviors, several of them new in 0.20.4 to 0.20.6, have JavaFX tests:

- `BarChart` `stackGroups` puts series with the same stack ID in one bar in grouped mode, with positive values stacked up and negative values down from zero. A stacked or `null` variant follows React. See [StackGroupsAndMissingValuesTest](../openui-fx-components/src/test/java/dev/openuifx/components/charts/StackGroupsAndMissingValuesTest.java).
- A missing chart value is never drawn as 0. Line and area paths break at the gap, a radar series draws an open line with its fill wedged from the centre, and a bar is left out. A literal 0 still plots. The same test covers this.
- `Slider` rules check each number of the value and report the first that fails, so `{max: 50}` rejects `[20, 80]` and `{numeric: true}` accepts `[40]`. See [SliderRangeTest](../openui-fx-components/src/test/java/dev/openuifx/components/SliderRangeTest.java).
- `TextContent` renders GFM task list items with their bullet and a disabled checkbox. See [MarkdownAndLinksTest](../openui-fx-components/src/test/java/dev/openuifx/components/MarkdownAndLinksTest.java).
- `TextContent` and the `ContextCardItem` body parse GitHub Flavored Markdown, as react-ui renders them with `remark-gfm`: pipe tables, `~~strikethrough~~` (a single `~` stays text), task list items and bare URL, `www.` and email autolinks. `MarkDownRenderer`, the `Callout` description and `Steps` details parse CommonMark, where all of these stay literal text and only `<…>` autolinks become links. The same test covers this.
- A pipe table starts as in `remark-gfm`: a delimiter cell is one dash or more, with optional colons, and the delimiter row has as many cells as the header row. Otherwise the lines stay a paragraph. Any line after the delimiter row is a table row, with or without a pipe, until a blank line or another block. Streamed one character at a time, a table appears at the same prefix as in remark and never turns back into text. See [MarkdownStreamingTest](../openui-fx-components/src/test/java/dev/openuifx/components/MarkdownStreamingTest.java).
- Code spans follow CommonMark. A backtick string closes at the next string of the same length, so ``` ``a`b`` ``` shows `` a`b ``. Line endings become spaces, and one space is stripped from each side. A backtick string with no match is text. See [MarkdownAndLinksTest](../openui-fx-components/src/test/java/dev/openuifx/components/MarkdownAndLinksTest.java).
- Inside a `Form`, `Input` and `TextArea` validate when they lose focus and clear their error when they gain it. `Select`, `RadioGroup`, `CheckBoxGroup`, `DatePicker`, `Chips` and `OptionCards` validate when a value is chosen, and `Slider` when the thumb is released. A submitting action still validates every field. See [ValidationTimingTest](../openui-fx-components/src/test/java/dev/openuifx/components/forms/ValidationTimingTest.java).
- `TextContent` breaks a line at a single newline, as `remark-breaks` does. `MarkDownRenderer` still joins the lines of a paragraph. See [TextContentLineBreakTest](../openui-fx-components/src/test/java/dev/openuifx/components/content/TextContentLineBreakTest.java).
- Cartesian, radial and scatter charts show a tooltip on hover with the category or slice, each series with its color, and `No data` for a missing value. Values use React's tooltip format, such as `48,000` and `1.2M`, and stacked bar segments add their percentage. Value axes abbreviate from 1000, as in `12K`, and take smaller decimals from the tick spacing. Line and area charts draw a dot only for a point with no neighbor and at the hovered category. See [ChartHoverAndFormatTest](../openui-fx-components/src/test/java/dev/openuifx/components/charts/ChartHoverAndFormatTest.java).

### Known differences from react-ui 0.20.6

| Area | React reference | OPENUI/FX |
| --- | --- | --- |
| `TextCallout` description | Shows the text as written, with no Markdown. | Parses CommonMark, as `MarkDownRenderer` does, so `**bold**` and links render. |
| `TextContent` math | `$$…$$` renders with KaTeX through `remark-math` and `rehype-katex`. | Shows the source text. Typesetting TeX in JavaFX needs a math layout engine such as JLaTeXMath, which the library does not bundle. |
| Markdown while streaming | Shows an unclosed `**bold`, `` `code ``, `~~` or `[link` as raw text until it closes. | While the reply streams, the last block of a Markdown string shows the content of an unclosed marker as if it were closed, and a link label as a link once its URL starts. An unclosed `[`, a marker with nothing after it yet and a run of marker characters at the very end are hidden. A marker inside a word, or more than 256 characters back, streams as written. The finished reply renders as CommonMark does. See [MarkdownStreamingTest](../openui-fx-components/src/test/java/dev/openuifx/components/MarkdownStreamingTest.java). |
| Long chart tooltips | With more than 10 series the tooltip lists 5 and ends with `Click to view all N`. | Lists 5 and ends with `N more`, because the tooltip has nothing to open. |
| Value axis spacing | d3 spaces ticks by 1, 2 or 5 times a power of ten. | JavaFX also spaces them by 2.5 or 0.25. Those labels keep the decimals the spacing needs, so `7.5` is not rounded to `8`. |
