package com.spawners.safety;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * Evaluates whether a standing location is safe to teleport into and finds the nearest
 * safe landing spot around an unsafe death location (void, lava, fire, suffocation,
 * mid-air fall, deep water, cactus/berries/dripstone/powder snow/portals, world border,
 * Nether ceiling traps, etc.).
 */
public final class SafeSpotFinder {
    private static final int CLIENT_SCAN_RADIUS = 48;
    private static final int SERVER_SCAN_RADIUS = 64;
    private static final int SERVER_END_VOID_SCAN_RADIUS = 96;
    private static final int MAX_CANDIDATE_PROBES = 45_000;
    private static final int MAX_SERVER_CHUNKS_LOADED = 64;

    private static final Direction[] HORIZONTAL = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private SafeSpotFinder() {
    }

    /** Outcome of evaluating a death or teleport target. */
    public record SafeResult(
            boolean alreadySafe,
            boolean foundSafe,
            double x,
            double y,
            double z,
            String unsafeReason
    ) {
        public static SafeResult safe(double x, double y, double z) {
            return new SafeResult(true, true, x, y, z, null);
        }

        public static SafeResult corrected(double x, double y, double z, String reason) {
            return new SafeResult(false, true, x, y, z, reason);
        }

        public static SafeResult noneFound(double origX, double origY, double origZ, String reason) {
            return new SafeResult(false, false, origX, origY, origZ, reason);
        }
    }

    /**
     * Returns true if standing at {@code feetPos} is safe (Tier-1: solid dry footing, clear 2-block headroom,
     * no hazards in floor/feet/head/horizontal neighbors/directly overhead, inside build height & world border,
     * and respecting Nether/ceiling-dimension roof constraints relative to {@code referenceOrigY}).
     */
    public static boolean isSafeStandingSpot(Level level, BlockPos feetPos, double referenceOrigY) {
        return evaluateTier1StandingY(level, feetPos, referenceOrigY) != null;
    }

    /**
     * Checks if the exact coordinates {@code (x, y, z)} are already safe to stand at
     * (handling both full blocks and partial blocks like slabs, carpets, paths, and soul sand).
     */
    public static boolean isExactSpotSafe(Level level, double x, double y, double z) {
        return resolveAlreadySafeY(level, x, y, z) != null;
    }

    private static Double resolveAlreadySafeY(Level level, double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return null;
        if (y < level.getMinY() || y > level.getMaxY() - 2) return null;

        BlockPos base = BlockPos.containing(x, y, z);
        if (!level.hasChunk(base.getX() >> 4, base.getZ() >> 4)) return null;

        Double direct = evaluateTier1StandingY(level, base, y);
        if (direct != null) return direct;

        // Player standing on a bottom slab (y = blockY + 0.5), soul sand (0.875), path (0.9375), or carpet:
        // BlockPos.containing lands inside the support block, so check base.above() as the feet space.
        if (y - base.getY() >= 0.2) {
            Double raised = evaluateTier1StandingY(level, base.above(), y);
            if (raised != null) return raised;
        }
        return null;
    }

