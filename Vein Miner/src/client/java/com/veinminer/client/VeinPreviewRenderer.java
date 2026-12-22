package com.veinminer.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.veinminer.FastSectionScanner;
import com.veinminer.MiningShape;
import com.veinminer.VeinMinerConfig;
import com.veinminer.VeinMiningLogic;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Ultra-lightweight client-side wireframe preview of blocks that will be harvested by Vein Miner
 * or Shaped Mining when sneaking.
 * <p>
 * Combines:
 * <ul>
 *   <li>Direct {@link FastSectionScanner.SectionTargetLookup} bit-packed client BFS + 33^3 L1 bit-tensor</li>
 *   <li>Compact 3D bounding-box bit-grid silhouette extraction + X/Y/Z collinear edge merging</li>
 *   <li>4-float axis-split edge cache with constant per-axis normals (0 branches, 0 allocations per frame)</li>
 *   <li>Optional Reversed-Z strictly-occluded Depth-Peek pass ({@link CompareOp#LESS_THAN}) so buried ore
 *       or tunnel depth shows softly behind rock with zero overdraw on exposed front edges.</li>
 * </ul>
 */
public final class VeinPreviewRenderer {
    // Exposed front-edge colors (crisp, bright)
    private static final int COLOR_ORE_VEIN = 0xEB38EEFF;       // Electric cyan-aqua
    private static final int COLOR_SHAPED_MODE = 0xEBFFCC33;    // Warm amber-gold
    // Occluded behind-rock Depth-Peek colors (softer cool-shifted blueprint tint)
    private static final int PEEK_ORE_VEIN = 0x5518B8E0;        // Soft ice-teal
    private static final int PEEK_SHAPED_MODE = 0x55D49422;     // Soft bronze-amber

    private static final float FRONT_LINE_WIDTH = 2.5F;
    private static final float PEEK_LINE_WIDTH = 1.5F;

    private static final int MAX_BITGRID_VOLUME = 24576;

    // Reversed-Z strictly-occluded translucent line variant (MC 26.4 uses GREATER_THAN_OR_EQUAL for visible depth,
    // so LESS_THAN renders ONLY segments hidden behind solid terrain with zero overdraw on exposed edges).
    private static final LineRenderPipelineVariant DEPTH_PEEK_VARIANT = new LineRenderPipelineVariant(
            "veinminer_depth_peek",
            new ColorTargetState(BlendFunction.TRANSLUCENT),
            new DepthStencilState(CompareOp.LESS_THAN, false),
            false
    );
    private static RenderType depthPeekRenderType;

    // 33^3 L1-resident BFS visited bit-tensor (4.5 KB) with dirty-word O(W) reset
    private static final int BFS_RADIUS = 16;
    private static final int BFS_DIM = BFS_RADIUS * 2 + 1;
    private static final int BFS_AREA = BFS_DIM * BFS_DIM;
    private static final int BFS_VOLUME = BFS_AREA * BFS_DIM;
    private static final int BFS_WORDS = (BFS_VOLUME >> 6) + 1;
    private static final int BFS_CENTER = BFS_RADIUS + BFS_RADIUS * BFS_DIM + BFS_RADIUS * BFS_AREA;
    private static final long[] BFS_TENSOR = new long[BFS_WORDS];
    private static final int[] BFS_DIRTY_WORDS = new int[BFS_WORDS];

    private static final int[] OFFSET_X = new int[26];
    private static final int[] OFFSET_Y = new int[26];
    private static final int[] OFFSET_Z = new int[26];
    private static final int[] OFFSET_TENSOR = new int[26];

    private static final int[] GAP_OFFSET_X = new int[98];
    private static final int[] GAP_OFFSET_Y = new int[98];
    private static final int[] GAP_OFFSET_Z = new int[98];
    private static final int[] GAP_OFFSET_TENSOR = new int[98];

    static {
        int idx = 0;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (x == 0 && y == 0 && z == 0) continue;
                    OFFSET_X[idx] = x;
                    OFFSET_Y[idx] = y;
                    OFFSET_Z[idx] = z;
                    OFFSET_TENSOR[idx] = x + y * BFS_DIM + z * BFS_AREA;
                    idx++;
                }
            }
        }
        int gIdx = 0;
        for (int x = -2; x <= 2; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    if (Math.abs(x) <= 1 && Math.abs(y) <= 1 && Math.abs(z) <= 1) continue;
                    GAP_OFFSET_X[gIdx] = x;
                    GAP_OFFSET_Y[gIdx] = y;
                    GAP_OFFSET_Z[gIdx] = z;
                    GAP_OFFSET_TENSOR[gIdx] = x + y * BFS_DIM + z * BFS_AREA;
                    gIdx++;
                }
            }
        }
    }

    // Dirty-flag cache state (0 recomputation on steady frames)
    private static long lastAimPos = Long.MIN_VALUE;
    private static Direction lastHitFace = null;
    private static Direction lastPlayerHoriz = null;
    private static String lastShapeId = null;
    private static int lastTunnelDepth = -1;
    private static Item lastHeldItem = null;
    private static BlockState lastAimState = null;
    private static long lastTickBucket = Long.MIN_VALUE;
    private static int configRevision = 0;
    private static int lastConfigRevision = -1;

    // Reusable primitive scratch buffers (0 heap allocations during steady gameplay)
    private static final FastSectionScanner.SectionTargetLookup CLIENT_SECTION_LOOKUP =
            new FastSectionScanner.SectionTargetLookup();
    private static long[] previewBlocks = new long[256];
    private static long[] occBits = new long[256];
    private static long[] cornerVisitedBits = new long[320];
    // Fallback sets only used when a preview bounding box exceeds MAX_BITGRID_VOLUME (extreme 1D snake)
    private static final LongOpenHashSet fallbackBlockSet = new LongOpenHashSet(128);
    private static final LongOpenHashSet fallbackVisitedCorners = new LongOpenHashSet(256);

    // Axis-split compact 4-float edge buffer:
    //   [0 .. xEdgeEnd)        -> X-edges [x1, x2, y, z]  normal=(1,0,0)
    //   [xEdgeEnd .. yEdgeEnd) -> Y-edges [x, y1, y2, z]  normal=(0,1,0)
    //   [yEdgeEnd .. edgeCount)-> Z-edges [x, y, z1, z2]  normal=(0,0,1)
    private static float[] edgeCoords = new float[4 * 64];
    private static int xEdgeEnd = 0;
    private static int yEdgeEnd = 0;
    private static int edgeCount = 0;
    private static int lastPreviewBlockCount = 0;
    private static boolean lastPreviewShaped = false;
    private static boolean previewRenderedThisFrame = false;
    private static long activeOutlinePos = Long.MIN_VALUE;
    private static int frontColor = COLOR_ORE_VEIN;
    private static int peekColor = PEEK_ORE_VEIN;

    private static final SubmitNodeCollector.CustomGeometryRenderer FRONT_RENDERER =
            (pose, vc) -> emitAllAxisEdges(pose, vc, frontColor, FRONT_LINE_WIDTH);
    private static final SubmitNodeCollector.CustomGeometryRenderer PEEK_RENDERER =
            (pose, vc) -> emitAllAxisEdges(pose, vc, peekColor, PEEK_LINE_WIDTH);

    private VeinPreviewRenderer() {
    }

    private static RenderType getDepthPeekRenderType() {
        if (depthPeekRenderType == null) {
            RenderPipeline pipeline = RenderPipelines.lines(new RenderPipelines.LinesParameters(DEPTH_PEEK_VARIANT, null));
            registerIrisLinesPipeline(pipeline);
            depthPeekRenderType = RenderType.create(
                    "veinminer:depth_peek_lines",
                    RenderSetup.nonOitBuilder(pipeline)
                            .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                            .createRenderSetup()
            );
        }
        return depthPeekRenderType;
    }

    /** Registers our custom depth-peek line pipeline with Iris Shaders when present (zero compile dependency). */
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

    public static void invalidate() {
        configRevision++;
        edgeCount = 0;
        xEdgeEnd = 0;
        yEdgeEnd = 0;
        lastPreviewBlockCount = 0;
        previewRenderedThisFrame = false;
        activeOutlinePos = Long.MIN_VALUE;
        lastAimPos = Long.MIN_VALUE;
    }

    public static int getLastPreviewBlockCount() {
        return previewRenderedThisFrame ? lastPreviewBlockCount : 0;
    }

    public static boolean isPreviewActiveNow() {
        return previewRenderedThisFrame && edgeCount > 0;
    }

    public static boolean isLastPreviewShaped() {
        return lastPreviewShaped;
    }

    /** Fast eligibility check for the 8x8 crosshair micro-icon even before activation is held. */
    public static boolean isAimEligible(LocalPlayer player, ClientLevel level, BlockHitResult hit) {
        if (player == null || level == null || hit == null) return false;
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) return false;
        VeinMinerConfig cfg = VeinMinerConfig.get();
        String shapeId = cfg.activeMiningShape != null ? cfg.activeMiningShape : MiningShape.SHAPELESS;
        if (MiningShape.isShapeless(shapeId)) {
            Block b = state.getBlock();
            if (!VeinMiningLogic.isProtectedOreOrConfigured(b)) return false;
            if (cfg.isDisabledBlock(BuiltInRegistries.BLOCK.getKey(b).toString())) return false;
            if (!VeinMiningLogic.isValidPickaxe(player.getMainHandItem())) return false;
            return player.isCreative() || !state.requiresCorrectToolForDrops() || player.hasCorrectToolForDrops(state);
        } else {
            return MiningShape.hasShapedTool(player, state);
        }
    }

    public static void initialize() {
        LevelRenderEvents.COLLECT_SUBMITS.register(VeinPreviewRenderer::onCollectSubmits);
        LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register(VeinPreviewRenderer::onBeforeBlockOutline);
    }

    /** Hides vanilla's redundant black block wireframe on the aimed block while our merged silhouette is active. */
    private static boolean onBeforeBlockOutline(LevelSubmitContext context, BlockOutlineRenderState outlineState) {
        if (!previewRenderedThisFrame || edgeCount <= 0 || outlineState == null) {
            return true;
        }
        return outlineState.pos().asLong() != activeOutlinePos;
    }

    private static void onCollectSubmits(LevelSubmitContext context) {
        previewRenderedThisFrame = false;
        activeOutlinePos = Long.MIN_VALUE;
        VeinMinerConfig cfg = VeinMinerConfig.get();
        if (!cfg.showPreviewOutline) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            edgeCount = 0;
            lastPreviewBlockCount = 0;
            lastAimPos = Long.MIN_VALUE;
            return;
        }
        if (mc.gui.screen() != null || !VeinMinerClient.isLocalActivationActive(player)) {
            return;
        }
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockPos aimPos = blockHit.getBlockPos();
        long aimLong = aimPos.asLong();
        Direction hitFace = blockHit.getDirection();
        Direction playerHoriz = player.getDirection();
        String shapeId = cfg.activeMiningShape != null ? cfg.activeMiningShape : MiningShape.SHAPELESS;
        int tunnelDepth = cfg.shapedTunnelDepth;
        ItemStack mainHand = player.getMainHandItem();
        Item heldItem = mainHand.getItem();
        BlockState aimState = level.getBlockState(aimPos);
        // 20-tick periodic refresh catches neighbor changes while keeping steady-aim CPU near 0%
        long tickBucket = level.getGameTime() / 20L;

        if (aimLong != lastAimPos
                || hitFace != lastHitFace
                || playerHoriz != lastPlayerHoriz
                || !shapeId.equals(lastShapeId)
                || tunnelDepth != lastTunnelDepth
                || heldItem != lastHeldItem
                || aimState != lastAimState
                || tickBucket != lastTickBucket
                || configRevision != lastConfigRevision) {
            lastAimPos = aimLong;
            lastHitFace = hitFace;
            lastPlayerHoriz = playerHoriz;
            lastShapeId = shapeId;
            lastTunnelDepth = tunnelDepth;
            lastHeldItem = heldItem;
            lastAimState = aimState;
            lastTickBucket = tickBucket;
            lastConfigRevision = configRevision;
            rebuildPreview(level, player, aimPos, aimState, hitFace, cfg, shapeId, tunnelDepth);
        }

        if (edgeCount <= 0) {
            return;
        }

        previewRenderedThisFrame = true;
        activeOutlinePos = aimLong;

        Vec3 camPos = context.levelState().cameraRenderState.pos;
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.linesDepthBias(), FRONT_RENDERER);
        if (cfg.showPreviewThroughBlocks) {
            context.submitNodeCollector().submitCustomGeometry(poseStack, getDepthPeekRenderType(), PEEK_RENDERER);
        }
        poseStack.popPose();
    }

    private static void rebuildPreview(
            ClientLevel level,
            LocalPlayer player,
            BlockPos aimPos,
            BlockState aimState,
            Direction hitFace,
            VeinMinerConfig cfg,
            String shapeId,
            int tunnelDepth
    ) {
        edgeCount = 0;
        xEdgeEnd = 0;
        yEdgeEnd = 0;
        lastPreviewBlockCount = 0;
        if (aimState.isAir() || !aimState.getFluidState().isEmpty()) {
            return;
        }

        int count;
        if (MiningShape.isShapeless(shapeId)) {
            Block targetBlock = aimState.getBlock();
            if (!VeinMiningLogic.isProtectedOreOrConfigured(targetBlock)) return;
            String blockId = BuiltInRegistries.BLOCK.getKey(targetBlock).toString();
            if (cfg.isDisabledBlock(blockId)) return;
            if (!VeinMiningLogic.isValidPickaxe(player.getMainHandItem())) return;
            if (!player.isCreative() && aimState.requiresCorrectToolForDrops() && !player.hasCorrectToolForDrops(aimState)) return;

            int limit = Math.min(VeinMiningLogic.getEffectiveBlockLimit(targetBlock), 256);
            if (previewBlocks.length < limit) {
                previewBlocks = new long[limit];
            }
            count = collectClientVeinFast(level, aimPos.getX(), aimPos.getY(), aimPos.getZ(), targetBlock, aimState, limit);
            frontColor = COLOR_ORE_VEIN;
            peekColor = PEEK_ORE_VEIN;
            lastPreviewShaped = false;
        } else {
            if (!MiningShape.hasShapedTool(player, aimState)) return;
            int limit = Math.min(VeinMinerConfig.clamp(cfg.maxVeinSize, VeinMinerConfig.MIN_VEIN_LIMIT, VeinMinerConfig.MAX_VEIN_LIMIT), 256);
            if (previewBlocks.length < limit) {
                previewBlocks = new long[limit];
            }
            count = MiningShape.collectShapedBlocks(level, player, aimPos, aimState, hitFace, cfg, shapeId, tunnelDepth, limit, previewBlocks);
            frontColor = COLOR_SHAPED_MODE;
            peekColor = PEEK_SHAPED_MODE;
            lastPreviewShaped = true;
        }

        if (count <= 0) {
            return;
        }
        lastPreviewBlockCount = count;

        extractMergedSilhouetteEdges(count);
    }

    /**
     * Direct chunk-section bit-packed client BFS with 33^3 L1 bit-tensor, dirty-word reset,
     * O(1) crop-maturity filtering, optional 1-block gap bridging, and same-section interior slot hoisting.
     */
    private static int collectClientVeinFast(ClientLevel level, int startX, int startY, int startZ, Block targetBlock, BlockState originState, int maxBlocks) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        int groupId = VeinMiningLogic.getBlockGroupId(targetBlock);
        int cropFilter = cfg.distinguishGrownCrops ? VeinMiningLogic.getCropMaturityFilter(originState) : 0;
        boolean bridgeGap = cfg.bridgeOneBlockGap;
        CLIENT_SECTION_LOOKUP.begin(level, targetBlock, groupId, cropFilter);
        int dirtyCount = 0;
        boolean useTensor = true;
        LongOpenHashSet overflowVisited = null;
        try {
            int head = 0;
            int tail = 0;
            previewBlocks[tail++] = BlockPos.asLong(startX, startY, startZ);
            int centerWord = BFS_CENTER >> 6;
            BFS_TENSOR[centerWord] = 1L << BFS_CENTER;
            BFS_DIRTY_WORDS[dirtyCount++] = centerWord;

            while (head < tail && tail < maxBlocks) {
                long current = previewBlocks[head++];
                int cx = BlockPos.getX(current);
                int cy = BlockPos.getY(current);
                int cz = BlockPos.getZ(current);

                int baseDx = cx - startX + BFS_RADIUS;
                int baseDy = cy - startY + BFS_RADIUS;
                int baseDz = cz - startZ + BFS_RADIUS;

                if (useTensor && !bridgeGap
                        && baseDx > 0 && baseDx < BFS_DIM - 1
                        && baseDy > 0 && baseDy < BFS_DIM - 1
                        && baseDz > 0 && baseDz < BFS_DIM - 1) {
                    int baseIndex = baseDx + baseDy * BFS_DIM + baseDz * BFS_AREA;
                    int lx = cx & 15;
                    int ly = cy & 15;
                    int lz = cz & 15;

                    if (lx >= 1 && lx <= 14 && ly >= 1 && ly <= 14 && lz >= 1 && lz <= 14) {
                        FastSectionScanner.SectionTargetLookup.CachedSection slot = CLIENT_SECTION_LOOKUP.resolveSlot(cx, cy, cz);
                        if (slot == null || !slot.hasTarget()) continue;
                        for (int i = 0; i < 26; i++) {
                            int tIdx = baseIndex + OFFSET_TENSOR[i];
                            int word = tIdx >> 6;
                            long mask = 1L << tIdx;
                            long prevWord = BFS_TENSOR[word];
                            if ((prevWord & mask) == 0L) {
                                if (prevWord == 0L) {
                                    BFS_DIRTY_WORDS[dirtyCount++] = word;
                                }
                                BFS_TENSOR[word] = prevWord | mask;
                                int ox = OFFSET_X[i], oy = OFFSET_Y[i], oz = OFFSET_Z[i];
                                if (slot.isLocalTarget(CLIENT_SECTION_LOOKUP, lx + ox, ly + oy, lz + oz)) {
                                    previewBlocks[tail++] = BlockPos.asLong(cx + ox, cy + oy, cz + oz);
                                    if (tail >= maxBlocks) break;
                                }
                            }
                        }
                        continue;
                    }

                    for (int i = 0; i < 26; i++) {
                        int tIdx = baseIndex + OFFSET_TENSOR[i];
                        int word = tIdx >> 6;
                        long mask = 1L << tIdx;
                        long prevWord = BFS_TENSOR[word];
                        if ((prevWord & mask) == 0L) {
                            if (prevWord == 0L) {
                                BFS_DIRTY_WORDS[dirtyCount++] = word;
                            }
                            BFS_TENSOR[word] = prevWord | mask;
                            int nx = cx + OFFSET_X[i];
                            int ny = cy + OFFSET_Y[i];
                            int nz = cz + OFFSET_Z[i];
                            if (CLIENT_SECTION_LOOKUP.isTarget(nx, ny, nz)) {
                                previewBlocks[tail++] = BlockPos.asLong(nx, ny, nz);
                                if (tail >= maxBlocks) break;
                            }
                        }
                    }
                    continue;
                }

                int baseIndex = baseDx + baseDy * BFS_DIM + baseDz * BFS_AREA;
                int passes = bridgeGap ? 2 : 1;
                for (int pass = 0; pass < passes && tail < maxBlocks; pass++) {
                    int[] oxArr = pass == 0 ? OFFSET_X : GAP_OFFSET_X;
                    int[] oyArr = pass == 0 ? OFFSET_Y : GAP_OFFSET_Y;
                    int[] ozArr = pass == 0 ? OFFSET_Z : GAP_OFFSET_Z;
                    int[] otArr = pass == 0 ? OFFSET_TENSOR : GAP_OFFSET_TENSOR;
                    for (int i = 0; i < oxArr.length; i++) {
                        int nx = cx + oxArr[i];
                        int ny = cy + oyArr[i];
                        int nz = cz + ozArr[i];

                        if (useTensor) {
                            int ndx = baseDx + oxArr[i];
                            int ndy = baseDy + oyArr[i];
                            int ndz = baseDz + ozArr[i];
                            if (ndx < 0 || ndx >= BFS_DIM || ndy < 0 || ndy >= BFS_DIM || ndz < 0 || ndz >= BFS_DIM) {
                                overflowVisited = new LongOpenHashSet(Math.max(dirtyCount * 16, 128));
                                for (int d = 0; d < dirtyCount; d++) {
                                    int w = BFS_DIRTY_WORDS[d];
                                    long bits = BFS_TENSOR[w];
                                    BFS_TENSOR[w] = 0L;
                                    int baseBit = w << 6;
                                    while (bits != 0L) {
                                        int idx = baseBit | Long.numberOfTrailingZeros(bits);
                                        bits &= (bits - 1L);
                                        int rz = idx / BFS_AREA;
                                        int rem = idx - rz * BFS_AREA;
                                        int ry = rem / BFS_DIM;
                                        int rx = rem - ry * BFS_DIM;
                                        overflowVisited.add(BlockPos.asLong(startX + rx - BFS_RADIUS, startY + ry - BFS_RADIUS, startZ + rz - BFS_RADIUS));
                                    }
                                }
                                dirtyCount = 0;
                                useTensor = false;
                            }
                        }

                        boolean unvisited;
                        if (useTensor) {
                            int tIdx = baseIndex + otArr[i];
                            int word = tIdx >> 6;
                            long mask = 1L << tIdx;
                            long prevWord = BFS_TENSOR[word];
                            unvisited = (prevWord & mask) == 0L;
                            if (unvisited) {
                                if (prevWord == 0L) {
                                    BFS_DIRTY_WORDS[dirtyCount++] = word;
                                }
                                BFS_TENSOR[word] = prevWord | mask;
                            }
                        } else {
                            unvisited = overflowVisited.add(BlockPos.asLong(nx, ny, nz));
                        }

                        if (unvisited && CLIENT_SECTION_LOOKUP.isTarget(nx, ny, nz)) {
                            previewBlocks[tail++] = BlockPos.asLong(nx, ny, nz);
                            if (tail >= maxBlocks) break;
                        }
                    }
                }
            }
            return tail;
        } finally {
            CLIENT_SECTION_LOOKUP.end();
            for (int i = 0; i < dirtyCount; i++) {
                BFS_TENSOR[BFS_DIRTY_WORDS[i]] = 0L;
            }
        }
    }

    /** True iff an edge shared by 4 adjacent blocks (occupancy bits b0..b3) is a visible outer/crease edge. */
    private static boolean isSilhouetteEdge(boolean b0, boolean b1, boolean b2, boolean b3) {
        int m = (b0 ? 1 : 0) | (b1 ? 2 : 0) | (b2 ? 4 : 0) | (b3 ? 8 : 0);
        return m == 1 || m == 2 || m == 4 || m == 8
                || m == 7 || m == 11 || m == 13 || m == 14
                || m == 9 || m == 6;
    }

    private static void pushEdge4(float a, float b, float c, float d) {
        int base = edgeCount * 4;
        if (base + 4 > edgeCoords.length) {
            edgeCoords = Arrays.copyOf(edgeCoords, edgeCoords.length * 2);
        }
        edgeCoords[base] = a;
        edgeCoords[base + 1] = b;
        edgeCoords[base + 2] = c;
        edgeCoords[base + 3] = d;
        edgeCount++;
    }

    /** Bounds-check-free bit lookup into the 1-voxel-padded occupancy bit-grid. */
    private static boolean hasPaddedBit(int bit) {
        return (occBits[bit >>> 6] & (1L << bit)) != 0L;
    }

    private static boolean markCorner(int cx, int cy, int cz, int csx, int cStrideZ) {
        int bit = cx + cy * csx + cz * cStrideZ;
        int word = bit >>> 6;
        long mask = 1L << bit;
        if ((cornerVisitedBits[word] & mask) != 0L) return false;
        cornerVisitedBits[word] |= mask;
        return true;
    }

    private static boolean hasPaddedXEdge(int rx, int ry, int rz, int psx, int pStrideZ) {
        int base = (rx + 1) + (ry + 1) * psx + (rz + 1) * pStrideZ;
        return isSilhouetteEdge(
                hasPaddedBit(base),
                hasPaddedBit(base - psx),
                hasPaddedBit(base - pStrideZ),
                hasPaddedBit(base - psx - pStrideZ)
        );
    }

    private static boolean hasPaddedYEdge(int rx, int ry, int rz, int psx, int pStrideZ) {
        int base = (rx + 1) + (ry + 1) * psx + (rz + 1) * pStrideZ;
        return isSilhouetteEdge(
                hasPaddedBit(base),
                hasPaddedBit(base - 1),
                hasPaddedBit(base - pStrideZ),
                hasPaddedBit(base - 1 - pStrideZ)
        );
    }

    private static boolean hasPaddedZEdge(int rx, int ry, int rz, int psx, int pStrideZ) {
        int base = (rx + 1) + (ry + 1) * psx + (rz + 1) * pStrideZ;
        return isSilhouetteEdge(
                hasPaddedBit(base),
                hasPaddedBit(base - 1),
                hasPaddedBit(base - psx),
                hasPaddedBit(base - 1 - psx)
        );
    }

    /**
     * Extracts deduplicated outer silhouette/crease edges and merges collinear consecutive segments
     * along X, Y, and Z into a compact 4-float axis-split array.
     * Uses an O(1) solid-cuboid shortcut (~15 ns for 3x3 slices, tunnels, cubes, and solid ore blocks)
     * and a bounds-check-free 1-voxel-padded L1 bit-grid for irregular veins and custom patterns.
     */
    private static void extractMergedSilhouetteEdges(int blockCount) {
        edgeCount = 0;

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int bx = BlockPos.getX(p);
            int by = BlockPos.getY(p);
            int bz = BlockPos.getZ(p);
            if (bx < minX) minX = bx;
            if (bx > maxX) maxX = bx;
            if (by < minY) minY = by;
            if (by > maxY) maxY = by;
            if (bz < minZ) minZ = bz;
            if (bz > maxZ) maxZ = bz;
        }

        int sx = maxX - minX + 1;
        int sy = maxY - minY + 1;
        int sz = maxZ - minZ + 1;
        long volLong = (long) sx * sy * sz;

        // O(1) Pigeonhole solid-cuboid fast path: if all cells in the bounding box are filled,
        // the exact merged silhouette is unconditionally the 12 edges of the bounding cuboid!
        if ((long) blockCount == volLong) {
            float x0 = minX, x1 = maxX + 1;
            float y0 = minY, y1 = maxY + 1;
            float z0 = minZ, z1 = maxZ + 1;
            pushEdge4(x0, x1, y0, z0);
            pushEdge4(x0, x1, y1, z0);
            pushEdge4(x0, x1, y0, z1);
            pushEdge4(x0, x1, y1, z1);
            xEdgeEnd = 4;
            pushEdge4(x0, y0, y1, z0);
            pushEdge4(x1, y0, y1, z0);
            pushEdge4(x0, y0, y1, z1);
            pushEdge4(x1, y0, y1, z1);
            yEdgeEnd = 8;
            pushEdge4(x0, y0, z0, z1);
            pushEdge4(x1, y0, z0, z1);
            pushEdge4(x0, y1, z0, z1);
            pushEdge4(x1, y1, z0, z1);
            return;
        }

        long paddedVol = (long) (sx + 2) * (sy + 2) * (sz + 2);
        if (paddedVol <= MAX_BITGRID_VOLUME) {
            extractWithPaddedBitGrid(blockCount, minX, minY, minZ, sx, sy, sz);
        } else {
            extractWithHashSetFallback(blockCount);
        }
    }

    private static void extractWithPaddedBitGrid(int blockCount, int minX, int minY, int minZ, int sx, int sy, int sz) {
        int psx = sx + 2;
        int psy = sy + 2;
        int psz = sz + 2;
        int pStrideZ = psx * psy;
        int occWords = ((pStrideZ * psz) + 63) >>> 6;
        if (occBits.length < occWords) {
            occBits = new long[occWords];
        }
        Arrays.fill(occBits, 0, occWords, 0L);

        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int px = BlockPos.getX(p) - minX + 1;
            int py = BlockPos.getY(p) - minY + 1;
            int pz = BlockPos.getZ(p) - minZ + 1;
            int bit = px + py * psx + pz * pStrideZ;
            occBits[bit >>> 6] |= (1L << bit);
        }

        int csx = sx + 1;
        int csy = sy + 1;
        int csz = sz + 1;
        int cStrideZ = csx * csy;
        int cornerWords = ((cStrideZ * csz) + 63) >>> 6;
        if (cornerVisitedBits.length < cornerWords) {
            cornerVisitedBits = new long[cornerWords];
        }

        // Pass 1: X-aligned edges -> [x1, x2, y, z]
        Arrays.fill(cornerVisitedBits, 0, cornerWords, 0L);
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int rx = BlockPos.getX(p) - minX;
            int ry = BlockPos.getY(p) - minY;
            int rz = BlockPos.getZ(p) - minZ;
            for (int dy = 0; dy <= 1; dy++) {
                int ey = ry + dy;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = rz + dz;
                    if (!markCorner(rx, ey, ez, csx, cStrideZ)) continue;
                    if (!hasPaddedXEdge(rx, ey, ez, psx, pStrideZ)) continue;

                    int xStart = rx;
                    while (xStart > 0 && hasPaddedXEdge(xStart - 1, ey, ez, psx, pStrideZ)
                            && markCorner(xStart - 1, ey, ez, csx, cStrideZ)) {
                        xStart--;
                    }
                    int xEnd = rx + 1;
                    while (xEnd < sx && hasPaddedXEdge(xEnd, ey, ez, psx, pStrideZ)
                            && markCorner(xEnd, ey, ez, csx, cStrideZ)) {
                        xEnd++;
                    }
                    pushEdge4(minX + xStart, minX + xEnd, minY + ey, minZ + ez);
                }
            }
        }
        xEdgeEnd = edgeCount;

        // Pass 2: Y-aligned edges -> [x, y1, y2, z]
        Arrays.fill(cornerVisitedBits, 0, cornerWords, 0L);
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int rx = BlockPos.getX(p) - minX;
            int ry = BlockPos.getY(p) - minY;
            int rz = BlockPos.getZ(p) - minZ;
            for (int dx = 0; dx <= 1; dx++) {
                int ex = rx + dx;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = rz + dz;
                    if (!markCorner(ex, ry, ez, csx, cStrideZ)) continue;
                    if (!hasPaddedYEdge(ex, ry, ez, psx, pStrideZ)) continue;

                    int yStart = ry;
                    while (yStart > 0 && hasPaddedYEdge(ex, yStart - 1, ez, psx, pStrideZ)
                            && markCorner(ex, yStart - 1, ez, csx, cStrideZ)) {
                        yStart--;
                    }
                    int yEnd = ry + 1;
                    while (yEnd < sy && hasPaddedYEdge(ex, yEnd, ez, psx, pStrideZ)
                            && markCorner(ex, yEnd, ez, csx, cStrideZ)) {
                        yEnd++;
                    }
                    pushEdge4(minX + ex, minY + yStart, minY + yEnd, minZ + ez);
                }
            }
        }
        yEdgeEnd = edgeCount;

        // Pass 3: Z-aligned edges -> [x, y, z1, z2]
        Arrays.fill(cornerVisitedBits, 0, cornerWords, 0L);
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int rx = BlockPos.getX(p) - minX;
            int ry = BlockPos.getY(p) - minY;
            int rz = BlockPos.getZ(p) - minZ;
            for (int dx = 0; dx <= 1; dx++) {
                int ex = rx + dx;
                for (int dy = 0; dy <= 1; dy++) {
                    int ey = ry + dy;
                    if (!markCorner(ex, ey, rz, csx, cStrideZ)) continue;
                    if (!hasPaddedZEdge(ex, ey, rz, psx, pStrideZ)) continue;

                    int zStart = rz;
                    while (zStart > 0 && hasPaddedZEdge(ex, ey, zStart - 1, psx, pStrideZ)
                            && markCorner(ex, ey, zStart - 1, csx, cStrideZ)) {
                        zStart--;
                    }
                    int zEnd = rz + 1;
                    while (zEnd < sz && hasPaddedZEdge(ex, ey, zEnd, psx, pStrideZ)
                            && markCorner(ex, ey, zEnd, csx, cStrideZ)) {
                        zEnd++;
                    }
                    pushEdge4(minX + ex, minY + ey, minZ + zStart, minZ + zEnd);
                }
            }
        }
    }

    private static boolean hasSetXEdge(int x, int y, int z) {
        return isSilhouetteEdge(
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y - 1, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z - 1)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y - 1, z - 1))
        );
    }

    private static boolean hasSetYEdge(int x, int y, int z) {
        return isSilhouetteEdge(
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x - 1, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z - 1)),
                fallbackBlockSet.contains(BlockPos.asLong(x - 1, y, z - 1))
        );
    }

    private static boolean hasSetZEdge(int x, int y, int z) {
        return isSilhouetteEdge(
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x - 1, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y - 1, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x - 1, y - 1, z))
        );
    }

    private static void extractWithHashSetFallback(int blockCount) {
        fallbackBlockSet.clear();
        for (int i = 0; i < blockCount; i++) {
            fallbackBlockSet.add(previewBlocks[i]);
        }

        fallbackVisitedCorners.clear();
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int bx = BlockPos.getX(p), by = BlockPos.getY(p), bz = BlockPos.getZ(p);
            for (int dy = 0; dy <= 1; dy++) {
                int ey = by + dy;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = bz + dz;
                    if (!fallbackVisitedCorners.add(BlockPos.asLong(bx, ey, ez))) continue;
                    if (!hasSetXEdge(bx, ey, ez)) continue;
                    int xStart = bx;
                    while (hasSetXEdge(xStart - 1, ey, ez) && fallbackVisitedCorners.add(BlockPos.asLong(xStart - 1, ey, ez))) xStart--;
                    int xEnd = bx + 1;
                    while (hasSetXEdge(xEnd, ey, ez) && fallbackVisitedCorners.add(BlockPos.asLong(xEnd, ey, ez))) xEnd++;
                    pushEdge4(xStart, xEnd, ey, ez);
                }
            }
        }
        xEdgeEnd = edgeCount;

        fallbackVisitedCorners.clear();
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int bx = BlockPos.getX(p), by = BlockPos.getY(p), bz = BlockPos.getZ(p);
            for (int dx = 0; dx <= 1; dx++) {
                int ex = bx + dx;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = bz + dz;
                    if (!fallbackVisitedCorners.add(BlockPos.asLong(ex, by, ez))) continue;
                    if (!hasSetYEdge(ex, by, ez)) continue;
                    int yStart = by;
                    while (hasSetYEdge(ex, yStart - 1, ez) && fallbackVisitedCorners.add(BlockPos.asLong(ex, yStart - 1, ez))) yStart--;
                    int yEnd = by + 1;
                    while (hasSetYEdge(ex, yEnd, ez) && fallbackVisitedCorners.add(BlockPos.asLong(ex, yEnd, ez))) yEnd++;
                    pushEdge4(ex, yStart, yEnd, ez);
                }
            }
        }
        yEdgeEnd = edgeCount;

        fallbackVisitedCorners.clear();
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int bx = BlockPos.getX(p), by = BlockPos.getY(p), bz = BlockPos.getZ(p);
            for (int dx = 0; dx <= 1; dx++) {
                int ex = bx + dx;
                for (int dy = 0; dy <= 1; dy++) {
                    int ey = by + dy;
                    if (!fallbackVisitedCorners.add(BlockPos.asLong(ex, ey, bz))) continue;
                    if (!hasSetZEdge(ex, ey, bz)) continue;
                    int zStart = bz;
                    while (hasSetZEdge(ex, ey, zStart - 1) && fallbackVisitedCorners.add(BlockPos.asLong(ex, ey, zStart - 1))) zStart--;
                    int zEnd = bz + 1;
                    while (hasSetZEdge(ex, ey, zEnd) && fallbackVisitedCorners.add(BlockPos.asLong(ex, ey, zEnd))) zEnd++;
                    pushEdge4(ex, ey, zStart, zEnd);
                }
            }
        }
        fallbackBlockSet.clear();
        fallbackVisitedCorners.clear();
    }

    /** Branchless 3-pass axis-split emitter: constant unit normals, 4 floats/edge, 0 per-frame allocations. */
    private static void emitAllAxisEdges(PoseStack.Pose pose, VertexConsumer vc, int color, float width) {
        float[] coords = edgeCoords;
        int xEnd = xEdgeEnd;
        int yEnd = yEdgeEnd;
        int total = edgeCount;

        for (int i = 0; i < xEnd; i++) {
            int base = i << 2;
            float x1 = coords[base];
            float x2 = coords[base + 1];
            float y = coords[base + 2];
            float z = coords[base + 3];
            vc.addVertex(pose, x1, y, z).setColor(color).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x2, y, z).setColor(color).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
        }
        for (int i = xEnd; i < yEnd; i++) {
            int base = i << 2;
            float x = coords[base];
            float y1 = coords[base + 1];
            float y2 = coords[base + 2];
            float z = coords[base + 3];
            vc.addVertex(pose, x, y1, z).setColor(color).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, x, y2, z).setColor(color).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
        }
        for (int i = yEnd; i < total; i++) {
            int base = i << 2;
            float x = coords[base];
            float y = coords[base + 1];
            float z1 = coords[base + 2];
            float z2 = coords[base + 3];
            vc.addVertex(pose, x, y, z1).setColor(color).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, x, y, z2).setColor(color).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
        }
    }
}
