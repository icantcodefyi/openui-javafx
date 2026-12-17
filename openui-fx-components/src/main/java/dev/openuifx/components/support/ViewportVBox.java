package dev.openuifx.components.support;

import javafx.beans.InvalidationListener;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Drop-in vertical {@link VBox} that culls far-offscreen children when hosted inside
 * a {@link ScrollPane}.
 *
 * <p>Children outside the viewport + overscan band are measured once when created (or
 * whenever their subtree requests layout), have their exact CSS-styled height cached,
 * and are detached from the live scene graph until scrolled back into view. This keeps
 * {@code applyCss()}, {@code layout()}, and software rendering cost O(viewport) as
 * streamed answers grow to thousands of statements, while preserving exact scrollbar
 * geometry, scroll position, focus, typed input, and visual output.
 *
 * <p>When not inside a {@link ScrollPane}, when child count is below the virtualization
 * threshold, or when non-start justification / VGrow children are present, this container
 * delegates transparently to standard {@link VBox} behavior.
 */
public final class ViewportVBox extends VBox {

    private static final int VIRTUALIZE_THRESHOLD = 12;
    private static final double OVERSCAN_PX = 160.0;
    private static final double DEFAULT_ESTIMATED_HEIGHT = 80.0;

    private final List<Node> logicalChildren = new ArrayList<>();
    private final IdentityHashMap<Node, Double> cachedHeights = new IdentityHashMap<>();
    private final Set<Node> attachedSet = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Node> hiddenForMeasure = Collections.newSetFromMap(new IdentityHashMap<>());

    private boolean virtualizing;
    private boolean allowVirtualize = true;
    private boolean syncingChildren;
    private boolean inLayout;
    private double measuredWidth = -1;
    private double lastVpWidth = -1;
    private double lastVpHeight = -1;
    private double lastVpMinY = Double.NaN;
    private double estimatedHeight = DEFAULT_ESTIMATED_HEIGHT;

    private ScrollPane scrollPane;
    private final InvalidationListener vvalueListener = obs -> onViewportChanged();
    private final InvalidationListener boundsListener = obs -> onViewportBoundsChanged();

    public ViewportVBox() {
        parentProperty().addListener((obs, oldP, newP) -> resolveScrollPane());
        sceneProperty().addListener((obs, oldS, newS) -> resolveScrollPane());
    }

    public List<Node> getLogicalChildren() {
        return Collections.unmodifiableList(logicalChildren);
    }

    public void setAllowVirtualize(boolean allow) {
        if (this.allowVirtualize != allow) {
            this.allowVirtualize = allow;
            syncAttachedChildren(true);
        }
    }

    /**
     * Replaces the logical child sequence and updates the attached scene-graph window
     * in place without detaching surviving visible children.
     */
    public void setLogicalChildren(List<Node> desired) {
        boolean sameList = desired.size() == logicalChildren.size();
        if (sameList) {
            for (int i = 0; i < desired.size(); i++) {
                if (logicalChildren.get(i) != desired.get(i)) {
                    sameList = false;
                    break;
                }
            }
        }
        if (!sameList) {
            // Prune cached heights and hidden flags for removed children.
            if (!logicalChildren.isEmpty()) {
                Set<Node> nextSet = Collections.newSetFromMap(new IdentityHashMap<>(desired.size()));
                nextSet.addAll(desired);
                cachedHeights.keySet().retainAll(nextSet);
                for (Node old : logicalChildren) {
                    if (!nextSet.contains(old)) {
                        restoreIfHidden(old);
                    }
                }
            }
            logicalChildren.clear();
            logicalChildren.addAll(desired);
        }

        if (scrollPane == null && getParent() != null) {
            resolveScrollPane();
        }
        syncAttachedChildren(!sameList);
    }

    private void resolveScrollPane() {
        ScrollPane found = findAncestorScrollPane();
        if (found == scrollPane) return;
        if (scrollPane != null) {
            scrollPane.vvalueProperty().removeListener(vvalueListener);
            scrollPane.viewportBoundsProperty().removeListener(boundsListener);
            scrollPane.vminProperty().removeListener(vvalueListener);
            scrollPane.vmaxProperty().removeListener(vvalueListener);
        }
        scrollPane = found;
        lastVpWidth = -1;
        lastVpHeight = -1;
        lastVpMinY = Double.NaN;
        if (scrollPane != null) {
            scrollPane.vvalueProperty().addListener(vvalueListener);
            scrollPane.viewportBoundsProperty().addListener(boundsListener);
            scrollPane.vminProperty().addListener(vvalueListener);
            scrollPane.vmaxProperty().addListener(vvalueListener);
        }
        syncAttachedChildren(true);
    }

