package dev.openuifx.monid;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The provider's runs in progress, on disk, so the protection against paying twice outlives the
 * process. One JSON object per line, appended and flushed before the step it records:
 *
 * <ul>
 *   <li>{@code send}: a run is about to be sent, with what was reserved for it. Until another
 *       line follows, Monid may or may not hold the run.</li>
 *   <li>{@code run}: Monid holds the run under this id.</li>
 *   <li>{@code done}: the run's cost is counted.</li>
 *   <li>{@code drop}: nothing runs at Monid for this request.</li>
 * </ul>
 *
 * A line names a request by a digest of its provider, endpoint and input, never by the input
 * itself, so prompts and search terms stay off the disk. It never holds the API key. Lines older
 * than {@link #KEEP} are left out when the journal is read, and the file is then rewritten with only
 * what is still open.
 */
final class MonidJournal {
    /** The file name inside the journal's directory. */
    static final String FILE = "monid-runs.jsonl";
    /** How long a line is kept. A run Monid has not resolved in a day is not looked for any more. */
    static final Duration KEEP = Duration.ofHours(24);

    /**
     * One request that may be running at Monid.
     *
     * @param key      the provider's request key: provider, endpoint and a digest of the input
     * @param match    a digest of the input as Monid stores it, to recognise the run in {@code GET /v1/runs/:id}
     * @param capUsd   what was reserved and sent as {@code maxCost}
     * @param sent     when the request was sent
     * @param runId    Monid's run id, or {@code null} when it is not known whether the run started
     */
    record Entry(String key, String provider, String endpoint, String match, double capUsd, Instant sent, String runId) {
        Entry withRun(String id) {
            return new Entry(key, provider, endpoint, match, capUsd, sent, id);
        }
    }

    /** What the journal held when it was read: open requests by key, and the run ids already counted. */
    record State(Map<String, Entry> open, Map<String, Instant> counted) {}

    private final Path file;
    private final Clock clock;

    MonidJournal(Path dir, Clock clock) {
        this.file = Objects.requireNonNull(dir, "dir").resolve(FILE);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    Path file() {
        return file;
    }

    /** Reads the journal, leaves out what is resolved or too old, and rewrites the file with the rest. */
    synchronized State load() {
        Map<String, Entry> open = new LinkedHashMap<>();
        Map<String, Instant> counted = new LinkedHashMap<>();
        Instant cutoff = clock.instant().minus(KEEP);
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) continue;
                    Map<String, Object> record;
                    try {
                        record = MonidJson.parseObject(line);
                    } catch (Exception torn) {
                        // A line cut short by a crash says nothing for certain; the lines around it still count.
                        continue;
                    }
                    apply(record, open, counted);
                }
            }
            open.values().removeIf(e -> e.sent().isBefore(cutoff));
            counted.values().removeIf(at -> at.isBefore(cutoff));
            rewrite(open, counted);
        } catch (IOException e) {
            throw new MonidException(0, "JOURNAL_ERROR", "Could not read the Monid run journal at " + file + ": " + e.getMessage(), e);
        }
        return new State(open, counted);
    }

    private static void apply(Map<String, Object> r, Map<String, Entry> open, Map<String, Instant> counted) {
        String key = MonidGeneric.text(r.get("key"));
        Instant at = instant(r.get("at"));
        switch (MonidGeneric.text(r.get("op"))) {
            case "send", "run" -> {
                if (key.isEmpty() || at == null) return;
                String runId = MonidGeneric.text(r.get("runId"));
                open.put(key, new Entry(key, MonidGeneric.text(r.get("provider")), MonidGeneric.text(r.get("endpoint")),
                        MonidGeneric.text(r.get("match")), r.get("cap") instanceof Number n ? n.doubleValue() : 0,
                        at, runId.isEmpty() ? null : runId));
            }
            case "done" -> {
                open.remove(key);
                String runId = MonidGeneric.text(r.get("runId"));
                if (!runId.isEmpty()) counted.put(runId, at != null ? at : Instant.EPOCH);
            }
            case "drop" -> open.remove(key);
            default -> { }
        }
    }

    /** A run is about to be sent. Written before the request leaves, so a crash mid-send is found. */
    synchronized void sending(Entry e) {
        append(entry("send", e));
    }

    /** Monid holds the run under {@code e.runId()}. */
    synchronized void running(Entry e) {
        append(entry("run", e));
    }

    /** The run's cost is counted. */
    synchronized void settled(String key, String runId, double usd) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("op", "done");
        r.put("key", key);
        r.put("runId", runId);
        r.put("usd", usd);
        r.put("at", clock.instant().toString());
        append(r);
    }

    /** Nothing runs at Monid for this request. */
    synchronized void cleared(String key) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("op", "drop");
        r.put("key", key);
        r.put("at", clock.instant().toString());
        append(r);
    }

    private static Map<String, Object> entry(String op, Entry e) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("op", op);
        r.put("key", e.key());
        r.put("provider", e.provider());
        r.put("endpoint", e.endpoint());
        r.put("match", e.match());
        r.put("cap", e.capUsd());
        r.put("at", e.sent().toString());
        if (e.runId() != null) r.put("runId", e.runId());
        return r;
    }

    private void append(Map<String, Object> record) {
        byte[] line = (MonidJson.encode(record) + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            Files.createDirectories(file.getParent());
            try (FileChannel out = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                ByteBuffer buffer = ByteBuffer.wrap(line);
                while (buffer.hasRemaining()) out.write(buffer);
                out.force(false);
            }
        } catch (IOException e) {
            throw new MonidException(0, "JOURNAL_ERROR", "Could not write the Monid run journal at " + file + ": " + e.getMessage(), e);
        }
    }

    private void rewrite(Map<String, Entry> open, Map<String, Instant> counted) throws IOException {
        if (open.isEmpty() && counted.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        List<String> lines = new ArrayList<>();
        counted.forEach((runId, at) -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("op", "done");
            r.put("key", "");
            r.put("runId", runId);
            r.put("at", at.toString());
            lines.add(MonidJson.encode(r));
        });
        open.values().forEach(e -> lines.add(MonidJson.encode(entry(e.runId() == null ? "send" : "run", e))));
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(FILE + ".tmp");
        Files.write(temp, lines, StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException notAtomic) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Instant instant(Object value) {
        try {
            return value == null ? null : Instant.parse(MonidGeneric.text(value));
        } catch (java.time.format.DateTimeParseException unreadable) {
            return null;
        }
    }

    /** A short SHA-256 digest of {@code text}, in hex. */
    static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
