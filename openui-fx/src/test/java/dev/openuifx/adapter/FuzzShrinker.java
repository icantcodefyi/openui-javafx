package dev.openuifx.adapter;

import java.util.*;
import java.util.function.Function;

/**
 * Shrinks a failing trace to a minimal program, chunk list and event list that still breaks the
 * same invariant, and prints it as a JUnit test.
 */
final class FuzzShrinker {
    private FuzzShrinker() {}

    record Result(List<FuzzStep> steps, FuzzRunner.Violation violation, int runs) {}

    static Result shrink(FuzzLib lib, List<FuzzStep> steps, FuzzRunner.Violation original, int budget) throws Exception {
        var state = new Object() {
            List<FuzzStep> best = List.copyOf(steps.subList(0, Math.min(steps.size(), original.step() + 1)));
            FuzzRunner.Violation violation = original;
            int runs;
        };
        Function<List<FuzzStep>, Boolean> fails = candidate -> {
            if (state.runs >= budget || candidate.isEmpty()) return false;
            state.runs++;
            try {
                var outcome = FuzzRunner.run(lib, candidate);
                var v = outcome.violation();
                if (v == null || !v.kind().equals(original.kind())) return false;
                state.best = List.copyOf(candidate.subList(0, Math.min(candidate.size(), v.step() + 1)));
                state.violation = v;
                return true;
            } catch (Exception e) {
                return false;
            }
        };
        if (!fails.apply(state.best)) {
            // Rare: the prefix passes because a later step triggered it. Keep the whole trace.
            state.best = List.copyOf(steps);
        }
        boolean progress = true;
        while (progress && state.runs < budget) {
            progress = false;
            // 1. Coarse: drop every event of one kind, every intermediate flush, or every chunk boundary.
            for (var kind : List.copyOf(kinds(state.best))) {
                var candidate = new ArrayList<>(state.best);
                candidate.removeIf(s -> s.getClass() == kind);
                if (kind != FuzzStep.Flush.class && kind != FuzzStep.Push.class && fails.apply(candidate)) progress = true;
            }
            var flushless = new ArrayList<FuzzStep>();
            for (int i = 0; i < state.best.size(); i++) {
                var s = state.best.get(i);
                boolean keep = !(s instanceof FuzzStep.Flush) || i == state.best.size() - 1
                        || i > 0 && !(state.best.get(i - 1) instanceof FuzzStep.Push);
                if (keep) flushless.add(s);
            }
            if (flushless.size() < state.best.size() && fails.apply(flushless)) progress = true;
            var merged = mergeAll(state.best);
            if (merged.size() < state.best.size() && fails.apply(merged)) progress = true;
            // 2. Remove statements from the pushed program.
            for (boolean removed = true; removed && state.runs < budget; ) {
                removed = false;
                var spans = FuzzSource.statements(pushed(state.best));
                for (int i = spans.size() - 1; i >= 0 && !removed; i--) {
                    var span = spans.get(i);
                    if (fails.apply(cut(state.best, span.start(), span.end()))) removed = progress = true;
                }
            }
            // 3. Remove runs of steps, halving the run length.
            for (int size = Math.max(1, state.best.size() / 2); size >= 1; size /= 2) {
                for (int start = state.best.size() - size; start >= 0; start -= size) {
                    if (start + size > state.best.size()) continue;
                    var candidate = new ArrayList<>(state.best);
                    candidate.subList(start, start + size).clear();
                    if (fails.apply(candidate)) progress = true;
                }
            }
            // 4. Merge adjacent pushes.
            for (int i = state.best.size() - 2; i >= 0; i--) {
                if (i + 1 >= state.best.size()) continue;
                if (state.best.get(i) instanceof FuzzStep.Push a && state.best.get(i + 1) instanceof FuzzStep.Push b) {
                    var candidate = new ArrayList<>(state.best);
                    candidate.set(i, new FuzzStep.Push(a.text() + b.text()));
                    candidate.remove(i + 1);
                    if (fails.apply(candidate)) progress = true;
                }
            }
            // 5. Shorten string literals and typed text.
            String text = pushed(state.best);
            var m = java.util.regex.Pattern.compile("\"(?:[^\"\\\\\\n]|\\\\.)+\"").matcher(text);
            var literals = new ArrayList<int[]>();
            while (m.find()) if (m.end() - m.start() > 5) literals.add(new int[]{m.start(), m.end()});
            Collections.reverse(literals);
            int shortened = 0;
            for (var literal : literals) {
                var candidate = replace(state.best, literal[0] + 1, literal[1] - 1, "s" + literals.indexOf(literal));
                if (candidate != null && fails.apply(candidate)) {
                    progress = true;
                    if (++shortened >= 8) break;
                }
            }
            for (int i = 0; i < state.best.size(); i++) {
                if (state.best.get(i) instanceof FuzzStep.Type t && t.text().length() > 1) {
                    var candidate = new ArrayList<>(state.best);
                    candidate.set(i, new FuzzStep.Type(t.target(), t.mode(), 0, "a"));
                    if (fails.apply(candidate)) progress = true;
                }
            }
        }
        // Make host updates concrete, so the repro reads without the generator.
        var outcome = FuzzRunner.run(lib, state.best);
        if (outcome.violation() != null && outcome.violation().kind().equals(original.kind())) {
            var concrete = outcome.concrete().subList(0, Math.min(outcome.concrete().size(), state.best.size()));
            var check = FuzzRunner.run(lib, concrete);
            if (check.violation() != null && check.violation().kind().equals(original.kind())) {
                state.best = List.copyOf(concrete);
                state.violation = check.violation();
            }
        }
        return new Result(state.best, state.violation, state.runs);
    }