    private ScrollPane findAncestorScrollPane() {
        Parent p = getParent();
        for (int depth = 0; depth < 8 && p != null; depth++) {
            if (p instanceof ScrollPane sp) return sp;
            p = p.getParent();
        }
        return null;
    }

    private void onViewportBoundsChanged() {
        if (scrollPane == null) return;
        Bounds vp = scrollPane.getViewportBounds();
        if (vp == null) return;
        double w = vp.getWidth();
        double h = vp.getHeight();
        double minY = vp.getMinY();
        if (Math.abs(w - lastVpWidth) <= 0.5
                && Math.abs(h - lastVpHeight) <= 0.5
                && Math.abs(minY - lastVpMinY) <= 0.5) {
            return;
        }
        lastVpWidth = w;
        lastVpHeight = h;
        lastVpMinY = minY;
        onViewportChanged();
    }

    private void onViewportChanged() {
        if (syncingChildren || inLayout || logicalChildren.isEmpty()) return;
        if (shouldVirtualize() || virtualizing) {
            syncAttachedChildren(false);
        }
    }

    private boolean shouldVirtualize() {
        if (!allowVirtualize) return false;
        if (scrollPane == null) return false;
        if (logicalChildren.size() < VIRTUALIZE_THRESHOLD) return false;
        Bounds vp = scrollPane.getViewportBounds();
        if (vp == null || vp.getHeight() <= 0) return false;
        for (int i = 0, n = logicalChildren.size(); i < n; i++) {
            Priority p = VBox.getVgrow(logicalChildren.get(i));
            if (p == Priority.ALWAYS || p == Priority.SOMETIMES) return false;
        }
        return true;
    }

    private Node findFocusedLogicalChild() {
        Scene scene = getScene();
        if (scene == null) return null;
        Node owner = scene.getFocusOwner();
        if (owner == null) return null;
        Node cur = owner;
        while (cur != null) {
            if (cur.getParent() == this) return cur;
            cur = cur.getParent();
        }
        return null;
    }

    private double[] computeCullWindow() {
        Bounds vp = scrollPane.getViewportBounds();
        double vpH = vp.getHeight();
        Node content = scrollPane.getContent();
        double offsetY = 0;
        Node cur = this;
        while (cur != null && cur != content) {
            offsetY += cur.getLayoutY();
            cur = cur.getParent();
        }
        double contentH = 0;
        if (content instanceof Region r) {
            contentH = r.getHeight();
        } else if (content != null) {
            contentH = content.getLayoutBounds().getHeight();
        }
        double estSelfH = estimateTotalHeight();
        double effectiveContentH = Math.max(contentH, estSelfH + offsetY);

        double vMin = scrollPane.getVmin();
        double vMax = scrollPane.getVmax();
        double vRange = vMax - vMin;
        double vFrac = vRange > 0 ? Math.max(0.0, Math.min(1.0, (scrollPane.getVvalue() - vMin) / vRange)) : 0.0;
        double maxScroll = Math.max(0.0, effectiveContentH - vpH);
        double scrollY = vFrac * maxScroll;

        double viewTop = scrollY - offsetY;
        double viewBottom = viewTop + vpH;
        return new double[]{viewTop - OVERSCAN_PX, viewBottom + OVERSCAN_PX};
    }

    private double estimateTotalHeight() {
        Insets ins = getInsets();
        double spacing = getSpacing();
        double y = ins.getTop() + ins.getBottom();
        int managed = 0;
        for (int i = 0, n = logicalChildren.size(); i < n; i++) {
            Node c = logicalChildren.get(i);
            if (!c.isManaged()) continue;
            Double cached = cachedHeights.get(c);
            y += cached != null ? cached : estimatedHeight;
            managed++;
        }
        if (managed > 1) y += (managed - 1) * spacing;
        return y;
    }

