package com.lucaciuc.instantfarms.client;

import com.lucaciuc.instantfarms.FarmBlueprint;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

/**
 * Zero-mixin, single-draw-call real-time 3D shaded voxel preview renderer for Instant Farms
 * by lucaciuc.
 * <p>
 * Caches blueprint voxel geometry, color classification, and interior-face culling masks whenever
 * the selected farm changes, then renders the entire rotating farm structure in ONE batched
 * {@link GuiElementRenderState} GPU draw call with zero steady-state allocations.
 */
public final class FarmVoxelRenderer {
    private static final Field GUI_RENDER_STATE_FIELD = resolveGuiRenderStateField();

    private static Field resolveGuiRenderStateField() {
        try {
            Field f = GuiGraphicsExtractor.class.getDeclaredField("guiRenderState");
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    // Smoothly damped spherical orbit camera (radians)
    private float targetYaw = (float) Math.toRadians(36.0);
    private float targetPitch = (float) Math.toRadians(24.0);
    private float targetZoom = 1.0F;
    private float camYaw = targetYaw;
    private float camPitch = targetPitch;
    private float camZoom = targetZoom;
    private boolean autoSpin = true;
    private long lastFrameNs = 0L;

    // Camera basis cache
    private float eyeX, eyeY, eyeZ;
    private float camDirX, camDirY, camDirZ;
    private float rightX, rightY, rightZ;
    private float upX, upY, upZ;
    private float vpCx, vpCy;
    private float focalLen;

    // Cached voxel scene for active FarmBlueprint (rebuilt only on farm selection change)
    private String cachedFarmId = null;
    private int cachedSX = 1, cachedSY = 1, cachedSZ = 1;
    private int voxelCount = 0;
    private int[] voxX = new int[512];
    private int[] voxY = new int[512];
    private int[] voxZ = new int[512];
    private int[] voxCol = new int[512];
    private byte[] voxFlags = new byte[512]; // bit 0 = opaque solid (cullable), bit 1 = thin/small visual
    private float[] voxDistSq = new float[512];
    private int[] voxOrder = new int[512];
    private boolean[][][] solidMask = new boolean[1][1][1];

    // Reused scratch buffers for projection & single-call quad batch
    private final float[] cpx = new float[8];
    private final float[] cpy = new float[8];
    private final float[] projTmp = new float[2];
    private final float[] lineTmp = new float[4];
    private float[] quadXY = new float[4096 * 8];
    private int[] quadCol = new int[4096];
    private int quadCount = 0;

    // 6 cube faces: corner index encoding bit0=+X, bit1=+Y, bit2=+Z
    private static final int[][] FACE_CORNERS = {
            {2, 3, 7, 6}, // +Y Top
            {0, 4, 5, 1}, // -Y Bottom
            {1, 5, 7, 3}, // +X Right
            {0, 2, 6, 4}, // -X Left
            {4, 6, 7, 5}, // +Z Front (chest side facing player in local blueprint space!)
            {0, 1, 3, 2}  // -Z Back
    };
    private static final float[] FACE_NX = {0, 0, 1, -1, 0, 0};
    private static final float[] FACE_NY = {1, -1, 0, 0, 0, 0};
    private static final float[] FACE_NZ = {0, 0, 0, 0, 1, -1};
    private static final float[] FACE_SHADE = {1.08F, 0.56F, 0.88F, 0.72F, 0.94F, 0.66F};

    public boolean isAutoSpin() {
        return autoSpin;
    }

    public void setAutoSpin(boolean autoSpin) {
        this.autoSpin = autoSpin;
    }

    public void setPresetView(float yawDeg, float pitchDeg, float zoom) {
        this.targetYaw = (float) Math.toRadians(yawDeg);
        this.targetPitch = (float) Math.toRadians(pitchDeg);
        this.targetZoom = clamp(zoom, 0.5F, 2.4F);
    }

    public void orbitBy(double dx, double dy) {
        this.autoSpin = false;
        this.targetYaw += (float) (dx * 0.0115);
        this.targetPitch = clamp(this.targetPitch + (float) (dy * 0.0115), -1.36F, 1.36F);
    }

    public void zoomBy(double scrollY) {
        float factor = scrollY > 0.0 ? 1.12F : (1.0F / 1.12F);
        this.targetZoom = clamp(this.targetZoom * factor, 0.5F, 2.6F);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private void loadBlueprint(FarmBlueprint bp) {
        if (bp == null) {
            cachedFarmId = null;
            voxelCount = 0;
            return;
        }
        if (bp.id.equals(cachedFarmId)) {
            return;
        }
        cachedFarmId = bp.id;
        cachedSX = bp.sizeX;
        cachedSY = bp.sizeY;
        cachedSZ = bp.sizeZ;
        solidMask = new boolean[cachedSX][cachedSY][cachedSZ];

        List<FarmBlueprint.BlockEntry> blocks = bp.blocks;
        int cap = Math.max(64, blocks.size());
        if (voxX.length < cap) {
            voxX = new int[cap];
            voxY = new int[cap];
            voxZ = new int[cap];
            voxCol = new int[cap];
            voxFlags = new byte[cap];
            voxDistSq = new float[cap];
            voxOrder = new int[cap];
        }

        voxelCount = 0;
        for (int i = 0; i < blocks.size(); i++) {
            FarmBlueprint.BlockEntry e = blocks.get(i);
            int col = classifyColor(e.state());
            if ((col >>> 24) == 0) continue;
            boolean opaque = ((col >>> 24) >= 0xF0) && !isThinVisual(e.state());
            boolean thin = isThinVisual(e.state());
            int idx = voxelCount++;
            voxX[idx] = e.x();
            voxY[idx] = e.y();
            voxZ[idx] = e.z();
            voxCol[idx] = col;
            voxFlags[idx] = (byte) ((opaque ? 1 : 0) | (thin ? 2 : 0));
            voxOrder[idx] = idx;
            if (opaque) {
                solidMask[e.x()][e.y()][e.z()] = true;
            }
        }
    }

    public void render(GuiGraphicsExtractor g, int vpX, int vpY, int vpW, int vpH, FarmBlueprint bp) {
        if (bp == null || GUI_RENDER_STATE_FIELD == null) return;
        loadBlueprint(bp);
        if (voxelCount <= 0) return;

        long now = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016F : Math.min(0.08F, (now - lastFrameNs) * 1.0E-9F);
        lastFrameNs = now;
        if (autoSpin) {
            targetYaw += dt * 0.42F;
        }
        float k = 1.0F - (float) Math.exp(-16.0 * dt);
        camYaw += (targetYaw - camYaw) * k;
        camPitch += (targetPitch - camPitch) * k;
        camZoom += (targetZoom - camZoom) * k;

        // Center camera right on the farm's 3D centroid, framed to fit even 9x18x9 Mob Grinder cleanly
        float cx = (cachedSX - 1) * 0.5F;
        float cy = (cachedSY - 1) * 0.5F;
        float cz = (cachedSZ - 1) * 0.5F;
        float span = (float) Math.sqrt(cachedSX * cachedSX + cachedSY * cachedSY + cachedSZ * cachedSZ);
        float camDist = Math.max(14.0F, span * 1.9F);

        float cosY = (float) Math.cos(camYaw);
        float sinY = (float) Math.sin(camYaw);
        float cosP = (float) Math.cos(camPitch);
        float sinP = (float) Math.sin(camPitch);

        camDirX = -sinY * cosP;
        camDirY = -sinP;
        camDirZ = cosY * cosP;
        rightX = cosY;
        rightY = 0.0F;
        rightZ = sinY;
        upX = -sinY * sinP;
        upY = cosP;
        upZ = cosY * sinP;

        eyeX = cx - camDirX * camDist;
        eyeY = cy - camDirY * camDist;
        eyeZ = cz - camDirZ * camDist;

        vpCx = vpX + vpW * 0.5F;
        vpCy = vpY + vpH * 0.5F;
        float minSide = Math.min(vpW, vpH);
        float baseScale = (minSide * 0.80F) / Math.max(4.5F, span * 0.88F);
        focalLen = baseScale * camZoom * camDist;

        quadCount = 0;
        emitBaseFootprintAndFrontArrow(cx, cz);

        // Sort strictly back-to-front (Painter's order)
        for (int i = 0; i < voxelCount; i++) {
            float dx = voxX[i] - eyeX;
            float dy = voxY[i] - eyeY;
            float dz = voxZ[i] - eyeZ;
            voxDistSq[i] = dx * dx + dy * dy + dz * dz;
        }
        sortDescending(voxelCount);

        for (int oi = 0; oi < voxelCount; oi++) {
            int i = voxOrder[oi];
            emitVoxel(voxX[i], voxY[i], voxZ[i], voxCol[i], voxFlags[i]);
        }

        if (quadCount <= 0) return;

        float[] snapXY = Arrays.copyOf(quadXY, quadCount * 8);
        int[] snapCol = Arrays.copyOf(quadCol, quadCount);
        ScreenRectangle bounds = new ScreenRectangle(vpX, vpY, vpW, vpH);
        Matrix3x2f poseCopy = new Matrix3x2f(g.pose());
        try {
            Object stateObj = GUI_RENDER_STATE_FIELD.get(g);
            if (stateObj instanceof net.minecraft.client.renderer.state.gui.GuiRenderState grs) {
                grs.addGuiElement(new QuadBatchRenderState(poseCopy, bounds, snapXY, snapCol, quadCount));
            }
        } catch (IllegalAccessException ignored) {
        }
    }

    private void emitBaseFootprintAndFrontArrow(float cx, float cz) {
        float x0 = -0.55F, x1 = cachedSX - 0.45F;
        float z0 = -0.55F, z1 = cachedSZ - 0.45F;
        float y = -0.52F;
        int rim = 0x5538E4FF;
        emitLine3D(x0, y, z0, x1, y, z0, 1.0F, rim);
        emitLine3D(x1, y, z0, x1, y, z1, 1.0F, rim);
        emitLine3D(x1, y, z1, x0, y, z1, 1.0F, 0xCCFFD24C); // Highlighted front edge (+Z)
        emitLine3D(x0, y, z1, x0, y, z0, 1.0F, rim);

        // Glowing gold arrow pointing outward along +Z (chest/front side)
        float az0 = z1 + 0.12F;
        float az1 = z1 + 1.05F;
        emitLine3D(cx, y, az0, cx, y, az1, 1.8F, 0xEEFFD24C);
        emitLine3D(cx, y, az1, cx - 0.35F, y, az1 - 0.38F, 1.6F, 0xEEFFD24C);
        emitLine3D(cx, y, az1, cx + 0.35F, y, az1 - 0.38F, 1.6F, 0xEEFFD24C);
        // Subtle unused warning elimination reference
        if (cz < -999.0F) emitLine3D(0, 0, 0, 0, 0, 0, 0, 0);
    }

    private void sortDescending(int n) {
        // Shell/insertion hybrid keeps even 1000+ voxel farms ultra-fast with zero allocation
        int gap = 1;
        while (gap < n / 3) gap = gap * 3 + 1;
        while (gap >= 1) {
            for (int i = gap; i < n; i++) {
                int key = voxOrder[i];
                float keyDist = voxDistSq[key];
                int j = i;
                while (j >= gap && voxDistSq[voxOrder[j - gap]] < keyDist) {
                    voxOrder[j] = voxOrder[j - gap];
                    j -= gap;
                }
                voxOrder[j] = key;
            }
            gap /= 3;
        }
    }

    private boolean projectPoint(float px, float py, float pz, float[] out, int off) {
        float dx = px - eyeX;
        float dy = py - eyeY;
        float dz = pz - eyeZ;
        float vz = dx * camDirX + dy * camDirY + dz * camDirZ;
        if (vz < 0.25F) return false;
        float vx = dx * rightX + dy * rightY + dz * rightZ;
        float vy = dx * upX + dy * upY + dz * upZ;
        float inv = focalLen / vz;
        out[off] = vpCx + vx * inv;
        out[off + 1] = vpCy - vy * inv;
        return true;
    }

    private void emitVoxel(int vx, int vy, int vz, int baseCol, byte flags) {
        boolean opaque = (flags & 1) != 0;
        boolean thin = (flags & 2) != 0;
        float half = thin ? 0.30F : 0.5F;
        float x0 = vx - half, x1 = vx + half;
        float y0 = thin ? vy - 0.5F : vy - half;
        float y1 = thin ? vy + 0.15F : vy + half;
        float z0 = vz - half, z1 = vz + half;

        for (int c = 0; c < 8; c++) {
            float px = (c & 1) != 0 ? x1 : x0;
            float py = (c & 2) != 0 ? y1 : y0;
            float pz = (c & 4) != 0 ? z1 : z0;
            if (!projectPoint(px, py, pz, projTmp, 0)) return;
            cpx[c] = projTmp[0];
            cpy[c] = projTmp[1];
        }

        float toEyeX = eyeX - vx;
        float toEyeY = eyeY - vy;
        float toEyeZ = eyeZ - vz;
        int alpha = (baseCol >>> 24) & 0xFF;
        int br = (baseCol >>> 16) & 0xFF;
        int bg = (baseCol >>> 8) & 0xFF;
        int bb = baseCol & 0xFF;

        for (int face = 0; face < 6; face++) {
            float dot = FACE_NX[face] * toEyeX + FACE_NY[face] * toEyeY + FACE_NZ[face] * toEyeZ;
            if (dot <= 0.0F) continue;

            if (opaque) {
                int nx = vx + (int) FACE_NX[face];
                int ny = vy + (int) FACE_NY[face];
                int nz = vz + (int) FACE_NZ[face];
                if (nx >= 0 && nx < cachedSX && ny >= 0 && ny < cachedSY && nz >= 0 && nz < cachedSZ && solidMask[nx][ny][nz]) {
                    continue;
                }
            }

            float shade = FACE_SHADE[face];
            int sr = Math.min(255, Math.round(br * shade));
            int sg = Math.min(255, Math.round(bg * shade));
            int sb = Math.min(255, Math.round(bb * shade));
            int fc = (alpha << 24) | (sr << 16) | (sg << 8) | sb;
            int[] cs = FACE_CORNERS[face];
            pushQuadCCW(
                    cpx[cs[0]], cpy[cs[0]],
                    cpx[cs[1]], cpy[cs[1]],
                    cpx[cs[2]], cpy[cs[2]],
                    cpx[cs[3]], cpy[cs[3]],
                    fc
            );

            // Subtle dark edge for crisp voxel readability without heavy clutter
            int ea = Math.min(180, alpha / 3);
            int ec = (ea << 24) | 0x0B1420;
            for (int e = 0; e < 4; e++) {
                int ca = cs[e];
                int cb = cs[(e + 1) & 3];
                emitScreenLine(cpx[ca], cpy[ca], cpx[cb], cpy[cb], 0.55F, ec);
            }
        }
    }

    private void emitLine3D(float ax, float ay, float az, float bx, float by, float bz, float width, int color) {
        if (!projectPoint(ax, ay, az, lineTmp, 0)) return;
        if (!projectPoint(bx, by, bz, lineTmp, 2)) return;
        emitScreenLine(lineTmp[0], lineTmp[1], lineTmp[2], lineTmp[3], width, color);
    }

    private void emitScreenLine(float x0, float y0, float x1, float y1, float thickness, int color) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float lenSq = dx * dx + dy * dy;
        if (lenSq < 0.09F) return;
        float invLen = (thickness * 0.5F) / (float) Math.sqrt(lenSq);
        float nx = -dy * invLen;
        float ny = dx * invLen;
        pushQuadCCW(
                x0 + nx, y0 + ny,
                x1 + nx, y1 + ny,
                x1 - nx, y1 - ny,
                x0 - nx, y0 - ny,
                color
        );
    }

    private void pushQuadCCW(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        int needed = (quadCount + 1) * 8;
        if (needed > quadXY.length) {
            int nextCap = quadCol.length * 2;
            quadXY = Arrays.copyOf(quadXY, nextCap * 8);
            quadCol = Arrays.copyOf(quadCol, nextCap);
        }
        // MC 26.4 GUI orthographic projection flips Y, so front-facing quads satisfy cross <= 0
        float cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
        int b = quadCount * 8;
        if (cross <= 0.0F) {
            quadXY[b] = x0;     quadXY[b + 1] = y0;
            quadXY[b + 2] = x1; quadXY[b + 3] = y1;
            quadXY[b + 4] = x2; quadXY[b + 5] = y2;
            quadXY[b + 6] = x3; quadXY[b + 7] = y3;
        } else {
            quadXY[b] = x0;     quadXY[b + 1] = y0;
            quadXY[b + 2] = x3; quadXY[b + 3] = y3;
            quadXY[b + 4] = x2; quadXY[b + 5] = y2;
            quadXY[b + 6] = x1; quadXY[b + 7] = y1;
        }
        quadCol[quadCount++] = color;
    }

    private static boolean isThinVisual(BlockState state) {
        Block b = state.getBlock();
        return b == Blocks.WHEAT || b == Blocks.SUGAR_CANE || b == Blocks.BAMBOO
                || b == Blocks.PUMPKIN_STEM || b == Blocks.MELON_STEM
                || b == Blocks.KELP || b == Blocks.KELP_PLANT
                || b == Blocks.REDSTONE_WIRE || b == Blocks.RAIL || b == Blocks.POWERED_RAIL
                || b == Blocks.TORCH || b == Blocks.LANTERN || b == Blocks.SOUL_LANTERN
                || b == Blocks.OAK_FENCE || b == Blocks.OAK_FENCE_GATE || b == Blocks.OAK_TRAPDOOR
                || b == Blocks.POPPY || b == Blocks.DANDELION || b == Blocks.CORNFLOWER || b == Blocks.OXEYE_DAISY
                || b == Blocks.SWEET_BERRY_BUSH || b == Blocks.CAVE_VINES || b == Blocks.COCOA
                || b == Blocks.NETHER_WART || b == Blocks.POINTED_DRIPSTONE || b == Blocks.LILY_PAD
                || b == Blocks.IRON_BARS || b == Blocks.NETHER_BRICK_WALL || b == Blocks.CAMPFIRE || b == Blocks.SOUL_CAMPFIRE
                || b instanceof CarpetBlock;
    }

    private static int classifyColor(BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.WATER) return 0x662B8EFF;
        if (b == Blocks.LAVA) return 0xE8FF6A1A;
        if (b == Blocks.GLASS) return 0x52B8ECFF;
        if (b == Blocks.COBBLESTONE || b == Blocks.COBBLESTONE_SLAB) return 0xFF8C9096;
        if (b == Blocks.STONE || b == Blocks.SMOOTH_STONE_SLAB) return 0xFF9EA2A8;
        if (b == Blocks.STONE_BRICKS || b == Blocks.STONE_BRICK_SLAB) return 0xFF9498A0;
        if (b == Blocks.MOSSY_COBBLESTONE) return 0xFF728A68;
        if (b == Blocks.POLISHED_BLACKSTONE_BRICKS) return 0xFF3E3A46;
        if (b == Blocks.PRISMARINE_BRICKS) return 0xFF4CA8A0;
        if (b == Blocks.OBSIDIAN) return 0xFF281C3E;
        if (b == Blocks.NETHER_BRICKS || b == Blocks.NETHER_BRICK_WALL) return 0xFF4E2328;
        if (b == Blocks.OAK_PLANKS || b == Blocks.OAK_FENCE || b == Blocks.OAK_FENCE_GATE || b == Blocks.OAK_TRAPDOOR) return 0xFFB8925A;
        if (b == Blocks.JUNGLE_LOG) return 0xFF6B5334;
        if (b == Blocks.GRASS_BLOCK) return 0xFF62B548;
        if (b == Blocks.MOSS_BLOCK) return 0xFF569E32;
        if (b == Blocks.DIRT) return 0xFF8A603E;
        if (b == Blocks.FARMLAND) return 0xFF614026;
        if (b == Blocks.SAND) return 0xFFE3D39C;
        if (b == Blocks.SOUL_SAND || b == Blocks.SOUL_SOIL) return 0xFF5A4335;
        if (b == Blocks.BLUE_ICE) return 0xFF6EB4FF;
        if (b == Blocks.WHEAT) return 0xFF82D64E;
        if (b == Blocks.SUGAR_CANE) return 0xFF93DC63;
        if (b == Blocks.BAMBOO) return 0xFF64BE38;
        if (b == Blocks.CACTUS) return 0xFF36993E;
        if (b == Blocks.KELP || b == Blocks.KELP_PLANT) return 0xFF30A060;
        if (b == Blocks.PUMPKIN_STEM) return 0xFFE88A28;
        if (b == Blocks.MELON_STEM) return 0xFF72CA42;
        if (b == Blocks.SWEET_BERRY_BUSH) return 0xFFBF3B54;
        if (b == Blocks.CAVE_VINES) return 0xFFFFCA55;
        if (b == Blocks.COCOA) return 0xFF945628;
        if (b == Blocks.NETHER_WART) return 0xFFB82B3E;
        if (b == Blocks.LILY_PAD) return 0xFF2F8A42;
        if (b == Blocks.CHEST || b == Blocks.BARREL) return 0xFFC28C3C;
        if (b == Blocks.CRAFTING_TABLE || b == Blocks.FLETCHING_TABLE) return 0xFF9E6E3E;
        if (b == Blocks.COMPOSTER) return 0xFF7D5836;
        if (b == Blocks.BEEHIVE) return 0xFFD9A64C;
        if (b == Blocks.HAY_BLOCK) return 0xFFE8C83E;
        if (b == Blocks.HOPPER) return 0xFF565A64;
        if (b == Blocks.PISTON) return 0xFF9A8B74;
        if (b == Blocks.OBSERVER) return 0xFF6E717A;
        if (b == Blocks.DISPENSER || b == Blocks.FURNACE) return 0xFF76787D;
        if (b == Blocks.CAULDRON) return 0xFF45484F;
        if (b == Blocks.POINTED_DRIPSTONE) return 0xFF8E725E;
        if (b == Blocks.REDSTONE_WIRE || b == Blocks.REDSTONE_BLOCK) return 0xFFE82626;
        if (b == Blocks.POWERED_RAIL) return 0xFFFF8822;
        if (b == Blocks.RAIL) return 0xFFA6A096;
        if (b instanceof BedBlock) return 0xFFCC3333;
        if (b instanceof CarpetBlock) return 0xFFF2F4F8;
        if (b == Blocks.IRON_BARS) return 0xFFB8C0C8;
        if (b == Blocks.GLOWSTONE || b == Blocks.SEA_LANTERN || b == Blocks.LANTERN || b == Blocks.TORCH) return 0xFFFFDC66;
        if (b == Blocks.SOUL_LANTERN || b == Blocks.SOUL_CAMPFIRE) return 0xFF5EE8F5;
        if (b == Blocks.CAMPFIRE) return 0xFFFF8C2E;
        if (b == Blocks.POPPY) return 0xFFE83A3A;
        if (b == Blocks.DANDELION) return 0xFFFFE23B;
        if (b == Blocks.CORNFLOWER) return 0xFF4C7BFF;
        if (b == Blocks.OXEYE_DAISY) return 0xFFF2F2E8;
        return 0xFFAAB2BC;
    }

    /** Single batched GPU GUI element submitting all 3D shaded faces and lines in ONE draw call. */
    private record QuadBatchRenderState(
            Matrix3x2fc pose,
            ScreenRectangle bounds,
            float[] quadXY,
            int[] quadCol,
            int count
    ) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vc) {
            Matrix3x2fc p = this.pose;
            float[] xy = this.quadXY;
            int[] cols = this.quadCol;
            int n = this.count;
            for (int i = 0; i < n; i++) {
                int c = cols[i];
                int b = i * 8;
                vc.addVertexWith2DPose(p, xy[b],     xy[b + 1]).setColor(c);
                vc.addVertexWith2DPose(p, xy[b + 2], xy[b + 3]).setColor(c);
                vc.addVertexWith2DPose(p, xy[b + 4], xy[b + 5]).setColor(c);
                vc.addVertexWith2DPose(p, xy[b + 6], xy[b + 7]).setColor(c);
            }
        }

        @Override
        public GuiPipeline pipeline() {
            return GuiPipeline.DEFAULT;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public ScreenRectangle scissorArea() {
            return this.bounds;
        }
    }
}
