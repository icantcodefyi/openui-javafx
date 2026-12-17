package dev.openuifx.components.matrix;

import javafx.scene.Node;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Declarative prop matrix. A fixture renders one component through a real OpenUI program,
 * building its positional call from the library schema. Each prop case lists values written
 * as OpenUI source and, for each value, a check on the native JavaFX result.
 *
 * <p>The same declaration drives two tests: a fresh render of every value, and an in-place
 * update from the first value to each other value that must keep the mounted node.
 */
final class Matrix {

    private Matrix() {}

    /** A check on the native result. {@code root} is the node mounted for the program's root. */
    @FunctionalInterface
    interface Check {
        void verify(Node root, Rig rig) throws Exception;
    }

    /** One value of a prop, as OpenUI source, with what the native control must show for it. */
    record Variant(String label, Map<String, String> args, Check check) {}

    /**
     * Every value of one prop. {@code rebuilds} marks props whose change needs a different
     * JavaFX control type; their update test checks the result but not node identity.
     */
    record Case(Fixture fixture, String prop, List<Variant> variants, boolean rebuilds, boolean initialOnly, String note) {
        String component() { return fixture.component; }
        boolean chat() { return fixture.chat; }
        String id() { return (fixture.chat ? "chat:" : "") + fixture.component + "." + prop; }
        String program(Variant v) { return fixture.program(v.args()); }
    }

    static String q(String text) {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + '"';
    }

    /** A component rendered as {@code root}, or wrapped in a parent that gives it meaning. */
    static final class Fixture {
        final String component;
        final boolean chat;
        final Map<String, String> args = new LinkedHashMap<>();
        UnaryOperator<String> wrap = call -> call;
        String extra = "";
        final List<Prop> props = new ArrayList<>();

        Fixture(String component, boolean chat) {
            this.component = component;
            this.chat = chat;
        }

        Spec.Component spec() {
            Spec.Component c = chat ? Spec.CHAT.get(component) : Spec.STANDARD.get(component);
            return Objects.requireNonNull(c, () -> "Not in the library: " + component);
        }

        Fixture arg(String prop, String source) {
            requireProp(prop);
            args.put(prop, source);
            return this;
        }

        Fixture wrap(UnaryOperator<String> wrapper) {
            wrap = wrapper;
            return this;
        }

        /** Extra statements after the root, e.g. state declarations or referenced children. */
        Fixture extra(String statements) {
            extra = statements;
            return this;
        }

        String call(Map<String, String> overrides) {
            List<String> values = new ArrayList<>();
            for (Spec.Prop p : spec().topLevel()) {
                String v = overrides.containsKey(p.name()) ? overrides.get(p.name()) : args.get(p.name());
                values.add(v == null ? "null" : v);
            }
            int end = values.size();
            while (end > 0 && values.get(end - 1).equals("null")) end--;
            return component + "(" + String.join(", ", values.subList(0, end)) + ")";
        }

        String program(Map<String, String> overrides) {
            String root = "root = " + wrap.apply(call(overrides));
            return extra.isBlank() ? root + "\n" : root + "\n" + extra.strip() + "\n";
        }

        String program() { return program(Map.of()); }

        List<Case> cases() { return props.stream().map(Prop::build).toList(); }

        Prop prop(String name) {
            requireProp(name);
            return new Prop(this, name);
        }

        /** One case per enum value from the schema, so no value can be left out. */
        Prop enums(String name, Function<String, Check> check) {
            Prop p = prop(name);
            Spec.Prop sp = spec().props().stream().filter(x -> x.name().equals(name)).findFirst().orElseThrow();
            if (sp.enums().isEmpty()) throw new IllegalArgumentException(component + "." + name + " has no enum");
            for (String value : sp.enums()) p.is(q(value), check.apply(value));
            return p;
        }

        private void requireProp(String name) {
            String top = name.contains("[") || name.contains(".") ? name.split("[\\[.]")[0] : name;
            if (spec().props().stream().noneMatch(p -> p.name().equals(top))) {
                throw new IllegalArgumentException(component + " has no prop " + name);
            }
        }
    }

    /** Builder for one prop's case; add values with {@link #is}. */
    static final class Prop {
        private record Raw(String label, String source, Check check) {}

        private final Fixture fixture;
        private final String name;
        private final List<Raw> values = new ArrayList<>();
        private final Map<String, String> with = new LinkedHashMap<>();
        private String target;
        private boolean rebuilds;
        private boolean initialOnly;
        private String note = "";

        Prop(Fixture fixture, String name) {
            this.fixture = fixture;
            this.name = name;
            this.target = name;
            fixture.props.add(this);
        }

        /** Other args every value of this case needs, e.g. a row direction for justify. */
        Prop with(String prop, String source) {
            with.put(prop, source);
            return this;
        }

        /** For a nested field such as {@code rows[].left}, the top-level arg each value replaces. */
        Prop via(String topLevelProp) {
            target = topLevelProp;
            return this;
        }

        Prop note(String text) {
            note = text;
            return this;
        }

        Prop rebuilds(String why) {
            rebuilds = true;
            note = why;
            return this;
        }

        /**
         * The value only seeds the control when it mounts, like an HTML default; a later change
         * keeps what the user or the form already holds. The update test checks identity only.
         */
        Prop initial(String why) {
            initialOnly = true;
            note = why;
            return this;
        }

        Prop is(String source, Check check) {
            return is(label(source), source, check);
        }

        Prop is(String label, String source, Check check) {
            values.add(new Raw(label, source, check));
            return this;
        }

        Case build() {
            if (values.isEmpty()) throw new IllegalStateException(fixture.component + "." + name + " has no values");
            List<Variant> variants = new ArrayList<>();
            for (Raw raw : values) {
                Map<String, String> args = new LinkedHashMap<>(with);
                args.put(target, raw.source());
                variants.add(new Variant(raw.label(), args, raw.check()));
            }
            return new Case(fixture, name, List.copyOf(variants), rebuilds, initialOnly, note);
        }

        private static String label(String source) {
            String flat = source.replace("\n", " ").replace("\n", " ");
            return flat.length() > 60 ? flat.substring(0, 57) + "..." : flat;
        }
    }
}