    /**
     * Main entry point for death-time (client, non-chunk-loading) or TP-time (server, optional chunk-loading)
     * safe landing search.
     *
     * @param level           world in the target dimension (may be null if client already left that dimension)
     * @param origX           original death X
     * @param origY           original death Y
     * @param origZ           original death Z
     * @param breadcrumbs     newest-first list of recent verified safe positions in this dimension
     * @param allowChunkLoad  true ONLY on the server thread during TP-time rescue of legacy/unloaded deaths
     */
    public static SafeResult findSafeLanding(
            Level level,
            double origX, double origY, double origZ,
            List<BlockPos> breadcrumbs,
            boolean allowChunkLoad
    ) {
        if (level == null) {
            // Dimension isn't currently loaded client-side (e.g. cross-dimension immediate respawn).
            // Only use a breadcrumb if the death was clearly void; otherwise defer to server/TP-time check.
            if (origY < -64 && breadcrumbs != null && !breadcrumbs.isEmpty()) {
                BlockPos recent = breadcrumbs.get(0);
                return SafeResult.corrected(recent.getX() + 0.5, recent.getY(), recent.getZ() + 0.5, "Void");
            }
            return SafeResult.safe(origX, origY, origZ);
        }

        BlockPos origBlock = BlockPos.containing(origX, Math.clamp(origY, level.getMinY(), level.getMaxY() - 2), origZ);
        if (allowChunkLoad) {
            level.getChunk(origBlock.getX() >> 4, origBlock.getZ() >> 4);
        } else if (!level.hasChunk(origBlock.getX() >> 4, origBlock.getZ() >> 4)) {
            // Origin chunk isn't loaded on client: fall back to newest safe breadcrumb if clearly in void
            if (origY < level.getMinY() && breadcrumbs != null && !breadcrumbs.isEmpty()) {
                BlockPos recent = breadcrumbs.get(0);
                return SafeResult.corrected(recent.getX() + 0.5, recent.getY(), recent.getZ() + 0.5, "Void");
            }
            return SafeResult.safe(origX, origY, origZ);
        }

        // 1. Check if the exact death spot is already safe.
        Double alreadySafeY = resolveAlreadySafeY(level, origX, origY, origZ);
        if (alreadySafeY != null) {
            return SafeResult.safe(origX, origY, origZ);
        }

        String reason = classifyUnsafeReason(level, origX, origY, origZ);
        boolean isEnd = level.dimension().equals(Level.END);
        boolean isVoidDeath = origY < level.getMinY() || "Void".equals(reason);

        // 2. Same-column vertical check (covers mid-air falls onto safe ground, or buried/underwater directly beneath safe ground).
        // If the death was outside the world border, clamp the horizontal search origin inside the border!
        WorldBorder border = level.getWorldBorder();
        double searchX = border.isWithinBounds(origX, origZ)
                ? origX
                : Math.clamp(origX, border.getMinX() + 2.0, border.getMaxX() - 2.0);
        double searchZ = border.isWithinBounds(origX, origZ)
                ? origZ
                : Math.clamp(origZ, border.getMinZ() + 2.0, border.getMaxZ() - 2.0);

        Candidate bestScanned = scanSameColumn(level, searchX, origY, searchZ);

        // 3. Expanding 3D horizontal ring search in currently loaded chunks.
        int loadedRadius = allowChunkLoad ? SERVER_SCAN_RADIUS : CLIENT_SCAN_RADIUS;
        Candidate ringCandidate = scanLoadedRings(level, searchX, origY, searchZ, loadedRadius, isEnd && isVoidDeath);
        if (ringCandidate != null && (bestScanned == null || ringCandidate.score < bestScanned.score)) {
            bestScanned = ringCandidate;
        }

        // 4. Evaluate passive "last known safe ground" breadcrumbs (newest first).
        Candidate bestBreadcrumb = pickBestBreadcrumb(level, searchX, origY, searchZ, breadcrumbs, allowChunkLoad);

        // 5. Choose between nearby scanned spot vs breadcrumb:
        //    - If a safe spot exists right next to the death (<= 22 blocks horizontally), prefer it so the player
        //      lands right beside their dropped items.
        //    - Otherwise, prefer a valid breadcrumb if it exists and is closer than the scanned spot (or if no
        //      loaded scan spot was found — critical for End Void & giant Nether Lava Ocean deaths!).
        Candidate chosen = chooseBest(bestScanned, bestBreadcrumb, searchX, searchZ, isVoidDeath);
        if (chosen != null) {
            return SafeResult.corrected(chosen.x, chosen.y, chosen.z, reason);
        }

        // 6. Server-side chunk-loading rescue pass (handles legacy deaths like End Void where surrounding chunks
        //    aren't loaded yet when the player clicks TP!).
        if (allowChunkLoad) {
            int rescueRadius = (isEnd && isVoidDeath) ? SERVER_END_VOID_SCAN_RADIUS : 48;
            Candidate rescued = scanWithChunkLoading(level, searchX, origY, searchZ, rescueRadius, isEnd);
            if (rescued != null) {
                return SafeResult.corrected(rescued.x, rescued.y, rescued.z, reason);
            }
        }

        // 7. Tier-2 fallback: open-air water surface (for dying in the middle of a vast ocean with no dry land nearby).
        Candidate waterSurface = scanWaterSurfaceFallback(level, searchX, origY, searchZ, Math.min(32, loadedRadius));
        if (waterSurface != null) {
            return SafeResult.corrected(waterSurface.x, waterSurface.y, waterSurface.z, reason);
        }

        // 8. Last-resort breadcrumb even if its chunk already unloaded (e.g. glided 300 blocks into End void).
        if (breadcrumbs != null && !breadcrumbs.isEmpty()) {
            BlockPos lastKnown = breadcrumbs.get(0);
            if (!level.hasChunk(lastKnown.getX() >> 4, lastKnown.getZ() >> 4)) {
                return SafeResult.corrected(lastKnown.getX() + 0.5, lastKnown.getY(), lastKnown.getZ() + 0.5, reason);
            }
        }

        return SafeResult.noneFound(origX, origY, origZ, reason);
    }

