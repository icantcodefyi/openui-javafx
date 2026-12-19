# Differential replay against lang-core 1.3.0

The default Gradle build compares **291,490 frames across 317 programs**. Every frame is accounted for. **289,439 match** the TypeScript streaming API exactly. The other 2,051 are places where the TypeScript reference departs from the written spec, and OPENUI/FX follows the spec. Each of those frames has two checked outcomes: the raw parser output must equal TypeScript, and the finished result must equal what the spec requires.

| Schedule | Compared | Exact streaming matches | Differences |
| --- | ---: | ---: | ---: |
| One UTF-16 unit per push | 203,600 | 202,288 | 1,312 |
| Four randomized streams | 26,966 | 26,721 | 245 |
| Finish at each token end | 60,924 | 60,430 | 494 |
| Total | 291,490 | 289,439 | 2,051 |

| Source | Programs | Single unit | Random | Finish |
| --- | ---: | ---: | ---: | ---: |
| Conformance fixtures | 58 | 6,094 | 861 | 2,298 |
| Bundled demos | 7 | 11,322 | 1,450 | 2,790 |
| Generated | 246 | 185,858 | 24,606 | 55,760 |
| Strings and data order | 6 | 326 | 49 | 76 |

These counts include repeated offsets reached through different chunk histories. The original 58 fixtures and seven demos supply 17,416 of the single-unit prefixes. The separate production-renderer tests use those original programs and the string and data-order programs.

## Audit a frame

Open `evidence["upstream-diff"]` in `build/reports/judge/report.json`, or the top level of `build/reports/upstream-diff.json` after the full build. Each entry in `divergences` names the program, schedule, frame, UTF-16 prefix length, clause and proving test. Indices start at zero. Schedule 0 sends one unit at a time, 1 through 4 use the seeds below in order and 5 finishes an independent prefix. Program, schedule index and frame identify one record even when offsets repeat.

`expectedSha256` hashes the TypeScript streaming snapshot and `actualSha256` the Java adapter snapshot. Both use UTF-8 of `OpenUIValue.toJson()` with object keys sorted recursively and array order preserved. The test compares the full snapshots before hashing them. An unannotated mismatch, an annotation outside the source cuts below or a changed outcome fails the test. The [other spec cases](spec-compatibility.md#reference-runtime-and-production-controls) have separate tests.

## Inputs and comparison

The [generator](../tools/upstream-diff/generate.mjs) reads the standard catalog and generates three programs per component (246 total). The three variants change argument shape and the order of the root and data definitions. Some arguments deliberately violate the schema to exercise diagnostics. The programs include forward references, replacements, nested `@Each`, member access, ternaries, arithmetic, Query and Mutation, and action plans with `@Set`, `@Reset`, `@Run`, `@OpenUrl` and `@ToAssistant`. Actions are compared as data. No tools are called. Six more programs cover strings and statement order: a code block with a regular expression and a raw line break, a string that an unknown escape turns raw, a backslash before a raw line break, a surrogate pair raw and escaped, and a total written before its data.

Each randomized replay starts from seed 17, 101, 4099 or 65537. The generator uses the high six bits of a 32-bit linear congruential sequence plus one, clipping the last chunk to the remaining length. Among the generated programs, 59 random boundaries fall after an escape backslash, 837 between digits and one inside a surrogate pair. The API consumes UTF-16 strings, so this measures decoded text streaming. Each finish case starts with an independent truncated source, pushes it once, then signals EOF. Only the resulting finished frame counts.

[UpstreamDiffTest](../openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) checks source digests and compares the evaluated tree, declared state, ordered structural errors, sorted unresolved names, incomplete and streaming flags, and statement IDs in source order including duplicates. Both sides use their own lexer and statement splitter for order because the public parse results omit the full list. The corpus occupies 2,325,495 bytes as concatenated gzip members.

## Computed arrays (§2.3) — matches written spec; reference differs

In generated variant 1, three rows exist while the inner `Stack([TextContent(row.name), Stack(...)])` is arriving. A cut within either component name gives an unresolved reference. TypeScript leaves a trailing null in each row. OPENUI/FX omits that entry and retains the unresolved name. The generator stores the original TypeScript record and a separate `written` copy that removes exactly one verified null per row. The test checks both complete snapshots and pins 1,312 single-unit, 245 random and 164 finish differences. No original fixture or demo prefix changed.

The corrections for member access on a component (§3.1) and for invalid components in computed arrays (§8.4) change no frame of the corpus, so they add no difference. [LanguageRulesTest](../openui-fx/src/test/java/dev/openuifx/adapter/LanguageRulesTest.java) pins the corrected results, and [spec compatibility](spec-compatibility.md#adapter-corrections-matches-written-spec-reference-differs) lists the reference results.

## EOF deviation

At the opening parenthesis or immediately after the string argument of a replacement, both upstream streaming parsers retain the old definition even when signalled complete. Under §4 rule 7 the adapter reparses on finish and promotes the implicitly closed replacement. The result is either a missing-required diagnostic and an omitted child, or the new text. This affects two cuts in `evaluation/004-duplicate-later-wins` and two cuts in each of 164 generated cases with the root already present. In the other 82 cases the root comes later.

For these frames the test requires exact equality between the raw Kotlin and TypeScript streaming results **and** between the finished Java adapter and TypeScript batch parse. It also requires the two outcomes to differ and pins the count. No fields are skipped. The expansion found no new adapter defect.

## Reproduce

Run from the repository root with Java 17. The checked-in corpus requires no Node installation to replay. To regenerate first, use Node 24 or newer with the pinned lockfile.

```sh
(cd tools/upstream-diff && npm ci --ignore-scripts && npm run generate)
./gradlew :openui-fx:test --tests dev.openuifx.adapter.UpstreamDiffTest --rerun-tasks
```

A local isolated JUnit run took 11.54 seconds on macOS arm64, OpenJDK 17.0.19. This excludes compilation and reference generation. The full corpus runs in CI without an opt-in property.
