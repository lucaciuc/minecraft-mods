package com.lucaciuc.itemfinder;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Ultra-lightweight two-pass wireframe renderer for ground {@link ItemEntity} drops by lucaciuc.
 * <p>
 * Mirrors the Vein Miner / Furnace Array Placer rendering architecture:
 * <ul>
 *   <li>Tick-cached {@code ItemEntity[]} tracking (zero per-frame scan of non-item entities)</li>
 *   <li>Camera-relative double-to-float subtraction (rock-steady precision at any world coordinate)</li>
 *   <li>Zero steady-state heap allocations (flat primitive box arrays, nearest-first cap at 256)</li>
 *   <li>3-pass axis-split emitter with constant unit normals (X, Y + optional valuable pins, Z)</li>
 *   <li>Reversed-Z strictly-occluded Depth-Peek pass ({@link CompareOp#LESS_THAN}) registered with
 *       Iris Shaders' {@code LINES} program so hidden loot glows through terrain with zero overdraw.</li>
 * </ul>
 */
public final class ItemWireframeRenderer {
    private static final int MAX_BOXES = 256;
    private static final float BOX_HALF = 0.20F;
    private static final float BOX_Y_BOTTOM = 0.04F;
    private static final float BOX_Y_TOP = 0.42F;
    private static final float PIN_HEIGHT = 0.56F;
    private static final int DESPAWN_WARN_AGE = 5400; // Last 30 seconds before 5-min (6000t) despawn

    // Reversed-Z strictly-occluded translucent line variant (MC 26.4 uses GREATER_THAN_OR_EQUAL for visible depth,
    // so LESS_THAN renders ONLY line segments occluded behind solid terrain with zero overdraw on exposed edges).
    private static final LineRenderPipelineVariant DEPTH_PEEK_VARIANT = new LineRenderPipelineVariant(
            "itemfinder_depth_peek",
            new ColorTargetState(BlendFunction.TRANSLUCENT),
            new DepthStencilState(CompareOp.LESS_THAN, false),
            false
    );
    private static RenderType depthPeekRenderType;

    // Tick-cached dropped items array (cleared on disconnect/dimension change so zero stale entity leaks)
    private static ItemEntity[] trackedItems = new ItemEntity[64];
    private static int trackedCount = 0;

    // Reusable per-frame camera-relative flat primitive buffers (0 allocations in steady state)
    private static final float[] boxX0 = new float[MAX_BOXES];
    private static final float[] boxY0 = new float[MAX_BOXES];
    private static final float[] boxZ0 = new float[MAX_BOXES];
    private static final float[] boxX1 = new float[MAX_BOXES];
    private static final float[] boxY1 = new float[MAX_BOXES];
    private static final float[] boxZ1 = new float[MAX_BOXES];
    private static final float[] boxDistSq = new float[MAX_BOXES];
    private static final int[] boxFrontCol = new int[MAX_BOXES];
    private static final int[] boxPeekCol = new int[MAX_BOXES];
    private static final boolean[] boxShowPin = new boolean[MAX_BOXES];
    private static int boxCount = 0;
    private static int farthestIdx = 0;
    private static float farthestDistSq = -1.0F;

    private static float activeFrontWidth = 2.4F;
    private static float activePeekWidth = 1.5F;

    private static final SubmitNodeCollector.CustomGeometryRenderer FRONT_RENDERER =
            (pose, vc) -> emitAllBoxesAxisSplit(pose, vc, false, activeFrontWidth);
    private static final SubmitNodeCollector.CustomGeometryRenderer PEEK_RENDERER =
            (pose, vc) -> emitAllBoxesAxisSplit(pose, vc, true, activePeekWidth);

    private ItemWireframeRenderer() {
    }

    public static void initialize() {
        LevelRenderEvents.COLLECT_SUBMITS.register(ItemWireframeRenderer::onCollectSubmits);
    }

    public static void clearTracked() {
        if (trackedCount > 0) {
            Arrays.fill(trackedItems, 0, trackedCount, null);
            trackedCount = 0;
        }
        boxCount = 0;
    }

    /** Called once per client tick to cache active {@link ItemEntity} references without touching render frames. */
    public static void refreshTrackedItems(ClientLevel level) {
        if (!ItemFinderConfig.enabled || level == null) {
            clearTracked();
            return;
        }
        int prev = trackedCount;
        int n = 0;
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof ItemEntity item && !item.isRemoved() && item.isAlive()) {
                if (n >= trackedItems.length) {
                    trackedItems = Arrays.copyOf(trackedItems, trackedItems.length * 2);
                }
                trackedItems[n++] = item;
            }
        }
        if (prev > n) {
            Arrays.fill(trackedItems, n, prev, null);
        }
        trackedCount = n;
    }

    private static RenderType getDepthPeekRenderType() {
        if (depthPeekRenderType == null) {
            RenderPipeline pipeline = RenderPipelines.lines(new RenderPipelines.LinesParameters(DEPTH_PEEK_VARIANT, null));
            registerIrisLinesPipeline(pipeline);
            depthPeekRenderType = RenderType.create(
                    "itemfinder:depth_peek_lines",
                    RenderSetup.nonOitBuilder(pipeline)
                            .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                            .createRenderSetup()
            );
        }
        return depthPeekRenderType;
    }

    /** Optional Iris Shaders integration with zero compile-time dependency. */
    private static void registerIrisLinesPipeline(RenderPipeline pipeline) {
        if (!FabricLoader.getInstance().isModLoaded("iris")) return;
        try {
            Class<?> irisApiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object api = irisApiClass.getMethod("getInstance").invoke(null);
            Class<?> irisProgramClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object linesProgram = Enum.valueOf((Class<? extends Enum>) irisProgramClass, "LINES");
            Method assign = irisApiClass.getMethod("assignPipeline", RenderPipeline.class, irisProgramClass);
            assign.invoke(api, pipeline, linesProgram);
        } catch (Throwable ignored) {
        }
    }

    private static void onCollectSubmits(LevelSubmitContext context) {
        if (!ItemFinderConfig.enabled || trackedCount <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        Vec3 camPos = context.levelState().cameraRenderState.pos;
        double camX = camPos.x;
        double camY = camPos.y;
        double camZ = camPos.z;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);

        int maxRange = ItemFinderConfig.maxRange;
        float maxDistSq = (float) (maxRange * maxRange);
        float fadeStartSq = (maxRange * 0.75F) * (maxRange * 0.75F);
        float fadeSpanInv = 1.0F / Math.max(1.0F, maxRange * 0.25F);

        ItemFinderConfig.FilterMode filter = ItemFinderConfig.filterMode;
        ItemFinderConfig.ColorMode colorMode = ItemFinderConfig.colorMode;
        boolean despawnPulse = ItemFinderConfig.despawnPulse;
        boolean wantPin = ItemFinderConfig.valuablePin;
        boolean wantPeek = ItemFinderConfig.depthPeek;
        ItemFinderConfig.ThicknessPreset thick = ItemFinderConfig.thickness;
        activeFrontWidth = thick.frontWidth;
        activePeekWidth = thick.peekWidth;

        float pulseT = despawnPulse ? (float) (0.5 + 0.5 * Math.sin((level.getGameTime() + pt) * 0.45)) : 0.0F;
        int pulseFrontCol = lerpArgb(0xFFFF3B4E, 0xFFFFAA33, pulseT);
        int pulsePeekCol = lerpArgb(0x88FF3B4E, 0x60FFAA33, pulseT);

        boxCount = 0;
        farthestIdx = 0;
        farthestDistSq = -1.0F;

        for (int i = 0; i < trackedCount; i++) {
            ItemEntity item = trackedItems[i];
            if (item == null || item.isRemoved() || !item.isAlive()) continue;

            // Pure primitive camera-relative interpolation (zero Vec3 alloc, jitter-free at huge coords)
            double ix = item.xo + (item.getX() - item.xo) * pt;
            double iy = item.yo + (item.getY() - item.yo) * pt;
            double iz = item.zo + (item.getZ() - item.zo) * pt;
            float rx = (float) (ix - camX);
            float ry = (float) (iy - camY);
            float rz = (float) (iz - camZ);
            float dSq = rx * rx + ry * ry + rz * rz;
            if (dSq > maxDistSq) continue;

            if (boxCount >= MAX_BOXES && dSq >= farthestDistSq) continue;

            ItemStack stack = item.getItem();
            int cat = ItemClassifier.classify(stack);
            if (!ItemClassifier.passesFilter(cat, filter)) continue;

            int fCol = ItemClassifier.resolveFrontColor(cat, colorMode);
            int pCol = ItemClassifier.resolvePeekColor(cat, colorMode);
            int age = item.getAge();
            boolean expiring = despawnPulse && age >= DESPAWN_WARN_AGE;
            if (expiring) {
                fCol = pulseFrontCol;
                pCol = pulsePeekCol;
            }
            if (dSq > fadeStartSq) {
                float dist = (float) Math.sqrt(dSq);
                float alphaScale = Math.max(0.0F, Math.min(1.0F, (maxRange - dist) * fadeSpanInv));
                fCol = scaleAlpha(fCol, alphaScale);
                pCol = scaleAlpha(pCol, alphaScale);
                if ((fCol >>> 24) < 6 && (pCol >>> 24) < 6) continue;
            }

            int slot;
            if (boxCount < MAX_BOXES) {
                slot = boxCount++;
                if (dSq > farthestDistSq) {
                    farthestDistSq = dSq;
                    farthestIdx = slot;
                }
            } else {
                slot = farthestIdx;
                // Re-scan only on rare >256 overflow replacement
                float nextFar = dSq;
                int nextFarIdx = slot;
                for (int k = 0; k < MAX_BOXES; k++) {
                    if (k != slot && boxDistSq[k] > nextFar) {
                        nextFar = boxDistSq[k];
                        nextFarIdx = k;
                    }
                }
                farthestDistSq = nextFar;
                farthestIdx = nextFarIdx;
            }

            boxX0[slot] = rx - BOX_HALF;
            boxX1[slot] = rx + BOX_HALF;
            boxY0[slot] = ry + BOX_Y_BOTTOM;
            boxY1[slot] = ry + BOX_Y_TOP;
            boxZ0[slot] = rz - BOX_HALF;
            boxZ1[slot] = rz + BOX_HALF;
            boxDistSq[slot] = dSq;
            boxFrontCol[slot] = fCol;
            boxPeekCol[slot] = pCol;
            boxShowPin[slot] = wantPin && (cat >= ItemClassifier.CAT_UNCOMMON || expiring);
        }

        if (boxCount <= 0) {
            return;
        }

        PoseStack poseStack = context.poseStack();
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.linesDepthBias(), FRONT_RENDERER);
        if (wantPeek) {
            context.submitNodeCollector().submitCustomGeometry(poseStack, getDepthPeekRenderType(), PEEK_RENDERER);
        }
    }

    /** Branchless 3-pass axis-split emitter: constant unit normals per pass, 0 heap allocations. */
    private static void emitAllBoxesAxisSplit(PoseStack.Pose pose, VertexConsumer vc, boolean peek, float width) {
        int n = boxCount;
        int[] cols = peek ? boxPeekCol : boxFrontCol;

        // Pass 1: X-aligned edges (4 per box), constant normal (1, 0, 0)
        for (int i = 0; i < n; i++) {
            int c = cols[i];
            if ((c >>> 24) == 0) continue;
            float x0 = boxX0[i], x1 = boxX1[i];
            float y0 = boxY0[i], y1 = boxY1[i];
            float z0 = boxZ0[i], z1 = boxZ1[i];
            vc.addVertex(pose, x0, y0, z0).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y0, z0).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y1, z0).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y1, z0).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y0, z1).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y0, z1).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y1, z1).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y1, z1).setColor(c).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
        }

        // Pass 2: Y-aligned edges (4 per box) + optional vertical valuable pin, constant normal (0, 1, 0)
        for (int i = 0; i < n; i++) {
            int c = cols[i];
            if ((c >>> 24) == 0) continue;
            float x0 = boxX0[i], x1 = boxX1[i];
            float y0 = boxY0[i], y1 = boxY1[i];
            float z0 = boxZ0[i], z1 = boxZ1[i];
            vc.addVertex(pose, x0, y0, z0).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y1, z0).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y0, z0).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y1, z0).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y0, z1).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y1, z1).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y0, z1).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y1, z1).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            if (boxShowPin[i]) {
                float cx = (x0 + x1) * 0.5F;
                float cz = (z0 + z1) * 0.5F;
                vc.addVertex(pose, cx, y1, cz).setColor(c).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width * 0.85F);
                vc.addVertex(pose, cx, y1 + PIN_HEIGHT, cz).setColor(scaleAlpha(c, 0.15F)).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width * 0.85F);
            }
        }

        // Pass 3: Z-aligned edges (4 per box), constant normal (0, 0, 1)
        for (int i = 0; i < n; i++) {
            int c = cols[i];
            if ((c >>> 24) == 0) continue;
            float x0 = boxX0[i], x1 = boxX1[i];
            float y0 = boxY0[i], y1 = boxY1[i];
            float z0 = boxZ0[i], z1 = boxZ1[i];
            vc.addVertex(pose, x0, y0, z0).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y0, z1).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y0, z0).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y0, z1).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y1, z0).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x0, y1, z1).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y1, z0).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x1, y1, z1).setColor(c).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
        }
    }

    private static int scaleAlpha(int argb, float factor) {
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * factor)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int lerpArgb(int a, int b, float t) {
        float inv = 1.0F - t;
        int aa = Math.round(((a >>> 24) & 0xFF) * inv + ((b >>> 24) & 0xFF) * t);
        int ar = Math.round(((a >>> 16) & 0xFF) * inv + ((b >>> 16) & 0xFF) * t);
        int ag = Math.round(((a >>> 8) & 0xFF) * inv + ((b >>> 8) & 0xFF) * t);
        int ab = Math.round((a & 0xFF) * inv + (b & 0xFF) * t);
        return (aa << 24) | (ar << 16) | (ag << 8) | ab;
    }
}