    /** Classifies WHY a location is unsafe for clear UI/chat feedback. */
    public static String classifyUnsafeReason(Level level, double x, double y, double z) {
        if (y < level.getMinY()) return "Void";
        if (y > level.getMaxY() - 2) return "Above build limit";

        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        BlockPos pos = new BlockPos(bx, by, bz);

        WorldBorder border = level.getWorldBorder();
        if (!border.isWithinBounds(pos)) return "World Border";

        if (level.dimensionType().hasCeiling() && by >= level.dimensionType().logicalHeight() - 1) {
            return "Nether Roof";
        }
        if (!level.hasChunk(bx >> 4, bz >> 4)) {
            return "Unsafe";
        }

        BlockState floor = level.getBlockState(pos.below());
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockState above2 = level.getBlockState(pos.above(2));

        if (isLava(feet) || isLava(head) || isLava(floor) || isLava(above2) || hasAdjacentLava(level, pos)) {
            return "Lava";
        }
        if (isFireOrHeat(feet) || isFireOrHeat(head) || isFireOrHeat(floor) || hasAdjacentFire(level, pos)) {
            return "Fire";
        }
        if (feet.is(Blocks.POWDER_SNOW) || head.is(Blocks.POWDER_SNOW) || floor.is(Blocks.POWDER_SNOW)
                || feet.is(Blocks.POWDER_SNOW_CAULDRON) || floor.is(Blocks.POWDER_SNOW_CAULDRON)) {
            return "Powder Snow";
        }
        if (isPortal(feet) || isPortal(head) || isPortal(floor)) {
            return "Portal";
        }
        if (feet.is(Blocks.BUBBLE_COLUMN) || head.is(Blocks.BUBBLE_COLUMN) || floor.is(Blocks.BUBBLE_COLUMN)) {
            return "Whirlpool";
        }
        if (head.getFluidState().is(FluidTags.WATER)) {
            return "Underwater";
        }
        if (feet.getFluidState().is(FluidTags.WATER)) {
            return "Water";
        }
        if (isDamagingFloraOrTrap(feet) || isDamagingFloraOrTrap(head) || isDamagingFloraOrTrap(floor)
                || above2.is(Blocks.POINTED_DRIPSTONE) || hasAdjacentCactus(level, pos)) {
            return "Hazard";
        }

        VoxelShape feetShape = feet.getCollisionShape(level, pos);
        VoxelShape headShape = head.getCollisionShape(level, pos.above());
        if (!headShape.isEmpty() || head.isSuffocating(level, pos.above())
                || (!feetShape.isEmpty() && (feet.isSuffocating(level, pos) || feetShape.max(Direction.Axis.Y) > 0.15))) {
            return "Suffocation";
        }

        if (floor.getBlock() instanceof FallingBlock
                && level.getBlockState(pos.below(2)).getCollisionShape(level, pos.below(2)).isEmpty()) {
            return "Unstable Floor";
        }

        if (!isValidFloorShape(level, pos.below(), floor)) {
            // Trace straight down to distinguish End/void drop vs lava drop vs normal mid-air fall
            BlockPos.MutableBlockPos scan = new BlockPos.MutableBlockPos(bx, by - 1, bz);
            int minY = level.getMinY();
            while (scan.getY() >= minY) {
                BlockState s = level.getBlockState(scan);
                if (isLava(s)) return "Above Lava";
                if (!s.getCollisionShape(level, scan).isEmpty()) return "Mid-air";
                scan.move(Direction.DOWN);
            }
            return "Void";
        }

        return "Unsafe";
    }

    // ---- Core Spot Evaluation ----

