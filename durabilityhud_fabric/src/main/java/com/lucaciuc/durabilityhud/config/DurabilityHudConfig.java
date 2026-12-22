package com.lucaciuc.durabilityhud.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.lucaciuc.durabilityhud.DurabilityHudModClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class DurabilityHudConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("durabilityhud.json");
    private static DurabilityHudConfig INSTANCE;

    public boolean separateArmor = false;
    public ArmorLayout armorLayout = ArmorLayout.VERTICAL;
    public ArmorOrder armorOrder = ArmorOrder.HEAD_TO_FEET;
    public boolean snapToGuides = true;
    public boolean dockTop = true;

    public ElementConfig mainHand = defaultMainHand();
    public ElementConfig offhand = defaultOffhand();
    public ElementConfig armorGroup = defaultArmorGroup();
    public ElementConfig helmet = defaultArmorPiece(2);
    public ElementConfig chestplate = defaultArmorPiece(24);
    public ElementConfig leggings = defaultArmorPiece(46);
    public ElementConfig boots = defaultArmorPiece(68);

    public enum DisplayFormat {
        FRACTION("Cur/Max"),
        REMAINING("Remaining"),
        PERCENT("Percent"),
        BOTH("Cur (%)");

        public final String label;

        DisplayFormat(String label) {
            this.label = label;
        }

        public DisplayFormat next() {
            DisplayFormat[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public String format(int current, int max) {
            int pct = max > 0 ? Math.clamp(Math.round((current * 100.0f) / max), 0, 100) : 0;
            return switch (this) {
                case FRACTION -> current + "/" + max;
                case REMAINING -> Integer.toString(current);
                case PERCENT -> pct + "%";
                case BOTH -> current + " (" + pct + "%)";
            };
        }
    }

    public enum TextSide {
        RIGHT("Right"),
        LEFT("Left"),
        ABOVE("Above"),
        BELOW("Below");

        public final String label;

        TextSide(String label) {
            this.label = label;
        }

        public TextSide next() {
            TextSide[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public enum ArmorLayout {
        VERTICAL("Vertical"),
        HORIZONTAL("Horizontal"),
        GRID_2X2("Grid 2x2");

        public final String label;

        ArmorLayout(String label) {
            this.label = label;
        }

        public ArmorLayout next() {
            ArmorLayout[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public enum ArmorOrder {
        HEAD_TO_FEET("Head -> Feet"),
        FEET_TO_HEAD("Feet -> Head");

        public final String label;

        ArmorOrder(String label) {
            this.label = label;
        }

        public ArmorOrder next() {
            return this == HEAD_TO_FEET ? FEET_TO_HEAD : HEAD_TO_FEET;
        }
    }

    public static class ElementConfig {
        public boolean enabled = true;
        public float anchorX = 0.0f;
        public float anchorY = 0.0f;
        public int offsetX = 0;
        public int offsetY = 0;
        public float scale = 1.0f;
        public boolean showIcon = false;
        public TextSide textSide = TextSide.RIGHT;
        public DisplayFormat displayFormat = DisplayFormat.FRACTION;
        public boolean showBackground = true;
        public float backgroundOpacity = 0.565f; // ~0x90/255
        public boolean textShadow = true;
        public boolean colorCoded = true;

        public ElementConfig copy() {
            ElementConfig c = new ElementConfig();
            c.enabled = this.enabled;
            c.anchorX = this.anchorX;
            c.anchorY = this.anchorY;
            c.offsetX = this.offsetX;
            c.offsetY = this.offsetY;
            c.scale = this.scale;
            c.showIcon = this.showIcon;
            c.textSide = this.textSide;
            c.displayFormat = this.displayFormat;
            c.showBackground = this.showBackground;
            c.backgroundOpacity = this.backgroundOpacity;
            c.textShadow = this.textShadow;
            c.colorCoded = this.colorCoded;
            return c;
        }

        public void normalize() {
            if (!Float.isFinite(anchorX)) anchorX = 0.0f;
            if (!Float.isFinite(anchorY)) anchorY = 0.0f;
            anchorX = snapAnchor(anchorX);
            anchorY = snapAnchor(anchorY);
            if (!Float.isFinite(scale)) scale = 1.0f;
            scale = Math.clamp(scale, 0.5f, 2.0f);
            if (textSide == null) textSide = TextSide.RIGHT;
            if (displayFormat == null) displayFormat = DisplayFormat.FRACTION;
            if (!Float.isFinite(backgroundOpacity)) backgroundOpacity = 0.565f;
            backgroundOpacity = Math.clamp(backgroundOpacity, 0.0f, 1.0f);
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

        private static float snapAnchor(float v) {
            if (v < 0.25f) return 0.0f;
            if (v > 0.75f) return 1.0f;
            return 0.5f;
        }
    }

    public static ElementConfig defaultMainHand() {
        ElementConfig c = new ElementConfig();
        c.anchorX = 0.5f;
        c.anchorY = 1.0f;
        c.offsetX = 0;
        c.offsetY = -60;
        c.showIcon = false;
        c.textSide = TextSide.RIGHT;
        return c;
    }

    public static ElementConfig defaultOffhand() {
        ElementConfig c = new ElementConfig();
        c.anchorX = 0.5f;
        c.anchorY = 1.0f;
        c.offsetX = -112;
        c.offsetY = -45;
        c.showIcon = false;
        c.textSide = TextSide.RIGHT;
        return c;
    }

    public static ElementConfig defaultArmorGroup() {
        ElementConfig c = new ElementConfig();
        c.anchorX = 1.0f;
        c.anchorY = 0.0f;
        c.offsetX = -2;
        c.offsetY = 2;
        c.showIcon = true;
        c.textSide = TextSide.RIGHT;
        return c;
    }

    public static ElementConfig defaultArmorPiece(int offsetY) {
        ElementConfig c = new ElementConfig();
        c.anchorX = 1.0f;
        c.anchorY = 0.0f;
        c.offsetX = -2;
        c.offsetY = offsetY;
        c.showIcon = true;
        c.textSide = TextSide.RIGHT;
        return c;
    }

    public static DurabilityHudConfig get() {
        if (INSTANCE == null) {
            INSTANCE = load();
        }
        return INSTANCE;
    }

    public static DurabilityHudConfig load() {
        DurabilityHudConfig cfg = new DurabilityHudConfig();
        if (Files.exists(CONFIG_PATH)) {
            try (Reader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
                DurabilityHudConfig loaded = GSON.fromJson(reader, DurabilityHudConfig.class);
                if (loaded != null) {
                    cfg = loaded;
                }
            } catch (Exception e) {
                DurabilityHudModClient.LOGGER.warn("Failed to load durabilityhud.json, using defaults: {}", e.getMessage());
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
            DurabilityHudModClient.LOGGER.warn("Failed to save durabilityhud.json: {}", e.getMessage());
        }
    }

    public void normalize() {
        if (armorLayout == null) armorLayout = ArmorLayout.VERTICAL;
        if (armorOrder == null) armorOrder = ArmorOrder.HEAD_TO_FEET;
        if (mainHand == null) mainHand = defaultMainHand();
        if (offhand == null) offhand = defaultOffhand();
        if (armorGroup == null) armorGroup = defaultArmorGroup();
        if (helmet == null) helmet = defaultArmorPiece(2);
        if (chestplate == null) chestplate = defaultArmorPiece(24);
        if (leggings == null) leggings = defaultArmorPiece(46);
        if (boots == null) boots = defaultArmorPiece(68);
        mainHand.normalize();
        offhand.normalize();
        armorGroup.normalize();
        helmet.normalize();
        chestplate.normalize();
        leggings.normalize();
        boots.normalize();
    }

    public DurabilityHudConfig copy() {
        DurabilityHudConfig c = new DurabilityHudConfig();
        c.separateArmor = this.separateArmor;
        c.armorLayout = this.armorLayout;
        c.armorOrder = this.armorOrder;
        c.snapToGuides = this.snapToGuides;
        c.dockTop = this.dockTop;
        c.mainHand = this.mainHand.copy();
        c.offhand = this.offhand.copy();
        c.armorGroup = this.armorGroup.copy();
        c.helmet = this.helmet.copy();
        c.chestplate = this.chestplate.copy();
        c.leggings = this.leggings.copy();
        c.boots = this.boots.copy();
        return c;
    }

    public void copyFrom(DurabilityHudConfig other) {
        this.separateArmor = other.separateArmor;
        this.armorLayout = other.armorLayout;
        this.armorOrder = other.armorOrder;
        this.snapToGuides = other.snapToGuides;
        this.dockTop = other.dockTop;
        this.mainHand = other.mainHand.copy();
        this.offhand = other.offhand.copy();
        this.armorGroup = other.armorGroup.copy();
        this.helmet = other.helmet.copy();
        this.chestplate = other.chestplate.copy();
        this.leggings = other.leggings.copy();
        this.boots = other.boots.copy();
        normalize();
    }

    public void resetDefaults() {
        this.separateArmor = false;
        this.armorLayout = ArmorLayout.VERTICAL;
        this.armorOrder = ArmorOrder.HEAD_TO_FEET;
        this.snapToGuides = true;
        this.mainHand = defaultMainHand();
        this.offhand = defaultOffhand();
        this.armorGroup = defaultArmorGroup();
        this.helmet = defaultArmorPiece(2);
        this.chestplate = defaultArmorPiece(24);
        this.leggings = defaultArmorPiece(46);
        this.boots = defaultArmorPiece(68);
    }

    public void resetElement(String id) {
        switch (id) {
            case "mainhand" -> this.mainHand = defaultMainHand();
            case "offhand" -> this.offhand = defaultOffhand();
            case "armor" -> this.armorGroup = defaultArmorGroup();
            case "helmet" -> this.helmet = defaultArmorPiece(2);
            case "chestplate" -> this.chestplate = defaultArmorPiece(24);
            case "leggings" -> this.leggings = defaultArmorPiece(46);
            case "boots" -> this.boots = defaultArmorPiece(68);
            default -> {
            }
        }
    }

    public void applyPresetHotbarSides() {
        this.separateArmor = false;
        this.armorLayout = ArmorLayout.VERTICAL;
        this.armorOrder = ArmorOrder.HEAD_TO_FEET;

        this.mainHand = defaultMainHand();
        this.offhand = defaultOffhand();

        this.armorGroup = defaultArmorGroup();
        this.armorGroup.anchorX = 0.5f;
        this.armorGroup.anchorY = 1.0f;
        this.armorGroup.offsetX = 132;
        this.armorGroup.offsetY = -4;
        this.armorGroup.showIcon = true;
        this.armorGroup.textSide = TextSide.RIGHT;
    }

    public void applyPresetCompactEdge(boolean rightSide) {
        float ax = rightSide ? 1.0f : 0.0f;
        int ox = rightSide ? -4 : 4;
        TextSide side = rightSide ? TextSide.LEFT : TextSide.RIGHT;

        this.separateArmor = false;
        this.armorLayout = ArmorLayout.VERTICAL;
        this.armorOrder = ArmorOrder.HEAD_TO_FEET;

        this.armorGroup = defaultArmorGroup();
        this.armorGroup.anchorX = ax;
        this.armorGroup.anchorY = 0.5f;
        this.armorGroup.offsetX = ox;
        this.armorGroup.offsetY = -22;
        this.armorGroup.showIcon = true;
        this.armorGroup.textSide = side;

        this.mainHand = defaultMainHand();
        this.mainHand.anchorX = ax;
        this.mainHand.anchorY = 0.5f;
        this.mainHand.offsetX = ox;
        this.mainHand.offsetY = 30;
        this.mainHand.showIcon = true;
        this.mainHand.textSide = side;

        this.offhand = defaultOffhand();
        this.offhand.anchorX = ax;
        this.offhand.anchorY = 0.5f;
        this.offhand.offsetX = ox;
        this.offhand.offsetY = 52;
        this.offhand.showIcon = true;
        this.offhand.textSide = side;
    }
}
