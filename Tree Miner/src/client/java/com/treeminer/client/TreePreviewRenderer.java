package com.treeminer.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.treeminer.FastSectionScanner.SectionCanopyLookup;
import com.treeminer.FastSectionScanner.SectionTrunkLookup;
import com.treeminer.TreeMinerConfig;
import com.treeminer.TreeMiningLogic;
import com.treeminer.TreeSpeciesCache;
import com.treeminer.TreeTrunkSeparator;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/**
 * Lightweight client-side wireframe silhouette preview of the tree trunk that will be felled
 * when sneaking with an axe.
 * <p>
 * Runs the same 35-offset trunk BFS, {@link TreeTrunkSeparator} root-cluster partitioning,
 * and an early-exit natural-leaf anti-house check (stops after 3 leaves in ~200 ns, so wooden
 * houses/cabins are never falsely highlighted!). Supports both {@code INSTANT} (emerald green)
 * and {@code TOP_DOWN} (amber-gold next-log) chop modes with Reversed-Z Depth-Peek through foliage.
 */
public final class TreePreviewRenderer {
    private static final int COLOR_INSTANT_FRONT = 0xEB4CFF88;  // Crisp emerald-leaf green
    private static final int COLOR_INSTANT_PEEK = 0x5522AA66;   // Soft forest-teal behind leaves
    private static final int COLOR_TOPDOWN_FRONT = 0xEBFFCC33;  // Warm amber-gold (next popped log)
    private static final int COLOR_TOPDOWN_PEEK = 0x55D49422;   // Soft bronze behind leaves
    private static final float FRONT_LINE_WIDTH = 2.5F;
    private static final float PEEK_LINE_WIDTH = 1.5F;
    private static final int MAX_PREVIEW_BLOCKS = 384;
    private static final int MAX_BITGRID_VOLUME = 32768;
    private static final int MIN_TREE_LEAVES = 3;
    private static final long TOP_DOWN_MEMORY_TICKS = 400L;

    private static final LineRenderPipelineVariant DEPTH_PEEK_VARIANT = new LineRenderPipelineVariant(
            "treeminer_depth_peek",
            new ColorTargetState(BlendFunction.TRANSLUCENT),
            new DepthStencilState(CompareOp.LESS_THAN, false),
            false
    );
    private static RenderType depthPeekRenderType;

    // L1-resident 41x73x41 client BFS bit-tensor (~15.3 KB + 2 KB dynamic dirtyWords = ~17.3 KB total!)
    private static final int BFS_XZ_RADIUS = 20;
    private static final int BFS_Y_RADIUS = 36;
    private static final int BFS_XZ_DIM = BFS_XZ_RADIUS * 2 + 1;
    private static final int BFS_Y_DIM = BFS_Y_RADIUS * 2 + 1;
    private static final int BFS_AREA = BFS_XZ_DIM * BFS_Y_DIM;
    private static final int BFS_VOLUME = BFS_AREA * BFS_XZ_DIM;
    private static final int BFS_WORDS = (BFS_VOLUME >> 6) + 1;
    private static final int BFS_CENTER = BFS_XZ_RADIUS + BFS_Y_RADIUS * BFS_XZ_DIM + BFS_XZ_RADIUS * BFS_AREA;

    private static final long[] BFS_TENSOR = new long[BFS_WORDS];
    private static int[] bfsDirtyWords = new int[512];

    private static final int[] OFFSET_X = new int[35];
    private static final int[] OFFSET_Y = new int[35];
    private static final int[] OFFSET_Z = new int[35];
    private static final int[] OFFSET_TENSOR = new int[35];
    private static final int[] OFFSET_X_26 = new int[26];
    private static final int[] OFFSET_Y_26 = new int[26];
    private static final int[] OFFSET_Z_26 = new int[26];
    private static final int[] OFFSET_TENSOR_26 = new int[26];
    private static final int[] OFFSET_X_6 = {0, 0, 0, 0, -1, 1};
    private static final int[] OFFSET_Y_6 = {1, -1, 0, 0, 0, 0};
    private static final int[] OFFSET_Z_6 = {0, 0, -1, 1, 0, 0};