    private void syncAttachedChildren(boolean forceLayout) {
        if (syncingChildren) return;
        syncingChildren = true;
        try {
            boolean nextVirt = shouldVirtualize();
            if (!nextVirt) {
                if (virtualizing) {
                    virtualizing = false;
                    for (Node c : logicalChildren) {
                        restoreIfHidden(c);
                    }
                    hiddenForMeasure.clear();
                    attachedSet.clear();
                }
                ComponentSupport.reconcileNodes(getChildren(), logicalChildren);
                return;
            }

            if (!virtualizing) {
                // Seed cached heights from existing laid-out children when entering virtualization.
                double curW = getWidth() - getInsets().getLeft() - getInsets().getRight();
                if (curW > 0) {
                    measuredWidth = curW;
                    for (int i = 0, n = logicalChildren.size(); i < n; i++) {
                        Node c = logicalChildren.get(i);
                        if (c.isManaged() && c.getParent() == this && !(c instanceof Parent p && p.isNeedsLayout())) {
                            double h = c.getLayoutBounds().getHeight();
                            if (h > 0) {
                                Insets m = VBox.getMargin(c);
                                double mv = m != null ? m.getTop() + m.getBottom() : 0;
                                cachedHeights.put(c, snapSizeY(h) + mv);
                            }
                        }
                    }
                }
            }
            virtualizing = true;
            double[] window = computeCullWindow();
            double cullTop = window[0];
            double cullBottom = window[1];
            Node focused = findFocusedLogicalChild();

            Insets ins = getInsets();
            double spacing = getSpacing();
            double y = ins.getTop();
            int managedIdx = 0;

            List<Node> desiredAttached = new ArrayList<>(16);
            attachedSet.clear();

            for (int i = 0, n = logicalChildren.size(); i < n; i++) {
                Node c = logicalChildren.get(i);
                if (!c.isManaged()) {
                    // Keep unmanaged nodes (e.g. Modal anchors) attached so they retain Scene access.
                    desiredAttached.add(c);
                    attachedSet.add(c);
                    continue;
                }
                if (managedIdx > 0) y += spacing;
                managedIdx++;

                Double cached = cachedHeights.get(c);
                double h = cached != null ? cached : estimatedHeight;
                boolean inWindow = (y + h >= cullTop) && (y <= cullBottom);
                boolean isFocused = (c == focused);
                boolean dirty = (cached == null) || (c instanceof Parent p && p.isNeedsLayout());

                if (inWindow || isFocused) {
                    restoreIfHidden(c);
                    desiredAttached.add(c);
                    attachedSet.add(c);
                } else if (dirty) {
                    // Attach invisibly for one CSS+layout pass to measure exact styled height.
                    hideForMeasure(c);
                    desiredAttached.add(c);
                    attachedSet.add(c);
                } else {
                    restoreIfHidden(c);
                }
                y += h;
            }

            boolean changed = reconcileAttachedInPlace(desiredAttached);
            if (changed || forceLayout) {
                requestLayout();
            }
        } finally {
            syncingChildren = false;
        }
    }

    /**
     * Updates {@link #getChildren()} to match {@code desired} while keeping every surviving
     * node attached in place (never detaching visible children from the Scene).
     */
    private boolean reconcileAttachedInPlace(List<Node> desired) {
        var kids = getChildren();
        int desiredSize = desired.size();
        if (kids.size() == desiredSize) {
            boolean identical = true;
            for (int i = 0; i < desiredSize; i++) {
                if (kids.get(i) != desired.get(i)) {
                    identical = false;
                    break;
                }
            }
            if (identical) return false;
        }

        // Remove departing nodes first (back-to-front to minimize array shifts).
        for (int i = kids.size() - 1; i >= 0; i--) {
            if (!attachedSet.contains(kids.get(i))) {
                kids.remove(i);
            }
        }

        // Insert entering nodes at their exact logical positions.
        for (int i = 0; i < desiredSize; i++) {
            Node want = desired.get(i);
            if (i >= kids.size()) {
                kids.add(want);
            } else if (kids.get(i) != want) {
                if (kids.contains(want)) {
                    // Relative order of surviving children changed: reset cleanly.
                    kids.setAll(desired);
                    return true;
                }
                kids.add(i, want);
            }
        }
        return true;
    }

    private void hideForMeasure(Node node) {
        if (node.isVisible()) {
            node.setVisible(false);
            hiddenForMeasure.add(node);
        }
    }

    private void restoreIfHidden(Node node) {
        if (hiddenForMeasure.remove(node) && node.isManaged()) {
            node.setVisible(true);
        }
    }

    private double measureChildHeight(Node child, double availW) {
        Insets margin = VBox.getMargin(child);
        double marginH = margin != null ? margin.getLeft() + margin.getRight() : 0;
        double marginV = margin != null ? margin.getTop() + margin.getBottom() : 0;
        double childW;
        if (isFillWidth() && child.isResizable()) {
            childW = Math.max(0, availW - marginH);
        } else {
            double minW = child.minWidth(-1);
            double prefW = child.prefWidth(-1);
            double maxW = child.maxWidth(-1);
            childW = Math.min(Math.max(0, availW - marginH), snapSizeX(boundedSize(minW, prefW, maxW)));
        }
        double minH = child.minHeight(childW);
        double prefH = child.prefHeight(childW);
        double maxH = child.maxHeight(childW);
        double h = snapSizeY(boundedSize(minH, prefH, maxH)) + marginV;
        return Math.max(0, h);
    }

    private static double boundedSize(double min, double pref, double max) {
        double a = pref >= min ? pref : min;
        double b = min >= max ? min : max;
        return a <= b ? a : b;
    }

