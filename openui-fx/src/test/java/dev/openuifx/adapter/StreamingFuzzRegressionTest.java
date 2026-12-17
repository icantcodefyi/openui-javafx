package dev.openuifx.adapter;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static dev.openuifx.adapter.FuzzStep.*;

/**
 * Minimized traces found by {@link StreamingFuzzTest}, one per bug. Each replays the shrunk
 * program, chunks and events and checks every invariant after every flush. See docs/fuzzing.md.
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

    /** A host value that is not a date left a stale date in the DatePicker after finish. */
    @Test void malformedDateStateClearsPicker() throws Exception {
        FuzzRunner.replay(FuzzLib.STANDARD,
                push("root = Stack([Tabs([tab2]1, \"s4\"), fc14])])\n$d0 = \"2026-09-15\"\nfc14 = FormControl(\"s2\", in13)\n"),
                flush(),
                setState(map("$d0", "100% done")),
                push("in13 = DatePicker(\"s1\", \"s0\", {required: true}, $d0)\n"),
                finish());
    }
}
