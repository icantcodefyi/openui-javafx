package dev.openuifx.api;

/** Shared design tokens. CSS controls and canvas drawings share these colors. */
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
