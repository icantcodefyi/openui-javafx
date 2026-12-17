"""Inventory the pinned Vitest declarations. Run with a path to an upstream checkout."""
import ast
import collections
import csv
import pathlib
import re
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PIN = "d347e541969ff2757e9f699977e5177bbfa3eb97"
PREFIX = "packages/lang-core/src/"
URL = f"https://github.com/thesysdev/openui/blob/{PIN}/{PREFIX}"
CALL = re.compile(r"^( *)(describe|it|test)(?=[.(])", re.M)
TITLE = re.compile(r"""("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|id),""")


def inventory(checkout):
    def git(*args):
        return subprocess.check_output(["git", "-C", checkout, *args]).decode()

    for path in git("ls-tree", "-r", "--name-only", PIN, PREFIX).splitlines():
        if not path.endswith(".test.ts"):
            continue
        if git("hash-object", path) != git("rev-parse", PIN + ":" + path):
            sys.exit(f"Expected {path} at {PIN}")
        source = (pathlib.Path(checkout) / path).read_text()
        suites = {}
        for match in CALL.finditer(source):
            indent, kind = match.groups()
            # At this revision describe blocks use two-space indentation. Each
            # table ends in ])( and fixture loops use the variable id.
            tail = source[match.end():]
            if tail.startswith(".each("):
                tail = tail.split("])(", 1)[1]
            else:
                assert tail.startswith("(")
                tail = tail[1:]
            title = TITLE.match(tail.lstrip())[1]
            if title == "id":
                name = ("fixture id · replay interactions and compare the resulting state and events"
                        if "interactions" in path else "fixture id · compare program or validation output")
            else:
                name = ast.literal_eval(title)
            suites = {i: v for i, v in suites.items() if i < len(indent)}
            if kind == "describe":
                suites[len(indent)] = name
            else:
                line = source.count("\n", 0, match.start()) + 1
                yield f"{path[len(PREFIX):]}:{line}", " › ".join(suites.values()), name


def main():
    cases = list(inventory(sys.argv[1]))
    with (HERE / "lang-core.csv").open() as file:
        rows = list(csv.DictReader(file))
    mapping = {row["id"]: row for row in rows}
    ids = {case[0] for case in cases}
    if len(rows) != len(mapping) or ids != mapping.keys():
        sys.exit(f"Duplicate or unmatched IDs: {ids ^ mapping.keys()}")
    counts = collections.Counter(row["status"] for row in rows)
    categories = ["ported", "covered", "not applicable", "failing-deviation"]
    if counts.keys() - set(categories):
        sys.exit("Unknown status")
    totals = ", ".join(f"{counts[c]} {c}" for c in categories)
    lines = ["# lang-core test inventory", "",
             f"OpenUI [`{PIN}`]({URL}) · @openuidev/lang-core 1.3.0", "",
             f"**{len(rows)} declarations** · {totals}.", "",
             "Counts use one row per Vitest declaration. Parameter tables, both tool kinds and fixture loops count once per declaration. The suite and title describe the behavior under test. A failing-deviation test asserts the observed difference and must be reviewed on upgrade.", "",
             "The two fixture declarations run through 59 program/validation cases and 12 interactions. The tool compatibility table runs 12 expressions with both Query and Mutation. The store and bound-field tests loop over the upstream inputs. These counts do not imply execution of the original TypeScript suite.", "",
             "## Differences pinned by the Java tests", "",
             "With `com.openui:openui-lang:1.3.0`, three upstream expectations differ. Each test asserts the observed Kotlin behavior so a parser upgrade will flag changes.", "",
             "- TypeScript skips composite validation for `AnyBox({anything: true})`. Kotlin reports `type-mismatch` at `/combo` for the string-or-number union.",
             "- TypeScript keeps the recipe object with `steps: [\"Boil\", null]` as data. Kotlin turns it into an action plan with two unknown steps.",
             "- A forged literal custom action yields an empty plan in TypeScript. Kotlin drops the action property. Neither executes the forged step.", "",
             "## Port conventions", "",
             "Tests use the Java runtime's equivalent public behavior. For example, the mock TypeScript resolver returns a bare value for mutations, while Java wraps it in `MutationResult` and reads `m.data.value`. The FX tests use window hide/show for remount, `@Run` for explicit retry and actual bound controls for field values. The mixed prompt/parser test uses the same spec for both operations. Serializer and envelope vectors capture the complete inputs and outputs from the pinned TypeScript tests. The Java tests also parse serialized trees again, merge a patch, and check every response prefix. The direct schema test uses representable JSON fragments through the parser, since Java has no JavaScript `undefined`.", "",
             "Regenerate with `python3 tools/upstream-tests/lang-core.py /path/to/openui` from a checkout of the pinned revision. Java ports live in `dev.openuifx.upstream.core`. Existing coverage lives in `dev.openuifx.adapter`.", "",
             "| Source | Suite | Behavior | Status | Java test or reason |",
             "| --- | --- | --- | --- | --- |"]
    for key, suite, name in cases:
        path, line = key.split(":")
        status, detail = mapping[key]["status"], mapping[key]["detail"]
        if not detail.strip():
            sys.exit(f"Missing detail for {key}")
        if status != "not applicable":
            folder = "adapter" if status == "covered" else "upstream/core"
            cls, method = detail.split()[0].split("#")
            java = f"openui-fx/src/test/java/dev/openuifx/{folder}/{cls}.java"
            code = (ROOT / java).read_text()
            if folder == "adapter":
                pattern = rf"@Test(?:Factory)?\s+[^\n]*\b{re.escape(method)}\("
            else:
                pattern = rf"// {re.escape(key)}\s+@Test @DisplayName\([^\n]*\)\s+void {re.escape(method)}\("
            if not re.search(pattern, code):
                sys.exit(f"Missing {detail} for {key}")
            detail = f"[{detail}](../../{java})"
        cells = [f"[`{key}`]({URL}{path}#L{line})", suite or "Top level", name, status, detail]
        lines.append("| " + " | ".join(c.replace("|", "&#124;") for c in cells) + " |")
    (ROOT / "docs/upstream-tests/lang-core.md").write_text("\n".join(lines) + "\n")
    print(len(rows), totals)


if __name__ == "__main__":
    main()
