package com.veinminer;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shared client &amp; server mining shape engine supporting built-in shapes (Shapeless Ore Vein,
 * Horizontal Plane 2D flood, Face Plane 2D flood, 3x3 Flat, 1x2 / 2x2 / 3x3 Tunnels, Stairs Up / Down,
 * 3x3x3 Cube) and user-designed custom 7x7x8 3D grid patterns with zero-allocation transforms.
 */
public final class MiningShape {
    public static final String SHAPELESS = "shapeless";
    public static final String FLAT_HORIZONTAL = "flat_horizontal";
    public static final String FLAT_LAYER = "flat_layer";
    public static final String FACE_3X3 = "3x3_face";
    public static final String TUNNEL_1X2 = "1x2_tunnel";
    public static final String TUNNEL_2X2 = "2x2_tunnel";
    public static final String TUNNEL_3X3 = "3x3_tunnel";
    public static final String STAIRS_UP = "stairs_up";
    public static final String STAIRS_DOWN = "stairs_down";
    public static final String CUBE_3X3X3 = "3x3x3_cube";

    public static final int GRID_RADIUS = 3; // 7x7 grid: right/up in [-3..+3]
    public static final int MAX_CUSTOM_DEPTH = 8; // 8 depth layers: forward in [0..7]
    public static final int MIN_TUNNEL_DEPTH = 1;
    public static final int MAX_TUNNEL_DEPTH = 16;

    // 2D plane-flood L1 bitset (65x65 = 4225 bits = 67 longs -> ~536 bytes per thread, dirty-word reset)
    private static final int PLANE_RADIUS = 32;
    private static final int PLANE_DIM = PLANE_RADIUS * 2 + 1; // 65
    private static final int PLANE_WORDS = ((PLANE_DIM * PLANE_DIM) >> 6) + 1; // 67
    private static final int PLANE_CENTER = PLANE_RADIUS + PLANE_RADIUS * PLANE_DIM;
    private static final ThreadLocal<long[]> PLANE_VISITED = ThreadLocal.withInitial(() -> new long[PLANE_WORDS]);
    private static final ThreadLocal<int[]> PLANE_DIRTY = ThreadLocal.withInitial(() -> new int[PLANE_WORDS]);
    private static final ThreadLocal<int[]> PLANE_QUEUE_U = ThreadLocal.withInitial(() -> new int[1024]);
    private static final ThreadLocal<int[]> PLANE_QUEUE_V = ThreadLocal.withInitial(() -> new int[1024]);
    private static final int[] PLANE_DU = {-1, 1, 0, 0, -1, -1, 1, 1};
    private static final int[] PLANE_DV = {0, 0, -1, 1, -1, 1, -1, 1};

    public record BuiltInInfo(String id, String displayName, String subtitle, boolean usesTunnelDepth, boolean horizontalOnly) {}

    public static final List<BuiltInInfo> BUILT_INS = List.of(
            new BuiltInInfo(SHAPELESS, "Ore Vein (Shapeless)", "Connected ore vein (+ linked groups)", false, false),
            new BuiltInInfo(FLAT_HORIZONTAL, "Horizontal Plane", "2D flood-fill matching blocks at same Y", false, false),
            new BuiltInInfo(FLAT_LAYER, "Face Plane (2D)", "2D flood-fill matching blocks along hit face", false, false),
            new BuiltInInfo(FACE_3X3, "3x3 Flat Slice", "3x3 plane on the hit block face", false, false),
            new BuiltInInfo(TUNNEL_1X2, "1x2 Tunnel", "1-wide x 2-tall hallway forward", true, true),
            new BuiltInInfo(TUNNEL_2X2, "2x2 Tunnel", "2x2 tunnel extending forward", true, true),
            new BuiltInInfo(TUNNEL_3X3, "3x3 Tunnel", "3x3 wide tunnel extending forward", true, true),
            new BuiltInInfo(STAIRS_UP, "Stairs Up", "Walkable ascending staircase with headroom", true, true),
            new BuiltInInfo(STAIRS_DOWN, "Stairs Down", "Walkable descending staircase with headroom", true, true),
            new BuiltInInfo(CUBE_3X3X3, "3x3x3 Cube", "3x3x3 room carved inward from face", false, false)
    );

