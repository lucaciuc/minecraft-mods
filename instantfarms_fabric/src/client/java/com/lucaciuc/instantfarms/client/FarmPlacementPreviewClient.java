package com.lucaciuc.instantfarms.client;

import com.lucaciuc.instantfarms.FarmBlueprint;
import com.lucaciuc.instantfarms.FarmKitItem;
import com.lucaciuc.instantfarms.FarmPlacementRules;
import com.lucaciuc.instantfarms.FarmRegistry;
import com.lucaciuc.instantfarms.network.PlaceFarmPayload;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;

/**
 * Zero-mixin, zero-allocation two-pass Reversed-Z + Iris-compatible 3D wireframe placement preview
 * for Instant Farms 1.0.0 by lucaciuc.
 */
public final class FarmPlacementPreviewClient {
    private static final int MAX_BLOCKERS = 256;
    private static final int MAX_FOLIAGE = 128;

    private static final LineRenderPipelineVariant DEPTH_PEEK_VARIANT = new LineRenderPipelineVariant(
            "instantfarms_depth_peek",
            new ColorTargetState(BlendFunction.TRANSLUCENT),
            new DepthStencilState(CompareOp.LESS_THAN, false),
            false
    );
    private static RenderType depthPeekRenderType;

    private static String activeFarmId = null;
    private static BlockPos anchorOrigin = null;
    private static BlockPos pivotPos = null;
    private static Direction frontFacing = Direction.SOUTH;
    private static int blockerCount = 0;
    private static int foliageCount = 0;
    private static int scanTicker = 0;
    private static long lastConfirmMs = 0L;

    // Flat primitive world-coordinate buffers (zero alloc per render frame)
    private static final int[] blkX = new int[MAX_BLOCKERS];
    private static final int[] blkY = new int[MAX_BLOCKERS];
    private static final int[] blkZ = new int[MAX_BLOCKERS];
    private static int blkRenderCount = 0;

    private static final int[] folX = new int[MAX_FOLIAGE];
    private static final int[] folY = new int[MAX_FOLIAGE];
    private static final int[] folZ = new int[MAX_FOLIAGE];
    private static int folRenderCount = 0;

    private static double camX, camY, camZ;
    private static float pulse = 0.0F;

    private static final SubmitNodeCollector.CustomGeometryRenderer FRONT_RENDERER =
            (pose, vc) -> emitAll(pose, vc, false);
    private static final SubmitNodeCollector.CustomGeometryRenderer PEEK_RENDERER =
            (pose, vc) -> emitAll(pose, vc, true);

    private FarmPlacementPreviewClient() {
    }

    public static void initialize() {
        LevelRenderEvents.COLLECT_SUBMITS.register(FarmPlacementPreviewClient::onCollectSubmits);
        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("instantfarms", "preview_hud"),
                FarmPlacementPreviewClient::renderHud
        );

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            FarmBlueprint bp = heldFarmBlueprint(player.getItemInHand(hand));
            if (bp == null) return InteractionResult.PASS;

