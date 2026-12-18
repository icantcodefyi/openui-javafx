// Run with npm ci --ignore-scripts && npm run generate. No Java output is an input.
import { createParser, split, tokenize, createQueryManager, createStreamingParser, createStore, evaluate, evaluateRoot, isElementNode,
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
const archives = [];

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

const seeds = [17, 101, 4099, 65537];
const counts = { programs: 0, prefix: 0, random: 0, finish: 0 };
function randomEnds(source, seed) {
  const ends = [];
  let end = 0;
  while (end < source.length) {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    end = Math.min(source.length, end + 1 + (seed >>> 26));
    ends.push(end);
  }
  return ends;
}

// lang-core omits positions for punctuation and literals. Scan their raw spans,
// checking the number of emitted tokens against the pinned lexer (excluding EOF).
function tokenEnds(source) {
  const spans = /#[^\n]*|\/\/[^\n]*|"(?:\\[\s\S]|[^"\\])*(?:"|$)|'(?:\\[\s\S]|[^'\\])*(?:'|$)|[$@]?[a-zA-Z_]\w*|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?|==|!=|>=|<=|&&|\|\||\n|[()\[\]{},:=!<>?&|.+*\/%-]/g;
  const ends = [];
  const tokens = tokenize(source);
  for (const match of source.matchAll(spans)) {
    if (/^-\d/.test(match[0]) && tokens[ends.length].t === 21) ends.push(match.index + 1);
    if (!match[0].startsWith("#") && !match[0].startsWith("//")) ends.push(match.index + match[0].length);
  }
  if (ends.length !== tokens.length - 1) throw Error("Token spans: " + source);
  return ends;
}

function generate(name, source, spec) {
  counts.programs++;
  const library = libraryFor(spec);
  const functions = spec.schema.functions?.Upper ?
    { Upper: { ...spec.schema.functions.Upper, fn: ({ text }) => text.toUpperCase() } } : {};
  const lines = [JSON.stringify({ name, sha256: createHash("sha256").update(source).digest("hex"),
    ...(name.startsWith("generated/") && { source }) })];
  function snapshot(result, order, complete) {
    const store = createStore();
    store.initialize(result.stateDeclarations, {});
    const queries = createQueryManager(null);
    const ctx = { getState: name => store.get(name), resolveRef: name => queries.getResult(name),
      functions, actions: spec.schema.actions };
    // No tool provider. Only the declared Query defaults are available.
    queries.evaluateStatements(result.queryStatements, ctx);
    const errors = [...result.meta.errors];
    const root = summarize(evaluateRoot(result, { ctx, library, store, errors }), ctx);
    const snapshot = { order, root, state: result.stateDeclarations,
      errors: errors.map(({ source = "parser", code, statementId = null, component = null, path = null }) =>
        ({ source, code, statementId, component, path: path || null })),
      unresolved: result.meta.unresolved.slice().sort(), incomplete: result.meta.incomplete, streaming: !complete };
    queries.dispose();
    return snapshot;
  }
  function replay(kind, ends) {
    lines.push(JSON.stringify({ kind, ends: kind === "prefix" ? null : ends }));
    let parser = createStreamingParser(spec.schema, spec.root);
    let previous = 0;
    for (const end of ends) {
      const complete = kind === "finish";
      const prefix = source.slice(0, end);
      if (complete) parser = createStreamingParser(spec.schema, spec.root);
      let result = parser.push(source.slice(previous, end), false);
      if (complete) result = parser.push("", true);
      else previous = end;
      const order = split(tokenize(prefix)).map(stmt => stmt.id);
      const expected = snapshot(result, order, complete);
      // §4 rule 7 promotes an implicitly closed replacement at EOF. The
      // streaming engine retains the old value. Pin both upstream outputs.
      if (complete && (name === "evaluation/004-duplicate-later-wins" || name.startsWith("generated/"))
          && /\n(?:t = Text\((?:"second")?|title = TextContent\((?:"Updated \d+")?)$/.test(prefix)) {
        const batch = snapshot(createParser(spec.schema, spec.root).parse(prefix), order, true);
        if (encode(batch) !== encode(expected)) expected.batch = batch;
      }
      // §2.3. These cuts end inside an identifier in the row template. TypeScript
      // retains one null for that unresolved direct child in each of the three rows.
      if (name.startsWith("generated/") && name.endsWith("/1")
          && /@Each\(rows, "row", Stack\(\[(?:[A-Za-z]+|TextContent\(row.name\), [A-Za-z]+)$/.test(prefix)) {
        const written = structuredClone(expected);
        const rows = written.root.props.children.at(-1).props.children;
        if (rows.length !== 3) throw Error(prefix);
        for (const row of rows) {
          if (row.props.children.pop() !== null) throw Error(prefix);
        }
        expected.written = written;
      }
      lines.push(encode(expected));
      counts[kind]++;
    }
  }
  replay("prefix", Array.from({ length: source.length }, (_, i) => i + 1));
  for (const seed of seeds) replay("random", randomEnds(source, seed));
  replay("finish", tokenEnds(source));
  archives.push(gzipSync(lines.join("\n") + "\n", { level: 6 }));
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

// Exercise each component in three positions with varying dependency order.
for (const [i, type] of Object.keys(standard.components).entries()) {
  for (let variant = 0; variant < 3; variant++) {
    const n = i * 3 + variant + 1;
    const rows = Array.from({ length: 2 + variant }, (_, j) =>
      `{name: "item ${n + j}", kids: ["α", "東京"], price: ${n * (j + 1)}.75}`);
    const data = `rows = [${rows.join(", ")}]`;
    const item = `${type}(${['"sample"', '[TextContent("child")]', 'rows'][variant]})`;
    const statements = [
      `root = Stack([title, sample, list, submit, status])`,
      `$count = ${n}`,
      `title = TextContent("Café 🚀 \\n \\"batch\\" ${n}")`,
      `sample = ${item}`,
      `list = Stack(@Each(rows, "row", Stack([TextContent(row.name), Stack(@Each(row.kids, "kid", TextContent(kid)))])))`,
      `current = Query("read", {id: ${n}}, "pending")`,
      `save = Mutation("write", {value: $count})`,
      `submit = Button("Send", Action([@Set($count, $count + ${n} * 2), @Run(save), @Reset($count), @OpenUrl("https://example.org/${n}"), @ToAssistant("Done")]))`,
      `status = TextContent($count > ${i} ? current : "empty")`,
      `title = TextContent("Updated ${n}")`, data
    ];
    if (variant === 1) statements.unshift(statements.pop());
    if (variant === 2) statements.push(statements.shift());
    generate(`generated/${type}/${variant}`, statements.join("\n") + "\n", standard);
  }
}
// Strings that keep their raw text because an escape is not JSON, split surrogate pairs, and a
// total over data written after it.
const strings = {
  "codeblock-regex": `root = CodeBlock("python", "import re\nprint(re.findall('\\d+', s))")\n`,
  "escape-turns-raw": `root = TextContent("tab\\there \\q\ny")\n`,
  "backslash-line-break": `root = TextContent("a\\\nb\\u0021")\n`,
  "surrogate-raw": `root = TextContent("Hi \u{1F600} there")\n`,
  "surrogate-escaped": `root = TextContent("Hi \\uD83D\\uDE00 there")\n`,
  "total-data-last": `root = Card([header, body])\nbody = TextContent("Body " + total)\ntotal = @Sum(prices)\nprices = [1, 2, 3.5, 40]\n`,
};
for (const [name, source] of Object.entries(strings)) generate(`generated/strings/${name}`, source, standard);
writeFileSync("prefixes.jsonl.gz", Buffer.concat(archives));
console.log(counts);
