package com.veinminer;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.Predicate;

public class AutoMinerLogic {

    private static final class YFilter {
        final VeinMinerConfig.AutoMineYMode mode;
        final int singleY;
        final int minY;
        final int maxY;
        final IntOpenHashSet multiYs;
        final int multiMinY;
        final int multiMaxY;
        final String summary;

        private YFilter(VeinMinerConfig.AutoMineYMode mode, int singleY, int minY, int maxY, IntOpenHashSet multiYs, int multiMinY, int multiMaxY, String summary) {
            this.mode = mode;
            this.singleY = singleY;
            this.minY = minY;
            this.maxY = maxY;
            this.multiYs = multiYs;
            this.multiMinY = multiMinY;
            this.multiMaxY = multiMaxY;
            this.summary = summary;
        }

        static YFilter fromConfig(VeinMinerConfig config) {
            VeinMinerConfig.AutoMineYMode mode = config.autoMineYMode != null ? config.autoMineYMode : VeinMinerConfig.AutoMineYMode.ALL;
            IntOpenHashSet set = null;
            int mMin = Integer.MAX_VALUE;
            int mMax = Integer.MIN_VALUE;
            if (mode == VeinMinerConfig.AutoMineYMode.MULTIPLE) {
                set = new IntOpenHashSet();
                if (config.autoMineYList != null) {
                    for (Integer y : config.autoMineYList) {
                        if (y != null) {
                            set.add(y.intValue());
                            if (y < mMin) mMin = y;
                            if (y > mMax) mMax = y;
                        }
                    }
                }
            }
            int lo = Math.min(config.autoMineYMin, config.autoMineYMax);
            int hi = Math.max(config.autoMineYMin, config.autoMineYMax);
            return new YFilter(mode, config.autoMineY, lo, hi, set, mMin, mMax, config.formatAutoMineYSummary());
        }

        boolean isEmpty() {
            return this.mode == VeinMinerConfig.AutoMineYMode.MULTIPLE && (this.multiYs == null || this.multiYs.isEmpty());
        }

        /** Returns a 16-bit mask of allowed local Y offsets (0..15) for a chunk section starting at {@code sectionMinY}. */
        int sectionYMask(int sectionMinY) {
            int sectionMaxY = sectionMinY + 15;
            return switch (this.mode) {
                case ALL -> 0xFFFF;
                case SINGLE -> (this.singleY >= sectionMinY && this.singleY <= sectionMaxY)
                        ? (1 << (this.singleY - sectionMinY))
                        : 0;
                case INTERVAL -> {
                    if (this.maxY < sectionMinY || this.minY > sectionMaxY) yield 0;
                    int lo = Math.max(0, this.minY - sectionMinY);
                    int hi = Math.min(15, this.maxY - sectionMinY);
                    int count = hi - lo + 1;
                    yield count >= 16 ? 0xFFFF : (((1 << count) - 1) << lo);
                }
                case MULTIPLE -> {
                    if (this.multiYs == null || this.multiYs.isEmpty()) yield 0;
                    if (this.multiMaxY < sectionMinY || this.multiMinY > sectionMaxY) yield 0;
                    int mask = 0;
                    for (int ly = 0; ly < 16; ly++) {
                        if (this.multiYs.contains(sectionMinY + ly)) {
                            mask |= (1 << ly);
                        }
                    }
                    yield mask;
                }
            };
        }
    }

    /**
     * Single concrete Predicate implementation for Automine targets so FastSectionScanner's
     * {@code blockMatcher.test(b)} call site stays bimorphic (inlined by HotSpot C2 JIT)
     * rather than megamorphic across 4+ lambda classes.
     */
    private static final class TargetBlockMatcher implements Predicate<Block> {
        private final int mode; // 1..3 = direct pointer == checks; 4 = O(1) idMask lookup
        private final Block t0;
        private final Block t1;
        private final Block t2;
        private final boolean[] idMask;

        TargetBlockMatcher(Set<Block> targets) {
            int count = targets.size();
            if (count == 1) {
                this.mode = 1;
                this.t0 = targets.iterator().next();
                this.t1 = null;
                this.t2 = null;
                this.idMask = null;
            } else if (count == 2) {
                var it = targets.iterator();
                this.mode = 2;
                this.t0 = it.next();
                this.t1 = it.next();
                this.t2 = null;
                this.idMask = null;
            } else if (count == 3) {
                var it = targets.iterator();
                this.mode = 3;
                this.t0 = it.next();
                this.t1 = it.next();
                this.t2 = it.next();
                this.idMask = null;
            } else {
                this.mode = 4;
                this.t0 = null;
                this.t1 = null;
                this.t2 = null;
                int maxId = 0;
                for (Block b : targets) {
                    int id = BuiltInRegistries.BLOCK.getId(b);
                    if (id > maxId) maxId = id;
                }
                boolean[] mask = new boolean[maxId + 1];
                for (Block b : targets) {
                    int id = BuiltInRegistries.BLOCK.getId(b);
                    if (id >= 0) mask[id] = true;
                }
                this.idMask = mask;
            }
        }

        @Override
        public boolean test(Block b) {
            return switch (this.mode) {
                case 1 -> b == this.t0;
                case 2 -> b == this.t0 || b == this.t1;
                case 3 -> b == this.t0 || b == this.t1 || b == this.t2;
                default -> {
                    int id = BuiltInRegistries.BLOCK.getId(b);
                    yield id >= 0 && id < this.idMask.length && this.idMask[id];
                }
            };
        }
    }

    private static class ScanJob implements FastSectionScanner.MatchVisitor {
        final ServerPlayer player;
        final ServerLevel level;
        final Set<Block> targetBlocks;
        final Predicate<Block> blockMatcher;
        final int radius;
        final long radiusSqr;
        final int veinSize;
        final boolean exactSize;
        final boolean oneByOne;
        final YFilter yFilter;

