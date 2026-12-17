package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JavaFX Markdown renderer (no WebView). Supports headings, paragraphs,
 * nested inline bold/italic/strikethrough/code/links/citations, nested bullet and
 * numbered lists, GFM pipe tables, blockquotes, horizontal rules, and fenced code blocks.
 * Hyperlinks route activation (mouse click, Space, Enter) through {@link RenderContext#openUrl}
 * subject to {@link RenderContext#allowsUrl}.
 */
public final class MarkdownBuilder {

    private static final String PROP_LAST_MD = "openui.markdown.last";
    private static final String PROP_CTX_REF = "openui.markdown.ctxRef";

    private static final Pattern LIST_LINE_PATTERN = Pattern.compile("^([ \\t]*)([-*+]|(\\d+)\\.)\\s+(.*)$");
    private static final Pattern TABLE_SEP_CELL = Pattern.compile("^:?-{3,}:?$");

    private enum InlineStyle { BOLD, ITALIC, STRIKE }

    private MarkdownBuilder() {}

    public static VBox create(String markdown) {
        return create(markdown, null);
    }

    public static VBox create(String markdown, RenderContext ctx) {
        VBox box = new VBox(6);
        box.getStyleClass().add("openui-markdown");
        box.getProperties().put(PROP_CTX_REF, new AtomicReference<>(ctx));
        update(box, markdown, ctx);
        return box;
    }

    public static void update(VBox container, String markdown) {
        update(container, markdown, currentCtx(container));
    }

    @SuppressWarnings("unchecked")
    public static void update(VBox container, String markdown, RenderContext ctx) {
        AtomicReference<RenderContext> ctxRef = (AtomicReference<RenderContext>) container.getProperties()
                .computeIfAbsent(PROP_CTX_REF, k -> new AtomicReference<>(ctx));
        ctxRef.set(ctx);

        String safe = markdown == null ? "" : markdown;
        Object prev = container.getProperties().get(PROP_LAST_MD);
        if (Objects.equals(prev, safe)) {
            return;
        }
        container.getProperties().put(PROP_LAST_MD, safe);
        container.getChildren().setAll(parseBlocks(safe, ctxRef));
    }

    @SuppressWarnings("unchecked")
    private static RenderContext currentCtx(VBox container) {
        Object ref = container.getProperties().get(PROP_CTX_REF);
        return ref instanceof AtomicReference<?> r && r.get() instanceof RenderContext ctx ? ctx : null;
    }

    // ── Block parser ─────────────────────────────────────────────────────────

    private static List<Node> parseBlocks(String md, AtomicReference<RenderContext> ctxRef) {
        List<Node> nodes = new ArrayList<>();
        if (md.isBlank()) return nodes;

        String[] lines = md.replace("\r\n", "\n").split("\n", -1);
        int i = 0;
        StringBuilder para = new StringBuilder();

        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.trim();

            // Fenced code block
            if (trimmed.startsWith("```")) {
                flushParagraph(para, nodes, ctxRef);
                String lang = trimmed.substring(3).trim();
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith("```")) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                nodes.add(buildCodeSnippet(lang, code.toString()));
                i++;
                continue;
            }

            // Blank line
            if (trimmed.isEmpty()) {
                flushParagraph(para, nodes, ctxRef);
                i++;
                continue;
            }

            // Horizontal rule
            if (trimmed.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                flushParagraph(para, nodes, ctxRef);
                Separator sep = new Separator();
                sep.getStyleClass().add("openui-separator");
                AccessibilitySupport.markDecorative(sep);
                nodes.add(sep);
                i++;
                continue;
            }

            // Heading
            if (trimmed.startsWith("#")) {
                int level = 0;
                while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') {
                    level++;
                }
                if (level > 0 && level < trimmed.length() && trimmed.charAt(level) == ' ') {
                    flushParagraph(para, nodes, ctxRef);
                    String text = trimmed.substring(level + 1).trim();
                    TextFlow tf = buildInlineFlow(text, ctxRef);
                    tf.getStyleClass().addAll("openui-md-heading", "openui-md-h" + Math.min(level, 4));
                    AccessibilitySupport.markHeading(tf, stripInlineSyntax(text), level);
                    nodes.add(tf);
                    i++;
                    continue;
                }
            }

            // GFM Pipe Table (header row + separator row)
            if (i + 1 < lines.length && isTableHeader(lines[i], lines[i + 1])) {
                flushParagraph(para, nodes, ctxRef);
                List<String> headers = splitTableRow(lines[i]);
                List<Pos> alignments = parseTableAlignments(lines[i + 1], headers.size());
                i += 2;
                List<List<String>> rows = new ArrayList<>();
                while (i < lines.length && !lines[i].trim().isEmpty() && lines[i].contains("|")) {
                    rows.add(splitTableRow(lines[i]));
                    i++;
                }
                nodes.add(buildMarkdownTable(headers, alignments, rows, ctxRef));
                continue;
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                flushParagraph(para, nodes, ctxRef);
                StringBuilder q = new StringBuilder();
                while (i < lines.length && lines[i].trim().startsWith(">")) {
                    if (q.length() > 0) q.append('\n');
                    String qt = lines[i].trim().substring(1).trim();
                    q.append(qt);
                    i++;
                }
                VBox quoteBox = new VBox(4, buildInlineFlow(q.toString(), ctxRef));
                quoteBox.getStyleClass().add("openui-md-blockquote");
                quoteBox.setAccessibleRoleDescription("quote");
                nodes.add(quoteBox);
                continue;
            }

            // Bullet or Ordered list (supporting nested indentation)
            if (LIST_LINE_PATTERN.matcher(line).matches()) {
                flushParagraph(para, nodes, ctxRef);
                VBox listBox = new VBox(4);
                listBox.getStyleClass().add("openui-md-list");
                Map<Integer, Integer> orderedCounters = new HashMap<>();
                while (i < lines.length) {
                    Matcher lm = LIST_LINE_PATTERN.matcher(lines[i]);
                    if (!lm.matches()) break;
                    int indentSpaces = countIndentSpaces(lm.group(1));
                    int depth = Math.min(6, indentSpaces / 2);
                    // Reset deeper ordered counters when stepping back up
                    final int curDepth = depth;
                    orderedCounters.keySet().removeIf(d -> d > curDepth);

                    boolean isOrdered = lm.group(3) != null;
                    String markerText;
                    if (isOrdered) {
                        int nextNum = orderedCounters.getOrDefault(depth, 0) + 1;
                        orderedCounters.put(depth, nextNum);
                        markerText = nextNum + ".";
                    } else {
                        orderedCounters.remove(depth);
                        markerText = switch (depth) {
                            case 0 -> "\u2022";
                            case 1 -> "\u25E6";
                            default -> "\u25AA";
                        };
                    }
                    String itemText = lm.group(4);
                    listBox.getChildren().add(buildListRow(markerText, itemText, depth, ctxRef));
                    i++;
                }
                nodes.add(listBox);
                continue;
            }

            if (para.length() > 0) para.append(' ');
            para.append(trimmed);
            i++;
        }

        flushParagraph(para, nodes, ctxRef);
        return nodes;
    }

    private static int countIndentSpaces(String ws) {
        if (ws == null) return 0;
        int n = 0;
        for (int i = 0; i < ws.length(); i++) {
            n += (ws.charAt(i) == '\t') ? 2 : 1;
        }
        return n;
    }

    private static void flushParagraph(StringBuilder para, List<Node> nodes, AtomicReference<RenderContext> ctxRef) {
        if (para.length() == 0) return;
        TextFlow tf = buildInlineFlow(para.toString(), ctxRef);
        tf.getStyleClass().add("openui-md-paragraph");
        nodes.add(tf);
        para.setLength(0);
    }

    private static HBox buildListRow(String bullet, String itemText, int depth, AtomicReference<RenderContext> ctxRef) {
        Label marker = new Label(bullet);
        marker.getStyleClass().add("openui-md-bullet");
        marker.setMinWidth(18);
        marker.setFocusTraversable(false);
        if ("\u2022".equals(bullet) || "\u25E6".equals(bullet) || "\u25AA".equals(bullet)) {
            marker.setAccessibleText("");
        }
        TextFlow content = buildInlineFlow(itemText, ctxRef);
        content.getStyleClass().add("openui-md-list-item");
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox row = new HBox(6, marker, content);
        row.setPadding(new Insets(0, 0, 0, 6 + depth * 18));
        row.getProperties().put("openui.md.list.depth", depth);
        return row;
    }

    // ── GFM pipe table support ───────────────────────────────────────────────

    private static boolean isTableHeader(String headerLine, String sepLine) {
        if (headerLine == null || sepLine == null) return false;
        String h = headerLine.trim();
        String s = sepLine.trim();
        if (!h.contains("|") || !s.contains("-")) return false;
        List<String> sepCells = splitTableRow(s);
        if (sepCells.isEmpty()) return false;
        for (String cell : sepCells) {
            if (!TABLE_SEP_CELL.matcher(cell.trim()).matches()) return false;
        }
        return !splitTableRow(h).isEmpty();
    }

    private static List<String> splitTableRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.substring(0, s.length() - 1);
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (escaped) {
                cur.append(ch);
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == '|') {
                cells.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        cells.add(cur.toString().trim());
        return cells;
    }

    private static List<Pos> parseTableAlignments(String sepLine, int colCount) {
        List<String> sepCells = splitTableRow(sepLine);
        List<Pos> alignments = new ArrayList<>(colCount);
        for (int c = 0; c < colCount; c++) {
            String cell = c < sepCells.size() ? sepCells.get(c).trim() : "---";
            boolean left = cell.startsWith(":");
            boolean right = cell.endsWith(":");
            if (left && right) alignments.add(Pos.CENTER);
            else if (right) alignments.add(Pos.CENTER_RIGHT);
            else alignments.add(Pos.CENTER_LEFT);
        }
        return alignments;
    }

    private static GridPane buildMarkdownTable(
            List<String> headers,
            List<Pos> alignments,
            List<List<String>> rows,
            AtomicReference<RenderContext> ctxRef
    ) {
        GridPane grid = new GridPane();
        grid.getStyleClass().addAll("openui-table-grid", "openui-md-table");
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.setAccessibleRole(AccessibleRole.TABLE_VIEW);

        int colCount = headers.size();
        for (int c = 0; c < colCount; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setHgrow(Priority.ALWAYS);
            cc.setMinWidth(72);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);

            Pos align = alignments.get(c);
            String hdrPlain = stripInlineSyntax(headers.get(c));
            Label hdr = new Label(hdrPlain.toUpperCase(Locale.ROOT));
            hdr.getStyleClass().add("openui-table-header-cell");
            hdr.setAccessibleRole(AccessibleRole.TABLE_COLUMN);
            AccessibilitySupport.setAccessibleText(hdr, hdrPlain);
            hdr.setWrapText(true);
            hdr.setMinHeight(Region.USE_PREF_SIZE);
            hdr.setMaxWidth(Double.MAX_VALUE);
            hdr.setAlignment(align);
            if (align == Pos.CENTER_RIGHT) hdr.setTextAlignment(TextAlignment.RIGHT);
            else if (align == Pos.CENTER) hdr.setTextAlignment(TextAlignment.CENTER);

            HBox hdrWrap = new HBox(hdr);
            hdrWrap.getStyleClass().add("openui-table-header-row");
            hdrWrap.setAlignment(align);
            HBox.setHgrow(hdr, Priority.ALWAYS);
            grid.add(hdrWrap, c, 0);
        }

        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            boolean isLast = (r == rows.size() - 1);
            for (int c = 0; c < colCount; c++) {
                String cellMd = c < row.size() ? row.get(c) : "";
                Pos align = alignments.get(c);
                TextFlow cellFlow = buildInlineFlow(cellMd, ctxRef);
                cellFlow.getStyleClass().add("openui-table-cell");
                cellFlow.setAccessibleRole(AccessibleRole.TABLE_CELL);
                if (align == Pos.CENTER_RIGHT) cellFlow.setTextAlignment(TextAlignment.RIGHT);
                else if (align == Pos.CENTER) cellFlow.setTextAlignment(TextAlignment.CENTER);
                HBox.setHgrow(cellFlow, Priority.ALWAYS);

                HBox cellWrap = new HBox(cellFlow);
                cellWrap.getStyleClass().add("openui-table-row");
                if (isLast) cellWrap.getStyleClass().add("openui-table-row-last");
                cellWrap.setAlignment(align);
                grid.add(cellWrap, c, r + 1);
            }
        }

        AccessibilitySupport.setAccessibleText(grid,
                "Markdown table with " + colCount + " columns and " + rows.size() + " rows");
        return grid;
    }

    private static VBox buildCodeSnippet(String lang, String code) {
        VBox box = new VBox(4);
        box.getStyleClass().add("openui-codeblock");
        if (lang != null && !lang.isEmpty()) {
            Label header = new Label(lang);
            header.getStyleClass().add("openui-codeblock-lang");
            box.getChildren().add(header);
        }
        Label body = new Label(code);
        body.getStyleClass().add("openui-codeblock-text");
        body.setWrapText(true);
        body.setAccessibleRoleDescription(lang != null && !lang.isEmpty() ? lang + " code block" : "code block");
        box.getChildren().add(body);
        return box;
    }

    // ── Recursive nested inline parser ───────────────────────────────────────

    public static TextFlow buildInlineFlow(String text) {
        return buildInlineFlow(text, (RenderContext) null);
    }

    public static TextFlow buildInlineFlow(String text, RenderContext ctx) {
        return buildInlineFlow(text, new AtomicReference<>(ctx));
    }

    private static TextFlow buildInlineFlow(String text, AtomicReference<RenderContext> ctxRef) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("openui-textflow");
        if (text == null || text.isEmpty()) return flow;
        List<Node> out = new ArrayList<>();
        parseInline(text, EnumSet.noneOf(InlineStyle.class), out, ctxRef);
        flow.getChildren().setAll(out);
        return flow;
    }

    static String stripInlineSyntax(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        stripInlineRecursive(text, sb);
        return sb.toString().trim();
    }

    private static void stripInlineRecursive(String text, StringBuilder sb) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < n) {
                sb.append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (ch == '`') {
                int end = text.indexOf('`', i + 1);
                if (end > i + 1) {
                    sb.append(text, i + 1, end);
                    i = end + 1;
                    continue;
                }
            }
            if (ch == '[') {
                int linkClose = findMatchingBracket(text, i);
                if (linkClose > i + 1 && linkClose + 1 < n && text.charAt(linkClose + 1) == '(') {
                    int urlClose = findMatchingParen(text, linkClose + 1);
                    if (urlClose > linkClose + 2) {
                        stripInlineRecursive(text.substring(i + 1, linkClose), sb);
                        i = urlClose + 1;
                        continue;
                    }
                }
                int citeEnd = matchCitation(text, i);
                if (citeEnd > i) {
                    sb.append(text, i, citeEnd + 1);
                    i = citeEnd + 1;
                    continue;
                }
            }
            if (text.startsWith("***", i)) {
                int end = findClosingDelimiter(text, i + 3, "***");
                if (end > i + 3) {
                    stripInlineRecursive(text.substring(i + 3, end), sb);
                    i = end + 3;
                    continue;
                }
            }
            if (text.startsWith("**", i) || (text.startsWith("__", i) && isWordBoundaryBefore(text, i))) {
                String delim = text.substring(i, i + 2);
                int end = findClosingDelimiter(text, i + 2, delim);
                if (end > i + 2) {
                    stripInlineRecursive(text.substring(i + 2, end), sb);
                    i = end + 2;
                    continue;
                }
            }
            if (text.startsWith("~~", i)) {
                int end = findClosingDelimiter(text, i + 2, "~~");
                if (end > i + 2) {
                    stripInlineRecursive(text.substring(i + 2, end), sb);
                    i = end + 2;
                    continue;
                }
            }
            if ((ch == '*' && (i + 1 >= n || text.charAt(i + 1) != '*'))
                    || (ch == '_' && isWordBoundaryBefore(text, i) && (i + 1 >= n || text.charAt(i + 1) != '_'))) {
                int end = findSingleClosingDelimiter(text, i + 1, ch);
                if (end > i + 1) {
                    stripInlineRecursive(text.substring(i + 1, end), sb);
                    i = end + 1;
                    continue;
                }
            }
            sb.append(ch);
            i++;
        }
    }

    private static void parseInline(
            String text,
            EnumSet<InlineStyle> styles,
            List<Node> out,
            AtomicReference<RenderContext> ctxRef
    ) {
        int i = 0;
        int n = text.length();
        StringBuilder buf = new StringBuilder();

        while (i < n) {
            char ch = text.charAt(i);

            // Backslash escape
            if (ch == '\\' && i + 1 < n && isEscapable(text.charAt(i + 1))) {
                buf.append(text.charAt(i + 1));
                i += 2;
                continue;
            }

            // Inline code `...` (verbatim, no nested parsing)
            if (ch == '`') {
                int end = text.indexOf('`', i + 1);
                if (end > i + 1) {
                    flushStyledText(buf, styles, out);
                    Label code = new Label(text.substring(i + 1, end));
                    code.getStyleClass().add("openui-md-inline-code");
                    out.add(code);
                    i = end + 1;
                    continue;
                }
            }

            // Links [label](url) and citations [n]
            if (ch == '[') {
                int labelClose = findMatchingBracket(text, i);
                if (labelClose > i + 1 && labelClose + 1 < n && text.charAt(labelClose + 1) == '(') {
                    int urlClose = findMatchingParen(text, labelClose + 1);
                    if (urlClose > linkUrlStart(labelClose)) {
                        flushStyledText(buf, styles, out);
                        String rawLabel = text.substring(i + 1, labelClose);
                        String linkUrl = text.substring(labelClose + 2, urlClose).trim();
                        out.add(buildHyperlink(rawLabel, linkUrl, styles, ctxRef));
                        i = urlClose + 1;
                        continue;
                    }
                }
                int citeClose = matchCitation(text, i);
                if (citeClose > i) {
                    flushStyledText(buf, styles, out);
                    Label cite = new Label(text.substring(i + 1, citeClose));
                    cite.getStyleClass().add("openui-md-citation");
                    out.add(cite);
                    i = citeClose + 1;
                    continue;
                }
            }

            // Bold + Italic ***...***
            if (text.startsWith("***", i)) {
                int end = findClosingDelimiter(text, i + 3, "***");
                if (end > i + 3) {
                    flushStyledText(buf, styles, out);
                    EnumSet<InlineStyle> next = EnumSet.copyOf(styles);
                    next.add(InlineStyle.BOLD);
                    next.add(InlineStyle.ITALIC);
                    parseInline(text.substring(i + 3, end), next, out, ctxRef);
                    i = end + 3;
                    continue;
                }
            }

            // Bold **...** or __...__
            if (text.startsWith("**", i) || (text.startsWith("__", i) && isWordBoundaryBefore(text, i))) {
                String delim = text.substring(i, i + 2);
                int end = findClosingDelimiter(text, i + 2, delim);
                if (end > i + 2) {
                    flushStyledText(buf, styles, out);
                    EnumSet<InlineStyle> next = EnumSet.copyOf(styles);
                    next.add(InlineStyle.BOLD);
                    parseInline(text.substring(i + 2, end), next, out, ctxRef);
                    i = end + 2;
                    continue;
                }
            }

            // Strikethrough ~~...~~
            if (text.startsWith("~~", i)) {
                int end = findClosingDelimiter(text, i + 2, "~~");
                if (end > i + 2) {
                    flushStyledText(buf, styles, out);
                    EnumSet<InlineStyle> next = EnumSet.copyOf(styles);
                    next.add(InlineStyle.STRIKE);
                    parseInline(text.substring(i + 2, end), next, out, ctxRef);
                    i = end + 2;
                    continue;
                }
            }

            // Italic *...* or _..._
            if ((ch == '*' && (i + 1 >= n || text.charAt(i + 1) != '*'))
                    || (ch == '_' && isWordBoundaryBefore(text, i) && (i + 1 >= n || text.charAt(i + 1) != '_'))) {
                int end = findSingleClosingDelimiter(text, i + 1, ch);
                if (end > i + 1) {
                    flushStyledText(buf, styles, out);
                    EnumSet<InlineStyle> next = EnumSet.copyOf(styles);
                    next.add(InlineStyle.ITALIC);
                    parseInline(text.substring(i + 1, end), next, out, ctxRef);
                    i = end + 1;
                    continue;
                }
            }

            buf.append(ch);
            i++;
        }

        flushStyledText(buf, styles, out);
    }

    private static int linkUrlStart(int labelClose) {
        return labelClose + 1;
    }

    private static Hyperlink buildHyperlink(
            String rawLabel,
            String linkUrl,
            EnumSet<InlineStyle> outerStyles,
            AtomicReference<RenderContext> ctxRef
    ) {
        String plainLabel = stripInlineSyntax(rawLabel);
        boolean hasNestedSyntax = !rawLabel.equals(plainLabel) || !outerStyles.isEmpty();

        Hyperlink link;
        if (hasNestedSyntax) {
            link = new Hyperlink();
            List<Node> innerNodes = new ArrayList<>();
            parseInline(rawLabel, EnumSet.copyOf(outerStyles), innerNodes, null);
            HBox graphic = new HBox(2);
            graphic.setAlignment(Pos.BASELINE_LEFT);
            for (Node n : innerNodes) {
                if (n instanceof Text t) {
                    t.getStyleClass().add("openui-md-link-text");
                }
                graphic.getChildren().add(n);
            }
            link.setGraphic(graphic);
            link.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        } else {
            link = new Hyperlink(rawLabel);
        }

        link.getStyleClass().add("openui-md-link");
        link.setUserData(linkUrl);
        AccessibilitySupport.setAccessibleText(link,
                AccessibilitySupport.firstNonBlank(plainLabel, linkUrl, "Link"));
        AccessibilitySupport.setAccessibleHelp(link, linkUrl);

        Runnable activate = () -> {
            RenderContext activeCtx = ctxRef != null ? ctxRef.get() : null;
            if (activeCtx == null || activeCtx.isStreaming()) return;
            if (activeCtx.allowsUrl(linkUrl)) {
                activeCtx.openUrl(linkUrl);
            }
        };
        link.setOnAction(e -> activate.run());
        link.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                link.fire();
                e.consume();
            }
        });
        return link;
    }

    private static void flushStyledText(StringBuilder buf, EnumSet<InlineStyle> styles, List<Node> out) {
        if (buf.length() == 0) return;
        Text t = new Text(buf.toString());
        t.getStyleClass().add("openui-md-text");
        if (styles.contains(InlineStyle.BOLD)) t.getStyleClass().add("openui-md-bold");
        if (styles.contains(InlineStyle.ITALIC)) t.getStyleClass().add("openui-md-italic");
        if (styles.contains(InlineStyle.STRIKE)) {
            t.getStyleClass().add("openui-md-strike");
            t.setStrikethrough(true);
        }
        out.add(t);
        buf.setLength(0);
    }

    private static boolean isEscapable(char ch) {
        return ch == '\\' || ch == '*' || ch == '_' || ch == '`' || ch == '[' || ch == ']' || ch == '(' || ch == ')' || ch == '~' || ch == '|';
    }

    private static boolean isWordBoundaryBefore(String text, int idx) {
        if (idx <= 0) return true;
        return !Character.isLetterOrDigit(text.charAt(idx - 1));
    }

    private static boolean isWordBoundaryAfter(String text, int endExclusive) {
        if (endExclusive >= text.length()) return true;
        return !Character.isLetterOrDigit(text.charAt(endExclusive));
    }

    private static int findMatchingBracket(String text, int openIdx) {
        int depth = 0;
        boolean inCode = false;
        for (int i = openIdx; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < text.length()) {
                i++;
                continue;
            }
            if (ch == '`') {
                inCode = !inCode;
                continue;
            }
            if (inCode) continue;
            if (ch == '[') depth++;
            else if (ch == ']') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static int findMatchingParen(String text, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < text.length()) {
                i++;
                continue;
            }
            if (ch == '(') depth++;
            else if (ch == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static int matchCitation(String text, int openIdx) {
        int i = openIdx + 1;
        if (i >= text.length() || !Character.isDigit(text.charAt(i))) return -1;
        while (i < text.length() && Character.isDigit(text.charAt(i))) i++;
        if (i < text.length() && text.charAt(i) == ']') {
            // Do not treat [1](url) as a citation
            if (i + 1 < text.length() && text.charAt(i + 1) == '(') return -1;
            return i;
        }
        return -1;
    }

    private static int findClosingDelimiter(String text, int from, String delim) {
        boolean inCode = false;
        int len = delim.length();
        for (int i = from; i <= text.length() - len; i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < text.length()) {
                i++;
                continue;
            }
            if (ch == '`') {
                inCode = !inCode;
                continue;
            }
            if (inCode) continue;
            if (text.startsWith(delim, i)) {
                // Handle triple closing *** or ___ when an inner *italic* ends right at the closing **bold**
                if (len == 2 && delim.charAt(0) == delim.charAt(1)
                        && i + 2 < text.length() && text.charAt(i + 2) == delim.charAt(0)) {
                    char c = delim.charAt(0);
                    int singleCount = 0;
                    for (int j = from; j < i; j++) {
                        if (text.charAt(j) == '\\' && j + 1 < i) { j++; continue; }
                        if (text.charAt(j) == c) singleCount++;
                    }
                    if (singleCount % 2 == 1) {
                        i++;
                    }
                }
                if ("__".equals(delim) && !isWordBoundaryAfter(text, i + len)) continue;
                return i;
            }
        }
        return -1;
    }

    private static int findSingleClosingDelimiter(String text, int from, char delim) {
        boolean inCode = false;
        int n = text.length();
        for (int i = from; i < n; i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < n) {
                i++;
                continue;
            }
            if (ch == '`') {
                inCode = !inCode;
                continue;
            }
            if (inCode) continue;
            if (ch == delim) {
                // Skip double delimiter (** or __) when scanning for single italic delimiter
                if (i + 1 < n && text.charAt(i + 1) == delim) {
                    int doubleEnd = findClosingDelimiter(text, i + 2, "" + delim + delim);
                    if (doubleEnd > i + 2) {
                        i = doubleEnd + 1;
                        continue;
                    }
                    i++;
                    continue;
                }
                if (delim == '_' && !isWordBoundaryAfter(text, i + 1)) continue;
                return i;
            }
        }
        return -1;
    }
}
