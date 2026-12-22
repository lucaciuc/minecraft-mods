package com.veinminer;

import com.veinminer.network.OreAwarenessPayload;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

public class OreAwarenessLogic {

    private static class WarnedTracker {
        ResourceKey<Level> dimension;
        final LongOpenHashSet positions = new LongOpenHashSet();
        int lastScanX = Integer.MIN_VALUE;
        int lastScanY = Integer.MIN_VALUE;
        int lastScanZ = Integer.MIN_VALUE;
        int lastYawBucket = Integer.MIN_VALUE;
        int lastPitchBucket = Integer.MIN_VALUE;
        int lastRadius = -1;

        WarnedTracker(ResourceKey<Level> dimension) {
            this.dimension = dimension;
        }

        void resetScanCache() {
            this.lastScanX = Integer.MIN_VALUE;
            this.lastRadius = -1;
        }
    }

    /** Reusable zero-allocation context for single-pass chunk-cached line-of-sight traversal. */
    private static final class RayProbe {
        ServerLevel level;
        LevelChunk cachedChunk;
        int cachedCX = Integer.MIN_VALUE;
        int cachedCZ = Integer.MIN_VALUE;
        Vec3 from;
        Vec3 to;
        int targetX;
        int targetY;
        int targetZ;
        CollisionContext collisionContext;

        void begin(ServerLevel level, Vec3 from, Vec3 to, int tx, int ty, int tz, CollisionContext ctx) {
            this.level = level;
            this.cachedChunk = null;
            this.cachedCX = Integer.MIN_VALUE;
            this.cachedCZ = Integer.MIN_VALUE;
            this.from = from;
            this.to = to;
            this.targetX = tx;
            this.targetY = ty;
            this.targetZ = tz;
            this.collisionContext = ctx;
        }

        void end() {
            this.level = null;
            this.cachedChunk = null;
            this.from = null;
            this.to = null;
            this.collisionContext = null;
        }

        BlockState getBlockState(BlockPos pos) {
            int cx = pos.getX() >> 4;
            int cz = pos.getZ() >> 4;
            if (cx != this.cachedCX || cz != this.cachedCZ) {
                this.cachedChunk = this.level.getChunkSource().getChunkNow(cx, cz);
                this.cachedCX = cx;
                this.cachedCZ = cz;
            }
            return this.cachedChunk != null
                    ? this.cachedChunk.getBlockState(pos)
                    : this.level.getBlockState(pos);
        }
    }

    private static final BiFunction<RayProbe, BlockPos, Boolean> RAY_STEP = (probe, bPos) -> {
        if (bPos.getX() == probe.targetX && bPos.getY() == probe.targetY && bPos.getZ() == probe.targetZ) {
            return Boolean.TRUE;
        }
        BlockState state = probe.getBlockState(bPos);
        // Fast air check first (~80% of cave ray steps) before fluid/collision checks
        if (state.isAir()) {
            return null;
        }
        if (state.getFluidState().is(FluidTags.LAVA)) {
            return Boolean.FALSE;
        }
        // Full opaque solid cubes along the DDA path always block line-of-sight (avoids VoxelShape.clip & BlockHitResult allocation)
        if (state.isCollisionShapeFullBlock(probe.level, bPos)) {
            return Boolean.FALSE;
        }
        VoxelShape shape = state.getCollisionShape(probe.level, bPos, probe.collisionContext);
        if (!shape.isEmpty() && shape.clip(probe.from, probe.to, bPos) != null) {
            return Boolean.FALSE;
        }
        return null;
    };

    private static final Function<RayProbe, Boolean> RAY_MISS = probe -> Boolean.TRUE;

    // Server-thread-only maps & reusable primitive candidate buffers (zero boxing, zero per-scan allocations)
    private static final Map<UUID, WarnedTracker> WARNED_ORES = new HashMap<>();
    private static final Object2LongOpenHashMap<UUID> COOLDOWNS = new Object2LongOpenHashMap<>();
    private static final LongArrayList SCAN_BUFFER = new LongArrayList(64);
    private static long[] CANDIDATE_POS = new long[64];
    private static double[] CANDIDATE_SCORE = new double[64];
    private static final BlockPos.MutableBlockPos PRUNE_MUTABLE = new BlockPos.MutableBlockPos();
    private static final RayProbe RAY_PROBE = new RayProbe();

