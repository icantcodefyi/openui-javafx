# OpenUI/FX documentation

## Start here

Read these in order. Each takes a few minutes, and together they cover what you need to ship.

1. [Getting started](getting-started.md). Run a small app that streams OpenUI Lang into a window, then test it without one.
2. [Embedding the view](embedding.md). Put the view in your app: connect a model, show chat replies, keep state and call your own tools. The [expense desk](../examples-desk/README.md) is a small app that does all of this, and the [Swing tickets](../examples-swing/README.md) example does it inside a Swing window. The [answer desk](../examples-monid/README.md) answers questions with paid Monid data on one Monid key.
3. [Custom components](custom-components.md). Add a rating widget the model can write, with a test.
4. [Architecture](architecture.md). How text becomes controls, and which file to open when you want to change something. [How streaming works](streaming.md) looks closer at unfinished text.

## Reference

You don't need these to get started. They hold the details and the evidence behind the pages above.

- [Components](components.md) lists every prop of every component.
- [Host API details](host-api.md) covers the edge cases of embedding and custom components: unusable replies, number types, listeners, stored messages and custom functions.
- [Core API](../openui-fx/README.md) describes the renderer, its input lifecycle and its parser notes.
- [API reference](https://javadoc.io/doc/io.github.icantcodefyi/openui-fx/0.5.0) is the Javadoc on javadoc.io.
- [Verification](verification.md) lists the test suites and how to run them, including a quick check.
- [Spec compatibility](spec-compatibility.md) lists where OpenUI/FX follows the written spec and where the TypeScript reference differs.
- [Streaming report](streaming-report.md) and [benchmarks](benchmarks.md) record the streaming tests, the fuzzer and the performance measurements.
- [Upstream tests](upstream-tests/lang-core.md) maps each ported lang-core and [renderer](upstream-tests/renderers.md) test to its Java test. The [differential report](differential-report.md) compares streamed states with the TypeScript reference.
- [Playground](playground.md) has download and source-build instructions. [Monid](monid.md) explains its live data provider.