    private static final ThreadLocal<BlockPos.MutableBlockPos> SHAPED_MUTABLE =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    private MiningShape() {
    }

    public static boolean isPlaneFloodShape(String shapeId) {
        return FLAT_HORIZONTAL.equals(shapeId) || FLAT_LAYER.equals(shapeId);
    }

    /** Zero-allocation count of blocks in {@code shapeId} (used by GUI cards & summaries). */
    public static int countShapeBlocks(VeinMinerConfig config, String shapeId, int tunnelDepth) {
        int depth = VeinMinerConfig.clamp(tunnelDepth, MIN_TUNNEL_DEPTH, MAX_TUNNEL_DEPTH);
        if (isShapeless(shapeId)) return 1;
        return switch (shapeId) {
            case FLAT_HORIZONTAL, FLAT_LAYER -> config.maxVeinSize;
            case FACE_3X3 -> 9;
            case TUNNEL_1X2 -> depth * 2;
            case TUNNEL_2X2 -> depth * 4;
            case TUNNEL_3X3 -> depth * 9;
            case STAIRS_UP, STAIRS_DOWN -> depth * 3;
            case CUBE_3X3X3 -> 27;
            default -> {
                VeinMinerConfig.CustomPattern custom = config.findCustomPattern(shapeId);
                if (custom == null) yield 1;
                yield 1 + (getCustomFlatOffsets(custom).length / 3);
            }
        };
    }

    /**
     * Returns a cached, deduplicated flat primitive {@code [r0, u0, f0, ...]} array for {@code custom}
     * excluding origin {@code (0,0,0)}. Zero heap allocations on steady previews and mining!
     */
    public static int[] getCustomFlatOffsets(VeinMinerConfig.CustomPattern custom) {
        int[] cached = custom.flatExpandedOffsets;
        if (cached != null) return cached;

        if (custom.offsets == null || custom.offsets.isEmpty()) {
            int[] empty = new int[0];
            custom.flatExpandedOffsets = empty;
            return empty;
        }

        int rep = VeinMinerConfig.clamp(custom.repeatDepth, 1, MAX_TUNNEL_DEPTH);
        int maxLayer = 0;
        for (int i = 0; i < custom.offsets.size(); i++) {
            int[] off = custom.offsets.get(i);
            if (off != null && off.length == 3 && off[2] > maxLayer) {
                maxLayer = off[2];
            }
        }
        int stride = maxLayer + 1;
        int rawCap = custom.offsets.size() * rep;
        int[] buf = new int[rawCap * 3];
        LongOpenHashSet seen = new LongOpenHashSet(rawCap + 2);
        seen.add(BlockPos.asLong(0, 0, 0));
        int out = 0;
        for (int copy = 0; copy < rep; copy++) {
            int fShift = copy * stride;
            for (int i = 0; i < custom.offsets.size(); i++) {
                int[] off = custom.offsets.get(i);
                if (off == null || off.length != 3) continue;
                int r = off[0];
                int u = off[1];
                int f = off[2] + fShift;
                if (seen.add(BlockPos.asLong(r, u, f))) {
                    buf[out++] = r;
                    buf[out++] = u;
                    buf[out++] = f;
                }
            }
        }
        int[] flat = (out == buf.length) ? buf : Arrays.copyOf(buf, out);
        custom.flatExpandedOffsets = flat;
        return flat;
    }

    public static boolean isShapeless(String shapeId) {
        return shapeId == null || shapeId.isEmpty() || SHAPELESS.equals(shapeId);
    }

    public static BuiltInInfo getBuiltIn(String shapeId) {
        if (shapeId == null) return BUILT_INS.get(0);
        for (int i = 0; i < BUILT_INS.size(); i++) {
            BuiltInInfo info = BUILT_INS.get(i);
            if (info.id.equals(shapeId)) return info;
        }
        return null;
    }