        final Vec3 startPos;
        final int startCX;
        final int startCZ;

        // Precomputed Y-filtered section plan, sorted by ascending vertical distance from startPos.y.
        // Eliminates per-chunk section loops & Y-filter switches and tightens 3D ring early-exit.
        final int scanSectionCount;
        final int[] scanSectionIndices;
        final int[] scanSectionStartYs;
        final int[] scanSectionYMasks;
        final double[] scanSectionMinYDistSqr;
        final double minValidYDistSqr;

        int spiralIndex = 0;
        int completedRing = 0;
        int nextRingEndIndex = 9; // (2*1 + 1)^2 = 9, then 25, 49, 81...
        int dx = 0;
        int dz = 0;
        int step = 1;
        int stepCount = 0;
        boolean horizontal = true;

        boolean hasClosest = false;
        int closestX;
        int closestY;
        int closestZ;
        Block closestBlock = null;
        double closestDistSqr = Double.MAX_VALUE;
        int skippedUnsafeCount = 0;

        // Hybrid loaded-chunk min-heap mode for medium/large radii: O(N) Floyd heapify + lazy popMin
        // avoids sorting distant chunks that exact Euclidean early-exit will never scan.
        boolean useLoadedList = false;
        long[] loadedChunkKeys = null;
        double[] loadedChunkMinDistSqr = null;
        int loadedHeapSize = 0;

        // Current section coordinates used by zero-allocation MatchVisitor#accept
        int scanBaseX;
        int scanBaseZ;
        int scanStartY;

        // Per-scan vein size memoization: avoids recounting the same multi-block vein N times.
        // Only size-failed veins are skipped entirely; size-valid veins still test other blocks if one spot is unsafe.
        LongOpenHashSet rejectedSizeBlocks = null;
        LongOpenHashSet acceptedSizeBlocks = null;

        ScanJob(ServerPlayer p, Set<Block> targets, int r, int vs, boolean exact, boolean one, YFilter yFilter) {
            this.player = p;
            this.level = (ServerLevel) p.level();
            this.targetBlocks = targets;
            this.blockMatcher = new TargetBlockMatcher(targets);
            this.radius = r;
            this.radiusSqr = (long) r * r;
            this.veinSize = vs;
            this.exactSize = exact;
            this.oneByOne = one;
            this.yFilter = yFilter;
            this.startPos = p.position();
            this.startCX = p.getBlockX() >> 4;
            this.startCZ = p.getBlockZ() >> 4;

            int secCount = this.level.getSectionsCount();
            int levelMinY = this.level.getMinY();
            double originY = this.startPos.y;

            int[] tmpIdx = new int[secCount];
            int[] tmpStartY = new int[secCount];
            int[] tmpMask = new int[secCount];
            double[] tmpDistSqr = new double[secCount];
            int validCount = 0;

            for (int s = 0; s < secCount; s++) {
                int startY = levelMinY + (s << 4);
                int yMask = yFilter.sectionYMask(startY);
                if (yMask == 0) continue;

                // Exact minimum vertical distance from originY to any allowed block center (startY + ly + 0.5) in this section
                double minDy = Double.MAX_VALUE;
                int m = yMask;
                while (m != 0) {
                    int ly = Integer.numberOfTrailingZeros(m);
                    m &= (m - 1);
                    double dy = Math.abs((startY + ly + 0.5) - originY);
                    if (dy < minDy) minDy = dy;
                }
                double dySqr = minDy * minDy;

                // Insertion sort into ascending vertical-distance order (secCount <= 24)
                int pos = validCount;
                while (pos > 0 && tmpDistSqr[pos - 1] > dySqr) {
                    tmpIdx[pos] = tmpIdx[pos - 1];
                    tmpStartY[pos] = tmpStartY[pos - 1];
                    tmpMask[pos] = tmpMask[pos - 1];
                    tmpDistSqr[pos] = tmpDistSqr[pos - 1];
                    pos--;
                }
                tmpIdx[pos] = s;
                tmpStartY[pos] = startY;
                tmpMask[pos] = yMask;
                tmpDistSqr[pos] = dySqr;
                validCount++;
            }

            this.scanSectionCount = validCount;
            this.scanSectionIndices = tmpIdx;
            this.scanSectionStartYs = tmpStartY;
            this.scanSectionYMasks = tmpMask;
            this.scanSectionMinYDistSqr = tmpDistSqr;
            this.minValidYDistSqr = validCount > 0 ? tmpDistSqr[0] : Double.MAX_VALUE;
        }

