package com.veinminer.client.gui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.veinminer.mixin.client.GuiGraphicsExtractorAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import java.util.Arrays;

/**
 * High-efficiency real-time 3D shaded voxel viewport renderer for the VeinMiner 3D Pattern Studio
 * by lucaciuc.
 * <p>
 * Renders an entire interactive 3D voxel scene (back-to-front painter-sorted shaded cubes with
 * directional top/left/right lighting, backface culling, translucent off-slice layers, glowing
 * origin block, 3D active-slice reference grid, forward direction arrow, and 3D hover ghost cube)
 * inside a SINGLE batched {@link GuiElementRenderState} GPU draw call with zero steady-state heap
 * allocations per frame.
 */
public final class VoxelViewportRenderer {
    public static final int MAX_VOXELS = 512;

    // Color palettes (ARGB)
    private static final int COL_ORIGIN = 0xFFFFC832;        // Radiant gold origin (mined block)
    private static final int COL_ACTIVE_EDIT = 0xFF38E4FF;   // Electric cyan active editing slice
    private static final int COL_OTHER_EDIT = 0x8C2A7FB8;    // Translucent sapphire other slices in slice mode
    private static final int COL_PRESET = 0xFF3CE3B8;        // Crisp emerald-aqua for built-in previews
    private static final int COL_HOVER_ADD = 0x8044FF88;     // Translucent green attach ghost
    private static final int COL_HOVER_DEL = 0x90FF4B5C;     // Translucent coral-red erase highlight
    private static final int[] BUILD_DEPTH_COLORS = {
            0xFF3CE6FF, // D1 (front/wall surface)
            0xFF34D2F5, // D2
            0xFF2EBEEC, // D3
            0xFF29A9E0, // D4
            0xFF2694D4, // D5
            0xFF2580C5, // D6
            0xFF256DB5, // D7
            0xFF245BA4  // D8 (deepest layer)
    };

    // Smoothly damped spherical orbit camera (radians)
    private float targetYaw = (float) Math.toRadians(36.0);
    private float targetPitch = (float) Math.toRadians(24.0);
    private float targetZoom = 1.0F;
    private float camYaw = targetYaw;
    private float camPitch = targetPitch;
    private float camZoom = targetZoom;
    private long lastFrameNs = 0L;

    // Cached camera basis & projection state (reused for both rendering and pixel-exact 3D picking)
    private float eyeX, eyeY, eyeZ;
    private float camDirX, camDirY, camDirZ;
    private float rightX, rightY, rightZ;
    private float upX, upY, upZ;
    private float focusX, focusY, focusZ;
    private float vpCx, vpCy;
    private float focalLen;
    private float camDist = 20.0F;

    // Reusable voxel scene arrays (0 allocations per frame)
    private final int[] voxR = new int[MAX_VOXELS];
    private final int[] voxU = new int[MAX_VOXELS];
    private final int[] voxF = new int[MAX_VOXELS];
    private final int[] voxBaseColor = new int[MAX_VOXELS];
    private final byte[] voxFlags = new byte[MAX_VOXELS]; // bit 0 = origin, bit 1 = hovered/ghost, bit 2 = solid cullable
    private final float[] voxDistSq = new float[MAX_VOXELS];
    private final int[] voxOrder = new int[MAX_VOXELS];
    private int voxelCount = 0;

    // Projected 8 corners of a single cube (reused scratch)
    private final float[] cpx = new float[8];
    private final float[] cpy = new float[8];

    // Quad batch buffer submitted once per frame via QuadBatchState
    private float[] quadXY = new float[4096 * 8];
    private int[] quadCol = new int[4096];
    private int quadCount = 0;

    // Reusable 2D slice pick output [r, u, f, existingHit(0/1)]
    private final int[] pickResult = new int[4];
    // Reusable 3D face pick output:
    //   [0..2] hitR, hitU, hitF
    //   [3..5] normalR, normalU, normalF
    //   [6..8] placeR, placeU, placeF
    //   [9]    canPlace (1 if in 7x7x8 bounds & empty, else 0)
    //   [10]   hitFaceIdx (0=+Y, 1=-Y, 2=+X, 3=-X, 4=+Z, 5=-Z)
    private final int[] pick3DResult = new int[11];
    // Scratch output for intersectRayBoxFace: [hitFaceIdx, normX, normY, normZ]
    private final int[] faceHitScratch = new int[4];

