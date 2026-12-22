package com.oresglow;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class OresglowState {
    public static final Logger LOGGER = LoggerFactory.getLogger("oresglow");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("oresglow.json");

    public enum OreCategory {
        DIAMOND("Diamond Ore", true, 14, 0x3EF2F2, 0xD4FFFF),
        ANCIENT_DEBRIS("Ancient Debris", true, 14, 0xFF6B24, 0xFFBA52),
        EMERALD("Emerald Ore", true, 14, 0x2CE86E, 0xC8FFE0),
        GOLD("Gold / Gilded", true, 12, 0xFFD43B, 0xFFF5B8),
        IRON("Iron Ore", true, 10, 0xE6C2A2, 0xFFF2E2),
        REDSTONE("Redstone Ore", true, 12, 0xFF2828, 0xFF9696),
        LAPIS("Lapis Ore", true, 12, 0x386AFF, 0xA8C8FF),
        COPPER("Copper Ore", true, 10, 0xFF8242, 0x4AD1A8),
        COAL("Coal Ore", true, 8, 0x5A6378, 0x909AB0),
        QUARTZ("Nether Quartz", true, 12, 0xF5ECE0, 0xFFFFFF),
        AMETHYST("Budding Amethyst", false, 14, 0xC466FF, 0xF5C8FF),
        OTHER("Other / Modded Ores", true, 12, 0xB8E8FF, 0xFFFFFF);

        public final String displayName;
        public final boolean defaultEnabled;
        public final int moodRadiantCap;
        public final int particleColorA;
        public final int particleColorB;

        OreCategory(String displayName, boolean defaultEnabled, int moodRadiantCap, int particleColorA, int particleColorB) {
            this.displayName = displayName;
            this.defaultEnabled = defaultEnabled;
            this.moodRadiantCap = moodRadiantCap;
            this.particleColorA = particleColorA;
            this.particleColorB = particleColorB;
        }
    }

    public static volatile boolean enabled = true;
    public static volatile boolean rtxPixelMode = true;     // true = animated pixel-accurate glowing veins on natural dark stone; false = full block
    public static volatile boolean radiantMode = true;      // true = casts smooth client-only cave light onto nearby walls & water
    public static volatile boolean realisticProfile = true; // true = RTX mood light per ore; false = uniform max glowLevel for all ores
    public static volatile boolean sparkles = true;         // true = subtle ore-colored crystal glimmer motes off exposed cave faces
    public static volatile boolean ambientPulse = true;     // true = organic slow breathing/shimmering ambient cave light + subtle ore tint
    public static volatile int glowLevel = 15;              // 4..15
    public static volatile boolean cornerBoost = true;      // lifts dark cave-corner AO shadows in Full Cube mode

    private static final EnumMap<OreCategory, Boolean> categoryEnabled = new EnumMap<>(OreCategory.class);

    static {
        for (OreCategory cat : OreCategory.values()) {
            categoryEnabled.put(cat, cat.defaultEnabled);
        }
    }

    private OresglowState() {}

    public static boolean isCategoryEnabled(OreCategory category) {
        return categoryEnabled.getOrDefault(category, category.defaultEnabled);
    }

    public static void setCategoryEnabled(OreCategory category, boolean value) {
        categoryEnabled.put(category, value);
    }

    public static void setGlowLevel(int level) {
        glowLevel = Math.clamp(level, 4, 15);
    }

    private static final class ConfigData {
        boolean enabled = true;
        Boolean rtxPixelMode = true;
        Boolean radiantMode = true;
        Boolean realisticProfile = true;
        Boolean sparkles = true;
        Boolean ambientPulse = true;
        int glowLevel = 15;
        boolean cornerBoost = true;
        Map<String, Boolean> categories;
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            save();
            return;
        }
        try {
            ConfigData data = GSON.fromJson(Files.readString(CONFIG_PATH), ConfigData.class);
            if (data != null) {
                enabled = data.enabled;
                if (data.rtxPixelMode != null) rtxPixelMode = data.rtxPixelMode;
                if (data.radiantMode != null) radiantMode = data.radiantMode;
                if (data.realisticProfile != null) realisticProfile = data.realisticProfile;
                if (data.sparkles != null) sparkles = data.sparkles;
                if (data.ambientPulse != null) ambientPulse = data.ambientPulse;
                glowLevel = Math.clamp(data.glowLevel, 4, 15);
                cornerBoost = data.cornerBoost;
                if (data.categories != null) {
                    for (OreCategory cat : OreCategory.values()) {
                        Boolean v = data.categories.get(cat.name());
                        if (v != null) {
                            categoryEnabled.put(cat, v);
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to read oresglow.json, using defaults: {}", e.getMessage());
        }
    }

    public static void save() {
        ConfigData data = new ConfigData();
        data.enabled = enabled;
        data.rtxPixelMode = rtxPixelMode;
        data.radiantMode = radiantMode;
        data.realisticProfile = realisticProfile;
        data.sparkles = sparkles;
        data.ambientPulse = ambientPulse;
        data.glowLevel = glowLevel;
        data.cornerBoost = cornerBoost;
        data.categories = new LinkedHashMap<>();
        for (OreCategory cat : OreCategory.values()) {
            data.categories.put(cat.name(), isCategoryEnabled(cat));
        }
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(data));
        } catch (IOException e) {
            LOGGER.warn("Failed to save oresglow.json: {}", e.getMessage());
        }
    }
}
