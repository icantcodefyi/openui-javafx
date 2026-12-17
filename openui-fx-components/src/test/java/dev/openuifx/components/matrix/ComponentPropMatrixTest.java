package dev.openuifx.components.matrix;

import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Every prop and enum value of every component, rendered through a real view.
 *
 * <p>{@link #render} mounts each value fresh and checks the native result.
 * {@link #update} mounts the first value, then moves to each other value with the same
 * view and checks that the component's node is updated in place, not rebuilt.
 */
class ComponentPropMatrixTest {

    static List<Matrix.Fixture> fixtures() {
        List<Matrix.Fixture> all = new ArrayList<>();
        all.addAll(LayoutCases.fixtures());
        all.addAll(ContentCases.fixtures());
        all.addAll(TableCases.fixtures());
        all.addAll(ChartCases.fixtures());
        all.addAll(FormCases.fixtures());
        all.addAll(DisplayCases.fixtures());
        all.addAll(CardCases.fixtures());
        all.addAll(ChatCases.fixtures());
        return all;
    }

    static List<Matrix.Case> cases() {
        return fixtures().stream().flatMap(f -> f.cases().stream()).toList();
    }

    @TestFactory
    Stream<DynamicNode> render() {
        return cases().stream().map(c -> DynamicContainer.dynamicContainer(c.id(),
                c.variants().stream().map(v -> DynamicTest.dynamicTest(v.label(), () -> fx(() -> {
                    Rig rig = Rig.of(c.chat());
                    String program = c.program(v);
                    rig.render(program);
                    clean(rig, program);
                    v.check().verify(rig.node("root"), rig);
                })))));
    }

    @TestFactory
    Stream<DynamicNode> update() {
        return cases().stream().filter(c -> c.variants().size() > 1).map(c -> DynamicTest.dynamicTest(c.id(), () -> fx(() -> {
            Rig rig = Rig.of(c.chat());
            Matrix.Variant first = c.variants().get(0);
            rig.render(c.program(first));
            clean(rig, c.program(first));
            Node root = rig.node("root");
            String key = ownKey(rig, c.component());
            Node own = rig.node(key);
            List<Matrix.Variant> order = new ArrayList<>(c.variants().subList(1, c.variants().size()));
            order.add(first);
            for (Matrix.Variant v : order) {
                rig.markCalls();
                String program = c.program(v);
                rig.set(program);
                clean(rig, program);
                if (!c.initialOnly()) v.check().verify(rig.node("root"), rig);
                if (c.rebuilds()) continue;
                String step = c.id() + " -> " + v.label();
                assertSame(root, rig.node("root"), step + ": root was rebuilt");
                assertSame(own, rig.node(key), step + ": " + c.component() + " was rebuilt");
                List<Rig.Call> recreated = rig.calls.stream().filter(x -> x.kind().equals("recreate")).toList();
                assertTrue(recreated.isEmpty(), () -> step + ": recreated " + recreated);
                assertEquals(0, rig.creates(key), step + ": " + c.component() + " was created again");
            }
        })));
    }

    /** Each spec prop and nested field has a case, and no case names a prop the spec lacks. */
    @Test
    void everySpecPropHasACase() {
        Set<String> covered = new TreeSet<>();
        for (Matrix.Case c : cases()) covered.add(c.id());
        Set<String> missing = new LinkedHashSet<>();
        for (Spec.Component comp : Spec.all()) {
            for (Spec.Prop p : comp.props()) {
                String id = (comp.library().equals("chat") ? "chat:" : "") + comp.name() + "." + p.name();
                if (!covered.remove(id)) missing.add(id);
            }
        }
        assertTrue(missing.isEmpty(), () -> missing.size() + " props have no case: " + missing);
        assertTrue(covered.isEmpty(), () -> "cases for props not in the spec: " + covered);
    }

    /**
     * The key of the component's own node. Item components such as TabItem are drawn by their
     * parent rather than mounted, so for them the parent's root node stands in.
     */
    static String ownKey(Rig rig, String component) {
        for (Map.Entry<String, String> e : rig.mountedTypes().entrySet()) {
            if (e.getValue().equals(component)) return e.getKey();
        }
        return "root";
    }

    static void clean(Rig rig, String program) {
        if (!rig.failures.isEmpty()) {
            AssertionError e = new AssertionError("component threw for:\n" + program, rig.failures.get(0));
            throw e;
        }
        if (!rig.view.getErrors().isEmpty()) fail("errors for:\n" + program + "\n" + rig.view.getErrors());
    }

    interface FxBody {
        void run() throws Exception;
    }

    static void fx(FxBody body) {
        Throwable[] thrown = new Throwable[1];
        FxTestSupport.runOnFxAndWait(() -> {
            try {
                body.run();
            } catch (Throwable t) {
                thrown[0] = t;
            }
        });
        if (thrown[0] instanceof Error e) throw e;
        if (thrown[0] instanceof RuntimeException e) throw e;
        if (thrown[0] != null) throw new AssertionError(thrown[0]);
    }
}