        /**
         * Extracts only loaded in-radius chunks outside Rings 0..2 from {@code ChunkMap.visibleChunkMap}
         * into a primitive parallel binary min-heap (O(N) Floyd heapify; lazy popMin only for chunks
         * actually scanned before exact Euclidean early-exit!).
         */
        boolean switchToLoadedChunkList() {
            Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleMap =
                    ((ChunkMapAccess) (Object) this.level.getChunkSource().chunkMap).veinminer$getVisibleChunkMap();
            if (visibleMap == null) return false;

            int cap = Math.max(16, Math.min(visibleMap.size(), 256));
            long[] keys = new long[cap];
            double[] dists = new double[cap];
            int count = 0;

            double ox = this.startPos.x;
            double oz = this.startPos.z;
            double radSqr = this.radiusSqr;
            double minYSqr = this.minValidYDistSqr;
            double bestSqr = this.closestDistSqr;
            int scx = this.startCX;
            int scz = this.startCZ;

            var fastIt = visibleMap.long2ObjectEntrySet().fastIterator();
            while (fastIt.hasNext()) {
                var entry = fastIt.next();
                ChunkHolder holder = entry.getValue();
                if (holder == null) continue;
                if (!(holder.getChunkIfPresent(ChunkStatus.FULL) instanceof LevelChunk)) continue;
                long chunkKey = entry.getLongKey();
                int cx = ChunkPos.getX(chunkKey);
                int cz = ChunkPos.getZ(chunkKey);
                // Rings 0..2 (5x5 around startCX, startCZ) were already scanned by the spiral
                if (Math.abs(cx - scx) <= 2 && Math.abs(cz - scz) <= 2) continue;

                double minX = Math.max(0.0, Math.max((cx << 4) - ox, ox - ((cx << 4) + 16)));
                double minZ = Math.max(0.0, Math.max((cz << 4) - oz, oz - ((cz << 4) + 16)));
                double minChunkDistSqr = minX * minX + minZ * minZ;
                if (minChunkDistSqr > radSqr || minChunkDistSqr + minYSqr > bestSqr) continue;

                if (count >= keys.length) {
                    int nextCap = keys.length * 2;
                    keys = Arrays.copyOf(keys, nextCap);
                    dists = Arrays.copyOf(dists, nextCap);
                }
                keys[count] = chunkKey;
                dists[count] = minChunkDistSqr;
                count++;
            }

            // O(N) Floyd bottom-up binary min-heap construction (~10x fewer comparisons than sorting all chunks)
            for (int i = (count >>> 1) - 1; i >= 0; i--) {
                siftDownMinHeap(keys, dists, i, count);
            }

            this.useLoadedList = true;
            this.loadedChunkKeys = keys;
            this.loadedChunkMinDistSqr = dists;
            this.loadedHeapSize = count;
            return true;
        }

        private static void siftDownMinHeap(long[] keys, double[] dists, int idx, int size) {
            long k = keys[idx];
            double d = dists[idx];
            int half = size >>> 1;
            while (idx < half) {
                int child = (idx << 1) + 1;
                double cDist = dists[child];
                int right = child + 1;
                if (right < size && dists[right] < cDist) {
                    child = right;
                    cDist = dists[right];
                }
                if (d <= cDist) break;
                keys[idx] = keys[child];
                dists[idx] = cDist;
                idx = child;
            }
            keys[idx] = k;
            dists[idx] = d;
        }

        /** Pops the minimum-distance chunk from the binary min-heap in O(log N). */
        long popMinLoadedChunk() {
            long minKey = this.loadedChunkKeys[0];
            int last = --this.loadedHeapSize;
            if (last > 0) {
                this.loadedChunkKeys[0] = this.loadedChunkKeys[last];
                this.loadedChunkMinDistSqr[0] = this.loadedChunkMinDistSqr[last];
                siftDownMinHeap(this.loadedChunkKeys, this.loadedChunkMinDistSqr, 0, last);
            }
            return minKey;
        }

        boolean needsVeinCount() {
            return this.exactSize || this.veinSize > 1;
        }

        @Override
        public void accept(int lx, int ly, int lz, Block block) {
            int worldX = this.scanBaseX + lx;
            int worldY = this.scanStartY + ly;
            int worldZ = this.scanBaseZ + lz;
            double dx = (worldX + 0.5) - this.startPos.x;
            double dy = (worldY + 0.5) - this.startPos.y;
            double dz = (worldZ + 0.5) - this.startPos.z;
            double horzDistSqr = dx * dx + dz * dz;
            if (horzDistSqr > this.radiusSqr) return;
            double distSqr = horzDistSqr + dy * dy;
            if (distSqr >= this.closestDistSqr) return;

            long posLong = BlockPos.asLong(worldX, worldY, worldZ);
            boolean sizeValid;
            if (!needsVeinCount()) {
                sizeValid = true;
            } else if (this.rejectedSizeBlocks != null && this.rejectedSizeBlocks.contains(posLong)) {
                return;
            } else if (this.acceptedSizeBlocks != null && this.acceptedSizeBlocks.contains(posLong)) {
                sizeValid = true;
            } else {
                int size = VeinMiningLogic.collectVeinBlocks(this.level, worldX, worldY, worldZ, block, this.veinSize + 1);
                long[] bfsBuf = VeinMiningLogic.getLastBfsBuffer();
                sizeValid = this.exactSize ? (size == this.veinSize) : (size >= this.veinSize);
                if (sizeValid) {
                    // bfsBuf[0] is the current block (never visited twice by FastSectionScanner); skip dead entries!
                    if (size > 1) {
                        if (this.acceptedSizeBlocks == null) this.acceptedSizeBlocks = new LongOpenHashSet(64);
                        for (int k = 1; k < size; k++) {
                            this.acceptedSizeBlocks.add(bfsBuf[k]);
                        }
                    }
                } else {
                    if (size > 1) {
                        if (this.rejectedSizeBlocks == null) this.rejectedSizeBlocks = new LongOpenHashSet(128);
                        for (int k = 1; k < size; k++) {
                            this.rejectedSizeBlocks.add(bfsBuf[k]);
                        }
                    }
                    return;
                }
            }

            if (sizeValid) {
                if (FarmGuard.isFarmBlock(this.level, new BlockPos(worldX, worldY, worldZ))) {
                    return;
                }
                if (findSafeLandingSpot(this.level, worldX, worldY, worldZ, this.blockMatcher, block, this.oneByOne, false) != null) {
                    this.hasClosest = true;
                    this.closestX = worldX;
                    this.closestY = worldY;
                    this.closestZ = worldZ;
                    this.closestBlock = block;
                    this.closestDistSqr = distSqr;
                } else {
                    this.skippedUnsafeCount++;
                }
            }
        }
    }

    private static class LandingSpot {
        static final LandingSpot SAFE_MARKER = new LandingSpot(null, null, null, false);

        final BlockPos feetPos;
        final BlockPos clearPos1;
        final BlockPos clearPos2;
        final boolean mineBeforeTeleport;

