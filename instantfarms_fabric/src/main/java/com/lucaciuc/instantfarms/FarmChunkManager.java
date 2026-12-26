package com.lucaciuc.instantfarms;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Knows every placed farm: keeps its chunks loaded and running, protects its blocks, packs it up again and lets
 * {@link FarmWork} do the jobs that need the mod itself.
 * <p>
 * Force-loaded chunks run without a player nearby: plants, animals, villagers, minecarts and redstone. Only natural
 * monster spawning needs a player, so the mod spawns those itself. Nothing runs while the whole server is paused.
 */
public final class FarmChunkManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<FarmRecord>>() {}.getType();
    private static final int MAX_MOBS_PER_FARM = 8;
    private static final int MAX_CREEPERS_PER_FARM = 24; // 3 per layer across 8 optimal stacked layers

    private static final class FarmRecord {
        String farmId;
        String dimension;
        int x, y, z;
        String facing;
        int sizeX, sizeY, sizeZ;
        /** One entry per mob of the blueprint, empty if it was missing from the start. */
        List<String> entityUuids;
        /** Null for farms placed before 1.4.0. Everybody may pack those up. */
        String owner;
        /** Its chunks were released by command. The farm stays protected. */
        boolean released;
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

        FarmBlueprint blueprint() {
            return FarmRegistry.forPlaced(farmId, sizeX, sizeY, sizeZ);
        }

        AABB box() {
            return new AABB(x, y, z, x + rotatedSizeX(), y + sizeY, z + rotatedSizeZ());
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
    private static MinecraftServer activeServer = null;

    /** A first hit on a farm. The second one has to follow within {@link #PACK_CONFIRM_TICKS}. */
    private record PackRequest(FarmRecord farm, long time) {
    }

    private static final int PACK_CONFIRM_TICKS = 100;
    private static final Map<UUID, PackRequest> PACK_REQUESTS = new HashMap<>();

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

    private static final Set<EntityType<?>> FARM_ANIMALS = Set.of(EntityTypes.SHEEP, EntityTypes.COW, EntityTypes.CHICKEN,
            EntityTypes.BEE, EntityTypes.FOX, EntityTypes.CAT);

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
                        if (lvl != null && !rec.released) {
                            refChunks(lvl, rec, +1);
                        }
                    }
                }
            } catch (Exception e) {
                Path backup = file.resolveSibling("instantfarms_active.broken-" + System.currentTimeMillis() + ".json");
                FarmConfig.LOG.error("Could not read the list of placed farms. It is kept as {}", backup.getFileName(), e);
                try {
                    Files.move(file, backup);
                } catch (Exception again) {
                    FarmConfig.LOG.error("Could not keep a copy of {}", file, again);
                }
            }
        }
        if (FarmConfig.pauseSeconds(server) > 0) {
            FarmConfig.LOG.warn("This server pauses {} seconds after the last player leaves, and all farms pause with it. Set pause-when-empty-seconds=-1 in server.properties to keep them running.", FarmConfig.pauseSeconds(server));
        }
    }

    public static void onServerStopping(MinecraftServer server) {
        save(server);
        ACTIVE_FARMS.clear();
        CHUNK_REFS.clear();
        CHUNK_INDEX.clear();
        PACK_REQUESTS.clear();
        activeServer = null;
    }

    private static void save(MinecraftServer server) {
        if (server == null) return;
        try {
            Path file = saveFile(server);
            Files.createDirectories(file.getParent());
            // Written beside the old file first, so a crash in the middle cannot destroy the list
            Path fresh = file.resolveSibling(file.getFileName() + ".new");
            Files.writeString(fresh, GSON.toJson(ACTIVE_FARMS), StandardCharsets.UTF_8);
            Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            FarmConfig.LOG.error("Could not save the list of placed farms", e);
        }
    }

    public static void registerFarm(ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction frontFacing, List<String> spawnedIds, UUID owner) {
        FarmRecord rec = new FarmRecord(
                bp.id,
                level.dimension().identifier().toString(),
                origin,
                frontFacing,
                bp.sizeX, bp.sizeY, bp.sizeZ,
                spawnedIds
        );
        rec.owner = owner.toString();
        ACTIVE_FARMS.add(rec);
        indexFarm(rec, true);
        refChunks(level, rec, +1);
        save(level.getServer());
    }

    private static FarmRecord find(ServerLevel level, String farmId, BlockPos origin) {
        String dim = level.dimension().identifier().toString();
        for (FarmRecord rec : ACTIVE_FARMS) {
            if (dim.equals(rec.dimension) && farmId.equals(rec.farmId) && rec.origin().equals(origin)) return rec;
        }
        return null;
    }

    /** Packs up the farm at this origin. False if it is no longer there. */
    static boolean packUp(ServerLevel level, ServerPlayer player, String farmId, BlockPos origin) {
        FarmRecord rec = find(level, farmId, origin);
        FarmBlueprint bp = rec == null ? null : rec.blueprint();
        if (bp == null) return false;
        pickupFarm(level, player, rec, bp);
        return true;
    }

    static boolean hasSameFarmWithin(ServerLevel level, String farmId, BlockPos origin, int distance) {
        String dim = level.dimension().identifier().toString();
        for (FarmRecord rec : ACTIVE_FARMS) {
            if (dim.equals(rec.dimension) && farmId.equals(rec.farmId) && !rec.origin().equals(origin)
                    && rec.origin().closerThan(origin, distance)) return true;
        }
        return false;
    }

    /** The chest that a replanting dispenser at this position takes from, or null outside a farm. */
    static BlockPos storeFor(ServerLevel level, BlockPos dispenser) {
        Map<Long, List<FarmRecord>> byChunk = CHUNK_INDEX.get(level.dimension().identifier().toString());
        List<FarmRecord> here = byChunk == null ? null : byChunk.get(ChunkPos.pack(dispenser.getX() >> 4, dispenser.getZ() >> 4));
        if (here == null) return null;
        for (FarmRecord rec : here) {
            FarmBlueprint bp = rec.blueprint();
            if (bp == null || bp.replantStore == null || !rec.containsBlock(dispenser, bp)) continue;
            BlockPos s = bp.replantStore;
            return bp.transformPos(rec.origin(), s.getX(), s.getY(), s.getZ(), rec.frontFacing());
        }
        return null;
    }

    private static boolean mayManage(ServerPlayer player, FarmRecord rec) {
        MinecraftServer server = player.level().getServer();
        return rec.owner == null || rec.owner.equals(player.getUUID().toString()) || server.isSingleplayer()
                || server.getPlayerList().isOp(player.nameAndId());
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

    /** The farm that this block belongs to, or null. Crops and mined blocks are not part of a farm. */
    private static FarmRecord farmAt(Level level, BlockPos pos, BlockState state) {
        if (level.isClientSide()) return null;
        Map<Long, List<FarmRecord>> byChunk = CHUNK_INDEX.get(level.dimension().identifier().toString());
        List<FarmRecord> candidates = byChunk == null ? null : byChunk.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
        if (candidates == null) return null;
        for (FarmRecord rec : candidates) {
            FarmBlueprint bp = rec.blueprint();
            if (bp != null && rec.containsBlock(pos, bp)) {
                return isHarvestableBlock(bp, rec, pos, state) ? null : rec;
            }
        }
        return null;
    }

    /** Shared with other mods as "instantfarms:is_farm_block", so that they can leave farms alone. */
    static boolean isFarmBlock(Level level, BlockPos pos) {
        return farmAt(level, pos, level.getBlockState(pos)) != null;
    }

    /** The blocks of a farm never break, whatever is in hand and also while sneaking. Crops do. */
    public static boolean onBlockBreak(Level level, Player player, BlockPos pos, BlockState state, BlockEntity be) {
        FarmRecord rec = farmAt(level, pos, state);
        if (rec == null) {
            return true;
        }
        if (player instanceof ServerPlayer sp) {
            sp.sendOverlayMessage(Component.literal("Part of " + rec.blueprint().displayName
                    + ". To pack it up, sneak and hit it twice with an empty hand.").withStyle(ChatFormatting.YELLOW));
        }
        return false;
    }

    /**
     * Sneaking and hitting a farm twice with an empty hand packs it up. No tool does that, because sneaking with a
     * tool already means something else in mods like Vein Miner.
     */
    public static InteractionResult onHit(Player player, Level level, InteractionHand hand, BlockPos pos, Direction side) {
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl) || sp.isSpectator() || !sp.isShiftKeyDown()
                || !sp.getMainHandItem().isEmpty() || !sp.isWithinBlockInteractionRange(pos, 1.0)) {
            return InteractionResult.PASS;
        }
        FarmRecord rec = farmAt(sl, pos, sl.getBlockState(pos));
        if (rec == null) {
            return InteractionResult.PASS;
        }
        if (!mayManage(sp, rec) || !sp.mayBuild()) {
            sp.sendOverlayMessage(Component.literal("This farm belongs to another player.").withStyle(ChatFormatting.RED));
            return InteractionResult.FAIL;
        }
        long now = sl.getGameTime();
        PackRequest first = PACK_REQUESTS.remove(sp.getUUID());
        if (first == null || first.farm() != rec || now - first.time() > PACK_CONFIRM_TICKS) {
            PACK_REQUESTS.put(sp.getUUID(), new PackRequest(rec, now));
            sp.sendOverlayMessage(Component.literal("Hit it again to pack up " + rec.blueprint().displayName + ".").withStyle(ChatFormatting.YELLOW));
            return InteractionResult.FAIL;
        }
        pickupFarm(sl, sp, rec, rec.blueprint());
        return InteractionResult.SUCCESS;
    }

    static void clearPlayer(UUID player) {
        PACK_REQUESTS.remove(player);
    }

    private static boolean isHarvestableBlock(FarmBlueprint bp, FarmRecord rec, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.WHEAT || b == Blocks.CARROTS || b == Blocks.POTATOES || b == Blocks.BEETROOTS || b == Blocks.SUGAR_CANE || b == Blocks.BAMBOO || b == Blocks.CACTUS
                || b == Blocks.KELP || b == Blocks.KELP_PLANT || b == Blocks.SWEET_BERRY_BUSH
                || b == Blocks.CAVE_VINES || b == Blocks.CAVE_VINES_PLANT || b == Blocks.COCOA
                || b == Blocks.NETHER_WART || b == Blocks.PUMPKIN || b == Blocks.MELON
                || b == Blocks.MOSS_BLOCK || b == Blocks.MOSS_CARPET || b == Blocks.SHORT_GRASS
                || b == Blocks.AZALEA || b == Blocks.FLOWERING_AZALEA) {
            return true;
        }
        if (FarmRegistry.get(bp.id) == bp) {
            return false; // in the current generators the mined blocks are not part of the layout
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
        if (!rec.released) refChunks(level, rec, -1);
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
                    if (ReplantBehavior.isMarker(st)) {
                        container.setItem(slot, ItemStack.EMPTY);
                        continue;
                    }
                    // Used shears count as the farm's own, but anything named or enchanted belongs to the player
                    boolean special = st.has(DataComponents.CUSTOM_NAME) || st.isEnchanted();
                    int skip = special ? 0 : starterRemaining.getOrDefault(st.getItem(), 0);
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

        // What is left over here was taken out by the player. The kit remembers it.
        Map<String, Integer> missing = new LinkedHashMap<>();
        starterRemaining.forEach((item, n) -> {
            if (n > 0) missing.put(KitContents.key(item), n);
        });

        // 4. Remove the starter mobs and note which animals and minecarts are gone
        int beesAtHome = 0;
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            if (level.getBlockEntity(bp.transformPos(origin, e.x(), e.y(), e.z(), facing)) instanceof BeehiveBlockEntity hive) {
                beesAtHome += hive.getOccupantCount();
            }
        }
        for (int i = 0; i < rec.entityUuids.size(); i++) {
            String id = rec.entityUuids.get(i);
            Entity ent = null;
            try {
                ent = id.isEmpty() ? null : level.getEntity(UUID.fromString(id));
            } catch (IllegalArgumentException ignored) {
                // not a mob id, treated as missing
            }
            if (ent != null) {
                if (ent instanceof Container cart) {
                    for (int slot = 0; slot < cart.getContainerSize(); slot++) {
                        ItemStack st = cart.removeItemNoUpdate(slot);
                        if (!st.isEmpty()) rescuedLoot.add(st);
                    }
                }
                ent.discard();
                continue;
            }
            if (i >= bp.entities.size()) continue;
            EntityType<?> type = bp.entities.get(i).type();
            if (type == EntityTypes.BEE && beesAtHome-- > 0) continue;
            if (type == EntityTypes.HOPPER_MINECART || FARM_ANIMALS.contains(type)) missing.merge(KitContents.key(type), 1, Integer::sum);
        }
        // The farm's own offspring, monsters and golems go with it. Named or leashed animals stay.
        int rW = rec.rotatedSizeX();
        int rD = rec.rotatedSizeZ();
        Set<EntityType<?>> kinds = new HashSet<>();
        for (FarmBlueprint.EntitySpawn es : bp.entities) {
            if (FARM_ANIMALS.contains(es.type())) kinds.add(es.type());
        }
        boolean monsters = bp.spawns != null || "mob_grinder".equals(bp.id) || "creeper_gunpowder".equals(bp.id);
        for (Mob m : level.getEntitiesOfClass(Mob.class, rec.box(), Entity::isAlive)) {
            boolean own = kinds.contains(m.getType()) && !m.hasCustomName() && !m.isLeashed();
            if (own || (monsters && m instanceof Monster) || (bp.golemGround >= 0 && m.getType() == EntityTypes.IRON_GOLEM)) m.discard();
        }

        // 5. Clear rails, then Pass 1 (fluids, redstone, attachments), then Pass 0 (solid structure) cleanly
        for (int pass = FarmBlueprint.PASS_EXACT; pass >= 0; pass--) {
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
            ItemStack kit = new ItemStack(kitItem, 1);
            KitContents.setMissing(kit, missing);
            giveOrDrop(player, kit);
        }
        for (ItemStack loot : rescuedLoot) {
            giveOrDrop(player, loot);
        }
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();

        level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.9F, 1.0F);
        level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1.0, player.getZ(), 18, 0.6, 0.6, 0.6, 0.04);
        for (Bee bee : level.getEntitiesOfClass(Bee.class, rec.box().inflate(2), b -> b.isAlive() && !b.hasCustomName() && kinds.contains(EntityTypes.BEE))) bee.discard();
        String extra = (rescuedLoot.isEmpty() ? "" : " + saved stored items") + (missing.isEmpty() ? "" : " (some parts are missing, see the kit)");
        player.sendOverlayMessage(Component.literal("Packed up " + bp.displayName + "!" + extra).withStyle(ChatFormatting.GREEN));
    }

    static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        ServerLevel level = player.level();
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
        long now = level.getGameTime();
        boolean removedAny = false;
        for (int i = ACTIVE_FARMS.size() - 1; i >= 0; i--) {
            FarmRecord rec = ACTIVE_FARMS.get(i);
            if (!dim.equals(rec.dimension)) continue;
            long time = now + Math.floorMod(rec.x * 31L + rec.z * 17L + rec.y, 200L); // farms take turns
            boolean check = time % 200 == 0;
            if (time % 5 != 0) continue; // every job runs at a multiple of 5 ticks
            FarmBlueprint bp = rec.blueprint();
            if (bp == null || !level.isLoaded(rec.origin())) continue;
            if (check && isGone(level, rec, bp)) {
                indexFarm(rec, false);
                if (!rec.released) refChunks(level, rec, -1);
                ACTIVE_FARMS.remove(i);
                removedAny = true;
                continue;
            }
            if (rec.released) continue;
            FarmWork.tick(level, bp, rec.origin(), rec.frontFacing(), rec.box(), time);
            if (time % 40 == 0 && FarmRegistry.get(rec.farmId) != bp) tickOldMobFarm(level, bp, rec);
        }
        if (removedAny) {
            save(activeServer != null ? activeServer : level.getServer());
        }
    }

    /** True once three solid blocks spread over the layout are all gone: somebody blew the farm up or cleared it. */
    private static boolean isGone(ServerLevel level, FarmRecord rec, FarmBlueprint bp) {
        for (int part = 0; part < 3; part++) {
            FarmBlueprint.BlockEntry e = bp.solid.get((bp.solid.size() - 1) * part / 2);
            BlockPos pos = bp.transformPos(rec.origin(), e.x(), e.y(), e.z(), rec.frontFacing());
            if (!level.isLoaded(pos) || !level.getBlockState(pos).isAir()) return false;
        }
        return true;
    }

    /** Mob grinders and creeper farms from before 1.4.0 keep their old spawner. */
    private static void tickOldMobFarm(ServerLevel level, FarmBlueprint bp, FarmRecord rec) {
        if (!"mob_grinder".equals(rec.farmId) && !"creeper_gunpowder".equals(rec.farmId)) return;
        if (level.getDifficulty() == Difficulty.PEACEFUL || !Boolean.TRUE.equals(level.getGameRules().get(GameRules.SPAWN_MOBS))) return;
        Vec3 c = rec.box().getCenter();
        boolean inVanillaZone = level.hasNearbyAlivePlayer(c.x, c.y, c.z, 128.0) && !level.hasNearbyAlivePlayer(c.x, c.y, c.z, 24.0);
        if (!inVanillaZone) tickRemoteDarkroom(level, bp, rec);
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

    static EntityType<? extends Mob> pickMobGrinderType(ServerLevel level) {
        int roll = level.getRandom().nextInt(100);
        if (roll < 35) return EntityTypes.ZOMBIE;
        if (roll < 65) return EntityTypes.SKELETON;
        if (roll < 90) return EntityTypes.CREEPER;
        return EntityTypes.SPIDER;
    }

    public static int listChunks(ServerPlayer player) {
        Set<Long> chunks = new HashSet<>();
        List<String> lines = new ArrayList<>();
        for (FarmRecord rec : ACTIVE_FARMS) {
            if (!mayManage(player, rec)) continue;
            FarmBlueprint bp = FarmRegistry.get(rec.farmId);
            if (!rec.released) {
                for (int cx = rec.x >> 4; cx <= (rec.x + rec.rotatedSizeX() - 1) >> 4; cx++) {
                    for (int cz = rec.z >> 4; cz <= (rec.z + rec.rotatedSizeZ() - 1) >> 4; cz++) chunks.add(ChunkPos.pack(cx, cz) * 31 + rec.dimension.hashCode());
                }
            }
            lines.add(" - " + (bp != null ? bp.displayName : rec.farmId) + " @ (" + rec.x + "," + rec.y + "," + rec.z + ") in " + rec.dimension
                    + (rec.released ? " (only runs near a player)" : ""));
        }
        if (lines.isEmpty()) {
            player.sendSystemMessage(Component.literal("You have no instant farms in this world.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        player.sendSystemMessage(Component.literal("Your Instant Farms: " + lines.size() + " (" + chunks.size() + " chunks kept loaded):").withStyle(ChatFormatting.AQUA));
        for (String line : lines) player.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GRAY));
        return lines.size();
    }

    /** Switches chunk loading off or on for the player's own farms (all farms for operators). The farms stay protected. */
    public static int setLoading(ServerPlayer player, boolean on) {
        MinecraftServer server = player.level().getServer();
        int count = 0;
        for (FarmRecord rec : ACTIVE_FARMS) {
            if (rec.released != on || !mayManage(player, rec)) continue;
            ServerLevel lvl = server.getLevel(rec.dimensionKey());
            if (lvl == null) continue;
            refChunks(lvl, rec, on ? +1 : -1);
            rec.released = !on;
            count++;
        }
        save(server);
        player.sendSystemMessage(Component.literal(on
                ? count + " farm(s) run without you nearby again."
                : count + " farm(s) now only run while a player is near. /instantfarms load_chunks turns it back on.").withStyle(ChatFormatting.GREEN));
        return count;
    }
}
