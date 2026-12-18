package dev.openuifx.components.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** A lexical highlighter, tolerant of incomplete strings and comments during streaming. */
final class CodeTokenizer {
    record Token(String kind, String text) {}

    private static final Set<String> KEYWORDS = Set.of(("""
            abstract as async await boolean break byte case catch char class const continue default do double else
            enum export extends false final finally float for from function if implements import in instanceof int
            interface is let long native new null package private protected public return short static super switch
            this throw throws true try type var void while yield val fun object data when override suspend internal
            def and or not elif except pass lambda with raise print range global nonlocal then fi done echo local
            esac until select insert into update delete create table where join on order by group having limit
            values distinct left right inner outer asc desc set primary key count sum go func struct map chan
            defer fallthrough goto nil fn mut pub impl mod use match self trait move loop unsafe ref
            typeof undefined string number readonly namespace keyof satisfies
            """).trim().split("\\s+"));
    private static final Pattern NUMBER = Pattern.compile(
            "0[xX][\\da-fA-F_]+|0[bB][01_]+|[0-9][0-9_]*(?:\\.[0-9_]+)?(?:[eE][+-]?[0-9]+)?");

    static List<Token> tokenize(String language, String source) {
        String lang = language.toLowerCase(Locale.ROOT);
        boolean markup = lang.equals("html") || lang.equals("xml");
        boolean css = lang.equals("css");
        boolean sql = lang.equals("sql");
        boolean hash = switch (lang) {
            case "python", "py", "bash", "sh", "shell", "zsh" -> true;
            default -> false;
        };
        List<Token> result = new ArrayList<>();
        var number = NUMBER.matcher(source);
        int length = source.length();
        int plain = 0;
        for (int i = 0; i < length;) {
            int start = i;
            char c = source.charAt(i++);
            String kind;
            if (markup && source.startsWith("<!--", start)) {
                i = through(source, start + 4, "-->");
                kind = "comment";
            } else if (!hash && !markup && source.startsWith("/*", start)) {
                i = through(source, i + 1, "*/");
                kind = "comment";
            } else if ((hash && c == '#') || (sql && source.startsWith("--", start))
                    || (!hash && !markup && !css && !sql && source.startsWith("//", start))) {
                int newline = source.indexOf('\n', i);
                i = newline < 0 ? length : newline;
                kind = "comment";
            } else if (c == '"' || c == '\'' || c == '`') {
                while (i < length) {
                    char next = source.charAt(i++);
                    if (next == c) break;
                    if (next == '\\' && i < length) i++;
                }
                kind = "string";
            } else if (Character.isDigit(c) && number.region(start, length).lookingAt()) {
                i = number.end();
                kind = "number";
            } else if (Character.isJavaIdentifierStart(c)) {
                while (i < length && Character.isJavaIdentifierPart(source.charAt(i))) i++;
                if (markup) {
                    if (start == 0 || (source.charAt(start - 1) != '<' && !source.startsWith("</", start - 2))) continue;
                } else if (css) {
                    if (i == length || source.charAt(i) != ':') continue;
                } else {
                    String word = source.substring(start, i);
                    if (!KEYWORDS.contains(word.toLowerCase(Locale.ROOT)) && !word.equals("None")) continue;
                }
                kind = "keyword";
            } else if ("{}[]();:,.=+-*/%<>!&|^~?@#".indexOf(c) >= 0) {
                kind = "punctuation";
            } else continue;
            if (plain < start) result.add(new Token("plain", source.substring(plain, start)));
            result.add(new Token(kind, source.substring(start, i)));
            plain = i;
        }
        if (plain < length) result.add(new Token("plain", source.substring(plain)));
        return result;
    }

    private static int through(String source, int start, String delimiter) {
        int end = source.indexOf(delimiter, start);
        return end < 0 ? source.length() : end + delimiter.length();
    }
}
