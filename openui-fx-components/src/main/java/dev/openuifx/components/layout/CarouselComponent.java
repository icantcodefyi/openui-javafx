package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** Carousel: slides that scroll sideways. */
public final class CarouselComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox wrapper = new VBox(8);
        wrapper.getStyleClass().add("openui-carousel");

        HBox track = new HBox(12);
        track.setPadding(new Insets(2, 2, 6, 2));

        ScrollPane scroller = new ScrollPane(track);
        scroller.getStyleClass().add("openui-carousel-scroll");
        // Reserve the bar's height: an AS_NEEDED bar is left out of the preferred height and
        // clips the slides when it appears. A bar with nothing to scroll is disabled and hidden.
        scroller.setHbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
        scroller.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroller.setFitToHeight(true);
        scroller.setPannable(true);
        scroller.setAccessibleText("Carousel");

        Button prev = new Button();
        prev.getStyleClass().add("openui-carousel-nav-btn");
        Node prevIcon = IconGlyphs.createIcon("chevron-left", null, 15);
        AccessibilitySupport.markDecorative(prevIcon);
        prev.setGraphic(prevIcon);
        prev.setAccessibleText("Previous slide");
        prev.setOnAction(e -> scroller.setHvalue(Math.max(0.0, scroller.getHvalue() - 0.35)));

        Button next = new Button();
        next.getStyleClass().add("openui-carousel-nav-btn");
        Node nextIcon = IconGlyphs.createIcon("chevron-right", null, 15);
        AccessibilitySupport.markDecorative(nextIcon);
        next.setGraphic(nextIcon);
        next.setAccessibleText("Next slide");
        next.setOnAction(e -> scroller.setHvalue(Math.min(1.0, scroller.getHvalue() + 0.35)));

        HBox controls = new HBox(6, prev, next);
        controls.setAlignment(Pos.CENTER_RIGHT);

        scroller.viewportBoundsProperty().addListener((obs, o, bounds) ->
                fitCarouselSlides(track, bounds.getWidth(), controls));

        wrapper.getChildren().addAll(scroller, controls);
        wrapper.getProperties().put("openui.carousel.track", track);
        wrapper.getProperties().put("openui.carousel.scroller", scroller);
        wrapper.getProperties().put("openui.carousel.controls", controls);
        update(wrapper, node, ctx);
        return wrapper;
    }

    private static void fitCarouselSlides(HBox track, double viewportWidth, HBox controls) {
        int count = track.getChildren().size();
        if (count == 0 || viewportWidth <= 40) return;
        double spacing = track.getSpacing();
        double insets = track.getPadding().getLeft() + track.getPadding().getRight();
        double avail = viewportWidth - insets;
        double perSlide = (avail - (count - 1) * spacing) / count;
        boolean fitsAll = count <= 3 && perSlide >= 220;
        for (Node n : track.getChildren()) {
            if (n instanceof Region r) {
                r.setPrefWidth(fitsAll ? Math.floor(perSlide) : 300);
            }
        }
        boolean showNav = !fitsAll && count > 1;
        controls.setVisible(showNav);
        controls.setManaged(showNav);
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox wrapper)) return false;
        if (!(wrapper.getProperties().get("openui.carousel.track") instanceof HBox track)) return false;

        String variant = ComponentSupport.str(node.props(), "variant", "card");
        List<Object> rawSlides = node.props().list("children");
        @SuppressWarnings("unchecked")
        List<VBox> pool = (List<VBox>) wrapper.getProperties().computeIfAbsent("openui.carousel.slides", k -> new ArrayList<VBox>());
        while (pool.size() > rawSlides.size()) pool.remove(pool.size() - 1);
        List<Node> slides = new ArrayList<>(rawSlides.size());

        for (int idx = 0; idx < rawSlides.size(); idx++) {
            Object slideObj = rawSlides.get(idx);
            if (idx == pool.size()) {
                VBox fresh = new VBox(8);
                fresh.getStyleClass().add("openui-carousel-slide");
                pool.add(fresh);
            }
            VBox slideBox = pool.get(idx);
            ComponentSupport.setVariantClass(slideBox, "openui-carousel-slide-", variant, "card", "sunk");
            slideBox.setAccessibleRoleDescription("slide " + (idx + 1) + " of " + rawSlides.size());

            List<Node> content = new ArrayList<>();
            if (slideObj instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof UINode child) {
                        Node rendered = ctx.render(child);
                        if (rendered != null) content.add(rendered);
                    }
                }
            } else if (slideObj instanceof UINode singleChild) {
                Node rendered = ctx.render(singleChild);
                if (rendered != null) content.add(rendered);
            }
            ComponentSupport.reconcileNodes(slideBox.getChildren(), content);
            slides.add(slideBox);
        }

        ComponentSupport.reconcileNodes(track.getChildren(), slides);
        if (wrapper.getProperties().get("openui.carousel.scroller") instanceof ScrollPane sp) {
            AccessibilitySupport.setAccessibleText(sp, slides.isEmpty()
                    ? "Carousel"
                    : "Carousel, " + slides.size() + (slides.size() == 1 ? " slide" : " slides"));
            if (wrapper.getProperties().get("openui.carousel.controls") instanceof HBox controls) {
                fitCarouselSlides(track, sp.getViewportBounds().getWidth(), controls);
            }
        }
        return true;
    }
}
