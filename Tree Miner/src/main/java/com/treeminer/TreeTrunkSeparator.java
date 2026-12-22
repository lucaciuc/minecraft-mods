package com.treeminer;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Arrays;

/**
 * Original zero-allocation {@code O(V + E)} touching-tree trunk separator using:
 * <ul>
 *   <li>A tight bounding-box {@code short[]} index grid (~500 B–9 KB) eliminating 100% of hash probes
 *       inside the 35-neighbor Dial's relaxation loop (falls back to sparse map only if volume &gt; 32,768).</li>
 *   <li>An intrusive doubly-linked 8-bucket Dial's shortest-path ring (no {@code PriorityQueue} or boxing).</li>
 *   <li>Upward-trunk root validation (requires a connected {@code dy == +1} log so Cherry/Acacia/Fancy Oak
 *       side branches resting on a steep hillside are never falsely split as a second tree).</li>
 * </ul>
 */
public final class TreeTrunkSeparator {
    private static final int BUCKET_COUNT = 8;
    private static final int BUCKET_MASK = BUCKET_COUNT - 1;
    private static final int MAX_GRID_VOLUME = 32768;

    private static final int COST_STRAIGHT_UP = 2;
    private static final int COST_SIDE_OR_UP = 3;
    private static final int COST_DOWN = 6;

    // 35-direction trunk offsets matching Phase 1 (dx=-1..1, dy=-1..2, dz=-1..1)
    private static final int[] OFF_X = new int[35];
    private static final int[] OFF_Y = new int[35];
    private static final int[] OFF_Z = new int[35];
    private static final int[] OFF_COST = new int[35];

