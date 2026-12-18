package dev.openuifx.adapter;

import com.openui.lang.*;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static dev.openuifx.adapter.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class ProgramConformanceTest {
    @TestFactory Stream<DynamicTest> levelOne() throws IOException {
        return folders().map(dir -> dynamicTest(ROOT.relativize(dir).toString(), () -> run(dir)));
    }

    private void run(Path dir) throws Exception {
        if (Files.exists(dir.resolve("validation.json"))) {
            for (var row : rows(dict(json(dir, "validation.json")).get("cases"))) {
                var rules = RuleValidationKt.parseStructuredRules(Values.of(row.get("rules")));
                var error = RuleValidationKt.validateRules(Values.of(row.get("value")), rules);
                assertEquals(row.get("valid"), error == null, row.toString());
            }
            return;
        }
        var expected = dict(json(dir, "expected.json"));
        var program = new Program(LIBRARY);
        if (Files.exists(dir.resolve("chunks.json"))) {
            for (String chunk : chunks(dir)) {
                program.push(chunk);
                new Canonical(program.result());
            }
            program.finish();
            check(expected, program.text(), new Canonical(program.result()));
        }
        program.set(source(dir));
        if (Files.exists(dir.resolve("patch.oui"))) {
            program.patch(text(dir, "patch.oui"));
        }
        var actual = new Canonical(program.result());
        check(expected, program.text(), actual);
        if (dir.toString().contains("-roundtrip-")) {
            var serialized = actual.serialize();
            assertEquals(expected.get("root"), new Canonical(LIBRARY.parse(serialized)).root, serialized);
        }
        checkView(dir, expected);
    }

    /**
     * The same case through what an embedder reads: the view's unresolved references, errors and
     * incomplete flag after the stream ends. The parser layer passing is not enough when the view
     * reports something else.
     */
    private static void checkView(Path dir, Map<String, Object> expected) throws Exception {
        FxHarness.fx(() -> {
            var app = new FxHarness();
            try {
                if (Files.exists(dir.resolve("chunks.json"))) {
                    for (String chunk : chunks(dir)) {
                        app.view.push(chunk);
                        app.view.flush();
                    }
                    app.view.finish();
                    app.view.flush();
                } else {
                    app.load(source(dir));
                }
                if (Files.exists(dir.resolve("patch.oui"))) {
                    app.view.applyPatch(text(dir, "patch.oui"));
                    app.view.flush();
                }
                var unresolved = ((List<?>) expected.get("unresolved")).stream().map(String::valueOf).sorted().toList();
                assertEquals(unresolved, app.view.getUnresolvedReferences(), "view unresolved");
                assertEquals(expected.get("incomplete"), app.view.isIncomplete(), "view incomplete");
                var errors = rows(expected.get("errors"));
                var shown = app.view.getErrors().stream().map(Canonical::fields).toList();
                assertEquals(errors.size(), shown.size(), () -> "view errors: expected " + errors + " got " + shown);
                claim(errors, shown);
                if (expected.containsKey("errorObjects")) claim(rows(expected.get("errorObjects")), shown);
            } finally {
                app.close();
            }
        });
    }

    static void check(Map<String, Object> expected, String source, Canonical actual) {
        if (expected.containsKey("statements")) {
            var ids = Pattern.compile("(?m)^(\\$?\\w+)\\s*=(?!=)").matcher(source)
                    .results().map(r -> r.group(1)).toList();
            assertEquals(expected.get("statements"), ids);
        }
        var meta = actual.result.getMeta();
        assertEquals(expected.get("root"), actual.root, "root");
        assertEquals(expected.get("incomplete"), meta.getIncomplete(), "incomplete");
        assertEquals(new HashSet<>((List<?>) expected.get("orphans")), new HashSet<>(meta.getOrphaned()), "orphans");
        assertEquals(new HashSet<>((List<?>) expected.get("unresolved")), new HashSet<>(meta.getUnresolved()), "unresolved");
        if (expected.containsKey("state"))
            assertEquals(expected.get("state"), Values.map(actual.result.getStateDeclarations()), "state");
        var errors = rows(expected.get("errors"));
        assertEquals(errors.size(), actual.errors.size(), () -> "expected " + errors + " got " + actual.errors);
        claim(errors, actual.errors);
        if (expected.containsKey("errorObjects")) claim(rows(expected.get("errorObjects")), actual.errors);
    }

    private static void claim(List<Map<String, Object>> expected, List<Map<String, Object>> actual) {
        var pool = new ArrayList<>(actual);
        expected.stream().sorted(Comparator.comparingInt(e -> -e.size())).forEach(e ->
            assertTrue(pool.remove(pool.stream().filter(a -> matches(e, a)).findFirst().orElse(null)),
                    () -> "missing " + e + " in " + actual));
    }
}