    /**
     * Evaluates a Tier-1 (dry, sturdy, hazard-free) standing spot at {@code pos}.
     * Returns the exact standing Y coordinate if safe, or {@code null} if unsafe.
     */
    private static Double evaluateTier1StandingY(Level level, BlockPos pos, double referenceOrigY) {
        int y = pos.getY();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        if (y < minY + 1 || y > maxY - 2) return null;

        if (!level.getWorldBorder().isWithinBounds(pos)) return null;

        // Nether / ceiling-dimension roof guard: don't trap player above bedrock roof if they died below it.
        if (level.dimensionType().hasCeiling()) {
            int ceilingY = level.dimensionType().logicalHeight();
            if (referenceOrigY < ceilingY - 2 && y >= ceilingY - 1) {
                return null;
            }
        }

        BlockPos floorPos = pos.below();
        BlockPos headPos = pos.above();
        BlockPos above2Pos = pos.above(2);

        BlockState floor = level.getBlockState(floorPos);
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(headPos);

        // 1. Floor checks: solid, non-hazardous, stable
        if (isHazardAnySlot(floor) || isFloorOnlyHazard(floor)) return null;
        if (!isValidFloorShape(level, floorPos, floor)) return null;

        // Reject unsupported falling blocks (sand/gravel/anvil hanging over air or fluid)
        if (floor.getBlock() instanceof FallingBlock) {
            BlockPos underFloor = floorPos.below();
            if (underFloor.getY() < minY) return null;
            BlockState underState = level.getBlockState(underFloor);
            if (underState.getCollisionShape(level, underFloor).isEmpty()) return null;
        }

        // 2. Feet checks: clear or low walk-over (carpet / single snow layer), dry, non-hazardous
        if (isHazardAnySlot(feet) || isBodyOnlyHazard(feet)) return null;
        if (!feet.getFluidState().isEmpty()) return null;

        double feetOffset = 0.0;
        VoxelShape feetShape = feet.getCollisionShape(level, pos);
        if (!feetShape.isEmpty()) {
            if (feet.isSuffocating(level, pos)) return null;
            double maxFeetY = feetShape.max(Direction.Axis.Y);
            if (maxFeetY > 0.15) return null;
            feetOffset = maxFeetY + 0.01;
        }

        // 3. Head checks: completely clear, dry, non-hazardous
        if (isHazardAnySlot(head) || isBodyOnlyHazard(head)) return null;
        if (!head.getFluidState().isEmpty()) return null;
        if (head.isSuffocating(level, headPos)) return null;
        if (!head.getCollisionShape(level, headPos).isEmpty()) return null;

        // 4. Overhead check (pos.above(2)): no lava pouring down, no pointed dripstone, no hanging sand/gravel
        if (above2Pos.getY() < maxY) {
            BlockState above2 = level.getBlockState(above2Pos);
            if (isLava(above2) || above2.is(Blocks.POINTED_DRIPSTONE) || above2.getBlock() instanceof FallingBlock) {
                return null;
            }
        }

        // 5. Adjacent horizontal safety: no immediate lava, fire, or cactus touching feet or head
        for (Direction dir : HORIZONTAL) {
            BlockPos adjFeetPos = pos.relative(dir);
            if (!level.hasChunk(adjFeetPos.getX() >> 4, adjFeetPos.getZ() >> 4)) continue;
            BlockState adjFeet = level.getBlockState(adjFeetPos);
            if (isLava(adjFeet) || adjFeet.is(Blocks.CACTUS) || adjFeet.is(BlockTags.FIRE)) return null;

            BlockState adjHead = level.getBlockState(headPos.relative(dir));
            if (isLava(adjHead) || adjHead.is(Blocks.CACTUS) || adjHead.is(BlockTags.FIRE)) return null;
        }

        return y + feetOffset;
    }

    /** Tier-2 fallback for open-ocean deaths: floating at water surface with clear open air above. */
    private static boolean isSafeWaterSurface(Level level, BlockPos pos, double referenceOrigY) {
        int y = pos.getY();
        if (y < level.getMinY() + 1 || y > level.getMaxY() - 2) return false;
        if (!level.getWorldBorder().isWithinBounds(pos)) return false;
        if (level.dimensionType().hasCeiling() && referenceOrigY < level.dimensionType().logicalHeight() - 2
                && y >= level.dimensionType().logicalHeight() - 1) {
            return false;
        }

        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockState below = level.getBlockState(pos.below());

        if (!feet.getFluidState().is(FluidTags.WATER)) return false;
        if (feet.is(Blocks.BUBBLE_COLUMN) || below.is(Blocks.BUBBLE_COLUMN) || below.is(Blocks.MAGMA_BLOCK)) return false;
        if (!feet.getCollisionShape(level, pos).isEmpty()) return false;
        if (!head.getFluidState().isEmpty() || !head.getCollisionShape(level, pos.above()).isEmpty()) return false;
        if (isHazardAnySlot(head) || isBodyOnlyHazard(head)) return false;

        if (pos.above(2).getY() < level.getMaxY()) {
            BlockState above2 = level.getBlockState(pos.above(2));
            if (isLava(above2) || above2.is(Blocks.POINTED_DRIPSTONE)) return false;
        }
        return !hasAdjacentLava(level, pos) && !hasAdjacentCactus(level, pos);
    }

