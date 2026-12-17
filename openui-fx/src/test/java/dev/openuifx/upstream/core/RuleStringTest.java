package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RuleStringTest {
    private final List<ParsedRule> simple = List.of(new ParsedRule("required", null), new ParsedRule("email", null));

    // utils/__tests__/validation.test.ts:29
    @Test @DisplayName("parses simple rule strings into ParsedRule objects")
    void parsesSimpleRuleStringsIntoParsedRuleObjects() {
        assertEquals(simple, ValidationRules.parse(List.of("required", "email")));
    }

    // utils/__tests__/validation.test.ts:34
    @Test @DisplayName("parses rules with numeric arguments")
    void parsesRulesWithNumericArguments() {
        assertEquals(List.of(new ParsedRule("min", OpenUIValue.Companion.of(8)),
                new ParsedRule("maxLength", OpenUIValue.Companion.of(100))), ValidationRules.parse(List.of("min:8", "maxLength:100")));
    }

    // utils/__tests__/validation.test.ts:42
    @Test @DisplayName("parses rules with string arguments")
    void parsesRulesWithStringArguments() {
        assertEquals(List.of(new ParsedRule("pattern", OpenUIValue.Companion.of("^[a-z]+"))),
                ValidationRules.parse(List.of("pattern:^[a-z]+")));
    }

    // utils/__tests__/validation.test.ts:47
    @Test @DisplayName("returns an empty array for non-array input")
    void returnsAnEmptyArrayForNonArrayInput() {
        assertEquals(List.of(), ValidationRules.parse(null));
        assertEquals(List.of(), ValidationRules.parse("required"));
    }

    // utils/__tests__/validation.test.ts:53
    @Test @DisplayName("filters out non-string entries")
    void filtersOutNonStringEntries() {
        assertEquals(simple, ValidationRules.parse(Arrays.asList("required", 42, null, "email")));
    }

    @Test void compactRulesFeedStructuredValidation() {
        var rules = ValidationRules.parse(List.of("required", "minLength:2", "pattern:^a:b$"));
        assertEquals("This field is required", RuleValidationKt.validateRules(OpenUIValue.Companion.of(""), rules));
        assertNotNull(RuleValidationKt.validateRules(OpenUIValue.Companion.of("a"), rules));
        assertNotNull(RuleValidationKt.validateRules(OpenUIValue.Companion.of("ab"), rules));
        assertNull(RuleValidationKt.validateRules(OpenUIValue.Companion.of("a:b"), rules));
    }
}
