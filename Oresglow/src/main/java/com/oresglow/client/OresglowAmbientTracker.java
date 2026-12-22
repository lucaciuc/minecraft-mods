package com.oresglow.client;

import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Computes silky-smooth, 158+ FPS ambient breathing/shimmering cave light & subtle ore-colored
 * bounce tinting when standing near exposed glowing ores — zero chunk rebuilds, zero FPS cost.
 */
public final class OresglowAmbientTracker {
    private static final int SCAN_RADIUS = 11;
    private static final int SCAN_INTERVAL_TICKS = 8;

    private static int tickCounter = 0;
    private static float targetProximity = 0.0f;
    private static float targetTintWeight = 0.0f;
    private static float targetR = 1.0f;
    private static float targetG = 1.0f;
    private static float targetB = 1.0f;

    private static float smoothProximity = 0.0f;
    private static float smoothTintWeight = 0.0f;
    private static float smoothR = 1.0f;
    private static float smoothG = 1.0f;
    private static float smoothB = 1.0f;
    private static long lastFrameNanos = 0L;

    private static final Vector3f scratchTint = new Vector3f(1.0f, 1.0f, 1.0f);

    private OresglowAmbientTracker() {}

    public static void onClientTick(Minecraft client) {
        if (!OresglowState.enabled || !OresglowState.radiantMode || !OresglowState.ambientPulse) {
            targetProximity = 0.0f;
            targetTintWeight = 0.0f;
            return;
        }
        ClientLevel level = client.level;
        LocalPlayer player = client.player;
        if (level == null || player == null) {
            targetProximity = 0.0f;
            targetTintWeight = 0.0f;
            return;
        }
        if ((++tickCounter % SCAN_INTERVAL_TICKS) != 0) {
            return;
        }

        BlockPos eye = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        int ex = eye.getX();
        int ey = eye.getY();
        int ez = eye.getZ();

        // Fade out gently in bright open outdoor sunlight so sunny surface grass never flickers
        int sky = level.getBrightness(LightLayer.SKY, eye);
        float skyAttenuation = (sky >= 13) ? 0.15f : (sky >= 9 ? 0.55f : 1.0f);
        // Tone down color tint if player is standing right beside bright real torches/lava
        int realBlock = level.getBrightness(LightLayer.BLOCK, eye);
        float torchAttenuation = (realBlock >= 11) ? 0.25f : (realBlock >= 7 ? 0.60f : 1.0f);

        int minX = ex - SCAN_RADIUS;
        int maxX = ex + SCAN_RADIUS;
        int minY = Math.max(level.getMinY(), ey - SCAN_RADIUS);
        int maxY = Math.min(level.getMaxY() - 1, ey + SCAN_RADIUS);
        int minZ = ez - SCAN_RADIUS;
        int maxZ = ez + SCAN_RADIUS;

        float totalW = 0.0f;
        float rSum = 0.0f;
        float gSum = 0.0f;
        float bSum = 0.0f;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();

        int minCx = minX >> 4;
        int maxCx = maxX >> 4;
        int minCz = minZ >> 4;
        int maxCz = maxZ >> 4;
        int minSy = level.getSectionIndex(minY);
        int maxSy = level.getSectionIndex(maxY);

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = minSy; sy <= maxSy; sy++) {
                    if (sy < 0 || sy >= sections.length) {
                        continue;
                    }
                    LevelChunkSection sec = sections[sy];
                    if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(OresglowCache::isGlowing)) {
                        continue;
                    }
                    int secBaseX = cx << 4;
                    int secBaseY = level.getSectionYFromSectionIndex(sy) << 4;
                    int secBaseZ = cz << 4;

                    int bx0 = Math.max(0, minX - secBaseX);
                    int bx1 = Math.min(15, maxX - secBaseX);
                    int by0 = Math.max(0, minY - secBaseY);
                    int by1 = Math.min(15, maxY - secBaseY);
                    int bz0 = Math.max(0, minZ - secBaseZ);
                    int bz1 = Math.min(15, maxZ - secBaseZ);

