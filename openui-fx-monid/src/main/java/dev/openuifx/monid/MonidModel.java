package dev.openuifx.monid;

import dev.openuifx.StandardLibrary;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A text model reached through Monid, so one Monid key both writes an OpenUI Lang program and runs
 * the endpoints that program binds with {@code Query("monid_run", ...)}.
 *
 * <p>The model is Gemini through {@code litescrape /google/gemini}: $0.00015 a call, read-only,
 * one prompt of at most {@link #MAX_PROMPT} characters. Each call goes through
 * {@link MonidToolProvider#run}, so it is priced before it is sent, counts against the session
 * budget and leaves a {@link MonidReceipt}.
 *
 * <p>The endpoint returns the whole reply at once, after 10 to 40 seconds; it does not stream.
 * Push the reply into an {@code OpenUIView} as usual and it renders in one pass, or push it in
 * pieces to show it arriving, as the answer desk does. {@link MonidToolProvider#addRunListener}
 * reports the call while it waits.
 *
 * <pre>{@code
 * var model = new MonidModel(monid);
 * model.ask(MonidModel.systemPrompt(), null, "Coffee places in Sydney with a chart of review counts")
 *      .thenAccept(reply -> Platform.runLater(() -> { view.push(reply.text()); view.finish(); }));
 * }</pre>
 */
public final class MonidModel {
    /** The Monid provider of the model endpoint. */
    public static final String PROVIDER = "litescrape";
    /** The model endpoint: a completed text reply from Gemini. */
    public static final String ENDPOINT = "/google/gemini";
    /** The longest prompt the endpoint takes, in characters. */
    public static final int MAX_PROMPT = 32_000;
    /**
     * Sections of the system prompt left out, in this order, when the whole prompt would be longer
     * than {@link #MAX_PROMPT}. The standard prompt and the Monid snippet together are about 42,000
     * characters, so the worked examples and the card blocks are always left out.
     */
    public static final List<String> OPTIONAL_SECTIONS = List.of("## Examples", "### Cards", "### Forms");
    private static final String ANSWER = "\n\nAnswer with the openui-lang program only.";

    /**
     * One reply: the model's text, what the call cost, and the prompt as it was sent.
     *
     * @param text    the reply, normally an OpenUI Lang program
     * @param receipt what the call cost
     * @param prompt  what was sent: which sections were left out and whether the previous program went with it
     */
    public record Reply(String text, MonidReceipt receipt, Prompt prompt) {}

    /**
     * The one prompt sent to the model.
     *
     * @param text         the prompt
     * @param dropped      the {@link #OPTIONAL_SECTIONS} left out to fit {@link #MAX_PROMPT}
     * @param withPrevious whether the previous program is in it
     */
    public record Prompt(String text, List<String> dropped, boolean withPrevious) {}

    private final MonidToolProvider monid;

    public MonidModel(MonidToolProvider monid) {
        this.monid = Objects.requireNonNull(monid, "monid");
    }

    /** The system prompt Live mode uses: the standard library's prompt and the Monid snippet with its short list. */
    public static String systemPrompt() {
        return StandardLibrary.prompt() + MonidToolProvider.systemPromptSnippet();
    }

    /**
     * The system prompt with {@code endpoints} in place of the short list, such as the endpoints
     * {@link MonidToolFinder} found for this request ({@link MonidToolFinder.Found#promptSection()}).
     */
    public static String systemPrompt(String endpoints) {
        return StandardLibrary.prompt() + MonidToolProvider.systemPromptSnippet(endpoints);
    }

    /**
     * Builds the prompt: the system prompt, the previous program when there is one and it fits, and
     * the request. Leaves out {@link #OPTIONAL_SECTIONS} one at a time until it fits, then the
     * previous program.
     *
     * @throws MonidException {@code INVALID_ARGS} when even the shortest prompt is too long
     */
    public static Prompt prompt(String system, String previous, String request) {
        Objects.requireNonNull(system, "system");
        String ask = "\n\n## Request\n" + Objects.requireNonNull(request, "request").strip() + ANSWER;
        boolean hasPrevious = previous != null && !previous.isBlank();
        String context = hasPrevious
                ? "\n\n## Current program\nThe user is changing this program. Answer with the whole updated program.\n"
                  + previous.strip()
                : "";
        int shortest = Integer.MAX_VALUE;
        for (boolean withPrevious : hasPrevious ? List.of(true, false) : List.of(false)) {
            String text = system.strip();
            List<String> dropped = new ArrayList<>();
            for (int i = 0; ; i++) {
                String candidate = text + (withPrevious ? context : "") + ask;
                shortest = Math.min(shortest, candidate.length());
                if (candidate.length() <= MAX_PROMPT) return new Prompt(candidate, List.copyOf(dropped), withPrevious);
                if (i == OPTIONAL_SECTIONS.size()) break;
                String heading = OPTIONAL_SECTIONS.get(i);
                String without = withoutSection(text, heading);
                if (!without.equals(text)) dropped.add(heading);
                text = without;
            }
        }
        throw new MonidException(0, "INVALID_ARGS", "The prompt is " + shortest + " characters, longer than the "
                + MAX_PROMPT + " that " + PROVIDER + " " + ENDPOINT + " takes. Shorten the request.");
    }

    /** {@code text} without the section under {@code heading}, up to the next heading of the same or a higher level. */
    static String withoutSection(String text, String heading) {
        Matcher start = Pattern.compile("(?m)^" + Pattern.quote(heading) + "\\s*$").matcher(text);
        if (!start.find()) return text;
        int level = heading.indexOf(' ');
        Matcher next = Pattern.compile("(?m)^#{1," + level + "} ").matcher(text);
        int end = next.find(start.end()) ? next.start() : text.length();
        return text.substring(0, start.start()) + text.substring(end);
    }

    /** The input sent to the endpoint for a prompt. */
    public static Map<String, Object> input(String prompt) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("prompt", prompt);
        return Map.of("queryParams", query);
    }

    /** The price check for one call, as {@link MonidToolProvider#quote} gives it. Nothing is sent to the model. */
    public CompletableFuture<Map<String, Object>> quote() {
        return monid.quote(PROVIDER, ENDPOINT, input("price check"));
    }

    /**
     * Asks the model once. {@code previous} is the program the user is changing, or {@code null}.
     * Completes with the reply text and its receipt, or with a {@link MonidException}, such as
     * {@code COST_LIMIT} when the price check refuses the call. Cancelling stops the run at Monid.
     */
    public CompletableFuture<Reply> ask(String system, String previous, String request) {
        Prompt prompt;
        try {
            prompt = prompt(system, previous, request);
        } catch (MonidException tooLong) {
            return CompletableFuture.failedFuture(tooLong);
        }
        return send(prompt);
    }

    /**
     * Sends {@code prompt} as it is, for a short task that is not a program, such as choosing what
     * to search for. Priced, budgeted and cancelled as {@link #ask} is.
     */
    public CompletableFuture<Reply> complete(String prompt) {
        Objects.requireNonNull(prompt, "prompt");
        if (prompt.length() > MAX_PROMPT) {
            return CompletableFuture.failedFuture(new MonidException(0, "INVALID_ARGS", "The prompt is " + prompt.length()
                    + " characters, longer than the " + MAX_PROMPT + " that " + PROVIDER + " " + ENDPOINT + " takes."));
        }
        return send(new Prompt(prompt, List.of(), false));
    }

    private CompletableFuture<Reply> send(Prompt prompt) {
        CompletableFuture<Map<String, Object>> run = monid.run(PROVIDER, ENDPOINT, input(prompt.text()));
        CompletableFuture<Reply> reply = run.thenApply(result -> {
            // The raw output: row and item cells are cut short for tables, and a program must arrive whole.
            String text = MonidGeneric.text(MonidGeneric.map(result.get("output")).get("text"));
            if (text.isBlank()) {
                throw new MonidException(0, "INVALID_RESPONSE", PROVIDER + " " + ENDPOINT + " returned no text.");
            }
            return new Reply(text, receipt(result), prompt);
        });
        reply.whenComplete((ignored, failure) -> { if (reply.isCancelled()) run.cancel(true); });
        return reply;
    }

    private static MonidReceipt receipt(Map<String, Object> result) {
        Map<String, Object> r = MonidGeneric.map(result.get("receipt"));
        return new MonidReceipt(PROVIDER, ENDPOINT, MonidGeneric.text(r.get("status")),
                r.get("costUsd") instanceof Number n ? n.doubleValue() : 0,
                r.get("estimateUsd") instanceof Number n ? n.doubleValue() : null,
                r.get("ms") instanceof Number n ? n.longValue() : 0,
                MonidGeneric.text(r.get("runId")), Boolean.TRUE.equals(r.get("cached")), java.time.Instant.now());
    }

    @Override
    public String toString() {
        return "MonidModel{" + PROVIDER + " " + ENDPOINT + "}";
    }
}