    public static String getDisplayName(VeinMinerConfig config, String shapeId) {
        BuiltInInfo builtIn = getBuiltIn(shapeId);
        if (builtIn != null) return builtIn.displayName;
        VeinMinerConfig.CustomPattern custom = config.findCustomPattern(shapeId);
        if (custom != null) return custom.name;
        return BUILT_INS.get(0).displayName;
    }

    public static List<String> getAllShapeIds(VeinMinerConfig config) {
        List<String> ids = new ArrayList<>(BUILT_INS.size() + (config.customPatterns != null ? config.customPatterns.size() : 0));
        for (BuiltInInfo b : BUILT_INS) {
            ids.add(b.id);
        }
        if (config.customPatterns != null) {
            for (VeinMinerConfig.CustomPattern p : config.customPatterns) {
                if (p != null && p.id != null && !p.id.isEmpty()) {
                    ids.add(p.id);
                }
            }
        }
        return ids;
    }

    public static String nextShapeId(VeinMinerConfig config, String currentId, int delta) {
        List<String> all = getAllShapeIds(config);
        if (all.isEmpty()) return SHAPELESS;
        int idx = all.indexOf(currentId);
        if (idx < 0) idx = 0;
        int next = (idx + delta) % all.size();
        if (next < 0) next += all.size();
        return all.get(next);
    }

    /** Returns representative local [right, up, forward] offsets for a shape (used by 3D studio preview & cloning). */
    public static List<int[]> getLocalOffsets(VeinMinerConfig config, String shapeId, int tunnelDepth) {
        int depth = VeinMinerConfig.clamp(tunnelDepth, MIN_TUNNEL_DEPTH, MAX_TUNNEL_DEPTH);
        List<int[]> out = new ArrayList<>();
        if (isShapeless(shapeId)) {
            // Representative natural 3D ore cluster preview in the 3D studio
            out.add(new int[]{0, 0, 0});
            out.add(new int[]{1, 0, 0});
            out.add(new int[]{0, 1, 0});
            out.add(new int[]{1, 0, 1});
            out.add(new int[]{0, 0, 1});
            out.add(new int[]{-1, 1, 1});
            return out;
        }
        switch (shapeId) {
            case FLAT_HORIZONTAL -> {
                // Representative 5x5 horizontal floor disk in 3D studio (r in [-2..2], u=0, f in [0..4] centered at f=2)
                for (int r = -2; r <= 2; r++) {
                    for (int f = 0; f <= 4; f++) {
                        if (Math.abs(r) + Math.abs(f - 2) <= 3) {
                            out.add(new int[]{r, 0, f});
                        }
                    }
                }
            }
            case FLAT_LAYER -> {
                // Representative 5x5 vertical wall disk in 3D studio (r in [-2..2], u in [-2..2], f=0)
                for (int r = -2; r <= 2; r++) {
                    for (int u = -2; u <= 2; u++) {
                        if (Math.abs(r) + Math.abs(u) <= 3) {
                            out.add(new int[]{r, u, 0});
                        }
                    }
                }
            }
            case FACE_3X3 -> {
                for (int r = -1; r <= 1; r++) {
                    for (int u = -1; u <= 1; u++) {
                        out.add(new int[]{r, u, 0});
                    }
                }
            }
            case TUNNEL_1X2 -> {
                for (int f = 0; f < depth; f++) {
                    out.add(new int[]{0, 0, f});
                    out.add(new int[]{0, 1, f});
                }
            }
            case TUNNEL_2X2 -> {
                for (int f = 0; f < depth; f++) {
                    for (int r = 0; r <= 1; r++) {
                        for (int u = 0; u <= 1; u++) {
                            out.add(new int[]{r, u, f});
                        }
                    }
                }
            }
            case TUNNEL_3X3 -> {
                for (int f = 0; f < depth; f++) {
                    for (int r = -1; r <= 1; r++) {
                        for (int u = -1; u <= 1; u++) {
                            out.add(new int[]{r, u, f});
                        }
                    }
                }
            }
            case STAIRS_UP -> {
                for (int step = 0; step < depth; step++) {
                    out.add(new int[]{0, step, step});
                    out.add(new int[]{0, step + 1, step});
                    out.add(new int[]{0, step + 2, step});
                }
            }
            case STAIRS_DOWN -> {
                for (int step = 0; step < depth; step++) {
                    out.add(new int[]{0, -step, step});
                    out.add(new int[]{0, -step + 1, step});
                    out.add(new int[]{0, -step + 2, step});
                }
            }
            case CUBE_3X3X3 -> {
                for (int f = 0; f < 3; f++) {
                    for (int r = -1; r <= 1; r++) {
                        for (int u = -1; u <= 1; u++) {
                            out.add(new int[]{r, u, f});
                        }
                    }
                }
            }
            default -> {
                VeinMinerConfig.CustomPattern custom = config.findCustomPattern(shapeId);
                if (custom != null && custom.offsets != null && !custom.offsets.isEmpty()) {
                    int rep = VeinMinerConfig.clamp(custom.repeatDepth, 1, MAX_TUNNEL_DEPTH);
                    int maxLayer = 0;
                    for (int[] off : custom.offsets) {
                        if (off != null && off.length == 3 && off[2] > maxLayer) {
                            maxLayer = off[2];
                        }
                    }
                    int stride = maxLayer + 1;
                    for (int copy = 0; copy < rep; copy++) {
                        int fShift = copy * stride;
                        for (int[] off : custom.offsets) {
                            if (off != null && off.length == 3) {
                                out.add(new int[]{off[0], off[1], off[2] + fShift});
                            }
                        }
                    }
                } else {
                    out.add(new int[]{0, 0, 0});
                }
            }
        }
        return out;
    }

