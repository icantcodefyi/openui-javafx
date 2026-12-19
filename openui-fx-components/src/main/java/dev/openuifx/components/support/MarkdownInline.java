package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The inline level of {@link MarkdownBuilder}: emphasis, code spans, links, images, autolinks and
 * citations inside one block, built as JavaFX text runs and hyperlinks.
 */
final class MarkdownInline {

    /** A CommonMark autolink inside {@code <>}: an absolute URI or an email address. */
    private static final Pattern ANGLE_AUTOLINK = Pattern.compile(
            "<([A-Za-z][A-Za-z0-9+.-]{1,31}:[^\\s<>\\x00-\\x20]*|[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*)>");
    /** A GFM extended email autolink. */
    private static final Pattern EMAIL_AUTOLINK = Pattern.compile("[A-Za-z0-9._+-]+@[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+");

    private enum InlineStyle { BOLD, ITALIC, STRIKE }

    private MarkdownInline() {}

    static TextFlow buildInlineFlow(String text, AtomicReference<RenderContext> ctxRef, boolean gfm) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("openui-textflow");
        flow.getChildren().setAll(inlineRuns(text, ctxRef, gfm));
        return flow;
    }

    /**
     * The inline runs of {@code text}: links act through {@code ref}, and images load through its
     * {@code images} when it is a {@link MarkdownBuilder.ContextRef}.
     */
    static List<Node> inlineRuns(String text, AtomicReference<RenderContext> ref, boolean gfm) {
        List<Node> out = new ArrayList<>();
        if (text != null && !text.isEmpty()) parseInline(text, EnumSet.noneOf(InlineStyle.class), out, ref, gfm);
        return out;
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
                int run = runLength(text, i, n);
                int end = codeSpanEnd(text, i, n);
                if (end > 0) sb.append(codeSpanContent(text, i + run, end - run));
                else sb.append(text, i, i + run);
                i = end > 0 ? end : i + run;
                continue;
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

            // Inline code: a backtick string up to the next one of the same length, verbatim.
            // A string with no match is literal text, all of it.
            if (ch == '`') {
                int run = runLength(text, i, n);
                int end = codeSpanEnd(text, i, n);
                if (end < 0) {
                    buf.append(text, i, i + run);
                    i += run;
                    continue;
                }
                flushStyledText(buf, styles, out);
                Label code = new Label(codeSpanContent(text, i + run, end - run));
                code.getStyleClass().add("openui-md-inline-code");
                out.add(code);
                i = end;
                continue;
            }

            // Images ![alt](url), links [label](url) and citations [n]
            boolean image = ch == '!' && text.startsWith("![", i);
            if (image || ch == '[') {
                int open = image ? i + 1 : i;
                int labelClose = findMatchingBracket(text, open);
                if (labelClose > i + 1 && labelClose + 1 < n && text.charAt(labelClose + 1) == '(') {
                    int urlClose = findMatchingParen(text, labelClose + 1);
                    if (urlClose > labelClose + 1) {
                        flushStyledText(buf, styles, out);
                        String rawLabel = text.substring(open + 1, labelClose);
                        String linkUrl = text.substring(labelClose + 2, urlClose).trim();
                        out.add(image ? buildInlineImage(stripInlineSyntax(rawLabel, gfm), linkUrl,
                                ctxRef instanceof MarkdownBuilder.ContextRef ref ? ref.images : ctxRef.get())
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
                    parseInline(text.substring(i + 3, end), with(styles, InlineStyle.BOLD, InlineStyle.ITALIC), out, ctxRef, gfm);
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
                    parseInline(text.substring(i + 2, end), with(styles, InlineStyle.BOLD), out, ctxRef, gfm);
                    i = end + 2;
                    continue;
                }
            }

            // Strikethrough ~~...~~ (GFM with singleTilde off, so a lone ~ stays text)
            if (gfm && text.startsWith("~~", i)) {
                int end = findClosingDelimiter(text, i + 2, "~~");
                if (end > i + 2) {
                    flushStyledText(buf, styles, out);
                    parseInline(text.substring(i + 2, end), with(styles, InlineStyle.STRIKE), out, ctxRef, gfm);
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
                    parseInline(text.substring(i + 1, end), with(styles, InlineStyle.ITALIC), out, ctxRef, gfm);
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

    private static EnumSet<InlineStyle> with(EnumSet<InlineStyle> styles, InlineStyle... added) {
        EnumSet<InlineStyle> next = EnumSet.copyOf(styles);
        next.addAll(List.of(added));
        return next;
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

    private static Label buildInlineImage(String alt, String url, RenderContext ctx) {
        Label label = new Label(alt);
        label.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
        label.setAccessibleText(alt);
        // The closing parenthesis has arrived, so the URL is whole even while the reply streams.
        Image image = ctx == null ? null : ComponentSupport.loadWholeImageAsync(url, ctx);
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
        for (int i = openIdx; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < text.length()) {
                i++;
                continue;
            }
            if (ch == '`') {
                i = skipBackticks(text, i) - 1;
                continue;
            }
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

    static int runLength(String text, int i, int limit) {
        char ch = text.charAt(i);
        int end = i;
        while (end < limit && text.charAt(end) == ch) end++;
        return end - i;
    }

    /**
     * The end of the code span whose backtick string starts at {@code i}, past its closing string,
     * or -1. As in CommonMark, the closing string is the next one of exactly the same length.
     */
    static int codeSpanEnd(String text, int i, int limit) {
        int run = runLength(text, i, limit);
        int j = i + run;
        while (j < limit) {
            int k = text.indexOf('`', j);
            if (k < 0 || k >= limit) return -1;
            int close = runLength(text, k, limit);
            if (close == run) return k + close;
            j = k + close;
        }
        return -1;
    }

    /** Code span content: line endings become spaces, and one space is stripped from each side. */
    private static String codeSpanContent(String text, int start, int end) {
        String content = text.substring(start, end).replace('\n', ' ');
        if (content.length() >= 2 && content.charAt(0) == ' ' && content.charAt(content.length() - 1) == ' '
                && !content.isBlank()) {
            content = content.substring(1, content.length() - 1);
        }
        return content;
    }

    /** The index after the code span or the unmatched backtick string that starts at {@code i}. */
    private static int skipBackticks(String text, int i) {
        int end = codeSpanEnd(text, i, text.length());
        return end > 0 ? end : i + runLength(text, i, text.length());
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
        int len = delim.length();
        for (int i = from; i <= text.length() - len; i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < text.length()) {
                i++;
                continue;
            }
            if (ch == '`') {
                i = skipBackticks(text, i) - 1;
                continue;
            }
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
        int n = text.length();
        for (int i = from; i < n; i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < n) {
                i++;
                continue;
            }
            if (ch == '`') {
                i = skipBackticks(text, i) - 1;
                continue;
            }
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
