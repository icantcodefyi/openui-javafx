package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SerializeTest {
    private static final OpenUIObject DATA = Vectors.read("serialize");

    private static final Library LIB = Library.Companion.fromSpec(Vectors.read("serializer-library"), Map.of());

    private String check(String key) {
        var row = Vectors.rows(DATA, key).get(0);
        var state = row.get("options") instanceof OpenUIObject options
                ? (OpenUIObject) options.get("stateDeclarations") : OpenUIObject.Companion.getEmpty();
        String output = OpenUISerializer.serialize(LIB, row.get("root"), state);
        assertEquals(Vectors.str(row, "output"), output);
        return output;
    }

    private OpenUIElement parse(String source) {
        var parsed = LIB.parse(source);
        var root = parsed.evaluateRoot(new EvaluationContext(parsed.getStateDeclarations(), Map.of(), Map.of(),
                error -> kotlin.Unit.INSTANCE, null));
        assertNotNull(root);
        return root;
    }

    private void roundTrip(String input) {
        var first = parse(input);
        assertEquals(first, parse(OpenUISerializer.serialize(LIB, first)));
    }

    // parser/__tests__/serialize.test.ts:112
    @Test @DisplayName("writes @ before library functions and actions")
    void writesBeforeLibraryFunctionsAndActions() {
        check("writes @ before library functions and actions");
    }

    // parser/__tests__/serialize.test.ts:142
    @Test @DisplayName("serializes a simple component")
    void serializesASimpleComponent() {
        check("serializes a simple component");
    }

    // parser/__tests__/serialize.test.ts:154
    @Test @DisplayName("uses statementId as root name")
    void usesStatementIdAsRootName() {
        check("uses statementId as root name");
    }

    // parser/__tests__/serialize.test.ts:168
    @Test @DisplayName("extracts children with statementId as separate statements")
    void extractsChildrenWithStatementIdAsSeparateStatements() {
        check("extracts children with statementId as separate statements");
    }

    // parser/__tests__/serialize.test.ts:188
    @Test @DisplayName("inlines components without statementId")
    void inlinesComponentsWithoutStatementId() {
        check("inlines components without statementId");
    }

    // parser/__tests__/serialize.test.ts:209
    @Test @DisplayName("serializes strings with escaping")
    void serializesStringsWithEscaping() {
        check("serializes strings with escaping");
    }

    // parser/__tests__/serialize.test.ts:220
    @Test @DisplayName("serializes numbers")
    void serializesNumbers() {
        check("serializes numbers");
    }

    // parser/__tests__/serialize.test.ts:232
    @Test @DisplayName("serializes booleans")
    void serializesBooleans() {
        check("serializes booleans");
    }

    // parser/__tests__/serialize.test.ts:244
    @Test @DisplayName("serializes null")
    void serializesNull() {
        check("serializes null");
    }

    // parser/__tests__/serialize.test.ts:255
    @Test @DisplayName("serializes plain objects")
    void serializesPlainObjects() {
        check("serializes plain objects");
    }

    // parser/__tests__/serialize.test.ts:273
    @Test @DisplayName("maps props to positional args via ParamMap")
    void mapsPropsToPositionalArgsViaParamMap() {
        check("maps props to positional args via ParamMap");
    }

    // parser/__tests__/serialize.test.ts:285
    @Test @DisplayName("trims trailing optional args")
    void trimsTrailingOptionalArgs() {
        check("trims trailing optional args");
    }

    // parser/__tests__/serialize.test.ts:297
    @Test @DisplayName("fills middle gaps with null")
    void fillsMiddleGapsWithNull() {
        check("fills middle gaps with null");
    }

    // parser/__tests__/serialize.test.ts:313
    @Test @DisplayName("serializes StateRef")
    void serializesStateRef() {
        check("serializes StateRef");
    }

    // parser/__tests__/serialize.test.ts:325
    @Test @DisplayName("serializes RuntimeRef")
    void serializesRuntimeRef() {
        check("serializes RuntimeRef");
    }

    // parser/__tests__/serialize.test.ts:337
    @Test @DisplayName("serializes BinOp with correct precedence")
    void serializesBinOpWithCorrectPrecedence() {
        check("serializes BinOp with correct precedence");
    }

    // parser/__tests__/serialize.test.ts:362
    @Test @DisplayName("serializes Ternary")
    void serializesTernary() {
        check("serializes Ternary");
    }

    // parser/__tests__/serialize.test.ts:381
    @Test @DisplayName("serializes Member access")
    void serializesMemberAccess() {
        check("serializes Member access");
    }

    // parser/__tests__/serialize.test.ts:399
    @Test @DisplayName("serializes Index access")
    void serializesIndexAccess() {
        check("serializes Index access");
    }

    // parser/__tests__/serialize.test.ts:417
    @Test @DisplayName("serializes UnaryOp")
    void serializesUnaryOp() {
        check("serializes UnaryOp");
    }

    // parser/__tests__/serialize.test.ts:439
    @Test @DisplayName("serializes builtins with @ prefix")
    void serializesBuiltinsWithPrefix() {
        check("serializes builtins with @ prefix");
    }

    // parser/__tests__/serialize.test.ts:457
    @Test @DisplayName("serializes Action without @ prefix")
    void serializesActionWithoutPrefix() {
        check("serializes Action without @ prefix");
    }

    // parser/__tests__/serialize.test.ts:490
    @Test @DisplayName("includes non-null state declarations")
    void includesNonNullStateDeclarations() {
        check("includes non-null state declarations");
    }

    // parser/__tests__/serialize.test.ts:504
    @Test @DisplayName("omits null state declarations")
    void omitsNullStateDeclarations() {
        check("omits null state declarations");
    }

    // parser/__tests__/serialize.test.ts:521
    @Test @DisplayName("round-trips a simple component")
    void roundTripsASimpleComponent() {
        check("round-trips a simple component");
        roundTrip("root = Title(\"Hello\")");
    }

    // parser/__tests__/serialize.test.ts:526
    @Test @DisplayName("round-trips nested components")
    void roundTripsNestedComponents() {
        check("round-trips nested components");
        roundTrip("root = Stack([header, tbl])\nheader = Title(\"Hi\")\ntbl = Table([\"A\", \"B\"], [[1, 2]])");
    }

    // parser/__tests__/serialize.test.ts:533
    @Test @DisplayName("round-trips with optional args")
    void roundTripsWithOptionalArgs() {
        check("round-trips with optional args");
        roundTrip("root = Card(\"Main Title\")");
    }

    // parser/__tests__/serialize.test.ts:542
    @Test @DisplayName("serialized output works as a merge patch")
    void serializedOutputWorksAsAMergePatch() {
        String patch = check("serialized output works as a merge patch");
        String merged = MergeKt.mergeStatements("root = Stack([header])\nheader = Title(\"Old\")", patch, "root");
        assertEquals("root = Stack([header])\nheader = Title(\"New\")", merged);
        var root = parse(merged);
        assertEquals("Stack", root.getTypeName());
        var child = (OpenUIElement) ((OpenUIArray) root.getProps().get("children")).get(0);
        assertEquals("New", child.getProps().get("text").stringOrNull());
    }

    // parser/__tests__/serialize.test.ts:579
    @Test @DisplayName("handles empty children array")
    void handlesEmptyChildrenArray() {
        check("handles empty children array");
    }

    // parser/__tests__/serialize.test.ts:590
    @Test @DisplayName("handles partial nodes")
    void handlesPartialNodes() {
        check("handles partial nodes");
    }

    // parser/__tests__/serialize.test.ts:601
    @Test @DisplayName("handles duplicate statementIds without infinite loop")
    void handlesDuplicateStatementIdsWithoutInfiniteLoop() {
        check("handles duplicate statementIds without infinite loop");
    }
}
