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

    private void run(Path dir) {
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
