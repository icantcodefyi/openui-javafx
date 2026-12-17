package dev.openuifx.adapter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Seeded fuzz cases: a program, a chunking of it, and interleaved user and host events. */
final class FuzzTrace {
    private FuzzTrace() {}

    record Case(long seed, String origin, FuzzLib lib, List<FuzzStep> steps) {}

    private record Seed(String name, FuzzLib lib, String source) {}

    private static List<Seed> corpus;

    /** Demos, conformance programs and the upstream-diff generated programs. */
    static synchronized List<Seed> corpus() {
        if (corpus != null) return corpus;
        var seeds = new ArrayList<Seed>();
        try {
            for (var test : StreamingCases.all()) {
                seeds.add(new Seed(test.name(), test.library() == Fixtures.LIBRARY ? FuzzLib.FIXTURES : FuzzLib.STANDARD,
                        test.source()));
            }
            var gz = Path.of("../tools/upstream-diff/prefixes.jsonl.gz");
            if (Files.exists(gz)) {
                try (var input = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(gz)), UTF_8))) {
                    String line;
                    while ((line = input.readLine()) != null) {
                        if (!line.startsWith("{\"name\"") || !line.contains("\"source\"")) continue;
                        var header = Fixtures.dict(Values.unwrap(com.openui.lang.OpenUIValue.Companion.fromJson(line)));
                        seeds.add(new Seed("upstream-diff/" + header.get("name"), FuzzLib.STANDARD, (String) header.get("source")));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        corpus = List.copyOf(seeds);
        return corpus;
    }

    static Case generate(long seed) {
        var random = new Random(seed);
        FuzzLib lib;
        String origin, program;
        List<String> redefinitions;
        if (random.nextInt(10) < 3) {
            var corpus = corpus();
            var s = corpus.get(random.nextInt(corpus.size()));
            lib = s.lib;
            origin = s.name;
            program = s.source;
            redefinitions = redefine(random, program);
        } else {
            boolean chat = random.nextInt(4) == 0;
            lib = chat ? FuzzLib.CHAT : FuzzLib.STANDARD;
            origin = chat ? "generated/chat" : "generated/standard";
            var generated = FuzzProgram.generate(random, chat);
            program = generated.text();
            redefinitions = generated.redefinitions();
        }
        var pushed = new StringBuilder(program);
        var patches = new ArrayList<String>();
        for (String r : redefinitions) {
            if (random.nextBoolean()) pushed.append(pushed.length() == 0 || pushed.charAt(pushed.length() - 1) == '\n' ? "" : "\n").append(r);
            else patches.add(r);
        }
        return new Case(seed, origin, lib, steps(random, pushed.toString(), patches));
    }

    /** Copies of random statements with one string literal or number changed. */
    static List<String> redefine(Random random, String program) {
        var spans = FuzzSource.statements(program);
        var result = new ArrayList<String>();
        if (spans.isEmpty() || random.nextInt(3) != 0) return result;
        int n = 1 + random.nextInt(2);
        for (int i = 0; i < n; i++) {
            var span = spans.get(random.nextInt(spans.size()));
            String source = program.substring(span.start(), span.end()).stripTrailing();
            var m = java.util.regex.Pattern.compile("\"(?:[^\"\\\\\\n]|\\\\.)*\"").matcher(source);
            var literals = new ArrayList<int[]>();
            while (m.find()) if (m.start() > source.indexOf('=')) literals.add(new int[]{m.start(), m.end()});
            if (literals.isEmpty()) continue;
            var pick = literals.get(random.nextInt(literals.size()));
            String replacement = random.nextInt(4) == 0 ? "\"password\""
                    : "\"" + FuzzProgram.TEXT[random.nextInt(FuzzProgram.TEXT.length)].replace("\\", "\\\\")
                    .replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t") + "\"";
            result.add(source.substring(0, pick[0]) + replacement + source.substring(pick[1]));
        }
        return result;
    }

    static List<FuzzStep> steps(Random random, String text, List<String> patches) {
        var cuts = cuts(random, text);
        var steps = new ArrayList<FuzzStep>();
        double flushRate = 0.4 + random.nextDouble() * 0.6;
        double eventRate = random.nextDouble() * 0.6;
        // Some traces finish early, leaving a truncated program.
        int finishAt = random.nextInt(4) == 0 ? random.nextInt(cuts.size()) : cuts.size() - 1;
        var pending = new ArrayList<>(patches);
        for (int i = 1; i <= finishAt; i++) {
            steps.add(new FuzzStep.Push(text.substring(cuts.get(i - 1), cuts.get(i))));
            if (random.nextDouble() < flushRate) steps.add(new FuzzStep.Flush());
            while (random.nextDouble() < eventRate) {
                if (!pending.isEmpty() && random.nextInt(8) == 0) steps.add(new FuzzStep.Patch(pending.remove(0)));
                else steps.add(event(random));
                if (random.nextDouble() < 0.7) steps.add(new FuzzStep.Flush());
            }
        }
        for (String patch : pending) if (random.nextBoolean()) steps.add(new FuzzStep.Patch(patch));
        steps.add(new FuzzStep.Flush());
        steps.add(new FuzzStep.Finish());
        steps.add(new FuzzStep.Flush());
        int after = random.nextInt(10);
        for (int i = 0; i < after; i++) {
            steps.add(event(random));
            if (random.nextDouble() < 0.8) steps.add(new FuzzStep.Flush());
        }
        steps.add(new FuzzStep.Flush());
        return steps;
    }

    private static final String[] TYPED = {"a", "Maya", "x y", "\u00e9", "\uD83D\uDE80", "", "secret!", "12.5", "-3",
            "https://", "Line\nbreak", "\"quoted\"", "a much longer piece of text typed by the user"};

    static FuzzStep event(Random r) {
        int target = r.nextInt(8);
        int kind = r.nextInt(100);
        if (kind < 30) return new FuzzStep.Type(target, r.nextInt(4), r.nextInt(20), TYPED[r.nextInt(TYPED.length)]);
        if (kind < 35) return new FuzzStep.Select(target, r.nextInt(12), r.nextInt(12));
        if (kind < 40) return new FuzzStep.Focus(target);
        if (kind < 50) return new FuzzStep.Click(target, r.nextBoolean());
        if (kind < 58) return new FuzzStep.Tab(target, r.nextBoolean());
        if (kind < 64) return new FuzzStep.Expand(target, r.nextBoolean());
        if (kind < 72) return new FuzzStep.Toggle(target);
        if (kind < 78) return new FuzzStep.Choose(target, r.nextInt(4));
        if (kind < 82) return new FuzzStep.Slide(target, Math.round(r.nextDouble() * 100) / 100.0);
        if (kind < 85) return new FuzzStep.Pick(target, r.nextInt(365));
        if (kind < 97) {
            long mask = switch (r.nextInt(6)) {
                case 0 -> 0;
                case 1 -> -1;
                default -> r.nextLong() & ((1L << 63) - 1);
            };
            return new FuzzStep.SetState(mask, r.nextLong(), null);
        }
        return new FuzzStep.Theme(r.nextBoolean());
    }

    /** Chunk boundaries, biased toward splits inside strings, escapes, numbers and surrogate pairs. */
    static List<Integer> cuts(Random random, String text) {
        var set = new TreeSet<Integer>();
        set.add(0);
        set.add(text.length());
        int max = new int[]{1, 2, 3, 5, 8, 16, 32, 64, 256}[random.nextInt(9)];
        for (int at = 0; at < text.length(); at += 1 + random.nextInt(max)) set.add(at);
        if (random.nextBoolean()) {
            double rate = random.nextDouble() * 0.5;
            boolean string = false;
            for (int i = 1; i < text.length(); i++) {
                char previous = text.charAt(i - 1), c = text.charAt(i);
                boolean interesting = previous == '\\' || c == '\\' || previous == '"' || c == '"'
                        || Character.isHighSurrogate(previous)
                        || Character.isDigit(previous) && (Character.isDigit(c) || c == '.')
                        || previous == '@' || previous == '$' || string && previous == 'u';
                if (previous == '"') string = !string;
                if (interesting && random.nextDouble() < rate) set.add(i);
            }
        }
        return new ArrayList<>(set);
    }
}
