package dev.openuifx.adapter;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Seeded, property-based streaming interaction fuzzer. See docs/streaming-report.md.
 *
 * <p>The default run executes a fixed set of seeds. {@code -Pfuzz.iterations=N} runs N seeds,
 * {@code -Pfuzz.minutes=M} runs until M minutes pass, and {@code -Pfuzz.seed=S} moves the first
 * seed. A failure shrinks to a minimal trace and prints a ready-to-paste JUnit repro.
 */
class StreamingFuzzTest {
    private static final int CI_ITERATIONS = 30;
    private static final int SHRINKS_PER_KIND = 3;

    @Test void streamingInteractionsKeepInvariants() throws Exception {
        long base = Long.getLong("fuzz.seed", 0x0F0E_2026L);
        int iterations = Integer.getInteger("fuzz.iterations", CI_ITERATIONS);
        double minutes = Double.parseDouble(System.getProperty("fuzz.minutes", "0"));
        String only = System.getProperty("fuzz.only");
        boolean longRun = System.getProperty("fuzz.iterations") != null || minutes > 0 || only != null;
        long deadline = minutes > 0 ? System.nanoTime() + (long) (minutes * 60e9) : Long.MAX_VALUE;
        int budget = Integer.getInteger("fuzz.shrinkBudget", 600);

        var seeds = new ArrayList<Long>();
        var failures = new LinkedHashMap<String, String>();
        var origins = new TreeMap<String, Integer>();
        var failing = new TreeMap<String, Integer>();
        var shrunkKinds = new HashMap<String, Integer>();
        long steps = 0, flushes = 0, events = 0;
        int run = 0;
        long started = System.nanoTime();
        if (only != null) iterations = only.split(",").length;
        for (; (minutes > 0 ? System.nanoTime() < deadline : run < iterations); run++) {
            long seed = only != null ? Long.decode(only.split(",")[run].strip()) : base + run;
            seeds.add(seed);
            var c = FuzzTrace.generate(seed);
            origins.merge(c.origin().replaceAll("/.*", ""), 1, Integer::sum);
            var outcome = FuzzRunner.run(c.lib(), c.steps());
            steps += c.steps().size();
            flushes += outcome.flushes();
            events += outcome.events();
            var v = outcome.violation();
            if (v == null) continue;
            String signature = v.invariant() + " " + v.message().lines().findFirst().orElse("")
                    .replaceAll("\"[^\"]*\"", "_").replaceAll("\\d+", "N");
            failing.merge(v.kind(), 1, Integer::sum);
            if (failures.containsKey(signature)) continue;
            // A long run shrinks a few failures of each kind; the rest are listed by seed.
            if (shrunkKinds.merge(v.kind(), 1, Integer::sum) > SHRINKS_PER_KIND) {
                System.out.println("Fuzz failure, seed " + seed + " (" + c.origin() + "), not shrunk: " + v.toString().lines().findFirst().orElse(""));
                continue;
            }
            var shrunk = FuzzShrinker.shrink(c.lib(), c.steps(), v, budget);
            String repro = FuzzShrinker.repro("seed" + Long.toHexString(seed), c.lib(), shrunk.steps(), shrunk.violation());
            String report = "Fuzz failure, seed " + seed + " (" + c.origin() + "), " + v + "\nShrunk in " + shrunk.runs()
                    + " runs to " + shrunk.steps().size() + " steps: " + shrunk.violation() + "\n" + repro;
            System.out.println(report);
            failures.put(signature, report);
            append(report);
            if (!longRun) break;
        }
        double seconds = (System.nanoTime() - started) / 1e9;
        var counts = new LinkedHashMap<String, Object>();
        counts.put("iterations", seeds.size());
        counts.put("steps", steps);
        counts.put("flushes", flushes);
        counts.put("events", events);
        counts.put("seconds", Math.round(seconds));
        counts.put("origins", origins);
        counts.put("failures", failures.size());
        counts.put("failing", failing);
        System.out.println("Fuzz: " + counts);
        counts.put("seeds", seeds);
        counts.put("stallMsAfterFirstFlush", FuzzRunner.STALL_MS);
        counts.put("caseTimeoutSeconds", FuzzRunner.CASE_TIMEOUT_S);
        counts.put("invariants", List.of(FuzzRunner.EXCEPTION, FuzzRunner.RENDER_ERROR, FuzzRunner.STALL,
                FuzzRunner.DRAFT, FuzzRunner.FOCUS, FuzzRunner.SELECTION, FuzzRunner.TREE,
                FuzzRunner.ACTION, FuzzRunner.LISTENER, FuzzRunner.PASSWORD));
        StreamingCases.report("fuzz", counts);
        assertTrue(failures.isEmpty(), () -> failures.size() + " distinct fuzz failures:\n\n" + String.join("\n", failures.values()));
    }

    private static void append(String report) throws Exception {
        var reports = Path.of(System.getProperty("streamReports", "build/reports"));
        Files.createDirectories(reports);
        // Messages may hold unpaired surrogates; getBytes replaces them.
        Files.write(reports.resolve("fuzz-repros.txt"), (report + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