    private static Set<Class<?>> kinds(List<FuzzStep> steps) {
        var kinds = new LinkedHashSet<Class<?>>();
        for (var s : steps) kinds.add(s.getClass());
        return kinds;
    }

    /** One push per run of consecutive pushes and flushes, keeping a flush after it if there was one. */
    private static List<FuzzStep> mergeAll(List<FuzzStep> steps) {
        var result = new ArrayList<FuzzStep>();
        var text = new StringBuilder();
        boolean flushed = false;
        for (var s : steps) {
            if (s instanceof FuzzStep.Push p) text.append(p.text());
            else if (s instanceof FuzzStep.Flush && text.length() > 0) flushed = true;
            else {
                if (text.length() > 0) {
                    result.add(new FuzzStep.Push(text.toString()));
                    if (flushed) result.add(new FuzzStep.Flush());
                    text.setLength(0);
                    flushed = false;
                }
                result.add(s);
            }
        }
        if (text.length() > 0) result.add(new FuzzStep.Push(text.toString()));
        if (flushed || text.length() > 0) result.add(new FuzzStep.Flush());
        return result;
    }

    static String pushed(List<FuzzStep> steps) {
        var text = new StringBuilder();
        for (var s : steps) if (s instanceof FuzzStep.Push p) text.append(p.text());
        return text.toString();
    }

    /** The trace with pushed characters [from, to) removed, keeping the remaining chunk boundaries. */
    static List<FuzzStep> cut(List<FuzzStep> steps, int from, int to) {
        var result = new ArrayList<FuzzStep>();
        int offset = 0;
        for (var s : steps) {
            if (!(s instanceof FuzzStep.Push p)) {
                result.add(s);
                continue;
            }
            int start = offset, end = offset + p.text().length();
            offset = end;
            var kept = new StringBuilder();
            if (from > start) kept.append(p.text(), 0, Math.min(p.text().length(), from - start));
            if (to < end) kept.append(p.text(), Math.max(0, to - start), p.text().length());
            if (kept.length() > 0) result.add(new FuzzStep.Push(kept.toString()));
        }
        return result;
    }

    /** Replace pushed characters [from, to) when they lie within one push. */
    static List<FuzzStep> replace(List<FuzzStep> steps, int from, int to, String with) {
        var result = new ArrayList<FuzzStep>();
        int offset = 0;
        boolean done = false;
        for (var s : steps) {
            if (s instanceof FuzzStep.Push p) {
                int start = offset, end = offset + p.text().length();
                offset = end;
                if (!done && from >= start && to <= end) {
                    result.add(new FuzzStep.Push(p.text().substring(0, from - start) + with + p.text().substring(to - start)));
                    done = true;
                    continue;
                }
            }
            result.add(s);
        }
        return done ? result : null;
    }

    static String repro(String name, FuzzLib lib, List<FuzzStep> steps, FuzzRunner.Violation violation) {
        var out = new StringBuilder();
        // Java reads \\u escapes even in comments: double each backslash.
        if (violation != null) out.append("    /** ").append(violation.invariant()).append(": ")
                .append(violation.message().lines().findFirst().orElse("").replace("\\", "\\\\").replace("*/", "* /")).append(" */\n");
        out.append("    @Test void ").append(name).append("() throws Exception {\n");
        out.append("        FuzzRunner.replay(FuzzLib.").append(lib).append(",");
        for (int i = 0; i < steps.size(); i++) {
            out.append("\n                ").append(steps.get(i).java()).append(i + 1 < steps.size() ? "," : ");");
        }
        if (steps.isEmpty()) out.append(");");
        return out.append("\n    }\n").toString();
    }
}
