package dev.openuifx.adapter;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static dev.openuifx.adapter.FuzzStep.*;

/**
 * Minimized traces found by {@link StreamingFuzzTest}, one per bug. Each replays the shrunk
 * program, chunks and events and checks every invariant after every flush. See docs/streaming-report.md.
 */
class StreamingFuzzRegressionTest {
    /** Typing a non-date into a DatePicker editor threw DateTimeParseException when focus moved on. */
    @Test void invalidDateTextDoesNotThrowOnBlur() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("root = Card([Form(\"f\", Buttons([]), [FormControl(\"x\", Input(\"a\")), FormControl(\"d\", in19)])])\n"
                        + "in19 = DatePicker(\"d\", \"range\", null, $d3)\n"),
                finish(),
                flush(),
                type(1, 2, 0, "a"),
                focus(0),
                flush());
    }

    /** A setState issued before the user typed was applied at the next flush and replaced the newer edit. */
    @Test void earlierHostUpdateKeepsLaterUserEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("root = Card([s1, Form(\"s1\", bs7, [FormControl(\"s0\", TextArea(\"4\", n, 4,, $s1))c6]),1])\nbs7= Buttons(["),
                flush(),
                setState(map("$s1", null)),
                type(3, 3, 4, "é"),
                flush());
    }

    /** After a host merge of a whole group, the next toggle brought back a sibling's pre-merge value. */
    @Test void toggleAfterHostMergeKeepsMergedSiblings() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([s1,\n  s3,\n  Form(\"s4\", Buttons([b30, b31, Button(\"s3\", @Run(m22))]), [fc26,\n"
                        + "  FormControl(\"s2\", SwitchGroup(\"s1\", [SwitchItem(\"s0\", \" \", \"v0\", true), SwitchItem(\"s7\", \"s6\", \"v1\", true),"
                        + " SwitchItem(\"s5\", \"s4\", \"v2\", false)], \"s3\")),\n  FormControl(\"s2\", in29)]),\n"
                        + "  Form(\"s1\", Buttons([Button(\"s0\", Action([@R"),
                flush(),
                toggle(5),
                setState(map("s4", map("s1", map("value", map("v0", true, "v1", true, "v2", true))))),
                flush(),
                toggle(3),
                flush());
    }

    @Test void checkboxAfterHostMergeKeepsMergedSiblings() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Card([fdate2\"s7\"Quote \\\"s6\", SwitchGroup(\"s5\", [SwitchItem(\"s4\"\"s3\", \"v0\", true),"
                        + " SwitchItem(\"s2\", \"s1\", \"v1\", false)], \"s0\")),\n  fc6,\n  fc8])\n"),
                flush(),
                toggle(3),
                setState(map("s5", map("value", map("v0", true, "v1", true)))),
                flush(),
                toggle(4),
                flush());
    }

    /**
     * Text typed before a binding arrived moved to the binding while its name was still
     * streaming, and the state listener announced the empty state as a user edit.
     */
    @Test void streamingBindingNameDoesNotAnnounceEmptyState() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Form(\"s4\", Buttons([b4, Button(\"s3\"))]), [Fo3 = Input(\"s2\", \"s1\", \"p"),
                flush(),
                type(0, 3, 1, "a"),
                flush(),
                push("assword\", null, $s"),
                flush());
    }

    /** A component assigned to a $variable leaked UINode objects through getState(). */
    @Test void componentValuedStateStaysJson() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push(" \"sy\"])\n$m3 = { = FormControl(\"s0\", DatePicker(\"a"),
                flush(),
                focus(4),
                flush());
    }

    /** A host update to a form, issued before the user typed into one of its fields, replaced that field at the flush. */
    @Test void earlierHostFormUpdateKeepsLaterFieldEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Form(\"f\", Buttons([]), [FormControl(\"A\", Input(\"a\")), FormControl(\"B\", Input(\"b\"))])\n"),
                finish(),
                flush(),
                type(0, 0, 0, "first"),
                flush(),
                setState(map("f", map("a", map("value", "host-a"), "b", map("value", "host-b")))),
                type(1, 0, 0, "mine"),
                flush());
    }

    /** The same for a field outside any form, whose state is {value: ...}: the host replaced the newer typing. */
    @Test void earlierHostUpdateKeepsLaterStandaloneFieldEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Input(\"s\")])\n"),
                finish(),
                flush(),
                type(0, 0, 0, "first"),
                flush(),
                setState(map("s", map("value", "host"))),
                type(0, 1, 0, "a"),
                flush());
    }

    /** A streamed date replaced the text being typed into the DatePicker editor. */
    @Test void streamedDateWaitsForTypedDraft() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([DatePicker(\"d\", \"single\", null, $d)])\n$d = \"2026-05-0"),
                flush(),
                type(0, 0, 0, "2027-01-0"),
                push("5\"\n"),
                flush(),
                finish(),
                flush());
    }

    /**
     * An EditableTable text cell holding a line break never matched its TextField, which drops
     * the break, so every update reset the text and the caret.
     */
    @Test void lineBreakCellKeepsSelection() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("root = Card([EditableTable(\"t\", [{type: \"text\", key: \"a\", header: \"A\"}, {type: \"text\", key: \"b\", header: \"B\"}],"
                        + " [{id: \"r1\", values: [\"Line\\nbreak\", \"x\"]}]), TextContent($z)])\n"),
                flush(),
                select(0, 2, 4),
                push("$z = \"q\"\n"),
                flush(),
                finish(),
                flush());
    }

    /**
     * A switch group in a tab shown again kept the pending edit but forgot which items the user
     * had toggled, so the next toggle reset the earlier one to its default.
     */
    @Test void remountedGroupKeepsEarlierToggle() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Tabs([TabItem(\"a\", \"A\", [Form(\"f\", Buttons([]), [FormControl(\"L\", SwitchGroup(\"g\","
                        + " [SwitchItem(\"x\", \"\", \"v0\", false), SwitchItem(\"y\", \"\", \"v1\", false)]))])]),"
                        + " TabItem(\"b\", \"B\", [TextContent(\"b\")])])\n"),
                flush(),
                toggle(1),
                flush(),
                tab(1, false),
                flush(),
                tab(0, false),
                flush(),
                toggle(0),
                flush(),
                finish(),
                flush());
    }

    /** The same after a host value for the group: an item the user set back to false stays false. */
    @Test void remountedGroupKeepsToggleAgainstHostValue() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Tabs([TabItem(\"a\", \"A\", [Form(\"f\", Buttons([]), [FormControl(\"L\", SwitchGroup(\"g\","
                        + " [SwitchItem(\"x\", \"\", \"v0\", false), SwitchItem(\"y\", \"\", \"v1\", false)]))])]),"
                        + " TabItem(\"b\", \"B\", [TextContent(\"b\")])])\n"),
                flush(),
                setState(map("f", map("g", map("value", map("v0", true, "v1", true))))),
                flush(),
                toggle(0),
                flush(),
                tab(1, false),
                flush(),
                tab(0, false),
                flush(),
                toggle(1),
                flush());
    }

    /**
     * A complete field counted as still streaming whenever the text ended with its name, as in an
     * unrelated Slider("pass4 that had just begun. Its edit left getState().
     */
    @Test void unrelatedOpenLiteralLeavesCompleteFieldAlone() throws Exception {
        for (String name : new String[]{"pass4", "s4"}) {
            FuzzRunner.replay(FuzzLib.STANDARD,
                    push("root = Stack([s1])\nin5 = CheckBoxGroup(\"" + name + "\", [CheckBoxItem(\"s3\", \"s2\", \"v0\", true)])\n"
                            + "f2 = Form(\"s7\", Buttons([]), [FormControl(\"s1\", in5)])\ns1 = Card([f2])\n"),
                    flush(),
                    toggle(0),
                    push(" Slider(\"pass4"),
                    flush());
        }
    }

    /** A host value that is not a date left a stale date in the DatePicker after finish. */
    @Test void malformedDateStateClearsPicker() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Tabs([tab2]1, \"s4\"), fc14])])\n$d0 = \"2026-09-15\"\nfc14 = FormControl(\"s2\", in13)\n"),
                flush(),
                setState(map("$d0", "100% done")),
                push("in13 = DatePicker(\"s1\", \"s0\", {required: true}, $d0)\n"),
                finish());
    }

    /** A response that ended between a button's label and its action sent the label to the assistant. */
    @Test void buttonCutBeforeItsActionStaysInert() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("s1 = Stack([Buttons([Button(\"s0\", "),
                finish(),
                flush(),
                click(2, false));
    }

    /** A host setState for a $variable two groups share replaced a toggle made after the call. */
    @Test void earlierHostUpdateKeepsLaterGroupToggle() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([SwitchGroup(\"g\", [SwitchItem(\"a\", \"A\", \"v0\"), SwitchItem(\"b\", \"B\", \"v1\"), SwitchItem(\"c\", \"C\", \"v2\")], null, $m),\n"
                        + "  SwitchGroup(\"h\", [SwitchItem(\"a\", \"A\", \"v0\"), SwitchItem(\"b\", \"B\", \"v1\")], null, $m)])\n"),
                flush(),
                toggle(3),
                setState(map("$m", map("v0", false, "v1", false))),
                toggle(2),
                flush());
    }

    /** A range DatePicker kept a picked date after a later host write set its field to a non-date. */
    @Test void rangeDateClearsForMalformedHostValue() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Form(\"f\", Buttons([]), [FormControl(\"D\", DatePicker(\"d\", \"range\"))])\n"),
                flush(),
                pick(0, 71),
                setState(map("f", map("d", map("value", "soon")))),
                finish());
    }

    /** A host value that an Input shows as its current text, once line breaks are dropped, moved the selection. */
    @Test void lineBreakInputValueKeepsSelection() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Input(\"s\", \"\", null, null, $s)])\n"),
                flush(),
                type(0, 0, 0, "Line\nbreak"),
                select(0, 1, 3),
                setState(map("$s", "Line\nbreak")),
                flush());
    }

    /** A draft typed while its binding streamed replaced a later choice in another control bound to the same $variable. */
    @Test void earlierDraftKeepsLaterChoiceOnSharedBinding() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Select(\"s\", [SelectItem(\"v0\", \"V\")], null, null, $x), Input(\"t\", null, null, null,"),
                flush(),
                type(0, 2, 0, "a"),
                choose(0, 0),
                push(" $x)])\n"),
                flush());
    }

    /** Unmasking an Input once its type streamed past "p" threw a NullPointerException from CSS after styles were applied. */
    @Test void unmaskingStyledInputDoesNotThrow() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("$open = true\nroot = Stack([Button(\"b\"), Modal(\"m\", $open, [Form(\"f\", Buttons([]), [FormControl(\"c\", Input(\"s\", \"x"),
                flush(),
                click(0, false),
                push("\", \"te"),
                flush());
    }

    /** A range DatePicker redefined as "single" dropped focus while the user typed into its end date. */
    @Test void rangeToSingleKeepsFocusInPicker() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Form(\"f\", Buttons([]), [FormControl(\"D\", d)])])\nd = DatePicker(\"d\", \"range\")\nd = DatePicker(\"d\""),
                flush(),
                type(1, 0, 0, "a"),
                push(", \"single\")\n"),
                flush());
    }

    /**
     * A checkbox toggled while its name literal streamed keeps its value under the completed name,
     * while the next item streams in under the old, empty name. This guards the fuzzer's check:
     * the renderer was right, and the check took the new item for the toggled one.
     */
    @Test void toggledItemKeepsValueUnderCompletedName() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Form(\"f\", Buttons([]), [FormControl(\"L\", CheckBoxGroup(\"g\", [CheckBoxItem(\"A\", \"\", \""),
                flush(),
                toggle(0),
                push("v0\"), CheckBoxItem(\"B\", \"\", \""),
                flush());
    }

    /** A second, still streaming OptionCards on the same field had no type yet and narrowed the user's list to one value. */
    @Test void streamingCardsOnSameFieldKeepMultipleSelection() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([OptionCards(\"n\", \"multiple\", [OptionCard(\"v0\", \"A\")]), Text"),
                flush(),
                toggle(0),
                push("Content(\"x\"), OptionCards(\"n\", n"),
                flush());
    }

    /**
     * A second group whose name literal was still open with the same text made the first group's
     * complete name provisional, and getState() showed the host's value instead of the user's toggle.
     */
    @Test void sameNameStreamingLaterLeavesCompleteFieldAlone() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Form(\"f\", Buttons([]), [FormControl(\"A\", CheckBoxGroup(\"g\", [CheckBoxItem(\"a\", \"\", \"v0\")])), Text"),
                setState(map("f", map("g", map("value", map("v0", false))))),
                flush(),
                toggle(0),
                push("Content(\"x\"), FormControl(\"B\", CheckBoxGroup(\"g"),
                flush());
    }

    /**
     * OptionCards redefined from "multiple" to "single" keep the user's last chosen card as the
     * value. This guards the fuzzer's check: the renderer was right to narrow the list.
     */
    @Test void cardsRedefinedAsSingleKeepLastChoice() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([c])\nc = OptionCards(\"n\", \"multiple\", [OptionCard(\"v0\", \"A\")])\nc = OptionCards(\"n\", "),
                flush(),
                toggle(0),
                push("\"single\", [OptionCard(\"v0\", \"A\")])\n"),
                flush());
    }

    /**
     * Unparsed text in a DatePicker editor goes when the editor commits on losing focus, and a
     * host value that waited for the commit shows, even if focus returns before the next flush.
     * This guards the fuzzer's check, which judged the text by where focus was at the flush.
     */
    @Test void dateDraftGoesWhenEditorBlursAndRefocuses() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("s24 = Form(\"s3\", Buttons([Button(\"\u65e5\u672c\", Act($s0), Url(\"htt\"), @t($s), \"t\")\"End\"),"),
                push("fc33, FormControl(\"s2\", (\"[])\",])\"s1\", }, $d)in27 = DatePicker(\"s26\", \"s\", null, $d1)\n"
                        + "ro = Card([s1 s24, RadioGroup(\"e\", [RadioItem(\"s0\"\"\u30c8\","),
                flush(),
                pick(2, 343),
                push(" \"v"),
                type(2, 2, 0, "a"),
                setState(map("$s", null, "$d1", " ")),
                flush(),
                type(4, 0, 0, "a"),
                toggle(3),
                focus(5),
                flush());
    }

    /**
     * A tab switch mounted a text area whose binding $s2 was still streaming, which hides its
     * draft until the binding completes, so the host's older value showed again. That is no user
     * edit for the listener, and the draft reaches $s2 once the name is complete. This guards the
     * fuzzer's check.
     */
    @Test void tabSwitchHidingDraftIsNoUserEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("$s2 = \"P"),
                setState(map("$fuzz", "Price $12.50")),
                push("t\"te: \"@)\"}))])\ntab13 =TabItem(\"\", \"Pr.50\", [Fo), fc21]])\ntab2 = TabItem(\"t1\", \"\", [St])\not = Stack([Tabs([tab2, tab13]),"),
                flush(),
                push("])\nfc21 = FormControl(\"\", TextArea(\""),
                flush(),
                push("0\","),
                type(4, 0, 5, "é"),
                flush(),
                push(" \"Quote \\\"s0\", 3"),
                setState(map("$fuzz", "Rocket 🚀 launch", "0", map("value", " "))),
                push(", "),
                type(7, 2, 0, "a"),
                push(", $s2"),
                tab(4, false),
                flush(),
                tab(1, true),
                flush(),
                push(")])\n"),
                flush(),
                finish(),
                flush());
    }

    /**
     * Two modals that open in the same frame stack in tree order, while the fresh render opens
     * the one its state declaration opens first. This guards the fuzzer's check, which compared
     * the stacking of the modal windows instead of their content.
     */
    @Test void modalsOpenedTogetherMatchFreshRender() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("$a = false\n$b = true\nroot = Stack([Modal(\"A\", $a, [TextContent(\"a\")]), Modal(\"B\", $b, [TextContent(\"b\")])])\n"),
                flush(),
                setState(map("$b", false)),
                flush(),
                setState(map("$a", true, "$b", true)),
                finish());
    }

    /** A range DatePicker redefined as single dropped the end date when the user had picked only that. */
    @Test void rangeToSingleKeepsPickedEndDate() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Form(\"f\", Buttons([]), [FormControl(\"D\", d)])])\nd = DatePicker(\"d\", \"range\")\nd = DatePicker(\"d\""),
                flush(),
                pick(1, 39),
                push(")\n"),
                flush());
    }

    /**
     * Closing a modal writes false to its $variable, the same value a host setState queued just
     * before. The close is still the user's edit, and the listener rightly fires. This guards the
     * fuzzer's check, which once took the change for the host's.
     */
    @Test void closingModalAfterHostCloseIsUserEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("$open = true\nroot = Stack([Modal(\"m\", $open, [TextContent(\"x\")])])\nx = Text"),
                flush(),
                setState(map("$open", false)),
                click(0, false),
                flush());
    }

    /**
     * A table's columns render while streaming, and the finished program has none. The user's cell
     * goes with its column, as a dropped field does, and the row keeps the program's value there.
     * This guards the fuzzer's check.
     */
    @Test void droppedColumnTakesItsCell() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("ot = Stack([s1, s15], "),
                patch("bs25 = Buttons([b55, b56, b57])"),
                push("\"s5\", \"m\")\nin4 = EditableTable(\"s4\", [{type: \"s3\", key: \"k\", header: \"10e\"}, {type: \"s2\", key: \"n\", header: \"N\"}], [{id: \"r1\", values: [\"\", 609]}])\nfc5 = FormControl(\"s1\", in4)\nbs11 = Buttons([Button(\"s8\", @ToAssistant(\"s7\"), \"s6\"), b12, Button(\"s5\", @OpenUrl(\"s4\"))])\ns1 = Form(\"s3\", bs11, [fc5, fc7,Ed"),
                flush(),
                type(0, 3, 0, "a"),
                finish(),
                flush());
    }

    /**
     * A partial row parsed while streaming is gone from the later program, and the user's edit of
     * it goes with it: the program owns its rows. This guards the fuzzer's check.
     */
    @Test void deletedRowTakesItsEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([s1, s3, s28], \"s6\",(\"s5\", But(\"s4\", AcAssistant(\"ro\"), @Reset($s1)])),\n  b13,\"re\", , \"s3\")])\ns3 = Card([f@ToAssistant(it.name)) = EditableTable(\"s2\", [\"k\"er: \"N\"}], [{id:: [\"{b"),
                flush(),
                push("ens)\", -30]}])\nControl(\"\u65e5\u672c6\", , \"s0\"), "),
                type(5, 0, 0, "a"),
                flush());
    }

    /**
     * A complete button from @Each data showed the same label as a truncated Button literal in an
     * unreferenced statement, and its action rightly ran. This guards the fuzzer's check, which
     * judged the click by label alone.
     */
    @Test void dataButtonSharingTruncatedLabelMayFire() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([s1,\n  Accordion([AccordionItem(\"a8\", \"s5\", [Stack(@Each($items9, \"it\", Button(it.name, @ToAssistant(it.name))))])])], \"s4\", \"m\")\n$items9 = [{name: \"s3\"}, {name: \"root = Stack([])\"}]\nf3 = Form(\"s1\", Buttons([b7, Button(\"root = Stack([])\", @ToAssis"),
                finish(),
                flush(),
                click(7, true));
    }

    /**
     * The fixture library's input kept its typed text after a newer host value replaced it in the
     * state. It now skips only the echo of its own edit, as the standard fields do.
     */
    @Test void fixtureInputTakesNewerHostValue() throws Exception {
        FuzzRunner.replay(FuzzLib.FIXTURES,
                push("root = Stack([a, b, t])\na = Input(\"a\", @Up"),
                setState(map("$fuzz", "Rocket \ud83d\ude80 launch")),
                push("($unset))\n"),
                flush(),
                type(1, 1, 0, "a"),
                setState(map("$fuzz", "\"\"", "a", map("value", "\"\""))),
                finish(),
                flush());
    }

    /**
     * Text typed into an unbound input, whose binding then streamed in, waited for the binding
     * name hidden from getState(). When its accordion section closed before the name completed,
     * nothing moved the draft to the binding until finish(), so the value was gone meanwhile
     * (seed 6004810).
     */
    @Test void draftReachesBindingThatCompletesWhileHidden() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Accordion([AccordionItem(\"x\", \"X\", [Input(\"a\", \"\", \"text\", null, "),
                flush(),
                type(0, 0, 0, "typed"),
                flush(),
                push("$s"),
                flush(),
                expand(0, false),
                flush(),
                push(")"),
                flush());
    }

    /**
     * A toggle made while the group's binding streamed moved to the binding, which already held the
     * same value. The move counted as a user edit, so a host setState applied in the same flush
     * notified the state listener (seed 6001256).
     */
    @Test void draftMovingToEqualBindingIsNoEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("$m = {v0: true}\nroot = Stack([CheckBoxGroup(\"p\", [CheckBoxItem(\"K\", \"\", \"v0\")], null, "),
                flush(),
                toggle(0),
                push("$"),
                flush(),
                push("m"),
                flush(),
                push(")"),
                setState(map("$fuzz", "host")),
                flush());
    }

    /**
     * A response that ended inside a string in a mutation's arguments let a complete button run
     * that mutation with the cut-off text (seed 7004153).
     */
    @Test void mutationWithUnterminatedArgumentDoesNotRun() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Buttons([b])])\nb = Button(\"Save\", @Run(m))\nm = Mutation(\"save\", {value: \"Rocket "),
                finish(),
                flush(),
                click(0, true));
    }

    /**
     * A Stack that redefined a Card reused the Card's child nodes, but the Card's column still
     * held them, so the new column dropped them and showed nothing (seed 7001603).
     */
    @Test void redefinedContainerKeepsReusedChildren() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([s1])\ns1 = Card([TextContent(\"a\")])\n"),
                flush(),
                push("s1 = Stack([TextContent(\"b\")])\n"),
                finish(),
                flush());
    }

    /**
     * A redefinition put an input for another field where the focused password input was. The
     * user's control is gone, as when the program drops it. This guards the fuzzer's focus check,
     * which took the new field for the old one (seed 7003391).
     */
    @Test void focusMayLeaveAFieldARedefinitionReplaces() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Form(\"f\", Buttons([]), [FormControl(\"A\", Input(\"a\", \"\", \"password\"))])\nroot = Form(\""),
                flush(),
                focus(0),
                push("f\", Buttons([]), [FormControl(\"B\", Input(\"b\"))])\n"),
                flush());
    }

    /**
     * Text typed into a field whose name was streaming gave way to a later edit the user made
     * through another control, once the field's binding arrived and named the same $variable.
     * This guards the fuzzer's check, which took the newer value for a lost draft (seed 7000808).
     */
    @Test void laterEditThroughSharedBindingReplacesDraft() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Input(\"x\", \"\", \"text\", null, $s), TextArea(\"plan1"),
                flush(),
                type(1, 0, 0, "a"),
                push("0\", null, null, null, $s"),
                type(0, 0, 0, "x y"),
                push(")])\n"),
                flush());
    }

    /**
     * A draft typed into an input whose name still streamed reached the binding another input had
     * written earlier, and was newer. A host setState of another key in between made the fuzzer
     * forget the draft, so it took the binding's new value for a lost edit (seed 7000978).
     */
    @Test void newerDraftReachesSharedBindingAfterHostWrite() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("i=T(\"\"\""),
                setState(map("$fuzz", "Quote \" inside")),
                push("\"$s)\n$m3=}\n$m=]\nt=Card([SectionBlock([sec2\"\"\"\")Input(\"2\"\"\",,l$s3\"\"\"\"\"\"])\"\"]]\nsec2=SectionItem(\"\"\"\",[\"\"Buttons([I"),
                flush(),
                type(2, 0, 0, "a"),
                push("nput(\""),
                flush(),
                type(6, 1, 15, "\ud83d\ude80"),
                push("e\"\"\"n{r"),
                setState(map("$fuzz", "\u65e5\u672c\u8a9e\u30c6\u30ad\u30b9\u30c8", "$m3", null, "$m", null, "$s", null)),
                push(" 2}$s3)"),
                flush());
    }

    /**
     * Two text areas whose binding streamed in held drafts for the same $variable. Both reached it
     * in one render, and the one drawn last won, here the older draft (seed 7000864).
     */
    @Test void newerOfTwoDraftsWinsTheirBinding() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([TextArea(\"a\", null, null, null, $s), TextArea(\"b\", null, null, null, $s"),
                flush(),
                type(1, 0, 0, "older"),
                type(0, 0, 0, "newer"),
                push(")])\n"),
                flush(),
                finish(),
                flush());
    }

    /** A number cell typed to 103601612.5 showed 1.036016125E8 when drawn again from the state (seed 7001956). */
    @Test void numberCellPrintsPlainDigits() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([EditableTable(\"t\", [{type: \"number\", key: \"n\", header: \"N\"}], [{id: \"r1\", values: [1036016]}])])\n"),
                flush(),
                type(0, 1, 7, "12.5"),
                finish(),
                flush());
    }

    /**
     * A number cell the host set to " " kept the typed " 12.5" after the user left it, while the
     * state and a fresh render held 12.5. react-ui saves parseFloat on blur and shows the number (seed 8001755).
     */
    @Test void numberCellShowsItsNumberAfterTheUserLeaves() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("t = Stack([s1, s15, Form(\"s4\"Q, $s2))])])"),
                setState(map("$fuzz", "Ends with backslash \\")),
                flush(),
                push("\n$r1 = [7]\nin7 = EditableTable(\"ci\", [{ty key: \"ks)\"}, {type: \"number\"r: \"N\"}], [ [\"s2\"]}])\nm1= Mutation(\"s1\", {v$s1})\nfc8= FormControl(\"s0\", in7)\n$m2 = {v0: true}\ns1 = Form(\"q\", bs12, [, fc8, f1])\nbs12 = Buttons([But"),
                flush(),
                type(2, 3, 13, "é"),
                setState(map("$fuzz", "\"\"", "$m2", map("v0", false), "$s1", null, "q", map("ci", map("value", Arrays.asList(map("values", Arrays.asList("Tab\tstop", " "), "id", "Price $12.50")))))),
                flush(),
                type(3, 1, 13, "12.5"),
                finish());
    }

    /**
     * The draft check wanted the typed "012.5" in a number cell after the user left it. The cell
     * shows 12.5 then, as react-ui does (seeds 8001407, 8001755 and 8002009).
     */
    @Test void leftNumberCellMayShowItsNumber() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([EditableTable(\"t\", [{type: \"number\", key: \"n\", header: \"N\"}], [{id: \"r1\", values: [0]}]), Input(\"x\")])\n"),
                flush(),
                type(0, 1, 0, "12.5"),
                focus(1),
                flush(),
                finish(),
                flush());
    }

    /**
     * A response that ended inside a name in a button's action slot, as in Button("s0", Act,
     * sent the label once finished. The cut name counts as the missing action (seed 9000128).
     */
    @Test void buttonCutInsideItsActionNameSendsNothing() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([title, sample, list, submit, status])\nsubmit = Button(\"s0\", Act"),
                finish(),
                flush(),
                click(1, false));
    }

    /**
     * The draft check kept the slider value [9.3] on $r1 after the user slid a second slider whose
     * binding was still streaming as $r. That newer value reached $r1 once the name completed, as a
     * newer typed draft does (seed 9000672).
     */
    @Test void laterSlideThroughStreamingBindingWins() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("bs60 = Buttons([b61, b62])\ns23 = Tabs([t, \"s2\", [f33, Form(\"s1\", bs48, [fc44, FormControl(\"s0\", Input(\"s7\", \"s6\", inLength: 2}), \"s5\"), FormControl(\"s4\", in47, \"s3\")])]), TabItem(\"t52\", \"s2\", [Form(\"s1\", bs60, [FormControl(\"s8\", Slider(\"s7\", \"s0\", 0, 10, 1, null, \"s5\", null, $r1)), fc56, fc59])])])\nroot = Card([s1, Form(\"s4\", bs12, [fc11]), s17, s23])\ns17 = Form(\"s3\", Buttons([b22]"),
                flush(),
                slide(4, 0.93),
                push("), [fc20, FormControl(\"s2\", Slider(\"s1\", \"s0\", 0, 10, null, [5], null, null, $r"),
                flush(),
                slide(2, 0.16),
                push("1)"),
                flush());
    }

    /**
     * The same for a radio toggled while its $s1 binding streamed: it is newer than the text typed
     * into an input bound to $s1, and wins (seed 9000724).
     */
    @Test void laterToggleThroughStreamingBindingWins() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Form(\"s7\", Butt]), [fc3, fc5])\"s6\", Input(\"s5\", \""),
                flush(),
                type(4, 0, 0, "a"),
                push("s4\", \"s3\", {required: true}, $s1), \")\")\nfc3 = FormControl(\"s2\", RadioGroup(\"s1\", [RadioItem(\"s0\", \" \", \"v0\")], null, null, $s1"),
                flush(),
                toggle(6),
                push("))"),
                flush());
    }

    /**
     * Check correction: EditableTable's Save Changes button sends "Save Changes", which ends with the
     * open literal "s at the end of the text. The check took it for that literal, cut short.
     */
    @Test void rendererMessageIsNotATruncatedLiteral() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([s1, s13, s54, s62])\ns1 = Form(\"s3\", Buttons([b12]), [FormControl(\"s2\", in4), fc6, fc8, fc11])\nfc6 = FormControl(\"s1\", EditableTable(\"s0\", [{type: \"s7\", key: \"k\", header: \"\"s6\"number\"s5\"n\"s4\"N\"s3\"r1\"s2\"Ends with backslash \\\\\", 0.4]}]))\nfc29 = FormControl(\"s1\", DatePicker(\"s0\", \"s"),
                finish(),
                flush(),
                click(1, false));
    }

    /**
     * Text typed into a DatePicker in a Modal while its $d2 default streamed was replaced by that
     * date at finish. The modal moved its scene to a window-modal stage, so the picker lost focus
     * for a moment, and the date that waited for the user to leave applied (seed 10002779).
     */
    @Test void modalStageChangeKeepsDateDraft() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("fc15 = FormControl(\"s7\", DatePicker(\"s6\", \"s5\", null, $d2))\n$open2 = true\nf8 = Form(\"s4\", Buttons([Button(\"s3\", @Run(m18)),\n  b19]), [fc11, FormControl(\" \", in13), fc15, fc17])\ns1 = Stack([Buttons([Button(\"s2\", @Set($open2, true))]), Modal(\"s1\", $open2, [f3, f8])])\n"),
                flush(),
                push("$d2 = \"2026-08-17\"\n"),
                type(3, 2, 0, "a"),
                finish(),
                flush());
    }

    /**
     * Text typed into a DatePicker that JavaFX focused at a pulse, before CSS gave it a skin, was
     * replaced when the host value changed: the picker owned focus, but its editor's mirrored focus
     * stayed off, so the value did not wait for the draft (seed 11002411, shrunk to 89 steps).
     */
    @Test void pickerFocusedBeforeItsSkinKeepsDateDraft() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                flush(),
                push("])"),
                flush(),
                push("\n$s1 "),
                push("="),
                flush(),
                focus(2),
                push(" \"Coder \ud83d\udc69\u200d\ud83d"),
                push("\udcbb here"),
                flush(),
                push("\"\nfc5 ="),
                push(" FormContro"),
                focus(1),
                flush(),
                push("l("),
                flush(),
                push("\""),
                push("1"),
                flush(),
                push("50\""),
                flush(),
                push("DatePicker"),
                type(5, 2, 0, "a"),
                push("(\"ema"),
                push("il4\","),
                flush(),
                push(" \"sin"),
                flush(),
                push("\","),
                push(" {email: "),
                flush(),
                type(6, 3, 0, "a"),
                push("e},"),
                flush(),
                push("$"),
                push("d1))\n"),
                flush(),
                theme(false),
                flush(),
                flush(),
                flush(),
                type(7, 0, 10, "12.5"),
                push(" = "),
                flush(),
                push("t(\""),
                flush(),
                push("\"}))\nf"),
                flush(),
                push("2 = F"),
                flush(),
                push("orm"),
                flush(),
                push("(\""),
                theme(false),
                push("et3\""),
                push(", Button"),
                push("s([b6, b7"),
                flush(),
                push(", b1"),
                flush(),
                push("0])"),
                flush(),
                push(", [fc"),
                flush(),
                push("5])\n"),
                flush(),
                flush(),
                push("\"\\\""),
                flush(),
                push("\")\n"),
                push("s1 "),
                flush(),
                push("= C"),
                push("ard(["),
                flush(),
                push("f2"),
                push(","),
                flush(),
                push("\n "),
                flush(),
                push(" "),
                pick(0, 225),
                flush(),
                push("\u30c8\")"),
                push(" "),
                setState(7797866999062340070L, -8113814517881776969L),
                type(7, 3, 0, "a"),
                finish(),
                flush());
    }

    /**
     * Check correction: a root redefinition renamed the form around a field the user typed into.
     * Form values are kept under the form's name (§5.3), so the field shows the new form's empty
     * value and the typed text stays under the old name. The check took the control for the same
     * field because it compared only the field name (seed 12001150).
     */
    @Test void redefinitionRenamingFormLeavesItsField() throws Exception {
        FuzzRunner.replay(FuzzLib.FIXTURES,
                push("root = Stack([Form(\"t\", [email, send])])\nemail = Input(\"il\")\nroot = Stack(["),
                flush(),
                type(2, 3, 0, "a"),
                push("Form(\" \", [email, send])])"),
                flush());
    }

    /** The same for a patch that renames the form, which a stream applies at finish (seed 12000334). */
    @Test void patchRenamingFormLeavesItsField() throws Exception {
        FuzzRunner.replay(FuzzLib.FIXTURES,
                push("root = Stack([Form(\"s1\", [email, send])])\nemail = Input(\"s0\", \""),
                patch("root = Stack([Form(\"Tab\\tstop\", [email, send])])"),
                flush(),
                type(0, 0, 0, "a"),
                finish(),
                flush());
    }

    /**
     * Check correction: the user typed "a" into a form field and deleted it again, and then the field
     * took a $s3 binding that streamed. Once the name completed, the user's "" reached $s3 and the
     * listener fired. That is the user's edit, but the check counted only non-empty values as the
     * user's and took it for hydration (seed 12000596).
     */
    @Test void clearedDraftReachingBindingIsUserEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Form(\"s3\", Buttons([B))]), [FormCont(\"s2\"), Fo"),
                setState(map("$fuzz", "Caf\u00e9 cr\u00e8me")),
                push("\"s1\", Input(\"s0\", \"\", \"password\", {h: 2},"),
                flush(),
                type(7, 0, 0, "a"),
                push(" $"),
                flush(),
                type(0, 0, 7, ""),
                push("s"),
                flush(),
                setState(map("$fuzz", "Caf\u00e9 cr\u00e8me")),
                flush(),
                push("3)"),
                flush());
    }

    /**
     * Check correction: the user typed "a" into a TextArea whose name streamed, and a host setState
     * followed. Once the name completed, the draft showed under the form's name, and once the $s1
     * binding streamed it moved there, which is the user's edit and notifies the listener. The host
     * write had made the check forget the draft, and only an expected value could explain the form
     * entry leaving, so the check took the move for hydration. Input behaves the same (seed 26010).
     */
    @Test void draftLeavingFormForLateBindingIsUserEdit() throws Exception {
        FuzzRunner.replay(FuzzLib.CHAT,
                push("root = Card([s1, s29, Accordion([Item(\"a33\", \"s5\", [f34, Form(\"s4\", bs56, [fc49,\n  FormControl(\"s3\"),\n  fc53,\n  fc55])])]), Form(\"s2\", bs66, [fc61, fc63, fc65])])\nbs66 = Buttons([b67])\nfc61 = FormControl(\"s1\", TextArea(\"dat"),
                flush(),
                type(4, 2, 0, "a"),
                setState(map("$fuzz", "{braces} [brackets] (parens)")),
                push("e60\", \" \", 3, {maxLengt"),
                flush(),
                push("h: 13}, $s1))\n"),
                flush());
    }
}