    @Override
    protected double computeMinHeight(double width) {
        if (!virtualizing) return super.computeMinHeight(width);
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        if (!virtualizing) return super.computePrefHeight(width);

        Insets ins = getInsets();
        double availW = width > 0 ? width - ins.getLeft() - ins.getRight()
                : (getWidth() > 0 ? getWidth() - ins.getLeft() - ins.getRight() : -1);
        boolean matchesMeasured = availW > 0 && (measuredWidth <= 0 || Math.abs(availW - measuredWidth) <= 0.5);

        double spacing = getSpacing();
        double total = ins.getTop() + ins.getBottom();
        int managed = 0;
        double sumMeasured = 0;
        int countMeasured = 0;

        for (int i = 0, n = logicalChildren.size(); i < n; i++) {
            Node c = logicalChildren.get(i);
            if (!c.isManaged()) continue;
            double h;
            if (attachedSet.contains(c) && availW > 0) {
                Double cached = matchesMeasured ? cachedHeights.get(c) : null;
                if (cached != null && !(c instanceof Parent p && p.isNeedsLayout())) {
                    h = cached;
                } else {
                    h = measureChildHeight(c, availW);
                    if (matchesMeasured) {
                        cachedHeights.put(c, h);
                        sumMeasured += h;
                        countMeasured++;
                    }
                }
            } else {
                Double cached = cachedHeights.get(c);
                h = cached != null ? cached : estimatedHeight;
            }
            total += h;
            managed++;
        }
        if (countMeasured > 0) {
            estimatedHeight = sumMeasured / countMeasured;
        }
        if (managed > 1) total += (managed - 1) * spacing;
        return total;
    }

    @Override
    protected void layoutChildren() {
        if (!virtualizing) {
            super.layoutChildren();
            return;
        }

        inLayout = true;
        try {
            Insets ins = getInsets();
            double left = ins.getLeft();
            double top = ins.getTop();
            double availW = snapSizeX(Math.max(0, getWidth() - left - ins.getRight()));
            if (availW > 0 && measuredWidth > 0 && Math.abs(availW - measuredWidth) > 0.5) {
                cachedHeights.clear();
            }
            if (availW > 0) {
                measuredWidth = availW;
            }

            double[] window = computeCullWindow();
            double cullTop = window[0];
            double cullBottom = window[1];
            Node focused = findFocusedLogicalChild();

            Pos align = getAlignment() != null ? getAlignment() : Pos.TOP_LEFT;
            HPos hpos = align.getHpos();
            double spacing = snapSpaceY(getSpacing());
            double y = top;
            int managed = 0;

            for (int i = 0, n = logicalChildren.size(); i < n; i++) {
                Node c = logicalChildren.get(i);
                if (!c.isManaged()) continue;
                if (managed > 0) y += spacing;
                managed++;

                if (attachedSet.contains(c)) {
                    Insets margin = VBox.getMargin(c);
                    double mLeft = margin != null ? margin.getLeft() : 0;
                    double mRight = margin != null ? margin.getRight() : 0;
                    double mTop = margin != null ? margin.getTop() : 0;
                    double mBottom = margin != null ? margin.getBottom() : 0;

                    double innerAvailW = Math.max(0, availW - mLeft - mRight);
                    double childW;
                    if (isFillWidth() && c.isResizable()) {
                        childW = innerAvailW;
                    } else {
                        childW = Math.min(innerAvailW,
                                snapSizeX(boundedSize(c.minWidth(-1), c.prefWidth(-1), c.maxWidth(-1))));
                    }
                    double childH;
                    Double cached = cachedHeights.get(c);
                    if (cached != null && !(c instanceof Parent p && p.isNeedsLayout()) && mTop == 0 && mBottom == 0) {
                        childH = cached;
                    } else {
                        childH = snapSizeY(boundedSize(c.minHeight(childW), c.prefHeight(childW), c.maxHeight(childW)));
                    }
                    double totalH = childH + mTop + mBottom;
                    cachedHeights.put(c, totalH);

                    double x = left + mLeft;
                    if (hpos == HPos.CENTER) {
                        x += (innerAvailW - childW) / 2.0;
                    } else if (hpos == HPos.RIGHT) {
                        x += (innerAvailW - childW);
                    }

                    boolean inWindow = (y + totalH >= cullTop) && (y <= cullBottom);
                    if (inWindow || c == focused) {
                        restoreIfHidden(c);
                    } else {
                        hideForMeasure(c);
                    }
                    c.resizeRelocate(snapPositionX(x), snapPositionY(y + mTop), childW, childH);
                    y += totalH;
                } else {
                    Double cached = cachedHeights.get(c);
                    y += cached != null ? cached : estimatedHeight;
                }
            }
        } finally {
            inLayout = false;
        }
    }
}
