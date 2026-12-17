package dev.openuifx.components.support;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.FormScope;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.Theme;
import dev.openuifx.api.Themes;
import dev.openuifx.api.UINode;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Shared utility methods for native JavaFX OpenUI components: prop extraction,
 * in-place node reconciliation, focus-safe text patching, two-way binding,
 * form integration, async image caching, and theme token access.
 */
public final class ComponentSupport {

    // Instrument / Technical Drawing plotter-pen categorical palettes
    // Order: ink, vermilion signal, muted graphite, ochre, muted forest, slate ink
    private static final List<String> LIGHT_INSTRUMENT_PALETTE = List.of(
            "#1A1A18", // ink
            "#E0482C", // vermilion
            "#6E6A61", // muted graphite
            "#B7791F", // ochre
            "#2F7D4F", // forest ink
            "#3A5A78", // slate ink
            "#8A5A44", // sienna
            "#5C5A54"  // warm gray
    );

    private static final List<String> DARK_INSTRUMENT_PALETTE = List.of(
            "#ECE8DE", // paper ink
            "#F0603F", // vermilion
            "#969186", // muted graphite
            "#D89C3C", // ochre
            "#4DA872", // forest ink
            "#7BA3C7", // slate ink
            "#C48A6D", // sienna
            "#A8A396"  // warm gray
    );

