// Run with npm ci --ignore-scripts && npm run generate. No Java output is an input.
import { createQueryManager, createStreamingParser, createStore, evaluate, evaluateRoot, isElementNode,
  isReactiveAssign, markReactive } from "@openuidev/lang-core";
import { readFileSync, readdirSync, existsSync, statSync, writeFileSync } from "node:fs";
import { gzipSync } from "node:zlib";
import { createHash } from "node:crypto";

const read = file => readFileSync(file, "utf8");
const json = file => JSON.parse(read(file));
const fixtures = "../../openui-fx/src/test/resources/conformance";
const demos = "../../examples/src/main/resources/dev/openuifx/examples/demos";
// JSON.stringify normally discards the sign of -0. Preserve it for exact numeric comparisons.
const encode = value => JSON.stringify(value, (_, v) => Object.is(v, -0) ? JSON.rawJSON("-0.0") : v);
const lines = [];
let states = 0;

// Reconstruct the reactive prop markers used by evaluateRoot from the published signatures.
function libraryFor(spec) {
  const components = {};
  for (const [name, component] of Object.entries(spec.components)) {
    const shape = {};
    for (const [, key] of component.signature.matchAll(/(\w+)\??:\s*\$binding</g))
      markReactive(shape[key] = {});
    components[name] = { props: { shape } };
  }
  return { components };
}

// Same public wire shape as the Level 1 expected.json files. Preserve null array slots.
function summarize(value, ctx) {
  const visit = x => summarize(x, ctx);
  if (value == null) return null;
  if (isElementNode(value)) {
    const props = visit(value.props);
    for (const key in props) if (props[key] == null) delete props[key];
    return { type: value.typeName, props };
  }
  if (isReactiveAssign(value)) return { $binding: value.target };
  if (Array.isArray(value)) return value.map(visit);
  if (Array.isArray(value.steps)) {
    const actions = value.steps.map(s => {
      switch (s.type) {
        case "set": return { action: "Set", args: [s.target, visit(evaluate(s.valueAST, ctx))] };
        case "reset": return { action: "Reset", args: s.targets };
        case "run": return { action: "Run", args: [s.statementId] };
        case "continue_conversation": return { action: "ToAssistant",
          args: s.context == null ? [s.message] : [s.message, visit(s.context)] };
        case "open_url": return { action: "OpenUrl", args: [s.url] };
        case "custom_action": return { action: s.name,
          args: Object.keys(ctx.actions[s.name].params.properties).map(k => visit(s.params[k])) };
        default: throw Error("Unknown action " + JSON.stringify(s));
      }
    });
    return { actions };
  }
  if (typeof value === "object")
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, visit(v)]));
  return value;
}

function generate(name, source, spec) {
  const parser = createStreamingParser(spec.schema, spec.root);
  const library = libraryFor(spec);
  const functions = spec.schema.functions?.Upper ?
    { Upper: { ...spec.schema.functions.Upper, fn: ({ text }) => text.toUpperCase() } } : {};
  lines.push(JSON.stringify({ name, sha256: createHash("sha256").update(source).digest("hex") }));
  for (let i = 0; i < source.length; i++) {
    // All prefixes, including the last character, precede the end signal.
    const complete = false;
    const result = parser.push(source[i], complete);
    const store = createStore();
    store.initialize(result.stateDeclarations, {});
    const queries = createQueryManager(null);
    const ctx = { getState: name => store.get(name), resolveRef: name => queries.getResult(name),
      functions, actions: spec.schema.actions };
    // No tool provider. Only the declared Query defaults are available.
    queries.evaluateStatements(result.queryStatements, ctx);
    const errors = [...result.meta.errors];
    const root = summarize(evaluateRoot(result, { ctx, library, store, errors }), ctx);
    lines.push(encode({ root, state: result.stateDeclarations,
      errors: errors.map(({ source = "parser", code, statementId = null, component = null, path = null }) =>
        ({ source, code, statementId, component, path: path || null })),
      unresolved: result.meta.unresolved.slice().sort(), incomplete: result.meta.incomplete, streaming: !complete }));
    queries.dispose();
    states++;
  }
}

const fixtureSpec = json(fixtures + "/library.json");
for (const group of readdirSync(fixtures).sort()) {
  const folder = fixtures + "/" + group;
  if (!statSync(folder).isDirectory()) continue;
  for (const name of readdirSync(folder).sort()) {
    const path = folder + "/" + name;
    if (existsSync(path + "/chunks.json")) generate(group + "/" + name, json(path + "/chunks.json").join(""), fixtureSpec);
    else if (existsSync(path + "/input.oui")) generate(group + "/" + name, read(path + "/input.oui"), fixtureSpec);
  }
}
const standard = json("../../openui-fx/src/main/resources/dev/openuifx/standard.json");
for (const name of readdirSync(demos).sort().filter(n => n.endsWith(".openui")))
  generate(name, read(demos + "/" + name), standard);
writeFileSync("prefixes.jsonl.gz", gzipSync(lines.join("\n") + "\n", { level: 9 }));
console.log(states, "streaming states generated");