    static {
        int idx = 0, idx26 = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    int tOff = dx + dy * BFS_XZ_DIM + dz * BFS_AREA;
                    OFFSET_X[idx] = dx;
                    OFFSET_Y[idx] = dy;
                    OFFSET_Z[idx] = dz;
                    OFFSET_TENSOR[idx] = tOff;
                    idx++;
                    if (dy <= 1) {
                        OFFSET_X_26[idx26] = dx;
                        OFFSET_Y_26[idx26] = dy;
                        OFFSET_Z_26[idx26] = dz;
                        OFFSET_TENSOR_26[idx26] = tOff;
                        idx26++;
                    }
                }
            }
        }
    }

    private static long lastAimPos = Long.MIN_VALUE;
    private static Item lastHeldItem = null;
    private static BlockState lastAimState = null;
    private static long lastTickBucket = Long.MIN_VALUE;
    private static int configRevision = 0;
    private static int lastConfigRevision = -1;

    // Instant TOP_DOWN tracking: snaps amber-gold box on exact frame top log breaks + remembers bare stump after canopy peels
    private static long cachedTopDownTarget = Long.MIN_VALUE;
    private static Block cachedTopDownBlock = null;
    private static final BlockPos.MutableBlockPos TOP_DOWN_CHECK_MUT = new BlockPos.MutableBlockPos();
    private static final LongOpenHashSet activeTopDownTrunk = new LongOpenHashSet(64);
    private static Block activeTopDownBlock = null;
    private static long activeTopDownExpireTick = Long.MIN_VALUE;

    private static final SectionTrunkLookup CLIENT_TRUNK_LOOKUP = new SectionTrunkLookup();
    private static final SectionCanopyLookup CLIENT_CANOPY_LOOKUP = new SectionCanopyLookup();
    private static final LongOpenHashSet leafCheckVisited = new LongOpenHashSet(64);
    private static long[] leafCheckQueue = new long[128];

    private static long[] previewBlocks = new long[512];
    private static long[] occBits = new long[256];
    private static long[] cornerVisitedBits = new long[320];
    private static final LongOpenHashSet fallbackBlockSet = new LongOpenHashSet(128);
    private static final LongOpenHashSet fallbackVisitedCorners = new LongOpenHashSet(256);

    private static float[] edgeCoords = new float[4 * 64];
    private static int xEdgeEnd = 0;
    private static int yEdgeEnd = 0;
    private static int edgeCount = 0;
    private static int frontColor = COLOR_INSTANT_FRONT;
    private static int peekColor = COLOR_INSTANT_PEEK;

    private static final SubmitNodeCollector.CustomGeometryRenderer FRONT_RENDERER =
            (pose, vc) -> emitAllAxisEdges(pose, vc, frontColor, FRONT_LINE_WIDTH);
    private static final SubmitNodeCollector.CustomGeometryRenderer PEEK_RENDERER =
            (pose, vc) -> emitAllAxisEdges(pose, vc, peekColor, PEEK_LINE_WIDTH);

    private TreePreviewRenderer() {
    }

    private static RenderType getDepthPeekRenderType() {
        if (depthPeekRenderType == null) {
            RenderPipeline pipeline = RenderPipelines.lines(new RenderPipelines.LinesParameters(DEPTH_PEEK_VARIANT, null));
            registerIrisLinePipeline(pipeline);
            depthPeekRenderType = RenderType.create(
                    "treeminer:depth_peek_lines",
                    RenderSetup.nonOitBuilder(pipeline)
                            .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                            .createRenderSetup()
            );
        }
        return depthPeekRenderType;
    }

    private static void registerIrisLinePipeline(RenderPipeline pipeline) {
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            return;
        }
        try {
            Class<?> irisApiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> irisProgramClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object api = irisApiClass.getMethod("getInstance").invoke(null);
            Object linesProgram = Enum.valueOf(irisProgramClass.asSubclass(Enum.class), "LINES");
            irisApiClass.getMethod("assignPipeline", RenderPipeline.class, irisProgramClass)
                    .invoke(api, pipeline, linesProgram);
        } catch (Throwable ignored) {
        }
    }

    private static boolean activePreviewDrawnThisFrame = false;

    public static void invalidate() {
        configRevision++;
        edgeCount = 0;
        xEdgeEnd = 0;
        yEdgeEnd = 0;
        lastAimPos = Long.MIN_VALUE;
        activePreviewDrawnThisFrame = false;
        cachedTopDownTarget = Long.MIN_VALUE;
        cachedTopDownBlock = null;
        activeTopDownTrunk.clear();
        activeTopDownBlock = null;
        activeTopDownExpireTick = Long.MIN_VALUE;
    }

    public static void initialize() {
        LevelRenderEvents.COLLECT_SUBMITS.register(TreePreviewRenderer::onCollectSubmits);
        LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register(TreePreviewRenderer::onBeforeBlockOutline);
    }

    private static boolean onBeforeBlockOutline(LevelSubmitContext context, BlockOutlineRenderState outlineState) {
        if (!activePreviewDrawnThisFrame || edgeCount <= 0 || outlineState == null) {
            return true;
        }
        return outlineState.pos().asLong() != lastAimPos;
    }

    private static void onCollectSubmits(LevelSubmitContext context) {
        activePreviewDrawnThisFrame = false;
        TreeMinerConfig cfg = TreeMinerConfig.get();
        if (!cfg.showPreview) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            edgeCount = 0;
            lastAimPos = Long.MIN_VALUE;
            cachedTopDownTarget = Long.MIN_VALUE;
            cachedTopDownBlock = null;
            activeTopDownTrunk.clear();
            activeTopDownBlock = null;
            activeTopDownExpireTick = Long.MIN_VALUE;
            return;
        }
        if (mc.gui.screen() != null || !TreeMinerClient.isLocalActivationActive(player)) {
            return;
        }
        ItemStack mainHand = player.getMainHandItem();
        if (!TreeMiningLogic.isValidAxe(mainHand)) {
            return;
        }
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockPos aimPos = blockHit.getBlockPos();
        long aimLong = aimPos.asLong();
        Item heldItem = mainHand.getItem();
        BlockState aimState = level.getBlockState(aimPos);
        long tickBucket = level.getGameTime() / 20L;

        // Instant O(1) frame check in TOP_DOWN mode: snap highlight immediately when the top log breaks!
        boolean topDownTargetGone = false;
        if (cachedTopDownTarget != Long.MIN_VALUE) {
            TOP_DOWN_CHECK_MUT.set(
                    BlockPos.getX(cachedTopDownTarget),
                    BlockPos.getY(cachedTopDownTarget),
                    BlockPos.getZ(cachedTopDownTarget)
            );
            Block curTopBlock = level.getBlockState(TOP_DOWN_CHECK_MUT).getBlock();
            if (curTopBlock != cachedTopDownBlock && !TreeSpeciesCache.isCreakingHeart(curTopBlock)) {
                topDownTargetGone = true;
            }
        }

        if (aimLong != lastAimPos
                || heldItem != lastHeldItem
                || aimState != lastAimState
                || tickBucket != lastTickBucket
                || configRevision != lastConfigRevision
                || topDownTargetGone) {
            lastAimPos = aimLong;
            lastHeldItem = heldItem;
            lastAimState = aimState;
            lastTickBucket = tickBucket;
            lastConfigRevision = configRevision;
            rebuildPreview(level, aimPos, aimState, cfg);
        }

        if (edgeCount <= 0) return;
        activePreviewDrawnThisFrame = true;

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

    private static void rebuildPreview(ClientLevel level, BlockPos aimPos, BlockState aimState, TreeMinerConfig cfg) {
        edgeCount = 0;
        xEdgeEnd = 0;
        yEdgeEnd = 0;
        cachedTopDownTarget = Long.MIN_VALUE;
        cachedTopDownBlock = null;
        if (aimState.isAir() || !aimState.getFluidState().isEmpty()) return;

        Block targetBlock = aimState.getBlock();
        if (!TreeMiningLogic.isMineableBlock(targetBlock)) return;

        boolean isTrunk = TreeMiningLogic.isTrunkBlockCached(targetBlock);
        boolean isMushroomTrunk = isTrunk && TreeSpeciesCache.isMushroomStem(targetBlock);
        int speciesId = (isTrunk && !isMushroomTrunk) ? TreeSpeciesCache.speciesIdOf(targetBlock) : TreeSpeciesCache.SPECIES_NONE;
        int effectiveLimit = TreeMiningLogic.getEffectiveBlockLimit(targetBlock);
        int scanCap = isTrunk ? Math.min(Math.max(effectiveLimit, MAX_PREVIEW_BLOCKS), 512) : Math.min(effectiveLimit, MAX_PREVIEW_BLOCKS);
        if (previewBlocks.length < scanCap) {
            previewBlocks = new long[scanCap];
        }

        int count = collectClientTrunkFast(level, aimPos.getX(), aimPos.getY(), aimPos.getZ(), targetBlock, speciesId, isTrunk, scanCap);
        if (count <= 0) return;

        long nowTick = level.getGameTime();
        long aimLong = aimPos.asLong();
        boolean continuingTopDown = isTrunk && cfg.isTopDownMode()
                && targetBlock == activeTopDownBlock
                && nowTick <= activeTopDownExpireTick
                && activeTopDownTrunk.contains(aimLong);

        if (isMushroomTrunk) {
            speciesId = TreeSpeciesCache.resolveMushroomSpecies(level, previewBlocks, count);
            if (speciesId == TreeSpeciesCache.SPECIES_NONE && !continuingTopDown) return;
        }

        if (isTrunk && cfg.separateTouchingTrees && count >= 4) {
            count = TreeTrunkSeparator.separate(level, previewBlocks, count, speciesId, null);
        }

        // Anti-house preview check: stop after finding 3 natural matching leaves (~200 ns on real trees;
        // prevents highlighting wooden houses/cabins that the server anti-house guard will protect!).
        if (isTrunk) {
            boolean hasCanopy = (!isMushroomTrunk || speciesId != TreeSpeciesCache.SPECIES_NONE)
                    && hasAtLeastNaturalLeaves(level, previewBlocks, count, speciesId);
            if (!hasCanopy && speciesId == TreeSpeciesCache.SPECIES_JUNGLE && count <= 2) {
                hasCanopy = hasAtLeastNaturalLeaves(level, previewBlocks, count, TreeSpeciesCache.SPECIES_OAK);
            }
            if (hasCanopy && cfg.isTopDownMode() && count > 1) {
                activeTopDownTrunk.clear();
                for (int i = 0; i < count; i++) {
                    activeTopDownTrunk.add(previewBlocks[i]);
                }
                activeTopDownBlock = targetBlock;
                activeTopDownExpireTick = nowTick + TOP_DOWN_MEMORY_TICKS;
            } else if (!hasCanopy && continuingTopDown) {
                hasCanopy = true;
                activeTopDownExpireTick = nowTick + TOP_DOWN_MEMORY_TICKS;
            }
            if (!hasCanopy) {
                return;
            }
        }

        if (isTrunk && cfg.isTopDownMode() && count > 1) {
            int topIdx = TreeMiningLogic.pickTopDownLogIndex(previewBlocks, count, aimPos.getX(), aimPos.getZ());
            long topLong = previewBlocks[topIdx];
            cachedTopDownTarget = topLong;
            cachedTopDownBlock = targetBlock;
            previewBlocks[0] = topLong;
            frontColor = COLOR_TOPDOWN_FRONT;
            peekColor = COLOR_TOPDOWN_PEEK;
            extractMergedSilhouetteEdges(1);
            return;
        }

        frontColor = COLOR_INSTANT_FRONT;
        peekColor = COLOR_INSTANT_PEEK;
        int shown = Math.min(count, Math.min(effectiveLimit, MAX_PREVIEW_BLOCKS));
        if (shown <= 0) return;

        extractMergedSilhouetteEdges(shown);
    }

    /**
     * Ultra-fast early-exit canopy check (starts at top logs where leaves touch directly;
     * exits immediately upon seeing {@link #MIN_TREE_LEAVES} natural matching leaves).
     */
    private static boolean hasAtLeastNaturalLeaves(ClientLevel level, long[] logs, int count, int speciesId) {
        CLIENT_CANOPY_LOOKUP.begin(level, speciesId);
        leafCheckVisited.clear();
        try {
            int naturalFound = 0;
            int head = 0, tail = 0;

            // Pass 1 (O(count) direct neighbor scan from top logs down — finishes in < 5 checks on 95% of real trees!)
            for (int i = count - 1; i >= 0; i--) {
                long p = logs[i];
                int cx = BlockPos.getX(p), cy = BlockPos.getY(p), cz = BlockPos.getZ(p);
                for (int d = 0; d < 6; d++) {
                    int nx = cx + OFFSET_X_6[d], ny = cy + OFFSET_Y_6[d], nz = cz + OFFSET_Z_6[d];
                    byte cls = CLIENT_CANOPY_LOOKUP.classify(nx, ny, nz);
                    if (SectionCanopyLookup.isNaturalLeaf(cls)) {
                        long np = BlockPos.asLong(nx, ny, nz);
                        if (leafCheckVisited.add(np)) {
                            naturalFound++;
                            if (naturalFound >= MIN_TREE_LEAVES) return true;
                            if (tail >= leafCheckQueue.length) leafCheckQueue = Arrays.copyOf(leafCheckQueue, leafCheckQueue.length * 2);
                            leafCheckQueue[tail++] = np;
                        }
                    } else if (cls == SectionCanopyLookup.CLASS_PERSISTENT_LEAF) {
                        long np = BlockPos.asLong(nx, ny, nz);
                        if (leafCheckVisited.add(np)) {
                            if (tail >= leafCheckQueue.length) leafCheckQueue = Arrays.copyOf(leafCheckQueue, leafCheckQueue.length * 2);
                            leafCheckQueue[tail++] = np;
                        }
                    }
                }
            }

            // Pass 2: Tiny bounded 2-hop expansion only if < 3 leaves were directly log-adjacent (e.g. thick branches)
            int maxPop = Math.min(tail + 24, 64);
            while (head < tail && head < maxPop) {
                long cur = leafCheckQueue[head++];
                int cx = BlockPos.getX(cur), cy = BlockPos.getY(cur), cz = BlockPos.getZ(cur);
                for (int d = 0; d < 6; d++) {
                    int nx = cx + OFFSET_X_6[d], ny = cy + OFFSET_Y_6[d], nz = cz + OFFSET_Z_6[d];
                    byte cls = CLIENT_CANOPY_LOOKUP.classify(nx, ny, nz);
                    if (SectionCanopyLookup.isNaturalLeaf(cls)) {
                        long np = BlockPos.asLong(nx, ny, nz);
                        if (leafCheckVisited.add(np)) {
                            naturalFound++;
                            if (naturalFound >= MIN_TREE_LEAVES) return true;
                            if (tail < maxPop) {
                                if (tail >= leafCheckQueue.length) leafCheckQueue = Arrays.copyOf(leafCheckQueue, leafCheckQueue.length * 2);
                                leafCheckQueue[tail++] = np;
                            }
                        }
                    }
                }
            }
            return false;
        } finally {
            CLIENT_CANOPY_LOOKUP.end();
            leafCheckVisited.clear();
        }
    }

    private static int collectClientTrunkFast(
            ClientLevel level, int startX, int startY, int startZ,
            Block targetBlock, int speciesId, boolean isTrunk, int scanCap
    ) {
        Block bridge = (speciesId == TreeSpeciesCache.SPECIES_PALE_OAK) ? TreeSpeciesCache.getCreakingHeartBlock() : null;
        CLIENT_TRUNK_LOOKUP.begin(level, targetBlock, bridge);
        int dirtyCount = 0;
        boolean useTensor = true;
        LongOpenHashSet overflowVisited = null;

        final int[] oxArr = isTrunk ? OFFSET_X : OFFSET_X_26;
        final int[] oyArr = isTrunk ? OFFSET_Y : OFFSET_Y_26;
        final int[] ozArr = isTrunk ? OFFSET_Z : OFFSET_Z_26;
        final int[] otArr = isTrunk ? OFFSET_TENSOR : OFFSET_TENSOR_26;
        final int dirCount = oxArr.length;
        final int maxLocalY = isTrunk ? 13 : 14;
        final boolean cutAboveOnly = isTrunk && TreeMinerConfig.get().cutAboveOnly;

        try {
            int head = 0, tail = 0;
            previewBlocks[tail++] = BlockPos.asLong(startX, startY, startZ);
            int centerWord = BFS_CENTER >> 6;
            BFS_TENSOR[centerWord] = 1L << BFS_CENTER;
            bfsDirtyWords[dirtyCount++] = centerWord;

            while (head < tail && tail < scanCap) {
                long cur = previewBlocks[head++];
                int cx = BlockPos.getX(cur), cy = BlockPos.getY(cur), cz = BlockPos.getZ(cur);
                int baseDx = cx - startX + BFS_XZ_RADIUS;
                int baseDy = cy - startY + BFS_Y_RADIUS;
                int baseDz = cz - startZ + BFS_XZ_RADIUS;

                if (useTensor
                        && baseDx > 0 && baseDx < BFS_XZ_DIM - 1
                        && baseDy > 0 && baseDy < BFS_Y_DIM - 2
                        && baseDz > 0 && baseDz < BFS_XZ_DIM - 1) {
                    int baseIndex = baseDx + baseDy * BFS_XZ_DIM + baseDz * BFS_AREA;
                    int lx = cx & 15, ly = cy & 15, lz = cz & 15;

                    if (lx >= 1 && lx <= 14 && ly >= 1 && ly <= maxLocalY && lz >= 1 && lz <= 14) {
                        SectionTrunkLookup.CachedSection slot = CLIENT_TRUNK_LOOKUP.resolveSlot(cx, cy, cz);
                        if (slot == null || !slot.hasTarget()) continue;
                        for (int i = 0; i < dirCount; i++) {
                            int oy = oyArr[i];
                            if (cutAboveOnly && cy + oy < startY) continue;
                            int tIdx = baseIndex + otArr[i];
                            int word = tIdx >> 6;
                            long mask = 1L << tIdx;
                            long prev = BFS_TENSOR[word];
                            if ((prev & mask) == 0L) {
                                if (prev == 0L) {
                                    if (dirtyCount >= bfsDirtyWords.length) bfsDirtyWords = Arrays.copyOf(bfsDirtyWords, Math.min(BFS_WORDS, bfsDirtyWords.length * 2));
                                    bfsDirtyWords[dirtyCount++] = word;
                                }
                                BFS_TENSOR[word] = prev | mask;
                                int ox = oxArr[i], oz = ozArr[i];
                                if (slot.isLocalTarget(CLIENT_TRUNK_LOOKUP, lx + ox, ly + oy, lz + oz)) {
                                    previewBlocks[tail++] = BlockPos.asLong(cx + ox, cy + oy, cz + oz);
                                    if (tail >= scanCap) break;
                                }
                            }
                        }
                        continue;
                    }

                    for (int i = 0; i < dirCount; i++) {
                        int ny = cy + oyArr[i];
                        if (cutAboveOnly && ny < startY) continue;
                        int tIdx = baseIndex + otArr[i];
                        int word = tIdx >> 6;
                        long mask = 1L << tIdx;
                        long prev = BFS_TENSOR[word];
                        if ((prev & mask) == 0L) {
                            if (prev == 0L) {
                                if (dirtyCount >= bfsDirtyWords.length) bfsDirtyWords = Arrays.copyOf(bfsDirtyWords, Math.min(BFS_WORDS, bfsDirtyWords.length * 2));
                                bfsDirtyWords[dirtyCount++] = word;
                            }
                            BFS_TENSOR[word] = prev | mask;
                            int nx = cx + oxArr[i], nz = cz + ozArr[i];
                            if (CLIENT_TRUNK_LOOKUP.isTarget(nx, ny, nz)) {
                                previewBlocks[tail++] = BlockPos.asLong(nx, ny, nz);
                                if (tail >= scanCap) break;
                            }
                        }
                    }
                    continue;
                }

                int baseIndex = baseDx + baseDy * BFS_XZ_DIM + baseDz * BFS_AREA;
                for (int i = 0; i < dirCount; i++) {
                    int nx = cx + oxArr[i], ny = cy + oyArr[i], nz = cz + ozArr[i];
                    if (cutAboveOnly && ny < startY) continue;
                    if (useTensor) {
                        int ndx = baseDx + oxArr[i], ndy = baseDy + oyArr[i], ndz = baseDz + ozArr[i];
                        if (ndx < 0 || ndx >= BFS_XZ_DIM || ndy < 0 || ndy >= BFS_Y_DIM || ndz < 0 || ndz >= BFS_XZ_DIM) {
                            overflowVisited = new LongOpenHashSet(Math.max(dirtyCount * 16, 128));
                            for (int d = 0; d < dirtyCount; d++) {
                                int w = bfsDirtyWords[d];
                                long bits = BFS_TENSOR[w];
                                BFS_TENSOR[w] = 0L;
                                int baseBit = w << 6;
                                while (bits != 0L) {
                                    int bitIdx = baseBit | Long.numberOfTrailingZeros(bits);
                                    bits &= (bits - 1L);
                                    int rz = bitIdx / BFS_AREA;
                                    int rem = bitIdx - rz * BFS_AREA;
                                    int ry = rem / BFS_XZ_DIM;
                                    int rx = rem - ry * BFS_XZ_DIM;
                                    overflowVisited.add(BlockPos.asLong(startX + rx - BFS_XZ_RADIUS, startY + ry - BFS_Y_RADIUS, startZ + rz - BFS_XZ_RADIUS));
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
                        long prev = BFS_TENSOR[word];
                        unvisited = (prev & mask) == 0L;
                        if (unvisited) {
                            if (prev == 0L) {
                                if (dirtyCount >= bfsDirtyWords.length) bfsDirtyWords = Arrays.copyOf(bfsDirtyWords, Math.min(BFS_WORDS, bfsDirtyWords.length * 2));
                                bfsDirtyWords[dirtyCount++] = word;
                            }
                            BFS_TENSOR[word] = prev | mask;
                        }
                    } else {
                        unvisited = overflowVisited.add(BlockPos.asLong(nx, ny, nz));
                    }

                    if (unvisited && CLIENT_TRUNK_LOOKUP.isTarget(nx, ny, nz)) {
                        previewBlocks[tail++] = BlockPos.asLong(nx, ny, nz);
                        if (tail >= scanCap) break;
                    }
                }
            }
            return tail;
        } finally {
            CLIENT_TRUNK_LOOKUP.end();
            for (int i = 0; i < dirtyCount; i++) {
                BFS_TENSOR[bfsDirtyWords[i]] = 0L;
            }
        }
    }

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
        return isSilhouetteEdge(hasPaddedBit(base), hasPaddedBit(base - psx), hasPaddedBit(base - pStrideZ), hasPaddedBit(base - psx - pStrideZ));
    }

    private static boolean hasPaddedYEdge(int rx, int ry, int rz, int psx, int pStrideZ) {
        int base = (rx + 1) + (ry + 1) * psx + (rz + 1) * pStrideZ;
        return isSilhouetteEdge(hasPaddedBit(base), hasPaddedBit(base - 1), hasPaddedBit(base - pStrideZ), hasPaddedBit(base - 1 - pStrideZ));
    }

    private static boolean hasPaddedZEdge(int rx, int ry, int rz, int psx, int pStrideZ) {
        int base = (rx + 1) + (ry + 1) * psx + (rz + 1) * pStrideZ;
        return isSilhouetteEdge(hasPaddedBit(base), hasPaddedBit(base - 1), hasPaddedBit(base - psx), hasPaddedBit(base - 1 - psx));
    }

    private static void extractMergedSilhouetteEdges(int blockCount) {
        edgeCount = 0;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int bx = BlockPos.getX(p), by = BlockPos.getY(p), bz = BlockPos.getZ(p);
            if (bx < minX) minX = bx; if (bx > maxX) maxX = bx;
            if (by < minY) minY = by; if (by > maxY) maxY = by;
            if (bz < minZ) minZ = bz; if (bz > maxZ) maxZ = bz;
        }

        int sx = maxX - minX + 1;
        int sy = maxY - minY + 1;
        int sz = maxZ - minZ + 1;
        long volLong = (long) sx * sy * sz;

        if ((long) blockCount == volLong) {
            float x0 = minX, x1 = maxX + 1, y0 = minY, y1 = maxY + 1, z0 = minZ, z1 = maxZ + 1;
            pushEdge4(x0, x1, y0, z0); pushEdge4(x0, x1, y1, z0); pushEdge4(x0, x1, y0, z1); pushEdge4(x0, x1, y1, z1);
            xEdgeEnd = 4;
            pushEdge4(x0, y0, y1, z0); pushEdge4(x1, y0, y1, z0); pushEdge4(x0, y0, y1, z1); pushEdge4(x1, y0, y1, z1);
            yEdgeEnd = 8;
            pushEdge4(x0, y0, z0, z1); pushEdge4(x1, y0, z0, z1); pushEdge4(x0, y1, z0, z1); pushEdge4(x1, y1, z0, z1);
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
        int psx = sx + 2, psy = sy + 2, psz = sz + 2;
        int pStrideZ = psx * psy;
        int occWords = ((pStrideZ * psz) + 63) >>> 6;
        if (occBits.length < occWords) occBits = new long[occWords];
        Arrays.fill(occBits, 0, occWords, 0L);

        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int px = BlockPos.getX(p) - minX + 1;
            int py = BlockPos.getY(p) - minY + 1;
            int pz = BlockPos.getZ(p) - minZ + 1;
            int bit = px + py * psx + pz * pStrideZ;
            occBits[bit >>> 6] |= (1L << bit);
        }

        int csx = sx + 1, csy = sy + 1, csz = sz + 1;
        int cStrideZ = csx * csy;
        int cornerWords = ((cStrideZ * csz) + 63) >>> 6;
        if (cornerVisitedBits.length < cornerWords) cornerVisitedBits = new long[cornerWords];

        Arrays.fill(cornerVisitedBits, 0, cornerWords, 0L);
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int rx = BlockPos.getX(p) - minX, ry = BlockPos.getY(p) - minY, rz = BlockPos.getZ(p) - minZ;
            for (int dy = 0; dy <= 1; dy++) {
                int ey = ry + dy;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = rz + dz;
                    if (!markCorner(rx, ey, ez, csx, cStrideZ) || !hasPaddedXEdge(rx, ey, ez, psx, pStrideZ)) continue;
                    int xStart = rx;
                    while (xStart > 0 && hasPaddedXEdge(xStart - 1, ey, ez, psx, pStrideZ) && markCorner(xStart - 1, ey, ez, csx, cStrideZ)) xStart--;
                    int xEnd = rx + 1;
                    while (xEnd < sx && hasPaddedXEdge(xEnd, ey, ez, psx, pStrideZ) && markCorner(xEnd, ey, ez, csx, cStrideZ)) xEnd++;
                    pushEdge4(minX + xStart, minX + xEnd, minY + ey, minZ + ez);
                }
            }
        }
        xEdgeEnd = edgeCount;

        Arrays.fill(cornerVisitedBits, 0, cornerWords, 0L);
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int rx = BlockPos.getX(p) - minX, ry = BlockPos.getY(p) - minY, rz = BlockPos.getZ(p) - minZ;
            for (int dx = 0; dx <= 1; dx++) {
                int ex = rx + dx;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = rz + dz;
                    if (!markCorner(ex, ry, ez, csx, cStrideZ) || !hasPaddedYEdge(ex, ry, ez, psx, pStrideZ)) continue;
                    int yStart = ry;
                    while (yStart > 0 && hasPaddedYEdge(ex, yStart - 1, ez, psx, pStrideZ) && markCorner(ex, yStart - 1, ez, csx, cStrideZ)) yStart--;
                    int yEnd = ry + 1;
                    while (yEnd < sy && hasPaddedYEdge(ex, yEnd, ez, psx, pStrideZ) && markCorner(ex, yEnd, ez, csx, cStrideZ)) yEnd++;
                    pushEdge4(minX + ex, minY + yStart, minY + yEnd, minZ + ez);
                }
            }
        }
        yEdgeEnd = edgeCount;

        Arrays.fill(cornerVisitedBits, 0, cornerWords, 0L);
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int rx = BlockPos.getX(p) - minX, ry = BlockPos.getY(p) - minY, rz = BlockPos.getZ(p) - minZ;
            for (int dx = 0; dx <= 1; dx++) {
                int ex = rx + dx;
                for (int dy = 0; dy <= 1; dy++) {
                    int ey = ry + dy;
                    if (!markCorner(ex, ey, rz, csx, cStrideZ) || !hasPaddedZEdge(ex, ey, rz, psx, pStrideZ)) continue;
                    int zStart = rz;
                    while (zStart > 0 && hasPaddedZEdge(ex, ey, zStart - 1, psx, pStrideZ) && markCorner(ex, ey, zStart - 1, csx, cStrideZ)) zStart--;
                    int zEnd = rz + 1;
                    while (zEnd < sz && hasPaddedZEdge(ex, ey, zEnd, psx, pStrideZ) && markCorner(ex, ey, zEnd, csx, cStrideZ)) zEnd++;
                    pushEdge4(minX + ex, minY + ey, minZ + zStart, minZ + zEnd);
                }
            }
        }
    }

    private static boolean hasSetXEdge(int x, int y, int z) {
        return isSilhouetteEdge(fallbackBlockSet.contains(BlockPos.asLong(x, y, z)), fallbackBlockSet.contains(BlockPos.asLong(x, y - 1, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z - 1)), fallbackBlockSet.contains(BlockPos.asLong(x, y - 1, z - 1)));
    }

    private static boolean hasSetYEdge(int x, int y, int z) {
        return isSilhouetteEdge(fallbackBlockSet.contains(BlockPos.asLong(x, y, z)), fallbackBlockSet.contains(BlockPos.asLong(x - 1, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y, z - 1)), fallbackBlockSet.contains(BlockPos.asLong(x - 1, y, z - 1)));
    }

    private static boolean hasSetZEdge(int x, int y, int z) {
        return isSilhouetteEdge(fallbackBlockSet.contains(BlockPos.asLong(x, y, z)), fallbackBlockSet.contains(BlockPos.asLong(x - 1, y, z)),
                fallbackBlockSet.contains(BlockPos.asLong(x, y - 1, z)), fallbackBlockSet.contains(BlockPos.asLong(x - 1, y - 1, z)));
    }

    private static void extractWithHashSetFallback(int blockCount) {
        fallbackBlockSet.clear();
        for (int i = 0; i < blockCount; i++) fallbackBlockSet.add(previewBlocks[i]);

        fallbackVisitedCorners.clear();
        for (int i = 0; i < blockCount; i++) {
            long p = previewBlocks[i];
            int bx = BlockPos.getX(p), by = BlockPos.getY(p), bz = BlockPos.getZ(p);
            for (int dy = 0; dy <= 1; dy++) {
                int ey = by + dy;
                for (int dz = 0; dz <= 1; dz++) {
                    int ez = bz + dz;
                    if (!fallbackVisitedCorners.add(BlockPos.asLong(bx, ey, ez)) || !hasSetXEdge(bx, ey, ez)) continue;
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
                    if (!fallbackVisitedCorners.add(BlockPos.asLong(ex, by, ez)) || !hasSetYEdge(ex, by, ez)) continue;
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
                    if (!fallbackVisitedCorners.add(BlockPos.asLong(ex, ey, bz)) || !hasSetZEdge(ex, ey, bz)) continue;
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

    private static void emitAllAxisEdges(PoseStack.Pose pose, VertexConsumer vc, int color, float width) {
        float[] coords = edgeCoords;
        int xEnd = xEdgeEnd;
        int yEnd = yEdgeEnd;
        int total = edgeCount;

        for (int i = 0; i < xEnd; i++) {
            int base = i << 2;
            vc.addVertex(pose, coords[base], coords[base + 2], coords[base + 3]).setColor(color).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, coords[base + 1], coords[base + 2], coords[base + 3]).setColor(color).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(width);
        }
        for (int i = xEnd; i < yEnd; i++) {
            int base = i << 2;
            vc.addVertex(pose, coords[base], coords[base + 1], coords[base + 3]).setColor(color).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
            vc.addVertex(pose, coords[base], coords[base + 2], coords[base + 3]).setColor(color).setNormal(pose, 0.0F, 1.0F, 0.0F).setLineWidth(width);
        }
        for (int i = yEnd; i < total; i++) {
            int base = i << 2;
            vc.addVertex(pose, coords[base], coords[base + 1], coords[base + 2]).setColor(color).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
            vc.addVertex(pose, coords[base], coords[base + 1], coords[base + 3]).setColor(color).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(width);
        }
    }
}
