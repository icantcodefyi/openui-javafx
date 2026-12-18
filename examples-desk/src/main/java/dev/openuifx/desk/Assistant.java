package dev.openuifx.desk;

import dev.openuifx.examples.OpenAICompatibleSseClient;
import dev.openuifx.examples.OpenAICompatibleSseClient.Message;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Something that answers a request with OpenUI Lang, a few characters at a time.
 * {@code OpenUIView.push} and {@code finish} accept calls from any thread, so the callbacks
 * can be passed straight through. A new request replaces the one before it.
 */
public interface Assistant {
    void ask(String request, Consumer<String> onChunk, Runnable onDone, Consumer<String> onError);

    /**
     * A model behind an OpenAI-compatible endpoint, configured by {@code OPENAI_BASE_URL},
     * {@code OPENAI_API_KEY} and {@code OPENAI_MODEL}. Call it on the JavaFX thread.
     */
    static Assistant live(Ledger ledger) {
        var client = new OpenAICompatibleSseClient();
        var running = new AtomicReference<CompletableFuture<Void>>();
        return (request, onChunk, onDone, onError) -> {
            var previous = running.get();
            if (previous != null) previous.cancel(true);
            var messages = List.of(
                    new Message("system", DeskLibrary.prompt()),
                    new Message("user", request + "\n\nLedger: " + ledger.summary()));
            // The client calls back on the JavaFX thread. Deltas from a replaced request may
            // still be queued there, so each callback checks that its request is the latest.
            var mine = new AtomicReference<CompletableFuture<Void>>();
            mine.set(client.streamCompletion(
                    OpenAICompatibleSseClient.defaultBaseUrl(),
                    OpenAICompatibleSseClient.defaultApiKey(),
                    OpenAICompatibleSseClient.defaultModel(),
                    messages,
                    chunk -> { if (running.get() == mine.get()) onChunk.accept(chunk); },
                    () -> { if (running.get() == mine.get()) onDone.run(); },
                    error -> { if (running.get() == mine.get()) onError.accept(error); }));
            running.set(mine.get());
        };
    }
}
