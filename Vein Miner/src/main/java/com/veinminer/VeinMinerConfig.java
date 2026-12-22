package com.veinminer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;

public class VeinMinerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Gson COMPACT_GSON = new Gson();
    private static final File CONFIG_FILE = new File(FabricLoader.getInstance().getConfigDir().toFile(), "veinminer.json");
    private static int cachedDefaultOresRegistrySize = -1;
    private static List<String> cachedDefaultOreIds = List.of();

    public static final int MIN_VEIN_LIMIT = 1;
    public static final int MAX_VEIN_LIMIT = 1024;
    public static final int MIN_AUTOMINE_CHUNKS = 1;
    public static final int MAX_AUTOMINE_CHUNKS = 64;
    public static final int MIN_AUTOMINE_RADIUS = MIN_AUTOMINE_CHUNKS * 16;
    public static final int MAX_AUTOMINE_RADIUS = MAX_AUTOMINE_CHUNKS * 16;
    public static final int MIN_AUTOMINE_VEIN_SIZE = 1;
    public static final int MAX_AUTOMINE_VEIN_SIZE = 64;
    public static final int MIN_AUTOMINE_Y = -2048;
    public static final int MAX_AUTOMINE_Y = 2048;
    public static final int MIN_ORE_AWARENESS_RADIUS = 1;
    public static final int MAX_ORE_AWARENESS_RADIUS = 16;

    public enum AutoMineYMode {
        ALL,
        SINGLE,
        INTERVAL,
        MULTIPLE
    }

    public enum ActivationMode {
        SNEAK_ENABLE,
        SNEAK_DISABLE,
        ALWAYS
    }

    public static final int MIN_DURABILITY_RESERVE = 1;
    public static final int MAX_DURABILITY_RESERVE = 64;
    public static final int MIN_DURABILITY_PERCENT = 0;
    public static final int MAX_DURABILITY_PERCENT = 50;
    public static final int MIN_MAX_TICK_MILLIS = 2;
    public static final int MAX_MAX_TICK_MILLIS = 25;

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Curated display order for vanilla ores, pairing each Overworld ore with its Deepslate variant. */
    public static final List<String> VANILLA_DEFAULT_ORES = List.of(
            "minecraft:coal_ore",
            "minecraft:deepslate_coal_ore",
            "minecraft:copper_ore",
            "minecraft:deepslate_copper_ore",
            "minecraft:iron_ore",
            "minecraft:deepslate_iron_ore",
            "minecraft:gold_ore",
            "minecraft:deepslate_gold_ore",
            "minecraft:redstone_ore",
            "minecraft:deepslate_redstone_ore",
            "minecraft:lapis_ore",
            "minecraft:deepslate_lapis_ore",
            "minecraft:diamond_ore",
            "minecraft:deepslate_diamond_ore",
            "minecraft:emerald_ore",
            "minecraft:deepslate_emerald_ore",
            "minecraft:nether_gold_ore",
            "minecraft:nether_quartz_ore",
            "minecraft:ancient_debris"
    );

    public static final List<List<String>> DEFAULT_BLOCK_GROUPS = List.of(
            List.of("minecraft:coal_ore", "minecraft:deepslate_coal_ore"),
            List.of("minecraft:copper_ore", "minecraft:deepslate_copper_ore", "minecraft:raw_copper_block"),
            List.of("minecraft:iron_ore", "minecraft:deepslate_iron_ore", "minecraft:raw_iron_block"),
            List.of("minecraft:gold_ore", "minecraft:deepslate_gold_ore", "minecraft:raw_gold_block"),
            List.of("minecraft:redstone_ore", "minecraft:deepslate_redstone_ore"),
            List.of("minecraft:lapis_ore", "minecraft:deepslate_lapis_ore"),
            List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore"),
            List.of("minecraft:emerald_ore", "minecraft:deepslate_emerald_ore"),
            List.of("minecraft:stone", "minecraft:infested_stone"),
            List.of("minecraft:cobblestone", "minecraft:infested_cobblestone"),
            List.of("minecraft:stone_bricks", "minecraft:infested_stone_bricks"),
            List.of("minecraft:deepslate", "minecraft:infested_deepslate")
    );

    /** User-created 3D mining pattern editable visually in the Pattern Designer screen. */
    public static class CustomPattern {
        public String id = "";
        public String name = "Custom Pattern";
        /** How many times to repeat the pattern's depth slice forward (1 = exact 3D shape, 2..16 = tunnel extrusion). */
        public int repeatDepth = 1;
        /** Local [right (-3..3), up (-3..3), forward (0..7)] block offsets relative to the mined block (0,0,0). */
        public List<int[]> offsets = new ArrayList<>();
        /** Transient deduplicated flat [r, u, f, ...] cache (excluding origin 0,0,0) for zero-allocation shaped mining & preview. */
        public transient int[] flatExpandedOffsets = null;

        public CustomPattern() {}

        public CustomPattern(String id, String name, int repeatDepth, List<int[]> offsets) {
            this.id = id;
            this.name = name;
            this.repeatDepth = repeatDepth;
            this.offsets = offsets;
        }

        public void invalidateFlatCache() {
            this.flatExpandedOffsets = null;
        }

        /**
         * Encodes this custom 7x7x8 pattern into a compact Base64URL share string ({@code VM3D:...}).
         * Layout: [version=1][repeatDepth][nameLen][nameUtf8...][49-byte 392-bit voxel occupancy bitmap].
         */
        public String encodeShareCode() {
            String safeName = (this.name == null || this.name.isBlank()) ? "Pattern" : this.name.trim();
            byte[] nameBytes = safeName.getBytes(StandardCharsets.UTF_8);
            if (nameBytes.length > 32) {
                nameBytes = java.util.Arrays.copyOf(nameBytes, 32);
            }
            byte[] payload = new byte[3 + nameBytes.length + 49];
            payload[0] = 1;
            payload[1] = (byte) clamp(this.repeatDepth, 1, MiningShape.MAX_TUNNEL_DEPTH);
            payload[2] = (byte) nameBytes.length;
            System.arraycopy(nameBytes, 0, payload, 3, nameBytes.length);
            int bitBase = 3 + nameBytes.length;
            // Origin (0,0,0) -> (r=3, u=3, f=0) is always active
            setShareBit(payload, bitBase, 0, 0, 0);
            if (this.offsets != null) {
                for (int i = 0; i < this.offsets.size(); i++) {
                    int[] off = this.offsets.get(i);
                    if (off == null || off.length != 3) continue;
                    int r = off[0], u = off[1], f = off[2];
                    if (r >= -3 && r <= 3 && u >= -3 && u <= 3 && f >= 0 && f < 8) {
                        setShareBit(payload, bitBase, r, u, f);
                    }
                }
            }
            return "VM3D:" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
        }

        private static void setShareBit(byte[] buf, int base, int r, int u, int f) {
            int idx = (f * 49) + ((u + 3) * 7) + (r + 3);
            buf[base + (idx >>> 3)] |= (byte) (1 << (idx & 7));
        }

        /** Decodes a {@code VM3D:...} share string into a fresh {@link CustomPattern}, or {@code null} if invalid. */
        public static CustomPattern decodeShareCode(String rawCode, String assignedId) {
            if (rawCode == null) return null;
            String trimmed = rawCode.trim();
            if (!trimmed.startsWith("VM3D:")) return null;
            try {
                byte[] payload = Base64.getUrlDecoder().decode(trimmed.substring(5).trim());
                if (payload.length < 3 + 49) return null;
                if (payload[0] != 1) return null;
                int rep = clamp(payload[1] & 0xFF, 1, MiningShape.MAX_TUNNEL_DEPTH);
                int nameLen = payload[2] & 0xFF;
                if (nameLen > 32 || payload.length < 3 + nameLen + 49) return null;
                String parsedName = nameLen > 0
                        ? new String(payload, 3, nameLen, StandardCharsets.UTF_8).trim()
                        : "Imported Pattern";
                if (parsedName.isEmpty()) parsedName = "Imported Pattern";
                int bitBase = 3 + nameLen;
                List<int[]> parsedOffsets = new ArrayList<>();
                boolean hasOrigin = false;
                for (int f = 0; f < 8; f++) {
                    for (int u = -3; u <= 3; u++) {
                        for (int r = -3; r <= 3; r++) {
                            int idx = (f * 49) + ((u + 3) * 7) + (r + 3);
                            if ((payload[bitBase + (idx >>> 3)] & (1 << (idx & 7))) != 0) {
                                parsedOffsets.add(new int[]{r, u, f});
                                if (r == 0 && u == 0 && f == 0) hasOrigin = true;
                            }
                        }
                    }
                }
                if (!hasOrigin) {
                    parsedOffsets.add(0, new int[]{0, 0, 0});
                }
                return new CustomPattern(assignedId, parsedName, rep, parsedOffsets);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    public Map<String, Integer> blockLimits = new HashMap<>();
    /** Per-block overrides for {@link #damagePerBlock}: absent = inherit global, true = force ON, false = force OFF. */
    public Map<String, Boolean> blockDamagePerBlock = new HashMap<>();
    public List<String> disabledBlocks = new ArrayList<>();
    public boolean damagePerBlock = true;
    public boolean preventToolBreak = true;
    public int maxVeinSize = 64;
    
    public int autoMineRadius = 64;
    public int autoMineVeinSize = 4;
    public boolean autoMineExactSize = false;
    /** Global max blocks Automine may break per trigger: 0 = default (all / normal vein limit), 1..1024 = cap. */
    public int autoMineMaxBlocks = 0;
    /** Optional per-target Automine max block overrides: absent = inherit global {@link #autoMineMaxBlocks}. */
    public Map<String, Integer> autoMineTargetLimits = new HashMap<>();
    public AutoMineYMode autoMineYMode = AutoMineYMode.ALL;
    public int autoMineY = -59;
    public int autoMineYMin = -59;
    public int autoMineYMax = -50;
    public List<Integer> autoMineYList = new ArrayList<>();
    /** Legacy single-target field kept for backwards compatibility with older configs. */
    public String autoMineTarget = "minecraft:diamond_ore";
    /** Active target block IDs for Automine (multi-select). Null until normalized so legacy configs migrate cleanly. */
    public List<String> autoMineTargets = null;
    /** Custom (non-default-ore) blocks added by the user to the Automine picker list. */
    public List<String> autoMineCustomBlocks = null;
    public boolean autoMineOneByOne = false;
    /** When true, only operators (or the singleplayer host) can start Automine, since it teleports the player. */
    public boolean autoMineOpOnly = false;

    public boolean oreAwareness = false;
    public int oreAwarenessRadius = 5;

    /** Block-group linking: connects touching variants (e.g. Stone + Deepslate ores) into one vein at zero BFS cost. */
    public boolean enableBlockGroups = true;
    public List<List<String>> blockGroups = null;

    /** Active mining shape ID ("shapeless", "3x3_face", "1x2_tunnel", "2x2_tunnel", "3x3_tunnel", "stairs_up", "stairs_down", "3x3x3_cube", or a custom pattern ID). */
    public String activeMiningShape = MiningShape.SHAPELESS;
    /** Tunnel / stair extrusion depth (1..16). */
    public int shapedTunnelDepth = 6;
    /** Client-side live wireframe preview of blocks that will be vein/shape mined when sneaking. */
    public boolean showPreviewOutline = true;
    /** Subtle depth-peek wireframe showing occluded portions of veins/tunnels behind solid blocks. */
    public boolean showPreviewThroughBlocks = true;
    /** User-created custom visual mining patterns. */
    public List<CustomPattern> customPatterns = null;

    // --- 2.0.0 Quality-of-Life, Compatibility, Performance & Gameplay Extensions (by lucaciuc) ---
    /** Activation mode when no custom activation keybind is bound: SNEAK_ENABLE (default), SNEAK_DISABLE, ALWAYS. */
    public ActivationMode activationMode = ActivationMode.SNEAK_ENABLE;
    /** Minimum durability points preserved by Safety Net (1..64, default 1). */
    public int durabilityReserve = 1;
    /** Optional percentage of max durability preserved by Safety Net (0..50%, 0 = disabled). */
    public int durabilityReservePercent = 0;
    /** Wall-clock nanosecond TPS guard per server tick when streaming large batches (2..25 ms, default 6). */
    public int maxTickMillis = 6;
    /** When true, fires Fabric PlayerBlockBreakEvents.BEFORE for every secondary block for land-claim/protection mod compatibility. */
    public boolean fireBreakEventsPerBlock = false;
    /** Optional full 3D 1-block gap bridging in shapeless vein BFS (connects scattered ore clusters separated by 1 rock block). */
    public boolean bridgeOneBlockGap = false;
    /** O(1) crop-maturity awareness: fully grown crops never link with immature crops during vein/plane mining. */
    public boolean distinguishGrownCrops = true;
    /** Optional automatic 16-color dyed block family grouping (wool, concrete, terracotta, stained glass, etc.) at zero BFS cost. */
    public boolean groupDyedBlocks = false;
    /** Optional geometric shape filter: when true, shaped tunnels/3x3/custom patterns only break blocks matching/grouped with the origin block. */
    public boolean shapeMatchSameBlock = false;
    /** Optional compact-cube ordering when a shapeless vein reaches its block limit (prevents distant trailing snaking). */
    public boolean cubeFallbackOnCap = false;
    /** Enables mass right-click tool actions while activating (Hoe till, Axe strip/scrape/unwax, Shovel path flatten). */
    public boolean enableMassRightClick = true;
    /** Enables Activation + Scroll Wheel for the animated Shape Roulette Carousel (+Ctrl for live tunnel depth). */
    public boolean enableScrollShapeSelect = true;
    /** Shows a crisp 8x8 crosshair eligibility indicator when aiming at a valid vein/shaped block. */
    public boolean showCrosshairIcon = true;
    /** Vanilla-faithful Ice -> Water melting when vein/shape mining Ice without Silk Touch in non-evaporating dimensions. */
    public boolean enableIceMelting = true;
    /** Minimum tool destroy speed required for secondary blocks in shaped mining (default 1.0F). */
    public float requiredDestroySpeed = 1.0F;

    /** Transient O(1) mirror of {@link #disabledBlocks} (excluded from Gson JSON serialization). */
    private transient Set<String> disabledBlockSet = null;

    private static VeinMinerConfig instance;

    public static VeinMinerConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static VeinMinerConfig load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                VeinMinerConfig loaded = GSON.fromJson(reader, VeinMinerConfig.class);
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
        VeinMinerConfig config = new VeinMinerConfig();
        config.autoMineTargets = new ArrayList<>(List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore"));
        config.autoMineCustomBlocks = new ArrayList<>();
        config.normalize();
        config.save();
        return config;
    }

    public static String normalizeBlockId(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) return "";
        return trimmed.contains(":") ? trimmed : "minecraft:" + trimmed;
    }

    /** O(1) check for whether {@code blockId} is disabled (uses transient HashSet mirror for larger lists). */
    public boolean isDisabledBlock(String blockId) {
        if (this.disabledBlocks == null || this.disabledBlocks.isEmpty()) return false;
        int sz = this.disabledBlocks.size();
        if (sz <= 4) {
            return this.disabledBlocks.contains(blockId);
        }
        if (this.disabledBlockSet == null || this.disabledBlockSet.size() != sz) {
            this.disabledBlockSet = new HashSet<>(this.disabledBlocks);
        }
        return this.disabledBlockSet.contains(blockId);
    }

    private void syncDisabledBlockSet() {
        if (this.disabledBlocks == null || this.disabledBlocks.size() <= 4) {
            this.disabledBlockSet = null;
        } else {
            this.disabledBlockSet = new HashSet<>(this.disabledBlocks);
        }
    }

    /**
     * Ores by registry path: the "_ore" suffix (safer than "contains ore" with modded blocks), plus
     * ancient debris. Uses an allocation-free fast path for already-lowercase MC registry paths.
     */
    public static boolean isOreName(String path) {
        if (path == null || path.isEmpty()) return false;
        boolean hasUpper = false;
        int len = path.length();
        for (int i = 0; i < len; i++) {
            char c = path.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                hasUpper = true;
                break;
            }
        }
        String p = hasUpper ? path.toLowerCase(Locale.ROOT) : path;
        if (p.endsWith("_ore_brick") || p.endsWith("_ore_bricks")
                || p.endsWith("_ore_slab") || p.endsWith("_ore_stairs") || p.endsWith("_ore_wall")) {
            return false;
        }
        return p.endsWith("_ore") || p.equals("ancient_debris");
    }

    /** Effective durability points reserved by Safety Net (respects both flat reserve and optional percentage reserve). */
    public int effectiveDurabilityReserve(int maxDamage) {
        int flat = clamp(this.durabilityReserve, MIN_DURABILITY_RESERVE, MAX_DURABILITY_RESERVE);
        int pct = clamp(this.durabilityReservePercent, MIN_DURABILITY_PERCENT, MAX_DURABILITY_PERCENT);
        int fromPct = pct > 0 && maxDamage > 0 ? (int) Math.ceil(maxDamage * (pct / 100.0)) : 0;
        int reserve = Math.max(flat, fromPct);
        if (maxDamage <= 1) return 1;
        return Math.min(reserve, maxDamage - 1);
    }

    public static boolean isDefaultOre(String blockId) {
        String normalized = normalizeBlockId(blockId);
        if (normalized.isEmpty()) return false;
        Identifier loc = Identifier.tryParse(normalized);
        return loc != null && isOreName(loc.getPath());
    }

    /**
     * All default ores available in the registry: vanilla ores (including deepslate) in paired order,
     * followed alphabetically by any modded ores matching {@link #isOreName(String)}.
     */
    public static List<String> getDefaultOreIds() {
        int currentSize = BuiltInRegistries.BLOCK.size();
        if (currentSize == cachedDefaultOresRegistrySize && !cachedDefaultOreIds.isEmpty()) {
            return cachedDefaultOreIds;
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String id : VANILLA_DEFAULT_ORES) {
            Identifier loc = Identifier.tryParse(id);
            if (loc != null && BuiltInRegistries.BLOCK.containsKey(loc)) {
                result.add(id);
            }
        }
        List<String> extraOres = new ArrayList<>();
        for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
            if (isOreName(id.getPath())) {
                String fullId = id.toString();
                if (!result.contains(fullId)) {
                    extraOres.add(fullId);
                }
            }
        }
        extraOres.sort(String::compareTo);
        result.addAll(extraOres);
        cachedDefaultOreIds = List.copyOf(result);
        cachedDefaultOresRegistrySize = currentSize;
        return cachedDefaultOreIds;
    }

    public CustomPattern findCustomPattern(String id) {
        if (id == null || id.isEmpty() || this.customPatterns == null) return null;
        for (int i = 0; i < this.customPatterns.size(); i++) {
            CustomPattern p = this.customPatterns.get(i);
            if (p != null && id.equals(p.id)) {
                return p;
            }
        }
        return null;
    }

    public CustomPattern createCustomPattern(String name) {
        if (this.customPatterns == null) this.customPatterns = new ArrayList<>();
        int num = 1;
        while (findCustomPattern("custom_" + num) != null) num++;
        List<int[]> initOffsets = new ArrayList<>();
        initOffsets.add(new int[]{0, 0, 0});
        CustomPattern pattern = new CustomPattern("custom_" + num, (name == null || name.isBlank()) ? ("Pattern #" + num) : name.trim(), 1, initOffsets);
        this.customPatterns.add(pattern);
        return pattern;
    }

    public boolean deleteCustomPattern(String id) {
        if (this.customPatterns == null || id == null) return false;
        boolean removed = this.customPatterns.removeIf(p -> p != null && id.equals(p.id));
        if (removed && id.equals(this.activeMiningShape)) {
            this.activeMiningShape = MiningShape.SHAPELESS;
        }
        return removed;
    }

    private static List<List<String>> createDefaultBlockGroupsCopy() {
        List<List<String>> groups = new ArrayList<>(DEFAULT_BLOCK_GROUPS.size());
        for (List<String> g : DEFAULT_BLOCK_GROUPS) {
            groups.add(new ArrayList<>(g));
        }
        return groups;
    }

    private static boolean isNormalizedId(String s) {
        if (s == null || s.isEmpty()) return false;
        int len = s.length();
        if (s.charAt(0) <= ' ' || s.charAt(len - 1) <= ' ') return false;
        boolean hasColon = false;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') return false;
            if (c == ':') hasColon = true;
        }
        return hasColon;
    }

    /**
     * Ensures collections are non-null, migrates legacy {@link #autoMineTarget} configs into
     * {@link #autoMineTargets} / {@link #autoMineCustomBlocks}, and deduplicates block IDs.
     * Uses allocation-free validation fast-paths when collections are already normalized.
     *
     * @return true if legacy migration or repair mutated fields
     */
    public boolean normalize() {
        boolean migrated = false;

        int clampedMaxVein = clamp(this.maxVeinSize, MIN_VEIN_LIMIT, MAX_VEIN_LIMIT);
        if (clampedMaxVein != this.maxVeinSize) {
            this.maxVeinSize = clampedMaxVein;
            migrated = true;
        }
        int normalizedChunks = clamp((int) Math.round(this.autoMineRadius / 16.0), MIN_AUTOMINE_CHUNKS, MAX_AUTOMINE_CHUNKS);
        int snappedAutoRadius = normalizedChunks * 16;
        if (snappedAutoRadius != this.autoMineRadius) {
            this.autoMineRadius = snappedAutoRadius;
            migrated = true;
        }
        int clampedAutoVein = clamp(this.autoMineVeinSize, MIN_AUTOMINE_VEIN_SIZE, MAX_AUTOMINE_VEIN_SIZE);
        if (clampedAutoVein != this.autoMineVeinSize) {
            this.autoMineVeinSize = clampedAutoVein;
            migrated = true;
        }
        int clampedAutoMaxBlocks = clamp(this.autoMineMaxBlocks, 0, MAX_VEIN_LIMIT);
        if (clampedAutoMaxBlocks != this.autoMineMaxBlocks) {
            this.autoMineMaxBlocks = clampedAutoMaxBlocks;
            migrated = true;
        }
        if (this.autoMineTargetLimits == null) {
            this.autoMineTargetLimits = new HashMap<>();
            migrated = true;
        } else if (!this.autoMineTargetLimits.isEmpty()) {
            boolean needsClean = false;
            for (Map.Entry<String, Integer> entry : this.autoMineTargetLimits.entrySet()) {
                Integer raw = entry.getValue();
                if (!isNormalizedId(entry.getKey()) || raw == null || raw < MIN_VEIN_LIMIT || raw > MAX_VEIN_LIMIT) {
                    needsClean = true;
                    break;
                }
            }
            if (needsClean) {
                Map<String, Integer> cleanAutoLimits = new HashMap<>(this.autoMineTargetLimits.size());
                for (Map.Entry<String, Integer> entry : this.autoMineTargetLimits.entrySet()) {
                    String normalized = normalizeBlockId(entry.getKey());
                    Integer raw = entry.getValue();
                    if (normalized.isEmpty() || raw == null || raw <= 0) {
                        migrated = true;
                        continue;
                    }
                    int clamped = clamp(raw, MIN_VEIN_LIMIT, MAX_VEIN_LIMIT);
                    if (!normalized.equals(entry.getKey()) || clamped != raw) {
                        migrated = true;
                    }
                    cleanAutoLimits.put(normalized, clamped);
                }
                this.autoMineTargetLimits = cleanAutoLimits;
            }
        }
        if (this.autoMineYMode == null) {
            this.autoMineYMode = AutoMineYMode.ALL;
            migrated = true;
        }
        int clampedY = clamp(this.autoMineY, MIN_AUTOMINE_Y, MAX_AUTOMINE_Y);
        if (clampedY != this.autoMineY) {
            this.autoMineY = clampedY;
            migrated = true;
        }
        int clampedYMin = clamp(this.autoMineYMin, MIN_AUTOMINE_Y, MAX_AUTOMINE_Y);
        int clampedYMax = clamp(this.autoMineYMax, MIN_AUTOMINE_Y, MAX_AUTOMINE_Y);
        if (clampedYMin > clampedYMax) {
            int tmp = clampedYMin;
            clampedYMin = clampedYMax;
            clampedYMax = tmp;
        }
        if (clampedYMin != this.autoMineYMin || clampedYMax != this.autoMineYMax) {
            this.autoMineYMin = clampedYMin;
            this.autoMineYMax = clampedYMax;
            migrated = true;
        }
        if (this.autoMineYList == null) {
            this.autoMineYList = new ArrayList<>();
            migrated = true;
        } else if (!this.autoMineYList.isEmpty()) {
            boolean needsClean = false;
            int prev = Integer.MIN_VALUE;
            for (int i = 0; i < this.autoMineYList.size(); i++) {
                Integer yVal = this.autoMineYList.get(i);
                if (yVal == null || yVal < MIN_AUTOMINE_Y || yVal > MAX_AUTOMINE_Y || (i > 0 && yVal <= prev)) {
                    needsClean = true;
                    break;
                }
                prev = yVal;
            }
            if (needsClean) {
                java.util.TreeSet<Integer> cleanYs = new java.util.TreeSet<>();
                for (Integer yVal : this.autoMineYList) {
                    if (yVal != null) {
                        int clampedVal = clamp(yVal, MIN_AUTOMINE_Y, MAX_AUTOMINE_Y);
                        if (clampedVal != yVal) {
                            migrated = true;
                        }
                        cleanYs.add(clampedVal);
                    } else {
                        migrated = true;
                    }
                }
                List<Integer> sortedYs = new ArrayList<>(cleanYs);
                if (!sortedYs.equals(this.autoMineYList)) {
                    migrated = true;
                }
                this.autoMineYList = sortedYs;
            }
        }
        int clampedAwarenessRadius = clamp(this.oreAwarenessRadius, MIN_ORE_AWARENESS_RADIUS, MAX_ORE_AWARENESS_RADIUS);
        if (clampedAwarenessRadius != this.oreAwarenessRadius) {
            this.oreAwarenessRadius = clampedAwarenessRadius;
            migrated = true;
        }

        if (this.blockLimits == null) {
            this.blockLimits = new HashMap<>();
            migrated = true;
        } else if (!this.blockLimits.isEmpty()) {
            boolean needsClean = false;
            for (Map.Entry<String, Integer> entry : this.blockLimits.entrySet()) {
                Integer raw = entry.getValue();
                if (!isNormalizedId(entry.getKey()) || raw == null || raw < MIN_VEIN_LIMIT || raw > MAX_VEIN_LIMIT) {
                    needsClean = true;
                    break;
                }
            }
            if (needsClean) {
                Map<String, Integer> cleanLimits = new HashMap<>(this.blockLimits.size());
                for (Map.Entry<String, Integer> entry : this.blockLimits.entrySet()) {
                    String normalized = normalizeBlockId(entry.getKey());
                    if (normalized.isEmpty()) {
                        migrated = true;
                        continue;
                    }
                    int raw = entry.getValue() != null ? entry.getValue() : this.maxVeinSize;
                    int clamped = clamp(raw, MIN_VEIN_LIMIT, MAX_VEIN_LIMIT);
                    if (!normalized.equals(entry.getKey()) || entry.getValue() == null || clamped != raw) {
                        migrated = true;
                    }
                    cleanLimits.put(normalized, clamped);
                }
                this.blockLimits = cleanLimits;
            }
        }

        if (this.blockDamagePerBlock == null) {
            this.blockDamagePerBlock = new HashMap<>();
            migrated = true;
        } else if (!this.blockDamagePerBlock.isEmpty()) {
            boolean needsClean = false;
            for (Map.Entry<String, Boolean> entry : this.blockDamagePerBlock.entrySet()) {
                if (!isNormalizedId(entry.getKey()) || entry.getValue() == null) {
                    needsClean = true;
                    break;
                }
            }
            if (needsClean) {
                Map<String, Boolean> cleanOverrides = new HashMap<>(this.blockDamagePerBlock.size());
                for (Map.Entry<String, Boolean> entry : this.blockDamagePerBlock.entrySet()) {
                    String normalized = normalizeBlockId(entry.getKey());
                    if (!normalized.isEmpty() && entry.getValue() != null) {
                        if (!normalized.equals(entry.getKey())) {
                            migrated = true;
                        }
                        cleanOverrides.put(normalized, entry.getValue());
                    } else {
                        migrated = true;
                    }
                }
                this.blockDamagePerBlock = cleanOverrides;
            }
        }

        if (this.disabledBlocks == null) {
            this.disabledBlocks = new ArrayList<>();
            migrated = true;
        } else if (!this.disabledBlocks.isEmpty()) {
            boolean needsClean = false;
            for (int i = 0; i < this.disabledBlocks.size(); i++) {
                String id = this.disabledBlocks.get(i);
                if (!isNormalizedId(id)) {
                    needsClean = true;
                    break;
                }
            }
            if (!needsClean && this.disabledBlocks.size() > 1) {
                if (this.disabledBlocks.size() <= 16) {
                    outer:
                    for (int i = 0; i < this.disabledBlocks.size(); i++) {
                        String a = this.disabledBlocks.get(i);
                        for (int j = i + 1; j < this.disabledBlocks.size(); j++) {
                            if (a.equals(this.disabledBlocks.get(j))) {
                                needsClean = true;
                                break outer;
                            }
                        }
                    }
                } else {
                    needsClean = true;
                }
            }
            if (needsClean) {
                LinkedHashSet<String> cleanDisabled = new LinkedHashSet<>(this.disabledBlocks.size());
                for (String id : this.disabledBlocks) {
                    String normalized = normalizeBlockId(id);
                    if (!normalized.isEmpty()) {
                        cleanDisabled.add(normalized);
                    }
                }
                if (cleanDisabled.size() != this.disabledBlocks.size()) {
                    migrated = true;
                }
                this.disabledBlocks = new ArrayList<>(cleanDisabled);
            }
        }
        syncDisabledBlockSet();

        if (this.autoMineCustomBlocks == null) {
            this.autoMineCustomBlocks = new ArrayList<>();
            migrated = true;
        }

        if (this.autoMineTargets == null) {
            this.autoMineTargets = new ArrayList<>();
            String legacy = normalizeBlockId(this.autoMineTarget);
            if (!legacy.isEmpty()) {
                this.autoMineTargets.add(legacy);
            }
            migrated = true;
        }

        boolean targetsNeedClean = false;
        int targetCount = this.autoMineTargets.size();
        for (int i = 0; i < targetCount; i++) {
            if (!isNormalizedId(this.autoMineTargets.get(i))) {
                targetsNeedClean = true;
                break;
            }
        }
        if (!targetsNeedClean && targetCount > 1) {
            if (targetCount <= 24) {
                outer:
                for (int i = 0; i < targetCount; i++) {
                    String a = this.autoMineTargets.get(i);
                    for (int j = i + 1; j < targetCount; j++) {
                        if (a.equals(this.autoMineTargets.get(j))) {
                            targetsNeedClean = true;
                            break outer;
                        }
                    }
                }
            } else {
                targetsNeedClean = true;
            }
        }
        if (targetsNeedClean) {
            LinkedHashSet<String> cleanTargets = new LinkedHashSet<>(targetCount);
            for (String id : this.autoMineTargets) {
                String normalized = normalizeBlockId(id);
                if (!normalized.isEmpty()) {
                    cleanTargets.add(normalized);
                }
            }
            this.autoMineTargets = new ArrayList<>(cleanTargets);
        }

        boolean customNeedsClean = false;
        int customCount = this.autoMineCustomBlocks.size();
        for (int i = 0; i < customCount; i++) {
            String id = this.autoMineCustomBlocks.get(i);
            if (!isNormalizedId(id) || isDefaultOre(id)) {
                customNeedsClean = true;
                break;
            }
        }
        if (!customNeedsClean && customCount > 1) {
            if (customCount <= 16) {
                outer:
                for (int i = 0; i < customCount; i++) {
                    String a = this.autoMineCustomBlocks.get(i);
                    for (int j = i + 1; j < customCount; j++) {
                        if (a.equals(this.autoMineCustomBlocks.get(j))) {
                            customNeedsClean = true;
                            break outer;
                        }
                    }
                }
            } else {
                customNeedsClean = true;
            }
        }
        if (!customNeedsClean) {
            for (int i = 0; i < this.autoMineTargets.size(); i++) {
                String target = this.autoMineTargets.get(i);
                if (!isDefaultOre(target) && !this.autoMineCustomBlocks.contains(target)) {
                    customNeedsClean = true;
                    break;
                }
            }
        }
        if (customNeedsClean) {
            LinkedHashSet<String> cleanCustom = new LinkedHashSet<>(customCount + 4);
            for (String id : this.autoMineCustomBlocks) {
                String normalized = normalizeBlockId(id);
                if (!normalized.isEmpty() && !isDefaultOre(normalized)) {
                    cleanCustom.add(normalized);
                }
            }
            // Any selected target that isn't a default ore must also exist in autoMineCustomBlocks so it stays visible in the UI.
            for (String target : this.autoMineTargets) {
                if (!isDefaultOre(target)) {
                    cleanCustom.add(target);
                }
            }
            this.autoMineCustomBlocks = new ArrayList<>(cleanCustom);
        }

        this.autoMineTarget = this.autoMineTargets.isEmpty() ? "" : this.autoMineTargets.get(0);

        if (this.blockGroups == null) {
            this.blockGroups = createDefaultBlockGroupsCopy();
            migrated = true;
        }
        if (this.customPatterns == null) {
            this.customPatterns = new ArrayList<>();
            migrated = true;
        } else {
            for (int i = this.customPatterns.size() - 1; i >= 0; i--) {
                CustomPattern p = this.customPatterns.get(i);
                if (p == null || p.id == null || p.id.isBlank()) {
                    this.customPatterns.remove(i);
                    migrated = true;
                    continue;
                }
                if (p.name == null || p.name.isBlank()) {
                    p.name = p.id;
                    migrated = true;
                }
                int clampedRep = clamp(p.repeatDepth, 1, MiningShape.MAX_TUNNEL_DEPTH);
                if (clampedRep != p.repeatDepth) {
                    p.repeatDepth = clampedRep;
                    migrated = true;
                }
                if (p.offsets == null || p.offsets.isEmpty()) {
                    p.offsets = new ArrayList<>();
                    p.offsets.add(new int[]{0, 0, 0});
                    migrated = true;
                }
            }
        }
        int clampedDepth = clamp(this.shapedTunnelDepth, MiningShape.MIN_TUNNEL_DEPTH, MiningShape.MAX_TUNNEL_DEPTH);
        if (clampedDepth != this.shapedTunnelDepth) {
            this.shapedTunnelDepth = clampedDepth;
            migrated = true;
        }
        if (this.activeMiningShape == null || this.activeMiningShape.isBlank()
                || (MiningShape.getBuiltIn(this.activeMiningShape) == null && findCustomPattern(this.activeMiningShape) == null)) {
            this.activeMiningShape = MiningShape.SHAPELESS;
            migrated = true;
        }
        if (this.activationMode == null) {
            this.activationMode = ActivationMode.SNEAK_ENABLE;
            migrated = true;
        }
        int clampedReserve = clamp(this.durabilityReserve, MIN_DURABILITY_RESERVE, MAX_DURABILITY_RESERVE);
        if (clampedReserve != this.durabilityReserve) {
            this.durabilityReserve = clampedReserve;
            migrated = true;
        }
        int clampedReservePct = clamp(this.durabilityReservePercent, MIN_DURABILITY_PERCENT, MAX_DURABILITY_PERCENT);
        if (clampedReservePct != this.durabilityReservePercent) {
            this.durabilityReservePercent = clampedReservePct;
            migrated = true;
        }
        int clampedTickMs = clamp(this.maxTickMillis, MIN_MAX_TICK_MILLIS, MAX_MAX_TICK_MILLIS);
        if (clampedTickMs != this.maxTickMillis) {
            this.maxTickMillis = clampedTickMs;
            migrated = true;
        }
        if (Float.isNaN(this.requiredDestroySpeed) || this.requiredDestroySpeed < 0.0F || this.requiredDestroySpeed > 10.0F) {
            this.requiredDestroySpeed = 1.0F;
            migrated = true;
        }

        return migrated;
    }

    public int getAutoMineRadiusChunks() {
        return clamp((int) Math.round(this.autoMineRadius / 16.0), MIN_AUTOMINE_CHUNKS, MAX_AUTOMINE_CHUNKS);
    }

    public void setAutoMineRadiusChunks(int chunks) {
        this.autoMineRadius = clamp(chunks, MIN_AUTOMINE_CHUNKS, MAX_AUTOMINE_CHUNKS) * 16;
    }

    public String formatAutoMineRadius() {
        int chunks = getAutoMineRadiusChunks();
        int blocks = chunks * 16;
        return chunks + (chunks == 1 ? " chunk (" : " chunks (") + blocks + " blocks)";
    }

    public String formatAutoMineYSummary() {
        AutoMineYMode mode = this.autoMineYMode != null ? this.autoMineYMode : AutoMineYMode.ALL;
        return switch (mode) {
            case ALL -> "All Y";
            case SINGLE -> "Y = " + this.autoMineY;
            case INTERVAL -> "Y " + Math.min(this.autoMineYMin, this.autoMineYMax) + " to " + Math.max(this.autoMineYMin, this.autoMineYMax);
            case MULTIPLE -> {
                if (this.autoMineYList == null || this.autoMineYList.isEmpty()) {
                    yield "Multiple Ys (None)";
                }
                int limit = Math.min(4, this.autoMineYList.size());
                StringBuilder sb = new StringBuilder("Y: ");
                for (int i = 0; i < limit; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(this.autoMineYList.get(i));
                }
                if (this.autoMineYList.size() > limit) {
                    sb.append(" (+").append(this.autoMineYList.size() - limit).append(" more)");
                }
                yield sb.toString();
            }
        };
    }

    /** Returns the explicit per-block override ({@code Boolean.TRUE} / {@code Boolean.FALSE}), or {@code null} to inherit global. */
    public Boolean getBlockDamagePerBlockOverride(String blockId) {
        if (this.blockDamagePerBlock == null) return null;
        return this.blockDamagePerBlock.get(normalizeBlockId(blockId));
    }

    /** Sets a per-block override, or removes it when {@code override == null} so the block inherits {@link #damagePerBlock}. */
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

    /** Effective damage-per-block setting for a specific block (per-block override takes priority over global). */
    public boolean isDamagePerBlockFor(String blockId) {
        Boolean override = getBlockDamagePerBlockOverride(blockId);
        return override != null ? override : this.damagePerBlock;
    }

    public boolean isAutoMineTarget(String blockId) {
        String normalized = normalizeBlockId(blockId);
        return this.autoMineTargets != null && this.autoMineTargets.contains(normalized);
    }

    public void setAutoMineTargetEnabled(String blockId, boolean enabled) {
        String normalized = normalizeBlockId(blockId);
        if (normalized.isEmpty()) return;
        if (this.autoMineTargets == null) this.autoMineTargets = new ArrayList<>();
        if (enabled) {
            if (!this.autoMineTargets.contains(normalized)) {
                this.autoMineTargets.add(normalized);
            }
        } else {
            this.autoMineTargets.remove(normalized);
        }
        this.autoMineTarget = this.autoMineTargets.isEmpty() ? "" : this.autoMineTargets.get(0);
    }

    public void addCustomAutoMineBlock(String blockId) {
        String normalized = normalizeBlockId(blockId);
        if (normalized.isEmpty()) return;
        if (this.autoMineCustomBlocks == null) this.autoMineCustomBlocks = new ArrayList<>();
        if (!isDefaultOre(normalized) && !this.autoMineCustomBlocks.contains(normalized)) {
            this.autoMineCustomBlocks.add(normalized);
        }
        setAutoMineTargetEnabled(normalized, true);
    }

    public void removeCustomAutoMineBlock(String blockId) {
        String normalized = normalizeBlockId(blockId);
        if (normalized.isEmpty()) return;
        if (this.autoMineCustomBlocks != null) {
            this.autoMineCustomBlocks.remove(normalized);
        }
        if (this.autoMineTargetLimits != null) {
            this.autoMineTargetLimits.remove(normalized);
        }
        setAutoMineTargetEnabled(normalized, false);
    }

    /** Returns explicit per-target Automine cap (1..1024), or {@code null} to inherit {@link #autoMineMaxBlocks}. */
    public Integer getAutoMineTargetLimit(String blockId) {
        if (this.autoMineTargetLimits == null) return null;
        return this.autoMineTargetLimits.get(normalizeBlockId(blockId));
    }

    /** Sets a per-target Automine cap, or removes it when {@code limit == null || limit <= 0} (inherits global). */
    public void setAutoMineTargetLimit(String blockId, Integer limit) {
        String normalized = normalizeBlockId(blockId);
        if (normalized.isEmpty()) return;
        if (this.autoMineTargetLimits == null) this.autoMineTargetLimits = new HashMap<>();
        if (limit == null || limit <= 0) {
            this.autoMineTargetLimits.remove(normalized);
        } else {
            this.autoMineTargetLimits.put(normalized, clamp(limit, MIN_VEIN_LIMIT, MAX_VEIN_LIMIT));
        }
    }

    /**
     * Effective Automine cap for {@code blockId}: per-target override &gt; global {@link #autoMineMaxBlocks} &gt; 0 (All).
     */
    public int getEffectiveAutoMineCap(String blockId) {
        Integer perTarget = getAutoMineTargetLimit(blockId);
        if (perTarget != null && perTarget > 0) {
            return clamp(perTarget, MIN_VEIN_LIMIT, MAX_VEIN_LIMIT);
        }
        return this.autoMineMaxBlocks > 0 ? clamp(this.autoMineMaxBlocks, MIN_VEIN_LIMIT, MAX_VEIN_LIMIT) : 0;
    }

    public String formatAutoMineMaxBlocks() {
        return this.autoMineMaxBlocks > 0 ? String.valueOf(this.autoMineMaxBlocks) : "All";
    }

    public void populateDefaults() {
        boolean changed = false;
        for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
            if (isOreName(id.getPath())) {
                String blockId = id.toString();
                if (!this.blockLimits.containsKey(blockId) && !isDisabledBlock(blockId)) {
                    this.blockLimits.put(blockId, this.maxVeinSize);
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
        // Every config change goes through save(): drop cached per-block decisions across all subsystems.
        invalidateCaches();
    }

    private static void invalidateCaches() {
        VeinMiningLogic.invalidateConfigCache();
        OreScanner.invalidateCache();
    }
    
    public String toJson() {
        this.normalize();
        return GSON.toJson(this);
    }

    /** Compact single-line JSON for ConfigPayload / SaveConfigPayload (~40% smaller packets). */
    public String toNetworkJson() {
        this.normalize();
        return COMPACT_GSON.toJson(this);
    }

    public void loadFromJson(String json) {
        loadFromJson(json, true);
    }
    
    public void loadFromJson(String json, boolean saveToDisk) {
        try {
            VeinMinerConfig newConfig = GSON.fromJson(json, VeinMinerConfig.class);
            if (newConfig == null) return;
            copyFrom(newConfig);
            this.normalize();
            if (saveToDisk) {
                this.save();
            } else {
                invalidateCaches();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void reloadFromDisk() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                VeinMinerConfig loaded = GSON.fromJson(reader, VeinMinerConfig.class);
                if (loaded != null) {
                    copyFrom(loaded);
                    this.normalize();
                    invalidateCaches();
                    return;
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        invalidateCaches();
    }

    private void copyFrom(VeinMinerConfig other) {
        this.blockLimits = other.blockLimits;
        this.blockDamagePerBlock = other.blockDamagePerBlock;
        this.disabledBlocks = other.disabledBlocks;
        this.damagePerBlock = other.damagePerBlock;
        this.preventToolBreak = other.preventToolBreak;
        this.maxVeinSize = other.maxVeinSize;
        this.autoMineRadius = other.autoMineRadius;
        this.autoMineVeinSize = other.autoMineVeinSize;
        this.autoMineExactSize = other.autoMineExactSize;
        this.autoMineMaxBlocks = other.autoMineMaxBlocks;
        this.autoMineTargetLimits = other.autoMineTargetLimits;
        this.autoMineYMode = other.autoMineYMode;
        this.autoMineY = other.autoMineY;
        this.autoMineYMin = other.autoMineYMin;
        this.autoMineYMax = other.autoMineYMax;
        this.autoMineYList = other.autoMineYList;
        this.autoMineTarget = other.autoMineTarget;
        this.autoMineTargets = other.autoMineTargets;
        this.autoMineCustomBlocks = other.autoMineCustomBlocks;
        this.autoMineOneByOne = other.autoMineOneByOne;
        this.autoMineOpOnly = other.autoMineOpOnly;
        this.oreAwareness = other.oreAwareness;
        this.oreAwarenessRadius = other.oreAwarenessRadius;
        this.enableBlockGroups = other.enableBlockGroups;
        this.blockGroups = other.blockGroups;
        this.activeMiningShape = other.activeMiningShape;
        this.shapedTunnelDepth = other.shapedTunnelDepth;
        this.showPreviewOutline = other.showPreviewOutline;
        this.showPreviewThroughBlocks = other.showPreviewThroughBlocks;
        this.customPatterns = other.customPatterns;
        this.activationMode = other.activationMode;
        this.durabilityReserve = other.durabilityReserve;
        this.durabilityReservePercent = other.durabilityReservePercent;
        this.maxTickMillis = other.maxTickMillis;
        this.fireBreakEventsPerBlock = other.fireBreakEventsPerBlock;
        this.bridgeOneBlockGap = other.bridgeOneBlockGap;
        this.distinguishGrownCrops = other.distinguishGrownCrops;
        this.groupDyedBlocks = other.groupDyedBlocks;
        this.shapeMatchSameBlock = other.shapeMatchSameBlock;
        this.cubeFallbackOnCap = other.cubeFallbackOnCap;
        this.enableMassRightClick = other.enableMassRightClick;
        this.enableScrollShapeSelect = other.enableScrollShapeSelect;
        this.showCrosshairIcon = other.showCrosshairIcon;
        this.enableIceMelting = other.enableIceMelting;
        this.requiredDestroySpeed = other.requiredDestroySpeed;
        if (this.customPatterns != null) {
            for (CustomPattern p : this.customPatterns) {
                if (p != null) p.invalidateFlatCache();
            }
        }
    }
}
