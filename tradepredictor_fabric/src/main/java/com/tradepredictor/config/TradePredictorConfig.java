package com.tradepredictor.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.tradepredictor.model.TargetBook;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Client/local configuration persisted at {@code config/tradepredictor.json}.
 */
public class TradePredictorConfig {

    public enum HudVisibility {
        AUTO("Auto (Near Villager / Lectern)"),
        ALWAYS("Always Visible"),
        MERCHANT_ONLY("Merchant GUI Only"),
        OFF("Off");

        public final String displayName;

        HudVisibility(String displayName) {
            this.displayName = displayName;
        }

        public HudVisibility next() {
            HudVisibility[] vals = values();
            return vals[(this.ordinal() + 1) % vals.length];
        }
    }

    public enum HudCorner {
        TOP_RIGHT("Top-Right"),
        TOP_LEFT("Top-Left"),
        BOTTOM_RIGHT("Bottom-Right"),
        BOTTOM_LEFT("Bottom-Left");

        public final String displayName;

        HudCorner(String displayName) {
            this.displayName = displayName;
        }

        public HudCorner next() {
            HudCorner[] vals = values();
            return vals[(this.ordinal() + 1) % vals.length];
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("tradepredictor.json");
    private static TradePredictorConfig instance;

    public HudVisibility hudVisibility = HudVisibility.AUTO;
    public HudCorner hudCorner = HudCorner.TOP_RIGHT;
    public boolean showMerchantPanel = true;
    public boolean showNonBookRolls = true;
    public int maxSearchRolls = 2000;
    public int queueDisplayCount = 8;
    public String multiplayerSeed = "";
    public List<TargetBook> targets = new ArrayList<>();

    public static TradePredictorConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public static TradePredictorConfig load() {
        TradePredictorConfig cfg = null;
        if (Files.exists(CONFIG_PATH)) {
            try {
                String json = Files.readString(CONFIG_PATH);
                cfg = GSON.fromJson(json, TradePredictorConfig.class);
            } catch (Exception ignored) {
            }
        }
        if (cfg == null) {
            cfg = new TradePredictorConfig();
            cfg.populateDefaults();
            cfg.save();
        } else {
            cfg.normalize();
        }
        return cfg;
    }

    public void populateDefaults() {
        this.targets = new ArrayList<>();
        this.targets.add(new TargetBook("minecraft:mending", 1, 64, true));
    }

    public void normalize() {
        if (this.hudVisibility == null) {
            this.hudVisibility = HudVisibility.AUTO;
        }
        if (this.hudCorner == null) {
            this.hudCorner = HudCorner.TOP_RIGHT;
        }
        this.maxSearchRolls = Math.clamp(this.maxSearchRolls, 100, 5000);
        this.queueDisplayCount = Math.clamp(this.queueDisplayCount, 3, 14);
        if (this.multiplayerSeed == null) {
            this.multiplayerSeed = "";
        }
        if (this.targets == null) {
            populateDefaults();
            return;
        }

        Map<String, TargetBook> deduped = new LinkedHashMap<>();
        for (TargetBook tb : this.targets) {
            if (tb == null || tb.enchantmentId == null || tb.enchantmentId.trim().isEmpty()) {
                continue;
            }
            String id = tb.enchantmentId.trim();
            if (!id.contains(":")) {
                id = "minecraft:" + id;
            }
            deduped.put(id, new TargetBook(id, tb.minLevel, tb.maxEmeraldCost, tb.enabled));
        }
        this.targets = new ArrayList<>(deduped.values());
    }

    public void save() {
        normalize();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(this));
        } catch (IOException ignored) {
        }
    }

    public List<TargetBook> copyTargets() {
        List<TargetBook> list = new ArrayList<>(this.targets.size());
        for (TargetBook tb : this.targets) {
            list.add(tb.copy());
        }
        return list;
    }
}
