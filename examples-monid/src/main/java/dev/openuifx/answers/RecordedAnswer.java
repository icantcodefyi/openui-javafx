package dev.openuifx.answers;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One answer recorded live: the question and every Monid request and reply it took, from the
 * model call that wrote the view to the data runs the view made. Account identifiers are removed.
 *
 * @param question   what was asked
 * @param recordedAt when, as an ISO-8601 instant
 * @param exchanges  the Monid traffic, in the order it happened
 */
record RecordedAnswer(String question, String recordedAt, List<Tape.Exchange> exchanges) {
    /** The questions recorded with the app, by file name, in the order the app offers them. */
    static final Map<String, String> QUESTIONS;
    static {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("lisbon.json", "Should I visit Lisbon next week?");
        q.put("pixel.json", "What are people saying about the new Pixel?");
        q.put("ramen.json", "Best-rated ramen near Shibuya");
        q.put("rust.json", "Is Rust worth learning in 2027?");
        QUESTIONS = java.util.Collections.unmodifiableMap(q);
    }

    /** The answers that ship with the app, in {@link #QUESTIONS} order. Missing files are skipped. */
    static List<RecordedAnswer> bundled() {
        List<RecordedAnswer> out = new ArrayList<>();
        for (String file : QUESTIONS.keySet()) {
            try (InputStream in = RecordedAnswer.class.getResourceAsStream("recorded/" + file)) {
                if (in != null) out.add(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return out;
    }

    static RecordedAnswer parse(String json) {
        Map<String, Object> map = Tape.cast(Tape.parse(json));
        return new RecordedAnswer(String.valueOf(map.get("question")), String.valueOf(map.get("recordedAt")),
                Tape.exchanges(map.get("exchanges")));
    }

    String toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("question", question);
        map.put("recordedAt", recordedAt);
        map.put("exchanges", exchanges.stream().map(Tape.Exchange::toMap).toList());
        return Tape.pretty(map);
    }

    /** The file name for a question: its first words in lower case. */
    static String fileName(String question) {
        for (var e : QUESTIONS.entrySet()) if (e.getValue().equals(question)) return e.getKey();
        String slug = question.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return (slug.length() > 40 ? slug.substring(0, 40) : slug) + ".json";
    }

    /** What Monid billed for each finished run, in USD, in the order the runs ended. */
    List<Double> billed() {
        Map<String, Double> byRun = new LinkedHashMap<>();
        for (Tape.Exchange e : exchanges) {
            if (!(e.response() instanceof Map<?, ?> reply) || reply.get("runId") == null) continue;
            if (!e.path().startsWith("/v1/run")) continue;
            Object status = reply.get("status");
            if (!"COMPLETED".equals(status) && !"FAILED".equals(status)) continue;
            double usd = reply.get("cost") instanceof Map<?, ?> cost && cost.get("value") instanceof Number n ? n.doubleValue() : 0;
            byRun.put(String.valueOf(reply.get("runId")), usd);
        }
        return List.copyOf(byRun.values());
    }

    /** The endpoints this answer ran, such as {@code crawl4ai /open-meteo/forecast}, in order, once each. */
    List<String> endpoints() {
        List<String> out = new ArrayList<>();
        for (Tape.Exchange e : exchanges) {
            if (!e.path().equals("/v1/run")) continue;
            String endpoint = e.body().get("provider") + " " + e.body().get("endpoint");
            if (!out.contains(endpoint)) out.add(endpoint);
        }
        return out;
    }
}
