// Run with Node 22+ and TypeScript 5 on NODE_PATH.
const fs = require("node:fs");
const path = require("node:path");
const ts = require("typescript");
const rev = "d347e541969ff2757e9f699977e5177bbfa3eb97";
const packages = ["angular", "react", "svelte", "vue"];
const cases = [];
for (const pkg of packages) {
  const dir = path.join(process.argv[2], "packages", pkg + "-lang", "src");
  for (const file of fs.readdirSync(dir, { recursive: true }).sort()) {
    if (!/\.(test|spec)\.[jt]sx?$/.test(file)) continue;
    const src = ts.createSourceFile(
      file,
      fs.readFileSync(path.join(dir, file), "utf8"),
      ts.ScriptTarget.Latest,
      true,
    );
    if (src.parseDiagnostics.length) throw Error(file);
    function walk(node, parents) {
      if (ts.isCallExpression(node)) {
        const each = ts.isCallExpression(node.expression);
        const fn = (each ? node.expression.expression : node.expression).getText(src);
        if (/^(describe|it|test|suite)(\.|$)/.test(fn)) {
          if (fn.endsWith(".each") && !each) return;
          if (!/^(describe|it|test|suite)(\.each)?$/.test(fn)) throw Error(fn);
          const title = node.arguments[0];
          const line = src.getLineAndCharacterOfPosition(node.getStart(src)).line + 1;
          let names = [title.text];
          if (each) {
            names = node.expression.arguments[0].elements.map((row) => {
              const value = ts.isArrayLiteralExpression(row)
                ? row.elements[0]
                : ts.isObjectLiteralExpression(row)
                  ? row.properties[0].initializer
                  : row;
              return title.text.replace(/%[sj]|\$response/, () => value.getText(src));
            });
          } else if (title.getText(src) === "id" && file.endsWith("conformance.interactions.test.tsx")) {
            const fixtures = path.join(process.argv[2], "spec/fixtures/1.0");
            names = fs
              .readdirSync(fixtures, { recursive: true })
              .sort()
              .filter((f) => /^[^/]+\/[^/]+\/interactions.json$/.test(f))
              .map((f) => path.dirname(f) + "#interactions");
          } else if (!ts.isStringLiteralLike(title)) throw Error(title.getText(src));
          for (const name of names) {
            if (/^(describe|suite)/.test(fn)) {
              ts.forEachChild(node, (child) => walk(child, [...parents, name]));
            } else {
              cases.push({ pkg, file, line, suite: parents.join(" › "), name });
            }
          }
          return;
        }
      }
      ts.forEachChild(node, (child) => walk(child, parents));
    }
    walk(src, []);
  }
}
if (process.argv.includes("--inventory")) {
  console.log(JSON.stringify(cases));
  process.exit();
}

const repo = path.resolve(__dirname, "../..");
const java = "openui-fx/src/test/java/dev/openuifx/";
const output = path.join(repo, "docs/upstream-tests/renderers.md");
const mapping = fs
  .readFileSync(path.join(__dirname, "renderers.jsonl"), "utf8")
  .trim()
  .split("\n")
  .map(JSON.parse);
