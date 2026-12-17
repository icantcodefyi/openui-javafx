package dev.openuifx.components.support;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Pane;

import java.util.ArrayList;
import java.util.List;

/**
 * Width-aware equal-column grid pane with {@link Orientation#HORIZONTAL} content bias.
 * Computes the largest column count (up to child count) that satisfies {@code minTileWidth},
 * stretches tiles evenly to fill 100% of the available width (eliminating awkward right gaps),
 * and equalizes row heights across every row.
 */
public final class ResponsiveGridPane extends Pane {

    private double minTileWidth;
    private double hgap;
    private double vgap;
    private int maxColumns;
    private int fixedColumns;

    public ResponsiveGridPane(double minTileWidth, double hgap, double vgap) {
        this(minTileWidth, hgap, vgap, 0);
    }

    public ResponsiveGridPane(double minTileWidth, double hgap, double vgap, int maxColumns) {
        this.minTileWidth = Math.max(80, minTileWidth);
        this.hgap = Math.max(0, hgap);
        this.vgap = Math.max(0, vgap);
        this.maxColumns = maxColumns;
        setMaxWidth(Double.MAX_VALUE);
    }

    public void setMinTileWidth(double minTileWidth) {
        double next = Math.max(80, minTileWidth);
        if (this.minTileWidth != next) {
            this.minTileWidth = next;
            requestLayout();
        }
    }

    public void setHgap(double hgap) {
        double next = Math.max(0, hgap);
        if (this.hgap != next) {
            this.hgap = next;
            requestLayout();
        }
    }

    public void setVgap(double vgap) {
        double next = Math.max(0, vgap);
        if (this.vgap != next) {
            this.vgap = next;
            requestLayout();
        }
    }

    public void setMaxColumns(int maxColumns) {
        if (this.maxColumns != maxColumns) {
            this.maxColumns = maxColumns;
            requestLayout();
        }
    }

    /** When {@code fixedColumns > 0}, bypasses responsive width fitting and uses a fixed column count. */
    public void setFixedColumns(int fixedColumns) {
        int next = Math.max(0, fixedColumns);
        if (this.fixedColumns != next) {
            this.fixedColumns = next;
            requestLayout();
        }
    }

    public double getHgap() {
        return hgap;
    }

    public int getFixedColumns() {
        return fixedColumns;
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    private List<Node> managed() {
        List<Node> out = new ArrayList<>(getChildren().size());
        for (Node n : getChildren()) {
            if (n.isManaged()) out.add(n);
        }
        return out;
    }

    private int columnCount(double availWidth, int itemCount) {
        if (itemCount <= 1) return Math.max(1, itemCount);
        if (fixedColumns > 0) {
            return Math.max(1, Math.min(itemCount, fixedColumns));
        }
        double w = availWidth > 0 ? availWidth : (minTileWidth * itemCount + hgap * (itemCount - 1));
        int fit = Math.max(1, (int) Math.floor((w + hgap + 0.5) / (minTileWidth + hgap)));
        int cols = Math.min(itemCount, fit);
        if (maxColumns > 0) cols = Math.min(cols, maxColumns);
        return Math.max(1, cols);
    }

    @Override
    protected double computeMinWidth(double height) {
        Insets ins = getInsets();
        return ins.getLeft() + ins.getRight() + Math.min(minTileWidth, 160);
    }

    @Override
    protected double computePrefWidth(double height) {
        Insets ins = getInsets();
        List<Node> items = managed();
        if (items.isEmpty()) return ins.getLeft() + ins.getRight();
        int cols = maxColumns > 0 ? Math.min(items.size(), maxColumns) : items.size();
        return ins.getLeft() + ins.getRight() + cols * minTileWidth + Math.max(0, cols - 1) * hgap;
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        Insets ins = getInsets();
        List<Node> items = managed();
        if (items.isEmpty()) return ins.getTop() + ins.getBottom();

        double effectiveW = width > 0 ? width : (getWidth() > 0 ? getWidth() : computePrefWidth(-1));
        double availW = Math.max(1, effectiveW - ins.getLeft() - ins.getRight());
        int cols = columnCount(availW, items.size());
        double tileW = Math.max(1, (availW - (cols - 1) * hgap) / cols);

        double totalH = ins.getTop() + ins.getBottom();
        int rows = (items.size() + cols - 1) / cols;
        for (int r = 0; r < rows; r++) {
            double rowH = 0;
            int start = r * cols;
            int end = Math.min(items.size(), start + cols);
            for (int i = start; i < end; i++) {
                rowH = Math.max(rowH, items.get(i).prefHeight(tileW));
            }
            totalH += snapSizeY(rowH);
            if (r > 0) totalH += vgap;
        }
        return totalH;
    }

    @Override
    protected void layoutChildren() {
        Insets ins = getInsets();
        List<Node> items = managed();
        if (items.isEmpty()) return;

        double availW = Math.max(1, getWidth() - ins.getLeft() - ins.getRight());
        int cols = columnCount(availW, items.size());
        double tileW = snapSizeX((availW - (cols - 1) * hgap) / cols);

        double y = ins.getTop();
        int rows = (items.size() + cols - 1) / cols;
        for (int r = 0; r < rows; r++) {
            int start = r * cols;
            int end = Math.min(items.size(), start + cols);
            double rowH = 0;
            for (int i = start; i < end; i++) {
                rowH = Math.max(rowH, items.get(i).prefHeight(tileW));
            }
            rowH = snapSizeY(rowH);

            double x = ins.getLeft();
            for (int i = start; i < end; i++) {
                // Give any rounding remainder pixel to the last column so right edges align crisply
                double w = (i == start + cols - 1)
                        ? snapSizeX(ins.getLeft() + availW - x)
                        : tileW;
                items.get(i).resizeRelocate(snapPositionX(x), snapPositionY(y), Math.max(1, w), Math.max(1, rowH));
                x += tileW + hgap;
            }
            y += rowH + vgap;
        }
    }
}
