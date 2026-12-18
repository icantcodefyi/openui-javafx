package dev.openuifx.desk;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Answers from recorded replies, streamed in small uneven chunks at about the pace of a
 * hosted model. It needs no network and no API key.
 */
public final class ScriptedAssistant implements Assistant {
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(task -> {
        var thread = new Thread(task, "scripted-assistant");
        thread.setDaemon(true);
        return thread;
    });
    private int generation;

    /** The recorded reply for a request. */
    public static String reply(String request) {
        String text = request.toLowerCase(Locale.ROOT);
        String file = text.contains("spend") || text.contains("categor") ? "spend.openui"
                : text.contains("review") || text.contains("pending") || text.contains("approve") ? "review.openui"
                : "offline.openui";
        try (InputStream in = ScriptedAssistant.class.getResourceAsStream("replies/" + file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Splits a reply into chunks of 2 to 12 characters, the same way every time. */
    public static List<String> chunks(String reply) {
        var random = new Random(reply.length());
        var chunks = new ArrayList<String>();
        for (int i = 0; i < reply.length(); ) {
            int end = Math.min(reply.length(), i + 2 + random.nextInt(11));
            chunks.add(reply.substring(i, end));
            i = end;
        }
        return chunks;
    }

    @Override
    public synchronized void ask(String request, Consumer<String> onChunk, Runnable onDone, Consumer<String> onError) {
        int mine = ++generation;  // a newer request silences this one
        long at = 250;            // time to first token
        var random = new Random(mine);
        for (String chunk : chunks(reply(request))) {
            at += 12 + random.nextInt(30);
            clock.schedule(() -> { if (current(mine)) onChunk.accept(chunk); }, at, TimeUnit.MILLISECONDS);
        }
        clock.schedule(() -> { if (current(mine)) onDone.run(); }, at + 20, TimeUnit.MILLISECONDS);
    }

    private synchronized boolean current(int request) { return request == generation; }
}
