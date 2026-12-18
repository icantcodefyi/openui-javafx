package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JavaFX Markdown renderer (no WebView). Supports headings, paragraphs,
 * nested inline bold/italic/code/links/autolinks/citations, nested bullet and
 * numbered lists, blockquotes, horizontal rules, and fenced code blocks.
 * With GFM on, the default, it also renders what {@code remark-gfm} adds: pipe tables,
 * {@code ~~strikethrough~~}, task list items and bare URL, {@code www.} and email autolinks.
 * Hyperlinks route activation (mouse click, Space, Enter) through {@link RenderContext#openUrl}
 * subject to {@link RenderContext#allowsUrl}.
 */
public final class MarkdownBuilder {

    private static final String PROP_STATE = "openui.markdown.state";

    private static final Pattern RULE_PATTERN = Pattern.compile("^(-{3,}|\\*{3,}|_{3,})$");
    private static final Pattern LIST_LINE_PATTERN = Pattern.compile("^([ \\t]*)([-*+]|(\\d+)\\.)\\s+(.*)$");
    /** A GFM task list marker: {@code [ ]}, {@code [x]} or {@code [X]}, whitespace, then content. */
    private static final Pattern TASK_PATTERN = Pattern.compile("^\\[([ \\txX])][ \\t]+(?=\\S)");
    private static final Pattern TABLE_SEP_CELL = Pattern.compile("^:?-{3,}:?$");
    /** A CommonMark autolink inside {@code <>}: an absolute URI or an email address. */
    private static final Pattern ANGLE_AUTOLINK = Pattern.compile(
            "<([A-Za-z][A-Za-z0-9+.-]{1,31}:[^\\s<>\\x00-\\x20]*|[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*)>");
    /** A GFM extended email autolink. */
    private static final Pattern EMAIL_AUTOLINK = Pattern.compile("[A-Za-z0-9._+-]+@[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+");

    private enum InlineStyle { BOLD, ITALIC, STRIKE }

    private MarkdownBuilder() {}

    public static VBox create(String markdown) {
        return create(markdown, null);
    }

    public static VBox create(String markdown, RenderContext ctx) {
        return create(markdown, ctx, true);
    }

    /**
     * Makes a box that renders {@code markdown}, with or without the GitHub Flavored Markdown
     * extensions. react-ui renders {@code TextContent} and inline Markdown with {@code remark-gfm},
     * and {@code MarkDownRenderer}, {@code Callout} and {@code Steps} as plain CommonMark, where
     * tables, {@code ~~strikethrough~~}, task list items and bare URLs stay text.
     *
     * @param markdown the source, or null for none
     * @param ctx      the render context links open through, or null
     * @param gfm      {@code true} for GitHub Flavored Markdown, {@code false} for CommonMark
     * @return the box, which {@link #update} keeps current
     */
    public static VBox create(String markdown, RenderContext ctx, boolean gfm) {
        VBox box = new VBox(6);
        box.getStyleClass().add("openui-markdown");
        state(box).gfm = gfm;
        update(box, markdown, ctx);
        return box;
    }

    public static void update(VBox container, String markdown) {
        MarkdownState state = state(container);
        state.update(container, markdown, state.context);
    }

    public static void update(VBox container, String markdown, RenderContext ctx) {
        state(container).update(container, markdown, ctx);
    }

    /**
     * Turns a single newline inside a paragraph into a line break, as {@code remark-breaks} does
     * for react-ui's {@code TextContent}. Off by default, where the lines join with a space as in
     * CommonMark.
     *
     * @param container a box made by {@link #create}
     * @param breaks    {@code true} to break lines
     */
    public static void setLineBreaks(VBox container, boolean breaks) {
        MarkdownState state = state(container);
        if (state.breaks == breaks) return;
        state.breaks = breaks;
        if (state.previous == null) return;
        String source = state.previous;
        // Rebuild every paragraph.
        state.previous = null;
        container.getChildren().clear();
        state.blocks.clear();
        state.update(container, source, state.context);
    }

    /**
     * Turns the GitHub Flavored Markdown extensions on or off, see {@link #create(String, RenderContext, boolean)}.
     *
     * @param container a box made by {@link #create}
     * @param gfm       {@code true} for GitHub Flavored Markdown, {@code false} for CommonMark
     */
    public static void setGfm(VBox container, boolean gfm) {
        MarkdownState state = state(container);
        if (state.gfm == gfm) return;
        state.gfm = gfm;
        if (state.previous == null) return;
        String source = state.previous;
        state.previous = null;
        container.getChildren().clear();
        state.blocks.clear();
        state.update(container, source, state.context);
    }

    private static MarkdownState state(VBox container) {
        return (MarkdownState) container.getProperties().computeIfAbsent(PROP_STATE, k -> new MarkdownState());
    }

    // ── Block parser ─────────────────────────────────────────────────────────

    private enum Kind { BLANK, CODE, RULE, HEADING, TABLE, QUOTE, LIST, PARAGRAPH }

    // Offsets in the normalized document, excluding the newline after the block.
    private record Block(Kind kind, int start, int end) {
        boolean matches(String source, Block old, String previous) {
            int length = end - start;
            return kind == old.kind && length == old.end - old.start
                    && source.regionMatches(start, previous, old.start, length);
        }
    }

    private static final class MarkdownState {
        final AtomicReference<RenderContext> ctxRef = new AtomicReference<>();
        // Each entry describes the child at the same index. Leave retained children attached.
        final List<Block> blocks = new ArrayList<>();
        String previous;
        RenderContext context;
        boolean blocked;
        boolean breaks;
        boolean gfm = true;

        void update(VBox box, String markdown, RenderContext ctx) {
            context = ctx;
            // Extracted URLs no longer share the source string's truncation identity.
            boolean wasBlocked = blocked;
            boolean truncated = ctx != null && ctx.isTruncated(markdown);
            blocked = truncated || (ctx != null && ctx.isStreaming());
            ctxRef.set(truncated ? null : ctx);
            String source = markdown == null ? "" : markdown.replace("\r\n", "\n");
            boolean refreshImages = wasBlocked != blocked && source.contains("![");
            if (!refreshImages && source.equals(previous)) return;

            var children = box.getChildren();
            if (children.size() != blocks.size()) {
                children.clear();
                blocks.clear();
            }
            int index = refreshImages ? 0 : restartIndex(source);
            int offset = index == 0 ? 0 : blocks.get(index).start;
            List<Node> additions = new ArrayList<>();
            String[] lines = source.isBlank() ? new String[0] : source.substring(offset).split("\n", -1);
            for (int i = 0; i < lines.length; ) {
                Kind kind = kindAt(lines, i, gfm);
                int next = blockEnd(lines, i, kind, gfm);
                int start = offset;
                for (int j = i; j < next; j++) offset += lines[j].length() + 1;
                if (kind != Kind.BLANK) {
                    Block block = new Block(kind, start, offset - 1);
                    if (index == blocks.size()) {
                        additions.add(renderBlock(lines, i, next, kind, ctxRef, breaks, gfm));
                        blocks.add(block);
                    } else {
                        Block old = blocks.set(index, block);
                        if (!block.matches(source, old, previous)
                                || (refreshImages && source.substring(start, block.end()).contains("!["))) {
                            children.set(index, renderBlock(lines, i, next, kind, ctxRef, breaks, gfm));
                        }
                    }
                    index++;
                }
                i = next;
            }
            if (index < blocks.size()) {
                blocks.subList(index, blocks.size()).clear();
                children.remove(index, children.size());
            }
            if (!additions.isEmpty()) children.addAll(additions);
            previous = source;
        }

        private int restartIndex(String source) {
            if (previous == null || blocks.isEmpty() || !source.startsWith(previous)) return 0;
            // Appending can change the last line and, via table lookahead, the line
            // before it. Include the preceding block too in case they merge into it.
            // A blank line between blocks stops both lookahead and continuation.
            int last = blocks.size() - 1;
            int index = last;
            while (index > 0 && last - index < 2
                    && blocks.get(index - 1).end + 1 == blocks.get(index).start) {
                index--;
            }
            return index;
        }
    }

    private static Kind kindAt(String[] lines, int i, boolean gfm) {
        String trimmed = lines[i].trim();
        if (trimmed.isEmpty()) return Kind.BLANK;
        if (trimmed.startsWith("```")) return Kind.CODE;
        if (RULE_PATTERN.matcher(trimmed).matches()) return Kind.RULE;
        if (headingLevel(trimmed) > 0) return Kind.HEADING;
        if (gfm && i + 1 < lines.length && isTableHeader(lines[i], lines[i + 1])) return Kind.TABLE;
        if (trimmed.startsWith(">")) return Kind.QUOTE;
        if (LIST_LINE_PATTERN.matcher(lines[i]).matches()) return Kind.LIST;
        return Kind.PARAGRAPH;
    }

    private static int headingLevel(String trimmed) {
        int level = 0;
        while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') level++;
        return level < trimmed.length() && trimmed.charAt(level) == ' ' ? level : 0;
    }

    private static int blockEnd(String[] lines, int start, Kind kind, boolean gfm) {
        int i = start + 1;
        switch (kind) {
            case CODE -> {
                while (i < lines.length && !lines[i].trim().startsWith("```")) i++;
                if (i < lines.length) i++;
            }
            case TABLE -> {
                i++; // Separator
                while (i < lines.length && lines[i].contains("|")) i++;
            }
            case QUOTE -> {
                while (i < lines.length && lines[i].trim().startsWith(">")) i++;
            }
            case LIST -> {
                while (i < lines.length && LIST_LINE_PATTERN.matcher(lines[i]).matches()) i++;
            }
            case PARAGRAPH -> {
                while (i < lines.length && kindAt(lines, i, gfm) == Kind.PARAGRAPH) i++;
            }
        }
        return i;
    }

    private static Node renderBlock(String[] lines, int start, int end, Kind kind,
                                    AtomicReference<RenderContext> ctxRef, boolean breaks, boolean gfm) {
        String trimmed = lines[start].trim();
        return switch (kind) {
            case CODE -> {
                StringBuilder code = new StringBuilder();
                for (int i = start + 1; i < end && !lines[i].trim().startsWith("```"); i++) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                }
                yield buildCodeSnippet(trimmed.substring(3).trim(), code.toString());
            }
            case RULE -> {
                Separator sep = new Separator();
                sep.getStyleClass().add("openui-separator");
                AccessibilitySupport.markDecorative(sep);
                yield sep;
            }
            case HEADING -> {
                int level = headingLevel(trimmed);
                String text = trimmed.substring(level + 1).trim();
                TextFlow tf = buildInlineFlow(text, ctxRef, gfm);
                tf.getStyleClass().addAll("openui-md-heading", "openui-md-h" + Math.min(level, 4));
                AccessibilitySupport.markHeading(tf, stripInlineSyntax(text, gfm), level);
                yield tf;
            }
            case TABLE -> {
                List<String> headers = splitTableRow(lines[start]);
                List<Pos> alignments = parseTableAlignments(lines[start + 1], headers.size());
                List<List<String>> rows = new ArrayList<>();
                for (int i = start + 2; i < end; i++) rows.add(splitTableRow(lines[i]));
                yield buildMarkdownTable(headers, alignments, rows, ctxRef);
            }
            case QUOTE -> {
                StringBuilder q = new StringBuilder();
                for (int i = start; i < end; i++) {
                    if (q.length() > 0) q.append('\n');
                    q.append(lines[i].trim().substring(1).trim());
                }
                VBox quoteBox = new VBox(4, buildInlineFlow(q.toString(), ctxRef, gfm));
                quoteBox.getStyleClass().add("openui-md-blockquote");
                quoteBox.setAccessibleRoleDescription("quote");
                yield quoteBox;
            }
            case LIST -> buildList(lines, start, end, ctxRef, gfm);
            case PARAGRAPH -> {
                StringBuilder para = new StringBuilder(trimmed);
                for (int i = start + 1; i < end; i++) para.append(breaks ? '\n' : ' ').append(lines[i].trim());
                TextFlow tf = buildInlineFlow(para.toString(), ctxRef, gfm);
                tf.getStyleClass().add("openui-md-paragraph");
                yield tf;
            }
            case BLANK -> throw new IllegalArgumentException("Blank lines have no node");
        };
    }

    private static VBox buildList(String[] lines, int start, int end, AtomicReference<RenderContext> ctxRef, boolean gfm) {
        VBox listBox = new VBox(4);
        listBox.getStyleClass().add("openui-md-list");
        Map<Integer, Integer> orderedCounters = new HashMap<>();
        for (int i = start; i < end; i++) {
            Matcher lm = LIST_LINE_PATTERN.matcher(lines[i]);
            if (!lm.matches()) throw new IllegalArgumentException("Expected a list item");
            int depth = Math.min(6, countIndentSpaces(lm.group(1)) / 2);
            orderedCounters.keySet().removeIf(d -> d > depth);
            String markerText;
            if (lm.group(3) != null) {
                markerText = orderedCounters.merge(depth, 1, Integer::sum) + ".";
            } else {
                orderedCounters.remove(depth);
                markerText = switch (depth) {
                    case 0 -> "\u2022";
                    case 1 -> "\u25E6";
                    default -> "\u25AA";
                };
            }
            listBox.getChildren().add(buildListRow(markerText, lm.group(4), depth, ctxRef, gfm));
        }
        return listBox;
    }

    private static int countIndentSpaces(String ws) {
        if (ws == null) return 0;
        int n = 0;
        for (int i = 0; i < ws.length(); i++) {
            n += (ws.charAt(i) == '\t') ? 2 : 1;
        }
        return n;
    }

    private static HBox buildListRow(String bullet, String itemText, int depth, AtomicReference<RenderContext> ctxRef,
                                     boolean gfm) {
        Label marker = new Label(bullet);
        marker.getStyleClass().add("openui-md-bullet");
        marker.setMinWidth(18);
        marker.setFocusTraversable(false);
        if ("\u2022".equals(bullet) || "\u25E6".equals(bullet) || "\u25AA".equals(bullet)) {
            marker.setAccessibleText("");
        }
        // TextContent parses GFM upstream, where a task item keeps its bullet and gains a disabled checkbox.
        Matcher task = TASK_PATTERN.matcher(itemText);
        CheckBox box = null;
        if (gfm && task.find()) {
            itemText = itemText.substring(task.end());
            box = new CheckBox();
            box.setSelected(!task.group(1).isBlank());
            box.setDisable(true);
            box.setFocusTraversable(false);
            box.getStyleClass().add("openui-md-task");
            box.setAccessibleText(stripInlineSyntax(itemText, true));
        }
        TextFlow content = buildInlineFlow(itemText, ctxRef, gfm);
        content.getStyleClass().add("openui-md-list-item");
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox row = box == null ? new HBox(6, marker, content) : new HBox(6, marker, box, content);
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

    private static SidewaysScroller buildMarkdownTable(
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
            String hdrPlain = stripInlineSyntax(headers.get(c), true);
            Label hdr = new Label(hdrPlain);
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
                TextFlow cellFlow = buildInlineFlow(cellMd, ctxRef, true);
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
        return new SidewaysScroller(grid);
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
        return buildInlineFlow(text, new AtomicReference<>(ctx), true);
    }

    private static TextFlow buildInlineFlow(String text, AtomicReference<RenderContext> ctxRef, boolean gfm) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("openui-textflow");
        if (text == null || text.isEmpty()) return flow;
        List<Node> out = new ArrayList<>();
        parseInline(text, EnumSet.noneOf(InlineStyle.class), out, ctxRef, gfm);
        flow.getChildren().setAll(out);
        return flow;
    }

    static String stripInlineSyntax(String text) {
        return stripInlineSyntax(text, true);
    }

    static String stripInlineSyntax(String text, boolean gfm) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        stripInlineRecursive(text, sb, gfm);
        return sb.toString().trim();
    }

    private static void stripInlineRecursive(String text, StringBuilder sb, boolean gfm) {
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
            boolean image = ch == '!' && text.startsWith("![", i);
            if (image || ch == '[') {
                int open = image ? i + 1 : i;
                int linkClose = findMatchingBracket(text, open);
                if (linkClose > i + 1 && linkClose + 1 < n && text.charAt(linkClose + 1) == '(') {
                    int urlClose = findMatchingParen(text, linkClose + 1);
                    if (urlClose > linkClose + 2) {
                        stripInlineRecursive(text.substring(open + 1, linkClose), sb, gfm);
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
                    stripInlineRecursive(text.substring(i + 3, end), sb, gfm);
                    i = end + 3;
                    continue;
                }
            }
            if (text.startsWith("**", i) || (text.startsWith("__", i) && isWordBoundaryBefore(text, i))) {
                String delim = text.substring(i, i + 2);
                int end = findClosingDelimiter(text, i + 2, delim);
                if (end > i + 2) {
                    stripInlineRecursive(text.substring(i + 2, end), sb, gfm);
                    i = end + 2;
                    continue;
                }
            }
            if (ch == '<') {
                Matcher auto = ANGLE_AUTOLINK.matcher(text).region(i, n);
                if (auto.lookingAt()) {
                    sb.append(auto.group(1));
                    i = auto.end();
                    continue;
                }
            }
            if (gfm && text.startsWith("~~", i)) {
                int end = findClosingDelimiter(text, i + 2, "~~");
                if (end > i + 2) {
                    stripInlineRecursive(text.substring(i + 2, end), sb, gfm);
                    i = end + 2;
                    continue;
                }
            }
            if ((ch == '*' && (i + 1 >= n || text.charAt(i + 1) != '*'))
                    || (ch == '_' && isWordBoundaryBefore(text, i) && (i + 1 >= n || text.charAt(i + 1) != '_'))) {
                int end = findSingleClosingDelimiter(text, i + 1, ch);
                if (end > i + 1) {
                    stripInlineRecursive(text.substring(i + 1, end), sb, gfm);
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
            AtomicReference<RenderContext> ctxRef,
            boolean gfm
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

            // Images ![alt](url), links [label](url) and citations [n]
            boolean image = ch == '!' && text.startsWith("![", i);
            if (image || ch == '[') {
                int open = image ? i + 1 : i;
                int labelClose = findMatchingBracket(text, open);
                if (labelClose > i + 1 && labelClose + 1 < n && text.charAt(labelClose + 1) == '(') {
                    int urlClose = findMatchingParen(text, labelClose + 1);
                    if (urlClose > linkUrlStart(labelClose)) {
                        flushStyledText(buf, styles, out);
                        String rawLabel = text.substring(open + 1, labelClose);
                        String linkUrl = text.substring(labelClose + 2, urlClose).trim();
                        out.add(image ? buildInlineImage(stripInlineSyntax(rawLabel, gfm), linkUrl, ctxRef.get())
                                : buildHyperlink(rawLabel, linkUrl, styles, ctxRef, gfm));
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

            // Autolink <https://example.com> or <name@example.com>, in CommonMark too
            if (ch == '<') {
                Matcher auto = ANGLE_AUTOLINK.matcher(text).region(i, n);
                if (auto.lookingAt()) {
                    flushStyledText(buf, styles, out);
                    String target = auto.group(1);
                    boolean email = target.indexOf('@') > 0 && target.indexOf(':') < 0;
                    out.add(buildAutolink(target, email ? "mailto:" + target : target, ctxRef));
                    i = auto.end();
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
                    parseInline(text.substring(i + 3, end), next, out, ctxRef, gfm);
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
                    parseInline(text.substring(i + 2, end), next, out, ctxRef, gfm);
                    i = end + 2;
                    continue;
                }
            }

            // Strikethrough ~~...~~ (GFM with singleTilde off, so a lone ~ stays text)
            if (gfm && text.startsWith("~~", i)) {
                int end = findClosingDelimiter(text, i + 2, "~~");
                if (end > i + 2) {
                    flushStyledText(buf, styles, out);
                    EnumSet<InlineStyle> next = EnumSet.copyOf(styles);
                    next.add(InlineStyle.STRIKE);
                    parseInline(text.substring(i + 2, end), next, out, ctxRef, gfm);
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
                    parseInline(text.substring(i + 1, end), next, out, ctxRef, gfm);
                    i = end + 1;
                    continue;
                }
            }

            // GFM extended autolinks: a bare URL, www. address or email address
            if (gfm) {
                int end = extendedAutolinkEnd(text, i);
                if (end > i) {
                    flushStyledText(buf, styles, out);
                    String target = text.substring(i, end);
                    String url = target.regionMatches(true, 0, "www.", 0, 4) ? "http://" + target
                            : target.indexOf(':') < 0 ? "mailto:" + target : target;
                    out.add(buildAutolink(target, url, ctxRef));
                    i = end;
                    continue;
                }
            }

            buf.append(ch);
            i++;
        }

        flushStyledText(buf, styles, out);
    }

    /**
     * The end of a GFM extended autolink starting at {@code i}, or {@code i} if none starts there. Like
     * {@code remark-gfm}, it starts a line, follows whitespace or one of {@code *_~(}, and leaves out
     * trailing punctuation and an unmatched closing parenthesis.
     */
    private static int extendedAutolinkEnd(String text, int i) {
        char before = i == 0 ? ' ' : text.charAt(i - 1);
        int n = text.length();
        if (Character.isWhitespace(before) || "*_~(".indexOf(before) >= 0) {
            int prefix = text.regionMatches(true, i, "https://", 0, 8) ? 8
                    : text.regionMatches(true, i, "http://", 0, 7) ? 7
                    : text.regionMatches(true, i, "www.", 0, 4) ? 4 : 0;
            if (prefix > 0) {
                int end = i + prefix;
                while (end < n && !Character.isWhitespace(text.charAt(end)) && text.charAt(end) != '<') end++;
                end = trimAutolink(text, i, end);
                int domainEnd = i + prefix;
                while (domainEnd < end && isDomainChar(text.charAt(domainEnd))) domainEnd++;
                return validDomain(text.substring(i + prefix, domainEnd), prefix == 4) ? end : i;
            }
        }
        if (Character.isLetterOrDigit(before) || ".+-_@".indexOf(before) >= 0) return i;
        Matcher email = EMAIL_AUTOLINK.matcher(text).region(i, n);
        if (!email.lookingAt()) return i;
        char last = text.charAt(email.end() - 1);
        return last == '-' || last == '_' ? i : email.end();
    }

    private static int trimAutolink(String text, int start, int end) {
        while (end > start) {
            char last = text.charAt(end - 1);
            if ("?!.,:*_~'\"".indexOf(last) >= 0) {
                end--;
            } else if (last == ')') {
                int open = 0, close = 0;
                for (int k = start; k < end; k++) {
                    if (text.charAt(k) == '(') open++;
                    else if (text.charAt(k) == ')') close++;
                }
                if (close <= open) break;
                end--;
            } else {
                break;
            }
        }
        return end;
    }

    private static boolean isDomainChar(char c) {
        return c < 128 && (Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.');
    }

    /** Segments of letters, digits, {@code -} and {@code _}, with no {@code _} in the last two. */
    private static boolean validDomain(String domain, boolean needsDot) {
        if (domain.isEmpty() || domain.startsWith(".") || domain.endsWith(".") || domain.contains("..")) return false;
        String[] parts = domain.split("\\.");
        if (needsDot && parts.length < 2) return false;
        for (int k = Math.max(0, parts.length - 2); k < parts.length; k++) {
            if (parts[k].indexOf('_') >= 0) return false;
        }
        return true;
    }

    private static Hyperlink buildAutolink(String label, String url, AtomicReference<RenderContext> ctxRef) {
        Hyperlink link = new Hyperlink(label);
        wireLink(link, label, url, ctxRef);
        return link;
    }

    private static int linkUrlStart(int labelClose) {
        return labelClose + 1;
    }

    private static Label buildInlineImage(String alt, String url, RenderContext ctx) {
        Label label = new Label(alt);
        label.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
        label.setAccessibleText(alt);
        Image image = ctx == null ? null : ComponentSupport.loadImageAsync(url, ctx);
        if (image != null) {
            ImageView view = new ImageView(image);
            view.setAccessibleText(alt);
            view.setPreserveRatio(true);
            view.setFitWidth(240);
            view.setFitHeight(160);
            label.setGraphic(view);
            label.contentDisplayProperty().bind(Bindings.when(
                    image.progressProperty().greaterThanOrEqualTo(1)
                            .and(image.errorProperty().not()).and(image.widthProperty().greaterThan(0)))
                    .then(ContentDisplay.GRAPHIC_ONLY).otherwise(ContentDisplay.TEXT_ONLY));
        }
        return label;
    }

    private static Hyperlink buildHyperlink(
            String rawLabel,
            String linkUrl,
            EnumSet<InlineStyle> outerStyles,
            AtomicReference<RenderContext> ctxRef,
            boolean gfm
    ) {
        String plainLabel = stripInlineSyntax(rawLabel, gfm);
        boolean hasNestedSyntax = !rawLabel.equals(plainLabel) || !outerStyles.isEmpty();

        Hyperlink link;
        if (hasNestedSyntax) {
            link = new Hyperlink();
            List<Node> innerNodes = new ArrayList<>();
            parseInline(rawLabel, EnumSet.copyOf(outerStyles), innerNodes, ctxRef, gfm);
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
        wireLink(link, plainLabel, linkUrl, ctxRef);
        return link;
    }

    private static void wireLink(Hyperlink link, String plainLabel, String linkUrl, AtomicReference<RenderContext> ctxRef) {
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
