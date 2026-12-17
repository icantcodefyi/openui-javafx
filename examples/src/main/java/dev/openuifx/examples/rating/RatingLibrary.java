package dev.openuifx.examples.rating;

import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.StandardComponents;

/** The standard library plus {@code Rating}, for both the model prompt and the view. */
public final class RatingLibrary {
    private RatingLibrary() {}

    /** Schema for the model. Property order is argument order. */
    private static final String RATING = """
            {"type": "object",
             "description": "Star rating from 1 to max. Bind value to a $variable to read the choice.",
             "properties": {
               "name": {"type": "string"},
               "label": {"type": "string"},
               "max": {"type": "number"},
               "value": {"type": "number", "x-openui-binding": true},
               "action": {"$ref": "#/$defs/ActionExpression"}
             },
             "required": ["name"]}
            """;

    /** The standard spec with Rating allowed in cards and form controls. */
    public static LibrarySpec spec() {
        var rating = (OpenUIObject) OpenUIValue.Companion.fromJson(RATING);
        return LibrarySpec.fromJson(StandardLibrary.spec()).extend()
                .add("Rating", rating, "Card.children", "FormControl.input")
                .build();
    }

    /** The standard renderers plus the rating renderer. */
    public static ComponentRegistry registry() {
        return StandardComponents.createRegistry().register("Rating", new RatingComponent());
    }

    /** A view that parses and renders Rating. Send {@code spec().prompt()} to the model. */
    public static OpenUIView createView() {
        return new OpenUIView(spec().library(), registry());
    }
}