    private static boolean isValidFloorShape(Level level, BlockPos floorPos, BlockState floor) {
        if (floor.isAir() || floor.getFluidState().is(FluidTags.LAVA)) return false;
        if (floor.isFaceSturdy(level, floorPos, Direction.UP)) return true;

        VoxelShape shape = floor.getCollisionShape(level, floorPos);
        if (shape.isEmpty()) return false;
        double topY = shape.max(Direction.Axis.Y);
        double widthX = shape.max(Direction.Axis.X) - shape.min(Direction.Axis.X);
        double widthZ = shape.max(Direction.Axis.Z) - shape.min(Direction.Axis.Z);
        // Accepts slabs, stairs, soul sand, paths, farmland, chests, enchanting tables;
        // rejects thin fences/walls (topY > 1.0), panes, rods, buttons, lily pads.
        return topY >= 0.5 && topY <= 1.0 && widthX >= 0.5 && widthZ >= 0.5;
    }

    private static boolean isLava(BlockState state) {
        return state.getFluidState().is(FluidTags.LAVA) || state.is(Blocks.LAVA_CAULDRON);
    }

    private static boolean isFireOrHeat(BlockState state) {
        return state.is(BlockTags.FIRE)
                || state.is(Blocks.MAGMA_BLOCK)
                || CampfireBlock.isLitCampfire(state);
    }

