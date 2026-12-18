package dev.openuifx.monid;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Reads the {@code price} objects that Monid returns from {@code /v1/discover} and
 * {@code /v1/inspect}: a plain label, a number to sort by, and the most one call can cost for a
 * given input.
 */
final class MonidPricing {
    /** Input fields that bound how many results a per-result endpoint returns. */
    private static final List<String> COUNT_FIELDS = List.of(
            "limit", "maxResults", "max_results", "maxItems", "max_items", "count", "num", "results");

    private MonidPricing() {}

    /** The base amount in USD, or {@code Double.MAX_VALUE} when the price has none. */
    static double baseUsd(Object price) {
        Double amount = amount(price);
        return amount == null ? Double.MAX_VALUE : amount;
    }

    /** A short label such as {@code $0.00014 per call} or {@code $0.0002 per result + $0.00005 per call}. */
    static String label(Object price) {
        if (!(price instanceof Map<?, ?> p)) return "Price unknown";
        String type = str(p.get("type"));
        Double amount = amount(p);
        Double flat = usd(p.get("flatFee"));
        return switch (type) {
            case "PER_CALL" -> amount == null ? "Price unknown" : amount == 0 ? "Free" : money(amount) + " per call";
            case "PER_RESULT" -> amount == null ? "Price unknown"
                    : money(amount) + " per result" + (flat != null && flat > 0 ? " + " + money(flat) + " per call" : "");
            case "TIERED" -> {
                Double base = usd(p.get("default") instanceof Map<?, ?> d ? d.get("amount") : null);
                yield "From " + money(base != null ? base : amount != null ? amount : 0) + " per call";
            }
            case "PER_UNIT_MATRIX" -> {
                double[] range = variantRange(p);
                yield range == null ? "Price varies"
                        : range[0] == range[1] ? money(range[0]) + " per call"
                        : money(range[0]) + " to " + money(range[1]) + " per call";
            }
            default -> amount == null ? "Price unknown" : money(amount) + " (" + type.toLowerCase(Locale.ROOT) + ")";
        };
    }

    /**
     * The most one call can cost for an input, and whether that figure is exact. {@code usd} is
     * {@code null} when the price is open-ended: per result with no count in the input or the
     * schema, or a type this class does not know.
     */
    record Quote(Double usd, boolean exact) {
        String label() {
            if (usd == null) return "Open-ended price";
            return (exact ? "" : "Up to ") + money(usd) + (exact ? " exact" : " estimated");
        }
    }

    static Quote quote(Object price, Map<String, Object> body, Map<String, Object> schemaDefaults) {
        if (!(price instanceof Map<?, ?> p)) return new Quote(null, false);
        Map<String, Object> input = body != null ? body : Map.of();
        String type = str(p.get("type"));
        Double amount = amount(p);
        switch (type) {
            case "PER_CALL" -> {
                return new Quote(amount, amount != null);
            }
            case "PER_RESULT" -> {
                Double count = count(input, schemaDefaults);
                if (amount == null || count == null) return new Quote(null, false);
                Double flat = usd(p.get("flatFee"));
                return new Quote(amount * count + (flat != null ? flat : 0), false);
            }
            case "TIERED" -> {
                return tiered(p, input, schemaDefaults, amount);
            }
            case "PER_UNIT_MATRIX" -> {
                // The variant the input selects, or the dearest one when it selects none.
                Double worst = null;
                if (p.get("variants") instanceof List<?> variants) {
                    for (Object variant : variants) {
                        if (!(variant instanceof Map<?, ?> v)) continue;
                        Quote each = quote(v.get("price"), input, schemaDefaults);
                        if (matches(v.get("when"), input)) return each;
                        if (each.usd() == null) return new Quote(null, false);
                        worst = worst == null ? each.usd() : Math.max(worst, each.usd());
                    }
                }
                return new Quote(worst, false);
            }
            default -> {
                return new Quote(null, false);
            }
        }
    }

