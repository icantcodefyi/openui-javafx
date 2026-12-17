package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.openuifx.upstream.core.Vectors.*;

class FunctionSpecTest {

    private final LibrarySpec plain = LibrarySpec.builder("Text").add("Text",
            json("{'properties':{'value':{}},'required':['value'],'description':'Shows a value'}")).build();
    private final LibrarySpec lib = plain.extend().function("Percent",
            json("{'params':{'properties':{'part':{'type':'number'},'total':{'type':'number','default':100}},"
                    + "'required':['part']},'returns':{'type':'string'},'description':'Formats part / total as a percentage'}"))
            .function("Sum2", json("{'params':{'properties':{'numbers':{'type':'array','items':{'type':'number'}},"
                    + "'label':{'type':'string'}},'required':['numbers']},'description':'Sums numbers, with an optional label'}")).build();

    // runtime/__tests__/functions.test.ts:58
    @Test @DisplayName("are described in toSpec and toJSONSchema")
    void areDescribedInToSpecAndToJSONSchema() {
        assertEquals(json("{'signature':'Percent(part: number, total?: number) → string',"
                + "'description':'Formats part / total as a percentage'}"), get(lib.toSpec(), "functions", "Percent"));
        assertEquals(List.of("part", "total"), get(lib.schema(), "functions", "Percent", "params", "properties").getKeys());
    }

    // runtime/__tests__/functions.test.ts:115
    @Test @DisplayName("reject a name taken by a built-in or a component")
    void rejectANameTakenByABuiltInOrAComponent() {
        for (String name : List.of("Sum", "Text"))
            fails("collides", () -> plain.extend().function(name, json("{'params':{}}")).build());
    }

    // runtime/__tests__/functions.test.ts:122
    @Test @DisplayName("are listed in the prompt with the generated built-in lines")
    void areListedInThePromptWithTheGeneratedBuiltInLines() {
        assertTrue(lib.prompt(Map.of("toolCalls", true)).contains("@Sum(numbers: number[]) → number — Sum of numeric array"));
        assertTrue(lib.prompt().contains("## Built-in Functions\n\n@Percent(part: number, total?: number) → string — Formats part / total"));
        assertFalse(plain.prompt(Map.of("toolCalls", true)).contains("@Percent"));
        assertFalse(plain.prompt(Map.of("toolCalls", true, "builtinFunctions", false)).contains("## Built-in Functions"));
    }
}
