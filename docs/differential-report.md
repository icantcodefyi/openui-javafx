# Differential replay against lang-core 1.3.0

The default Gradle build compares **290,871 frames across 311 programs**. Of those frames, **290,541 match** the TypeScript streaming API exactly. All 330 differences occur at end of input in unfinished redefinitions.

| Schedule | Compared | Exact streaming matches | Differences |
| --- | ---: | ---: | ---: |
| One UTF-16 unit per push | 203,144 | 203,144 | 0 |
| Four randomized streams | 26,903 | 26,903 | 0 |
| Finish at each token end | 60,824 | 60,494 | 330 |
| Total | 290,871 | 290,541 | 330 |

| Source | Programs | Single unit | Random | Finish |
| --- | ---: | ---: | ---: | ---: |
| Conformance fixtures | 58 | 6,094 | 861 | 2,298 |
| Bundled demos | 7 | 11,192 | 1,436 | 2,766 |
| Generated | 246 | 185,858 | 24,606 | 55,760 |

These counts include repeated offsets reached through different chunk histories. The original 58 fixtures and seven demos supply 17,286 of the single-unit prefixes. The separate production-renderer tests still use those original programs.

## Inputs and comparison

The [generator](../tools/upstream-diff/generate.mjs) reads the standard catalog and generates three programs per component (246 total). The three variants change argument shape and the order of the root and data definitions. Some arguments deliberately violate the schema to exercise diagnostics. The programs include forward references, replacements, nested `@Each`, member access, ternaries, arithmetic, Query and Mutation, and action plans with `@Set`, `@Reset`, `@Run`, `@OpenUrl` and `@ToAssistant`. Actions are compared as data. No tools are called.

Each randomized replay starts from seed 17, 101, 4099 or 65537. The generator uses the high six bits of a 32-bit linear congruential sequence plus one, clipping the last chunk to the remaining length. Among the generated programs, 59 random boundaries fall after an escape backslash, 837 between digits and one inside a surrogate pair. The API consumes UTF-16 strings, so this measures decoded text streaming. Each finish case starts with an independent truncated source, pushes it once, then signals EOF. Only the resulting finished frame counts.

[UpstreamDiffTest](../openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) checks source digests and compares the evaluated tree, declared state, ordered structural errors, sorted unresolved names, incomplete and streaming flags, and statement IDs in source order including duplicates. Both sides use their own lexer and statement splitter for order because the public parse results omit the full list. The corpus occupies 2,305,493 bytes as concatenated gzip members.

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