    private static final int IMAGE_CACHE_MAX = 64;
    private static final Map<String, Image> IMAGE_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > IMAGE_CACHE_MAX;
                }
            }
    );
    private static volatile Function<String, Image> imageLoader = ComponentSupport::defaultLoadImage;

    private ComponentSupport() {}

    // ── Prop extraction ──────────────────────────────────────────────────────

    public static String str(Props props, String name, String fallback) {
        if (props == null) return fallback;
        String s = props.string(name);
        if (s != null) return s;
        Object raw = props.raw(name);
        if (raw instanceof String rs) return rs;
        if (raw instanceof Number || raw instanceof Boolean) return String.valueOf(raw);
        return fallback;
    }

    public static String str(Props props, String name) {
        return str(props, name, "");
    }

    public static String strOrNull(Props props, String name) {
        if (props == null) return null;
        String s = props.string(name);
        if (s != null) return s;
        Object raw = props.raw(name);
        if (raw instanceof String rs) return rs;
        if (raw instanceof Number || raw instanceof Boolean) return String.valueOf(raw);
        return null;
    }

    public static double num(Props props, String name, double fallback) {
        if (props == null) return fallback;
        Double d = props.number(name);
        if (d != null && !d.isNaN()) return d;
        Double parsed = toDouble(props.raw(name));
        return parsed != null ? parsed : fallback;
    }

    public static Double numOrNull(Props props, String name) {
        if (props == null) return null;
        Double d = props.number(name);
        if (d != null && !d.isNaN()) return d;
        return toDouble(props.raw(name));
    }

    public static boolean bool(Props props, String name, boolean fallback) {
        if (props == null) return fallback;
        Boolean b = props.bool(name);
        if (b != null) return b;
        Object raw = props.raw(name);
        if (raw instanceof Boolean rb) return rb;
        if (raw instanceof String s) {
            if ("true".equalsIgnoreCase(s)) return true;
            if ("false".equalsIgnoreCase(s)) return false;
        }
        return fallback;
    }

    public static Double toDouble(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? d : null;
        }
        if (v instanceof String s) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) return null;
            try {
                double d = Double.parseDouble(trimmed);
                return Double.isFinite(d) ? d : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public static boolean isTruthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof String s) return "true".equalsIgnoreCase(s.trim());
        if (value instanceof Number n) return n.doubleValue() != 0.0;
        return false;
    }

    public static List<Object> asList(Object raw) {
        if (raw == null) return List.of();
        if (raw instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        return List.of(raw);
    }

    public static List<String> stringList(Props props, String name) {
        if (props == null) return List.of();
        List<Object> raw = props.list(name);
        if (raw == null || raw.isEmpty()) {
            Object r = props.raw(name);
            if (r instanceof List<?> l) {
                raw = new ArrayList<>(l);
            } else {
                return List.of();
            }
        }
        List<String> out = new ArrayList<>(raw.size());
        for (Object item : raw) {
            if (item != null) out.add(String.valueOf(item));
        }
        return out;
    }

    public static List<Double> numberList(Props props, String name) {
        if (props == null) return List.of();
        List<Object> raw = props.list(name);
        if (raw == null || raw.isEmpty()) {
            Object r = props.raw(name);
            if (r instanceof List<?> l) {
                raw = new ArrayList<>(l);
            } else {
                return List.of();
            }
        }
        List<Double> out = new ArrayList<>(raw.size());
        for (Object item : raw) {
            Double d = toDouble(item);
            if (d != null) out.add(d);
        }
        return out;
    }

    public static List<UINode> uiChildren(Props props, String name) {
        if (props == null) return List.of();
        List<UINode> kids = props.children(name);
        if (kids != null && !kids.isEmpty()) return kids;
        List<Object> raw = props.list(name);
        if (raw == null || raw.isEmpty()) return List.of();
        List<UINode> result = new ArrayList<>();
        for (Object o : raw) {
            if (o instanceof UINode u) result.add(u);
        }
        return result;
    }

    public static UINode uiChild(Props props, String name) {
        if (props == null) return null;
        UINode c = props.child(name);
        if (c != null) return c;
        Object raw = props.raw(name);
        return raw instanceof UINode u ? u : null;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object raw) {
        if (raw instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getKey() != null) {
                    out.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            return out;
        }
        return Map.of();
    }

    public static String mapStr(Map<String, Object> map, String key, String fallback) {
        Object v = map.get(key);
        return v == null ? fallback : String.valueOf(v);
    }

    // ── Spacing & layout tokens ──────────────────────────────────────────────

    public static double gapPx(String token, double fallback) {
        if (token == null || token.isBlank()) return fallback;
        return switch (token.trim().toLowerCase()) {
            case "none", "0" -> 0;
            case "xs" -> 4;
            case "s", "sm" -> 8;
            case "m", "md" -> 12;
            case "l", "lg" -> 16;
            case "xl" -> 24;
            case "2xl" -> 32;
            default -> {
                String cleaned = token.trim().replace("px", "");
                Double d = toDouble(cleaned);
                yield d != null ? d : fallback;
            }
        };
    }

    public static double gapPx(Object raw, double fallback) {
        if (raw == null) return fallback;
        if (raw instanceof Number n) return n.doubleValue();
        return gapPx(String.valueOf(raw), fallback);
    }

    public static Pos alignmentPos(String align, String justify, boolean isRow) {
        String a = align == null ? "start" : align.toLowerCase();
        String j = justify == null ? "start" : justify.toLowerCase();
        if (isRow) {
            // horizontal = justify, vertical = align
            int h = switch (j) {
                case "center" -> 1;
                case "end" -> 2;
                default -> 0;
            };
            int v = switch (a) {
                case "center" -> 1;
                case "end" -> 2;
                case "baseline" -> 3;
                default -> 0;
            };
            if (v == 3) {
                return h == 1 ? Pos.BASELINE_CENTER : (h == 2 ? Pos.BASELINE_RIGHT : Pos.BASELINE_LEFT);
            }
            return switch (v * 3 + h) {
                case 0 -> Pos.TOP_LEFT;
                case 1 -> Pos.TOP_CENTER;
                case 2 -> Pos.TOP_RIGHT;
                case 3 -> Pos.CENTER_LEFT;
                case 4 -> Pos.CENTER;
                case 5 -> Pos.CENTER_RIGHT;
                case 6 -> Pos.BOTTOM_LEFT;
                case 7 -> Pos.BOTTOM_CENTER;
                default -> Pos.BOTTOM_RIGHT;
            };
        } else {
            // column: horizontal = align, vertical = justify
            int h = switch (a) {
                case "center" -> 1;
                case "end" -> 2;
                default -> 0;
            };
            int v = switch (j) {
                case "center" -> 1;
                case "end" -> 2;
                default -> 0;
            };
            return switch (v * 3 + h) {
                case 0 -> Pos.TOP_LEFT;
                case 1 -> Pos.TOP_CENTER;
                case 2 -> Pos.TOP_RIGHT;
                case 3 -> Pos.CENTER_LEFT;
                case 4 -> Pos.CENTER;
                case 5 -> Pos.CENTER_RIGHT;
                case 6 -> Pos.BOTTOM_LEFT;
                case 7 -> Pos.BOTTOM_CENTER;
                default -> Pos.BOTTOM_RIGHT;
            };
        }
    }

    // ── In-place DOM/scene-graph reconciliation ──────────────────────────────

    /**
     * Renders child UINodes via {@code ctx.render} and reconciles {@code target} in place
     * without disturbing the list if the exact same node instances are already present.
     */
    public static void reconcileChildren(ObservableList<Node> target, List<UINode> children, RenderContext ctx) {
        List<Node> desired = new ArrayList<>(children.size());
        for (UINode child : children) {
            if (child == null) continue;
            Node rendered = ctx.render(child);
            if (rendered != null) {
                desired.add(rendered);
            }
        }
        reconcileNodes(target, desired);
    }

    /**
     * Makes {@code target} hold exactly {@code desired}, in order, with the fewest list edits.
     * A node present before and after stays attached: JavaFX drops focus (and caret, scroll and
     * pressed state) from any node that leaves its parent, even briefly. New nodes are inserted
     * around the stable ones; only nodes outside the longest already-ordered run are moved.
     */
    public static void reconcileNodes(ObservableList<Node> target, List<Node> desired) {
        int n = desired.size();
        if (target.size() == n) {
            int i = 0;
            while (i < n && target.get(i) == desired.get(i)) i++;
            if (i == n) return;
        }
        // Position of each wanted node in desired; a node listed twice keeps its first slot.
        Map<Node, Integer> wanted = new IdentityHashMap<>(n * 2);
        List<Node> order = new ArrayList<>(n);
        for (Node node : desired) {
            if (node != null && wanted.putIfAbsent(node, order.size()) == null) order.add(node);
        }
        for (int i = target.size() - 1; i >= 0; i--) {
            if (!wanted.containsKey(target.get(i))) target.remove(i);
        }
        // Keep the longest run of survivors that is already in desired order; move the rest.
        int size = target.size();
        int[] positions = new int[size];
        for (int i = 0; i < size; i++) positions[i] = wanted.get(target.get(i));
        Set<Node> stable = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i : longestIncreasingRun(positions)) stable.add(target.get(i));
        for (int i = size - 1; i >= 0; i--) {
            if (!stable.contains(target.get(i))) target.remove(i);
        }
        for (int i = 0; i < order.size(); i++) {
            if (i == target.size()) {
                target.addAll(order.subList(i, order.size()));
                return;
            }
            Node node = order.get(i);
            if (target.get(i) != node) target.add(i, node);
        }
    }

    /**
     * A child node (or other helper) owned by {@code owner}, made once and reused on every later
     * frame, so an update can patch it instead of replacing it.
     */
    @SuppressWarnings("unchecked")
    public static <T> T part(Node owner, String key, java.util.function.Supplier<T> factory) {
        return (T) owner.getProperties().computeIfAbsent(key, k -> factory.get());
    }

    /** Sets a Label's text only when it changed, so an unchanged frame does not relayout. */
    public static void setText(javafx.scene.control.Labeled label, String text) {
        String safe = text == null ? "" : text;
        if (!safe.equals(label.getText())) label.setText(safe);
    }

    /** Indices into {@code values} of one longest strictly increasing subsequence. */
    private static int[] longestIncreasingRun(int[] values) {
        int n = values.length;
        int[] tails = new int[n];
        int[] previous = new int[n];
        int length = 0;
        for (int i = 0; i < n; i++) {
            int lo = 0, hi = length;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (values[tails[mid]] < values[i]) lo = mid + 1; else hi = mid;
            }
            previous[i] = lo > 0 ? tails[lo - 1] : -1;
            tails[lo] = i;
            if (lo == length) length++;
        }
        int[] run = new int[length];
        for (int i = length - 1, k = length > 0 ? tails[length - 1] : -1; i >= 0; i--, k = previous[k]) run[i] = k;
        return run;
    }

    /**
     * Patches a TextField / TextArea without stealing focus or clobbering the user's caret.
     */
    public static void patchTextInput(TextInputControl control, String nextValue) {
        String safe = nextValue == null ? "" : nextValue;
        if (Objects.equals(control.getText(), safe)) return;
        if (control.isFocused()) return;
        int caret = control.getCaretPosition();
        control.setText(safe);
        if (caret >= 0 && caret <= safe.length()) {
            control.positionCaret(caret);
        }
    }

    public static void setStyleFlag(Node node, String styleClass, boolean active) {
        boolean has = node.getStyleClass().contains(styleClass);
        if (active && !has) {
            node.getStyleClass().add(styleClass);
        } else if (!active && has) {
            node.getStyleClass().remove(styleClass);
        }
    }

    private static final Map<String, Map<String, String>> VARIANT_CLASS_CACHE = new ConcurrentHashMap<>();

    private static String variantClassName(String prefix, String value) {
        return VARIANT_CLASS_CACHE
                .computeIfAbsent(prefix, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(value, v -> prefix + v);
    }

    public static void setVariantClass(Node node, String prefix, String value, String... allValues) {
        String active = value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
        var classes = node.getStyleClass();
        String activeCls = active != null ? variantClassName(prefix, active) : null;
        if (activeCls != null) {
            boolean hasActive = false;
            int prefixCount = 0;
            for (int i = 0, n = classes.size(); i < n; i++) {
                String c = classes.get(i);
                if (c.equals(activeCls)) hasActive = true;
                if (c.startsWith(prefix)) prefixCount++;
            }
            if (hasActive && prefixCount == 1) return;
        }
        for (String v : allValues) {
            if (!v.equals(active)) {
                String cls = variantClassName(prefix, v);
                if (classes.contains(cls)) classes.remove(cls);
            }
        }
        if (activeCls != null && !classes.contains(activeCls)) classes.add(activeCls);
    }

    public static void applyStreamingState(Node node, RenderContext ctx) {
        setStyleFlag(node, "openui-streaming", ctx != null && ctx.isStreaming());
    }

    // ── Two-way binding & FormScope helpers ──────────────────────────────────

    public static Object readFieldValue(Props props, String fieldName, RenderContext ctx) {
        if (props != null && ctx != null) {
            Binding binding = props.binding("value");
            if (binding != null) {
                return ctx.read(binding);
            }
        }
        if (ctx != null && ctx.form() != null && fieldName != null && !fieldName.isBlank()) {
            Object v = ctx.form().value(fieldName);
            if (v != null) return v;
        }
        return props != null ? props.raw("value") : null;
    }

    public static void writeFieldValue(Props props, String fieldName, Object value, RenderContext ctx) {
        if (ctx == null) return;
        Binding binding = props != null ? props.binding("value") : null;
        if (binding != null) {
            ctx.write(binding, value);
        }
        FormScope form = ctx.form();
        if (form != null && fieldName != null && !fieldName.isBlank()) {
            form.setValue(fieldName, value);
        }
    }

    public static void registerFormField(Props props, String fieldName, RenderContext ctx) {
        if (ctx == null || ctx.form() == null || fieldName == null || fieldName.isBlank()) return;
        Object rules = props != null ? props.raw("rules") : null;
        ctx.form().registerField(fieldName, rules);
    }

    public static String fieldError(String fieldName, RenderContext ctx) {
        if (ctx == null || ctx.form() == null || fieldName == null || fieldName.isBlank()) return null;
        return ctx.form().error(fieldName);
    }

    public static void dispatchIfPresent(ActionRef action, RenderContext ctx) {
        if (action != null && ctx != null && !ctx.isStreaming()) {
            ctx.dispatch(action);
        }
    }

    // ── Theme & color helpers ────────────────────────────────────────────────

    private static boolean usesBuiltInTheme(Theme theme) {
        return theme == null || theme == Themes.LIGHT || theme == Themes.DARK;
    }

    public static List<String> palette(RenderContext ctx) {
        Theme theme = ctx != null ? ctx.theme() : null;
        if (!usesBuiltInTheme(theme) && theme.palette() != null && !theme.palette().isEmpty()) {
            return theme.palette();
        }
        return isDark(ctx) ? DARK_INSTRUMENT_PALETTE : LIGHT_INSTRUMENT_PALETTE;
    }

    public static String paletteHex(RenderContext ctx, int index) {
        List<String> pal = palette(ctx);
        return pal.get(Math.floorMod(index, pal.size()));
    }

    public static Color paletteColor(RenderContext ctx, int index) {
        return parseColor(paletteHex(ctx, index), isDark(ctx) ? Color.web("#ECE8DE") : Color.web("#1A1A18"));
    }

    public static Color themeForeground(RenderContext ctx) {
        Theme t = ctx != null ? ctx.theme() : null;
        if (!usesBuiltInTheme(t) && t.foreground() != null) return parseColor(t.foreground(), Color.web("#1A1A18"));
        return isDark(ctx) ? Color.web("#ECE8DE") : Color.web("#1A1A18");
    }

    public static Color themeMuted(RenderContext ctx) {
        Theme t = ctx != null ? ctx.theme() : null;
        if (!usesBuiltInTheme(t) && t.muted() != null) return parseColor(t.muted(), Color.web("#5C5A54"));
        return isDark(ctx) ? Color.web("#A8A499") : Color.web("#5C5A54");
    }

    public static Color themeBorder(RenderContext ctx) {
        Theme t = ctx != null ? ctx.theme() : null;
        if (!usesBuiltInTheme(t) && t.border() != null) return parseColor(t.border(), Color.web("#CFCABD"));
        return isDark(ctx) ? Color.web("#3A3934") : Color.web("#CFCABD");
    }

    public static Color themeSurface(RenderContext ctx) {
        Theme t = ctx != null ? ctx.theme() : null;
        if (!usesBuiltInTheme(t) && t.surface() != null) return parseColor(t.surface(), Color.web("#FBF9F4"));
        return isDark(ctx) ? Color.web("#1C1C1A") : Color.web("#FBF9F4");
    }

    public static Color themeAccent(RenderContext ctx) {
        Theme t = ctx != null ? ctx.theme() : null;
        if (!usesBuiltInTheme(t) && t.accent() != null) return parseColor(t.accent(), Color.web("#E0482C"));
        return isDark(ctx) ? Color.web("#F0603F") : Color.web("#E0482C");
    }

    public static boolean isDark(RenderContext ctx) {
        return ctx != null && ctx.theme() != null && ctx.theme().dark();
    }

    public static Color parseColor(String hex, Color fallback) {
        if (hex == null || hex.isBlank()) return fallback;
        try {
            return Color.web(hex.trim());
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    // ── Stylesheet collection for dialogs/overlays ───────────────────────────

    /**
     * Collects all stylesheets applicable to {@code node}: scene-level stylesheets first,
     * followed by node-level stylesheets walking from the outermost ancestor down to {@code node}.
     */
    public static List<String> collectStylesheets(Node node) {
        if (node == null) return List.of();
        LinkedHashSet<String> sheets = new LinkedHashSet<>();
        Scene scene = node.getScene();
        if (scene != null) {
            sheets.addAll(scene.getStylesheets());
        }
        List<Parent> ancestors = new ArrayList<>();
        Node cur = node;
        while (cur != null) {
            if (cur instanceof Parent p) {
                ancestors.add(p);
            }
            cur = cur.getParent();
        }
        for (int i = ancestors.size() - 1; i >= 0; i--) {
            sheets.addAll(ancestors.get(i).getStylesheets());
        }
        return new ArrayList<>(sheets);
    }

    // ── Async image loader ───────────────────────────────────────────────────

    /** Replaces the backing image loader (for tests or custom hosts); {@code null} restores the default. */
    public static void setImageLoader(Function<String, Image> loader) {
        imageLoader = loader != null ? loader : ComponentSupport::defaultLoadImage;
    }

    /** Clears the in-memory image cache. */
    public static void clearImageCache() {
        IMAGE_CACHE.clear();
    }

    /** Returns the current number of cached image entries. */
    public static int imageCacheSize() {
        return IMAGE_CACHE.size();
    }

    /**
     * Checks whether {@code src} is permitted for image loading under {@code ctx}'s URL policy.
     * Allows inline {@code data:image/*} payloads and URLs approved by {@link RenderContext#allowsUrl(String)}
     * (default: {@code http://} and {@code https://} with a non-null host; {@code file:} and {@code jar:} rejected).
     */
    public static boolean isAllowedImageUrl(String src, RenderContext ctx) {
        if (src == null || src.isBlank()) return false;
        String trimmed = src.trim();
        if (isDataImageUrl(trimmed)) {
            return true;
        }
        if (ctx != null) {
            return ctx.allowsUrl(trimmed);
        }
        return isDefaultWebUrl(trimmed);
    }

    public static Image loadImageAsync(String src) {
        return loadImageAsync(src, null);
    }

    public static Image loadImageAsync(String src, RenderContext ctx) {
        if (src == null || src.isBlank()) return null;
        if (ctx != null && (ctx.isStreaming() || ctx.isTruncated(src))) return null;
        String trimmed = src.trim();
        if (!isAllowedImageUrl(trimmed, ctx)) {
            return null;
        }
        Image cached = IMAGE_CACHE.get(trimmed);
        if (cached != null) {
            if (!cached.isError()) return cached;
            IMAGE_CACHE.remove(trimmed, cached);
        }
        Image loaded;
        try {
            loaded = imageLoader.apply(trimmed);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (loaded == null || loaded.isError()) {
            return loaded;
        }
        IMAGE_CACHE.put(trimmed, loaded);
        loaded.errorProperty().addListener((obs, wasErr, isErr) -> {
            if (Boolean.TRUE.equals(isErr)) {
                IMAGE_CACHE.remove(trimmed, loaded);
            }
        });
        return loaded;
    }

    private static Image defaultLoadImage(String url) {
        if (isDataImageUrl(url)) {
            return decodeDataImage(url);
        }
        try {
            return new Image(url, 0, 0, true, true, true);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isDataImageUrl(String trimmed) {
        if (trimmed.length() < 12) return false;
        if (!trimmed.regionMatches(true, 0, "data:image/", 0, 11)) return false;
        int comma = trimmed.indexOf(',', 11);
        return comma > 11 && comma < trimmed.length() - 1;
    }

    private static Image decodeDataImage(String dataUrl) {
        int comma = dataUrl.indexOf(',');
        if (comma < 0) return null;
        String meta = dataUrl.substring(5, comma).toLowerCase(Locale.ROOT);
        if (!meta.startsWith("image/")) return null;
        String payload = dataUrl.substring(comma + 1);
        try {
            byte[] bytes;
            if (meta.endsWith(";base64") || meta.contains(";base64;")) {
                bytes = Base64.getMimeDecoder().decode(payload);
            } else {
                bytes = URLDecoder.decode(payload, StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_8);
            }
            if (bytes.length == 0) return null;
            return new Image(new ByteArrayInputStream(bytes));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isDefaultWebUrl(String text) {
        try {
            URI uri = URI.create(text);
            return uri.getHost() != null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        if (value == Math.rint(value) && Math.abs(value) < 1e12) {
            return String.format("%,d", (long) value);
        }
        return String.format("%,.2f", value);
    }
}
