package dev.openuifx.adapter;

import com.openui.lang.OpenUIValue;
import com.openui.lang.ParseResult;
import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class UpstreamDiffTest {
    private static final int GENERATED = 82 * 3 + 6;
    /** Compare every nth program. quickCheck sets 8; the build compares all of them. */
    private static final int EVERY = Integer.getInteger("upstreamDiff.every", 1);

    @Test void everyPrefixAgainstLangCore() throws Exception {
        int compared = 0, equal = 0;

        var corpus = Path.of("../tools/upstream-diff/prefixes.jsonl.gz");
        try (var input = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(corpus)), UTF_8))) {
            var originals = StreamingCases.all();
            var standard = StandardLibrary.load();
            var counts = new TreeMap<String, Integer>();
            var names = new HashSet<String>();
            var omitted = new TreeMap<String, Integer>();

            for (int index = 0; index < originals.size() + GENERATED; index++) {
                var header = read(input);
                var test = index < originals.size() ? originals.get(index)
                        : new StreamingCases((String) header.get("name"), (String) header.get("source"), standard);
                assertTrue(names.add(test.name()), test.name());
                String source = test.source();
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(UTF_8)));
                assertEquals(test.name(), header.get("name"));
                assertEquals(hash, header.get("sha256"), test.name());
                for (String kind : List.of("prefix", "random", "random", "random", "random", "finish")) {
                    var schedule = read(input);
                    assertEquals(kind, schedule.get("kind"));
                    var ends = (List<?>) schedule.get("ends");
                    assertEquals(kind.equals("prefix"), ends == null);
                    var stream = new Program(test.library(), false);
                    int previous = 0;
                    int frames = ends == null ? source.length() : ends.size();
                    counts.merge(kind, frames, Integer::sum);
                    if (index % EVERY != 0) {
                        for (int frame = 0; frame < frames; frame++) assertNotNull(input.readLine());
                        continue;
                    }
                    for (int frame = 0; frame < frames; frame++) {
                        int end = ends == null ? frame + 1 : ((Number) ends.get(frame)).intValue();
                        if (kind.equals("random")) assertTrue(end > previous && end - previous <= 64);
                        stream.push(source.substring(previous, end));
                        if (kind.equals("finish")) stream.finish();
                        else previous = end;
                        var expected = read(input);
                        var actual = snapshot(stream.result(), stream.text(), stream.streaming());
                        // The two upstream EOF outcomes are pinned separately for rule 7.
                        var batch = expected.get("batch");
                        var written = expected.get("written");
                        if (written != null) {
                            assertNull(batch);
                            expected = new HashMap<>(expected);
                            expected.remove("written");
                            omitted.merge(kind, 1, Integer::sum);
                        }
                        if (batch != null) {
                            expected = new HashMap<>(expected);
                            expected.remove("batch");
                        }
                        compared++;
                        if (written == null && batch == null && expected.equals(actual)) {
                            equal++;
                            continue;
                        }
                        String location = test.name() + " " + kind + " frame " + frame + " offset " + end;
                        if (written != null) {
                            assertNotEquals(expected, actual, location);
                            assertEquals(written, actual, location);
                            var reference = test.library().stream().push(stream.text(), false);
                            assertEquals(expected, snapshot(kind.equals("finish") ? test.library().parse(stream.text())
                                    : reference, stream.text(), stream.streaming()), location);
                            continue;
                        }
                        if (batch == null) fail(location + "\nlang-core " + expected + "\nJavaFX " + actual);
                        assertEquals("finish", kind);
                        assertNotEquals(expected, actual, location);
                        assertEquals(batch, actual, location);
                        var raw = test.library().stream();
                        raw.push(stream.text(), false);
                        assertEquals(expected, snapshot(raw.finish(), stream.text(), false), location);
                    }
                    if (!kind.equals("finish")) assertEquals(source.length(), previous);
                }
            }
            assertEquals(Map.of("prefix", 203600, "random", 26966, "finish", 60924), counts);
            if (EVERY > 1) {
                assertNull(input.readLine());
                System.out.printf("Every %dth program: %d states compared with upstream lang-core, %d equal%n", EVERY, compared, equal);
                return;
            }
            assertEquals(Map.of("prefix", 1312, "random", 245, "finish", 164), omitted);
            assertNull(input.readLine());
        }
        System.out.printf("%d states compared with upstream lang-core, %d equal%n", compared, equal);
        StreamingCases.report("upstream-diff", Map.of("compared", compared, "equal", equal,
                "differences", compared - equal, "version", "1.3.0"));
        assertEquals(330 + 1721, compared - equal);
    }

    private static Map<String, Object> read(BufferedReader input) throws IOException {
        return Fixtures.dict(Values.unwrap(OpenUIValue.Companion.fromJson(Objects.requireNonNull(input.readLine()))));
    }

    private static Map<String, Object> snapshot(ParseResult result, String source, boolean streaming) {
        var canonical = new Canonical(result);
        var fields = new LinkedHashMap<String, Object>();
        fields.put("order", LangSyntax.split(source).stream().map(LangSyntax.Row::id).toList());
        fields.put("root", canonical.root);
        fields.put("state", Values.map(result.getStateDeclarations()));
        fields.put("errors", canonical.errors);
        fields.put("unresolved", result.getMeta().getUnresolved().stream().sorted().toList());
        fields.put("incomplete", result.getMeta().getIncomplete());
        fields.put("streaming", streaming);
        return fields;
    }
}