    /**
     * Exact ray-AABB slab intersection against the unit cube of {@code blockPos} to determine which
     * face the player is aiming at (0 world lookups, ~10 ns, works identically on server &amp; client).
     */
    public static Direction resolveHitFace(Player player, BlockPos pos) {
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle();
        double minX = pos.getX(), maxX = minX + 1.0;
        double minY = pos.getY(), maxY = minY + 1.0;
        double minZ = pos.getZ(), maxZ = minZ + 1.0;

        double tMin = -Double.MAX_VALUE;
        Direction hitFace = player.getDirection().getOpposite();

        if (Math.abs(dir.x) > 1.0E-7) {
            double invX = 1.0 / dir.x;
            double t1 = (minX - eye.x) * invX;
            double t2 = (maxX - eye.x) * invX;
            Direction f1 = Direction.WEST;
            if (t1 > t2) { double tmp = t1; t1 = t2; f1 = Direction.EAST; }
            if (t1 > tMin) { tMin = t1; hitFace = f1; }
        }
        if (Math.abs(dir.y) > 1.0E-7) {
            double invY = 1.0 / dir.y;
            double t1 = (minY - eye.y) * invY;
            double t2 = (maxY - eye.y) * invY;
            Direction f1 = Direction.DOWN;
            if (t1 > t2) { double tmp = t1; t1 = t2; f1 = Direction.UP; }
            if (t1 > tMin) { tMin = t1; hitFace = f1; }
        }
        if (Math.abs(dir.z) > 1.0E-7) {
            double invZ = 1.0 / dir.z;
            double t1 = (minZ - eye.z) * invZ;
            double t2 = (maxZ - eye.z) * invZ;
            Direction f1 = Direction.NORTH;
            if (t1 > t2) { double tmp = t1; t1 = t2; f1 = Direction.SOUTH; }
            if (t1 > tMin) { tMin = t1; hitFace = f1; }
        }
        return hitFace;
    }