    // 6 cube faces: normal (nx, ny, nz), 4 corner indices [0..7], directional lighting multiplier
    // Corner index encoding: bit0=+X, bit1=+Y, bit2=+Z
    private static final int[][] FACE_CORNERS = {
            {2, 3, 7, 6}, // +Y Top
            {0, 4, 5, 1}, // -Y Bottom
            {1, 5, 7, 3}, // +X Right
            {0, 2, 6, 4}, // -X Left
            {4, 6, 7, 5}, // +Z Back (deeper forward)
            {0, 1, 3, 2}  // -Z Front (facing player)
    };
    private static final float[] FACE_NX = {0, 0, 1, -1, 0, 0};
    private static final float[] FACE_NY = {1, -1, 0, 0, 0, 0};
    private static final float[] FACE_NZ = {0, 0, 0, 0, 1, -1};
    private static final float[] FACE_SHADE = {1.06F, 0.56F, 0.86F, 0.72F, 0.68F, 0.92F};

    // 12 edges of a unit cube as corner pairs for crisp outline highlights
    private static final int[] EDGE_A = {0, 1, 2, 3, 0, 2, 4, 6, 0, 1, 4, 5};
    private static final int[] EDGE_B = {4, 5, 6, 7, 1, 3, 5, 7, 2, 3, 6, 7};

    public void setPresetView(float yawDeg, float pitchDeg, float zoom) {
        this.targetYaw = (float) Math.toRadians(yawDeg);
        this.targetPitch = (float) Math.toRadians(pitchDeg);
        this.targetZoom = Math.max(0.55F, Math.min(2.2F, zoom));
    }

    public void orbitBy(double deltaX, double deltaY) {
        this.targetYaw += (float) (deltaX * 0.0115);
        this.targetPitch = clampFloat(this.targetPitch + (float) (deltaY * 0.0115), -1.36F, 1.36F);
    }

    public void zoomBy(double scrollY) {
        float factor = scrollY > 0.0 ? 1.12F : (1.0F / 1.12F);
        this.targetZoom = clampFloat(this.targetZoom * factor, 0.55F, 2.25F);
    }

    private static float clampFloat(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private void stepCameraSmoothing() {
        long now = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016F : Math.min(0.08F, (now - lastFrameNs) * 1.0E-9F);
        lastFrameNs = now;
        float k = 1.0F - (float) Math.exp(-18.0 * dt);
        camYaw += (targetYaw - camYaw) * k;
        camPitch += (targetPitch - camPitch) * k;
        camZoom += (targetZoom - camZoom) * k;
    }

    private void computeCameraBasis(int vpX, int vpY, int vpW, int vpH, float centerX, float centerY, float centerZ, float extent) {
        this.focusX = centerX;
        this.focusY = centerY;
        this.focusZ = centerZ;
        this.vpCx = vpX + vpW * 0.5F;
        this.vpCy = vpY + vpH * 0.5F;
        this.camDist = Math.max(16.0F, extent * 2.8F);

        float cosY = (float) Math.cos(camYaw);
        float sinY = (float) Math.sin(camYaw);
        float cosP = (float) Math.cos(camPitch);
        float sinP = (float) Math.sin(camPitch);

        // Camera looks along camDir from eye = focus - camDir * camDist
        this.camDirX = -sinY * cosP;
        this.camDirY = -sinP;
        this.camDirZ = cosY * cosP;

        this.rightX = cosY;
        this.rightY = 0.0F;
        this.rightZ = sinY;

        this.upX = -sinY * sinP;
        this.upY = cosP;
        this.upZ = cosY * sinP;

        this.eyeX = focusX - camDirX * camDist;
        this.eyeY = focusY - camDirY * camDist;
        this.eyeZ = focusZ - camDirZ * camDist;

        float minSide = Math.min(vpW, vpH);
        float baseScale = (minSide * 0.62F) / Math.max(4.5F, extent);
        this.focalLen = baseScale * camZoom * camDist;
    }

    private boolean projectPoint(float px, float py, float pz, float[] outXY, int idx) {
        float dx = px - eyeX;
        float dy = py - eyeY;
        float dz = pz - eyeZ;
        float vz = dx * camDirX + dy * camDirY + dz * camDirZ;
        if (vz < 0.25F) return false;
        float vx = dx * rightX + dy * rightY + dz * rightZ;
        float vy = dx * upX + dy * upY + dz * upZ;
        float inv = focalLen / vz;
        outXY[idx] = vpCx + vx * inv;
        outXY[idx + 1] = vpCy - vy * inv;
        return true;
    }

    /**
     * Exact analytic 3D ray picking against the active editing slice {@code f = selectedLayer}.
     * First tests occupied voxels on that slice via ray-AABB intersection (so oblique clicks hit the
     * visible cube face accurately), then falls back to ray-plane intersection with {@code z = selectedLayer}.
     *
     * @return {@code [r, u, f, existingHit(0/1)]} or {@code null} if cursor misses the 7x7 slice
     */
    public int[] pickActiveSliceCell(
            double mouseX,
            double mouseY,
            int vpX,
            int vpY,
            int vpW,
            int vpH,
            int selectedLayer,
            boolean[][][] gridCells
    ) {
        if (mouseX < vpX || mouseX >= vpX + vpW || mouseY < vpY || mouseY >= vpY + vpH) {
            return null;
        }
        if (focalLen <= 0.001F) {
            return null;
        }
        float nx = (float) (mouseX - vpCx) / focalLen;
        float ny = (float) -(mouseY - vpCy) / focalLen;
        float rdx = camDirX + rightX * nx + upX * ny;
        float rdy = camDirY + rightY * nx + upY * ny;
        float rdz = camDirZ + rightZ * nx + upZ * ny;
        float rLen = (float) Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz);
        if (rLen < 1.0E-6F) return null;
        rdx /= rLen;
        rdy /= rLen;
        rdz /= rLen;

        // 1. Closest ray-AABB hit on occupied voxels in the active depth slice
        float bestT = Float.MAX_VALUE;
        int bestR = 0, bestU = 0;
        boolean hitVoxel = false;
        for (int row = 0; row < 7; row++) {
            int u = 3 - row;
            for (int col = 0; col < 7; col++) {
                if (!gridCells[selectedLayer][row][col]) continue;
                int r = col - 3;
                float t = intersectRayBox(eyeX, eyeY, eyeZ, rdx, rdy, rdz,
                        r - 0.48F, u - 0.48F, selectedLayer - 0.48F,
                        r + 0.48F, u + 0.48F, selectedLayer + 0.48F);
                if (t > 0.0F && t < bestT) {
                    bestT = t;
                    bestR = r;
                    bestU = u;
                    hitVoxel = true;
                }
            }
        }
        if (hitVoxel) {
            pickResult[0] = bestR;
            pickResult[1] = bestU;
            pickResult[2] = selectedLayer;
            pickResult[3] = 1;
            return pickResult;
        }

        // 2. Analytic ray-plane intersection with active slice mid-plane z = selectedLayer
        if (Math.abs(rdz) > 1.0E-5F) {
            float t = (selectedLayer - eyeZ) / rdz;
            if (t > 0.0F) {
                float hx = eyeX + t * rdx;
                float hy = eyeY + t * rdy;
                int r = Math.round(hx);
                int u = Math.round(hy);
                if (r >= -3 && r <= 3 && u >= -3 && u <= 3) {
                    pickResult[0] = r;
                    pickResult[1] = u;
                    pickResult[2] = selectedLayer;
                    pickResult[3] = gridCells[selectedLayer][3 - u][r + 3] ? 1 : 0;
                    return pickResult;
                }
            }
        }
        return null;
    }

