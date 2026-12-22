package com.oresglow.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import com.oresglow.client.OresglowLightCache;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;

/**
 * Purely client-side, wall-occluded radiant ore lighting inside Sodium's LevelSlice.
 * - Uses ClonedChunkSection palette maybeHas() to skip non-ore sections in nanoseconds.
 * - Uses a per-worker generation-stamped buffer (zero GC, zero Arrays.fill between chunks).
 * - Never touches ServerLevel, BlockStateBase.lightEmission, mob spawning, ice/snow, or world saves.
 */
@Mixin(value = LevelSlice.class, remap = false)
public abstract class SodiumLevelSliceMixin {
    @Unique
    private static final int SIDE = 48;
    @Unique
    private static final int QUEUE_SIZE = 1 << 17; // 131,072 ring buffer
    @Unique
    private static final int QUEUE_MASK = QUEUE_SIZE - 1;
    @Unique
    private static final int[] DX = {1, -1, 0, 0, 0, 0};
    @Unique
    private static final int[] DY = {0, 0, 1, -1, 0, 0};
    @Unique
    private static final int[] DZ = {0, 0, 0, 0, 1, -1};
    @Unique
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    @Shadow
    private int originBlockX;
    @Shadow
    private int originBlockY;
    @Shadow
    private int originBlockZ;

    @Unique
    private int[] oresglow$radiantLight;
    @Unique
    private int[] oresglow$bfsQueue;
    @Unique
    private int oresglow$gen = 0;
    @Unique
    private boolean oresglow$hasRadiant = false;

