package dev.openuifx.components.support;

import javafx.scene.Group;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JavaFX Lucide-compatible vector icon renderer using SVGPath (24x24 viewBox).
 * Supports kebab-case Lucide names plus topical category fallbacks.
 */
public final class IconGlyphs {

    private static final Map<String, String> PATHS = new HashMap<>();
    private static final Map<String, String> CATEGORY_DEFAULTS = new HashMap<>();

    static {
        // Status & checks
        put("check", "M20 6 9 17l-5-5");
        put("circle-check", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-3 10 2 2 4-4");
        put("check-circle", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-3 10 2 2 4-4");
        put("x", "M18 6 6 18M6 6l12 12");
        put("circle-x", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm3 7-6 6m0-6 6 6");
        put("alert-triangle", "M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0zM12 9v4m0 4h.01");
        put("triangle-alert", "M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0zM12 9v4m0 4h.01");
        put("alert-circle", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 6v4m0 4h.01");
        put("circle-alert", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 6v4m0 4h.01");
        put("info", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 14v-4m0-4h.01");
        put("help-circle", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-2.9 7a3 3 0 0 1 5.8 1c0 2-3 3-3 3m.1 4h.01");

        // Navigation & arrows
        put("chevron-right", "m9 18 6-6-6-6");
        put("chevron-left", "m15 18-6-6 6-6");
        put("chevron-down", "m6 9 6 6 6-6");
        put("chevron-up", "m18 15-6-6-6 6");
        put("arrow-right", "M5 12h14m-7-7 7 7-7 7");
        put("arrow-left", "M19 12H5m7 7-7-7 7-7");
        put("arrow-up", "M12 19V5m-7 7 7-7 7 7");
        put("arrow-down", "M12 5v14m7-7-7 7-7-7");
        put("arrow-up-right", "M7 17 17 7M7 7h10v10");
        put("external-link", "M15 3h6v6M10 14 21 3M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6");

        // Actions
        put("plus", "M12 5v14M5 12h14");
        put("minus", "M5 12h14");
        put("search", "M11 3a8 8 0 1 0 0 16 8 8 0 0 0 0-16zm10 18-4.35-4.35");
        put("filter", "M22 3H2l8 9.46V19l4 2v-8.54L22 3z");
        put("settings", "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zm7.4 6a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.85 1 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z");
        put("sliders", "M4 21v-7m0-4V3m8 18v-9m0-4V3m8 18v-5m0-4V3M2 14h4m4-6h4m4 8h4");
        put("edit", "M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7M18.5 2.5a2.12 2.12 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z");
        put("pencil", "M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z");
        put("trash", "M3 6h18m-2 0v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2");
        put("trash-2", "M3 6h18m-2 0v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2m-6 5v6m4-6v6");
        put("copy", "M9 9h11a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1");
        put("download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3");
        put("upload", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M17 8l-5-5-5 5M12 3v12");
        put("refresh-cw", "M21 2v6h-6M3 12a9 9 0 0 1 15-6.7L21 8M3 22v-6h6M21 12a9 9 0 0 1-15 6.7L3 16");
        put("send", "m22 2-7 20-4-9-9-4 20-7zM22 2 11 13");
        put("share", "M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8M16 6l-4-4-4 4M12 2v13");

        // Charts & finance
        put("trending-up", "m22 7-8.5 8.5-5-5L2 17M16 7h6v6");
        put("trending-down", "m22 17-8.5-8.5-5 5L2 7M16 17h6v-6");
        put("activity", "M22 12h-4l-3 9L9 3l-3 9H2");
        put("bar-chart", "M12 20V10m6 10V4M6 20v-4");
        put("bar-chart-2", "M18 20V10M12 20V4M6 20v-6");
        put("bar-chart-3", "M3 3v18h18M18 17V9m-5 8V5m-5 12v-3");
        put("pie-chart", "M21.21 15.89A10 10 0 1 1 8 2.83M22 12A10 10 0 0 0 12 2v10z");
        put("dollar-sign", "M12 1v22M17 5H9.5a3.5 3.5 0 0 0 0 7h5a3.5 3.5 0 0 1 0 7H6");
        put("credit-card", "M2 7a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7zm0 3h20");
        put("wallet", "M20 7H4a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2zm-4 6h.01M18 7V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v2");
        put("shopping-cart", "M1 1h4l2.68 13.39a2 2 0 0 0 2 1.61h9.72a2 2 0 0 0 2-1.61L23 6H6M9 21a1 1 0 1 0 0-2 1 1 0 0 0 0 2zm11 0a1 1 0 1 0 0-2 1 1 0 0 0 0 2z");
        put("shopping-bag", "M6 2 3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4zM3 6h18m-5 4a4 4 0 0 1-8 0");
        put("tag", "M12 2H2v10l9.29 9.29a1 1 0 0 0 1.42 0l8.58-8.58a1 1 0 0 0 0-1.42L12 2zM7 7h.01");

        // Tech & infra
        put("server", "M2 4a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V4zm0 12a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-4zm4-10h.01M6 18h.01");
        put("cpu", "M6 6h12v12H6zM9 1v3m6-3v3M9 20v3m6-3v3M20 9h3m-3 5h3M1 9h3m-3 5h3");
        put("database", "M12 2c-4.97 0-9 1.34-9 3v14c0 1.66 4.03 3 9 3s9-1.34 9-3V5c0-1.66-4.03-3-9-3zm9 10c0 1.66-4.03 3-9 3s-9-1.34-9-3m18-7c0 1.66-4.03 3-9 3S3 6.66 3 5");
        put("cloud", "M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z");
        put("code", "m16 18 6-6-6-6M8 6l-6 6 6 6");
        put("terminal", "m4 17 6-6-6-6m8 14h8");
        put("globe", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zM2 12h20M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z");
        put("wifi", "M5 12.55a11 11 0 0 1 14.08 0M1.42 9a16 16 0 0 1 21.16 0M8.53 16.11a6 6 0 0 1 6.95 0M12 20h.01");
        put("zap", "M13 2 3 14h9l-1 8 10-12h-9l1-8z");
        put("layers", "m12 2 10 5-10 5L2 7l10-5zM2 17l10 5 10-5M2 12l10 5 10-5");
        put("package", "m16.5 9.4-9-5.19M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16zM3.27 6.96 12 12.01l8.73-5.05M12 22.08V12");
        put("rocket", "M4.5 16.5c-1.5 1.26-2 5-2 5s3.74-.5 5-2c.71-.84.7-2.13-.09-2.91a2.18 2.18 0 0 0-2.91-.09zM12 15l-3-3a22 22 0 0 1 2-3.95A12.88 12.88 0 0 1 22 2c0 2.72-.78 7.5-6 11a22.35 22.35 0 0 1-4 2z");
        put("sparkles", "m12 3 1.9 5.8L20 11l-6.1 2.2L12 19l-1.9-5.8L4 11l6.1-2.2L12 3z");

        // Security
        put("shield", "M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z");
        put("shield-check", "M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10zm-3-10 2 2 4-4");
        put("lock", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2zm2 0V7a5 5 0 0 1 10 0v4");
        put("key", "M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.778 7.778 5.5 5.5 0 0 1 7.777-7.777zm0 0L15.5 7.5m0 0 3 3L22 7l-3-3m-3.5 3.5L19 4");
        put("eye", "M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8zm11-3a3 3 0 1 0 0 6 3 3 0 0 0 0-6z");

        // People & communication
        put("user", "M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M12 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8z");
        put("users", "M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2M9 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8zm14 18v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75");
        put("mail", "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zm18 2-10 7L2 6");
        put("bell", "M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9m-4.27 13a2 2 0 0 1-3.46 0");
        put("message-square", "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z");
        put("phone", "M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.13.96.36 1.9.7 2.81a2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45c.91.34 1.85.57 2.81.7A2 2 0 0 1 22 16.92z");

        // Time, travel & places
        put("clock", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 4v6l4 2");
        put("calendar", "M4 4h16a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zm12-2v4M8 2v4M2 10h20");
        put("plane", "M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.1-1.1.5l-.3.5c-.2.5-.1 1 .3 1.3L9 12l-2 3H4l-1 1 3 2 2 3 1-1v-3l3-2 3.5 5.3c.3.4.8.5 1.3.3l.5-.2c.4-.3.6-.7.5-1.2z");
        put("map-pin", "M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0 1 18 0zm-9-3a3 3 0 1 0 0 6 3 3 0 0 0 0-6z");
        put("compass", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm4.24 5.76-2.12 6.36-6.36 2.12 2.12-6.36 6.36-2.12z");
        put("home", "m3 9 9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 22V12h6v10");
        put("building", "M4 2h16v20H4zM9 22v-4h6v4M8 6h.01M16 6h.01M12 6h.01M12 10h.01M12 14h.01M16 10h.01M16 14h.01M8 10h.01M8 14h.01");
        put("briefcase", "M4 7h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zm12 0V5a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v2");
        put("car", "M14 16H9m10 0h3v-3.15a1 1 0 0 0-.84-.99L16 11l-2.7-3.6a1 1 0 0 0-.8-.4H5.24a2 2 0 0 0-1.8 1.1l-.8 1.63A6 6 0 0 0 2 12.42V16h2");
        put("train", "M6 3h12a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zm-2 8h16M8 18l-2 4m10-4 2 4M8 15h.01M16 15h.01");
        put("utensils", "M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2M7 2v20m14-7V2a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3zm0 0v7");
        put("coffee", "M17 8h1a4 4 0 1 1 0 8h-1M3 8h14v9a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4V8zm3-6v3m4-3v3m4-3v3");
        put("hotel", "M3 22V4a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v18M1 22h22M7 6h2m-2 4h2m-2 4h2m6-8h2m-2 4h2m-2 4h2m-5 8v-4h2v4");

        // Content & media
        put("star", "m12 2 3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z");
        put("heart", "M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z");
        put("bookmark", "m19 21-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z");
        put("award", "M12 2a7 7 0 1 0 0 14 7 7 0 0 0 0-14zm-3.79 11.89L7 23l5-3 5 3-1.21-9.12");
        put("target", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 4a6 6 0 1 0 0 12 6 6 0 0 0 0-12zm0 4a2 2 0 1 0 0 4 2 2 0 0 0 0-4z");
        put("flame", "M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z");
        put("file-text", "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zM14 2v6h6M16 13H8m8 4H8m2-8H8");
        put("folder", "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z");
        put("image", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zm3.5 4a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zM21 15l-5-5L5 21");
        put("camera", "M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2zM12 9a4 4 0 1 0 0 8 4 4 0 0 0 0-8z");
        put("sun", "M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10zm0-6v2m0 18v2M4.22 4.22l1.42 1.42m12.72 12.72 1.42 1.42M1 12h2m18 0h2M4.22 19.78l1.42-1.42M18.36 5.64l1.42-1.42");
        put("moon", "M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z");
        put("laptop", "M20 16V7a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v9m16 0H4m16 0 1.28 2.55a1 1 0 0 1-.9 1.45H3.62a1 1 0 0 1-.9-1.45L4 16");
        put("monitor", "M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zm4 18h8m-4-4v4");
        put("headphones", "M3 18v-6a9 9 0 0 1 18 0v6M21 19a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h3zM3 19a2 2 0 0 0 2 2h1a2 2 0 0 0 2-2v-3a2 2 0 0 0-2-2H3z");
        put("keyboard", "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zm2 4h.01M10 8h.01M14 8h.01M18 8h.01M8 12h.01M12 12h.01M16 12h.01M7 16h10");

        // Category defaults
        CATEGORY_DEFAULTS.put("finance", "dollar-sign");
        CATEGORY_DEFAULTS.put("charts", "bar-chart-3");
        CATEGORY_DEFAULTS.put("security", "shield");
        CATEGORY_DEFAULTS.put("travel", "plane");
        CATEGORY_DEFAULTS.put("people", "users");
        CATEGORY_DEFAULTS.put("time", "clock");
        CATEGORY_DEFAULTS.put("communication", "mail");
        CATEGORY_DEFAULTS.put("commerce", "shopping-cart");
        CATEGORY_DEFAULTS.put("dev", "code");
        CATEGORY_DEFAULTS.put("media", "image");
        CATEGORY_DEFAULTS.put("alerts", "alert-circle");
        CATEGORY_DEFAULTS.put("location", "map-pin");
    }

    private static final String FALLBACK_PATH =
            "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 8a2 2 0 1 0 0 4 2 2 0 0 0 0-4z";

    private static void put(String name, String svg) {
        PATHS.put(name, svg);
    }

    private IconGlyphs() {}

    public static String resolvePath(String name, String category) {
        if (name != null && !name.isBlank()) {
            String key = name.trim().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
            String exact = PATHS.get(key);
            if (exact != null) return exact;
            // Prefix / contains heuristic for common Lucide variants (e.g. "chart-bar" -> "bar-chart")
            for (Map.Entry<String, String> entry : PATHS.entrySet()) {
                if (key.contains(entry.getKey()) || entry.getKey().contains(key)) {
                    return entry.getValue();
                }
            }
        }
        if (category != null && !category.isBlank()) {
            String catKey = CATEGORY_DEFAULTS.get(category.trim().toLowerCase(Locale.ROOT));
            if (catKey != null && PATHS.containsKey(catKey)) {
                return PATHS.get(catKey);
            }
        }
        return FALLBACK_PATH;
    }

    public static StackPane createIcon(String name, String category, double sizePx) {
        StackPane box = new StackPane();
        box.getStyleClass().add("openui-icon");
        box.setFocusTraversable(false);
        updateIcon(box, name, category, sizePx);
        return box;
    }

    public static void updateIcon(StackPane box, String name, String category, double sizePx) {
        String d = resolvePath(name, category);
        double size = sizePx > 0 ? sizePx : 16;
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);

        SVGPath path;
        if (!box.getChildren().isEmpty() && box.getChildren().get(0) instanceof Group g
                && !g.getChildren().isEmpty() && g.getChildren().get(0) instanceof SVGPath existing) {
            path = existing;
        } else {
            path = new SVGPath();
            path.getStyleClass().add("openui-icon-path");
            path.setFill(Color.TRANSPARENT);
            path.setStrokeLineCap(StrokeLineCap.ROUND);
            path.setStrokeLineJoin(StrokeLineJoin.ROUND);
            path.setStrokeWidth(2.0);
            AccessibilitySupport.markDecorative(path);
            Group group = new Group(path);
            AccessibilitySupport.markDecorative(group);
            box.getChildren().setAll(group);
        }

        if (!d.equals(path.getContent())) {
            path.setContent(d);
        }
        double scale = size / 24.0;
        path.setScaleX(scale);
        path.setScaleY(scale);
    }

    public static double sizeTokenToPx(String token, double fallback) {
        if (token == null || token.isBlank()) return fallback;
        return switch (token.trim().toLowerCase(Locale.ROOT)) {
            case "xs", "extra-small" -> 12;
            case "s", "sm", "small" -> 16;
            case "m", "md", "medium" -> 20;
            case "l", "lg", "large" -> 24;
            case "xl" -> 32;
            default -> fallback;
        };
    }
}