    /**
     * Exact Minecraft-style 3D voxel face picking across all occupied blocks in the 7x7x8 volume.
     *
     * @return reusable 11-int array {@code [hitR, hitU, hitF, nR, nU, nF, placeR, placeU, placeF, canPlace, hitFaceIdx]},
     *         or {@code null} if the cursor misses every occupied block
     */
    public int[] pickVoxelFace3D(
            double mouseX,
            double mouseY,
            int vpX,
            int vpY,
            int vpW,
            int vpH,
            boolean[][][] gridCells
    ) {
        if (mouseX < vpX || mouseX >= vpX + vpW || mouseY < vpY || mouseY >= vpY + vpH) {
            return null;
        }
        if (focalLen <= 0.001F) {
            return null;
        }
        float nx = (float) (mouseX - vpCx) / focalLen;
        float ny = (float) -(mouseY - vpCy) / focalLen;
        float rdx = camDirX + rightX * nx + upX * ny;
        float rdy = camDirY + rightY * nx + upY * ny;
        float rdz = camDirZ + rightZ * nx + upZ * ny;
        float rLen = (float) Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz);
        if (rLen < 1.0E-6F) return null;
        rdx /= rLen;
        rdy /= rLen;
        rdz /= rLen;

        float bestT = Float.MAX_VALUE;
        boolean hitAny = false;
        int bestR = 0, bestU = 0, bestF = 0;
        int bestFace = -1, bestNR = 0, bestNU = 0, bestNF = 0;