    static {
        COOLDOWNS.defaultReturnValue(-40L);
    }

    public static void resetRuntimeState() {
        WARNED_ORES.clear();
        COOLDOWNS.clear();
        SCAN_BUFFER.clear();
    }

    /**
     * Single-pass chunk-cached line-of-sight check combining solid block collision clipping
     * and opaque lava occlusion. Water remains transparent.
     */
    private static boolean hasClearLineOfSight(
            ServerLevel level,
            Vec3 from,
            Vec3 to,
            int targetX,
            int targetY,
            int targetZ,
            CollisionContext collisionContext
    ) {
        RAY_PROBE.begin(level, from, to, targetX, targetY, targetZ, collisionContext);
        try {
            Boolean clear = BlockGetter.traverseBlocks(from, to, RAY_PROBE, RAY_STEP, RAY_MISS);
            return Boolean.TRUE.equals(clear);
        } finally {
            RAY_PROBE.end();
        }
    }

    public static void initialize() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.getPlayer().getUUID();
            WARNED_ORES.remove(uuid);
            COOLDOWNS.removeLong(uuid);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!VeinMinerConfig.get().oreAwareness) return;

            long time = server.getTickCount();
            // Scanning every 5 ticks is indistinguishable in play and costs a fifth of scanning every tick.
            if (time % 5 != 0) return;

            int radius = VeinMinerConfig.clamp(
                    VeinMinerConfig.get().oreAwarenessRadius,
                    VeinMinerConfig.MIN_ORE_AWARENESS_RADIUS,
                    VeinMinerConfig.MAX_ORE_AWARENESS_RADIUS
            );
            long pruneDistSqr = (long) Math.max(32, radius * 2) * Math.max(32, radius * 2);

            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.isSpectator() || player.isCreative() || !player.isAlive()) continue;

                UUID uuid = player.getUUID();
                long lastTrigger = COOLDOWNS.getLong(uuid);
                if (time >= lastTrigger && time - lastTrigger < 40) { // 2 seconds cooldown between triggers
                    continue;
                }

                ServerLevel level = (ServerLevel) player.level();
                ResourceKey<Level> currentDim = level.dimension();
                WarnedTracker tracker = WARNED_ORES.computeIfAbsent(uuid, k -> new WarnedTracker(currentDim));
                if (!currentDim.equals(tracker.dimension)) {
                    tracker.positions.clear();
                    tracker.dimension = currentDim;
                    tracker.resetScanCache();
                }

                int px = player.getBlockX();
                int py = player.getBlockY();
                int pz = player.getBlockZ();
                // Stationary skip: if player hasn't moved block or turned head >2 deg since previous scan, 0% idle CPU!
                int yawBucket = (int) Math.floor(player.getYRot() * 0.5F);
                int pitchBucket = (int) Math.floor(player.getXRot() * 0.5F);
                if (px == tracker.lastScanX
                        && py == tracker.lastScanY
                        && pz == tracker.lastScanZ
                        && yawBucket == tracker.lastYawBucket
                        && pitchBucket == tracker.lastPitchBucket
                        && radius == tracker.lastRadius) {
                    continue;
                }
                tracker.lastScanX = px;
                tracker.lastScanY = py;
                tracker.lastScanZ = pz;
                tracker.lastYawBucket = yawBucket;
                tracker.lastPitchBucket = pitchBucket;
                tracker.lastRadius = radius;

                if (tracker.positions.size() > 64) {
                    LevelChunk pruneChunk = null;
                    int pruneCX = Integer.MIN_VALUE;
                    int pruneCZ = Integer.MIN_VALUE;
                    LongIterator it = tracker.positions.iterator();
                    while (it.hasNext()) {
                        long packed = it.nextLong();
                        int ox = BlockPos.getX(packed);
                        int oy = BlockPos.getY(packed);
                        int oz = BlockPos.getZ(packed);
                        long ddx = ox - px;
                        long ddy = oy - py;
                        long ddz = oz - pz;
                        if (ddx * ddx + ddy * ddy + ddz * ddz > pruneDistSqr) {
                            it.remove();
                            continue;
                        }
                        int cx = ox >> 4;
                        int cz = oz >> 4;
                        if (cx != pruneCX || cz != pruneCZ) {
                            pruneChunk = level.getChunkSource().getChunkNow(cx, cz);
                            pruneCX = cx;
                            pruneCZ = cz;
                        }
                        if (pruneChunk == null) {
                            it.remove();
                            continue;
                        }
                        PRUNE_MUTABLE.set(ox, oy, oz);
                        if (!OreScanner.isOre(pruneChunk.getBlockState(PRUNE_MUTABLE))) {
                            it.remove();
                        }
                    }
                }

                OreScanner.collectOresInRadius(level, px, py, pz, radius, SCAN_BUFFER);
                int count = SCAN_BUFFER.size();
                if (count == 0) continue;

                Vec3 look = player.getLookAngle();
                double lookX = look.x;
                double lookY = look.y;
                double lookZ = look.z;
                Vec3 eyePos = player.getEyePosition();
                double eyeX = eyePos.x;
                double eyeY = eyePos.y;
                double eyeZ = eyePos.z;

                // Pass 1: Score all non-warned, outside-60-degree-FOV candidates without doing a single raycast
                int candCount = 0;
                for (int i = 0; i < count; i++) {
                    long packed = SCAN_BUFFER.getLong(i);
                    if (tracker.positions.contains(packed)) continue;

                    int ox = BlockPos.getX(packed);
                    int oy = BlockPos.getY(packed);
                    int oz = BlockPos.getZ(packed);

                    double vx = (ox + 0.5) - eyeX;
                    double vy = (oy + 0.5) - eyeY;
                    double vz = (oz + 0.5) - eyeZ;
                    double distSqr = vx * vx + vy * vy + vz * vz;
                    if (distSqr < 1.0E-6) continue;

                    // Algebraic 60-degree FOV rejection BEFORE Math.sqrt: dot >= 0.5 iff rawDot > 0 && rawDot^2 >= 0.25 * distSqr
                    double rawDot = vx * lookX + vy * lookY + vz * lookZ;
                    if (rawDot > 0.0 && rawDot * rawDot >= 0.25 * distSqr) continue;

                    double distFactor = 100.0 / Math.max(1.0, distSqr);
                    double dotProduct = rawDot / Math.sqrt(distSqr);
                    double score = (1.0 - dotProduct) * distFactor;

                    if (candCount >= CANDIDATE_POS.length) {
                        int newCap = CANDIDATE_POS.length * 2;
                        CANDIDATE_POS = Arrays.copyOf(CANDIDATE_POS, newCap);
                        CANDIDATE_SCORE = Arrays.copyOf(CANDIDATE_SCORE, newCap);
                    }
                    CANDIDATE_POS[candCount] = packed;
                    CANDIDATE_SCORE[candCount] = score;
                    candCount++;
                }

                // Pass 2: Raycast strictly in descending score order — the FIRST visible ore is guaranteed global best!
                long bestPosLong = Long.MIN_VALUE;
                if (candCount > 0) {
                    CollisionContext collisionContext = CollisionContext.of(player);
                    int remaining = candCount;
                    while (remaining > 0) {
                        int maxIdx = 0;
                        double maxScore = CANDIDATE_SCORE[0];
                        for (int j = 1; j < remaining; j++) {
                            if (CANDIDATE_SCORE[j] > maxScore) {
                                maxScore = CANDIDATE_SCORE[j];
                                maxIdx = j;
                            }
                        }
                        long packed = CANDIDATE_POS[maxIdx];
                        remaining--;
                        CANDIDATE_POS[maxIdx] = CANDIDATE_POS[remaining];
                        CANDIDATE_SCORE[maxIdx] = CANDIDATE_SCORE[remaining];

                        int ox = BlockPos.getX(packed);
                        int oy = BlockPos.getY(packed);
                        int oz = BlockPos.getZ(packed);
                        Vec3 targetCenter = new Vec3(ox + 0.5, oy + 0.5, oz + 0.5);
                        if (hasClearLineOfSight(level, eyePos, targetCenter, ox, oy, oz, collisionContext)) {
                            bestPosLong = packed;
                            break;
                        }
                    }
                }

                if (bestPosLong != Long.MIN_VALUE) {
                    tracker.positions.add(bestPosLong);
                    tracker.resetScanCache();
                    COOLDOWNS.put(uuid, time);
                    ServerPlayNetworking.send(player, new OreAwarenessPayload(BlockPos.of(bestPosLong)));
                }
            }
        });
    }
}