    private static boolean isPortal(BlockState state) {
        return state.is(BlockTags.PORTALS)
                || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.END_PORTAL)
                || state.is(Blocks.END_GATEWAY);
    }

    private static boolean isDamagingFloraOrTrap(BlockState state) {
        return state.is(Blocks.CACTUS)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(Blocks.COBWEB)
                || state.is(Blocks.TNT)
                || state.is(Blocks.SCULK_SHRIEKER);
    }

    private static boolean isHazardAnySlot(BlockState state) {
        return isLava(state)
                || state.is(BlockTags.FIRE)
                || CampfireBlock.isLitCampfire(state)
                || state.is(Blocks.CACTUS)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.POWDER_SNOW_CAULDRON)
                || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(Blocks.BUBBLE_COLUMN)
                || state.is(Blocks.TNT)
                || isPortal(state);
    }

    private static boolean isFloorOnlyHazard(BlockState state) {
        return state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.SCULK_SHRIEKER)
                || state.is(Blocks.COBWEB)
                || state.is(Blocks.BIG_DRIPLEAF)
                || state.is(Blocks.FROSTED_ICE);
    }

    private static boolean isBodyOnlyHazard(BlockState state) {
        return state.is(Blocks.COBWEB)
                || state.is(Blocks.SCULK_SHRIEKER)
                || state.is(Blocks.MAGMA_BLOCK);
    }

    private static boolean hasAdjacentLava(Level level, BlockPos pos) {
        BlockPos head = pos.above();
        for (Direction dir : HORIZONTAL) {
            BlockPos adj = pos.relative(dir);
            if (!level.hasChunk(adj.getX() >> 4, adj.getZ() >> 4)) continue;
            if (isLava(level.getBlockState(adj)) || isLava(level.getBlockState(head.relative(dir)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAdjacentFire(Level level, BlockPos pos) {
        BlockPos head = pos.above();
        for (Direction dir : HORIZONTAL) {
            BlockPos adj = pos.relative(dir);
            if (!level.hasChunk(adj.getX() >> 4, adj.getZ() >> 4)) continue;
            if (level.getBlockState(adj).is(BlockTags.FIRE) || level.getBlockState(head.relative(dir)).is(BlockTags.FIRE)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAdjacentCactus(Level level, BlockPos pos) {
        BlockPos head = pos.above();
        for (Direction dir : HORIZONTAL) {
            BlockPos adj = pos.relative(dir);
            if (!level.hasChunk(adj.getX() >> 4, adj.getZ() >> 4)) continue;
            if (level.getBlockState(adj).is(Blocks.CACTUS) || level.getBlockState(head.relative(dir)).is(Blocks.CACTUS)) {
                return true;
            }
        }
        return false;
    }

    // ---- Search Strategies ----

    private record Candidate(double x, double y, double z, double score, double horizDistSq) {}

    private static Candidate scoreCandidate(Level level, BlockPos feetPos, double standingY,
                                            double origX, double origY, double origZ) {
        double cx = feetPos.getX() + 0.5;
        double cz = feetPos.getZ() + 0.5;
        double dx = cx - origX;
        double dz = cz - origZ;
        double dy = standingY - origY;
        double horizSq = dx * dx + dz * dz;
        double dist3D = Math.sqrt(horizSq + dy * dy * 0.35);

        // Prefer wide, solid footing over precarious 1-block pillars over lava/void
        int sturdyNeighbors = 0;
        BlockPos floorPos = feetPos.below();
        for (Direction dir : HORIZONTAL) {
            BlockPos nf = floorPos.relative(dir);
            if (level.hasChunk(nf.getX() >> 4, nf.getZ() >> 4)) {
                BlockState ns = level.getBlockState(nf);
                if (!isHazardAnySlot(ns) && !isFloorOnlyHazard(ns) && isValidFloorShape(level, nf, ns)) {
                    sturdyNeighbors++;
                }
            }
        }
        double score = dist3D + (4 - sturdyNeighbors) * 1.5;
        return new Candidate(cx, standingY, cz, score, horizSq);
    }

    /** Checks straight down (mid-air fall) and straight up (buried / under lava / underwater) in the death column. */
    private static Candidate scanSameColumn(Level level, double origX, double origY, double origZ) {
        int bx = (int) Math.floor(origX);
        int bz = (int) Math.floor(origZ);
        if (!level.hasChunk(bx >> 4, bz >> 4)) return null;

        int minY = level.getMinY() + 1;
        int maxAllowedY = maxAllowedY(level, origY);
        int startY = (int) Math.clamp(Math.floor(origY), minY, maxAllowedY);

        Candidate best = null;

        // Straight down (lands right where items drop on a fall!)
        for (int y = startY; y >= minY; y--) {
            BlockPos p = new BlockPos(bx, y, bz);
            Double sy = evaluateTier1StandingY(level, p, origY);
            if (sy != null) {
                best = scoreCandidate(level, p, sy, origX, origY, origZ);
                break;
            }
            // Stop tracing down once we hit solid non-air ground or lava
            BlockState s = level.getBlockState(p);
            if (isLava(s)) break;
            if (y < startY && !s.getCollisionShape(level, p).isEmpty()) break;
        }

        // Straight up (escapes gravel collapse, cave-in, deep water, or shallow lava pool under a bridge)
        for (int y = startY + 1; y <= maxAllowedY; y++) {
            BlockPos p = new BlockPos(bx, y, bz);
            Double sy = evaluateTier1StandingY(level, p, origY);
            if (sy != null) {
                Candidate up = scoreCandidate(level, p, sy, origX, origY, origZ);
                if (best == null || up.score < best.score) {
                    best = up;
                }
                break;
            }
        }
        return best;
    }

    /** Expanding square rings in already-loaded chunks (fast, zero chunk generation). */
    private static Candidate scanLoadedRings(Level level, double origX, double origY, double origZ,
                                             int maxRadius, boolean endVoidMode) {
        int centerX = (int) Math.floor(origX);
        int centerZ = (int) Math.floor(origZ);
        int minY = level.getMinY() + 1;
        int maxAllowedY = maxAllowedY(level, origY);
        boolean hasCeiling = level.dimensionType().hasCeiling();

        int anchorY = computeAnchorY(level, origY, minY, maxAllowedY, endVoidMode);

        Candidate best = null;
        int foundAtRadius = -1;
        int probes = 0;

        for (int r = 1; r <= maxRadius; r++) {
            // Once we have a solid spot, search at most 4 more rings for a better/wider footing, then stop.
            if (foundAtRadius >= 0 && r > foundAtRadius + 4) {
                break;
            }
            int step = r <= 18 ? 1 : (r <= 40 ? 2 : 3);
            int verticalSpan = r <= 12 ? 20 : (r <= 28 ? 14 : 10);

            for (int dx = -r; dx <= r; dx += step) {
                for (int dz = -r; dz <= r; dz += step) {
                    // Perimeter of the square ring only
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;

                    int x = centerX + dx;
                    int z = centerZ + dz;
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;

                    Candidate col = probeColumn(level, x, z, anchorY, verticalSpan, minY, maxAllowedY,
                            hasCeiling, endVoidMode, origX, origY, origZ);
                    probes += (hasCeiling ? verticalSpan * 2 : verticalSpan + 2);

                    if (col != null && (best == null || col.score < best.score)) {
                        best = col;
                        if (foundAtRadius < 0) foundAtRadius = r;
                    }
                    if (probes >= MAX_CANDIDATE_PROBES && best != null) {
                        return best;
                    }
                    if (probes >= MAX_CANDIDATE_PROBES * 2) {
                        return best;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Server-thread-only rescue scanner for legacy/unloaded deaths (e.g. clicking TP on an old End Void death).
     * Loads chunks cautiously ring-by-ring around the death until a safe island/ledge is found.
     */
    private static Candidate scanWithChunkLoading(Level level, double origX, double origY, double origZ,
                                                  int maxRadius, boolean isEnd) {
        int centerChunkX = ((int) Math.floor(origX)) >> 4;
        int centerChunkZ = ((int) Math.floor(origZ)) >> 4;
        int maxChunkRadius = Math.max(1, (maxRadius + 15) / 16);
        int minY = level.getMinY() + 1;
        int maxAllowedY = maxAllowedY(level, origY);
        boolean hasCeiling = level.dimensionType().hasCeiling();
        int anchorY = computeAnchorY(level, origY, minY, maxAllowedY, isEnd && origY < level.getMinY());

        int chunksTouched = 0;
        Candidate best = null;
        int foundChunkRing = -1;

        for (int cr = 0; cr <= maxChunkRadius; cr++) {
            if (foundChunkRing >= 0 && cr > foundChunkRing + 1) break;

            for (int dcx = -cr; dcx <= cr; dcx++) {
                for (int dcz = -cr; dcz <= cr; dcz++) {
                    if (cr > 0 && Math.abs(dcx) != cr && Math.abs(dcz) != cr) continue;
                    if (chunksTouched >= MAX_SERVER_CHUNKS_LOADED) return best;

                    int cx = centerChunkX + dcx;
                    int cz = centerChunkZ + dcz;
                    level.getChunk(cx, cz);
                    chunksTouched++;

                    int baseX = cx << 4;
                    int baseZ = cz << 4;
                    // Sample every 2 blocks inside the chunk for fast coverage
                    for (int lx = 1; lx < 16; lx += 2) {
                        for (int lz = 1; lz < 16; lz += 2) {
                            int x = baseX + lx;
                            int z = baseZ + lz;
                            Candidate col = probeColumn(level, x, z, anchorY, 16, minY, maxAllowedY,
                                    hasCeiling, isEnd, origX, origY, origZ);
                            if (col != null && (best == null || col.score < best.score)) {
                                best = col;
                                if (foundChunkRing < 0) foundChunkRing = cr;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    private static Candidate probeColumn(
            Level level, int x, int z,
            int anchorY, int verticalSpan, int minY, int maxAllowedY,
            boolean hasCeiling, boolean endVoidMode,
            double origX, double origY, double origZ
    ) {
        Candidate best = null;

        // Fast surface check via Heightmap (Overworld & End — skipped for ceiling dimensions like Nether)
        if (!hasCeiling) {
            int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (surfaceY >= minY && surfaceY <= maxAllowedY) {
                BlockPos sp = new BlockPos(x, surfaceY, z);
                Double sy = evaluateTier1StandingY(level, sp, origY);
                if (sy != null) {
                    best = scoreCandidate(level, sp, sy, origX, origY, origZ);
                    // In End void mode, outer islands are open-sky, so heightmap hit is already ideal!
                    if (endVoidMode) return best;
                }
            }
            // In End void mode, if heightmap hit minY (empty void column), no blocks exist anywhere in this column!
            if (endVoidMode && surfaceY <= level.getMinY()) {
                return null;
            }
        }

        // Local vertical probe radiating outward from anchorY (finds caves, Nether ledges, bridges, buildings)
        for (int dy = 0; dy <= verticalSpan; dy++) {
            int yUp = anchorY + dy;
            if (yUp >= minY && yUp <= maxAllowedY) {
                BlockPos p = new BlockPos(x, yUp, z);
                Double sy = evaluateTier1StandingY(level, p, origY);
                if (sy != null) {
                    Candidate c = scoreCandidate(level, p, sy, origX, origY, origZ);
                    if (best == null || c.score < best.score) best = c;
                    break;
                }
            }
            if (dy > 0) {
                int yDown = anchorY - dy;
                if (yDown >= minY && yDown <= maxAllowedY) {
                    BlockPos p = new BlockPos(x, yDown, z);
                    Double sy = evaluateTier1StandingY(level, p, origY);
                    if (sy != null) {
                        Candidate c = scoreCandidate(level, p, sy, origX, origY, origZ);
                        if (best == null || c.score < best.score) best = c;
                        break;
                    }
                }
            }
        }
        return best;
    }

    private static Candidate pickBestBreadcrumb(Level level, double origX, double origY, double origZ,
                                                List<BlockPos> breadcrumbs, boolean allowChunkLoad) {
        if (breadcrumbs == null || breadcrumbs.isEmpty()) return null;
        for (BlockPos bp : breadcrumbs) {
            if (bp == null) continue;
            if (!level.hasChunk(bp.getX() >> 4, bp.getZ() >> 4)) {
                if (allowChunkLoad) {
                    level.getChunk(bp.getX() >> 4, bp.getZ() >> 4);
                } else {
                    continue;
                }
            }
            Double sy = evaluateTier1StandingY(level, bp, origY);
            if (sy != null) {
                // Return newest still-safe breadcrumb (most relevant ledge/shoreline the player came from)
                return scoreCandidate(level, bp, sy, origX, origY, origZ);
            }
        }
        return null;
    }

    private static Candidate chooseBest(Candidate scanned, Candidate breadcrumb,
                                        double origX, double origZ, boolean isVoidDeath) {
        if (scanned == null) return breadcrumb;
        if (breadcrumb == null) return scanned;

        // If a scanned spot is right next to the death (<= 22 blocks), prefer it so you land beside your items.
        if (scanned.horizDistSq <= 22.0 * 22.0) {
            return scanned;
        }
        // For void deaths or far scans, prefer the breadcrumb if it is closer or reasonably nearby
        if (breadcrumb.horizDistSq <= scanned.horizDistSq || (isVoidDeath && breadcrumb.horizDistSq <= 160.0 * 160.0)) {
            return breadcrumb;
        }
        return scanned;
    }

    /** Tier-2 ocean fallback: finds open-air water surface near the death if no dry land is reachable. */
    private static Candidate scanWaterSurfaceFallback(Level level, double origX, double origY, double origZ, int maxRadius) {
        int cx = (int) Math.floor(origX);
        int cz = (int) Math.floor(origZ);
        int minY = level.getMinY() + 1;
        int maxAllowedY = maxAllowedY(level, origY);

        for (int r = 0; r <= maxRadius; r += (r < 8 ? 1 : 2)) {
            for (int dx = -r; dx <= r; dx += (r < 8 ? 1 : 2)) {
                for (int dz = -r; dz <= r; dz += (r < 8 ? 1 : 2)) {
                    if (r > 0 && Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    int x = cx + dx;
                    int z = cz + dz;
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;

                    int top = Math.min(maxAllowedY, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
                    for (int y = top; y >= Math.max(minY, top - 12); y--) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (isSafeWaterSurface(level, p, origY)) {
                            double dSq = (x + 0.5 - origX) * (x + 0.5 - origX) + (z + 0.5 - origZ) * (z + 0.5 - origZ);
                            return new Candidate(x + 0.5, y, z + 0.5, Math.sqrt(dSq), dSq);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static int maxAllowedY(Level level, double origY) {
        int minY = level.getMinY() + 1;
        int maxY = level.getMaxY() - 2;
        if (level.dimensionType().hasCeiling()) {
            int ceilingY = level.dimensionType().logicalHeight();
            if (origY < ceilingY - 2) {
                maxY = Math.min(maxY, ceilingY - 3);
            }
        }
        return Math.max(minY, maxY);
    }

    private static int computeAnchorY(Level level, double origY, int minY, int maxAllowedY, boolean endVoidMode) {
        if (minY > maxAllowedY) return minY;
        if (endVoidMode) {
            return Math.clamp(60L, minY, maxAllowedY);
        }
        // Nether lava ocean sits at Y = 31: aim slightly above lava surface to catch shorelines & ledges quickly
        if (level.dimensionType().hasCeiling() && origY <= 34.0) {
            return Math.clamp(36L, minY, maxAllowedY);
        }
        return (int) Math.clamp(Math.floor(origY), minY, maxAllowedY);
    }
}
