package com.spawners.client;

import com.spawners.safety.SafeSpotFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Passively remembers recent safe standing spots per dimension while the player is alive.
 * This acts as an O(1)-per-5-ticks safety net so that if the player later dies in the End void
 * or the middle of a giant Nether lava ocean (far from any solid ground), we still remember
 * the exact safe island, bridge, or shoreline they came from.
 */
public final class SafeBreadcrumbTracker {
    private static final int SAMPLE_INTERVAL_TICKS = 5;
    private static final int MAX_PER_DIMENSION = 16;
    private static final double MIN_SPACING_SQ = 16.0; // 4 blocks

    private static final Map<String, Deque<BlockPos>> BY_DIMENSION = new HashMap<>();
    private static int tickCounter = 0;

    private SafeBreadcrumbTracker() {
    }

    public static void clear() {
        BY_DIMENSION.clear();
        tickCounter = 0;
    }

    public static void onClientTick(Minecraft client) {
        var player = client.player;
        Level level = client.level;
        if (player == null || level == null) return;

        tickCounter++;
        if (tickCounter < SAMPLE_INTERVAL_TICKS) return;
        tickCounter = 0;

        if (!player.isAlive() || player.isDeadOrDying()) return;
        if (!player.onGround() || player.isInLava() || player.isInWater() || player.isInPowderSnow) return;

        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        BlockPos base = BlockPos.containing(px, py, pz);
        if (!level.hasChunk(base.getX() >> 4, base.getZ() >> 4)) return;

        BlockPos safePos = null;
        if (SafeSpotFinder.isSafeStandingSpot(level, base, py)) {
            safePos = base.immutable();
        } else if (py - base.getY() >= 0.2 && SafeSpotFinder.isSafeStandingSpot(level, base.above(), py)) {
            // Standing on bottom slab, soul sand, path, farmland, carpet, etc.
            safePos = base.above().immutable();
        }
        if (safePos == null) return;

        String dim = level.dimension().identifier().toString();
        Deque<BlockPos> trail = BY_DIMENSION.computeIfAbsent(dim, k -> new ArrayDeque<>(MAX_PER_DIMENSION + 1));
        BlockPos latest = trail.peekFirst();
        if (latest != null && latest.distSqr(safePos) < MIN_SPACING_SQ) {
            return;
        }
        trail.addFirst(safePos);
        while (trail.size() > MAX_PER_DIMENSION) {
            trail.removeLast();
        }
    }

    /** Returns an immutable snapshot (newest first) safe to pass across threads. */
    public static List<BlockPos> getBreadcrumbs(String dimension) {
        if (dimension == null) return List.of();
        Deque<BlockPos> trail = BY_DIMENSION.get(dimension);
        if (trail == null || trail.isEmpty()) return List.of();
        return List.copyOf(new ArrayList<>(trail));
    }
}
