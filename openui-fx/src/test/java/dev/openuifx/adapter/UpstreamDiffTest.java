package dev.openuifx.adapter;

import com.openui.lang.OpenUIValue;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class UpstreamDiffTest {
    @Test void everyPrefixAgainstLangCore() throws Exception {
        int compared = 0, equal = 0;
        AssertionError firstDifference = null;
        var corpus = Path.of("../tools/upstream-diff/prefixes.jsonl.gz");
        try (var input = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(corpus)), UTF_8))) {
            for (var test : StreamingCases.all()) {
                String source = test.source();
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(UTF_8)));
                assertEquals(Map.of("name", test.name(), "sha256", hash), read(input), "Regenerate tools/upstream-diff");
                var stream = new Program(test.library());
                for (int i = 1; i <= source.length(); i++) {
                    stream.push(source.substring(i - 1, i));
                    var expected = read(input);
                    var actual = snapshot(stream);
                    compared++;
                    if (expected.equals(actual)) equal++;
                    else if (firstDifference == null) {
                        firstDifference = new AssertionError(test.name() + " prefix " + i
                                + "\nlang-core " + expected + "\nJavaFX " + actual);
                    }
                }
            }
            assertNull(input.readLine());
        }
        System.out.printf("%d states compared with upstream lang-core, %d equal%n", compared, equal);
        StreamingCases.report("upstream-diff", Map.of("compared", compared, "equal", equal,
                "differences", compared - equal, "version", "1.3.0"));
        if (firstDifference != null) throw firstDifference;
    }

    private static Map<String, Object> read(BufferedReader input) throws IOException {
        return Fixtures.dict(Values.unwrap(OpenUIValue.Companion.fromJson(Objects.requireNonNull(input.readLine()))));
    }

    private static Map<String, Object> snapshot(Program stream) {
        var result = stream.result();
        var canonical = new Canonical(result);
        var fields = new LinkedHashMap<String, Object>();
        fields.put("root", canonical.root);
        fields.put("state", Values.map(result.getStateDeclarations()));
        fields.put("errors", canonical.errors);
        fields.put("unresolved", result.getMeta().getUnresolved().stream().sorted().toList());
        fields.put("incomplete", result.getMeta().getIncomplete());
        fields.put("streaming", stream.streaming());
        return fields;
    }
}