        LandingSpot(BlockPos feetPos, BlockPos clearPos1, BlockPos clearPos2, boolean mineBeforeTeleport) {
            this.feetPos = feetPos;
            this.clearPos1 = clearPos1;
            this.clearPos2 = clearPos2;
            this.mineBeforeTeleport = mineBeforeTeleport;
        }
    }

    /** Single-chunk cached block lookup around a candidate landing spot (eliminates 30-60 chunk map hits per vein). */
    private static final class LandingProbe {
        final BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        ServerLevel level;
        int minY;
        int maxY;
        LevelChunk cachedChunk;
        int cachedCX = Integer.MIN_VALUE;
        int cachedCZ = Integer.MIN_VALUE;

        void begin(ServerLevel level) {
            this.level = level;
            this.minY = level.getMinY();
            this.maxY = level.getMaxY();
            this.cachedChunk = null;
            this.cachedCX = Integer.MIN_VALUE;
            this.cachedCZ = Integer.MIN_VALUE;
        }

        void end() {
            this.level = null;
            this.cachedChunk = null;
        }

        boolean isInsideY(int y) {
            return y >= this.minY && y < this.maxY;
        }

        BlockState getBlockState(int x, int y, int z) {
            this.mutable.set(x, y, z);
            int cx = x >> 4;
            int cz = z >> 4;
            if (cx != this.cachedCX || cz != this.cachedCZ) {
                this.cachedChunk = this.level.getChunkSource().getChunkNow(cx, cz);
                this.cachedCX = cx;
                this.cachedCZ = cz;
            }
            return this.cachedChunk != null
                    ? this.cachedChunk.getBlockState(this.mutable)
                    : this.level.getBlockState(this.mutable);
        }
    }

    private static final Queue<ScanJob> activeJobs = new ArrayDeque<>();
    private static final Direction[] HORIZONTAL_DIRS = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static final int[][] DIAGONAL_OFFSETS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[] DY_OFFSETS = {0, -1};
    private static final LandingProbe LANDING_PROBE = new LandingProbe();

    public static void resetRuntimeState() {
        activeJobs.clear();
    }

