package dev.openuifx.components.support;

import dev.openuifx.api.FxComponent;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Drop-in vertical {@link VBox} that culls far-offscreen children when hosted inside
 * a {@link ScrollPane}.
 *
 * <p>Children outside the viewport + overscan band are measured once when created (or
 * whenever their subtree requests layout), have their exact CSS-styled height cached,
 * and are detached from the live scene graph until scrolled back into view. When more than
 * 256 rows wait, a pass measures 48 and later pulses measure the rest. This keeps
 * {@code applyCss()}, {@code layout()}, and software rendering cost O(viewport) as
 * streamed answers grow to thousands of statements, while preserving focus and typed input. After a width
 * change, detached rows use an estimate until measured at the new width.
 *
 * <p>Large text-only columns without a scroll pane use the scene bounds as their window.
 * Other columns without a scroll pane, columns below the virtualization
 * threshold, and columns with non-start justification or VGrow children
 * delegate transparently to standard {@link VBox} behavior.
 */
public final class ViewportVBox extends VBox {

    private static final int SCENE_THRESHOLD = 512;
    private static final int VIRTUALIZE_THRESHOLD = 12;
    private static final double OVERSCAN_PX = 160.0;
    private static final double DEFAULT_ESTIMATED_HEIGHT = 80.0;
    // JavaFX 21 records every styled Parent under a node with stylesheets in a list it searches
    // linearly, so styling thousands of new rows at once costs O(n^2). Up to MEASURE_ALL new offscreen
    // rows are measured together. Past that, MEASURE_BATCH per pass, and the rest use the running
    // estimate until a later pulse measures them.
    private static final int MEASURE_ALL = 256;
    private static final int MEASURE_BATCH = 48;

    // Most columns are small card bodies, so start every map small. They grow on demand.
    private static final int SMALL = 4;
    private final List<Node> logicalChildren = new ArrayList<>();
    private final IdentityHashMap<Node, Double> cachedHeights = new IdentityHashMap<>(SMALL);
    private final IdentityHashMap<Node, Integer> heightGenerations = new IdentityHashMap<>(SMALL);
    /** Whether a child holds anything focusable, with the child's render stamp when it was looked at. */
    private final IdentityHashMap<Node, Focusable> cachedFocusable = new IdentityHashMap<>(SMALL);

    private record Focusable(boolean result, Object stamp) {}
    private final Set<Node> attachedSet = Collections.newSetFromMap(new IdentityHashMap<>(SMALL));
    private final Set<Node> hiddenForMeasure = Collections.newSetFromMap(new IdentityHashMap<>(SMALL));
    private final Set<Node> focusKeepAlive = Collections.newSetFromMap(new IdentityHashMap<>(SMALL));
    // Attached heights at widths other than the measured one, such as a scroll pane probing
    // without its vertical bar. They last until the next requestLayout, like Parent's size cache.
    private final IdentityHashMap<Node, double[]> probedHeights = new IdentityHashMap<>(SMALL);

    private boolean virtualizing;
    private boolean allowVirtualize = true;
    private boolean syncingChildren;
    private boolean inLayout;
    private boolean cullScheduled;
    private int widthGeneration;
    private double measuredWidth = -1;
    private double lastVpWidth = -1;
    private double lastVpHeight = -1;
    private double lastVpMinY = Double.NaN;
    private double estimatedHeight = DEFAULT_ESTIMATED_HEIGHT;

    private ScrollPane scrollPane;
    private Scene observedScene;
    private final InvalidationListener vvalueListener = obs -> onViewportChanged();
    private final InvalidationListener boundsListener = obs -> onViewportBoundsChanged();
    private final ChangeListener<Node> focusOwnerListener = (obs, oldFocus, newFocus) -> onFocusOwnerChanged(newFocus);

    private final InvalidationListener sceneBounds = ignored -> sceneWindowChanged();

    private static final String TEXT_ONLY = "openui.viewport.textOnly";

