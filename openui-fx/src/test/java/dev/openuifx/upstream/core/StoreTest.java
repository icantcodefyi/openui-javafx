package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.adapter.CoreProbe;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class StoreTest extends CoreProbe {
    StoreTest() { super("{\"root\":\"Col\",\"schema\":{\"$defs\":{}}}"); }

    private static final OpenUIObject EMPTY = OpenUIObject.Companion.getEmpty();
    private final Store store = new Store();
    private static final String PROGRAM = """
        root = Col([shopping, copyButton, dinnerCards], 4)
        $ingredients = ["500 g (about 1 lb) ground beef", "12 small tortillas or taco shells", "1 packet taco seasoning (about 28 g / 1 oz)", "1 small head lettuce", "2 medium tomatoes", "1 small onion", "150 g (about 1½ cups) shredded cheddar", "2 avocados", "200 g (about ¾ cup) salsa", "150 g (about ⅔ cup) sour cream", "2 limes"]
        $checked = []
        $dishes = [{name: "Lemon chicken pasta", time: "30 minutes"}, {name: "Chickpea and spinach curry", time: "35 minutes"}]
        shopping = Card([Col(@Each($ingredients, "item", Pressable([Text(item)], @Set($checked, @Toggle($checked, item)), @Includes($checked, item))))])
        copyButton = Button("Copy whole shopping list", @CopyToClipboard(@Join($ingredients, "\\n")))
        dinnerCards = Grid(@Each($dishes, "dish", Card([Title(dish.name), Button("Get recipe", @ToAssistant("Recipe for " + dish.name, {dishName: dish.name}))])))
        """;

    // runtime/renderer/__tests__/runtime.test.ts:312
    @Test @DisplayName("keeps the same record when clearing an absent error")
    void keepsTheSameRecordWhenClearingAnAbsentError() {
        clearAbsentError(() -> fail("An absent field error should not invalidate the view"));
    }

    private void stream(boolean edit) {
        for (int i = 0; i < PROGRAM.length(); i += 20) {
            push(PROGRAM.substring(i, Math.min(i + 20, PROGRAM.length())));
            store.initialize(result.getStateDeclarations(), EMPTY);
            if (edit && unwrap(store.get("$checked")) instanceof List<?> list && list.isEmpty())
                store.set("$checked", value(List.of("2 limes")), false);
        }
    }

    // runtime/__tests__/store.test.ts:29
    @Test @DisplayName("ends with the batch-parse state: full values, no half-typed names")
    void endsWithTheBatchParseStateFullValuesNoHalfTypedNames() throws Exception {
        stream(false);
        parse(PROGRAM);
        assertEquals(result.getStateDeclarations(), store.getSnapshot());
        assertEquals(11, ((List<?>) unwrap(store.get("$ingredients"))).size());
        assertEquals(Set.of("$checked", "$dishes", "$ingredients"), new HashSet<>(store.getSnapshot().getKeys()));
    }

    // runtime/__tests__/store.test.ts:42
    @Test @DisplayName("keeps a value the user set mid-stream")
    void keepsAValueTheUserSetMidStream() throws Exception {
        stream(true);
        assertEquals(List.of("2 limes"), unwrap(store.get("$checked")));
        assertEquals(11, ((List<?>) unwrap(store.get("$ingredients"))).size());
    }

    // runtime/__tests__/store.test.ts:53
    @Test @DisplayName("declares a $name that ends the program (trailing %j)")
    void declaresANameThatEndsTheProgramTrailingJ() throws Exception {
        for (var end : List.of("", "\n")) {
            var source = "root = Col([Input(email)])\nemail = $email" + end;
            var target = new Store();
            for (int i = 0; i < source.length(); i += 5) {
                push(source.substring(i, Math.min(i + 5, source.length())));
                target.initialize(result.getStateDeclarations(), EMPTY);
            }
            finish();
            target.initialize(result.getStateDeclarations(), EMPTY);
            parse(source);
            assertEquals(Collections.singletonMap("$email", null), unwrap(result.getStateDeclarations()));
            assertEquals(result.getStateDeclarations(), target.getSnapshot());
        }
    }

    // runtime/__tests__/store.test.ts:65
    @Test @DisplayName("a value restored with pristine: true (@Reset) can still be replaced")
    void aValueRestoredWithPristineTrueResetCanStillBeReplaced() throws Exception {
        store.initialize((OpenUIObject) value(Map.of("$title", "Quarterly rev")), EMPTY);
        store.set("$title", value("user edit"), false);
        store.set("$title", value("Quarterly rev"), true);
        store.initialize((OpenUIObject) value(Map.of("$title", "Quarterly revenue")), EMPTY);
        assertEquals("Quarterly revenue", unwrap(store.get("$title")));
    }

    // runtime/renderer/__tests__/conformance.interactions.test.ts:206
    @Test @DisplayName("finds the interaction cases")
    void findsTheInteractionCases() throws Exception {
        assertTrue(interactions() > 0);
    }
}
