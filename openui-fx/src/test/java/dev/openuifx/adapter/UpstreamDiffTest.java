package dev.openuifx.adapter;

import com.openui.lang.OpenUIValue;
import com.openui.lang.ParseResult;
import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class UpstreamDiffTest {
    private static final int GENERATED = 82 * 3 + 6;
    /** Compare every nth program. quickCheck sets 8; the build compares all of them. */
    private static final int EVERY = Integer.getInteger("upstreamDiff.every", 1);

    // Match the two exact cuts annotated by tools/upstream-diff/generate.mjs.
    private static final Pattern ROW = Pattern.compile(
            "@Each\\(rows, \"row\", Stack\\(\\[(?:[A-Za-z]+|TextContent\\(row.name\\), [A-Za-z]+)$");
    private static final Pattern REPLACEMENT = Pattern.compile(
            "\\n(?:t = Text\\((?:\"second\")?|title = TextContent\\((?:\"Updated [0-9]+\")?)$");

    @Test void everyPrefixAgainstLangCore() throws Exception {
        int compared = 0, equal = 0;
        var divergences = new ArrayList<Map<String, Object>>();
        var names = new HashSet<String>();

        var corpus = Path.of("../tools/upstream-diff/prefixes.jsonl.gz");
        try (var input = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(corpus)), UTF_8))) {
            var originals = StreamingCases.all();
            var standard = StandardLibrary.load();
            var counts = new TreeMap<String, Integer>();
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
                int scheduleIndex = -1;
                for (String kind : List.of("prefix", "random", "random", "random", "random", "finish")) {
                    scheduleIndex++;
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
                        String clause;
                        if (written != null) {
                            assertTrue(test.name().startsWith("generated/") && test.name().endsWith("/1")
                                    && ROW.matcher(stream.text()).find(), "Unmapped array difference: " + location);
                            clause = "§2.3";
                            assertNotEquals(expected, actual, location);
                            assertEquals(written, actual, location);
                            var reference = test.library().stream().push(stream.text(), false);
                            assertEquals(expected, snapshot(kind.equals("finish") ? test.library().parse(stream.text())
                                    : reference, stream.text(), stream.streaming()), location);
                        } else {
                            if (batch == null) fail("Unmapped difference: " + location + "\nlang-core " + expected + "\nJavaFX " + actual);
                            assertEquals("finish", kind);
                            assertTrue((test.name().equals("evaluation/004-duplicate-later-wins") || test.name().startsWith("generated/"))
                                    && REPLACEMENT.matcher(stream.text()).find(), "Unmapped EOF difference: " + location);
                            clause = "§4 rule 7";
                            assertNotEquals(expected, actual, location);
                            assertEquals(batch, actual, location);
                            var raw = test.library().stream();
                            raw.push(stream.text(), false);
                            assertEquals(expected, snapshot(raw.finish(), stream.text(), false), location);
                        }
                        divergences.add(Map.of("program", test.name(), "schedule", kind, "scheduleIndex", scheduleIndex,
                                "frame", frame, "prefixLength", end, "clause", clause,
                                "expectedSha256", digest(expected), "actualSha256", digest(actual),
                                "test", "dev.openuifx.adapter.UpstreamDiffTest.everyPrefixAgainstLangCore"));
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
        assertEquals(330 + 1721, compared - equal);
        assertEquals(compared - equal, divergences.size());
        StreamingCases.report("upstream-diff", Map.of("compared", compared, "equal", equal,
                "differences", compared - equal, "version", "1.3.0", "programs", names.size(),
                "divergences", divergences));
    }

    private static String digest(Object frame) throws java.security.NoSuchAlgorithmException {
        var bytes = Values.of(sorted(frame)).toJson().getBytes(UTF_8);
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    // Object order has no meaning in a snapshot. Keep array order, including null slots.
    private static Object sorted(Object value) {
        if (value instanceof Map<?, ?> map) {
            var result = new TreeMap<String, Object>();
            map.forEach((key, child) -> result.put((String) key, sorted(child)));
            return result;
        }
        if (value instanceof List<?> list) return list.stream().map(UpstreamDiffTest::sorted).toList();
        return value;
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
