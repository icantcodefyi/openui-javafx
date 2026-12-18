package dev.openuifx.monid;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What one {@code monid_run} call cost. A cached result has a cost of zero and no run id.
 *
 * @param provider   the Monid provider, such as {@code crawl4ai}
 * @param endpoint   the endpoint, such as {@code /google/maps-reviews}
 * @param status     {@code COMPLETED} or {@code FAILED}
 * @param costUsd    what Monid billed, in USD, read from the run's own billing record
 * @param estimateUsd the price check's figure before the run, or {@code null} when there was none
 * @param durationMs time from request to result, polling included
 * @param runId      Monid's run id, or an empty string for a cached result
 * @param cached     whether the result came from the in-memory cache
 * @param at         when the result arrived
 */
public record MonidReceipt(
        String provider,
        String endpoint,
        String status,
        double costUsd,
        Double estimateUsd,
        long durationMs,
        String runId,
        boolean cached,
        Instant at
) {
    /** The cost as text, such as {@code $0.00014}. */
    public String costText() {
        return MonidPricing.money(costUsd);
    }

    /** The price check's figure as text, or an empty string when there was none. */
    public String estimateText() {
        return estimateUsd == null ? "" : MonidPricing.money(estimateUsd);
    }

    /** USD with up to six decimals and no trailing zeros, such as {@code $0.00014}. */
    public static String formatUsd(double usd) {
        return MonidPricing.money(usd);
    }

    /** The receipt as JSON-compatible data, the shape bound as {@code result.receipt} in OpenUI Lang. */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("provider", provider);
        map.put("endpoint", endpoint);
        map.put("status", status);
        map.put("costUsd", costUsd);
        map.put("cost", costText());
        if (estimateUsd != null) map.put("estimateUsd", estimateUsd);
        map.put("estimate", estimateText());
        map.put("ms", durationMs);
        map.put("runId", runId);
        map.put("cached", cached);
        map.put("at", at.toString());
        return Collections.unmodifiableMap(map);
    }

    /** One line such as {@code crawl4ai /google/maps-reviews  $0.00014  3.3 s  run 01MA5ATD}. */
    @Override
    public String toString() {
        String seconds = durationMs < 1000 ? durationMs + " ms" : String.format(java.util.Locale.ROOT, "%.1f s", durationMs / 1000.0);
        String run = cached ? "cached" : runId.isEmpty() ? status.toLowerCase(java.util.Locale.ROOT)
                : "run " + (runId.length() > 8 ? runId.substring(0, 8) : runId);
        return provider + " " + endpoint + "  " + costText() + "  " + seconds + "  " + run;
    }
}