const statuses = ["ported", "covered", "not applicable", "deviation"];
const counts = Object.fromEntries(packages.map((p) => [p, [0, 0, 0, 0]]));
const keys = new Set();
const remaining = new Map();
const identity = (parts) => JSON.stringify(parts);
for (const [id, pkg, file, suite, name, status, tests, note] of mapping) {
  const key = identity([pkg, file, suite, name]);
  if (
    keys.has(id) ||
    remaining.has(key) ||
    !statuses.includes(status) ||
    (status === "not applicable") !== !tests ||
    ((!tests || status === "deviation") && !note)
  )
    throw Error("Invalid or duplicate mapping " + id);
  keys.add(id);
  remaining.set(key, { id, status, tests, note });
}
const base = "https://github.com/thesysdev/openui/blob/" + rev;
function escapeCell(s) {
  return s
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll("|", "&#124;")
    .replaceAll("\n", "\\n")
    .replaceAll("`", "&#96;")
    .replaceAll("*", "&#42;");
}
function evidence(test, id, status) {
  const existing = status === "covered";
  const [cls, method] = existing ? test.split(".") : ["RendererTest", test];
  const file = java + (existing ? "adapter/" : "upstream/renderers/") + cls + ".java";
  const source = fs.readFileSync(path.join(repo, file), "utf8");
  const at = source.indexOf(" " + method + "(");
  const prefix = source.slice(0, at);
  if (at < 0 || (!existing && !prefix.slice(prefix.lastIndexOf("// Upstream:")).includes(id)))
    throw Error("Missing JUnit evidence for " + id + " " + test);
  return "[`" + test + "`](../../" + file + "#L" + prefix.split("\n").length + ")";
}
const rows = cases.map(({ pkg, file, line, suite, name }) => {
  const key = identity([pkg, file, suite, name]);
  const entry = remaining.get(key);
  if (!entry) throw Error("Unmapped case " + key);
  remaining.delete(key);
  const { id, status, tests, note } = entry;
  counts[pkg][statuses.indexOf(status)]++;
  const refs = tests
    ? tests
        .split("+")
        .map((t) => evidence(t, id, status))
        .join(", ")
    : "";
  const url = base + "/packages/" + pkg + "-lang/src/" + file + "#L" + line;
  return `| ${id} | ${pkg}-lang | [${file}](${url}) | ${escapeCell(suite)} | ${escapeCell(name)} | ${status} | ${refs} ${escapeCell(note)} |`;
});
if (remaining.size) throw Error("Stale mappings " + [...remaining.keys()].join("\n"));
const summary = [...packages, "Total"]
  .map((pkg) => {
    const totals = counts[pkg] ?? statuses.map((_, i) => packages.reduce((n, p) => n + counts[p][i], 0));
    return `| ${counts[pkg] ? pkg + "-lang" : pkg} | ${totals.join(" | ")} | ${totals.reduce((a, b) => a + b)} |`;
  })
  .join("\n");
const report = `# Upstream renderer cases

Generated from [the mapping](../../tools/upstream-tests/renderers.jsonl) against [${rev}](https://github.com/thesysdev/openui/tree/${rev}), the exact fixture revision. The checker expands literal Vitest tables, both tool kinds and the React interaction fixture loop. Parameter names use the source expressions. Counts are upstream cases, not independent Java tests.

| Package | Ported | Covered | Not applicable | Deviation | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
${summary}

Each case title states the behavior under test. Shared JUnit methods group equivalent behaviors across frameworks. Ported means the JavaFX equivalent runs under Monocle. Covered points to existing tests. Deviations have executable comparisons for the FX contract. They include renderer lifecycle differences and one Kotlin 1.3.0 catalog difference across two cases. Library.fromJson accepts an unknown root name where createLibrary throws. This is an accounting of the four suites, not a claim that all web assertions pass in JavaFX.

The ports use the fixture component registry, production controls for component defaults, reset for absent messages, native properties for callbacks and host-composed controls for query feedback. The FX field payload includes component type metadata. A failed first mount shows a diagnostic placeholder. FX calls update even when a node is unchanged.

## Reproduce

Use Node 22 or newer and a checkout of the revision above, including spec/fixtures/1.0. Run from the FX repository root.

\`\`\`sh
deps=$(mktemp -d)
npm install --prefix "$deps" typescript@5
NODE_PATH="$deps/node_modules" node tools/upstream-tests/renderers.cjs /path/to/openui
./gradlew :openui-fx:test --tests 'dev.openuifx.upstream.renderers.*'
\`\`\`

The default command checks case identities, JUnit references and this report. Use \`--inventory\` to inspect discovered cases or \`--write\` to regenerate after reviewing mappings. The JSON Lines columns are ID, package stem, path under src, suite, case, status, test methods and scope or reason.

## Cases

| ID | Package | Source | Describe path | Case and behavior | Status | JUnit cluster or reason |
| --- | --- | --- | --- | --- | --- | --- |
${rows.join("\n")}
`;
if (process.argv.includes("--write")) fs.writeFileSync(output, report);
else if (fs.readFileSync(output, "utf8") !== report) throw Error("Outdated renderers.md");
console.log(summary);
