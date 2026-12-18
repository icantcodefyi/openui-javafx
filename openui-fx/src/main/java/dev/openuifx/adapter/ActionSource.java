package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.TreeSet;

import static dev.openuifx.adapter.LangSyntax.Token.*;

/** Action plans lose source locations and may omit steps during error recovery. */
final class ActionSource {
    private static final class Frame {
        final LangSyntax.Token close;
        final int call;
        boolean invalid;

        Frame(LangSyntax.Token close, int call, boolean invalid) {
            this.close = close;
            this.call = call;
            this.invalid = invalid;
        }
    }

    // Make a probe program in which only malformed calls send a unique marker.
    // Evaluation resolves references and conditionals without executing any steps.
    // The probe is the prepared program (§1.2), so tokens outside it, in prose or in an
    // openui-js script, cannot open or close a call.
    static String probe(String text, Meta meta, String marker) {
        if (!text.contains("@") && !text.contains("Action")) return null;
        String source = LangInternals.preprocess(text);
        var unknown = new HashSet<String>();
        for (var error : meta.getErrors()) {
            if (error.getCode() == OpenUIErrorCode.UnknownFunction) unknown.add(error.getComponent());
        }

        // The lexer records offsets for type names but not BuiltinCall tokens.
        // Mask '@' with a single uppercase letter so offsets stay in source units.
        var tokens = LangSyntax.tokenize(source.replace('@', 'Z'));
        var stack = new ArrayDeque<Frame>();
        var invalid = new TreeSet<Integer>();
        int previous = -1;
        for (int i = 0; i < tokens.size(); i++) {
            LangSyntax.Token kind = tokens.kind(i);
            if (kind == Newline || kind == EOF) continue;
            LangSyntax.Token before = previous < 0 ? null : tokens.kind(previous);
            int call = -1;
            boolean bad = false;
            if (before == Type) {
                int start = tokens.start(previous);
                if (source.charAt(start) == '@') {
                    call = start;
                    bad = unknown.contains(tokens.text(previous).substring(1));
                    if (kind != LParen) invalid.add(start);
                } else if (tokens.text(previous).equals("Action")) call = start;
            }
            switch (kind) {
                case LParen -> stack.push(new Frame(RParen, call, bad));
                case LBrack -> stack.push(new Frame(RBrack, -1, false));
                case LBrace -> stack.push(new Frame(RBrace, -1, false));
                case RParen, RBrack, RBrace, Comma -> {
                    if (stack.isEmpty()) break;
                    var frame = stack.peek();
                    // §1.5 ignores a trailing comma, so only a closing bracket may follow one.
                    frame.invalid |= dangling(before) && !(before == Comma && kind != Comma);
                    if (kind == Comma) break;
                    stack.pop();
                    if (frame.invalid || frame.close != kind) {
                        if (frame.call >= 0) invalid.add(frame.call);
                        if (!stack.isEmpty()) stack.peek().invalid = true;
                    }
                }
                default -> {}
            }
            previous = i;
        }
        if (previous >= 0 && tokens.kind(previous) == Type && source.charAt(tokens.start(previous)) == '@')
            invalid.add(tokens.start(previous));
        for (var frame : stack) if (frame.call >= 0) invalid.add(frame.call);
        if (invalid.isEmpty()) return null;

        var probe = new StringBuilder(source);
        for (int start : invalid.descendingSet()) {
            int end = start + 1;
            while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) end++;
            while (end < source.length() && Character.isWhitespace(source.charAt(end))) end++;
            boolean arguments = end < source.length() && source.charAt(end) == '(';
            probe.replace(start, arguments ? end + 1 : end,
                    "@ToAssistant(\"" + marker + "\"" + (arguments ? "," : ")"));
        }
        return probe.toString();
    }

    private static boolean dangling(LangSyntax.Token kind) {
        return switch (kind) {
            case Comma, Colon, Dot, Plus, Minus, Star, Slash, Percent, EqEq, NotEq, Greater,
                    Less, GreaterEq, LessEq, And, Or, Not, Question, Equals -> true;
            default -> false;
        };
    }
}