        for (int f = 0; f < 8; f++) {
            for (int row = 0; row < 7; row++) {
                int u = 3 - row;
                for (int col = 0; col < 7; col++) {
                    if (!gridCells[f][row][col]) continue;
                    int r = col - 3;
                    float t = intersectRayBoxFace(eyeX, eyeY, eyeZ, rdx, rdy, rdz,
                            r - 0.5F, u - 0.5F, f - 0.5F,
                            r + 0.5F, u + 0.5F, f + 0.5F,
                            faceHitScratch);
                    if (t > 0.0F && t < bestT) {
                        bestT = t;
                        bestR = r;
                        bestU = u;
                        bestF = f;
                        bestFace = faceHitScratch[0];
                        bestNR = faceHitScratch[1];
                        bestNU = faceHitScratch[2];
                        bestNF = faceHitScratch[3];
                        hitAny = true;
                    }
                }
            }
        }
        if (!hitAny) return null;

        int placeR = bestR + bestNR;
        int placeU = bestU + bestNU;
        int placeF = bestF + bestNF;
        boolean inBounds = placeR >= -3 && placeR <= 3 && placeU >= -3 && placeU <= 3 && placeF >= 0 && placeF < 8;
        boolean canPlace = inBounds && !gridCells[placeF][3 - placeU][placeR + 3];

