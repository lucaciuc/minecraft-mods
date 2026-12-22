package com.treeminer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class TreeMinerConfig {
    public static final int MIN_LIMIT = 1;
    public static final int MAX_LIMIT = 1024;
    public static final String CHOP_MODE_INSTANT = "INSTANT";
    public static final String CHOP_MODE_TOP_DOWN = "TOP_DOWN";
    public static final String ACTIVATION_SNEAK_ENABLE = "SNEAK_ENABLE";
    public static final String ACTIVATION_SNEAK_DISABLE = "SNEAK_DISABLE";
    public static final String ACTIVATION_ALWAYS = "ALWAYS";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Gson COMPACT_GSON = new Gson();
    private static final File CONFIG_FILE = new File(FabricLoader.getInstance().getConfigDir().toFile(), "treeminer.json");

    public Map<String, Integer> blockLimits = new HashMap<>();
    /** Per-block overrides for {@link #damagePerBlock}: absent = inherit global, true = force ON, false = force OFF. */
    public Map<String, Boolean> blockDamagePerBlock = new HashMap<>();
    public List<String> disabledBlocks = new ArrayList<>();
    public boolean damagePerBlock = true;
    public boolean preventToolBreak = true;
    public int maxTreeSize = 256;
    /** Clear owned natural leaves (at 0 axe durability) when the full tree is felled. */
    public boolean breakLeaves = true;
    /** Automatically replant matching species saplings / fungi / propagules / azalea bushes / mushrooms. */
    public boolean autoReplant = true;
    /** Separate adjacent trees whose branches touch using root-cluster trunk partitioning. */
    public boolean separateTouchingTrees = true;
    /** Also harvest connected Mangrove prop roots beneath Mangrove trunks and replant on the mud/soil below. */
    public boolean clearMangroveRoots = true;
    /** Also harvest Giant Red &amp; Brown Mushrooms (stem + cap + matching mushroom replant) when sneaking with an axe. */
    public boolean harvestHugeMushrooms = true;
    /** Felling style: {@code INSTANT} fells the whole tree at once; {@code TOP_DOWN} pops the highest log per chop. */
    public String chopMode = CHOP_MODE_INSTANT;
    /** Client-side live wireframe silhouette preview when sneaking with an axe. */
    public boolean showPreview = true;
    /** Show softly tinted Depth-Peek lines for branches hidden inside foliage/leaves. */
    public boolean showPreviewThroughBlocks = true;
    /** Activation rule: SNEAK_ENABLE (hold sneak), SNEAK_DISABLE (chop normally while sneaking), or ALWAYS. */
    public String activationMode = ACTIVATION_SNEAK_ENABLE;
    /** When chopping with a Silk Touch axe, strip Silk Touch for leaf drops so saplings & apples still drop. */
    public boolean stripSilkTouchOnLeaves = true;
    /** Stump-preserving mode: only fell trunk logs at or above the cut Y level. */
    public boolean cutAboveOnly = false;
    /** Opt-in claim/protection mod compatibility: fires PlayerBlockBreakEvents.BEFORE for each broken block. */
    public boolean fireBreakEventsPerBlock = false;
    /** Minimum durability points kept on the axe when preventToolBreak is enabled (1..64). */
    public int durabilityReserve = 1;
    /** Optional percentage of max durability reserved when preventToolBreak is enabled (0..50). */
    public int durabilityReservePercent = 0;
    /** Wall-clock TPS budget (milliseconds per server tick) for streamed mega-tree felling (2..25 ms). */
    public int maxTickMillis = 6;

    private static TreeMinerConfig instance;

    public static TreeMinerConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public static int clampLimit(int limit) {
        return Math.max(MIN_LIMIT, Math.min(MAX_LIMIT, limit));
    }

    public static String normalizeChopMode(String raw) {
        if (raw != null && CHOP_MODE_TOP_DOWN.equalsIgnoreCase(raw.trim())) {
            return CHOP_MODE_TOP_DOWN;
        }
        return CHOP_MODE_INSTANT;
    }

    public boolean isTopDownMode() {
        return CHOP_MODE_TOP_DOWN.equals(this.chopMode);
    }

    public static String normalizeActivationMode(String raw) {
        if (raw == null) return ACTIVATION_SNEAK_ENABLE;
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (ACTIVATION_SNEAK_DISABLE.equals(upper)) return ACTIVATION_SNEAK_DISABLE;
        if (ACTIVATION_ALWAYS.equals(upper)) return ACTIVATION_ALWAYS;
        return ACTIVATION_SNEAK_ENABLE;
    }

    public int effectiveDurabilityReserve(int maxDamage) {
        if (!this.preventToolBreak || maxDamage <= 1) return 0;
        int pctReserve = this.durabilityReservePercent > 0
                ? (int) Math.ceil((maxDamage * (double) this.durabilityReservePercent) / 100.0)
                : 0;
        int raw = Math.max(Math.max(1, this.durabilityReserve), pctReserve);
        return Math.min(maxDamage - 1, raw);
    }

    public static String normalizeBlockId(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) return "";
        return trimmed.contains(":") ? trimmed : "minecraft:" + trimmed;
    }

    private static TreeMinerConfig load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                TreeMinerConfig loaded = GSON.fromJson(reader, TreeMinerConfig.class);
                if (loaded != null) {
                    if (loaded.normalize()) {
                        loaded.save();
                    }
                    return loaded;
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        TreeMinerConfig config = new TreeMinerConfig();
        config.normalize();
        config.save();
        return config;
    }

    /**
     * Logs and stems by registry path suffix. Excludes non-tree stems (pumpkin/melon crop stems,
     * big dripleaf stems, and mushroom stems — handled via {@link #harvestHugeMushrooms}) and avoids
     * false positives on modded blocks containing "log" or "stem" inside another word.
     */
    public static boolean isTrunkName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("pumpkin_stem") || n.equals("attached_pumpkin_stem")
                || n.equals("melon_stem") || n.equals("attached_melon_stem")
                || n.equals("big_dripleaf_stem") || n.equals("mushroom_stem")) {
            return false;
        }
        return n.endsWith("_log") || n.endsWith("_stem");
    }

    public boolean normalize() {
        boolean repaired = false;

        int clampedMax = clampLimit(this.maxTreeSize);
        if (clampedMax != this.maxTreeSize) {
            this.maxTreeSize = clampedMax;
            repaired = true;
        }

        String normMode = normalizeChopMode(this.chopMode);
        if (!normMode.equals(this.chopMode)) {
            this.chopMode = normMode;
            repaired = true;
        }

        String normAct = normalizeActivationMode(this.activationMode);
        if (!normAct.equals(this.activationMode)) {
            this.activationMode = normAct;
            repaired = true;
        }

        int clampedReserve = Math.max(1, Math.min(64, this.durabilityReserve));
        if (clampedReserve != this.durabilityReserve) {
            this.durabilityReserve = clampedReserve;
            repaired = true;
        }

        int clampedPct = Math.max(0, Math.min(50, this.durabilityReservePercent));
        if (clampedPct != this.durabilityReservePercent) {
            this.durabilityReservePercent = clampedPct;
            repaired = true;
        }

        int clampedMs = Math.max(2, Math.min(25, this.maxTickMillis));
        if (clampedMs != this.maxTickMillis) {
            this.maxTickMillis = clampedMs;
            repaired = true;
        }

        if (this.blockLimits == null) {
            this.blockLimits = new HashMap<>();
            repaired = true;
        } else {
            Map<String, Integer> cleanLimits = new HashMap<>();
            for (Map.Entry<String, Integer> entry : this.blockLimits.entrySet()) {
                String normalized = normalizeBlockId(entry.getKey());
                if (normalized.isEmpty()) {
                    repaired = true;
                    continue;
                }
                int val = entry.getValue() != null ? clampLimit(entry.getValue()) : this.maxTreeSize;
                if (!normalized.equals(entry.getKey()) || entry.getValue() == null || val != entry.getValue()) {
                    repaired = true;
                }
                cleanLimits.put(normalized, val);
            }
            this.blockLimits = cleanLimits;
        }

        if (this.blockDamagePerBlock == null) {
            this.blockDamagePerBlock = new HashMap<>();
            repaired = true;
        } else {
            Map<String, Boolean> cleanOverrides = new HashMap<>();
            for (Map.Entry<String, Boolean> entry : this.blockDamagePerBlock.entrySet()) {
                String normalized = normalizeBlockId(entry.getKey());
                if (!normalized.isEmpty() && entry.getValue() != null) {
                    if (!normalized.equals(entry.getKey())) repaired = true;
                    cleanOverrides.put(normalized, entry.getValue());
                } else {
                    repaired = true;
                }
            }
            this.blockDamagePerBlock = cleanOverrides;
        }

        if (this.disabledBlocks == null) {
            this.disabledBlocks = new ArrayList<>();
            repaired = true;
        } else {
            LinkedHashSet<String> cleanDisabled = new LinkedHashSet<>();
            for (String id : this.disabledBlocks) {
                String normalized = normalizeBlockId(id);
                if (!normalized.isEmpty()) {
                    cleanDisabled.add(normalized);
                }
            }
            if (cleanDisabled.size() != this.disabledBlocks.size()) repaired = true;
            this.disabledBlocks = new ArrayList<>(cleanDisabled);
        }

        return repaired;
    }

    public Boolean getBlockDamagePerBlockOverride(String blockId) {
        if (this.blockDamagePerBlock == null) return null;
        return this.blockDamagePerBlock.get(normalizeBlockId(blockId));
    }

    public void setBlockDamagePerBlockOverride(String blockId, Boolean override) {
        String normalized = normalizeBlockId(blockId);
        if (normalized.isEmpty()) return;
        if (this.blockDamagePerBlock == null) this.blockDamagePerBlock = new HashMap<>();
        if (override == null) {
            this.blockDamagePerBlock.remove(normalized);
        } else {
            this.blockDamagePerBlock.put(normalized, override);
        }
    }

    public boolean isDamagePerBlockFor(String blockId) {
        Boolean override = getBlockDamagePerBlockOverride(blockId);
        return override != null ? override : this.damagePerBlock;
    }

    public void populateDefaults() {
        boolean changed = false;
        for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
            String path = id.getPath().toLowerCase(Locale.ROOT);
            if (isTrunkName(path)) {
                String blockId = id.toString();
                if (!this.blockLimits.containsKey(blockId) && !this.disabledBlocks.contains(blockId)) {
                    this.blockLimits.put(blockId, this.maxTreeSize);
                    changed = true;
                }
            }
        }
        if (changed) {
            this.save();
        }
    }

    public void save() {
        this.normalize();
        try {
            CONFIG_FILE.getParentFile().mkdirs();
            try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
                GSON.toJson(this, writer);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        TreeMiningLogic.invalidateConfigCache();
    }

    public String toJson() {
        this.normalize();
        return GSON.toJson(this);
    }

    public String toNetworkJson() {
        this.normalize();
        return COMPACT_GSON.toJson(this);
    }

    private void copyFieldsFrom(TreeMinerConfig newConfig) {
        this.blockLimits = newConfig.blockLimits;
        this.blockDamagePerBlock = newConfig.blockDamagePerBlock;
        this.disabledBlocks = newConfig.disabledBlocks;
        this.damagePerBlock = newConfig.damagePerBlock;
        this.preventToolBreak = newConfig.preventToolBreak;
        this.maxTreeSize = newConfig.maxTreeSize;
        this.breakLeaves = newConfig.breakLeaves;
        this.autoReplant = newConfig.autoReplant;
        this.separateTouchingTrees = newConfig.separateTouchingTrees;
        this.clearMangroveRoots = newConfig.clearMangroveRoots;
        this.harvestHugeMushrooms = newConfig.harvestHugeMushrooms;
        this.chopMode = newConfig.chopMode;
        this.showPreview = newConfig.showPreview;
        this.showPreviewThroughBlocks = newConfig.showPreviewThroughBlocks;
        this.activationMode = newConfig.activationMode;
        this.stripSilkTouchOnLeaves = newConfig.stripSilkTouchOnLeaves;
        this.cutAboveOnly = newConfig.cutAboveOnly;
        this.fireBreakEventsPerBlock = newConfig.fireBreakEventsPerBlock;
        this.durabilityReserve = newConfig.durabilityReserve;
        this.durabilityReservePercent = newConfig.durabilityReservePercent;
        this.maxTickMillis = newConfig.maxTickMillis;
        this.normalize();
    }

    public void loadFromJson(String json) {
        try {
            TreeMinerConfig newConfig = COMPACT_GSON.fromJson(json, TreeMinerConfig.class);
            if (newConfig == null) return;
            copyFieldsFrom(newConfig);
            this.save();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void applyFromServerJson(String json) {
        try {
            TreeMinerConfig newConfig = COMPACT_GSON.fromJson(json, TreeMinerConfig.class);
            if (newConfig == null) return;
            copyFieldsFrom(newConfig);
            TreeMiningLogic.invalidateConfigCache();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