    @Inject(method = "copyData", at = @At("TAIL"))
    private void oresglow$computeRadiantLight(ChunkRenderContext context, CallbackInfo ci) {
        if (!OresglowState.enabled || !OresglowState.radiantMode) {
            this.oresglow$hasRadiant = false;
            return;
        }
        ClonedChunkSection[] sections = context.getSections();
        if (sections == null || sections.length < 27) {
            this.oresglow$hasRadiant = false;
            return;
        }

        // Fast palette-level pre-check across all 27 sections (~135ns when no ores present)
        boolean anyOre = false;
        int secMask = 0;
        for (int s = 0; s < 27; s++) {
            ClonedChunkSection sec = sections[s];
            if (sec != null) {
                PalettedContainerRO<BlockState> blockData = sec.getBlockData();
                if (blockData != null && blockData.maybeHas(OresglowCache::isGlowing)) {
                    secMask |= (1 << s);
                    anyOre = true;
                }
            }
        }
        if (!anyOre) {
            this.oresglow$hasRadiant = false;
            OresglowLightCache.markEmpty(context.getOrigin().asLong());
            return;
        }

        if (this.oresglow$radiantLight == null) {
            this.oresglow$radiantLight = new int[SIDE * SIDE * SIDE];
            this.oresglow$bfsQueue = new int[QUEUE_SIZE];
        }
        this.oresglow$gen++;
        if (this.oresglow$gen >= 0x0FFFFFF0) {
            Arrays.fill(this.oresglow$radiantLight, 0);
            this.oresglow$gen = 1;
        }

        int gen = this.oresglow$gen;
        int genShift = gen << 4;
        int[] lightBuf = this.oresglow$radiantLight;
        int[] queue = this.oresglow$bfsQueue;
        int qHead = 0;
        int qTail = 0;

        int maxGlow = OresglowState.glowLevel;
        int minC = Math.max(0, 14 - maxGlow);
        int maxC = Math.min(47, 33 + maxGlow);

        // Seed only exposed ore faces within reach of the [14..33] meshed chunk+border region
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

            PalettedContainerRO<BlockState> blockData = sections[s].getBlockData();
            for (int by = by0; by <= by1; by++) {
                int ly = baseY + by;
                for (int bz = bz0; bz <= bz1; bz++) {
                    int lz = baseZ + bz;
                    for (int bx = bx0; bx <= bx1; bx++) {
                        BlockState st = blockData.get(bx, by, bz);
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
                            BlockState ns = oresglow$getState48(sections, nx, ny, nz);
                            if (oresglow$isOpaque(ns)) {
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
            this.oresglow$hasRadiant = false;
            OresglowLightCache.markEmpty(context.getOrigin().asLong());
            return;
        }

        // Wall-occluded 3D BFS flood-fill with Manhattan-distance target pruning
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
                // Prune branches that cannot possibly reach the [14..33] output box with >= 1 light
                int distToBox = (nx < 14 ? 14 - nx : (nx > 33 ? nx - 33 : 0))
                        + (ny < 14 ? 14 - ny : (ny > 33 ? ny - 33 : 0))
                        + (nz < 14 ? 14 - nz : (nz > 33 ? nz - 33 : 0));
                if (distToBox >= curL) {
                    continue;
                }

                BlockState ns = oresglow$getState48(sections, nx, ny, nz);
                if (oresglow$isOpaque(ns)) {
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

        this.oresglow$hasRadiant = true;

        // Publish center 16x16x16 section [16..31] to OresglowLightCache for zero-cost entity/item/particle lighting
        byte[] centerData = null;
        for (int by = 0; by < 16; by++) {
            int rowBase = (by + 16) * SIDE;
            int outY = by << 8;
            for (int bz = 0; bz < 16; bz++) {
                int lineBase = (rowBase + (bz + 16)) * SIDE + 16;
                int outYZ = outY | (bz << 4);
                for (int bx = 0; bx < 16; bx++) {
                    int packed = lightBuf[lineBase + bx];
                    if ((packed >>> 4) == gen) {
                        int rad = packed & 0xF;
                        if (rad > 0) {
                            if (centerData == null) {
                                centerData = new byte[4096];
                            }
                            centerData[outYZ | bx] = (byte) rad;
                        }
                    }
                }
            }
        }
        long centerKey = context.getOrigin().asLong();
        if (centerData != null) {
            OresglowLightCache.putSection(centerKey, centerData);
        } else {
            OresglowLightCache.markEmpty(centerKey);
        }
    }

    @Inject(method = "reset", at = @At("TAIL"))
    private void oresglow$clearRadiantFlag(CallbackInfo ci) {
        this.oresglow$hasRadiant = false;
    }

    @ModifyReturnValue(method = "getBrightness", at = @At("RETURN"))
    private int oresglow$applyRadiantBlockLight(int original, LightLayer layer, BlockPos pos) {
        if (!this.oresglow$hasRadiant || layer != LightLayer.BLOCK || original >= 15) {
            return original;
        }
        int lx = pos.getX() - this.originBlockX;
        int ly = pos.getY() - this.originBlockY;
        int lz = pos.getZ() - this.originBlockZ;
        if ((lx | ly | lz) < 0 || lx >= SIDE || ly >= SIDE || lz >= SIDE) {
            return original;
        }
        int packed = this.oresglow$radiantLight[(ly * SIDE + lz) * SIDE + lx];
        if ((packed >>> 4) == this.oresglow$gen) {
            int rad = packed & 0xF;
            if (rad > original) {
                return rad;
            }
        }
        return original;
    }

    @Unique
    private static BlockState oresglow$getState48(ClonedChunkSection[] sections, int lx, int ly, int lz) {
        int sIdx = LevelSlice.getLocalSectionIndex(lx >> 4, ly >> 4, lz >> 4);
        ClonedChunkSection sec = sections[sIdx];
        if (sec == null) {
            return AIR;
        }
        PalettedContainerRO<BlockState> data = sec.getBlockData();
        return data != null ? data.get(lx & 15, ly & 15, lz & 15) : AIR;
    }

    @Unique
    private static boolean oresglow$isOpaque(BlockState state) {
        return state.isSolidRender() && !state.isLightPermeable();
    }
}