        pick3DResult[0] = bestR;
        pick3DResult[1] = bestU;
        pick3DResult[2] = bestF;
        pick3DResult[3] = bestNR;
        pick3DResult[4] = bestNU;
        pick3DResult[5] = bestNF;
        pick3DResult[6] = placeR;
        pick3DResult[7] = placeU;
        pick3DResult[8] = placeF;
        pick3DResult[9] = canPlace ? 1 : 0;
        pick3DResult[10] = bestFace;
        return pick3DResult;
    }

    private static float intersectRayBoxFace(
            float ox, float oy, float oz,
            float dx, float dy, float dz,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            int[] outFaceAndNormal
    ) {
        float tMin = -Float.MAX_VALUE;
        float tMax = Float.MAX_VALUE;
        int hitFace = -1;
        int hitNX = 0, hitNY = 0, hitNZ = 0;

        if (Math.abs(dx) < 1.0E-6F) {
            if (ox < minX || ox > maxX) return -1.0F;
        } else {
            float inv = 1.0F / dx;
            float t1 = (minX - ox) * inv;
            float t2 = (maxX - ox) * inv;
            int f1 = 3, nx1 = -1; // -X Left
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; f1 = 2; nx1 = 1; } // +X Right
            if (t1 > tMin) { tMin = t1; hitFace = f1; hitNX = nx1; hitNY = 0; hitNZ = 0; }
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1.0F;
        }

        if (Math.abs(dy) < 1.0E-6F) {
            if (oy < minY || oy > maxY) return -1.0F;
        } else {
            float inv = 1.0F / dy;
            float t1 = (minY - oy) * inv;
            float t2 = (maxY - oy) * inv;
            int f1 = 1, ny1 = -1; // -Y Bottom
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; f1 = 0; ny1 = 1; } // +Y Top
            if (t1 > tMin) { tMin = t1; hitFace = f1; hitNX = 0; hitNY = ny1; hitNZ = 0; }
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1.0F;
        }

        if (Math.abs(dz) < 1.0E-6F) {
            if (oz < minZ || oz > maxZ) return -1.0F;
        } else {
            float inv = 1.0F / dz;
            float t1 = (minZ - oz) * inv;
            float t2 = (maxZ - oz) * inv;
            int f1 = 5, nz1 = -1; // -Z Front
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; f1 = 4; nz1 = 1; } // +Z Back
            if (t1 > tMin) { tMin = t1; hitFace = f1; hitNX = 0; hitNY = 0; hitNZ = nz1; }
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1.0F;
        }

        if (tMin <= 0.0F || hitFace < 0) return -1.0F;
        outFaceAndNormal[0] = hitFace;
        outFaceAndNormal[1] = hitNX;
        outFaceAndNormal[2] = hitNY;
        outFaceAndNormal[3] = hitNZ;
        return tMin;
    }

    private static float intersectRayBox(
            float ox, float oy, float oz,
            float dx, float dy, float dz,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ
    ) {
        float tMin = -Float.MAX_VALUE;
        float tMax = Float.MAX_VALUE;

        if (Math.abs(dx) < 1.0E-6F) {
            if (ox < minX || ox > maxX) return -1.0F;
        } else {
            float inv = 1.0F / dx;
            float t1 = (minX - ox) * inv;
            float t2 = (maxX - ox) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1.0F;
        }

        if (Math.abs(dy) < 1.0E-6F) {
            if (oy < minY || oy > maxY) return -1.0F;
        } else {
            float inv = 1.0F / dy;
            float t1 = (minY - oy) * inv;
            float t2 = (maxY - oy) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1.0F;
        }

        if (Math.abs(dz) < 1.0E-6F) {
            if (oz < minZ || oz > maxZ) return -1.0F;
        } else {
            float inv = 1.0F / dz;
            float t1 = (minZ - oz) * inv;
            float t2 = (maxZ - oz) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1.0F;
        }

        return tMin > 0.0F ? tMin : (tMax > 0.0F ? tMax : -1.0F);
    }

    /** Renders a custom editable 7x7x8 pattern in Slice Paint mode with active slice grid and hover cube. */
    public void renderCustomScene(
            GuiGraphicsExtractor g,
            int vpX,
            int vpY,
            int vpW,
            int vpH,
            boolean[][][] gridCells,
            int selectedLayer,
            int[] hoveredCell
    ) {
        stepCameraSmoothing();
        // Center camera gently on the active 7x7 slice so editing feels centered and effortless
        computeCameraBasis(vpX, vpY, vpW, vpH, 0.0F, 0.0F, selectedLayer * 0.65F + 1.0F, 9.2F);

        voxelCount = 0;
        for (int f = 0; f < 8; f++) {
            for (int row = 0; row < 7; row++) {
                int u = 3 - row;
                for (int col = 0; col < 7; col++) {
                    if (!gridCells[f][row][col]) continue;
                    if (voxelCount >= MAX_VOXELS) break;
                    int r = col - 3;
                    boolean isOrigin = (r == 0 && u == 0 && f == 0);
                    boolean isHovered = hoveredCell != null
                            && hoveredCell[0] == r && hoveredCell[1] == u && hoveredCell[2] == f;
                    int baseCol;
                    if (isOrigin) {
                        baseCol = COL_ORIGIN;
                    } else if (isHovered) {
                        baseCol = COL_HOVER_DEL;
                    } else if (f == selectedLayer) {
                        baseCol = COL_ACTIVE_EDIT;
                    } else {
                        baseCol = COL_OTHER_EDIT;
                    }
                    pushVoxel(r, u, f, baseCol, (byte) ((isOrigin ? 1 : 0) | (isHovered ? 2 : 0)));
                }
            }
        }

        // If hovering an empty cell on the active slice, inject a translucent green ghost cube into the depth-sorted list!
        if (hoveredCell != null && hoveredCell[3] == 0 && voxelCount < MAX_VOXELS) {
            pushVoxel(hoveredCell[0], hoveredCell[1], hoveredCell[2], COL_HOVER_ADD, (byte) 2);
        }

        submitScene(g, vpX, vpY, vpW, vpH, true, false, selectedLayer, null, null);
    }

    /**
     * Renders a custom editable 7x7x8 pattern in true Minecraft-style 3D Face-Attach Build mode:
     * solid depth-shaded cubes with interior face culling, faint 7x7x8 build cage bounds, highlighted
     * target face on the aimed block, and a translucent green ghost cube snapped onto that exact face.
     */
    public void renderCustomBuild3DScene(
            GuiGraphicsExtractor g,
            int vpX,
            int vpY,
            int vpW,
            int vpH,
            boolean[][][] gridCells,
            int[] facePick
    ) {
        stepCameraSmoothing();
        // Fixed centered framing over the full 7x7x8 cage so blocks never jump under the cursor while building
        computeCameraBasis(vpX, vpY, vpW, vpH, 0.0F, 0.0F, 2.2F, 10.2F);

        voxelCount = 0;
        for (int f = 0; f < 8; f++) {
            int depthColor = BUILD_DEPTH_COLORS[f];
            for (int row = 0; row < 7; row++) {
                int u = 3 - row;
                for (int col = 0; col < 7; col++) {
                    if (!gridCells[f][row][col]) continue;
                    if (voxelCount >= MAX_VOXELS) break;
                    int r = col - 3;
                    boolean isOrigin = (r == 0 && u == 0 && f == 0);
                    int baseCol = isOrigin ? COL_ORIGIN : depthColor;
                    byte flags = (byte) ((isOrigin ? 1 : 0) | 4); // bit 2 = solid cullable voxel
                    pushVoxel(r, u, f, baseCol, flags);
                }
            }
        }

        // Inject translucent emerald attach ghost cube right on the adjacent target face when inside 7x7x8 bounds
        if (facePick != null && facePick[9] == 1 && voxelCount < MAX_VOXELS) {
            pushVoxel(facePick[6], facePick[7], facePick[8], COL_HOVER_ADD, (byte) 2);
        }

        submitScene(g, vpX, vpY, vpW, vpH, false, true, 0, gridCells, facePick);
    }

    /** Renders any built-in shape's full 3D offset preview in real-time 3D. */
    public void renderBuiltInScene(
            GuiGraphicsExtractor g,
            int vpX,
            int vpY,
            int vpW,
            int vpH,
            java.util.List<int[]> offsets
    ) {
        stepCameraSmoothing();
        voxelCount = 0;
        float minX = 0, maxX = 0, minY = 0, maxY = 0, minZ = 0, maxZ = 0;
        for (int i = 0; i < offsets.size() && voxelCount < MAX_VOXELS; i++) {
            int[] o = offsets.get(i);
            if (o == null || o.length < 3) continue;
            int r = o[0], u = o[1], f = o[2];
            if (r < minX) minX = r;
            if (r > maxX) maxX = r;
            if (u < minY) minY = u;
            if (u > maxY) maxY = u;
            if (f < minZ) minZ = f;
            if (f > maxZ) maxZ = f;
            boolean isOrigin = (r == 0 && u == 0 && f == 0);
            pushVoxel(r, u, f, isOrigin ? COL_ORIGIN : COL_PRESET, (byte) (isOrigin ? 1 : 0));
        }

        float cx = (minX + maxX) * 0.5F;
        float cy = (minY + maxY) * 0.5F;
        float cz = (minZ + maxZ) * 0.5F;
        float span = Math.max(Math.max(maxX - minX + 1.5F, maxY - minY + 1.5F), maxZ - minZ + 1.5F);
        computeCameraBasis(vpX, vpY, vpW, vpH, cx, cy, cz, Math.max(5.5F, span * 1.15F));

        submitScene(g, vpX, vpY, vpW, vpH, false, false, 0, null, null);
    }

    private void pushVoxel(int r, int u, int f, int baseColor, byte flags) {
        int i = voxelCount++;
        voxR[i] = r;
        voxU[i] = u;
        voxF[i] = f;
        voxBaseColor[i] = baseColor;
        voxFlags[i] = flags;
        voxOrder[i] = i;
    }

    private void submitScene(
            GuiGraphicsExtractor g,
            int vpX,
            int vpY,
            int vpW,
            int vpH,
            boolean showEditGrid,
            boolean showBuildCage,
            int selectedLayer,
            boolean[][][] cullGrid,
            int[] highlightFacePick
    ) {
        quadCount = 0;

        // 1. Subtle 3D floor compass axes & forward mining arrow (plus faint 7x7x8 cage in 3D Build mode)
        if (showBuildCage) {
            emitBuildCageBounds();
        }
        emitFloorAxesAndDepthArrow((showEditGrid || showBuildCage) ? -3.5F : -2.5F);

        // 2. Sort all voxels strictly back-to-front by squared distance from camera eye (exact Painter's order)
        for (int i = 0; i < voxelCount; i++) {
            float dx = voxR[i] - eyeX;
            float dy = voxU[i] - eyeY;
            float dz = voxF[i] - eyeZ;
            voxDistSq[i] = dx * dx + dy * dy + dz * dz;
        }
        sortVoxelOrderDescending(voxelCount);

        // 3. Emit edit slice 7x7 reference grid cleanly at its depth (behind closer voxels, in front of farther ones)
        float slicePlaneDist = (0.0F - eyeX) * (0.0F - eyeX)
                + (0.0F - eyeY) * (0.0F - eyeY)
                + (selectedLayer - eyeZ) * (selectedLayer - eyeZ);
        boolean sliceGridEmitted = !showEditGrid;

        for (int oi = 0; oi < voxelCount; oi++) {
            int idx = voxOrder[oi];
            if (!sliceGridEmitted && voxDistSq[idx] < slicePlaneDist) {
                emitActiveSliceGrid(selectedLayer);
                sliceGridEmitted = true;
            }
            int vr = voxR[idx], vu = voxU[idx], vf = voxF[idx];
            byte flags = voxFlags[idx];
            int highlightFace = -1;
            int highlightTint = 0;
            int highlightEdge = 0;
            if (highlightFacePick != null && (flags & 2) == 0
                    && vr == highlightFacePick[0] && vu == highlightFacePick[1] && vf == highlightFacePick[2]) {
                highlightFace = highlightFacePick[10];
                if (highlightFacePick[9] == 1) {
                    highlightTint = 0x38FFFFFF;
                    highlightEdge = 0xF0AAFFCC;
                } else {
                    highlightTint = 0x55FF4455;
                    highlightEdge = 0xF0FF6677;
                }
            }
            emitShadedCube(vr, vu, vf, voxBaseColor[idx], flags, showBuildCage ? cullGrid : null, highlightFace, highlightTint, highlightEdge);
        }
        if (!sliceGridEmitted) {
            emitActiveSliceGrid(selectedLayer);
        }

        if (quadCount <= 0) return;

        // Snapshot exact arrays for GuiRenderState deferred vertex build (one single GPU draw call!)
        float[] snapXY = Arrays.copyOf(quadXY, quadCount * 8);
        int[] snapCol = Arrays.copyOf(quadCol, quadCount);
        ScreenRectangle bounds = new ScreenRectangle(vpX, vpY, vpW, vpH);
        Matrix3x2f poseCopy = new Matrix3x2f(g.pose());
        ((GuiGraphicsExtractorAccessor) g).veinminer$getGuiRenderState()
                .addGuiElement(new QuadBatchRenderState(poseCopy, bounds, snapXY, snapCol, quadCount));
    }

    private void sortVoxelOrderDescending(int n) {
        for (int i = 1; i < n; i++) {
            int key = voxOrder[i];
            float keyDist = voxDistSq[key];
            int j = i - 1;
            while (j >= 0 && voxDistSq[voxOrder[j]] < keyDist) {
                voxOrder[j + 1] = voxOrder[j];
                j--;
            }
            voxOrder[j + 1] = key;
        }
    }

    private void emitFloorAxesAndDepthArrow(float floorY) {
        // Compact 3D compass axes anchored at origin (-3.5, floorY, -0.5)
        float ax = -3.3F, ay = floorY, az = -0.5F;
        emitLine3D(ax, ay, az, ax + 1.8F, ay, az, 1.4F, 0xCCFF5A66); // +X Right (red)
        emitLine3D(ax, ay, az, ax, ay + 1.8F, az, 1.4F, 0xCC55EE77); // +Y Up (green)
        emitLine3D(ax, ay, az, ax, ay, az + 2.2F, 1.4F, 0xCC44BBFF); // +Z Depth (blue)

        // Glowing Forward Depth Arrow emerging into +Z from the origin block
        emitLine3D(0.0F, 0.0F, -1.6F, 0.0F, 0.0F, -0.6F, 1.8F, 0xDDFFD24C);
        emitLine3D(0.0F, 0.0F, -0.6F, -0.22F, 0.0F, -0.92F, 1.6F, 0xDDFFD24C);
        emitLine3D(0.0F, 0.0F, -0.6F, 0.22F, 0.0F, -0.92F, 1.6F, 0xDDFFD24C);
    }

    private void emitBuildCageBounds() {
        float x0 = -3.5F, x1 = 3.5F;
        float y0 = -3.5F, y1 = 3.5F;
        float z0 = -0.5F, z1 = 7.5F;
        int frontCol = 0x5238E4FF; // Slightly brighter D1 wall-entry plane
        int cageCol = 0x2668A4D8;  // Subtle rear/side volume cage
        float fw = 1.05F;
        float cw = 0.8F;

        // Front (D1) boundary frame
        emitLine3D(x0, y0, z0, x1, y0, z0, fw, frontCol);
        emitLine3D(x0, y1, z0, x1, y1, z0, fw, frontCol);
        emitLine3D(x0, y0, z0, x0, y1, z0, fw, frontCol);
        emitLine3D(x1, y0, z0, x1, y1, z0, fw, frontCol);

        // Back (D8) boundary frame
        emitLine3D(x0, y0, z1, x1, y0, z1, cw, cageCol);
        emitLine3D(x0, y1, z1, x1, y1, z1, cw, cageCol);
        emitLine3D(x0, y0, z1, x0, y1, z1, cw, cageCol);
        emitLine3D(x1, y0, z1, x1, y1, z1, cw, cageCol);

        // 4 longitudinal depth rails
        emitLine3D(x0, y0, z0, x0, y0, z1, cw, cageCol);
        emitLine3D(x1, y0, z0, x1, y0, z1, cw, cageCol);
        emitLine3D(x0, y1, z0, x0, y1, z1, cw, cageCol);
        emitLine3D(x1, y1, z0, x1, y1, z1, cw, cageCol);
    }

    private void emitActiveSliceGrid(int layer) {
        float z = layer;
        int gridCol = 0x5538E4FF;
        int rimCol = 0xAA38E4FF;
        for (int i = -3; i <= 4; i++) {
            float p = i - 0.5F;
            boolean border = (i == -3 || i == 4);
            int c = border ? rimCol : gridCol;
            float w = border ? 1.3F : 0.85F;
            emitLine3D(p, -3.5F, z, p, 3.5F, z, w, c);
            emitLine3D(-3.5F, p, z, 3.5F, p, z, w, c);
        }
    }

    private void emitShadedCube(
            int r, int u, int f,
            int baseColor,
            byte flags,
            boolean[][][] cullGrid,
            int highlightFace,
            int highlightTint,
            int highlightEdge
    ) {
        float half = (cullGrid != null && (flags & 4) != 0) ? 0.5F : 0.465F;
        float x0 = r - half, x1 = r + half;
        float y0 = u - half, y1 = u + half;
        float z0 = f - half, z1 = f + half;

        // Project all 8 corners once
        float[] tmp = new float[2];
        for (int c = 0; c < 8; c++) {
            float px = (c & 1) != 0 ? x1 : x0;
            float py = (c & 2) != 0 ? y1 : y0;
            float pz = (c & 4) != 0 ? z1 : z0;
            if (!projectPoint(px, py, pz, tmp, 0)) return;
            cpx[c] = tmp[0];
            cpy[c] = tmp[1];
        }

        // Vector from cube center to camera eye for exact 3D face culling (renders only visible faces!)
        float toEyeX = eyeX - r;
        float toEyeY = eyeY - u;
        float toEyeZ = eyeZ - f;

        int alpha = (baseColor >>> 24) & 0xFF;
        int br = (baseColor >>> 16) & 0xFF;
        int bg = (baseColor >>> 8) & 0xFF;
        int bb = baseColor & 0xFF;
        boolean canCullNeighbors = (cullGrid != null && (flags & 4) != 0);

        for (int face = 0; face < 6; face++) {
            float dot = FACE_NX[face] * toEyeX + FACE_NY[face] * toEyeY + FACE_NZ[face] * toEyeZ;
            if (dot <= 0.0F) continue; // Back-facing -> skip!

            // Skip interior hidden faces shared between two solid voxels in 3D Build mode
            if (canCullNeighbors && face != highlightFace) {
                int nr = r + (int) FACE_NX[face];
                int nu = u + (int) FACE_NY[face];
                int nf = f + (int) FACE_NZ[face];
                if (nr >= -3 && nr <= 3 && nu >= -3 && nu <= 3 && nf >= 0 && nf < 8 && cullGrid[nf][3 - nu][nr + 3]) {
                    continue;
                }
            }

            float shade = FACE_SHADE[face];
            int sr = Math.min(255, Math.round(br * shade));
            int sg = Math.min(255, Math.round(bg * shade));
            int sb = Math.min(255, Math.round(bb * shade));
            int faceCol = (alpha << 24) | (sr << 16) | (sg << 8) | sb;

            int[] corners = FACE_CORNERS[face];
            pushQuadCCW(
                    cpx[corners[0]], cpy[corners[0]],
                    cpx[corners[1]], cpy[corners[1]],
                    cpx[corners[2]], cpy[corners[2]],
                    cpx[corners[3]], cpy[corners[3]],
                    faceCol
            );

            // Highlight overlay on the exact hovered face for Minecraft-style face-attach precision
            if (face == highlightFace) {
                pushQuadCCW(
                        cpx[corners[0]], cpy[corners[0]],
                        cpx[corners[1]], cpy[corners[1]],
                        cpx[corners[2]], cpy[corners[2]],
                        cpx[corners[3]], cpy[corners[3]],
                        highlightTint
                );
                for (int e = 0; e < 4; e++) {
                    int ca = corners[e];
                    int cb = corners[(e + 1) & 3];
                    emitScreenLine(cpx[ca], cpy[ca], cpx[cb], cpy[cb], 1.7F, highlightEdge);
                }
                continue;
            }

            // Crisp bevel edges along visible faces so every voxel pops like a solid Minecraft block
            int edgeAlpha = Math.min(255, (alpha * 3) / 4);
            int edgeCol = (flags & 1) != 0
                    ? ((edgeAlpha << 24) | 0xFFF2B0)
                    : ((flags & 2) != 0 ? 0xE8FFFFFF : ((edgeAlpha << 24) | 0x0A1624));
            float ew = (flags & 3) != 0 ? 1.15F : 0.75F;
            for (int e = 0; e < 4; e++) {
                int ca = corners[e];
                int cb = corners[(e + 1) & 3];
                emitScreenLine(cpx[ca], cpy[ca], cpx[cb], cpy[cb], ew, edgeCol);
            }
        }
    }

    private void emitLine3D(float ax, float ay, float az, float bx, float by, float bz, float width, int color) {
        float[] pt = new float[4];
        if (!projectPoint(ax, ay, az, pt, 0)) return;
        if (!projectPoint(bx, by, bz, pt, 2)) return;
        emitScreenLine(pt[0], pt[1], pt[2], pt[3], width, color);
    }

    private void emitScreenLine(float x0, float y0, float x1, float y1, float thickness, int color) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float lenSq = dx * dx + dy * dy;
        if (lenSq < 0.04F) return;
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
        // MC's GUI orthographic projection flips Y (0 at top, H at bottom), so front-facing quads matching
        // ColoredRectangleRenderState ((x0,y0)->(x0,y1)->(x1,y1)->(x1,y0)) have cross <= 0 in screen coords!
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