    static {
        int idx = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    OFF_X[idx] = dx;
                    OFF_Y[idx] = dy;
                    OFF_Z[idx] = dz;
                    if (dx == 0 && dz == 0 && dy == 1) {
                        OFF_COST[idx] = COST_STRAIGHT_UP;
                    } else if (dy < 0) {
                        OFF_COST[idx] = COST_DOWN;
                    } else {
                        OFF_COST[idx] = COST_SIDE_OR_UP;
                    }
                    idx++;
                }
            }
        }
    }

    private static final class Scratch {
        final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        final int[] bucketHead = new int[BUCKET_COUNT];
        short[] posGrid = new short[2048];
        int[] gridReset = new int[256];
        Long2IntOpenHashMap sparsePosToIdx = null;

        int[] rootIndices = new int[32];
        int[] rootCluster = new int[32];
        int[] rootQueue = new int[32];
        int[] bestCost = new int[256];
        int[] owner = new int[256];
        int[] prev = new int[256];
        int[] next = new int[256];
        int[] inBucket = new int[256];

        Scratch() {
            Arrays.fill(posGrid, (short) -1);
        }

        short[] ensureGrid(int vol) {
            if (posGrid.length < vol) {
                int oldLen = posGrid.length;
                posGrid = Arrays.copyOf(posGrid, vol);
                Arrays.fill(posGrid, oldLen, vol, (short) -1);
            }
            return posGrid;
        }

        int[] ensureGridReset(int n) {
            if (gridReset.length < n) {
                gridReset = Arrays.copyOf(gridReset, Math.max(n, gridReset.length * 2));
            }
            return gridReset;
        }

        Long2IntOpenHashMap getSparseMap() {
            if (sparsePosToIdx == null) {
                sparsePosToIdx = new Long2IntOpenHashMap(256);
                sparsePosToIdx.defaultReturnValue(-1);
            }
            return sparsePosToIdx;
        }

        void ensureNodeCapacity(int n) {
            if (bestCost.length < n) {
                int cap = Math.max(n, bestCost.length * 2);
                bestCost = new int[cap];
                owner = new int[cap];
                prev = new int[cap];
                next = new int[cap];
                inBucket = new int[cap];
            }
        }

        void ensureRootCapacity(int r) {
            if (rootIndices.length < r) {
                int cap = Math.max(r, rootIndices.length * 2);
                rootIndices = Arrays.copyOf(rootIndices, cap);
                rootCluster = new int[cap];
                rootQueue = new int[cap];
            }
        }
    }

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private TreeTrunkSeparator() {
    }

    /**
     * Partitions connected logs in {@code logs[0..count)} by ground root clusters and compacts
     * only the logs belonging to {@code logs[0]}'s cluster into {@code logs[0..keptCount)}.
     */
    public static int separate(Level level, long[] logs, int count, int speciesId, LongArrayList rejectedLogsOut) {
        if (count < 4) {
            return count;
        }

        Scratch s = SCRATCH.get();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            long p = logs[i];
            int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
            if (x < minX) minX = x; if (x > maxX) maxX = x;
            if (y < minY) minY = y; if (y > maxY) maxY = y;
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
        }

        int sx = maxX - minX + 1;
        int sy = maxY - minY + 1;
        int sz = maxZ - minZ + 1;
        int area = sx * sy;
        long volLong = (long) area * sz;
        boolean useGrid = volLong > 0L && volLong <= MAX_GRID_VOLUME && count <= Short.MAX_VALUE;
        int gridVol = useGrid ? (int) volLong : 0;

        short[] grid = useGrid ? s.ensureGrid(gridVol) : null;
        int[] gridReset = useGrid ? s.ensureGridReset(count) : null;
        Long2IntOpenHashMap sparseMap = useGrid ? null : s.getSparseMap();

        try {
            if (useGrid) {
                for (int i = 0; i < count; i++) {
                    long p = logs[i];
                    int gIdx = (BlockPos.getX(p) - minX) + (BlockPos.getY(p) - minY) * sx + (BlockPos.getZ(p) - minZ) * area;
                    grid[gIdx] = (short) i;
                    gridReset[i] = gIdx;
                }
            } else {
                sparseMap.clear();
                for (int i = 0; i < count; i++) {
                    sparseMap.put(logs[i], i);
                }
            }

            // Step 1: Identify true trunk roots (resting on soil AND extending upward by >= 1 log
            // so a Cherry/Acacia/Fancy Oak side branch resting on a steep hill is never falsely split!)
            int rootCount = 0;
            boolean isMangrove = (speciesId == TreeSpeciesCache.SPECIES_MANGROVE);
            LevelChunk cachedChunk = null;
            long cachedChunkKey = Long.MIN_VALUE;
            BlockPos.MutableBlockPos mut = s.mut;

            for (int i = 0; i < count; i++) {
                long p = logs[i];
                int x = BlockPos.getX(p);
                int y = BlockPos.getY(p);
                int z = BlockPos.getZ(p);

                // Stacked above another log of this component -> never a ground root
                if (lookupNode(x, y - 1, z, minX, maxX, minY, maxY, minZ, maxZ, sx, area, useGrid, grid, sparseMap) != -1) {
                    continue;
                }

                // Hillside branch-tip filter: a real trunk root extends upward (dy == +1)
                if (!hasUpwardLogNeighbor(x, y, z, minX, maxX, minY, maxY, minZ, maxZ, sx, area, useGrid, grid, sparseMap)) {
                    continue;
                }

                int cx = x >> 4;
                int cz = z >> 4;
                long ck = ChunkPos.pack(cx, cz);
                if (ck != cachedChunkKey) {
                    cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                    cachedChunkKey = ck;
                }
                if (cachedChunk == null) continue;

                mut.set(x, y - 1, z);
                BlockState below = cachedChunk.getBlockState(mut);
                boolean rooted = TreeSpeciesCache.isNaturalSoil(below);
                if (!rooted && isMangrove && TreeSpeciesCache.isMangroveRoots(below.getBlock())) {
                    for (int dy = 2; dy <= 7; dy++) {
                        mut.set(x, y - dy, z);
                        BlockState check = cachedChunk.getBlockState(mut);
                        if (TreeSpeciesCache.isNaturalSoil(check)) {
                            rooted = true;
                            break;
                        }
                        if (!TreeSpeciesCache.isMangroveRoots(check.getBlock()) && check.getFluidState().isEmpty() && !check.isAir()) {
                            break;
                        }
                    }
                }

                if (rooted) {
                    s.ensureRootCapacity(rootCount + 1);
                    s.rootIndices[rootCount++] = i;
                }
            }

            if (rootCount <= 1) {
                return count;
            }

            // Step 2: Cluster adjacent roots (2x2 trunks & sloped bases -> 1 cluster)
            int horizRadius = isMangrove ? 2 : 1;
            Arrays.fill(s.rootCluster, 0, rootCount, -1);
            int clusterCount = 0;

            for (int r = 0; r < rootCount; r++) {
                if (s.rootCluster[r] != -1) continue;
                int cid = clusterCount++;
                s.rootCluster[r] = cid;
                int qHead = 0, qTail = 0;
                s.rootQueue[qTail++] = r;

                while (qHead < qTail) {
                    int curR = s.rootQueue[qHead++];
                    long cp = logs[s.rootIndices[curR]];
                    int cx = BlockPos.getX(cp), cy = BlockPos.getY(cp), cz = BlockPos.getZ(cp);

                    for (int other = 0; other < rootCount; other++) {
                        if (s.rootCluster[other] != -1) continue;
                        long op = logs[s.rootIndices[other]];
                        if (Math.abs(BlockPos.getX(op) - cx) <= horizRadius
                                && Math.abs(BlockPos.getZ(op) - cz) <= horizRadius
                                && Math.abs(BlockPos.getY(op) - cy) <= 2) {
                            s.rootCluster[other] = cid;
                            s.rootQueue[qTail++] = other;
                        }
                    }
                }
            }

            if (clusterCount <= 1) {
                return count;
            }

            // Step 3: Multi-source directional Dial's bucketed shortest-path partitioning (0 hashing when useGrid!)
            s.ensureNodeCapacity(count);
            int[] bestCost = s.bestCost;
            int[] owner = s.owner;
            int[] prev = s.prev;
            int[] next = s.next;
            int[] inBucket = s.inBucket;
            int[] bucketHead = s.bucketHead;

            Arrays.fill(bestCost, 0, count, Integer.MAX_VALUE);
            Arrays.fill(owner, 0, count, -1);
            Arrays.fill(prev, 0, count, -1);
            Arrays.fill(next, 0, count, -1);
            Arrays.fill(inBucket, 0, count, -1);
            Arrays.fill(bucketHead, -1);

            int remaining = 0;
            for (int r = 0; r < rootCount; r++) {
                int node = s.rootIndices[r];
                bestCost[node] = 0;
                owner[node] = s.rootCluster[r];
                int oldHead = bucketHead[0];
                next[node] = oldHead;
                prev[node] = -1;
                if (oldHead != -1) prev[oldHead] = node;
                bucketHead[0] = node;
                inBucket[node] = 0;
                remaining++;
            }

            int currentCost = 0;
            while (remaining > 0) {
                int b = currentCost & BUCKET_MASK;
                while (bucketHead[b] == -1) {
                    currentCost++;
                    b = currentCost & BUCKET_MASK;
                }

                int u = bucketHead[b];
                int nxt = next[u];
                bucketHead[b] = nxt;
                if (nxt != -1) prev[nxt] = -1;
                prev[u] = -1;
                next[u] = -1;
                inBucket[u] = -1;
                remaining--;

                int uCost = bestCost[u];
                int uOwner = owner[u];
                long up = logs[u];
                int ux = BlockPos.getX(up), uy = BlockPos.getY(up), uz = BlockPos.getZ(up);

                for (int d = 0; d < 35; d++) {
                    int v = lookupNode(
                            ux + OFF_X[d], uy + OFF_Y[d], uz + OFF_Z[d],
                            minX, maxX, minY, maxY, minZ, maxZ, sx, area, useGrid, grid, sparseMap
                    );
                    if (v == -1) continue;

                    int newCost = uCost + OFF_COST[d];
                    int prevBest = bestCost[v];
                    if (newCost < prevBest || (newCost == prevBest && uOwner < owner[v])) {
                        bestCost[v] = newCost;
                        owner[v] = uOwner;

                        int oldB = inBucket[v];
                        if (oldB != -1) {
                            int pNode = prev[v];
                            int nNode = next[v];
                            if (pNode != -1) next[pNode] = nNode;
                            else bucketHead[oldB] = nNode;
                            if (nNode != -1) prev[nNode] = pNode;
                            prev[v] = -1;
                            next[v] = -1;
                        } else {
                            remaining++;
                        }

                        int newB = newCost & BUCKET_MASK;
                        int headV = bucketHead[newB];
                        next[v] = headV;
                        prev[v] = -1;
                        if (headV != -1) prev[headV] = v;
                        bucketHead[newB] = v;
                        inBucket[v] = newB;
                    }
                }
            }

            int originCluster = owner[0];
            if (originCluster == -1) {
                return count;
            }

            int kept = 0;
            for (int i = 0; i < count; i++) {
                if (owner[i] == originCluster) {
                    logs[kept++] = logs[i];
                } else if (rejectedLogsOut != null) {
                    rejectedLogsOut.add(logs[i]);
                }
            }
            return kept;
        } finally {
            if (useGrid) {
                if (count > (gridVol >>> 2)) {
                    Arrays.fill(grid, 0, gridVol, (short) -1);
                } else {
                    for (int i = 0; i < count; i++) {
                        grid[gridReset[i]] = -1;
                    }
                }
            } else if (sparseMap != null) {
                sparseMap.clear();
            }
        }
    }

    private static int lookupNode(
            int x, int y, int z,
            int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            int sx, int area, boolean useGrid, short[] grid, Long2IntOpenHashMap sparseMap
    ) {
        if (x < minX || x > maxX || y < minY || y > maxY || z < minZ || z > maxZ) return -1;
        if (useGrid) {
            return grid[(x - minX) + (y - minY) * sx + (z - minZ) * area];
        }
        return sparseMap.get(BlockPos.asLong(x, y, z));
    }

    private static boolean hasUpwardLogNeighbor(
            int x, int y, int z,
            int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            int sx, int area, boolean useGrid, short[] grid, Long2IntOpenHashMap sparseMap
    ) {
        int ny = y + 1;
        if (ny > maxY) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (lookupNode(x + dx, ny, z + dz, minX, maxX, minY, maxY, minZ, maxZ, sx, area, useGrid, grid, sparseMap) != -1) {
                    return true;
                }
            }
        }
        return false;
    }
}
