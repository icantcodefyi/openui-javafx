package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * Slider form control supporting both single-value mode (native JavaFX {@link Slider})
 * and two-endpoint range mode (custom native dual-thumb {@link RangeSliderControl}),
 * with continuous and discrete stepping, $state two-way binding, form validation, and
 * full keyboard + screen-reader accessibility for every thumb.
 */
public final class SliderComponents {

    private SliderComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Slider", new SliderComponent());
    }

    static final class SliderState extends FieldState {
        boolean rangeMode;
        boolean editedSingle;

        @Override Object resolveEdit(Object value) {
            // Keep following the upper bound until the user edits the range itself.
            if (editedSingle && value instanceof List<?> values && !values.isEmpty()) {
                var defaults = SliderComponent.extractNumbers(lastProps.raw("defaultValue"));
                if (defaults.size() >= 2) return List.of(values.get(0), defaults.get(1));
            }
            return value;
        }

        boolean discrete;
        double min = 0;
        double max = 100;
        double step = 1;
        Slider slider;
        RangeSliderControl rangeSlider;
        StackPane trackSlot;
        Label titleLbl;
        Label valueLbl;
    }

    public static final class SliderComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-slider-box");

            SliderState state = new SliderState();
            state.titleLbl = new Label();
            state.titleLbl.getStyleClass().add("openui-label");
            Region spacer = new Region();
            AccessibilitySupport.markDecorative(spacer);
            HBox.setHgrow(spacer, Priority.ALWAYS);
            state.valueLbl = new Label();
            state.valueLbl.getStyleClass().add("openui-slider-value");
            HBox header = new HBox(8, state.titleLbl, spacer, state.valueLbl);
            header.setAlignment(Pos.CENTER_LEFT);

            state.slider = new Slider(0, 100, 50);
            state.slider.setMaxWidth(Double.MAX_VALUE);
            state.slider.valueProperty().addListener((obs, o, n) -> {
                double v = n.doubleValue();
                if (state.discrete && state.step > 0) {
                    double snapped = snapValue(v, state.min, state.max, state.step);
                    if (Math.abs(snapped - v) > 1e-9 && !state.syncing) {
                        state.syncing = true;
                        try {
                            state.slider.setValue(snapped);
                        } finally {
                            state.syncing = false;
                        }
                        v = snapped;
                    }
                }
                state.valueLbl.setText(ComponentSupport.formatNumber(v));
                if (!state.rangeMode && !state.syncing) {
                    state.editedSingle = true;
                    state.edit(List.of(v));
                    // react-ui checks a slider when the value is committed: on release, or each key step.
                    if (!state.slider.isValueChanging()) state.validate();
                }
            });
            state.slider.valueChangingProperty().addListener((obs, was, changing) -> {
                if (!changing && !state.rangeMode && !state.syncing) state.validate();
            });

            state.rangeSlider = new RangeSliderControl();
            state.rangeSlider.setMaxWidth(Double.MAX_VALUE);
            state.rangeSlider.setOnValuesChanged((lo, hi) -> {
                state.valueLbl.setText(formatRange(lo, hi));
                if (state.rangeMode && !state.syncing) {
                    state.editedSingle = false;
                    state.edit(List.of(lo, hi));
                    if (!state.rangeSlider.isDragging()) state.validate();
                }
            });
            state.rangeSlider.setOnValuesCommitted(() -> {
                if (state.rangeMode && !state.syncing) state.validate();
            });

            state.trackSlot = new StackPane(state.slider);
            state.trackSlot.setMaxWidth(Double.MAX_VALUE);

            box.getChildren().addAll(header, state.trackSlot);
            box.getProperties().put("openui.slider.state", state);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            SliderState state = (SliderState) box.getProperties().get("openui.slider.state");
            if (state == null) return false;

            Object current = state.updateField(node.props(), ctx);

            double min = ComponentSupport.num(node.props(), "min", 0);
            double max = ComponentSupport.num(node.props(), "max", 100);
            if (!Double.isFinite(min)) min = 0;
            if (!Double.isFinite(max) || max <= min) max = min + 1;

            Double explicitStep = ComponentSupport.numOrNull(node.props(), "step");
            boolean hasExplicitStep = explicitStep != null && explicitStep > 0 && Double.isFinite(explicitStep);
            double step = hasExplicitStep ? explicitStep : ((max - min) >= 1 ? 1.0 : (max - min) / 10.0);

            String variant = ComponentSupport.str(node.props(), "variant", "continuous");
            boolean discrete = "discrete".equalsIgnoreCase(variant);
            String label = ComponentSupport.str(node.props(), "label", "");

            state.min = min;
            state.max = max;
            state.step = step;
            state.discrete = discrete;

            List<Double> boundVals = extractNumbers(current);
            List<Double> defaultVals = extractNumbers(node.props().raw("defaultValue"));
            boolean wantRange = boundVals.size() >= 2 || (boundVals.isEmpty() && defaultVals.size() >= 2);
            state.rangeMode = wantRange;

            Node desiredControl = wantRange ? state.rangeSlider : state.slider;
            if (state.trackSlot.getChildren().size() != 1 || state.trackSlot.getChildren().get(0) != desiredControl) {
                Node focus = box.getScene() == null ? null : box.getScene().getFocusOwner();
                boolean transfer = focus == state.slider || focus == state.rangeSlider.getLowThumb()
                        || focus == state.rangeSlider.getHighThumb();
                state.trackSlot.getChildren().setAll(desiredControl);
                if (transfer) (wantRange ? state.rangeSlider.getLowThumb() : state.slider).requestFocus();
            }

            state.titleLbl.setText(label.toUpperCase(Locale.ROOT));
            AccessibilitySupport.setAccessibleText(state.titleLbl, label);
            state.titleLbl.setManaged(!label.isEmpty());
            state.titleLbl.setVisible(!label.isEmpty());
            state.titleLbl.setLabelFor(wantRange ? state.rangeSlider.getLowThumb() : state.slider);

            String sliderName = AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(state.fieldName), "Slider");
            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            String rangeHint = "Range " + ComponentSupport.formatNumber(min) + " to " + ComponentSupport.formatNumber(max);
            String help = AccessibilitySupport.combineHelp(rangeHint, err);
            boolean hasErr = err != null && !err.isBlank();
            ComponentSupport.setStyleFlag(box, "openui-input-error", hasErr);

            state.syncing = true;
            try {
                if (wantRange) {
                    state.rangeSlider.configure(min, max, step, hasExplicitStep, discrete);
                    List<Double> source = boundVals.size() >= 2 ? boundVals : defaultVals;
                    if (source.size() >= 2 && !state.rangeSlider.isDragging()) {
                        double a = clamp(source.get(0), min, max);
                        double b = clamp(source.get(1), min, max);
                        double lo = Math.min(a, b);
                        double hi = Math.max(a, b);
                        if (discrete) {
                            lo = snapValue(lo, min, max, step);
                            hi = snapValue(hi, min, max, step);
                            if (lo > hi) lo = hi;
                        }
                        state.rangeSlider.setValuesSilently(lo, hi);
                    }
                    state.rangeSlider.applyAccessibility(sliderName, help);
                    state.valueLbl.setText(formatRange(state.rangeSlider.getLowValue(), state.rangeSlider.getHighValue()));
                } else {
                    state.slider.setMin(min);
                    state.slider.setMax(max);
                    state.slider.setBlockIncrement(step);
                    if (discrete) {
                        double totalSteps = Math.max(1.0, (max - min) / step);
                        int stepsPerMajor = Math.max(1, (int) Math.ceil(totalSteps / 10.0));
                        state.slider.setMajorTickUnit(step * stepsPerMajor);
                        state.slider.setMinorTickCount(Math.max(0, stepsPerMajor - 1));
                    } else {
                        state.slider.setMajorTickUnit(Math.max(step, (max - min) / 5.0));
                        state.slider.setMinorTickCount(3);
                    }
                    state.slider.setSnapToTicks(discrete);
                    state.slider.setShowTickMarks(discrete);

                    double target = !boundVals.isEmpty() ? boundVals.get(0)
                            : (!defaultVals.isEmpty() ? defaultVals.get(0) : min);
                    if (!state.slider.isValueChanging()) {
                        double clamped = clamp(target, min, max);
                        if (discrete) clamped = snapValue(clamped, min, max, step);
                        state.slider.setValue(clamped);
                    }
                    AccessibilitySupport.setAccessibleText(state.slider, sliderName);
                    AccessibilitySupport.setAccessibleHelp(state.slider, help);
                    state.valueLbl.setText(ComponentSupport.formatNumber(state.slider.getValue()));
                }
            } finally {
                state.syncing = false;
            }
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }

        private static List<Double> extractNumbers(Object raw) {
            if (raw == null) return List.of();
            if (raw instanceof List<?> list) {
                List<Double> out = new ArrayList<>(list.size());
                for (Object item : list) {
                    Double d = ComponentSupport.toDouble(item);
                    if (d != null) out.add(d);
                }
                return out;
            }
            Double single = ComponentSupport.toDouble(raw);
            return single != null ? List.of(single) : List.of();
        }
    }

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    static double snapValue(double value, double min, double max, double step) {
        if (step <= 0 || !Double.isFinite(step)) return clamp(value, min, max);
        double snapped = min + Math.round((value - min) / step) * step;
        // Clean floating point noise (e.g. 0.30000000000000004)
        snapped = Math.rint(snapped * 1e9) / 1e9;
        return clamp(snapped, min, max);
    }

    static String formatRange(double low, double high) {
        return ComponentSupport.formatNumber(low) + " \u2013 " + ComponentSupport.formatNumber(high);
    }

    /**
     * Native JavaFX dual-thumb range slider styled in the Instrument / Technical Drawing
     * design system. Both thumbs support pointer drag, track click, keyboard navigation
     * (arrows, PageUp/PageDown, Home/End), and screen-reader SLIDER attributes.
     */
    public static final class RangeSliderControl extends Pane {
        private static final double THUMB_W = 10;
        private static final double THUMB_H = 18;
        private static final double TRACK_H = 2;
        private static final double FILL_H = 3;

        private enum ActiveThumb { LOW, HIGH }

        private final Region track = new Region();
        private final Region activeFill = new Region();
        private final Pane tickLayer = new Pane();
        private final RangeThumb lowThumb;
        private final RangeThumb highThumb;

        private double min = 0;
        private double max = 100;
        private double step = 1;
        private boolean hasExplicitStep = false;
        private boolean discrete = false;
        private double lowValue = 25;
        private double highValue = 75;
        private ActiveThumb dragging;
        private BiConsumer<Double, Double> onValuesChanged;
        private Runnable onValuesCommitted;

        public RangeSliderControl() {
            getStyleClass().add("openui-range-slider");
            setMinHeight(26);
            setPrefHeight(28);
            setMaxHeight(34);

            track.getStyleClass().add("openui-range-track");
            AccessibilitySupport.markDecorative(track);

            activeFill.getStyleClass().add("openui-range-fill");
            AccessibilitySupport.markDecorative(activeFill);

            tickLayer.setMouseTransparent(true);
            AccessibilitySupport.markDecorative(tickLayer);

            lowThumb = new RangeThumb(ActiveThumb.LOW);
            lowThumb.getStyleClass().addAll("openui-range-thumb", "openui-range-thumb-low");

            highThumb = new RangeThumb(ActiveThumb.HIGH);
            highThumb.getStyleClass().addAll("openui-range-thumb", "openui-range-thumb-high");

            getChildren().addAll(track, tickLayer, activeFill, lowThumb, highThumb);

            setOnMousePressed(e -> {
                if (e.getTarget() == lowThumb || e.getTarget() == highThumb) return;
                double clicked = xToValue(e.getX());
                double dLow = Math.abs(clicked - lowValue);
                double dHigh = Math.abs(clicked - highValue);
                ActiveThumb chosen = (dLow < dHigh || (dLow == dHigh && clicked <= lowValue))
                        ? ActiveThumb.LOW : ActiveThumb.HIGH;
                dragging = chosen;
                (chosen == ActiveThumb.LOW ? lowThumb : highThumb).requestFocus();
                applyDragValue(chosen, clicked);
                e.consume();
            });
            setOnMouseDragged(e -> {
                if (dragging == null) return;
                applyDragValue(dragging, xToValue(e.getX()));
                e.consume();
            });
            setOnMouseReleased(e -> release());
        }

        public void setOnValuesChanged(BiConsumer<Double, Double> callback) {
            this.onValuesChanged = callback;
        }

        /**
         * Runs when a drag or click on the track ends, the point where react-ui commits a slider value.
         *
         * @param callback the action, or {@code null}
         */
        public void setOnValuesCommitted(Runnable callback) {
            this.onValuesCommitted = callback;
        }

        private void release() {
            boolean wasDragging = dragging != null;
            dragging = null;
            if (wasDragging && onValuesCommitted != null) onValuesCommitted.run();
        }

        public double getLowValue() { return lowValue; }
        public double getHighValue() { return highValue; }
        public Node getLowThumb() { return lowThumb; }
        public Node getHighThumb() { return highThumb; }
        public boolean isDragging() { return dragging != null; }

        void configure(double min, double max, double step, boolean hasExplicitStep, boolean discrete) {
            boolean ticksChanged = this.min != min || this.max != max || this.step != step || this.discrete != discrete;
            this.min = min;
            this.max = max;
            this.step = step;
            this.hasExplicitStep = hasExplicitStep;
            this.discrete = discrete;
            this.lowValue = clamp(lowValue, min, max);
            this.highValue = clamp(Math.max(lowValue, highValue), min, max);
            if (ticksChanged) {
                setPrefHeight(discrete ? 34 : 26);
                setMinHeight(discrete ? 32 : 24);
                requestLayout();
            }
        }

        void setValuesSilently(double low, double high) {
            double nextLo = clamp(Math.min(low, high), min, max);
            double nextHi = clamp(Math.max(low, high), min, max);
            boolean changed = Double.compare(this.lowValue, nextLo) != 0 || Double.compare(this.highValue, nextHi) != 0;
            this.lowValue = nextLo;
            this.highValue = nextHi;
            if (changed) {
                lowThumb.notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
                highThumb.notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
                requestLayout();
            }
        }

        /** Programmatically adjusts the lower endpoint as a user interaction (clamped to [min, high]). */
        public void adjustLowValue(double candidate) {
            double next = discrete ? snapValue(candidate, min, max, step) : clamp(candidate, min, max);
            next = Math.min(next, highValue);
            if (Double.compare(next, lowValue) != 0) {
                lowValue = next;
                lowThumb.notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
                requestLayout();
                notifyChanged();
            }
        }

        /** Programmatically adjusts the upper endpoint as a user interaction (clamped to [low, max]). */
        public void adjustHighValue(double candidate) {
            double next = discrete ? snapValue(candidate, min, max, step) : clamp(candidate, min, max);
            next = Math.max(next, lowValue);
            if (Double.compare(next, highValue) != 0) {
                highValue = next;
                highThumb.notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
                requestLayout();
                notifyChanged();
            }
        }

        void applyAccessibility(String baseName, String help) {
            String safeBase = AccessibilitySupport.firstNonBlank(baseName, "Range slider");
            AccessibilitySupport.setAccessibleText(lowThumb, safeBase + " minimum");
            AccessibilitySupport.setAccessibleHelp(lowThumb, help);
            AccessibilitySupport.setAccessibleText(highThumb, safeBase + " maximum");
            AccessibilitySupport.setAccessibleHelp(highThumb, help);
        }

        private void applyDragValue(ActiveThumb which, double val) {
            if (which == ActiveThumb.LOW) adjustLowValue(val);
            else adjustHighValue(val);
        }

        private void notifyChanged() {
            if (onValuesChanged != null) {
                onValuesChanged.accept(lowValue, highValue);
            }
        }

        private double keyboardIncrement() {
            if (discrete || hasExplicitStep) return step;
            return (max - min) / 100.0;
        }

        private double trackStartX() { return THUMB_W / 2.0; }
        private double trackWidth() { return Math.max(1.0, getWidth() - THUMB_W); }

        private double valueToX(double value) {
            double frac = (max > min) ? (value - min) / (max - min) : 0.0;
            return trackStartX() + clamp(frac, 0.0, 1.0) * trackWidth();
        }

        private double xToValue(double x) {
            double frac = clamp((x - trackStartX()) / trackWidth(), 0.0, 1.0);
            return min + frac * (max - min);
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth();
            double h = getHeight();
            double trackLeft = trackStartX();
            double trackW = trackWidth();
            double cy = discrete ? Math.max(THUMB_H / 2.0, (h - 8) / 2.0) : h / 2.0;

            track.resizeRelocate(trackLeft, cy - TRACK_H / 2.0, trackW, TRACK_H);

            double loX = valueToX(lowValue);
            double hiX = valueToX(highValue);
            activeFill.resizeRelocate(loX, cy - FILL_H / 2.0, Math.max(0, hiX - loX), FILL_H);

            lowThumb.resizeRelocate(loX - THUMB_W / 2.0, cy - THUMB_H / 2.0, THUMB_W, THUMB_H);
            highThumb.resizeRelocate(hiX - THUMB_W / 2.0, cy - THUMB_H / 2.0, THUMB_W, THUMB_H);

            tickLayer.resizeRelocate(0, 0, w, h);
            rebuildTicks(trackLeft, trackW, cy);
        }

        private void rebuildTicks(double trackLeft, double trackW, double cy) {
            tickLayer.getChildren().clear();
            if (!discrete || step <= 0 || max <= min) return;
            double totalSteps = (max - min) / step;
            int stride = Math.max(1, (int) Math.ceil(totalSteps / 25.0));
            int count = (int) Math.floor(totalSteps + 1e-9);
            double tickTop = cy + THUMB_H / 2.0 + 1;
            double tickBot = tickTop + 4;
            for (int i = 0; i <= count; i += stride) {
                double val = Math.min(max, min + i * step);
                double tx = trackLeft + ((val - min) / (max - min)) * trackW;
                Line tick = new Line(tx, tickTop, tx, tickBot);
                tick.getStyleClass().add("openui-range-tick");
                AccessibilitySupport.markDecorative(tick);
                tickLayer.getChildren().add(tick);
            }
        }

        private final class RangeThumb extends Region {
            private final ActiveThumb kind;

            RangeThumb(ActiveThumb kind) {
                this.kind = kind;
                setFocusTraversable(true);
                setAccessibleRole(AccessibleRole.SLIDER);
                setAccessibleRoleDescription(kind == ActiveThumb.LOW ? "minimum slider thumb" : "maximum slider thumb");

                setOnMousePressed(e -> {
                    requestFocus();
                    dragging = kind;
                    toFront();
                    e.consume();
                });
                setOnMouseDragged(e -> {
                    double localX = RangeSliderControl.this.sceneToLocal(e.getSceneX(), e.getSceneY()).getX();
                    applyDragValue(kind, xToValue(localX));
                    e.consume();
                });
                setOnMouseReleased(e -> {
                    release();
                    e.consume();
                });
                setOnKeyPressed(e -> {
                    double inc = keyboardIncrement();
                    KeyCode code = e.getCode();
                    if (code == KeyCode.RIGHT || code == KeyCode.UP) {
                        nudge(inc);
                        e.consume();
                    } else if (code == KeyCode.LEFT || code == KeyCode.DOWN) {
                        nudge(-inc);
                        e.consume();
                    } else if (code == KeyCode.PAGE_UP) {
                        nudge(inc * 10.0);
                        e.consume();
                    } else if (code == KeyCode.PAGE_DOWN) {
                        nudge(-inc * 10.0);
                        e.consume();
                    } else if (code == KeyCode.HOME) {
                        if (kind == ActiveThumb.LOW) adjustLowValue(min);
                        else adjustHighValue(lowValue);
                        e.consume();
                    } else if (code == KeyCode.END) {
                        if (kind == ActiveThumb.LOW) adjustLowValue(highValue);
                        else adjustHighValue(max);
                        e.consume();
                    }
                });
            }

            private void nudge(double delta) {
                if (kind == ActiveThumb.LOW) adjustLowValue(lowValue + delta);
                else adjustHighValue(highValue + delta);
            }

            @Override
            public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
                return switch (attribute) {
                    case VALUE -> kind == ActiveThumb.LOW ? lowValue : highValue;
                    case MIN_VALUE -> min;
                    case MAX_VALUE -> max;
                    case ORIENTATION -> Orientation.HORIZONTAL;
                    default -> super.queryAccessibleAttribute(attribute, parameters);
                };
            }

            @Override
            public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
                if (action == AccessibleAction.INCREMENT) {
                    nudge(keyboardIncrement());
                    return;
                }
                if (action == AccessibleAction.DECREMENT) {
                    nudge(-keyboardIncrement());
                    return;
                }
                super.executeAccessibleAction(action, parameters);
            }
        }
    }
}
