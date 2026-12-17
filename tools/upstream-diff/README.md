# Streaming reference corpus

The Gradle tests read [prefixes.jsonl.gz](prefixes.jsonl.gz) offline. To regenerate it from this directory with Node 24 or newer, run

```sh
npm ci --ignore-scripts
npm run generate
```

The lockfile pins the TypeScript engine to `@openuidev/lang-core` 1.3.0. The [generator](generate.mjs) reads the checked-in fixtures, demos and library specifications directly. It has no dependency on the Java build. Malformed prefixes can produce upstream console warnings about unmapped Query nodes.

Each JSON Lines section begins with the program name and SHA-256 digest of the UTF-8 source. The next lines represent successive single UTF-16 code units pushed into one upstream streaming parser, including the final character before the end signal. For streaming fixtures the source is the concatenation of the supplied chunks. Editing patches and the validation-only case are outside the prefix corpus.

Each record follows the [Level 1 wire format](../../openui-fx/src/test/resources/conformance/README.md) for the evaluated tree, declared state and structural diagnostics. The evaluator uses a fresh store initialized from those declarations and an offline query manager for defaults. The generator marks bindable props from the component signatures and supplies the fixture function `Upper`. It sorts unresolved names, represents an absent diagnostic path as null, and preserves negative zero in JSON. The incomplete flag comes from parser metadata. The streaming flag records whether the caller has sent an end signal.

[UpstreamDiffTest](../../openui-fx/src/test/java/dev/openuifx/adapter/UpstreamDiffTest.java) verifies source digests and exact record equality against the Java adapter. There is no difference allowlist. Rule 7 applies to both incremental parsers. It can produce differences in the separate comparison to a completed one-shot render.
