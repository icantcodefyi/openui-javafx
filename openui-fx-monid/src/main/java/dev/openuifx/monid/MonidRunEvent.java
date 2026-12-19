package dev.openuifx.monid;

/**
 * One step of a paid run, for an app that shows each call as it happens. A run is
 * {@link Kind#PRICED} once its price is checked and its cost reserved, just before it is sent,
 * then ends {@link Kind#FINISHED} with a receipt or {@link Kind#FAILED}. A run the price check
 * refuses is {@link Kind#REFUSED} and is never sent. A result from the cache is
 * {@link Kind#FINISHED} at once, with no {@code PRICED} step.
 *
 * @param id       the same for every step of one run in this provider
 * @param provider the Monid provider, such as {@code crawl4ai}
 * @param endpoint the endpoint, such as {@code /google/news}
 * @param kind     the step
 * @param quoteUsd the most the run may cost by the price check, or {@code null} when there was none
 * @param exact    whether {@code quoteUsd} is the exact price rather than an upper bound
 * @param capUsd   what was reserved against the session budget and sent as {@code maxCost}
 * @param receipt  what Monid billed, for {@code FINISHED}; otherwise {@code null}
 * @param message  why the run was refused or failed; otherwise empty
 */
public record MonidRunEvent(
        long id,
        String provider,
        String endpoint,
        Kind kind,
        Double quoteUsd,
        boolean exact,
        double capUsd,
        MonidReceipt receipt,
        String message
) {
    /** The steps of a run. */
    public enum Kind { PRICED, REFUSED, FINISHED, FAILED }

    /** The price check as text, such as {@code $0.00015} or {@code up to $0.002}, or an empty string. */
    public String quoteText() {
        if (quoteUsd == null) return "";
        return (exact ? "" : "up to ") + MonidPricing.money(quoteUsd);
    }
}
