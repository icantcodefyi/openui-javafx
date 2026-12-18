package dev.openuifx.monid;

import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Native controls for a Monid endpoint's input, built from the {@code fields} that
 * {@link MonidToolProvider#inspect} returns: a {@link Spinner} for integers and numbers, a
 * {@link ComboBox} for a fixed set of values, a {@link CheckBox} for a flag, and a
 * {@link TextField} for text and for lists, written comma-separated. Required fields are marked.
 *
 * <pre>{@code
 * monid.inspect("crawl4ai", "/google/maps-reviews").thenAccept(info -> Platform.runLater(() -> {
 *     var form = new MonidSchemaForm(MonidSchemaForm.fields(info));
 *     pane.getChildren().setAll(form);
 * }));
 * }</pre>
 *
 * An optional field left empty is not sent, so the endpoint's own default applies.
 */
public class MonidSchemaForm extends VBox {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

    private record Field(Map<String, Object> spec, Node control, Label error) {
        String name() { return String.valueOf(spec.get("name")); }
        String in() { return String.valueOf(spec.getOrDefault("in", "body")); }
        String type() { return String.valueOf(spec.getOrDefault("type", "string")); }
        boolean required() { return Boolean.TRUE.equals(spec.get("required")); }
    }

    private final List<Field> fields = new ArrayList<>();
    private final List<Runnable> changeListeners = new ArrayList<>();

    /** Controls for these fields, in order. Each field is a map with {@code name}, {@code type} and so on. */
    public MonidSchemaForm(List<Map<String, Object>> specs) {
        getStyleClass().add("monid-form");
        setSpacing(10);
        var grid = new GridPane();
        grid.getStyleClass().add("monid-form-grid");
        grid.setHgap(12);
        grid.setVgap(4);
        int row = 0;
        for (Map<String, Object> spec : Objects.requireNonNull(specs, "specs")) {
            Field field = new Field(spec, control(spec), new Label());
            field.error().getStyleClass().add("monid-error");
            field.error().setVisible(false);
            field.error().setManaged(false);
            fields.add(field);

            var name = new Label(field.name());
            name.getStyleClass().add("monid-field-name");
            var head = new VBox(2, name);
            head.setMinWidth(Region.USE_PREF_SIZE);
            name.setMinWidth(Region.USE_PREF_SIZE);
            if (field.required()) {
                var star = new Label("required");
                star.getStyleClass().add("monid-required");
                star.setMinWidth(Region.USE_PREF_SIZE);
                head.getChildren().add(star);
            }
            String description = String.valueOf(spec.getOrDefault("description", "")).replace("`", "");
            var help = new Label(description);
            help.getStyleClass().add("monid-muted");
            help.setWrapText(true);
            help.setVisible(!description.isBlank());
            help.setManaged(!description.isBlank());
            if (field.control() instanceof Control c && !description.isBlank()) c.setTooltip(new Tooltip(description));
            if (field.control() instanceof Control c) c.setAccessibleText(field.name());

            var right = new VBox(3, field.control(), help, field.error());
            GridPane.setHgrow(right, Priority.ALWAYS);
            grid.add(head, 0, row);
            grid.add(right, 1, row);
            GridPane.setValignment(head, javafx.geometry.VPos.TOP);
            row++;
        }
        getChildren().add(grid);
    }

    /** The {@code fields} list from an inspect result. */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> fields(Map<String, Object> inspection) {
        Object list = inspection.get("fields");
        return list instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }

    /** Runs {@code listener} whenever a value changes, for a live price or a request preview. */
    public void addChangeListener(Runnable listener) {
        changeListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /** The control for a field, or {@code null}. */
    public Node control(String name) {
        return fields.stream().filter(f -> f.name().equals(name)).map(Field::control).findFirst().orElse(null);
    }

    /** The body fields that have values, for a price check. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> body() {
        Object body = collect(false).get("body");
        return body instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    /**
     * The input for {@link MonidToolProvider#run}: {@code body}, and {@code queryParams} or
     * {@code pathParams} when the endpoint has them. Call {@link #validate()} first.
     */
    public Map<String, Object> input() {
        return collect(false);
    }

    /**
     * Sets fields from {@code values}, by field name, such as an input recorded with a run. Lists
     * become comma-separated text. Names with no field are ignored.
     */
    @SuppressWarnings("unchecked")
    public void fill(Map<String, Object> values) {
        for (Field field : fields) {
            if (!values.containsKey(field.name())) continue;
            Object value = values.get(field.name());
            String text = value == null ? "" : value instanceof List<?> l
                    ? l.stream().map(String::valueOf).reduce((a, b) -> a + ", " + b).orElse("")
                    : value instanceof Number n ? plain(n) : String.valueOf(value);
            Node control = field.control();
            if (control instanceof CheckBox box) box.setSelected(Boolean.TRUE.equals(value));
            else if (control instanceof ComboBox<?> combo) ((ComboBox<String>) combo).setValue(text);
            else if (control instanceof Spinner<?> spinner) spinner.getEditor().setText(text);
            else if (control instanceof TextField tf) tf.setText(text);
        }
    }

    /** Checks every field, marks the ones in error, and returns the messages. Empty means valid. */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        for (Field field : fields) {
            String message = check(field);
            field.control().pseudoClassStateChanged(INVALID, message != null);
            field.error().setText(message == null ? "" : message);
            field.error().setVisible(message != null);
            field.error().setManaged(message != null);
            if (message != null) errors.add(message);
        }
        return errors;
    }

    private Map<String, Object> collect(boolean strict) {
        Map<String, Map<String, Object>> parts = new LinkedHashMap<>();
        for (Field field : fields) {
            Object value;
            try {
                value = value(field);
            } catch (IllegalArgumentException bad) {
                if (strict) throw bad;
                continue;
            }
            if (value != null) parts.computeIfAbsent(field.in(), k -> new LinkedHashMap<>()).put(field.name(), value);
        }
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("body", parts.getOrDefault("body", new LinkedHashMap<>()));
        parts.forEach((part, values) -> { if (!part.equals("body")) input.put(part, values); });
        return input;
    }

    private String check(Field field) {
        Object value;
        try {
            value = value(field);
        } catch (IllegalArgumentException bad) {
            return field.name() + ": " + bad.getMessage();
        }
        if (value == null) return field.required() ? field.name() + " is required." : null;
        if (value instanceof Number n) {
            if (field.spec().get("minimum") instanceof Number min && n.doubleValue() < min.doubleValue()) {
                return field.name() + " must be at least " + plain(min) + ".";
            }
            if (field.spec().get("maximum") instanceof Number max && n.doubleValue() > max.doubleValue()) {
                return field.name() + " must be at most " + plain(max) + ".";
            }
        }
        return null;
    }

    /** The value to send, or {@code null} to leave the field out. */
    private Object value(Field field) {
        Node control = field.control();
        Object fallback = field.spec().get("default");
        if (control instanceof CheckBox box) {
            boolean preset = Boolean.TRUE.equals(fallback);
            return box.isSelected() == preset ? null : box.isSelected();
        }
        if (control instanceof ComboBox<?> combo) {
            Object value = combo.getValue();
            return value == null || String.valueOf(value).isBlank() ? null : value;
        }
        String text = control instanceof Spinner<?> spinner ? spinner.getEditor().getText()
                : control instanceof TextField tf ? tf.getText() : "";
        text = text == null ? "" : text.strip();
        if (text.isEmpty()) return null;
        String type = field.type();
        if (type.equals("integer")) return parseLong(text);
        if (type.equals("number")) return parseDouble(text);
        if (type.startsWith("array")) {
            List<Object> items = new ArrayList<>();
            for (String part : text.split(",")) {
                String item = part.strip();
                if (item.isEmpty()) continue;
                items.add(type.endsWith("integer") ? parseLong(item) : type.endsWith("number") ? parseDouble(item) : item);
            }
            return items.isEmpty() ? null : items;
        }
        if (type.equals("object")) {
            try {
                return MonidJson.parseObject(text);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("enter a JSON object.");
            }
        }
        return text;
    }

    private Node control(Map<String, Object> spec) {
        String type = String.valueOf(spec.getOrDefault("type", "string"));
        Object fallback = spec.get("default");
        Node control;
        if (spec.get("options") instanceof List<?> options && !options.isEmpty() && !type.startsWith("array")) {
            var combo = new ComboBox<String>();
            if (!Boolean.TRUE.equals(spec.get("required"))) combo.getItems().add("");
            options.forEach(o -> combo.getItems().add(String.valueOf(o)));
            if (fallback != null) combo.setValue(String.valueOf(fallback));
            combo.setPromptText(fallback != null ? String.valueOf(fallback) : "Choose");
            combo.valueProperty().addListener((o, a, b) -> changed());
            control = combo;
        } else if (type.equals("boolean")) {
            var box = new CheckBox();
            box.setSelected(Boolean.TRUE.equals(fallback));
            box.selectedProperty().addListener((o, a, b) -> changed());
            control = box;
        } else if (type.equals("integer") || type.equals("number")) {
            control = spinner(spec, type.equals("integer"));
        } else {
            var field = new TextField();
            if (type.startsWith("array")) field.setPromptText("Comma-separated values");
            else if (fallback != null && !String.valueOf(fallback).isBlank()) field.setPromptText(String.valueOf(fallback));
            field.textProperty().addListener((o, a, b) -> changed());
            control = field;
        }
        control.getStyleClass().add("monid-input");
        if (control instanceof Control c) c.setMaxWidth(Double.MAX_VALUE);
        return control;
    }

    private Spinner<?> spinner(Map<String, Object> spec, boolean integer) {
        double min = spec.get("minimum") instanceof Number n ? n.doubleValue() : integer ? 0 : -1e9;
        double max = spec.get("maximum") instanceof Number n ? n.doubleValue() : 1e9;
        Object fallback = spec.get("default");
        double start = fallback instanceof Number n ? Math.max(min, Math.min(max, n.doubleValue())) : min;
        Spinner<?> spinner = integer
                ? new Spinner<>(new SpinnerValueFactory.IntegerSpinnerValueFactory(
                        (int) Math.max(min, Integer.MIN_VALUE), (int) Math.min(max, Integer.MAX_VALUE), (int) start))
                : new Spinner<>(new SpinnerValueFactory.DoubleSpinnerValueFactory(min, max, start, 1));
        spinner.setEditable(true);
        // An optional field with no default starts empty, so nothing is sent until it is set.
        spinner.getEditor().setText(fallback instanceof Number n ? plain(n) : "");
        spinner.getEditor().setPromptText(fallback == null ? "Not set" : "");
        spinner.getEditor().textProperty().addListener((o, a, b) -> changed());
        return spinner;
    }

    private void changed() {
        changeListeners.forEach(Runnable::run);
    }

    private static long parseLong(String text) {
        try {
            double d = Double.parseDouble(text);
            if (d != Math.rint(d)) throw new NumberFormatException();
            return (long) d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("enter a whole number.");
        }
    }

    private static double parseDouble(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("enter a number.");
        }
    }

    private static String plain(Number n) {
        double d = n.doubleValue();
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
    }
}