    /**
     * Tiers add up: the primary tier the input selects (or {@code default} when it selects none) plus
     * every other tier it selects, as Monid bills them (crawl4ai places with {@code price: true} is
     * $0.00013 + $0.00073). A selected tier metered on the output has no bound before the run.
     */
    private static Quote tiered(Map<?, ?> p, Map<String, Object> body, Map<String, Object> schemaDefaults, Double amount) {
        Map<String, Object> input = new java.util.HashMap<>(schemaDefaults != null ? schemaDefaults : Map.of());
        input.putAll(body);
        Double base = null;
        boolean exact = true;
        boolean hasPrimary = false;
        double extra = 0;
        if (p.get("tiers") instanceof List<?> tiers) {
            for (Object item : tiers) {
                if (!(item instanceof Map<?, ?> tier)) continue;
                boolean primary = "primary".equals(str(tier.get("role")));
                hasPrimary |= primary;
                Object when = tier.get("when");
                boolean applies = when == null || matches(when, input);
                if (!applies) continue;
                if (tier.get("selector") instanceof Map<?, ?> sel && "output".equals(str(sel.get("in")))) return new Quote(null, false);
                Quote each = quote(tier.get("price"), body, schemaDefaults);
                if (each.usd() == null) return new Quote(null, false);
                exact &= each.exact();
                if (primary) base = (base == null ? 0 : base) + each.usd();
                else extra += each.usd();
            }
        }
        if (base == null) {
            if (p.get("default") != null) {
                Quote fallback = quote(p.get("default"), body, schemaDefaults);
                if (fallback.usd() == null) return new Quote(null, false);
                base = fallback.usd();
                exact &= fallback.exact();
            } else if (hasPrimary || amount == null) {
                if (amount == null) return new Quote(null, false);
                base = amount;
                exact = false;
            } else {
                base = 0.0;
            }
        }
        return new Quote(base + extra, exact);
    }

    /** The least one call can cost, for hiding endpoints over the cap in discover results. */
    static double cheapestUsd(Object price) {
        if (!(price instanceof Map<?, ?> p)) return 0;
        Double amount = amount(p);
        return switch (str(p.get("type"))) {
            case "PER_RESULT" -> (amount != null ? amount : 0) + Objects.requireNonNullElse(usd(p.get("flatFee")), 0.0);
            case "TIERED" -> p.get("default") != null ? cheapestUsd(p.get("default")) : amount != null ? amount : 0;
            case "PER_UNIT_MATRIX" -> {
                double[] range = variantRange(p);
                yield range == null ? (amount != null ? amount : 0) : range[0];
            }
            default -> amount != null ? amount : 0;
        };
    }

    /** Formats USD with up to six decimals and no trailing zeros, such as {@code $0.00014}. */
    static String money(double usd) {
        if (usd == 0) return "$0";
        BigDecimal value = BigDecimal.valueOf(usd).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return "$" + value.toPlainString();
    }

    private static boolean matches(Object when, Map<String, Object> input) {
        if (!(when instanceof Map<?, ?> w) || w.isEmpty()) return false;
        for (var entry : w.entrySet()) {
            Object actual = input.get(String.valueOf(entry.getKey()));
            if (actual == null || !sameValue(actual, entry.getValue())) return false;
        }
        return true;
    }

    private static boolean sameValue(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return x.doubleValue() == y.doubleValue();
        return Objects.equals(String.valueOf(a), String.valueOf(b));
    }

    private static Double count(Map<String, Object> input, Map<String, Object> defaults) {
        for (String key : COUNT_FIELDS) {
            Double n = number(input.get(key));
            if (n == null && defaults != null) n = number(defaults.get(key));
            if (n != null && n > 0) return n;
        }
        return null;
    }

    private static double[] variantRange(Map<?, ?> p) {
        if (!(p.get("variants") instanceof List<?> variants) || variants.isEmpty()) return null;
        double lo = Double.MAX_VALUE, hi = 0;
        for (Object variant : variants) {
            if (!(variant instanceof Map<?, ?> v)) continue;
            Double each = amount(v.get("price"));
            if (each == null) continue;
            lo = Math.min(lo, each);
            hi = Math.max(hi, each);
        }
        return lo == Double.MAX_VALUE ? null : new double[]{lo, hi};
    }

    private static Double amount(Object price) {
        return price instanceof Map<?, ?> p ? usd(p.get("amount")) : null;
    }

    private static Double usd(Object amount) {
        return amount instanceof Map<?, ?> a ? number(a.get("value")) : null;
    }

    private static Double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.strip());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