            if (activeFarmId == null || !activeFarmId.equals(bp.id) || anchorOrigin == null) {
                anchorAt(bp, hit.getBlockPos().relative(hit.getDirection()), player.getDirection().getOpposite());
                player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5F, 1.2F);
                return InteractionResult.SUCCESS;
            }
            confirmBuild(player);
            return InteractionResult.SUCCESS;
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            if (activeFarmId == null || anchorOrigin == null) return InteractionResult.PASS;
            FarmBlueprint bp = heldFarmBlueprint(player.getItemInHand(hand));
            if (bp == null || !activeFarmId.equals(bp.id)) return InteractionResult.PASS;
            confirmBuild(player);
            return InteractionResult.SUCCESS;
        });

        AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) -> {
            if (level.isClientSide() && activeFarmId != null) {
                clear();
                player.sendOverlayMessage(Component.literal("Farm placement cancelled.").withStyle(ChatFormatting.YELLOW));
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }

    public static void clear() {
        activeFarmId = null;
        anchorOrigin = null;
        pivotPos = null;
        blockerCount = 0;
        foliageCount = 0;
        blkRenderCount = 0;
        folRenderCount = 0;
    }

    public static void rotate() {
        if (activeFarmId == null || pivotPos == null) return;
        FarmBlueprint bp = FarmRegistry.get(activeFarmId);
        if (bp == null) return;
        frontFacing = frontFacing.getClockWise();
        anchorOrigin = computeOriginFromFrontCenter(bp, pivotPos, frontFacing);
        scanFootprint(Minecraft.getInstance().level, bp);
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.25F, 0.25F));
    }

    public static boolean hasActivePreview() {
        return activeFarmId != null && anchorOrigin != null;
    }

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            clear();
            return;
        }
        if (activeFarmId == null) return;
        FarmBlueprint held = heldFarmBlueprint(mc.player.getMainHandItem());
        if (held == null || !held.id.equals(activeFarmId)) {
            clear();
            return;
        }
        if (++scanTicker >= 2) {
            scanTicker = 0;
            scanFootprint(mc.level, held);
        }
    }

    private static void anchorAt(FarmBlueprint bp, BlockPos targetPos, Direction facing) {
        activeFarmId = bp.id;
        pivotPos = targetPos;
        frontFacing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        anchorOrigin = computeOriginFromFrontCenter(bp, targetPos, frontFacing);
        scanFootprint(Minecraft.getInstance().level, bp);
    }

    /** Aligns the farm's front chest center at {@code pivot} so the structure extends away from the player. */
    private static BlockPos computeOriginFromFrontCenter(FarmBlueprint bp, BlockPos pivot, Direction facing) {
        int rW = bp.rotatedSizeX(facing);
        int rD = bp.rotatedSizeZ(facing);
        return switch (facing) {
            case SOUTH -> pivot.offset(-rW / 2, 0, -(rD - 1));
            case NORTH -> pivot.offset(-rW / 2, 0, 0);
            case EAST -> pivot.offset(-(rW - 1), 0, -rD / 2);
            case WEST -> pivot.offset(0, 0, -rD / 2);
            default -> pivot;
        };
    }

    private static void confirmBuild(net.minecraft.world.entity.player.Player player) {
        long now = System.currentTimeMillis();
        if (now - lastConfirmMs < 200L) return;
        lastConfirmMs = now;
        ClientLevel level = Minecraft.getInstance().level;
        FarmBlueprint bp = FarmRegistry.get(activeFarmId);
        if (level == null || bp == null || anchorOrigin == null) return;
        scanFootprint(level, bp);
        if (blockerCount > 0) {
            player.sendOverlayMessage(Component.literal(blockerCount + " solid block"
                    + (blockerCount == 1 ? " is" : "s are") + " blocking this farm!").withStyle(ChatFormatting.RED));
            player.playSound(SoundEvents.VILLAGER_NO, 0.7F, 1.0F);
            return;
        }
        ClientPlayNetworking.send(new PlaceFarmPayload(activeFarmId, anchorOrigin, frontFacing));
        clear();
    }

    private static void scanFootprint(ClientLevel level, FarmBlueprint bp) {
        if (level == null || bp == null || anchorOrigin == null) return;
        blockerCount = 0;
        foliageCount = 0;
        blkRenderCount = 0;
        folRenderCount = 0;
        int minY = level.getMinY();
        int maxY = level.getMaxY();

        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            scanSpot(level, bp.transformPos(anchorOrigin, e.x(), e.y(), e.z(), frontFacing), minY, maxY);
        }
        for (BlockPos a : bp.air) {
            scanSpot(level, bp.transformPos(anchorOrigin, a.getX(), a.getY(), a.getZ(), frontFacing), minY, maxY);
        }
    }

    private static void scanSpot(ClientLevel level, BlockPos pos, int minY, int maxY) {
        if (pos.getY() < minY || pos.getY() > maxY) {
            blockerCount++;
            return;
        }
        BlockState cur = level.getBlockState(pos);
        if (!FarmPlacementRules.isReplaceable(cur)) {
            blockerCount++;
            if (blkRenderCount < MAX_BLOCKERS) {
                blkX[blkRenderCount] = pos.getX();
                blkY[blkRenderCount] = pos.getY();
                blkZ[blkRenderCount] = pos.getZ();
                blkRenderCount++;
            }
        } else if (!cur.isAir()) {
            foliageCount++;
            if (folRenderCount < MAX_FOLIAGE) {
                folX[folRenderCount] = pos.getX();
                folY[folRenderCount] = pos.getY();
                folZ[folRenderCount] = pos.getZ();
                folRenderCount++;
            }
        }
    }

    private static FarmBlueprint heldFarmBlueprint(ItemStack stack) {
        if (stack != null && stack.getItem() instanceof FarmKitItem kit) {
            return FarmRegistry.get(kit.getFarmId());
        }
        return null;
    }

    private static RenderType getDepthPeekRenderType() {
        if (depthPeekRenderType == null) {
            RenderPipeline pipeline = RenderPipelines.lines(new RenderPipelines.LinesParameters(DEPTH_PEEK_VARIANT, null));
            registerIrisLinesPipeline(pipeline);
            depthPeekRenderType = RenderType.create(
                    "instantfarms:depth_peek_lines",
                    RenderSetup.nonOitBuilder(pipeline)
                            .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                            .createRenderSetup()
            );
        }
        return depthPeekRenderType;
    }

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
        if (activeFarmId == null || anchorOrigin == null) return;
        FarmBlueprint bp = FarmRegistry.get(activeFarmId);
        if (bp == null) return;

        Vec3 cam = context.levelState().cameraRenderState.pos;
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;
        Minecraft mc = Minecraft.getInstance();
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        long t = mc.level != null ? mc.level.getGameTime() : 0L;
        pulse = (float) (0.5 + 0.5 * Math.sin((t + pt) * 0.25));

        PoseStack poseStack = context.poseStack();
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.linesDepthBias(), FRONT_RENDERER);
        context.submitNodeCollector().submitCustomGeometry(poseStack, getDepthPeekRenderType(), PEEK_RENDERER);
    }

    private static void emitAll(PoseStack.Pose pose, VertexConsumer vc, boolean peek) {
        FarmBlueprint bp = FarmRegistry.get(activeFarmId);
        if (bp == null || anchorOrigin == null) return;

        int rW = bp.rotatedSizeX(frontFacing);
        int rD = bp.rotatedSizeZ(frontFacing);
        float x0 = (float) (anchorOrigin.getX() - camX);
        float y0 = (float) (anchorOrigin.getY() - camY);
        float z0 = (float) (anchorOrigin.getZ() - camZ);
        float x1 = x0 + rW;
        float y1 = y0 + bp.sizeY;
        float z1 = z0 + rD;

        boolean clear = (blockerCount == 0);
        int outerCol = clear
                ? (peek ? 0x5544FF99 : 0xFF44FF99)
                : (peek ? 0x66FF4455 : 0xFFFF4455);
        int gridCol = clear
                ? (peek ? 0x2638E4FF : 0x6638E4FF)
                : (peek ? 0x26FF6677 : 0x66FF6677);
        float lw = peek ? 1.4F : 2.6F;

        // 1. Outer farm bounding wireframe
        emitBox(pose, vc, x0, y0, z0, x1, y1, z1, outerCol, lw);

        // 2. Floor footprint grid so exact footprint is readable even on uneven grass
        float gy = y0 + 0.03F;
        for (int ix = 1; ix < rW; ix++) {
            float gx = x0 + ix;
            vc.addVertex(pose, gx, gy, z0).setColor(gridCol).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(1.2F);
            vc.addVertex(pose, gx, gy, z1).setColor(gridCol).setNormal(pose, 0.0F, 0.0F, 1.0F).setLineWidth(1.2F);
        }
        for (int iz = 1; iz < rD; iz++) {
            float gz = z0 + iz;
            vc.addVertex(pose, x0, gy, gz).setColor(gridCol).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(1.2F);
            vc.addVertex(pose, x1, gy, gz).setColor(gridCol).setNormal(pose, 1.0F, 0.0F, 0.0F).setLineWidth(1.2F);
        }

        // 3. Glowing gold arrow marking the exact FRONT (collection chest) side!
        int arrowCol = peek ? 0x66FFD24C : 0xFFFFD24C;
        float fcx = (x0 + x1) * 0.5F;
        float fcz = (z0 + z1) * 0.5F;
        float ay = y0 + 0.14F;
        float dx = frontFacing.getStepX();
        float dz = frontFacing.getStepZ();
        float startX = fcx + dx * (rW * 0.5F);
        float startZ = fcz + dz * (rD * 0.5F);
        float tipX = startX + dx * 1.15F;
        float tipZ = startZ + dz * 1.15F;
        vc.addVertex(pose, startX, ay, startZ).setColor(arrowCol).setNormal(pose, 1, 0, 0).setLineWidth(3.0F);
        vc.addVertex(pose, tipX, ay, tipZ).setColor(arrowCol).setNormal(pose, 1, 0, 0).setLineWidth(3.0F);
        vc.addVertex(pose, tipX, ay, tipZ).setColor(arrowCol).setNormal(pose, 0, 0, 1).setLineWidth(2.6F);
        vc.addVertex(pose, tipX - dx * 0.38F - dz * 0.32F, ay, tipZ - dz * 0.38F + dx * 0.32F)
                .setColor(arrowCol).setNormal(pose, 0, 0, 1).setLineWidth(2.6F);
        vc.addVertex(pose, tipX, ay, tipZ).setColor(arrowCol).setNormal(pose, 0, 0, 1).setLineWidth(2.6F);
        vc.addVertex(pose, tipX - dx * 0.38F + dz * 0.32F, ay, tipZ - dz * 0.38F - dx * 0.32F)
                .setColor(arrowCol).setNormal(pose, 0, 0, 1).setLineWidth(2.6F);

        // 4. Replaceable foliage hints (subtle warm amber)
        int folCol = peek ? 0x33FFD040 : 0x88FFD040;
        for (int i = 0; i < folRenderCount; i++) {
            float fx = (float) (folX[i] - camX);
            float fy = (float) (folY[i] - camY);
            float fz = (float) (folZ[i] - camZ);
            emitBox(pose, vc, fx + 0.08F, fy + 0.08F, fz + 0.08F, fx + 0.92F, fy + 0.92F, fz + 0.92F, folCol, 1.0F);
        }

        // 5. Blocking solid blocks (pulsing bright crimson!)
        int alpha = peek ? 0x88 : (0xCC + (int) (pulse * 0x33));
        int blkCol = (alpha << 24) | 0xFF2E44;
        for (int i = 0; i < blkRenderCount; i++) {
            float bx = (float) (blkX[i] - camX);
            float by = (float) (blkY[i] - camY);
            float bz = (float) (blkZ[i] - camZ);
            emitBox(pose, vc, bx + 0.01F, by + 0.01F, bz + 0.01F, bx + 0.99F, by + 0.99F, bz + 0.99F, blkCol, peek ? 1.8F : 3.0F);
        }
    }

    private static void emitBox(PoseStack.Pose pose, VertexConsumer vc,
                                float x0, float y0, float z0, float x1, float y1, float z1,
                                int c, float w) {
        // X-aligned
        vc.addVertex(pose, x0, y0, z0).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y0, z0).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x0, y1, z0).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y1, z0).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x0, y0, z1).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y0, z1).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x0, y1, z1).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y1, z1).setColor(c).setNormal(pose, 1, 0, 0).setLineWidth(w);
        // Y-aligned
        vc.addVertex(pose, x0, y0, z0).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x0, y1, z0).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y0, z0).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y1, z0).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x0, y0, z1).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x0, y1, z1).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y0, z1).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        vc.addVertex(pose, x1, y1, z1).setColor(c).setNormal(pose, 0, 1, 0).setLineWidth(w);
        // Z-aligned
        vc.addVertex(pose, x0, y0, z0).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x0, y0, z1).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x1, y0, z0).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x1, y0, z1).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x0, y1, z0).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x0, y1, z1).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x1, y1, z0).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
        vc.addVertex(pose, x1, y1, z1).setColor(c).setNormal(pose, 0, 0, 1).setLineWidth(w);
    }

    private static void renderHud(GuiGraphicsExtractor g) {
        if (activeFarmId == null || anchorOrigin == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gui.screen() != null) return;
        FarmBlueprint bp = FarmRegistry.get(activeFarmId);
        if (bp == null) return;

        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        String status = blockerCount == 0
                ? "§aREADY" + (foliageCount > 0 ? " §7(clears " + foliageCount + " foliage)" : "")
                : "§c" + blockerCount + " BLOCKED";
        String line1 = "§b" + bp.displayName + " §7(" + bp.sizeX + "×" + bp.sizeY + "×" + bp.sizeZ
                + " · Front: §e" + frontFacing.getName().toUpperCase() + "§7) · " + status;
        String line2 = "§7[R] Rotate  ·  [R-Click] Build  ·  [L-Click] Cancel";

        int w = Math.max(mc.font.width(line1), mc.font.width(line2)) + 16;
        int x = (sw - w) / 2;
        int y = sh - 86;
        g.fill(x, y, x + w, y + 26, 0xCC0A121C);
        int border = blockerCount == 0 ? 0xCC44FF99 : 0xCCFF4455;
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + 25, x + w, y + 26, border);
        g.centeredText(mc.font, line1, sw / 2, y + 4, 0xFFFFFFFF);
        g.centeredText(mc.font, line2, sw / 2, y + 14, 0xFFCBD5E1);
    }
}