    /**
     * Marks a node that shows only text, with no controls or focus stops, as a {@link Label} is.
     * A column of such nodes without a scroll pane may detach the rows outside the scene, as it
     * does for labels.
     *
     * @param node     a row of a column
     * @param textOnly whether the node holds only text
     */
    public static void setTextOnly(Node node, boolean textOnly) {
        if (textOnly) node.getProperties().put(TEXT_ONLY, Boolean.TRUE);
        else node.getProperties().remove(TEXT_ONLY);
    }

    /**
     * Marks a container whose text-only state follows its current rows, such as a card that holds
     * only text while its rows do. The test runs each time the column asks.
     *
     * @param node     a row of a column
     * @param textOnly whether the node holds only text right now
     */
    public static void setTextOnly(Node node, BooleanSupplier textOnly) {
        node.getProperties().put(TEXT_ONLY, textOnly);
    }

    /**
     * Whether a node is a {@link Label} or was marked as text-only with {@link #setTextOnly}.
     *
     * @param node a node
     * @return whether the node shows only text
     */
    public static boolean isTextOnly(Node node) {
        if (node instanceof Label) return true;
        if (!node.hasProperties()) return false;
        Object mark = node.getProperties().get(TEXT_ONLY);
        return mark == Boolean.TRUE || mark instanceof BooleanSupplier test && test.getAsBoolean();
    }

    private void sceneWindowChanged() {
        if (scrollPane == null && logicalChildren.size() >= SCENE_THRESHOLD) onViewportChanged();
    }

    private boolean detached;

