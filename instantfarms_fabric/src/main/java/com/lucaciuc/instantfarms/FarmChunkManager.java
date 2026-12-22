package com.lucaciuc.instantfarms;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps every placed Instant Farm 100% active even when no player is in its chunks or dimension.
 * <p>
 * MC 26.4 technical facts verified directly from bytecode:
 * <ul>
 *   <li>{@code TicketType.FORCED} has flags {@code PERSIST | LOADING | SIMULATION | KEEP_DIMENSION_ACTIVE}.</li>
 *   <li>{@code ServerChunkCache.tickChunks} runs {@code level.tickChunk(chunk, randomTickSpeed)} via
 *       {@code forEachEntityTickingChunk} — so ALL crops, grass regrowth, dripstone, bees, sheep,
 *       chickens, cows, villagers, iron golems, hoppers, pistons, observers, minecarts, and furnaces
 *       run natively in force-loaded chunks even across dimensions.</li>
 *   <li>Natural hostile spawning ({@code ChunkMap.collectSpawningChunks}) and {@code Mob.checkDespawn}
 *       still enforce a 128-block player sphere, so this manager runs a lightweight, lag-capped
 *       farm-local darkroom spawner for {@code mob_grinder} and {@code creeper_gunpowder} ONLY when
 *       no real player is within 128 blocks.</li>
 * </ul>
 */
