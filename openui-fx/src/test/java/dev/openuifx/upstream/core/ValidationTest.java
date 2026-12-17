package dev.openuifx.upstream.core;

import com.openui.lang.*;
import static com.openui.lang.OpenUIValue.Companion;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ValidationTest {
    private static OpenUIValue value(Object input) { return Companion.from(input); }

    // utils/__tests__/validation.test.ts:7
    @Test @DisplayName("has all expected validators")
    void hasAllExpectedValidators() {
        assertNotNull(validate("", "required", true));
        for (String type : List.of("email", "url", "numeric"))
            assertNotNull(validate("invalid", type, true), type);
        assertNotNull(validate(1, "min", 2));
        assertNotNull(validate(3, "max", 2));
        assertNotNull(validate("a", "minLength", 2));
        assertNotNull(validate("abc", "maxLength", 2));
        assertNotNull(validate("abc", "pattern", "^[0-9]+$"));
    }

    private String validate(Object input, String type, Object arg) {
        return RuleValidationKt.validateRules(value(input),
                RuleValidationKt.parseStructuredRules(value(Map.of(type, arg))));
    }

    // utils/__tests__/validation.test.ts:62
    @Test @DisplayName("returns error string for required on empty value")
    void returnsErrorStringForRequiredOnEmptyValue() throws Exception {
        assertEquals("This field is required", validate("", "required", true));
    }

    // utils/__tests__/validation.test.ts:68
    @Test @DisplayName("returns undefined when valid value passes required")
    void returnsUndefinedWhenValidValuePassesRequired() throws Exception {
        assertNull(validate("hello", "required", true));
    }

    // utils/__tests__/validation.test.ts:73
    @Test @DisplayName("validates email format")
    void validatesEmailFormat() throws Exception {
        assertEquals("Please enter a valid email", validate("bad-email", "email", true));
        assertNull(validate("test@email.com", "email", true));
    }

    // utils/__tests__/validation.test.ts:79
    @Test @DisplayName("validates min/max with numeric arguments")
    void validatesMinMaxWithNumericArguments() throws Exception {
        assertEquals("Must be at least 5", validate(3, "min", 5));
        assertNull(validate(10, "min", 5));
        assertEquals("Must be no more than 10", validate(20, "max", 10));
        assertNull(validate(5, "max", 10));
    }

    // utils/__tests__/validation.test.ts:86
    @Test @DisplayName("stops on first error with multiple rules")
    void stopsOnFirstErrorWithMultipleRules() throws Exception {
        var rules = List.of(new ParsedRule("required", null), new ParsedRule("email", null));
        assertEquals("This field is required", RuleValidationKt.validateRules(value(""), rules));
    }

    // utils/__tests__/validation.test.ts:92
    @Test @DisplayName("returns undefined when no rules match")
    void returnsUndefinedWhenNoRulesMatch() throws Exception {
        assertNull(validate("anything", "nonExistentRule", true));
    }

    // utils/__tests__/validation.test.ts:100
    @Test @DisplayName("parses an object of rules into ParsedRule array")
    void parsesAnObjectOfRulesIntoParsedRuleArray() throws Exception {
        var rules = RuleValidationKt.parseStructuredRules(value(Map.of("required", true, "minLength", 5)));
        assertEquals(2, rules.size());
        assertTrue(rules.contains(new ParsedRule("required", null)));
        assertTrue(rules.contains(new ParsedRule("minLength", value(5))));
    }

    // utils/__tests__/validation.test.ts:106
    @Test @DisplayName("skips false/undefined/null values")
    void skipsFalseUndefinedNullValues() throws Exception {
        var input = new HashMap<String, Object>();
        input.put("required", true);
        input.put("email", false);
        input.put("min", null);
        assertEquals(List.of(new ParsedRule("required", null)), RuleValidationKt.parseStructuredRules(value(input)));
    }

    // utils/__tests__/validation.test.ts:116
    @Test @DisplayName("returns empty array for non-object input")
    void returnsEmptyArrayForNonObjectInput() throws Exception {
        for (var input : Arrays.asList(null, List.of(), "string"))
            assertTrue(RuleValidationKt.parseStructuredRules(value(input)).isEmpty());
    }
}