    public ViewportVBox() {
        parentProperty().addListener((obs, oldP, newP) -> {
            detached = newP == null;
            resolveScrollPane();
            if (!detached) syncAttachedChildren(true);
        });
        sceneProperty().addListener((obs, oldS, newS) -> {
            if (observedScene != null) {
                observedScene.heightProperty().removeListener(sceneBounds);
                observedScene.widthProperty().removeListener(sceneBounds);
                observedScene.focusOwnerProperty().removeListener(focusOwnerListener);
            }
            observedScene = newS;
            if (observedScene != null) {
                observedScene.heightProperty().addListener(sceneBounds);
                observedScene.widthProperty().addListener(sceneBounds);
                observedScene.focusOwnerProperty().addListener(focusOwnerListener);
            }
            resolveScrollPane();
            if (scrollPane == null && logicalChildren.size() >= SCENE_THRESHOLD) syncAttachedChildren(true);
        });
        localToSceneTransformProperty().addListener((obs, old, current) -> sceneWindowChanged());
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
        // A container that replaced another, as a Stack redefining a Card, takes the rows it
        // reuses from the old one, which would otherwise keep them and this one drop them.
        for (Node child : desired) {
            Parent parent = child.getParent();
            if (parent instanceof ViewportVBox other && other != this) other.release(child);
        }
        int common = 0;
        int limit = Math.min(desired.size(), logicalChildren.size());
        while (common < limit && logicalChildren.get(common) == desired.get(common)) common++;
        boolean sameList = common == logicalChildren.size() && common == desired.size();
        if (common == logicalChildren.size()) {
            // A streaming append leaves every cached row and hidden flag valid.
            for (int i = common; i < desired.size(); i++) logicalChildren.add(desired.get(i));
        } else {
            // Prune cached heights and hidden flags for removed children.
            if (!logicalChildren.isEmpty()) {
                Set<Node> nextSet = Collections.newSetFromMap(new IdentityHashMap<>(desired.size()));
                nextSet.addAll(desired);
                cachedHeights.keySet().retainAll(nextSet);
                heightGenerations.keySet().retainAll(nextSet);
                cachedFocusable.keySet().retainAll(nextSet);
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
        while (p != null) {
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
        if (logicalChildren.size() < VIRTUALIZE_THRESHOLD) return false;
        if (scrollPane == null) {
            Scene scene = windowScene();
            if (logicalChildren.size() < SCENE_THRESHOLD || scene == null || scene.getHeight() <= 0)
                return false;
            // Without a scroll host, keep controls and their focus traversal in the scene.
            for (Node child : logicalChildren) if (!isTextOnly(child)) return false;
        } else {
            Bounds vp = scrollPane.getViewportBounds();
            if (vp == null || vp.getHeight() <= 0) return false;
        }
        for (int i = 0, n = logicalChildren.size(); i < n; i++) {
            Priority p = VBox.getVgrow(logicalChildren.get(i));
            if (p == Priority.ALWAYS || p == Priority.SOMETIMES) return false;
        }
        return true;
    }

    /**
     * The scene this column shows in. A new parent gets its scene before this column does, so reading
     * it from the parent lets a long column detach its offscreen rows before they join the scene.
     */
    private Scene windowScene() {
        Scene scene = getScene();
        return scene != null || getParent() == null ? scene : getParent().getScene();
    }

    private Node findFocusedLogicalChild() {
        Scene scene = getScene();
        if (scene == null) return null;
        return findLogicalChildFor(scene.getFocusOwner());
    }

    private Node findLogicalChildFor(Node node) {
        Node cur = node;
        while (cur != null) {
            if (cur.getParent() == this) return cur;
            cur = cur.getParent();
        }
        return null;
    }

    private void onFocusOwnerChanged(Node newFocus) {
        if (syncingChildren || !virtualizing || logicalChildren.isEmpty()) return;
        Node focusedChild = findLogicalChildFor(newFocus);
        if (focusedChild == null || !focusedChild.isManaged()) {
            syncAttachedChildren(false);
            return;
        }
        scrollLogicalChildIntoView(focusedChild, newFocus);
        syncAttachedChildren(false);
    }

    private void scrollLogicalChildIntoView(Node logicalChild, Node focusOwner) {
        if (scrollPane == null) return;
        Bounds vp = scrollPane.getViewportBounds();
        if (vp == null || vp.getHeight() <= 0) return;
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
        double maxScroll = Math.max(0.0, effectiveContentH - vpH);
        if (maxScroll <= 0.0) return;

        Insets ins = getInsets();
        double spacing = getSpacing();
        double y = ins.getTop();
        int managedIdx = 0;
        double childTop = -1;
        double childH = estimatedHeight;
        for (int i = 0, n = logicalChildren.size(); i < n; i++) {
            Node c = logicalChildren.get(i);
            if (!c.isManaged()) continue;
            if (managedIdx > 0) y += spacing;
            managedIdx++;
            double h = estimatedHeightOf(c);
            if (c == logicalChild) {
                childTop = y;
                childH = h;
                break;
            }
            y += h;
        }
        if (childTop < 0) return;

        double targetTop = offsetY + childTop;
        double targetBottom = targetTop + childH;
        if (childH > vpH && focusOwner != null && focusOwner != logicalChild) {
            double relY = 0;
            Node n = focusOwner;
            while (n != null && n != logicalChild) {
                relY += n.getLayoutY();
                n = n.getParent();
            }
            double focusH = focusOwner.getLayoutBounds().getHeight();
            if (n == logicalChild && focusH > 0) {
                targetTop = offsetY + childTop + relY;
                targetBottom = targetTop + focusH;
            }
        }

        double vMin = scrollPane.getVmin();
        double vMax = scrollPane.getVmax();
        double vRange = vMax - vMin;
        if (vRange <= 0) return;
        double vFrac = Math.max(0.0, Math.min(1.0, (scrollPane.getVvalue() - vMin) / vRange));
        double scrollY = vFrac * maxScroll;

        double desiredScrollY;
        if (targetTop < scrollY) {
            desiredScrollY = Math.max(0.0, targetTop);
        } else if (targetBottom > scrollY + vpH) {
            desiredScrollY = Math.min(maxScroll, targetBottom - vpH);
        } else {
            return;
        }

        if (Math.abs(desiredScrollY - scrollY) > 0.5) {
            double newVvalue = vMin + (desiredScrollY / maxScroll) * vRange;
            scrollPane.setVvalue(Math.max(vMin, Math.min(vMax, newVvalue)));
        }
    }

    private static boolean fixedHeight(Node child) {
        return child instanceof Region region && region.getPrefHeight() >= 0;
    }

    private double estimatedHeightOf(Node child) {
        Double cached = cachedHeights.get(child);
        return cached != null && (fixedHeight(child) || isHeightFresh(child)) ? cached : estimatedHeight;
    }

    private boolean isHeightFresh(Node child) {
        Integer gen = heightGenerations.get(child);
        return gen != null && gen == widthGeneration && cachedHeights.containsKey(child);
    }

    private boolean isLogicalChildFocusable(Node child) {
        if (child == null || !child.isManaged() || child.isDisabled()) return false;
        if (!child.isVisible() && !hiddenForMeasure.contains(child)) return false;
        // A row of text has no focus stops, so a long column of cards need not walk each one.
        if (isTextOnly(child)) return false;
        boolean attached = child.getParent() == this;
        Object stamp = child.hasProperties() ? child.getProperties().get(FxComponent.RENDERED) : null;
        Focusable cached = cachedFocusable.get(child);
        // A child the renderer skipped keeps its subtree, so its render stamp tells whether it
        // changed, attached or not; a frame that is not laid out leaves every child needing layout.
        // A child without a stamp is trusted only while detached and laid out.
        if (cached != null && (stamp != null ? stamp.equals(cached.stamp())
                : !attached && !(child instanceof Parent p && p.isNeedsLayout()))) {
            return cached.result();
        }
        boolean result = containsFocusableNode(child, true);
        cachedFocusable.put(child, new Focusable(result, stamp));
        return result;
    }

    private boolean containsFocusableNode(Node node, boolean ignoreSelfHidden) {
        if (node == null || node.isDisabled()) return false;
        if (!ignoreSelfHidden && !node.isVisible()) return false;
        if (node.isFocusTraversable()) return true;
        if (node instanceof ViewportVBox nested) {
            for (int i = 0, n = nested.logicalChildren.size(); i < n; i++) {
                if (nested.isLogicalChildFocusable(nested.logicalChildren.get(i))) return true;
            }
            return false;
        }
        if (node instanceof Parent p) {
            var kids = p.getChildrenUnmodifiable();
            for (int i = 0, n = kids.size(); i < n; i++) {
                if (containsFocusableNode(kids.get(i), false)) return true;
            }
        }
        return false;
    }

    private void updateFocusKeepAlive(Node focused) {
        focusKeepAlive.clear();
        int n = logicalChildren.size();
        int first = -1;
        for (int i = 0; i < n && first < 0; i++) {
            if (isLogicalChildFocusable(logicalChildren.get(i))) first = i;
        }
        if (first >= 0) {
            focusKeepAlive.add(logicalChildren.get(first));
            // The last focusable child is at or after the first one.
            for (int i = n - 1; i > first; i--) {
                Node c = logicalChildren.get(i);
                if (isLogicalChildFocusable(c)) {
                    focusKeepAlive.add(c);
                    break;
                }
            }
        }
        if (focused != null) {
            focusKeepAlive.add(focused);
            int focusedIdx = -1;
            for (int i = 0; i < n; i++) {
                if (logicalChildren.get(i) == focused) {
                    focusedIdx = i;
                    break;
                }
            }
            if (focusedIdx >= 0) {
                for (int i = focusedIdx - 1; i >= 0; i--) {
                    Node c = logicalChildren.get(i);
                    if (isLogicalChildFocusable(c)) {
                        focusKeepAlive.add(c);
                        break;
                    }
                }
                for (int i = focusedIdx + 1; i < n; i++) {
                    Node c = logicalChildren.get(i);
                    if (isLogicalChildFocusable(c)) {
                        focusKeepAlive.add(c);
                        break;
                    }
                }
            }
        }
    }

    private double[] computeCullWindow() {
        if (scrollPane == null) {
            Scene scene = windowScene();
            if (scene != null) {
                Bounds window = sceneToLocal(new BoundingBox(0, 0, scene.getWidth(), scene.getHeight()));
                if (window != null) return new double[]{window.getMinY() - OVERSCAN_PX, window.getMaxY() + OVERSCAN_PX};
            }
            return new double[]{Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
        }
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
            y += estimatedHeightOf(c);
            managed++;
        }
        if (managed > 1) y += (managed - 1) * spacing;
        return y;
    }

    private void syncAttachedChildren(boolean forceLayout) {
        if (syncingChildren || detached) return;
        syncingChildren = true;
        try {
            // A replacement container can take ownership before this one leaves the scene.
            logicalChildren.removeIf(child -> child.getParent() != null && child.getParent() != this);
            boolean nextVirt = shouldVirtualize();
            if (!nextVirt) {
                if (virtualizing) {
                    virtualizing = false;
                    for (Node c : logicalChildren) {
                        restoreIfHidden(c);
                    }
                    hiddenForMeasure.clear();
                    attachedSet.clear();
                    focusKeepAlive.clear();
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
                                heightGenerations.put(c, widthGeneration);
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
            updateFocusKeepAlive(focused);

            Insets ins = getInsets();
            double spacing = getSpacing();
            double y = ins.getTop();
            int managedIdx = 0;

            List<Node> desiredAttached = new ArrayList<>(16);
            attachedSet.clear();
            int unmeasured = 0;
            for (int i = 0, n = logicalChildren.size(); i < n && unmeasured <= MEASURE_ALL; i++) {
                if (needsMeasure(logicalChildren.get(i))) unmeasured++;
            }
            int measureBudget = unmeasured <= MEASURE_ALL ? unmeasured : MEASURE_BATCH;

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

                double h = estimatedHeightOf(c);
                boolean inWindow = (y + h >= cullTop) && (y <= cullBottom);
                boolean keepVisible = inWindow || focusKeepAlive.contains(c);
                // Stale rows use the current width's estimate until they enter the window.
                // Only new or independently dirtied rows need a hidden measurement pass.
                boolean dirty = needsMeasure(c);

                if (keepVisible) {
                    restoreIfHidden(c);
                    desiredAttached.add(c);
                    attachedSet.add(c);
                } else if (dirty && measureBudget > 0) {
                    // Attach invisibly for one CSS+layout pass to measure exact styled height.
                    measureBudget--;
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

    private boolean needsMeasure(Node c) {
        return c.isManaged() && (!cachedHeights.containsKey(c) || (c instanceof Parent p && p.isNeedsLayout()));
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

        // Remove departing nodes back to front, one change per contiguous run.
        for (int i = kids.size() - 1; i >= 0; i--) {
            if (attachedSet.contains(kids.get(i))) continue;
            int end = i + 1;
            while (i > 0 && !attachedSet.contains(kids.get(i - 1))) i--;
            kids.remove(i, end);
        }

        Set<Node> present = Collections.newSetFromMap(new IdentityHashMap<>(kids.size() * 2));
        present.addAll(kids);
        int survivor = 0;
        for (int i = 0; i < desiredSize; i++) {
            Node want = desired.get(i);
            if (!present.contains(want)) continue;
            if (kids.get(survivor++) != want) {
                // Relative order of surviving children changed: reset cleanly.
                kids.setAll(desired);
                return true;
            }
        }

        // Insert entering nodes at their exact logical positions, one change per contiguous run.
        for (int i = 0; i < desiredSize; ) {
            if (i < kids.size() && kids.get(i) == desired.get(i)) {
                i++;
                continue;
            }
            int end = i + 1;
            while (end < desiredSize && !present.contains(desired.get(end))) end++;
            kids.addAll(i, desired.subList(i, end));
            i = end;
        }
        return true;
    }

    // Children finish their own layout after layoutChildren returns. Detach measured
    // rows on the next turn even if the user never scrolls the initial viewport.
    private void scheduleCull() {
        if (cullScheduled || hiddenForMeasure.isEmpty() || getScene() == null) return;
        cullScheduled = true;
        Platform.runLater(() -> {
            cullScheduled = false;
            if (virtualizing && getScene() != null && !hiddenForMeasure.isEmpty()) {
                syncAttachedChildren(false);
            }
        });
    }

    private void hideForMeasure(Node node) {
        if (node.isVisible()) {
            node.setVisible(false);
            hiddenForMeasure.add(node);
        }
    }

    private void release(Node child) {
        restoreIfHidden(child);
        logicalChildren.remove(child);
        cachedHeights.remove(child);
        heightGenerations.remove(child);
        cachedFocusable.remove(child);
        attachedSet.remove(child);
        focusKeepAlive.remove(child);
        probedHeights.remove(child);
        getChildren().remove(child);
    }

    private void restoreIfHidden(Node node) {
        if (hiddenForMeasure.remove(node) && node.isManaged()) {
            node.setVisible(true);
        }
    }

    @Override
    public void requestLayout() {
        // Parent's constructor can request layout before the fields above exist.
        // IdentityHashMap.clear walks the whole table, and children request layout often.
        if (probedHeights != null && !probedHeights.isEmpty()) probedHeights.clear();
        super.requestLayout();
    }

    private double probeChildHeight(Node child, double availW) {
        double[] probe = probedHeights.get(child);
        if (probe == null) probedHeights.put(child, probe = new double[]{Double.NaN, 0, Double.NaN, 0});
        if (probe[0] == availW) return probe[1];
        if (probe[2] == availW) return probe[3];
        double height = measureChildHeight(child, availW);
        probe[2] = probe[0];
        probe[3] = probe[1];
        probe[0] = availW;
        probe[1] = height;
        return height;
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
        int unmeasured = 0;

        for (int i = 0, n = logicalChildren.size(); i < n; i++) {
            Node c = logicalChildren.get(i);
            if (!c.isManaged()) continue;
            double h;
            if (attachedSet.contains(c) && availW > 0) {
                Double cached = (matchesMeasured && isHeightFresh(c)) ? cachedHeights.get(c) : null;
                if (cached != null && !(c instanceof Parent p && p.isNeedsLayout())) {
                    h = cached;
                } else {
                    h = probeChildHeight(c, availW);
                    if (matchesMeasured) {
                        cachedHeights.put(c, h);
                        heightGenerations.put(c, widthGeneration);
                    }
                }
                if (!fixedHeight(c)) {
                    sumMeasured += h;
                    countMeasured++;
                }
            } else if (fixedHeight(c) || (matchesMeasured && isHeightFresh(c))) {
                h = estimatedHeightOf(c);
            } else {
                unmeasured++;
                h = 0;
            }
            total += h;
            managed++;
        }
        // ScrollPane probes several widths before committing a resize. Estimate from
        // the attached sample at the requested width without caching speculative sizes.
        double sample = countMeasured > 0 ? sumMeasured / countMeasured : estimatedHeight;
        if (matchesMeasured) estimatedHeight = sample;
        total += unmeasured * sample;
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
                widthGeneration++;
                double sum = 0;
                int count = 0;
                for (Node child : attachedSet) {
                    if (child.isManaged() && !fixedHeight(child)) {
                        double height = measureChildHeight(child, availW);
                        cachedHeights.put(child, height);
                        heightGenerations.put(child, widthGeneration);
                        sum += height;
                        count++;
                    }
                }
                if (count > 0) estimatedHeight = sum / count;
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
                    Double cached = isHeightFresh(c) ? cachedHeights.get(c) : null;
                    if (cached != null && !(c instanceof Parent p && p.isNeedsLayout()) && mTop == 0 && mBottom == 0) {
                        childH = cached;
                    } else {
                        childH = snapSizeY(boundedSize(c.minHeight(childW), c.prefHeight(childW), c.maxHeight(childW)));
                    }
                    double totalH = childH + mTop + mBottom;
                    cachedHeights.put(c, totalH);
                    heightGenerations.put(c, widthGeneration);

                    double x = left + mLeft;
                    if (hpos == HPos.CENTER) {
                        x += (innerAvailW - childW) / 2.0;
                    } else if (hpos == HPos.RIGHT) {
                        x += (innerAvailW - childW);
                    }

                    boolean inWindow = (y + totalH >= cullTop) && (y <= cullBottom);
                    if (inWindow || c == focused || focusKeepAlive.contains(c)) {
                        restoreIfHidden(c);
                    } else {
                        hideForMeasure(c);
                    }
                    c.resizeRelocate(snapPositionX(x), snapPositionY(y + mTop), childW, childH);
                    y += totalH;
                } else {
                    y += estimatedHeightOf(c);
                }
            }
        } finally {
            inLayout = false;
            scheduleCull();
        }
    }
}