public final class FarmChunkManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<FarmRecord>>() {}.getType();
    private static final int SPAWN_INTERVAL_TICKS = 40;
    private static final int MAX_MOBS_PER_FARM = 8;
    private static final int MAX_CREEPERS_PER_FARM = 24; // 3 per layer across 8 optimal stacked layers

    private static final class FarmRecord {
        String farmId;
        String dimension;
        int x, y, z;
        String facing;
        int sizeX, sizeY, sizeZ;
        List<String> entityUuids;
        transient Set<Long> blockPosCache;

        FarmRecord(String farmId, String dimension, BlockPos origin, Direction facing, int sizeX, int sizeY, int sizeZ, List<String> entityUuids) {
            this.farmId = farmId;
            this.dimension = dimension;
            this.x = origin.getX();
            this.y = origin.getY();
            this.z = origin.getZ();
            this.facing = facing.getName();
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.entityUuids = entityUuids != null ? new ArrayList<>(entityUuids) : new ArrayList<>();
        }

        boolean containsBlock(BlockPos pos, FarmBlueprint bp) {
            int rW = rotatedSizeX();
            int rD = rotatedSizeZ();
            if (pos.getX() < x || pos.getX() >= x + rW || pos.getY() < y || pos.getY() >= y + sizeY || pos.getZ() < z || pos.getZ() >= z + rD) {
                return false;
            }
            if (blockPosCache == null) {
                Set<Long> set = new HashSet<>(bp.blocks.size() * 2);
                BlockPos orig = origin();
                Direction dir = frontFacing();
                for (FarmBlueprint.BlockEntry e : bp.blocks) {
                    set.add(bp.transformPos(orig, e.x(), e.y(), e.z(), dir).asLong());
                }
                blockPosCache = set;
            }
            return blockPosCache.contains(pos.asLong());
        }

        BlockPos origin() {
            return new BlockPos(x, y, z);
        }

        Direction frontFacing() {
            Direction d = Direction.byName(facing);
            return (d != null && d.getAxis().isHorizontal()) ? d : Direction.SOUTH;
        }

        ResourceKey<Level> dimensionKey() {
            return ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension));
        }

        int rotatedSizeX() {
            Direction d = frontFacing();
            return (d == Direction.EAST || d == Direction.WEST) ? sizeZ : sizeX;
        }

        int rotatedSizeZ() {
            Direction d = frontFacing();
            return (d == Direction.EAST || d == Direction.WEST) ? sizeX : sizeZ;
        }
    }

    private static final List<FarmRecord> ACTIVE_FARMS = new ArrayList<>();
    private static final Map<String, Map<Long, Integer>> CHUNK_REFS = new HashMap<>();
    private static final Map<String, Map<Long, List<FarmRecord>>> CHUNK_INDEX = new HashMap<>();
    private static final Map<String, Integer> TICK_COUNTERS = new HashMap<>();
    private static MinecraftServer activeServer = null;

    // 4 dry 3x3 quadrant offsets shared by mob_grinder and creeper_gunpowder darkrooms
    private static final int[][] MOB_GRINDER_PADS = {
            {1, 1}, {2, 1}, {3, 1}, {1, 2}, {2, 2}, {3, 2}, {1, 3}, {2, 3}, {3, 3},
            {5, 1}, {6, 1}, {7, 1}, {5, 2}, {6, 2}, {7, 2}, {5, 3}, {6, 3}, {7, 3},
            {1, 5}, {2, 5}, {3, 5}, {1, 6}, {2, 6}, {3, 6}, {1, 7}, {2, 7}, {3, 7},
            {5, 5}, {6, 5}, {7, 5}, {5, 6}, {6, 6}, {7, 6}, {5, 7}, {6, 7}, {7, 7}
    };
    // Exact 40 non-carpet tiles per 7x7 spawning pad (x=2..8, z=2..8 minus 8 carpets & center Cat at (5,5))
    private static final int[][] CREEPER_PAD_CELLS = {
            {2, 2}, {3, 2}, {4, 2}, {5, 2}, {6, 2}, {7, 2}, {8, 2},
            {2, 3},         {4, 3},         {6, 3},         {8, 3},
            {2, 4}, {3, 4}, {4, 4}, {5, 4}, {6, 4}, {7, 4}, {8, 4},
            {2, 5},         {4, 5},                 {6, 5}, {8, 5},
            {2, 6}, {3, 6}, {4, 6}, {5, 6}, {6, 6}, {7, 6}, {8, 6},
            {2, 7},         {4, 7},         {6, 7},         {8, 7},
            {2, 8}, {3, 8}, {4, 8}, {5, 8}, {6, 8}, {7, 8}, {8, 8}
    };

    private FarmChunkManager() {
    }

    private static Path saveFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("instantfarms_active.json");
    }

    public static void onServerStarted(MinecraftServer server) {
        activeServer = server;
        ACTIVE_FARMS.clear();
        CHUNK_REFS.clear();
        CHUNK_INDEX.clear();
        TICK_COUNTERS.clear();

        Path file = saveFile(server);
        if (Files.exists(file)) {
            try {
                String json = Files.readString(file, StandardCharsets.UTF_8);
                List<FarmRecord> loaded = GSON.fromJson(json, LIST_TYPE);
                if (loaded != null) {
                    for (FarmRecord rec : loaded) {
                        if (rec == null || rec.farmId == null || rec.dimension == null) continue;
                        if (rec.entityUuids == null) rec.entityUuids = new ArrayList<>();
                        ACTIVE_FARMS.add(rec);
                        indexFarm(rec, true);
                        ServerLevel lvl = server.getLevel(rec.dimensionKey());
                        if (lvl != null) {
                            refChunks(lvl, rec, +1);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    public static void onServerStopping(MinecraftServer server) {
        save(server);
        ACTIVE_FARMS.clear();
        CHUNK_REFS.clear();
        CHUNK_INDEX.clear();
        TICK_COUNTERS.clear();
        activeServer = null;
    }

    private static void save(MinecraftServer server) {
        if (server == null) return;
        try {
            Path file = saveFile(server);
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(ACTIVE_FARMS), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    public static void registerFarm(ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction frontFacing, List<UUID> spawnedIds) {
        List<String> idStrings = new ArrayList<>(spawnedIds.size());
        for (UUID u : spawnedIds) {
            idStrings.add(u.toString());
        }
        FarmRecord rec = new FarmRecord(
                bp.id,
                level.dimension().identifier().toString(),
                origin,
                frontFacing,
                bp.sizeX, bp.sizeY, bp.sizeZ,
                idStrings
        );
        ACTIVE_FARMS.add(rec);
        indexFarm(rec, true);
        refChunks(level, rec, +1);
        save(level.getServer());
    }

    public static void unregisterFarm(ServerLevel level, String farmId, BlockPos origin) {
        String dim = level.dimension().identifier().toString();
        Iterator<FarmRecord> it = ACTIVE_FARMS.iterator();
        boolean changed = false;
        while (it.hasNext()) {
            FarmRecord rec = it.next();
            if (dim.equals(rec.dimension) && farmId.equals(rec.farmId)
                    && rec.x == origin.getX() && rec.y == origin.getY() && rec.z == origin.getZ()) {
                indexFarm(rec, false);
                refChunks(level, rec, -1);
                it.remove();
                changed = true;
                break;
            }
        }
        if (changed) {
            save(level.getServer());
        }
    }

    private static void indexFarm(FarmRecord rec, boolean add) {
        Map<Long, List<FarmRecord>> byChunk = CHUNK_INDEX.computeIfAbsent(rec.dimension, k -> new HashMap<>());
        int minCX = rec.x >> 4;
        int maxCX = (rec.x + rec.rotatedSizeX() - 1) >> 4;
        int minCZ = rec.z >> 4;
        int maxCZ = (rec.z + rec.rotatedSizeZ() - 1) >> 4;
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                long packed = ChunkPos.pack(cx, cz);
                if (add) {
                    byChunk.computeIfAbsent(packed, k -> new ArrayList<>(2)).add(rec);
                } else {
                    List<FarmRecord> list = byChunk.get(packed);
                    if (list != null) {
                        list.remove(rec);
                        if (list.isEmpty()) byChunk.remove(packed);
                    }
                }
            }
        }
    }

    /**
     * Tracks every placed farm block in O(1) chunk-indexed lookup:
     * <ul>
     *   <li>Harvestable crops and generator outputs (cobblestone/basalt slots) break normally.</li>
     *   <li>Breaking any structural block WITHOUT sneaking is blocked safely with an action-bar hint.</li>
     *   <li><b>Sneak + Break</b> any structural block packs the entire farm cleanly back into a Farm Kit
     *       (dropping all non-starter stored loot, discarding starter entities, and releasing chunks).</li>
     * </ul>
     */
    public static boolean onBlockBreak(Level level, Player player, BlockPos pos, BlockState state, BlockEntity be) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return true;
        }
        String dim = sl.dimension().identifier().toString();
        Map<Long, List<FarmRecord>> byChunk = CHUNK_INDEX.get(dim);
        if (byChunk == null) {
            return true;
        }
        List<FarmRecord> candidates = byChunk.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
        if (candidates == null || candidates.isEmpty()) {
            return true;
        }

        for (int i = 0; i < candidates.size(); i++) {
            FarmRecord rec = candidates.get(i);
            FarmBlueprint bp = FarmRegistry.get(rec.farmId);
            if (bp == null || rec.sizeY != bp.sizeY || !rec.containsBlock(pos, bp)) {
                continue;
            }
            if (isHarvestableBlock(bp, rec, pos, state)) {
                return true;
            }
            if (!sp.isShiftKeyDown()) {
                sp.sendOverlayMessage(Component.literal(
                        "Part of " + bp.displayName + " — Sneak + Break to pick up the whole farm!"
                ).withStyle(ChatFormatting.YELLOW));
                return false;
            }
            pickupFarm(sl, sp, rec, bp);
            return false;
        }
        return true;
    }

    private static boolean isHarvestableBlock(FarmBlueprint bp, FarmRecord rec, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.WHEAT || b == Blocks.SUGAR_CANE || b == Blocks.BAMBOO || b == Blocks.CACTUS
                || b == Blocks.KELP || b == Blocks.KELP_PLANT || b == Blocks.SWEET_BERRY_BUSH
                || b == Blocks.CAVE_VINES || b == Blocks.CAVE_VINES_PLANT || b == Blocks.COCOA
                || b == Blocks.NETHER_WART || b == Blocks.PUMPKIN || b == Blocks.MELON
                || b == Blocks.MOSS_BLOCK || b == Blocks.MOSS_CARPET || b == Blocks.SHORT_GRASS
                || b == Blocks.AZALEA || b == Blocks.FLOWERING_AZALEA) {
            return true;
        }
        if ("cobblestone_gen".equals(bp.id)) {
            BlockPos cobbleSpot = bp.transformPos(rec.origin(), 2, 1, 2, rec.frontFacing());
            return pos.equals(cobbleSpot);
        }
        if ("stone_basalt_gen".equals(bp.id)) {
            BlockPos basaltSpot = bp.transformPos(rec.origin(), 2, 1, 2, rec.frontFacing());
            BlockPos cobbleSpot = bp.transformPos(rec.origin(), 4, 1, 2, rec.frontFacing());
            return pos.equals(basaltSpot) || pos.equals(cobbleSpot);
        }
        return false;
    }

    private static void pickupFarm(ServerLevel level, ServerPlayer player, FarmRecord rec, FarmBlueprint bp) {
        BlockPos origin = rec.origin();
        Direction facing = rec.frontFacing();

        // 1. Unregister & release forced chunks immediately
        ACTIVE_FARMS.remove(rec);
        indexFarm(rec, false);
        refChunks(level, rec, -1);
        save(level.getServer());

        // 2. Gather exact starter fill counts so packing up never duplicates starter items
        Map<Item, Integer> starterRemaining = new HashMap<>();
        for (FarmBlueprint.ContainerFill fill : bp.fills) {
            starterRemaining.merge(fill.item(), fill.count(), Integer::sum);
        }

        // 3. Rescue all player-farmed / extra stored items from every container inside the farm
        List<ItemStack> rescuedLoot = new ArrayList<>();
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            BlockPos p = bp.transformPos(origin, e.x(), e.y(), e.z(), facing);
            if (!level.isLoaded(p)) continue;
            BlockEntity be = level.getBlockEntity(p);
            if (be instanceof Container container) {
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    ItemStack st = container.getItem(slot);
                    if (st.isEmpty()) continue;
                    int skip = starterRemaining.getOrDefault(st.getItem(), 0);
                    if (skip > 0) {
                        int used = Math.min(skip, st.getCount());
                        starterRemaining.put(st.getItem(), skip - used);
                        int keep = st.getCount() - used;
                        if (keep > 0) {
                            rescuedLoot.add(st.copyWithCount(keep));
                        }
                    } else {
                        rescuedLoot.add(st.copy());
                    }
                    container.setItem(slot, ItemStack.EMPTY);
                }
                container.setChanged();
            }
        }

        // 4. Discard the farm's exact tracked starter entities (works across server restarts too!)
        if (rec.entityUuids != null) {
            for (String uuidStr : rec.entityUuids) {
                try {
                    Entity ent = level.getEntity(UUID.fromString(uuidStr));
                    if (ent != null) {
                        ent.discard();
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        // Also discard any darkroom monsters trapped inside mob_grinder / creeper_gunpowder so none float in the air
        int rW = rec.rotatedSizeX();
        int rD = rec.rotatedSizeZ();
        if ("mob_grinder".equals(bp.id) || "creeper_gunpowder".equals(bp.id)) {
            AABB box = new AABB(rec.x, rec.y, rec.z, rec.x + rW, rec.y + rec.sizeY, rec.z + rD);
            for (Monster m : level.getEntitiesOfClass(Monster.class, box, Entity::isAlive)) {
                m.discard();
            }
        }

        // 5. Clear Pass 1 (fluids, redstone, attachments) first, then Pass 0 (solid structure) cleanly
        for (int pass = 1; pass >= 0; pass--) {
            for (FarmBlueprint.BlockEntry e : bp.blocks) {
                if (e.pass() != pass) continue;
                BlockPos p = bp.transformPos(origin, e.x(), e.y(), e.z(), facing);
                if (level.isLoaded(p)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        // Sweep the entire farm bounding box for ANY flowing water/lava blocks that spread into air cells!
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int bx = rec.x; bx < rec.x + rW; bx++) {
            for (int by = rec.y; by < rec.y + rec.sizeY; by++) {
                for (int bz = rec.z; bz < rec.z + rD; bz++) {
                    cursor.set(bx, by, bz);
                    if (!level.isLoaded(cursor)) continue;
                    BlockState bs = level.getBlockState(cursor);
                    if (bs.is(Blocks.WATER) || bs.is(Blocks.LAVA)) {
                        level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
        }
        // Refresh placed farm positions once all farm & flowing fluid blocks are gone
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            BlockPos p = bp.transformPos(origin, e.x(), e.y(), e.z(), facing);
            if (level.isLoaded(p)) {
                BlockState air = level.getBlockState(p);
                level.sendBlockUpdated(p, air, air, Block.UPDATE_ALL);
            }
        }

        // 6. Give the player back 1x Farm Kit + any rescued container loot (never lost!)
        Item kitItem = InstantFarmsBlocks.getKitItem(bp.id);
        if (kitItem != null) {
            giveOrDrop(level, player, new ItemStack(kitItem, 1));
        }
        for (ItemStack loot : rescuedLoot) {
            giveOrDrop(level, player, loot);
        }
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();

        level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.9F, 1.0F);
        level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1.0, player.getZ(), 18, 0.6, 0.6, 0.6, 0.04);
        String extra = rescuedLoot.isEmpty() ? "" : " + saved stored items";
        player.sendOverlayMessage(Component.literal("Packed up " + bp.displayName + "!" + extra).withStyle(ChatFormatting.GREEN));
    }

    private static void giveOrDrop(ServerLevel level, ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!player.getInventory().add(stack)) {
            ItemEntity drop = new ItemEntity(level, player.getX(), player.getY() + 0.3, player.getZ(), stack);
            drop.setPickUpDelay(0);
            level.addFreshEntity(drop);
        }
    }

    private static void refChunks(ServerLevel level, FarmRecord rec, int delta) {
        String dim = rec.dimension;
        Map<Long, Integer> refs = CHUNK_REFS.computeIfAbsent(dim, k -> new HashMap<>());
        int minCX = rec.x >> 4;
        int maxCX = (rec.x + rec.rotatedSizeX() - 1) >> 4;
        int minCZ = rec.z >> 4;
        int maxCZ = (rec.z + rec.rotatedSizeZ() - 1) >> 4;

        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                long packed = ChunkPos.pack(cx, cz);
                int prev = refs.getOrDefault(packed, 0);
                int next = Math.max(0, prev + delta);
                if (next == 0) {
                    refs.remove(packed);
                    if (prev > 0) {
                        level.setChunkForced(cx, cz, false);
                    }
                } else {
                    refs.put(packed, next);
                    if (prev == 0) {
                        level.setChunkForced(cx, cz, true);
                    }
                }
            }
        }
    }

    public static void onLevelTick(ServerLevel level) {
        if (ACTIVE_FARMS.isEmpty()) return;
        String dim = level.dimension().identifier().toString();
        int t = TICK_COUNTERS.getOrDefault(dim, 0) + 1;
        if (t < SPAWN_INTERVAL_TICKS) {
            TICK_COUNTERS.put(dim, t);
            return;
        }
        TICK_COUNTERS.put(dim, 0);

        boolean canSpawnHostiles = level.getDifficulty() != Difficulty.PEACEFUL
                && Boolean.TRUE.equals(level.getGameRules().get(GameRules.SPAWN_MOBS));

        boolean removedAny = false;
        Iterator<FarmRecord> it = ACTIVE_FARMS.iterator();
        while (it.hasNext()) {
            FarmRecord rec = it.next();
            if (!dim.equals(rec.dimension)) continue;

            FarmBlueprint bp = FarmRegistry.get(rec.farmId);
            if (bp == null) continue;

            BlockPos origin = rec.origin();
            if (!level.isLoaded(origin)) continue;

            // Auto-cleanup if the player tore down both the floor and center of the farm
            BlockPos checkA = bp.transformPos(origin, bp.sizeX / 2, 0, bp.sizeZ / 2, rec.frontFacing());
            BlockPos checkB = bp.transformPos(origin, bp.sizeX / 2, Math.max(0, bp.sizeY - 2), bp.sizeZ / 2, rec.frontFacing());
            if (level.getBlockState(checkA).isAir() && level.getBlockState(checkB).isAir()) {
                indexFarm(rec, false);
                refChunks(level, rec, -1);
                it.remove();
                removedAny = true;
                continue;
            }

            // Only mob_grinder and creeper_gunpowder need remote hostile spawning outside 128 blocks;
            // all other 19 farms (including Iron Golem, crops, animals, dripstone) run 100% natively!
            if (!canSpawnHostiles) continue;
            if (!"mob_grinder".equals(rec.farmId) && !"creeper_gunpowder".equals(rec.farmId)) continue;

            int rW = rec.rotatedSizeX();
            int rD = rec.rotatedSizeZ();
            double cx = rec.x + rW * 0.5;
            double cy = rec.y + rec.sizeY * 0.5;
            double cz = rec.z + rD * 0.5;

            // In the 24..128 block zone, let pure vanilla NaturalSpawner handle everything!
            // Kick in when far away (>128m or other dimension) OR right beside the chest (<24m dead zone where vanilla spawns 0).
            boolean inVanillaZone = level.hasNearbyAlivePlayer(cx, cy, cz, 128.0)
                    && !level.hasNearbyAlivePlayer(cx, cy, cz, 24.0);
            if (inVanillaZone) continue;

            tickRemoteDarkroom(level, bp, rec);
        }

        if (removedAny) {
            save(activeServer != null ? activeServer : level.getServer());
        }
    }

    private static void tickRemoteDarkroom(ServerLevel level, FarmBlueprint bp, FarmRecord rec) {
        BlockPos origin = rec.origin();
        Direction facing = rec.frontFacing();
        int rW = rec.rotatedSizeX();
        int rD = rec.rotatedSizeZ();
        AABB box = new AABB(rec.x, rec.y, rec.z, rec.x + rW, rec.y + rec.sizeY, rec.z + rD);

        boolean creeperOnly = "creeper_gunpowder".equals(rec.farmId);
        // Backwards safety: skip spawning into legacy 9x17x9 placements with new 8-layer coords
        if (creeperOnly && rec.sizeY != bp.sizeY) {
            return;
        }
        int cap = creeperOnly ? MAX_CREEPERS_PER_FARM : MAX_MOBS_PER_FARM;
        int existing = level.getEntitiesOfClass(Monster.class, box, Entity::isAlive).size();
        if (existing >= cap) return;

        int[][] cells = creeperOnly ? CREEPER_PAD_CELLS : MOB_GRINDER_PADS;
        int toTry = Math.min(creeperOnly ? 4 : 2, cap - existing);

        for (int attempt = 0; attempt < toTry * 3 && existing < cap; attempt++) {
            int[] cell = cells[level.getRandom().nextInt(cells.length)];
            int spawnLocalY = creeperOnly ? (15 + level.getRandom().nextInt(8) * 3) : 13;
            BlockPos spawnPos = bp.transformPos(origin, cell[0], spawnLocalY, cell[1], facing);
            if (!level.getBlockState(spawnPos).isAir()) continue;
            if (!level.getBlockState(spawnPos.below()).isSolid()) continue;
            if (level.getMaxLocalRawBrightness(spawnPos) > 0) continue;
            if (!level.noCollision(new AABB(spawnPos).inflate(-0.05, 0.0, -0.05))) continue;

            EntityType<? extends Mob> type = creeperOnly ? EntityTypes.CREEPER : pickMobGrinderType(level);
            Mob mob = type.create(level, EntitySpawnReason.NATURAL);
            if (mob == null) continue;
            mob.setPos(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5);
            mob.setYRot(level.getRandom().nextFloat() * 360.0F);
            // Required so Mob.checkDespawn() does NOT immediately discard at > 128 blocks!
            mob.setPersistenceRequired();
            if (level.addFreshEntity(mob)) {
                existing++;
                if (--toTry <= 0) break;
            }
        }
    }

    private static EntityType<? extends Mob> pickMobGrinderType(ServerLevel level) {
        int roll = level.getRandom().nextInt(100);
        if (roll < 35) return EntityTypes.ZOMBIE;
        if (roll < 65) return EntityTypes.SKELETON;
        if (roll < 90) return EntityTypes.CREEPER;
        return EntityTypes.SPIDER;
    }

    public static int listChunks(ServerPlayer player) {
        if (ACTIVE_FARMS.isEmpty()) {
            player.sendSystemMessage(Component.literal("No active chunk-loaded instant farms registered.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        int totalChunks = 0;
        for (Map<Long, Integer> m : CHUNK_REFS.values()) totalChunks += m.size();
        player.sendSystemMessage(Component.literal("Active Instant Farms: " + ACTIVE_FARMS.size()
                + " (" + totalChunks + " forced chunks kept ticking 24/7):").withStyle(ChatFormatting.AQUA));
        for (FarmRecord rec : ACTIVE_FARMS) {
            FarmBlueprint bp = FarmRegistry.get(rec.farmId);
            String name = bp != null ? bp.displayName : rec.farmId;
            player.sendSystemMessage(Component.literal(" - " + name + " @ (" + rec.x + "," + rec.y + "," + rec.z
                    + ") in " + rec.dimension).withStyle(ChatFormatting.GRAY));
        }
        return ACTIVE_FARMS.size();
    }

    public static int clearAllChunks(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        int count = ACTIVE_FARMS.size();
        for (FarmRecord rec : ACTIVE_FARMS) {
            ServerLevel lvl = server.getLevel(rec.dimensionKey());
            if (lvl != null) {
                refChunks(lvl, rec, -1);
            }
        }
        ACTIVE_FARMS.clear();
        CHUNK_REFS.clear();
        CHUNK_INDEX.clear();
        save(server);
        player.sendSystemMessage(Component.literal("Released chunk loaders for " + count + " instant farm(s).").withStyle(ChatFormatting.GREEN));
        return count;
    }
}
