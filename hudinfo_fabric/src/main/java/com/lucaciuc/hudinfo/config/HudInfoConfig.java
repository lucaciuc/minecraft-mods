package com.lucaciuc.hudinfo.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.lucaciuc.hudinfo.HudInfoModClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class HudInfoConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("hudinfo.json");
    private static HudInfoConfig INSTANCE;

    public static final int[] COLOR_PRESETS = {
            0xFFFFFFFF, // White
            0xFFD8DEE9, // Soft Silver
            0xFF55FFFF, // Aqua
            0xFFFFD166, // Gold
            0xFF55FF55, // Green
            0xFFFFFF55, // Yellow
            0xFFFF88FF, // Pink
            0xFFFF6B6B  // Coral Red
    };

    public static final String[] COLOR_NAMES = {
            "White", "Silver", "Aqua", "Gold", "Green", "Yellow", "Pink", "Red"
    };

    public boolean separateElements = false;
    public GroupOrientation groupOrientation = GroupOrientation.VERTICAL;
    public GroupOrder groupOrder = GroupOrder.FPS_FIRST;
    public CoordsFormat coordsFormat = CoordsFormat.COMPACT;
    public boolean snapToGuides = true;
    public boolean dockTop = false;

    public ElementConfig grouped = defaultGrouped();
    public ElementConfig fps = defaultFps();
    public ElementConfig coords = defaultCoords();

    public enum GroupOrientation {
        VERTICAL("Vertical"),
        HORIZONTAL("Horizontal");

        public final String label;

        GroupOrientation(String label) {
            this.label = label;
        }

        public GroupOrientation next() {
            return this == VERTICAL ? HORIZONTAL : VERTICAL;
        }
    }

    public enum GroupOrder {
        FPS_FIRST("FPS -> XYZ"),
        COORDS_FIRST("XYZ -> FPS");

        public final String label;

        GroupOrder(String label) {
            this.label = label;
        }

        public GroupOrder next() {
            return this == FPS_FIRST ? COORDS_FIRST : FPS_FIRST;
        }
    }

    public enum CoordsFormat {
        COMPACT("XYZ: x / y / z"),
        LABELED("X: x Y: y Z: z"),
        STACKED("3-Line Stacked");

        public final String label;

        CoordsFormat(String label) {
            this.label = label;
        }

        public CoordsFormat next() {
            CoordsFormat[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public enum TextAlign {
        LEFT("Left"),
        CENTER("Center"),
        RIGHT("Right");

        public final String label;

        TextAlign(String label) {
            this.label = label;
        }

        public TextAlign next() {
            TextAlign[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public static class ElementConfig {
        public boolean enabled = true;
        public float anchorX = 0.0f;
        public float anchorY = 0.0f;
        public int offsetX = 2;
        public int offsetY = 2;
        public float scale = 1.0f;
        public TextAlign textAlign = TextAlign.LEFT;
        public boolean showBackground = true;
        public float backgroundOpacity = 0.565f; // ~0x90/255
        public boolean textShadow = true;
        public int textColor = 0xFFFFFFFF;

        public ElementConfig copy() {
            ElementConfig c = new ElementConfig();
            c.enabled = this.enabled;
            c.anchorX = this.anchorX;
            c.anchorY = this.anchorY;
            c.offsetX = this.offsetX;
            c.offsetY = this.offsetY;
            c.scale = this.scale;
            c.textAlign = this.textAlign;
            c.showBackground = this.showBackground;
            c.backgroundOpacity = this.backgroundOpacity;
            c.textShadow = this.textShadow;
            c.textColor = this.textColor;
            return c;
        }

        public void normalize() {
            if (!Float.isFinite(anchorX)) anchorX = 0.0f;
            if (!Float.isFinite(anchorY)) anchorY = 0.0f;
            anchorX = snapAnchor(anchorX);
            anchorY = snapAnchor(anchorY);
            if (!Float.isFinite(scale)) scale = 1.0f;
            scale = Math.clamp(scale, 0.5f, 2.0f);
            if (textAlign == null) textAlign = TextAlign.LEFT;
            if (!Float.isFinite(backgroundOpacity)) backgroundOpacity = 0.565f;
            backgroundOpacity = Math.clamp(backgroundOpacity, 0.0f, 1.0f);
            textColor = (textColor & 0x00FFFFFF) | 0xFF000000;
        }

        public int computeScreenX(int elemWidth, int screenWidth) {
            int anchorPos = Math.round(this.anchorX * screenWidth);
            int selfRef = Math.round(this.anchorX * elemWidth);
            int raw = anchorPos - selfRef + this.offsetX;
            return Math.clamp(raw, 0, Math.max(0, screenWidth - elemWidth));
        }

        public int computeScreenY(int elemHeight, int screenHeight) {
            int anchorPos = Math.round(this.anchorY * screenHeight);
            int selfRef = Math.round(this.anchorY * elemHeight);
            int raw = anchorPos - selfRef + this.offsetY;
            return Math.clamp(raw, 0, Math.max(0, screenHeight - elemHeight));
        }

        public void setFromScreenPos(int x, int y, int elemWidth, int elemHeight, int screenWidth, int screenHeight) {
            int clampedX = Math.clamp(x, 0, Math.max(0, screenWidth - elemWidth));
            int clampedY = Math.clamp(y, 0, Math.max(0, screenHeight - elemHeight));
            float centerX = (clampedX + elemWidth * 0.5f) / Math.max(1, screenWidth);
            float centerY = (clampedY + elemHeight * 0.5f) / Math.max(1, screenHeight);

            this.anchorX = centerX < 0.333f ? 0.0f : (centerX > 0.667f ? 1.0f : 0.5f);
            this.anchorY = centerY < 0.333f ? 0.0f : (centerY > 0.667f ? 1.0f : 0.5f);
            this.offsetX = clampedX - (Math.round(this.anchorX * screenWidth) - Math.round(this.anchorX * elemWidth));
            this.offsetY = clampedY - (Math.round(this.anchorY * screenHeight) - Math.round(this.anchorY * elemHeight));
        }

        public int backgroundArgb() {
            int alpha = Math.clamp(Math.round(this.backgroundOpacity * 255.0f), 0, 255);
            return (alpha << 24);
        }

        public String colorName() {
            for (int i = 0; i < COLOR_PRESETS.length; i++) {
                if (COLOR_PRESETS[i] == this.textColor) {
                    return COLOR_NAMES[i];
                }
            }
            return String.format("#%06X", this.textColor & 0xFFFFFF);
        }

        public void cycleColor() {
            for (int i = 0; i < COLOR_PRESETS.length; i++) {
                if (COLOR_PRESETS[i] == this.textColor) {
                    this.textColor = COLOR_PRESETS[(i + 1) % COLOR_PRESETS.length];
                    return;
                }
            }
            this.textColor = COLOR_PRESETS[0];
        }

        private static float snapAnchor(float v) {
            if (v < 0.25f) return 0.0f;
            if (v > 0.75f) return 1.0f;
            return 0.5f;
        }
    }

    public static ElementConfig defaultGrouped() {
        ElementConfig c = new ElementConfig();
        c.anchorX = 0.0f;
        c.anchorY = 0.0f;
        c.offsetX = 2;
        c.offsetY = 2;
        return c;
    }

    public static ElementConfig defaultFps() {
        ElementConfig c = new ElementConfig();
        c.anchorX = 0.0f;
        c.anchorY = 0.0f;
        c.offsetX = 2;
        c.offsetY = 2;
        return c;
    }

    public static ElementConfig defaultCoords() {
        ElementConfig c = new ElementConfig();
        c.anchorX = 0.0f;
        c.anchorY = 0.0f;
        c.offsetX = 2;
        c.offsetY = 20;
        return c;
    }

    public static HudInfoConfig get() {
        if (INSTANCE == null) {
            INSTANCE = load();
        }
        return INSTANCE;
    }

    public static HudInfoConfig load() {
        HudInfoConfig cfg = new HudInfoConfig();
        if (Files.exists(CONFIG_PATH)) {
            try (Reader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
                HudInfoConfig loaded = GSON.fromJson(reader, HudInfoConfig.class);
                if (loaded != null) {
                    cfg = loaded;
                }
            } catch (Exception e) {
                HudInfoModClient.LOGGER.warn("Failed to load hudinfo.json, using defaults: {}", e.getMessage());
            }
        }
        cfg.normalize();
        INSTANCE = cfg;
        return cfg;
    }

    public void save() {
        normalize();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            HudInfoModClient.LOGGER.warn("Failed to save hudinfo.json: {}", e.getMessage());
        }
    }

    public void normalize() {
        if (groupOrientation == null) groupOrientation = GroupOrientation.VERTICAL;
        if (groupOrder == null) groupOrder = GroupOrder.FPS_FIRST;
        if (coordsFormat == null) coordsFormat = CoordsFormat.COMPACT;
        if (grouped == null) grouped = defaultGrouped();
        if (fps == null) fps = defaultFps();
        if (coords == null) coords = defaultCoords();
        grouped.normalize();
        fps.normalize();
        coords.normalize();
    }

    public HudInfoConfig copy() {
        HudInfoConfig c = new HudInfoConfig();
        c.separateElements = this.separateElements;
        c.groupOrientation = this.groupOrientation;
        c.groupOrder = this.groupOrder;
        c.coordsFormat = this.coordsFormat;
        c.snapToGuides = this.snapToGuides;
        c.dockTop = this.dockTop;
        c.grouped = this.grouped.copy();
        c.fps = this.fps.copy();
        c.coords = this.coords.copy();
        return c;
    }

    public void copyFrom(HudInfoConfig other) {
        this.separateElements = other.separateElements;
        this.groupOrientation = other.groupOrientation;
        this.groupOrder = other.groupOrder;
        this.coordsFormat = other.coordsFormat;
        this.snapToGuides = other.snapToGuides;
        this.dockTop = other.dockTop;
        this.grouped = other.grouped.copy();
        this.fps = other.fps.copy();
        this.coords = other.coords.copy();
        normalize();
    }

    public void resetDefaults() {
        this.separateElements = false;
        this.groupOrientation = GroupOrientation.VERTICAL;
        this.groupOrder = GroupOrder.FPS_FIRST;
        this.coordsFormat = CoordsFormat.COMPACT;
        this.snapToGuides = true;
        this.grouped = defaultGrouped();
        this.fps = defaultFps();
        this.coords = defaultCoords();
    }

    public void resetElement(String id) {
        switch (id) {
            case "grouped" -> this.grouped = defaultGrouped();
            case "fps" -> this.fps = defaultFps();
            case "coords" -> this.coords = defaultCoords();
            default -> {
            }
        }
    }

    public void applyCornerPreset(String id, float anchorX, float anchorY) {
        ElementConfig target = switch (id) {
            case "fps" -> this.fps;
            case "coords" -> this.coords;
            default -> this.grouped;
        };
        target.anchorX = anchorX;
        target.anchorY = anchorY;
        target.offsetX = anchorX == 0.0f ? 2 : (anchorX == 1.0f ? -2 : 0);
        target.offsetY = anchorY == 0.0f ? 2 : (anchorY == 1.0f ? -2 : 0);
        if (anchorX == 1.0f) {
            target.textAlign = TextAlign.RIGHT;
        } else if (anchorX == 0.5f) {
            target.textAlign = TextAlign.CENTER;
        } else {
            target.textAlign = TextAlign.LEFT;
        }
    }
}
