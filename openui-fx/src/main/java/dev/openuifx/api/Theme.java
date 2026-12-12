package dev.openuifx.api;

/** Shared design tokens. Components should style via CSS classes from openui-fx.css; these are for code-drawn parts (charts, canvas). */
public interface Theme {
    String accent();
    String foreground();
    String muted();
    String surface();
    String border();
    /** Categorical palette for charts. */
    java.util.List<String> palette();
    boolean dark();
}
