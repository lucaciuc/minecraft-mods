package com.oresglow.client;

import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lock-free client-side cache of wall-occluded radiant ore light per 16x16x16 chunk section.
 *
 * <ul>
 *   <li>Populated off-thread at zero render-thread cost by {@code SodiumLevelSliceMixin} during chunk meshing.</li>
 *   <li>Falls back cleanly to a lazy on-demand micro-BFS for all-air cavern sections (which Sodium skips meshing)
 *       and for pure-vanilla rendering without Sodium.</li>
 *   <li>Strictly bounded to loaded chunks via {@link #onChunkUnload} and cleared on disconnect or toggle.</li>
 * </ul>
 */
public final class OresglowLightCache {
    private static final int SIDE = 48;
    private static final int QUEUE_SIZE = 1 << 17;
    private static final int QUEUE_MASK = QUEUE_SIZE - 1;
    private static final int[] DX = {1, -1, 0, 0, 0, 0};
    private static final int[] DY = {0, 0, 1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 0, 0, 1, -1};
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final byte[] EMPTY = new byte[0];

    private static final ConcurrentHashMap<Long, byte[]> SECTIONS = new ConcurrentHashMap<>();

    private static final class LocalWorkspace {
        final int[] lightBuf = new int[SIDE * SIDE * SIDE];
        final int[] queue = new int[QUEUE_SIZE];
        final LevelChunkSection[] sections = new LevelChunkSection[27];
        int gen = 0;
    }

    private static final ThreadLocal<LocalWorkspace> WORKSPACE = ThreadLocal.withInitial(LocalWorkspace::new);

    private OresglowLightCache() {}

    public static void putSection(long sectionKey, byte[] light4096) {
        SECTIONS.put(sectionKey, light4096);
    }

    public static void markEmpty(long sectionKey) {
        SECTIONS.put(sectionKey, EMPTY);
    }

    public static void invalidateWithNeighbors(int secX, int secY, int secZ) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    SECTIONS.remove(SectionPos.asLong(secX + dx, secY + dy, secZ + dz));
                }
            }
        }
    }

    public static boolean hasLightNear(int secX, int secY, int secZ) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    byte[] data = SECTIONS.get(SectionPos.asLong(secX + dx, secY + dy, secZ + dz));
                    if (data != null && data.length > 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static void onChunkUnload(int chunkX, int chunkZ, int minSectionY, int maxSectionY) {
        for (int sy = minSectionY; sy <= maxSectionY; sy++) {
            SECTIONS.remove(SectionPos.asLong(chunkX, sy, chunkZ));
        }
    }

    public static void clear() {
        SECTIONS.clear();
    }

    public static int getBlockLight(ClientLevel level, int x, int y, int z) {
        if (!OresglowState.enabled || !OresglowState.radiantMode) {
            return 0;
        }
        int sx = x >> 4;
        int sy = y >> 4;
        int sz = z >> 4;
        long key = SectionPos.asLong(sx, sy, sz);
        byte[] data = SECTIONS.get(key);
        if (data == null) {
            data = computeSectionFromClientLevel(level, sx, sy, sz);
            if (data == null) {
                return 0;
            }
            SECTIONS.put(key, data);
        }
        if (data.length == 0) {
            return 0;
        }
        return data[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)] & 0xFF;
    }

    /**
     * Lazy on-demand 3D wall-occluded BFS for sections Sodium did not mesh (e.g., all-air cavern sections
     * directly above/beside glowing ores, or pure vanilla mode without Sodium).
     * Returns {@code null} if the center chunk isn't loaded yet, {@link #EMPTY} if no radiant light reaches
     * the section, or a compact {@code byte[4096]} of radiant block-light values.
     */
    private static byte[] computeSectionFromClientLevel(ClientLevel level, int centerSx, int centerSy, int centerSz) {
        if (level.getChunkSource().getChunkNow(centerSx, centerSz) == null) {
            return null;
        }
        LocalWorkspace ws = WORKSPACE.get();
        LevelChunkSection[] sections = ws.sections;
        Arrays.fill(sections, null);

        boolean anyOre = false;
        int secMask = 0;
        for (int dcx = -1; dcx <= 1; dcx++) {
            for (int dcz = -1; dcz <= 1; dcz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(centerSx + dcx, centerSz + dcz);
                if (chunk == null) {
                    continue;
                }
                LevelChunkSection[] chunkSections = chunk.getSections();
                for (int dsy = -1; dsy <= 1; dsy++) {
                    int secIdx = level.getSectionIndexFromSectionY(centerSy + dsy);
                    if (secIdx < 0 || secIdx >= chunkSections.length) {
                        continue;
                    }
                    LevelChunkSection sec = chunkSections[secIdx];
                    if (sec == null || sec.hasOnlyAir()) {
                        continue;
                    }
                    int s = (dsy + 1) * 9 + (dcz + 1) * 3 + (dcx + 1);
                    sections[s] = sec;
                    if (sec.maybeHas(OresglowCache::isGlowing)) {
                        secMask |= (1 << s);
                        anyOre = true;
                    }
                }
            }
        }
        if (!anyOre) {
            return EMPTY;
        }

        ws.gen++;
        if (ws.gen >= 0x0FFFFFF0) {
            Arrays.fill(ws.lightBuf, 0);
            ws.gen = 1;
        }
        int gen = ws.gen;
        int genShift = gen << 4;
        int[] lightBuf = ws.lightBuf;
        int[] queue = ws.queue;
        int qHead = 0;
        int qTail = 0;

        int maxGlow = OresglowState.glowLevel;
        int minC = Math.max(0, 16 - maxGlow);
        int maxC = Math.min(47, 31 + maxGlow);

        for (int s = 0; s < 27; s++) {
            if ((secMask & (1 << s)) == 0) {
                continue;
            }
            int sy = s / 9;
            int rem = s - sy * 9;
            int sz = rem / 3;
            int sx = rem - sz * 3;
            int baseX = sx << 4;
            int baseY = sy << 4;
            int baseZ = sz << 4;

            int bx0 = Math.max(0, minC - baseX);
            int bx1 = Math.min(15, maxC - baseX);
            int by0 = Math.max(0, minC - baseY);
            int by1 = Math.min(15, maxC - baseY);
            int bz0 = Math.max(0, minC - baseZ);
            int bz1 = Math.min(15, maxC - baseZ);
            if (bx0 > bx1 || by0 > by1 || bz0 > bz1) {
                continue;
            }

            LevelChunkSection sec = sections[s];
            for (int by = by0; by <= by1; by++) {
                int ly = baseY + by;
                for (int bz = bz0; bz <= bz1; bz++) {
                    int lz = baseZ + bz;
                    for (int bx = bx0; bx <= bx1; bx++) {
                        BlockState st = sec.getBlockState(bx, by, bz);
                        int oreStrength = OresglowCache.getRadiantStrength(st);
                        if (oreStrength <= 1) {
                            continue;
                        }
                        int lx = baseX + bx;
                        for (int d = 0; d < 6; d++) {
                            int nx = lx + DX[d];
                            int ny = ly + DY[d];
                            int nz = lz + DZ[d];
                            if (nx < minC || nx > maxC || ny < minC || ny > maxC || nz < minC || nz > maxC) {
                                continue;
                            }
                            BlockState ns = getState48(sections, nx, ny, nz);
                            if (isOpaque(ns)) {
                                continue;
                            }
                            int drop = Math.max(1, ns.getLightDampening());
                            int nextL = oreStrength - drop;
                            if (nextL <= 0) {
                                continue;
                            }
                            int nIdx = (ny * SIDE + nz) * SIDE + nx;
                            int prev = lightBuf[nIdx];
                            int prevL = ((prev >>> 4) == gen) ? (prev & 0xF) : 0;
                            if (nextL > prevL) {
                                lightBuf[nIdx] = genShift | nextL;
                                if ((qTail - qHead) < QUEUE_SIZE) {
                                    queue[qTail++ & QUEUE_MASK] = nx | (ny << 6) | (nz << 12);
                                }
                            }
                        }
                    }
                }
            }
        }

        if (qTail == 0) {
            return EMPTY;
        }

        while (qHead < qTail) {
            int packedCoord = queue[qHead++ & QUEUE_MASK];
            int x = packedCoord & 63;
            int y = (packedCoord >>> 6) & 63;
            int z = (packedCoord >>> 12) & 63;
            int curL = lightBuf[(y * SIDE + z) * SIDE + x] & 0xF;
            if (curL <= 1) {
                continue;
            }

            for (int d = 0; d < 6; d++) {
                int nx = x + DX[d];
                int ny = y + DY[d];
                int nz = z + DZ[d];
                if (nx < minC || nx > maxC || ny < minC || ny > maxC || nz < minC || nz > maxC) {
                    continue;
                }
                int distToBox = (nx < 16 ? 16 - nx : (nx > 31 ? nx - 31 : 0))
                        + (ny < 16 ? 16 - ny : (ny > 31 ? ny - 31 : 0))
                        + (nz < 16 ? 16 - nz : (nz > 31 ? nz - 31 : 0));
                if (distToBox >= curL) {
                    continue;
                }
                BlockState ns = getState48(sections, nx, ny, nz);
                if (isOpaque(ns)) {
                    continue;
                }
                int drop = Math.max(1, ns.getLightDampening());
                int nextL = curL - drop;
                if (nextL <= 0) {
                    continue;
                }
                int nIdx = (ny * SIDE + nz) * SIDE + nx;
                int prev = lightBuf[nIdx];
                int prevL = ((prev >>> 4) == gen) ? (prev & 0xF) : 0;
                if (nextL > prevL) {
                    lightBuf[nIdx] = genShift | nextL;
                    if ((qTail - qHead) < QUEUE_SIZE) {
                        queue[qTail++ & QUEUE_MASK] = nx | (ny << 6) | (nz << 12);
                    }
                }
            }
        }

        byte[] out = null;
        for (int by = 0; by < 16; by++) {
            int rowBase = ((by + 16) * SIDE);
            int outY = by << 8;
            for (int bz = 0; bz < 16; bz++) {
                int lineBase = (rowBase + (bz + 16)) * SIDE + 16;
                int outYZ = outY | (bz << 4);
                for (int bx = 0; bx < 16; bx++) {
                    int packed = lightBuf[lineBase + bx];
                    if ((packed >>> 4) == gen) {
                        int rad = packed & 0xF;
                        if (rad > 0) {
                            if (out == null) {
                                out = new byte[4096];
                            }
                            out[outYZ | bx] = (byte) rad;
                        }
                    }
                }
            }
        }
        return out != null ? out : EMPTY;
    }

    private static BlockState getState48(LevelChunkSection[] sections, int lx, int ly, int lz) {
        int sIdx = (ly >> 4) * 9 + (lz >> 4) * 3 + (lx >> 4);
        LevelChunkSection sec = sections[sIdx];
        return sec != null ? sec.getBlockState(lx & 15, ly & 15, lz & 15) : AIR;
    }

    private static boolean isOpaque(BlockState state) {
        return state.isSolidRender() && !state.isLightPermeable();
    }
}