    /** Automine teleports the player, so servers can limit it to operators (config: autoMineOpOnly). */
    public static boolean canAutomine(ServerPlayer player) {
        if (!VeinMinerConfig.get().autoMineOpOnly) return true;
        ServerLevel level = (ServerLevel) player.level();
        return level.getServer().isSingleplayer()
                || Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)).test(player.createCommandSourceStack());
    }

    public static void startScan(ServerPlayer player) {
        if (!canAutomine(player)) {
            player.sendSystemMessage(Component.literal("§cAutomine is limited to operators on this server."));
            return;
        }

        VeinMinerConfig config = VeinMinerConfig.get();
        config.normalize();
        List<String> targetIds = config.autoMineTargets;
        if (targetIds.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cAutomine: No target blocks selected! Open VeinMiner config to pick targets."));
            return;
        }

        YFilter yFilter = YFilter.fromConfig(config);
        if (yFilter.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cAutomine: No Y levels selected in Multiple Ys mode! Open VeinMiner config to add Y levels."));
            return;
        }

        if (VeinMiningLogic.isToolBlockedBySafetyNet(player)) {
            player.sendSystemMessage(Component.literal("§cCannot automine: tool durability too low (Safety Net)!"));
            return;
        }

        Set<Block> seenBlocks = new HashSet<>();
        Set<Block> targetBlocks = new HashSet<>();
        List<String> validIds = new ArrayList<>();
        int skippedForTool = 0;
        for (String targetId : targetIds) {
            Identifier loc = Identifier.tryParse(targetId);
            if (loc == null || !BuiltInRegistries.BLOCK.containsKey(loc)) continue;
            Block block = BuiltInRegistries.BLOCK.get(loc).map(ref -> ref.value()).orElse(null);
            if (block != null && !block.defaultBlockState().isAir() && seenBlocks.add(block)) {
                if (VeinMiningLogic.hasAutomineTool(player, block.defaultBlockState())) {
                    targetBlocks.add(block);
                    validIds.add(targetId);
                } else {
                    skippedForTool++;
                }
            }
        }

        if (seenBlocks.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cAutomine Error: No valid target block IDs configured."));
            return;
        }
        if (targetBlocks.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cCannot automine: your current tool can't harvest any of the selected targets!"));
            return;
        }

        activeJobs.removeIf(j -> j.player.getUUID().equals(player.getUUID()));

        activeJobs.offer(new ScanJob(
                player,
                targetBlocks,
                config.autoMineRadius,
                config.autoMineVeinSize,
                config.autoMineExactSize,
                config.autoMineOneByOne,
                yFilter
        ));

        String targetSummary;
        if (validIds.size() == 1) {
            targetSummary = validIds.get(0);
        } else if (validIds.size() <= 3) {
            targetSummary = String.join(", ", validIds);
        } else {
            targetSummary = validIds.size() + " target blocks";
        }
        String skippedNote = skippedForTool > 0
                ? " §7(skipped " + skippedForTool + " needing a better tool)§e"
                : "";
        String maxNote = "";
        if (validIds.size() == 1) {
            int cap = config.getEffectiveAutoMineCap(validIds.get(0));
            if (cap > 0) maxNote = ", Max: " + cap;
        } else {
            boolean hasPerTarget = false;
            for (String id : validIds) {
                if (config.getAutoMineTargetLimit(id) != null) {
                    hasPerTarget = true;
                    break;
                }
            }
            if (config.autoMineMaxBlocks > 0) {
                maxNote = hasPerTarget ? ", Max: " + config.autoMineMaxBlocks + "/custom" : ", Max: " + config.autoMineMaxBlocks;
            } else if (hasPerTarget) {
                maxNote = ", Max: per-target";
            }
        }
        String scopeNote = " §7[" + config.formatAutoMineRadius() + ", " + yFilter.summary + maxNote + "]§e";
        player.sendSystemMessage(Component.literal("§eAutomine: Scanning for " + targetSummary + scopeNote + skippedNote + "..."));
    }

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (activeJobs.isEmpty()) return;

            ScanJob job = activeJobs.peek();
            if (job == null || job.player.hasDisconnected() || !job.player.isAlive() || job.player.level() != job.level) {
                activeJobs.poll();
                return;
            }

            int maxRadiusChunks = (job.radius >> 4) + 1;
            int maxSpiralIndex = (maxRadiusChunks * 2 + 1) * (maxRadiusChunks * 2 + 1);

            // Fast-exit when the Y filter lies completely outside this dimension's build height
            if (job.scanSectionCount == 0) {
                job.spiralIndex = maxSpiralIndex;
                job.loadedHeapSize = 0;
            } else {
                long startTime = System.nanoTime();
                int loadedChunksProcessed = 0;
                int spiralStepsProcessed = 0;

                long radiusSqr = job.radiusSqr;
                Vec3 originPos = job.startPos;
                int secScanCount = job.scanSectionCount;
                int[] secIndices = job.scanSectionIndices;
                int[] secStartYs = job.scanSectionStartYs;
                int[] secYMasks = job.scanSectionYMasks;
                double[] secMinYDistSqr = job.scanSectionMinYDistSqr;
                double minValidYDistSqr = job.minValidYDistSqr;

                while (!job.useLoadedList && job.spiralIndex < maxSpiralIndex) {
                    // Adaptive throttling: max 500 loaded chunks OR 5ms spent per tick (no artificial cap on empty unloaded steps)
                    if (loadedChunksProcessed >= 500
                            || (((loadedChunksProcessed > 0 && loadedChunksProcessed % 10 == 0)
                                || (spiralStepsProcessed > 0 && (spiralStepsProcessed & 511) == 0))
                                && (System.nanoTime() - startTime) > 5_000_000L)) {
                        break;
                    }

                    int cx = job.startCX + job.dx;
                    int cz = job.startCZ + job.dz;

                    // Minimum possible horizontal XZ distance from scan origin to this chunk
                    double minX = Math.max(0, Math.max(cx * 16 - originPos.x, originPos.x - (cx * 16 + 16)));
                    double minZ = Math.max(0, Math.max(cz * 16 - originPos.z, originPos.z - (cz * 16 + 16)));
                    double minChunkDistSqr = minX * minX + minZ * minZ;

                    if (minChunkDistSqr <= radiusSqr && (minChunkDistSqr + minValidYDistSqr) <= job.closestDistSqr) {
                        LevelChunk chunk = job.level.getChunkSource().getChunkNow(cx, cz);
                        if (chunk != null) {
                            loadedChunksProcessed++;
                            scanLoadedChunkSections(job, chunk, cx, cz, minChunkDistSqr, secScanCount, secIndices, secStartYs, secYMasks, secMinYDistSqr);
                        }
                    }

                    if (job.horizontal) {
                        job.dx += (job.step % 2 == 1) ? 1 : -1;
                    } else {
                        job.dz += (job.step % 2 == 1) ? 1 : -1;
                    }
                    job.stepCount++;
                    if (job.stepCount == job.step) {
                        job.stepCount = 0;
                        job.horizontal = !job.horizontal;
                        if (job.horizontal) {
                            job.step++;
                        }
                    }
                    job.spiralIndex++;
                    spiralStepsProcessed++;

                    // O(1) 3D integer spiral ring early-exit (zero Math.sqrt): accounts for vertical Y-filter offset too.
                    if (job.spiralIndex >= job.nextRingEndIndex) {
                        job.completedRing++;
                        int nextSide = job.completedRing * 2 + 3;
                        job.nextRingEndIndex = nextSide * nextSide;
                        if (job.hasClosest) {
                            double minRemainingHorz = job.completedRing * 16.0;
                            if (minRemainingHorz * minRemainingHorz + minValidYDistSqr > job.closestDistSqr) {
                                job.spiralIndex = maxSpiralIndex;
                                break;
                            }
                        }
                        // After scanning Rings 0..2 (25 chunks), switch to the Euclidean loaded-chunk min-heap
                        // for medium & large radii (>5 chunks) or whenever the square spiral exceeds loaded chunks.
                        if (job.spiralIndex == 25 && maxSpiralIndex > 25) {
                            int totalLoaded = job.level.getChunkSource().chunkMap.size();
                            if ((maxSpiralIndex > 121 || maxSpiralIndex > totalLoaded) && job.switchToLoadedChunkList()) {
                                break;
                            }
                        }
                    }
                }

                if (job.useLoadedList && job.loadedHeapSize > 0) {
                    Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleMap =
                            ((ChunkMapAccess) (Object) job.level.getChunkSource().chunkMap).veinminer$getVisibleChunkMap();
                    if (visibleMap == null) {
                        job.loadedHeapSize = 0;
                    } else {
                        while (job.loadedHeapSize > 0) {
                            if (loadedChunksProcessed >= 500
                                    || (loadedChunksProcessed > 0 && loadedChunksProcessed % 10 == 0
                                        && (System.nanoTime() - startTime) > 5_000_000L)) {
                                break;
                            }
                            double minChunkDistSqr = job.loadedChunkMinDistSqr[0];
                            // Exact Euclidean early-exit: heap root (and every remaining loaded chunk) is farther than closestDistSqr
                            if (minChunkDistSqr + minValidYDistSqr > job.closestDistSqr) {
                                job.loadedHeapSize = 0;
                                break;
                            }
                            long chunkKey = job.popMinLoadedChunk();
                            ChunkHolder holder = visibleMap.get(chunkKey);
                            if (holder != null && holder.getChunkIfPresent(ChunkStatus.FULL) instanceof LevelChunk chunk) {
                                loadedChunksProcessed++;
                                int cx = ChunkPos.getX(chunkKey);
                                int cz = ChunkPos.getZ(chunkKey);
                                scanLoadedChunkSections(job, chunk, cx, cz, minChunkDistSqr, secScanCount, secIndices, secStartYs, secYMasks, secMinYDistSqr);
                            }
                        }
                    }
                }
            }

            boolean finished = job.useLoadedList
                    ? (job.loadedHeapSize <= 0)
                    : (job.spiralIndex >= maxSpiralIndex);
            if (finished) {
                if (job.hasClosest && job.closestBlock != null) {
                    BlockPos closestPos = new BlockPos(job.closestX, job.closestY, job.closestZ);
                    executeTeleportAndMine(job.player, job.level, closestPos, job.closestBlock, job.blockMatcher, job.oneByOne);
                } else if (job.skippedUnsafeCount > 0) {
                    job.player.sendSystemMessage(Component.literal("§cAutomine: No safe veins found in radius (skipped " + job.skippedUnsafeCount + " unsafe/lava spot(s))."));
                } else {
                    String filterNote = job.yFilter.mode == VeinMinerConfig.AutoMineYMode.ALL
                            ? ""
                            : " (" + job.yFilter.summary + ")";
                    job.player.sendSystemMessage(Component.literal("§cAutomine: No valid veins found in radius" + filterNote + "."));
                }
                activeJobs.poll();
            }
        });
    }

    private static void scanLoadedChunkSections(
            ScanJob job,
            LevelChunk chunk,
            int cx,
            int cz,
            double minChunkDistSqr,
            int secScanCount,
            int[] secIndices,
            int[] secStartYs,
            int[] secYMasks,
            double[] secMinYDistSqr
    ) {
        LevelChunkSection[] sections = chunk.getSections();
        int baseX = cx << 4;
        int baseZ = cz << 4;
        // Visit ONLY Y-filter-valid sections, pre-sorted outward from player Y
        for (int s = 0; s < secScanCount; s++) {
            if (minChunkDistSqr + secMinYDistSqr[s] > job.closestDistSqr) {
                break;
            }
            int secIdx = secIndices[s];
            if (secIdx >= sections.length) continue;
            LevelChunkSection section = sections[secIdx];
            if (section == null || section.hasOnlyAir()) continue;

            job.scanBaseX = baseX;
            job.scanBaseZ = baseZ;
            job.scanStartY = secStartYs[s];

            FastSectionScanner.scanSection(
                    section,
                    secYMasks[s],
                    0, 15, 0, 15,
                    job.blockMatcher,
                    job.targetBlocks,
                    job
            );
        }
    }

    private static boolean isLava(LandingProbe probe, int x, int y, int z) {
        if (!probe.isInsideY(y)) return false;
        return probe.getBlockState(x, y, z).getFluidState().is(FluidTags.LAVA);
    }

    private static boolean isPassableDry(LandingProbe probe, int x, int y, int z) {
        if (!probe.isInsideY(y)) return false;
        BlockState state = probe.getBlockState(x, y, z);
        return state.getCollisionShape(probe.level, probe.mutable).isEmpty() && state.getFluidState().isEmpty();
    }

    private static boolean isPassableNonLava(LandingProbe probe, int x, int y, int z) {
        if (!probe.isInsideY(y)) return false;
        BlockState state = probe.getBlockState(x, y, z);
        return state.getCollisionShape(probe.level, probe.mutable).isEmpty() && !state.getFluidState().is(FluidTags.LAVA);
    }

    private static boolean hasSolidGround(LandingProbe probe, int x, int y, int z) {
        if (!probe.isInsideY(y)) return false;
        BlockState state = probe.getBlockState(x, y, z);
        return !state.getCollisionShape(probe.level, probe.mutable).isEmpty() && !state.getFluidState().is(FluidTags.LAVA);
    }

    /** Ensures there is solid non-lava footing within {@code maxDrop} blocks below {@code (fx, fy, fz)} (avoids ravine drops). */
    private static boolean hasSafeFloorBelow(LandingProbe probe, int fx, int fy, int fz, int maxDrop) {
        for (int dy = 1; dy <= maxDrop; dy++) {
            int by = fy - dy;
            if (!probe.isInsideY(by)) return false;
            BlockState state = probe.getBlockState(fx, by, fz);
            if (state.getFluidState().is(FluidTags.LAVA)) return false;
            if (!state.getCollisionShape(probe.level, probe.mutable).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether lava sits at, directly above, directly below, or horizontally adjacent to the 2-block standing space.
     */
    private static boolean hasLavaDanger(LandingProbe probe, int fx, int fy, int fz) {
        int hy = fy + 1;
        if (isLava(probe, fx, fy, fz) || isLava(probe, fx, hy, fz) || isLava(probe, fx, hy + 1, fz)) {
            return true;
        }
        for (Direction dir : HORIZONTAL_DIRS) {
            int ox = fx + dir.getStepX();
            int oz = fz + dir.getStepZ();
            if (isLava(probe, ox, fy, oz) || isLava(probe, ox, hy, oz)) {
                return true;
            }
        }
        // Check directly below feet (and up to 3 blocks down if standing over open air) so we don't drop into lava
        for (int dy = 1; dy <= 3; dy++) {
            int by = fy - dy;
            if (!probe.isInsideY(by)) break;
            BlockState state = probe.getBlockState(fx, by, fz);
            if (state.getFluidState().is(FluidTags.LAVA)) return true;
            if (!state.getCollisionShape(probe.level, probe.mutable).isEmpty()) break;
        }
        return false;
    }

    /**
     * Only soft, ordinary terrain (stone, deepslate, netherrack, dirt, etc.) may be cleared to make head-space.
     * Never overwrites ores, target blocks, configured VeinMiner blocks, block entities (chests/spawners),
     * unbreakable/obsidian-hard blocks, or fluids.
     */
    private static boolean canSafelyClearState(LandingProbe probe, BlockState state, Predicate<Block> targetMatcher, Block veinBlock) {
        if (state.isAir()) return false;
        if (!state.getFluidState().isEmpty()) return false;
        if (state.hasBlockEntity()) return false;
        float destroySpeed = state.getDestroySpeed(probe.level, probe.mutable);
        if (destroySpeed < 0.0F || destroySpeed > 4.5F) return false;
        if (FarmGuard.isFarmBlock(probe.level, probe.mutable)) return false;
        Block block = state.getBlock();
        if (block == veinBlock || targetMatcher.test(block)) return false;
        return !VeinMiningLogic.isProtectedOreOrConfigured(block);
    }

    private static boolean canSafelyClear(LandingProbe probe, int x, int y, int z, Predicate<Block> targetMatcher, Block veinBlock) {
        if (!probe.isInsideY(y)) return false;
        return canSafelyClearState(probe, probe.getBlockState(x, y, z), targetMatcher, veinBlock);
    }

    private static LandingSpot findSafeLandingSpot(
            ServerLevel level,
            int tx,
            int ty,
            int tz,
            Predicate<Block> targetMatcher,
            Block veinBlock,
            boolean oneByOne,
            boolean allocateSpot
    ) {
        LandingProbe probe = LANDING_PROBE;
        probe.begin(level);
        try {
            // Priority 1A: Existing grounded dry 2-block air pocket adjacent to the vein (zero blocks cleared).
            // Records any passable non-lava (e.g. water) feet candidates in a bitmask so Priority 1B skips solid stone!
            int waterCandidateMask = 0;
            for (int dyIdx = 0; dyIdx < DY_OFFSETS.length; dyIdx++) {
                int fy = ty + DY_OFFSETS[dyIdx];
                if (!probe.isInsideY(fy) || !probe.isInsideY(fy + 1)) continue;
                for (int d = 0; d < HORIZONTAL_DIRS.length; d++) {
                    Direction dir = HORIZONTAL_DIRS[d];
                    int fx = tx + dir.getStepX();
                    int fz = tz + dir.getStepZ();
                    BlockState feetState = probe.getBlockState(fx, fy, fz);
                    if (!feetState.getCollisionShape(level, probe.mutable).isEmpty()) continue;

                    var feetFluid = feetState.getFluidState();
                    if (feetFluid.is(FluidTags.LAVA)) continue;
                    if (!feetFluid.isEmpty()) {
                        waterCandidateMask |= (1 << (dyIdx * 4 + d));
                        continue;
                    }

                    BlockState headState = probe.getBlockState(fx, fy + 1, fz);
                    if (!headState.getCollisionShape(level, probe.mutable).isEmpty()) continue;
                    var headFluid = headState.getFluidState();
                    if (headFluid.is(FluidTags.LAVA)) continue;
                    if (!headFluid.isEmpty()) {
                        waterCandidateMask |= (1 << (dyIdx * 4 + d));
                        continue;
                    }

                    if (hasSolidGround(probe, fx, fy - 1, fz) && !hasLavaDanger(probe, fx, fy, fz)) {
                        return allocateSpot ? new LandingSpot(new BlockPos(fx, fy, fz), null, null, false) : LandingSpot.SAFE_MARKER;
                    }
                }
            }
            for (int dy : DY_OFFSETS) {
                int fy = ty + dy;
                if (!probe.isInsideY(fy) || !probe.isInsideY(fy + 1)) continue;
                for (int[] diag : DIAGONAL_OFFSETS) {
                    int fx = tx + diag[0];
                    int fz = tz + diag[1];
                    if (isPassableDry(probe, fx, fy, fz)
                            && isPassableDry(probe, fx, fy + 1, fz)
                            && hasSolidGround(probe, fx, fy - 1, fz)
                            && !hasLavaDanger(probe, fx, fy, fz)) {
                        return allocateSpot ? new LandingSpot(new BlockPos(fx, fy, fz), null, null, false) : LandingSpot.SAFE_MARKER;
                    }
                }
            }

            // Priority 1B: Existing grounded underwater (non-lava) pocket adjacent to the vein (skipped completely if no water pockets found)
            if (waterCandidateMask != 0) {
                while (waterCandidateMask != 0) {
                    int bit = Integer.numberOfTrailingZeros(waterCandidateMask);
                    waterCandidateMask &= (waterCandidateMask - 1);
                    int fy = ty + DY_OFFSETS[bit >> 2];
                    Direction dir = HORIZONTAL_DIRS[bit & 3];
                    int fx = tx + dir.getStepX();
                    int fz = tz + dir.getStepZ();
                    if (isPassableNonLava(probe, fx, fy + 1, fz)
                            && hasSolidGround(probe, fx, fy - 1, fz)
                            && !hasLavaDanger(probe, fx, fy, fz)) {
                        return allocateSpot ? new LandingSpot(new BlockPos(fx, fy, fz), null, null, false) : LandingSpot.SAFE_MARKER;
                    }
                }
            }

            // Priority 1C: Standing directly on top of the ore if open dry space above and solid ground below target
            int aboveY = ty + 1;
            if (probe.isInsideY(aboveY + 1)
                    && isPassableDry(probe, tx, aboveY, tz)
                    && isPassableDry(probe, tx, aboveY + 1, tz)
                    && hasSolidGround(probe, tx, ty - 1, tz)
                    && !hasLavaDanger(probe, tx, ty, tz)
                    && !hasLavaDanger(probe, tx, aboveY, tz)) {
                return allocateSpot ? new LandingSpot(new BlockPos(tx, aboveY, tz), null, null, false) : LandingSpot.SAFE_MARKER;
            }

            // Priority 2A: Buried vein — stand at (target, target.above()) without overwriting protected blocks or other ores
            if (probe.isInsideY(aboveY) && hasSafeFloorBelow(probe, tx, ty, tz, 3) && !hasLavaDanger(probe, tx, ty, tz)) {
                BlockState aboveState = probe.getBlockState(tx, aboveY, tz);
                if (aboveState.getCollisionShape(level, probe.mutable).isEmpty() && aboveState.getFluidState().isEmpty()) {
                    return allocateSpot ? new LandingSpot(new BlockPos(tx, ty, tz), null, null, false) : LandingSpot.SAFE_MARKER;
                }
                if (!oneByOne && aboveState.is(veinBlock) && VeinMiningLogic.getEffectiveAutoMineLimit(veinBlock) >= 2) {
                    // Both target and target.above() belong to the same vein — mine first so both drop cleanly!
                    return allocateSpot ? new LandingSpot(new BlockPos(tx, ty, tz), null, null, true) : LandingSpot.SAFE_MARKER;
                }
                if (canSafelyClearState(probe, aboveState, targetMatcher, veinBlock)) {
                    return allocateSpot
                            ? new LandingSpot(new BlockPos(tx, ty, tz), new BlockPos(tx, aboveY, tz), null, false)
                            : LandingSpot.SAFE_MARKER;
                }
            }

            // Priority 2B: Carve a safe soft-terrain 2-block standing spot beside target (when target.above() is protected/ore/bedrock)
            for (int dy : DY_OFFSETS) {
                int fy = ty + dy;
                int hy = fy + 1;
                if (!probe.isInsideY(fy) || !probe.isInsideY(hy)) continue;
                for (Direction dir : HORIZONTAL_DIRS) {
                    int fx = tx + dir.getStepX();
                    int fz = tz + dir.getStepZ();
                    if (!hasSolidGround(probe, fx, fy - 1, fz) || hasLavaDanger(probe, fx, fy, fz)) continue;

                    BlockState feetState = probe.getBlockState(fx, fy, fz);
                    boolean feetClear = feetState.getCollisionShape(level, probe.mutable).isEmpty() && feetState.getFluidState().isEmpty();
                    if (!feetClear && !canSafelyClearState(probe, feetState, targetMatcher, veinBlock)) continue;

                    BlockState headState = probe.getBlockState(fx, hy, fz);
                    boolean headClear = headState.getCollisionShape(level, probe.mutable).isEmpty() && headState.getFluidState().isEmpty();
                    if (!headClear && !canSafelyClearState(probe, headState, targetMatcher, veinBlock)) continue;

                    if (!allocateSpot) {
                        return LandingSpot.SAFE_MARKER;
                    }
                    BlockPos feet = new BlockPos(fx, fy, fz);
                    BlockPos clear1 = feetClear ? null : feet;
                    BlockPos clear2 = headClear ? null : new BlockPos(fx, hy, fz);
                    return new LandingSpot(feet, clear1, clear2, false);
                }
            }

            return null;
        } finally {
            probe.end();
        }
    }

    private static void executeTeleportAndMine(ServerPlayer player, ServerLevel level, BlockPos target, Block targetBlock, Predicate<Block> targetMatcher, boolean oneByOne) {
        BlockState targetState = level.getBlockState(target);
        if (!targetState.is(targetBlock)) {
            player.sendSystemMessage(Component.literal("§cAutomine: Target vein was already mined."));
            return;
        }
        if (!VeinMiningLogic.canAutomine(player, targetState)) {
            player.sendSystemMessage(Component.literal("§cCannot automine: incorrect tool or low durability!"));
            return;
        }

        LandingSpot landing = findSafeLandingSpot(level, target.getX(), target.getY(), target.getZ(), targetMatcher, targetBlock, oneByOne, true);
        if (landing == null) {
            player.sendSystemMessage(Component.literal("§cAutomine aborted: no safe landing spot around the target vein."));
            return;
        }

        Vec3 dest = new Vec3(landing.feetPos.getX() + 0.5, landing.feetPos.getY(), landing.feetPos.getZ() + 0.5);

        if (landing.mineBeforeTeleport) {
            VeinMiningLogic.forceAutomineBlockBreak(level, player, target, targetState);
            LandingProbe probe = LANDING_PROBE;
            probe.begin(level);
            boolean safeAfterMine;
            try {
                safeAfterMine = isPassableNonLava(probe, landing.feetPos.getX(), landing.feetPos.getY(), landing.feetPos.getZ())
                        && isPassableNonLava(probe, landing.feetPos.getX(), landing.feetPos.getY() + 1, landing.feetPos.getZ());
            } finally {
                probe.end();
            }
            if (!safeAfterMine) {
                player.sendSystemMessage(Component.literal("§eAutomine mined part of the vein (skipped teleport to avoid suffocation)."));
                return;
            }
            player.teleport(new TeleportTransition(level, dest, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
            return;
        }

        if (landing.clearPos1 != null) {
            level.setBlock(landing.clearPos1, Blocks.AIR.defaultBlockState(), 3);
        }
        if (landing.clearPos2 != null) {
            level.setBlock(landing.clearPos2, Blocks.AIR.defaultBlockState(), 3);
        }

        player.teleport(new TeleportTransition(level, dest, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));

        if (oneByOne) {
            VeinMiningLogic.queueOneByOne(level, player, target, targetBlock);
        } else {
            VeinMiningLogic.forceAutomineBlockBreak(level, player, target, targetState);
        }
    }
}