    /** True if the player holds a digging tool eligible for Shaped Mining (Pickaxe, Shovel, Axe, Hoe, or modded multitool). */
    public static boolean hasShapedTool(Player player, BlockState originState) {
        if (player.isCreative()) return true;
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty() || !VeinMiningLogic.isValidDiggingTool(stack)) return false;
        if (originState.requiresCorrectToolForDrops() && !player.hasCorrectToolForDrops(originState)) {
            return false;
        }
        float reqSpeed = VeinMinerConfig.get().requiredDestroySpeed;
        return stack.getDestroySpeed(originState) > reqSpeed || !originState.requiresCorrectToolForDrops();
    }

    /** Safety check for each secondary block inside a shaped mining volume. */
    public static boolean canShapedMineBlock(
            Level level,
            Player player,
            BlockPos pos,
            BlockState state,
            Block originBlock,
            int originGroupId,
            boolean matchSameBlock,
            float maxAllowedHardness,
            float reqSpeed
    ) {
        if (state.isAir() || !state.getFluidState().isEmpty()) return false;
        if (state.hasBlockEntity()) return false;
        if (matchSameBlock) {
            Block b = state.getBlock();
            if (b != originBlock && (originGroupId <= 0 || VeinMiningLogic.getBlockGroupId(b) != originGroupId)) {
                return false;
            }
        }
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0F) return false; // Never break bedrock / unbreakable blocks
        if (player.isCreative()) return true;
        if (hardness > maxAllowedHardness) return false;
        if (state.requiresCorrectToolForDrops() && !player.hasCorrectToolForDrops(state)) return false;
        ItemStack tool = player.getMainHandItem();
        return tool.getDestroySpeed(state) > reqSpeed || hardness <= 0.6F;
    }

    /**
     * Zero-allocation shaped block collector: streams built-in shapes mathematically without offset lists,
     * handles 2D plane flood shapes via L1 bitset BFS, uses cached flat primitive {@code int[]} for custom
     * patterns, and enforces a zero-hardness guard so breaking torches/grass never carves surrounding rock.
     */
    public static int collectShapedBlocks(
            Level level,
            Player player,
            BlockPos origin,
            BlockState originState,
            Direction hitFace,
            VeinMinerConfig config,
            String shapeId,
            int tunnelDepth,
            int maxBlocks,
            long[] outPacked
    ) {
        int limit = Math.min(Math.max(1, maxBlocks), outPacked.length);
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();

        int count = 0;
        outPacked[count++] = origin.asLong();
        if (limit <= 1) return count;

        // 2D Plane Flood Shapes (Horizontal Plane / Face Plane) — match origin block/group + crop maturity
        if (isPlaneFloodShape(shapeId)) {
            return collectPlaneFloodBlocks(level, player, origin, originState, hitFace, config, shapeId, limit, outPacked);
        }

        // Zero-Hardness Geometric Guard: breaking a 0-hardness block (torch, flower, grass, rail, redstone)
        // never triggers a fixed 3x3 / tunnel / stair / cube / custom cutout into solid blocks.
        float rawOriginHardness = originState.getDestroySpeed(level, origin);
        if (rawOriginHardness <= 0.0F && !player.isCreative()) {
            return count;
        }

        BuiltInInfo builtIn = getBuiltIn(shapeId);
        boolean horizontalOnly = builtIn != null && builtIn.horizontalOnly;
        Direction playerHoriz = player.getDirection();

        // Compute orthonormal local basis vectors (forward, right, up)
        Direction forward;
        Direction up;
        Direction right;
        if (horizontalOnly || hitFace.getAxis().isHorizontal()) {
            forward = hitFace.getAxis().isHorizontal() ? hitFace.getOpposite() : playerHoriz;
            up = Direction.UP;
            right = forward.getClockWise();
        } else {
            forward = hitFace.getOpposite(); // DOWN into floor, UP into ceiling
            up = playerHoriz;
            right = playerHoriz.getClockWise();
        }

        int fx = forward.getStepX(), fy = forward.getStepY(), fz = forward.getStepZ();
        int rx = right.getStepX(), ry = right.getStepY(), rz = right.getStepZ();
        int ux = up.getStepX(), uy = up.getStepY(), uz = up.getStepZ();

        float originHardness = Math.max(0.0F, rawOriginHardness);
        float maxAllowedHardness = Math.max(originHardness * 3.0F, 6.0F);
        float reqSpeed = config.requiredDestroySpeed;
        boolean matchSame = config.shapeMatchSameBlock;
        Block originBlock = originState.getBlock();
        int originGroupId = matchSame ? VeinMiningLogic.getBlockGroupId(originBlock) : 0;
        int depth = VeinMinerConfig.clamp(tunnelDepth, MIN_TUNNEL_DEPTH, MAX_TUNNEL_DEPTH);

        BlockPos.MutableBlockPos mutable = SHAPED_MUTABLE.get();
        int minY = level.getMinY();
        int maxY = level.getMaxY();

        // 1-slot chunk cache (tunnels & cubes typically span 1..2 chunks)
        int cachedCX = ox >> 4;
        int cachedCZ = oz >> 4;
        LevelChunk cachedChunk = level.getChunkSource().getChunkNow(cachedCX, cachedCZ);

        if (builtIn != null) {
            switch (shapeId) {
                case FACE_3X3 -> {
                    for (int r = -1; r <= 1 && count < limit; r++) {
                        for (int u = -1; u <= 1 && count < limit; u++) {
                            if (r == 0 && u == 0) continue;
                            int wx = ox + r * rx + u * ux;
                            int wy = oy + r * ry + u * uy;
                            int wz = oz + r * rz + u * uz;
                            if (wy < minY || wy >= maxY) continue;
                            int cx = wx >> 4, cz = wz >> 4;
                            if (cx != cachedCX || cz != cachedCZ) {
                                cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                                cachedCX = cx; cachedCZ = cz;
                            }
                            mutable.set(wx, wy, wz);
                            BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
                            if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                                outPacked[count++] = BlockPos.asLong(wx, wy, wz);
                            }
                        }
                    }
                }
                case TUNNEL_1X2 -> {
                    for (int f = 0; f < depth && count < limit; f++) {
                        for (int u = 0; u <= 1 && count < limit; u++) {
                            if (f == 0 && u == 0) continue;
                            int wx = ox + u * ux + f * fx;
                            int wy = oy + u * uy + f * fy;
                            int wz = oz + u * uz + f * fz;
                            if (wy < minY || wy >= maxY) continue;
                            int cx = wx >> 4, cz = wz >> 4;
                            if (cx != cachedCX || cz != cachedCZ) {
                                cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                                cachedCX = cx; cachedCZ = cz;
                            }
                            mutable.set(wx, wy, wz);
                            BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
                            if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                                outPacked[count++] = BlockPos.asLong(wx, wy, wz);
                            }
                        }
                    }
                }
                case TUNNEL_2X2 -> {
                    for (int f = 0; f < depth && count < limit; f++) {
                        for (int r = 0; r <= 1 && count < limit; r++) {
                            for (int u = 0; u <= 1 && count < limit; u++) {
                                if (f == 0 && r == 0 && u == 0) continue;
                                int wx = ox + r * rx + u * ux + f * fx;
                                int wy = oy + r * ry + u * uy + f * fy;
                                int wz = oz + r * rz + u * uz + f * fz;
                                if (wy < minY || wy >= maxY) continue;
                                int cx = wx >> 4, cz = wz >> 4;
                                if (cx != cachedCX || cz != cachedCZ) {
                                    cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                                    cachedCX = cx; cachedCZ = cz;
                                }
                                mutable.set(wx, wy, wz);
                                BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
                                if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                                    outPacked[count++] = BlockPos.asLong(wx, wy, wz);
                                }
                            }
                        }
                    }
                }
                case TUNNEL_3X3 -> {
                    for (int f = 0; f < depth && count < limit; f++) {
                        for (int r = -1; r <= 1 && count < limit; r++) {
                            for (int u = -1; u <= 1 && count < limit; u++) {
                                if (f == 0 && r == 0 && u == 0) continue;
                                int wx = ox + r * rx + u * ux + f * fx;
                                int wy = oy + r * ry + u * uy + f * fy;
                                int wz = oz + r * rz + u * uz + f * fz;
                                if (wy < minY || wy >= maxY) continue;
                                int cx = wx >> 4, cz = wz >> 4;
                                if (cx != cachedCX || cz != cachedCZ) {
                                    cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                                    cachedCX = cx; cachedCZ = cz;
                                }
                                mutable.set(wx, wy, wz);
                                BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
                                if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                                    outPacked[count++] = BlockPos.asLong(wx, wy, wz);
                                }
                            }
                        }
                    }
                }
                case STAIRS_UP, STAIRS_DOWN -> {
                    int yDir = STAIRS_UP.equals(shapeId) ? 1 : -1;
                    for (int step = 0; step < depth && count < limit; step++) {
                        int baseU = step * yDir;
                        for (int h = 0; h < 3 && count < limit; h++) {
                            int u = baseU + h;
                            if (step == 0 && u == 0) continue;
                            int wx = ox + u * ux + step * fx;
                            int wy = oy + u * uy + step * fy;
                            int wz = oz + u * uz + step * fz;
                            if (wy < minY || wy >= maxY) continue;
                            int cx = wx >> 4, cz = wz >> 4;
                            if (cx != cachedCX || cz != cachedCZ) {
                                cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                                cachedCX = cx; cachedCZ = cz;
                            }
                            mutable.set(wx, wy, wz);
                            BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
                            if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                                outPacked[count++] = BlockPos.asLong(wx, wy, wz);
                            }
                        }
                    }
                }
                case CUBE_3X3X3 -> {
                    for (int f = 0; f < 3 && count < limit; f++) {
                        for (int r = -1; r <= 1 && count < limit; r++) {
                            for (int u = -1; u <= 1 && count < limit; u++) {
                                if (f == 0 && r == 0 && u == 0) continue;
                                int wx = ox + r * rx + u * ux + f * fx;
                                int wy = oy + r * ry + u * uy + f * fy;
                                int wz = oz + r * rz + u * uz + f * fz;
                                if (wy < minY || wy >= maxY) continue;
                                int cx = wx >> 4, cz = wz >> 4;
                                if (cx != cachedCX || cz != cachedCZ) {
                                    cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                                    cachedCX = cx; cachedCZ = cz;
                                }
                                mutable.set(wx, wy, wz);
                                BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
                                if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                                    outPacked[count++] = BlockPos.asLong(wx, wy, wz);
                                }
                            }
                        }
                    }
                }
                default -> {}
            }
            return count;
        }

        // Custom pattern path: pre-flattened deduplicated primitive int[] (zero allocations!)
        VeinMinerConfig.CustomPattern custom = config.findCustomPattern(shapeId);
        if (custom == null) return count;
        int[] flat = getCustomFlatOffsets(custom);
        for (int i = 0; i < flat.length && count < limit; i += 3) {
            int r = flat[i];
            int u = flat[i + 1];
            int f = flat[i + 2];
            int wx = ox + r * rx + u * ux + f * fx;
            int wy = oy + r * ry + u * uy + f * fy;
            int wz = oz + r * rz + u * uz + f * fz;
            if (wy < minY || wy >= maxY) continue;
            int cx = wx >> 4, cz = wz >> 4;
            if (cx != cachedCX || cz != cachedCZ) {
                cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                cachedCX = cx; cachedCZ = cz;
            }
            mutable.set(wx, wy, wz);
            BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mutable) : level.getBlockState(mutable);
            if (canShapedMineBlock(level, player, mutable, st, originBlock, originGroupId, matchSame, maxAllowedHardness, reqSpeed)) {
                outPacked[count++] = BlockPos.asLong(wx, wy, wz);
            }
        }
        return count;
    }

    /**
     * L1-resident 65x65 2D bitset BFS flood-filling matching blocks (plus linked groups &amp; crop maturity)
     * either on the horizontal XZ plane ({@link #FLAT_HORIZONTAL}) or on the tangent plane of the hit face
     * ({@link #FLAT_LAYER}). Zero heap allocations!
     */
    private static int collectPlaneFloodBlocks(
            Level level,
            Player player,
            BlockPos origin,
            BlockState originState,
            Direction hitFace,
            VeinMinerConfig config,
            String shapeId,
            int limit,
            long[] outPacked
    ) {
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();

        int u1x, u1y, u1z;
        int v1x, v1y, v1z;
        if (FLAT_HORIZONTAL.equals(shapeId) || hitFace.getAxis() == Direction.Axis.Y) {
            u1x = 1; u1y = 0; u1z = 0;
            v1x = 0; v1y = 0; v1z = 1;
        } else if (hitFace.getAxis() == Direction.Axis.X) {
            u1x = 0; u1y = 1; u1z = 0;
            v1x = 0; v1y = 0; v1z = 1;
        } else {
            u1x = 1; u1y = 0; u1z = 0;
            v1x = 0; v1y = 1; v1z = 0;
        }

        Block originBlock = originState.getBlock();
        int originGroupId = VeinMiningLogic.getBlockGroupId(originBlock);
        int cropFilter = config.distinguishGrownCrops ? VeinMiningLogic.getCropMaturityFilter(originState) : 0;

        long[] visited = PLANE_VISITED.get();
        int[] dirty = PLANE_DIRTY.get();
        int[] qu = PLANE_QUEUE_U.get();
        int[] qv = PLANE_QUEUE_V.get();
        if (qu.length < limit) {
            qu = new int[limit];
            qv = new int[limit];
            PLANE_QUEUE_U.set(qu);
            PLANE_QUEUE_V.set(qv);
        }

        int dirtyCount = 0;
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        BlockPos.MutableBlockPos mut = SHAPED_MUTABLE.get();
        int cachedCX = ox >> 4;
        int cachedCZ = oz >> 4;
        LevelChunk cachedChunk = level.getChunkSource().getChunkNow(cachedCX, cachedCZ);

        try {
            int centerWord = PLANE_CENTER >> 6;
            visited[centerWord] = 1L << PLANE_CENTER;
            dirty[dirtyCount++] = centerWord;

            int head = 0;
            int tail = 1;
            qu[0] = 0;
            qv[0] = 0;
            // outPacked[0] already holds origin.asLong()

            while (head < tail && tail < limit) {
                int cu = qu[head];
                int cv = qv[head];
                head++;

                for (int d = 0; d < 8; d++) {
                    int nu = cu + PLANE_DU[d];
                    int nv = cv + PLANE_DV[d];
                    int bu = nu + PLANE_RADIUS;
                    int bv = nv + PLANE_RADIUS;
                    if (bu < 0 || bu >= PLANE_DIM || bv < 0 || bv >= PLANE_DIM) continue;

                    int bit = bu + bv * PLANE_DIM;
                    int word = bit >> 6;
                    long mask = 1L << bit;
                    long prev = visited[word];
                    if ((prev & mask) != 0L) continue;
                    if (prev == 0L) dirty[dirtyCount++] = word;
                    visited[word] = prev | mask;

                    int wx = ox + nu * u1x + nv * v1x;
                    int wy = oy + nu * u1y + nv * v1y;
                    int wz = oz + nu * u1z + nv * v1z;
                    if (wy < minY || wy >= maxY) continue;

                    int cx = wx >> 4;
                    int cz = wz >> 4;
                    if (cx != cachedCX || cz != cachedCZ) {
                        cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                        cachedCX = cx;
                        cachedCZ = cz;
                    }
                    mut.set(wx, wy, wz);
                    BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mut) : level.getBlockState(mut);
                    if (st.isAir() || !st.getFluidState().isEmpty() || st.hasBlockEntity()) continue;
                    Block b = st.getBlock();
                    if (b != originBlock && (originGroupId <= 0 || VeinMiningLogic.getBlockGroupId(b) != originGroupId)) {
                        continue;
                    }
                    if (cropFilter != 0 && !VeinMiningLogic.matchesCropMaturity(st, cropFilter)) {
                        continue;
                    }
                    if (!player.isCreative()) {
                        float h = st.getDestroySpeed(level, mut);
                        if (h < 0.0F) continue;
                        if (st.requiresCorrectToolForDrops() && !player.hasCorrectToolForDrops(st)) continue;
                    }
                    qu[tail] = nu;
                    qv[tail] = nv;
                    outPacked[tail++] = BlockPos.asLong(wx, wy, wz);
                    if (tail >= limit) break;
                }
            }
            return tail;
        } finally {
            for (int i = 0; i < dirtyCount; i++) {
                visited[dirty[i]] = 0L;
            }
        }
    }
}