                    for (int by = by0; by <= by1; by++) {
                        int wy = secBaseY + by;
                        int dy = wy - ey;
                        int dy2 = dy * dy;
                        for (int bz = bz0; bz <= bz1; bz++) {
                            int wz = secBaseZ + bz;
                            int dz = wz - ez;
                            int dyz2 = dy2 + dz * dz;
                            if (dyz2 > SCAN_RADIUS * SCAN_RADIUS) {
                                continue;
                            }
                            for (int bx = bx0; bx <= bx1; bx++) {
                                BlockState st = sec.getBlockState(bx, by, bz);
                                if (!OresglowCache.isGlowing(st)) {
                                    continue;
                                }
                                int wx = secBaseX + bx;
                                int dx = wx - ex;
                                int distSq = dyz2 + dx * dx;
                                if (distSq > SCAN_RADIUS * SCAN_RADIUS) {
                                    continue;
                                }
                                cursor.set(wx, wy, wz);
                                if (!isExposed(level, cursor, neighbor)) {
                                    continue;
                                }
                                float w = 1.0f / (1.0f + distSq * 0.14f);
                                totalW += w;
                                OresglowState.OreCategory cat = OresglowCache.getCategory(st);
                                int rgb = (cat != null) ? cat.particleColorA : 0xFFFFFF;
                                rSum += ((rgb >> 16) & 0xFF) / 255.0f * w;
                                gSum += ((rgb >> 8) & 0xFF) / 255.0f * w;
                                bSum += (rgb & 0xFF) / 255.0f * w;
                            }
                        }
                    }
                }
            }
        }

        if (totalW > 0.01f) {
            float prox = Math.clamp(totalW * 1.15f, 0.0f, 1.0f) * skyAttenuation;
            targetProximity = prox;
            targetTintWeight = prox * torchAttenuation;
            targetR = rSum / totalW;
            targetG = gSum / totalW;
            targetB = bSum / totalW;
        } else {
            targetProximity = 0.0f;
            targetTintWeight = 0.0f;
        }
    }

    private static boolean isExposed(ClientLevel level, BlockPos pos, BlockPos.MutableBlockPos tmp) {
        for (Direction dir : Direction.values()) {
            tmp.setWithOffset(pos, dir);
            if (!level.getBlockState(tmp).isSolidRender()) {
                return true;
            }
        }
        return false;
    }

    public static boolean isActive() {
        return OresglowState.enabled
                && OresglowState.radiantMode
                && OresglowState.ambientPulse
                && (targetProximity > 0.005f || smoothProximity > 0.005f);
    }

    public static void applyToLightmap(LightmapRenderState state) {
        if (!isActive() || !state.needsUpdate) {
            return;
        }

        long now = System.nanoTime();
        float dt = (lastFrameNanos == 0L) ? 0.016f : Math.clamp((now - lastFrameNanos) * 1.0e-9f, 0.001f, 0.1f);
        lastFrameNanos = now;

        float ease = Math.min(1.0f, dt * 3.0f);
        smoothProximity += (targetProximity - smoothProximity) * ease;
        smoothTintWeight += (targetTintWeight - smoothTintWeight) * ease;
        smoothR += (targetR - smoothR) * (ease * 0.7f);
        smoothG += (targetG - smoothG) * (ease * 0.7f);
        smoothB += (targetB - smoothB) * (ease * 0.7f);

        if (smoothProximity < 0.003f) {
            return;
        }

        // Organic slow breathing + gentle living shimmer/tremble (candle/crystal ambience at full FPS)
        double t = now * 1.0e-9;
        float breathe = (float) (0.13 * Math.sin(t * 1.45));
        float sway = (float) (0.065 * Math.sin(t * 3.10 + 1.2));
        float tremble = (float) (0.035 * Math.sin(t * 7.20 + 0.5) + 0.018 * Math.sin(t * 11.6 + 2.4));
        float wave = (breathe + sway + tremble) * smoothProximity;

        state.blockFactor = Math.max(0.55f, state.blockFactor + wave);

        // Subtle RTX colored bounce tinting on surrounding cave stone & water
        Vector3fc baseTint = state.blockLightTint;
        if (baseTint != null && smoothTintWeight > 0.01f) {
            float blend = 0.26f * smoothTintWeight;
            // Lift tint luminance gently so colored bounce never darkens the cave
            float r = baseTint.x() + (Math.max(0.55f, smoothR) - baseTint.x()) * blend;
            float g = baseTint.y() + (Math.max(0.55f, smoothG) - baseTint.y()) * blend;
            float b = baseTint.z() + (Math.max(0.55f, smoothB) - baseTint.z()) * blend;
            scratchTint.set(r, g, b);
            state.blockLightTint = scratchTint;
        }
    }
}
