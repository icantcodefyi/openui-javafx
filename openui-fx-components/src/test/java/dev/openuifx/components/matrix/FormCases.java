package dev.openuifx.components.matrix;

import dev.openuifx.api.ActionEvent;
import dev.openuifx.components.support.AccessibilitySupport;
import javafx.scene.AccessibleAction;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.List;
import java.util.function.BiConsumer;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** Form, FormControl, Label, every input and choice control, Button, Buttons, IconButton. */
final class FormCases {
    private FormCases() {}

    static final List<String> SIZES = List.of("extra-small", "small", "medium", "large");

    /** A form with one control and a Send button that validates before it submits. */
    static String inForm(String call) {
        return "Form(\"trip\", Buttons([Button(\"Send\")]), [FormControl(\"Field\", " + call + ")])";
    }

    static Button button(Node root, String text) {
        return Rig.all(root, Button.class).stream().filter(b -> text.equals(b.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("No button " + text));
    }

    static void submit(Node root, Rig r) {
        r.actions.clear();
        button(root, "Send").fire();
        r.settle();
    }

    static Node errorRow(Node root) {
        return Rig.styledOne(root, "openui-form-error-row");
    }

    /** Send goes through: one event and no field error. */
    static void submits(Node root, Rig r) {
        submit(root, r);
        assertEquals(1, r.actions.size(), "submitted");
        assertEquals("trip", r.actions.get(0).formName());
        shown(errorRow(root), false);
    }

    /** Send is held back by a rule, and the control shows why. */
    static void blocks(Node root, Rig r) {
        submit(root, r);
        assertTrue(r.actions.isEmpty(), () -> "should not submit: " + r.actions);
        shown(errorRow(root), true);
        assertFalse(labelText(root, "openui-form-error").isBlank());
    }

    static ActionEvent last(Rig r) {
        assertFalse(r.actions.isEmpty(), "no action event");
        return r.actions.get(r.actions.size() - 1);
    }

    static void fire(Node n) {
        n.executeAccessibleAction(AccessibleAction.FIRE);
    }

    static Matrix.Check typing(String text, BiConsumer<Node, Rig> then) {
        return (n, r) -> {
            Rig.first(n, javafx.scene.control.TextInputControl.class).setText(text);
            r.settle();
            then.accept(n, r);
        };
    }

    static Matrix.Check field(String name) {
        return (n, r) -> {
            Rig.first(n, javafx.scene.control.TextInputControl.class).setText("x");
            r.settle();
            submit(n, r);
            Object payload = last(r).formState();
            assertTrue(String.valueOf(payload).contains(name), () -> name + " missing from " + payload);
        };
    }

    @SuppressWarnings("unchecked")
    static ComboBox<Object> combo(Node n) {
        return (ComboBox<Object>) Rig.first(n, ComboBox.class);
    }

    static List<Matrix.Fixture> fixtures() {
        var form = new Matrix.Fixture("Form", false)
                .arg("name", q("trip")).arg("buttons", "Buttons([Button(\"Send\")])")
                .arg("fields", "[FormControl(\"Name\", Input(\"name\"))]");
        form.prop("name")
                .is(q("trip"), (n, r) -> {
                    assertEquals("Form: trip", n.getAccessibleHelp());
                    submit(n, r);
                    assertEquals("trip", last(r).formName());
                })
                .is(q("crew_list"), (n, r) -> {
                    assertEquals("Form: crew list", n.getAccessibleHelp());
                    submit(n, r);
                    assertEquals("crew_list", last(r).formName());
                });
        form.prop("buttons")
                .is("Buttons([Button(\"Send\")])", (n, r) -> assertEquals(1, Rig.all(n, Button.class).size()))
                .is("Buttons([Button(\"Send\"), Button(\"Later\", null, \"secondary\")])", (n, r) -> {
                    assertEquals(2, Rig.all(n, Button.class).size());
                    textShows(n, "Later");
                });
        form.prop("fields")
                .is("[FormControl(\"Name\", Input(\"name\"))]", (n, r) -> assertEquals(1, count(n, "openui-form-control")))
                .is("[FormControl(\"Name\", Input(\"name\")), FormControl(\"Notes\", TextArea(\"notes\"))]", (n, r) -> {
                    assertEquals(2, count(n, "openui-form-control"));
                    assertEquals(1, Rig.all(n, TextArea.class).size());
                });

        var control = new Matrix.Fixture("FormControl", false)
                .arg("label", q("Email")).arg("input", "Input(\"email\")").arg("hint", q("Work address"))
                .wrap(call -> "Form(\"trip\", Buttons([Button(\"Send\")]), [" + call + "])");
        control.prop("label")
                .is(q("Email"), (n, r) -> {
                    Label l = (Label) Rig.styledOne(n, "openui-label");
                    assertEquals("EMAIL", l.getText());
                    TextField tf = Rig.first(n, TextField.class);
                    assertSame(tf, l.getLabelFor());
                    accessibleText(tf, "Email");
                })
                .is(q("Contact"), (n, r) -> accessibleText(Rig.first(n, TextField.class), "Contact"));
        control.prop("input")
                .is("Input(\"email\")", (n, r) -> assertEquals(1, Rig.all(n, TextField.class).size()))
                .is("TextArea(\"email\")", (n, r) -> {
                    assertEquals(1, Rig.all(n, TextArea.class).size());
                    accessibleText(Rig.first(n, TextArea.class), "Email");
                })
                .is("Select(\"email\", [SelectItem(\"a\", \"Alpha\")])", (n, r) -> assertNotNull(combo(n)));
        control.prop("hint")
                .is(q("Work address"), (n, r) -> {
                    assertEquals("Work address", labelText(n, "openui-form-hint"));
                    assertEquals("Work address", Rig.first(n, TextField.class).getAccessibleHelp());
                })
                .is("null", (n, r) -> shown(Rig.styledOne(n, "openui-form-hint"), false));

        var label = new Matrix.Fixture("Label", false).arg("text", q("Seat"));
        label.prop("text")
                .is(q("Seat"), (n, r) -> {
                    hasClass(n, "openui-label");
                    textShows(n, "SEAT");
                    accessibleText(n, "Seat");
                })
                .is(q("Meal"), (n, r) -> accessibleText(n, "Meal"));

        String rulesNote = "Rules are checked when the form is sent.";
        var input = new Matrix.Fixture("Input", false).arg("name", q("email"))
                .wrap(FormCases::inForm).extra("$who = \"Grace\"");
        input.prop("name").is(q("email"), field("email")).is(q("contact"), field("contact"));
        input.prop("placeholder")
                .is(q("you@example.com"), (n, r) -> assertEquals("you@example.com", Rig.first(n, TextField.class).getPromptText()))
                .is("null", (n, r) -> assertEquals("", Rig.first(n, TextField.class).getPromptText()));
        input.enums("type", v -> (n, r) -> {
            TextField tf = Rig.first(n, TextField.class);
            assertEquals(v.equals("password"), tf instanceof PasswordField, "password field");
            assertEquals(v.equals("number"), tf.getStyleClass().contains("openui-inline-number"));
            assertEquals(v.equals("url"), tf.getStyleClass().contains("openui-input-url"));
            String hint = switch (v) {
                case "email" -> "Email address";
                case "number" -> "Numeric value";
                case "url" -> "URL";
                case "password" -> "Password";
                default -> null;
            };
            if (hint != null) assertTrue(tf.getAccessibleHelp() != null && tf.getAccessibleHelp().contains(hint),
                    () -> "help \"" + tf.getAccessibleHelp() + "\" should mention " + hint);
        }).rebuilds("A password field is its own JavaFX control; the typed text carries over.");
        input.prop("rules")
                .is("null", typing("", FormCases::submits))
                .is("{required: true}", typing("", FormCases::blocks))
                .is("{email: true}", typing("not an address", FormCases::blocks))
                .is("{url: true}", typing("nowhere", FormCases::blocks))
                .is("{numeric: true}", typing("ten", FormCases::blocks))
                .is("{min: 5}", typing("3", FormCases::blocks))
                .is("{max: 5}", typing("9", FormCases::blocks))
                .is("{minLength: 4}", typing("abc", FormCases::blocks))
                .is("{maxLength: 2}", typing("abc", FormCases::blocks))
                .is("{pattern: \"^[0-9]+$\"}", typing("abc", FormCases::blocks))
                .is("{required: true, minLength: 2}", typing("ok", FormCases::submits));
        input.prop("value")
                .is(q("Ada"), (n, r) -> assertEquals("Ada", Rig.first(n, TextField.class).getText()))
                .is("$who", (n, r) -> {
                    TextField tf = Rig.first(n, TextField.class);
                    assertEquals("Grace", tf.getText());
                    tf.setText("Grace Hopper");
                    r.settle();
                    assertEquals("Grace Hopper", r.view.getState().get("$who"));
                    tf.setText("Grace");
                    r.settle();
                });

        var area = new Matrix.Fixture("TextArea", false).arg("name", q("notes"))
                .wrap(FormCases::inForm).extra("$notes = \"Window seat\"");
        area.prop("name").is(q("notes"), field("notes")).is(q("remarks"), field("remarks"));
        area.prop("placeholder")
                .is(q("Anything else"), (n, r) -> assertEquals("Anything else", Rig.first(n, TextArea.class).getPromptText()))
                .is("null", (n, r) -> assertEquals("", Rig.first(n, TextArea.class).getPromptText()));
        area.prop("rows")
                .is("6", (n, r) -> assertEquals(6, Rig.first(n, TextArea.class).getPrefRowCount()))
                .is("1", (n, r) -> assertEquals(1, Rig.first(n, TextArea.class).getPrefRowCount()))
                .is("null", (n, r) -> assertEquals(4, Rig.first(n, TextArea.class).getPrefRowCount()));
        area.prop("rules")
                .is("null", typing("", FormCases::submits))
                .is("{required: true}", typing("", FormCases::blocks))
                .is("{maxLength: 3}", typing("too long", FormCases::blocks));
        area.prop("value")
                .is(q("Aisle"), (n, r) -> assertEquals("Aisle", Rig.first(n, TextArea.class).getText()))
                .is("$notes", (n, r) -> {
                    TextArea ta = Rig.first(n, TextArea.class);
                    assertEquals("Window seat", ta.getText());
                    ta.setText("Any seat");
                    r.settle();
                    assertEquals("Any seat", r.view.getState().get("$notes"));
                    ta.setText("Window seat");
                    r.settle();
                });

        String items = "[SelectItem(\"slow\", \"Slow\"), SelectItem(\"brisk\", \"Brisk\")]";
        var select = new Matrix.Fixture("Select", false).arg("name", q("pace")).arg("items", items)
                .wrap(FormCases::inForm).extra("$pace = \"brisk\"");
        select.prop("name")
                .is(q("pace"), selectAndSend("pace"))
                .is(q("tempo"), selectAndSend("tempo"));
        select.prop("items")
                .is(items, (n, r) -> assertEquals(2, combo(n).getItems().size()))
                .is("[SelectItem(\"slow\", \"Slow\"), SelectItem(\"brisk\", \"Brisk\"), SelectItem(\"run\", \"Run\")]", (n, r) -> {
                    assertEquals(3, combo(n).getItems().size());
                    combo(n).getSelectionModel().select(2);
                    r.settle();
                    textShows(n, "Run");
                    combo(n).getSelectionModel().clearSelection();
                });
        select.prop("placeholder")
                .is(q("Pick a pace"), (n, r) -> {
                    assertEquals("Pick a pace", combo(n).getPromptText());
                    textShows(n, "Pick a pace");
                })
                .is("null", (n, r) -> assertEquals("Select...", combo(n).getPromptText()));
        select.prop("rules")
                .is("null", (n, r) -> submits(n, r))
                .is("{required: true}", (n, r) -> blocks(n, r));
        select.prop("value")
                .is(q("slow"), (n, r) -> {
                    textShows(n, "Slow");
                    textHides(n, "Brisk");
                })
                .is("$pace", (n, r) -> {
                    textShows(n, "Brisk");
                    combo(n).getSelectionModel().select(0);
                    r.settle();
                    assertEquals("slow", r.view.getState().get("$pace"));
                    combo(n).getSelectionModel().select(1);
                    r.settle();
                });
        select.enums("size", v -> (n, r) -> onlyVariant(combo(n), "openui-select-", v, List.of("small", "medium", "large")));

        var selectItem = new Matrix.Fixture("SelectItem", false).arg("value", q("slow")).arg("label", q("Slow"))
                .wrap(call -> "Select(\"pace\", [" + call + ", SelectItem(\"brisk\", \"Brisk\")], null, null, $pace)")
                .extra("$pace = \"\"");
        selectItem.prop("value")
                .is(q("slow"), pickFirst("slow"))
                .is(q("crawl"), pickFirst("crawl"));
        selectItem.prop("label")
                .is(q("Slow"), (n, r) -> {
                    combo(n).getSelectionModel().select(0);
                    r.settle();
                    textShows(n, "Slow");
                })
                .is(q("Gentle"), (n, r) -> {
                    combo(n).getSelectionModel().select(0);
                    r.settle();
                    textShows(n, "Gentle");
                });

        var date = new Matrix.Fixture("DatePicker", false).arg("name", q("when"))
                .wrap(FormCases::inForm);
        date.prop("name")
                .is(q("when"), dateAndSend("when"))
                .is(q("depart"), dateAndSend("depart"));
        date.enums("mode", v -> (n, r) -> {
            assertEquals(v.equals("range") ? 2 : 1, Rig.all(n, DatePicker.class).size());
            if (v.equals("range")) accessibleText(Rig.first(n, DatePicker.class), "Field start date");
            else accessibleText(Rig.first(n, DatePicker.class), "Field");
        });
        date.prop("rules")
                .is("null", (n, r) -> submits(n, r))
                .is("{required: true}", (n, r) -> blocks(n, r));
        date.prop("value")
                .is(q("2026-03-02"), (n, r) -> assertEquals(LocalDate.of(2026, 3, 2), Rig.first(n, DatePicker.class).getValue()))
                .is(q("2026-07-14"), (n, r) -> assertEquals(LocalDate.of(2026, 7, 14), Rig.first(n, DatePicker.class).getValue()));

        var slider = new Matrix.Fixture("Slider", false).arg("name", q("budget")).arg("variant", q("continuous"))
                .arg("min", "0").arg("max", "100").arg("label", q("Budget"))
                .wrap(FormCases::inForm);
        slider.prop("name")
                .is(q("budget"), sliderAndSend("budget"))
                .is(q("spend"), sliderAndSend("spend"));
        slider.enums("variant", v -> (n, r) -> {
            Slider s = Rig.first(n, Slider.class);
            assertEquals(v.equals("discrete"), s.isSnapToTicks());
            assertEquals(v.equals("discrete"), s.isShowTickMarks());
        });
        slider.prop("min")
                .is("0", (n, r) -> {
                    assertEquals(0, Rig.first(n, Slider.class).getMin());
                    assertEquals(0, Rig.first(n, Slider.class).getValue(), "starts at min without a default");
                })
                .is("10", (n, r) -> assertEquals(10, Rig.first(n, Slider.class).getMin()));
        slider.prop("max")
                .is("100", (n, r) -> assertEquals(100, Rig.first(n, Slider.class).getMax()))
                .is("500", (n, r) -> {
                    assertEquals(500, Rig.first(n, Slider.class).getMax());
                    accessibleContains(Rig.first(n, Slider.class), "Budget");
                    assertTrue(Rig.first(n, Slider.class).getAccessibleHelp().contains("Range 0 to 500"));
                });
        slider.prop("step")
                .is("5", (n, r) -> assertEquals(5, Rig.first(n, Slider.class).getBlockIncrement()))
                .is("null", (n, r) -> assertEquals(1, Rig.first(n, Slider.class).getBlockIncrement()))
                .is("25", (n, r) -> assertEquals(25, Rig.first(n, Slider.class).getBlockIncrement()));
        slider.prop("defaultValue")
                .is("[30]", (n, r) -> {
                    assertEquals(30, Rig.first(n, Slider.class).getValue());
                    assertEquals("30", labelText(n, "openui-slider-value"));
                })
                .is("[20, 60]", (n, r) -> {
                    assertEquals(1, count(n, "openui-range-slider"));
                    assertTrue(Rig.all(n, Slider.class).stream().noneMatch(Node::isVisible) || Rig.all(n, Slider.class).isEmpty()
                            || Rig.all(n, Slider.class).get(0).getParent() == null);
                    textShows(n, "20");
                    textShows(n, "60");
                });
        slider.prop("label")
                .is(q("Budget"), (n, r) -> {
                    Label l = (Label) Rig.styledOne(n, "openui-label");
                    assertTrue(Rig.styled(n, "openui-label").stream().anyMatch(x -> "BUDGET".equals(((Label) x).getText())));
                    assertNotNull(l);
                })
                .is("null", (n, r) -> assertTrue(Rig.styled(n, "openui-label").stream()
                        .noneMatch(x -> "BUDGET".equals(((Label) x).getText()) && x.isVisible())));
        slider.prop("rules")
                .is("null", (n, r) -> submits(n, r))
                .is("{required: true}", (n, r) -> {
                    blocks(n, r);
                    Rig.first(n, Slider.class).setValue(42);
                    r.settle();
                    submits(n, r);
                });
        slider.prop("value")
                .is("[40]", (n, r) -> assertEquals(40, Rig.first(n, Slider.class).getValue()))
                .is("[70]", (n, r) -> assertEquals(70, Rig.first(n, Slider.class).getValue()));

        String boxes = "[CheckBoxItem(\"Bike\", \"Folding\", \"bike\"), CheckBoxItem(\"Dog\", \"Small\", \"dog\")]";
        var checks = new Matrix.Fixture("CheckBoxGroup", false).arg("name", q("extras")).arg("items", boxes)
                .wrap(FormCases::inForm);
        checks.prop("name")
                .is(q("extras"), checkAndSend("extras"))
                .is(q("addons"), checkAndSend("addons"));
        checks.prop("items")
                .is(boxes, (n, r) -> assertEquals(2, Rig.all(n, CheckBox.class).size()))
                .is("[CheckBoxItem(\"Bike\", \"Folding\", \"bike\")]", (n, r) -> assertEquals(1, Rig.all(n, CheckBox.class).size()));
        checks.prop("rules")
                .is("null", (n, r) -> submits(n, r))
                .is("{required: true}", (n, r) -> blocks(n, r));
        checks.prop("value")
                .is("{bike: true}", (n, r) -> assertEquals(List.of(true, false), selected(n)))
                .is("{bike: false, dog: true}", (n, r) -> assertEquals(List.of(false, true), selected(n)));

        var checkItem = new Matrix.Fixture("CheckBoxItem", false)
                .arg("label", q("Bike")).arg("description", q("Folding")).arg("name", q("bike"))
                .wrap(call -> "CheckBoxGroup(\"extras\", [" + call + "])");
        choiceItemCases(checkItem, CheckBox.class);
        checkItem.prop("name")
                .is(q("bike"), (n, r) -> {
                    Rig.first(n, CheckBox.class).setSelected(true);
                    r.settle();
                    assertTrue(String.valueOf(r.view.getState()).contains("bike"));
                    Rig.first(n, CheckBox.class).setSelected(false);
                })
                .is(q("dog"), (n, r) -> {
                    Rig.first(n, CheckBox.class).setSelected(true);
                    r.settle();
                    assertTrue(String.valueOf(r.view.getState()).contains("dog"));
                    Rig.first(n, CheckBox.class).setSelected(false);
                });
        checkItem.prop("defaultChecked")
                .is("true", (n, r) -> assertTrue(Rig.first(n, CheckBox.class).isSelected()))
                .is("false", (n, r) -> assertFalse(Rig.first(n, CheckBox.class).isSelected()));

        String radios = "[RadioItem(\"Train\", \"Slow\", \"train\"), RadioItem(\"Plane\", \"Fast\", \"plane\")]";
        var radio = new Matrix.Fixture("RadioGroup", false).arg("name", q("mode")).arg("items", radios)
                .wrap(FormCases::inForm);
        radio.prop("name")
                .is(q("mode"), radioAndSend("mode"))
                .is(q("transport"), radioAndSend("transport"));
        radio.prop("items")
                .is(radios, (n, r) -> assertEquals(2, Rig.all(n, RadioButton.class).size()))
                .is("[RadioItem(\"Train\", \"Slow\", \"train\"), RadioItem(\"Plane\", \"Fast\", \"plane\"), RadioItem(\"Boat\", \"Wet\", \"boat\")]",
                        (n, r) -> assertEquals(3, Rig.all(n, RadioButton.class).size()));
        radio.prop("defaultValue")
                .is(q("plane"), (n, r) -> assertEquals(List.of(false, true), radioSelected(n)))
                .is(q("train"), (n, r) -> assertEquals(List.of(true, false), radioSelected(n)))
                .is("null", (n, r) -> assertEquals(List.of(false, false), radioSelected(n)));
        radio.prop("rules")
                .is("null", (n, r) -> submits(n, r))
                .is("{required: true}", (n, r) -> blocks(n, r));
        radio.prop("value")
                .is(q("train"), (n, r) -> assertEquals(List.of(true, false), radioSelected(n)))
                .is(q("plane"), (n, r) -> assertEquals(List.of(false, true), radioSelected(n)));

        var radioItem = new Matrix.Fixture("RadioItem", false)
                .arg("label", q("Train")).arg("description", q("Slow")).arg("value", q("train"))
                .wrap(call -> "RadioGroup(\"mode\", [" + call + "], null, null, $mode)").extra("$mode = \"\"");
        choiceItemCases(radioItem, RadioButton.class);
        radioItem.prop("value")
                .is(q("train"), pickRadio("train"))
                .is(q("rail"), pickRadio("rail"));

        String switches = "[SwitchItem(\"Alerts\", \"By email\", \"alerts\"), SwitchItem(\"Digest\", \"Weekly\", \"digest\")]";
        var switchGroup = new Matrix.Fixture("SwitchGroup", false).arg("name", q("prefs")).arg("items", switches)
                .extra("$prefs = {alerts: true}");
        switchGroup.prop("name")
                .is(q("prefs"), (n, r) -> assertEquals(2, switchesOf(n).size()))
                .is(q("settings"), (n, r) -> {
                    fire(switchesOf(n).get(1));
                    r.settle();
                    assertTrue(String.valueOf(r.view.getState()).contains("digest"));
                    fire(switchesOf(n).get(1));
                });
        switchGroup.prop("items")
                .is(switches, (n, r) -> assertEquals(2, switchesOf(n).size()))
                .is("[SwitchItem(\"Alerts\", \"By email\", \"alerts\")]", (n, r) -> assertEquals(1, switchesOf(n).size()));
        switchGroup.enums("variant", v -> (n, r) -> {
            onlyVariant(n, "openui-card-", v, List.of("clear", "card", "sunk"));
            assertEquals(!v.equals("clear"), n.getStyleClass().contains("openui-card"));
        });
        switchGroup.prop("value")
                .is("$prefs", (n, r) -> {
                    assertEquals(List.of(true, false), switchesOf(n).stream().map(s -> s.isChecked()).toList());
                    fire(switchesOf(n).get(1));
                    r.settle();
                    assertEquals(true, ((java.util.Map<?, ?>) r.view.getState().get("$prefs")).get("digest"));
                    fire(switchesOf(n).get(1));
                    r.settle();
                })
                .is("{digest: true}", (n, r) -> assertEquals(List.of(false, true),
                        switchesOf(n).stream().map(s -> s.isChecked()).toList()));

        var switchItem = new Matrix.Fixture("SwitchItem", false)
                .arg("label", q("Alerts")).arg("description", q("By email")).arg("name", q("alerts"))
                .wrap(call -> "SwitchGroup(\"prefs\", [" + call + "])");
        switchItem.prop("label")
                .is(q("Alerts"), (n, r) -> {
                    assertEquals("Alerts", labelText(n, "openui-choice-label"));
                    accessibleText(switchesOf(n).get(0), "Alerts");
                })
                .is("null", (n, r) -> accessibleText(switchesOf(n).get(0), "alerts"));
        switchItem.prop("description")
                .is(q("By email"), (n, r) -> {
                    assertEquals("By email", labelText(n, "openui-choice-desc"));
                    assertEquals("By email", switchesOf(n).get(0).getAccessibleHelp());
                })
                .is("null", (n, r) -> assertEquals(0, count(n, "openui-choice-desc")));
        switchItem.prop("name")
                .is(q("alerts"), (n, r) -> accessibleText(switchesOf(n).get(0), "Alerts"))
                .is(q("news"), (n, r) -> {
                    fire(switchesOf(n).get(0));
                    r.settle();
                    assertTrue(String.valueOf(r.view.getState()).contains("news"));
                    fire(switchesOf(n).get(0));
                });
        switchItem.prop("defaultChecked")
                .is("true", (n, r) -> assertTrue(switchesOf(n).get(0).isChecked()))
                .is("false", (n, r) -> assertFalse(switchesOf(n).get(0).isChecked()));

        String chipItems = "[ChipItem(\"hike\", \"Hike\"), ChipItem(\"swim\", \"Swim\")]";
        var chips = new Matrix.Fixture("Chips", false).arg("name", q("plans")).arg("type", q("multiple")).arg("items", chipItems)
                .wrap(FormCases::inForm);
        selectionCases(chips, chipItems, "[ChipItem(\"hike\", \"Hike\"), ChipItem(\"swim\", \"Swim\"), ChipItem(\"nap\", \"Nap\")]",
                "openui-chip", "openui-chip-selected");

        var chip = new Matrix.Fixture("ChipItem", false).arg("value", q("hike")).arg("label", q("Hike"))
                .wrap(call -> "Chips(\"plans\", \"multiple\", [" + call + ", ChipItem(\"swim\", \"Swim\")])");
        optionItemCases(chip, "openui-chip", "openui-chip-selected", "label");
        chip.prop("icon")
                .is("Icon(\"star\")", (n, r) -> {
                    Pane first = (Pane) Rig.styledOne(n, "openui-chip");
                    assertEquals(2, first.getChildren().size(), "icon then label");
                    assertNull(first.getChildren().get(0).getAccessibleText(), "icon is decorative");
                })
                .is("null", (n, r) -> assertEquals(1, ((Pane) Rig.styledOne(n, "openui-chip")).getChildren().size()));

        String cardItems = "[OptionCard(\"std\", \"Standard\", \"3 days\"), OptionCard(\"exp\", \"Express\", \"Next day\")]";
        var cards = new Matrix.Fixture("OptionCards", false).arg("name", q("ship")).arg("type", q("single")).arg("items", cardItems)
                .wrap(FormCases::inForm);
        selectionCases(cards, cardItems, "[OptionCard(\"std\", \"Standard\"), OptionCard(\"exp\", \"Express\"), OptionCard(\"pick\", \"Pickup\")]",
                "openui-option-card", "openui-option-card-selected");

        var card = new Matrix.Fixture("OptionCard", false).arg("value", q("std")).arg("title", q("Standard"))
                .wrap(call -> "OptionCards(\"ship\", \"single\", [" + call + ", OptionCard(\"exp\", \"Express\")])");
        optionItemCases(card, "openui-option-card", "openui-option-card-selected", "title");
        card.prop("subtitle")
                .is(q("3 days"), (n, r) -> {
                    Node first = Rig.styledOne(n, "openui-option-card");
                    assertEquals("3 days", labelText(first, "openui-option-card-subtitle"));
                    assertEquals("3 days", first.getAccessibleHelp());
                })
                .is("null", (n, r) -> assertTrue(Rig.styled(Rig.styledOne(n, "openui-option-card"), "openui-option-card-subtitle")
                        .stream().noneMatch(Node::isVisible)));
        card.prop("topContent")
                .is("Icon(\"truck\")", (n, r) -> assertFalse(Rig.styled(Rig.styledOne(n, "openui-option-card"), "openui-icon").isEmpty()
                        && Rig.all(Rig.styledOne(n, "openui-option-card"), javafx.scene.shape.SVGPath.class).isEmpty(), "icon drawn"))
                .is("Image(\"Van\", " + q(PNG) + ")", (n, r) -> ContentCases.shownImage(Rig.styledOne(n, "openui-option-card")))
                .is("null", (n, r) -> assertTrue(Rig.all(Rig.styledOne(n, "openui-option-card"), javafx.scene.image.ImageView.class).isEmpty()));

        var buttonF = new Matrix.Fixture("Button", false).arg("label", q("Save")).extra("$n = 1");
        buttonF.prop("label")
                .is(q("Save"), (n, r) -> {
                    assertEquals("Save", ((Button) n).getText());
                    accessibleText(n, "Save");
                    ((Button) n).fire();
                    assertEquals("continue_conversation", last(r).type());
                    assertEquals("Save", last(r).humanFriendlyMessage());
                })
                .is(q("Book"), (n, r) -> assertEquals("Book", ((Button) n).getText()));
        buttonF.prop("action")
                .is("null", (n, r) -> {
                    ((Button) n).fire();
                    assertEquals("Save", last(r).humanFriendlyMessage());
                })
                .is("@ToAssistant(\"Book the cabin\")", (n, r) -> {
                    ((Button) n).fire();
                    assertEquals("continue_conversation", last(r).type());
                    assertEquals("Book the cabin", last(r).humanFriendlyMessage());
                })
                .is("@OpenUrl(\"https://example.com/map\")", (n, r) -> {
                    ((Button) n).fire();
                    assertEquals("https://example.com/map", r.opened.get(r.opened.size() - 1));
                })
                .is("Action([@Set($n, 2)])", (n, r) -> {
                    ((Button) n).fire();
                    r.settle();
                    assertEquals(2L, ((Number) r.view.getState().get("$n")).longValue());
                });
        buttonF.enums("variant", v -> (n, r) -> onlyVariant(n, "openui-btn-", v, List.of("primary", "secondary", "tertiary")));
        buttonF.enums("type", v -> (n, r) -> {
            assertEquals(v.equals("destructive"), n.getStyleClass().contains("openui-btn-destructive"));
            assertEquals(v.equals("destructive") ? "Destructive action" : null, n.getAccessibleHelp());
        });
        buttonF.enums("size", v -> (n, r) -> onlyVariant(n, "openui-btn-", v, SIZES));

        var buttons = new Matrix.Fixture("Buttons", false).arg("buttons", "[Button(\"Save\"), Button(\"Cancel\")]");
        buttons.prop("buttons")
                .is("[Button(\"Save\"), Button(\"Cancel\")]", (n, r) -> assertEquals(2, ((Pane) n).getChildren().size()))
                .is("[Button(\"Save\")]", (n, r) -> assertEquals(1, ((Pane) n).getChildren().size()));
        buttons.prop("direction")
                .is(q("row"), (n, r) -> assertInstanceOf(FlowPane.class, n))
                .is(q("column"), (n, r) -> assertInstanceOf(VBox.class, n))
                .rebuilds("A row of buttons wraps in a FlowPane and a column is a VBox, so the pane is replaced.");

        var iconButton = new Matrix.Fixture("IconButton", false).arg("name", q("Refresh")).arg("icon", "Icon(\"refresh-cw\")")
                .extra("$n = 1");
        iconButton.prop("name")
                .is(q("Refresh"), (n, r) -> {
                    accessibleText(n, "Refresh");
                    assertEquals("Refresh", ((Button) n).getTooltip().getText());
                })
                .is(q(""), (n, r) -> {
                    accessibleText(n, "refresh cw");
                    assertNull(((Button) n).getTooltip());
                });
        iconButton.prop("icon")
                .is("Icon(\"refresh-cw\")", (n, r) -> {
                    assertNotNull(((Button) n).getGraphic());
                    assertFalse(((Button) n).getGraphic().isFocusTraversable());
                })
                .is("Icon(\"trash\")", (n, r) -> assertNotNull(((Button) n).getGraphic()));
        iconButton.prop("action")
                .is("null", (n, r) -> {
                    ((Button) n).fire();
                    assertEquals("continue_conversation", last(r).type());
                })
                .is("@ToAssistant(\"Refresh data\")", (n, r) -> {
                    ((Button) n).fire();
                    assertEquals("Refresh data", last(r).humanFriendlyMessage());
                })
                .is("Action([@Set($n, 3)])", (n, r) -> {
                    ((Button) n).fire();
                    r.settle();
                    assertEquals(3L, ((Number) r.view.getState().get("$n")).longValue());
                });
        iconButton.enums("variant", v -> (n, r) -> onlyVariant(n, "openui-btn-", v, List.of("primary", "secondary", "tertiary")));
        iconButton.enums("size", v -> (n, r) -> onlyVariant(n, "openui-btn-", v, SIZES));
        iconButton.enums("shape", v -> (n, r) -> assertEquals(v.equals("circle"), n.getStyleClass().contains("openui-icon-btn-circle")));

        return List.of(form, control, label, input, area, select, selectItem, date, slider, checks, checkItem,
                radio, radioItem, switchGroup, switchItem, chips, chip, cards, card, buttonF, buttons, iconButton);
    }

    static Matrix.Check selectAndSend(String name) {
        return (n, r) -> {
            combo(n).getSelectionModel().select(0);
            r.settle();
            submit(n, r);
            assertTrue(String.valueOf(last(r).formState()).contains(name));
        };
    }

    static Matrix.Check pickFirst(String value) {
        return (n, r) -> {
            combo(n).getSelectionModel().select(0);
            r.settle();
            assertEquals(value, r.view.getState().get("$pace"));
            combo(n).getSelectionModel().clearSelection();
        };
    }

    static Matrix.Check dateAndSend(String name) {
        return (n, r) -> {
            Rig.first(n, DatePicker.class).setValue(LocalDate.of(2026, 5, 1));
            r.settle();
            submit(n, r);
            String payload = String.valueOf(last(r).formState());
            assertTrue(payload.contains(name) && payload.contains("2026-05-01"), payload);
        };
    }

    static Matrix.Check sliderAndSend(String name) {
        return (n, r) -> {
            Rig.first(n, Slider.class).setValue(42);
            r.settle();
            submit(n, r);
            String payload = String.valueOf(last(r).formState());
            assertTrue(payload.contains(name) && payload.contains("42"), payload);
        };
    }

    static Matrix.Check checkAndSend(String name) {
        return (n, r) -> {
            CheckBox box = Rig.first(n, CheckBox.class);
            box.setSelected(true);
            r.settle();
            submit(n, r);
            String payload = String.valueOf(last(r).formState());
            assertTrue(payload.contains(name) && payload.contains("bike"), payload);
            box.setSelected(false);
            r.settle();
        };
    }

    static Matrix.Check radioAndSend(String name) {
        return (n, r) -> {
            Rig.all(n, RadioButton.class).get(1).fire();
            r.settle();
            submit(n, r);
            String payload = String.valueOf(last(r).formState());
            assertTrue(payload.contains(name) && payload.contains("plane"), payload);
        };
    }

    static Matrix.Check pickRadio(String value) {
        return (n, r) -> {
            Rig.first(n, RadioButton.class).fire();
            r.settle();
            assertEquals(value, r.view.getState().get("$mode"));
        };
    }

    static List<Boolean> selected(Node n) {
        return Rig.all(n, CheckBox.class).stream().map(CheckBox::isSelected).toList();
    }

    static List<Boolean> radioSelected(Node n) {
        return Rig.all(n, RadioButton.class).stream().map(RadioButton::isSelected).toList();
    }

    static List<AccessibilitySupport.AccessibleToggleSwitch> switchesOf(Node n) {
        return Rig.all(n, AccessibilitySupport.AccessibleToggleSwitch.class);
    }

    /** Label and description of CheckBoxItem and RadioItem rows. */
    static void choiceItemCases(Matrix.Fixture f, Class<? extends Node> control) {
        f.prop("label")
                .is(q("Bike"), (n, r) -> {
                    assertEquals("Bike", labelText(n, "openui-choice-label"));
                    accessibleText(Rig.first(n, control), "Bike");
                })
                .is(q("Kayak"), (n, r) -> accessibleText(Rig.first(n, control), "Kayak"));
        f.prop("description")
                .is(q("Folding"), (n, r) -> {
                    assertEquals("Folding", labelText(n, "openui-choice-desc"));
                    assertEquals("Folding", Rig.first(n, control).getAccessibleHelp());
                })
                .is(q(""), (n, r) -> assertEquals(0, count(n, "openui-choice-desc")));
    }

    /** name, type, items, rules and defaultValue for Chips and OptionCards. */
    static void selectionCases(Matrix.Fixture f, String items, String more, String itemClass, String selectedClass) {
        f.prop("name")
                .is(q("plans"), pickAndSend("plans", itemClass))
                .is(q("choice"), pickAndSend("choice", itemClass));
        f.enums("type", v -> (n, r) -> {
            List<Node> all = Rig.styled(n, itemClass);
            fire(all.get(0));
            fire(all.get(1));
            r.settle();
            long picked = all.stream().filter(x -> x.getStyleClass().contains(selectedClass)).count();
            assertEquals(v.equals("multiple") ? 2 : 1, picked, "selected after two picks");
            for (Node x : all) if (x.getStyleClass().contains(selectedClass)) fire(x);
            r.settle();
        });
        f.prop("items")
                .is(items, (n, r) -> assertEquals(2, count(n, itemClass)))
                .is(more, (n, r) -> assertEquals(3, count(n, itemClass)));
        f.prop("rules")
                .is("null", (n, r) -> submits(n, r))
                .is("{required: true}", (n, r) -> blocks(n, r));
        String a = items.contains("hike") ? "hike" : "std";
        String b = items.contains("hike") ? "swim" : "exp";
        var defaults = f.prop("defaultValue")
                .initial("The default seeds the selection once; afterwards the form keeps the user's choice.")
                .is(q(b), (n, r) -> assertSelected(n, itemClass, selectedClass, List.of(false, true)))
                .is("null", (n, r) -> assertSelected(n, itemClass, selectedClass, List.of(false, false)));
        if (items.contains("hike")) {
            defaults.is("[" + q(a) + ", " + q(b) + "]", (n, r) -> assertSelected(n, itemClass, selectedClass, List.of(true, true)));
        }
    }

    static void assertSelected(Node n, String itemClass, String selectedClass, List<Boolean> expected) {
        assertEquals(expected, Rig.styled(n, itemClass).stream()
                .map(x -> x.getStyleClass().contains(selectedClass)).toList().subList(0, expected.size()));
    }

    static Matrix.Check pickAndSend(String name, String itemClass) {
        return (n, r) -> {
            Node first = Rig.styled(n, itemClass).get(0);
            fire(first);
            r.settle();
            submit(n, r);
            String payload = String.valueOf(last(r).formState());
            assertTrue(payload.contains(name), payload);
            fire(first);
            r.settle();
        };
    }

    /** value, label or title, and disabled for ChipItem and OptionCard. */
    static void optionItemCases(Matrix.Fixture f, String itemClass, String selectedClass, String textProp) {
        f.prop("value")
                .is(q("first"), (n, r) -> pickValue(n, r, itemClass, "first"))
                .is(q("other"), (n, r) -> pickValue(n, r, itemClass, "other"));
        f.prop(textProp)
                .is(q("Hike"), (n, r) -> {
                    accessibleText(Rig.styledOne(n, itemClass), "Hike");
                    textShows(Rig.styledOne(n, itemClass), "Hike");
                })
                .is(q("Climb"), (n, r) -> accessibleText(Rig.styledOne(n, itemClass), "Climb"));
        f.prop("disabled")
                .is("true", (n, r) -> {
                    Node first = Rig.styledOne(n, itemClass);
                    assertTrue(first.isDisabled());
                    fire(first);
                    assertFalse(first.getStyleClass().contains(selectedClass), "a disabled option cannot be picked");
                })
                .is("false", (n, r) -> assertFalse(Rig.styledOne(n, itemClass).isDisabled()));
    }

    static void pickValue(Node n, Rig r, String itemClass, String value) {
        Node first = Rig.styledOne(n, itemClass);
        fire(first);
        r.settle();
        assertTrue(String.valueOf(r.view.getState()).contains(value), () -> String.valueOf(r.view.getState()));
        fire(first);
        r.settle();
    }
}
