package com.lucaciuc.bulkoresmelter.client;

import com.lucaciuc.bulkoresmelter.BulkOreSmelterMod;
import com.lucaciuc.bulkoresmelter.network.PlaceFurnaceArrayPayload;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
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
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Interactive 3D Wireframe Furnace Array Auto-Placer by lucaciuc.
 * <p>
 * When the player places a Furnace or Blast Furnace while carrying additional Furnaces/Blast Furnaces,
 * projects a real-time 3D wireframe wall (W×H) or floor grid (W×D) anchored to the placed furnace.
 * Moving/aiming the mouse dynamically sizes the array in any direction; Right-Click places all,
 * Mouse Scroll switches Wall/Floor mode, and Left-Click or Esc cancels cleanly.
 */
public final class FurnaceArrayPlacerClient {
    private static final int MAX_DIM_EXTENT = 15;
    private static final double MAX_SESSION_DIST_SQR = 24.0 * 24.0;
    private static final long CONFIRM_DEBOUNCE_MS = 220L;

    // Crisp wireframe colors (ARGB)
    private static final int COL_ANCHOR = 0xEEFFD24C;        // Gold anchor furnace
    private static final int COL_BLAST = 0xEBFFAA2B;         // Warm amber-orange Blast Furnace preview
    private static final int COL_REGULAR = 0xEB38EEFF;       // Electric cyan Regular Furnace preview
    private static final int COL_BLOCKED = 0xCCFF4455;       // Red obstructed slot
    private static final int COL_PEEK_VALID = 0x4838EEFF;    // Soft behind-wall peek

    private static final LineRenderPipelineVariant PEEK_VARIANT = new LineRenderPipelineVariant(
            "bulkoresmelter_array_peek",
            new ColorTargetState(BlendFunction.TRANSLUCENT),
            new DepthStencilState(CompareOp.LESS_THAN, false),
            false
    );
    private static RenderType peekRenderType;

    private static boolean active = false;
    private static BlockPos anchorPos = null;
    private static Direction facing = Direction.NORTH;
    private static boolean anchorIsBlast = false;
    private static boolean floorMode = false;
    private static int initialHotbarSlot = -1;
    private static long startedAtMs = 0L;

    // Reusable per-frame preview buffers (0 heap allocations during steady dragging)
    private static final long[] validPositions = new long[PlaceFurnaceArrayPayload.MAX_POSITIONS];
    private static final boolean[] validIsBlast = new boolean[PlaceFurnaceArrayPayload.MAX_POSITIONS];
    private static int validCount = 0;

    private static final long[] blockedPositions = new long[PlaceFurnaceArrayPayload.MAX_POSITIONS];
    private static int blockedCount = 0;

    private static int previewW = 1;
    private static int previewH = 1;
    private static int availPrimary = 0;
    private static int availSecondary = 0;
    private static int plannedBlast = 0;
    private static int plannedRegular = 0;

    private static final SubmitNodeCollector.CustomGeometryRenderer FRONT_RENDERER =
            (pose, vc) -> emitAllBoxes(pose, vc, false);
    private static final SubmitNodeCollector.CustomGeometryRenderer PEEK_RENDERER =
            (pose, vc) -> emitAllBoxes(pose, vc, true);

    private FurnaceArrayPlacerClient() {
    }

    public static void initialize() {
        LevelRenderEvents.COLLECT_SUBMITS.register(FurnaceArrayPlacerClient::onCollectSubmits);
        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("bulkoresmelter", "array_placer_hud"),
                FurnaceArrayPlacerClient::renderHud
        );
        ClientTickEvents.END_CLIENT_TICK.register(FurnaceArrayPlacerClient::onClientTick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> cancel());
    }

    public static boolean isActive() {
        return active;
    }

    public static void startSession(BlockPos anchor, Direction dir, boolean isBlast) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        active = true;
        anchorPos = anchor.immutable();
        facing = (dir != null && dir.getAxis().isHorizontal()) ? dir : mc.player.getDirection().getOpposite();
        anchorIsBlast = isBlast;
        floorMode = false;
        initialHotbarSlot = mc.player.getInventory().getSelectedSlot();
        startedAtMs = System.currentTimeMillis();
        validCount = 0;
        blockedCount = 0;
        previewW = 1;
        previewH = 1;
    }

    public static void cancel() {
        active = false;
        anchorPos = null;
        validCount = 0;
        blockedCount = 0;
    }

    /** Called from {@link com.lucaciuc.bulkoresmelter.mixin.client.MouseScrollArrayMixin}. */
    public static boolean handleScroll(Minecraft mc, double yOffset) {
        if (!active || mc.gui.screen() != null || yOffset == 0.0) {
            return false;
        }
        floorMode = !floorMode;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, floorMode ? 1.25F : 0.95F, 0.28F));
        return true;
    }

    /**
     * Called from {@link com.lucaciuc.bulkoresmelter.mixin.client.MinecraftArrayInputMixin} on Right-Click.
     * Confirms placement of all valid wireframe positions anywhere (even aiming at air above a wall!).
     */
    public static boolean handleConfirmRightClick(Minecraft mc) {
        if (!active || mc.player == null || mc.level == null || mc.gui.screen() != null) {
            return false;
        }
        if (System.currentTimeMillis() - startedAtMs < CONFIRM_DEBOUNCE_MS) {
            // Swallow held-down placement right-click bounce without cancelling
            return true;
        }
        recomputePreview(mc.player, mc.level);
        if (validCount <= 0) {
            // Player right-clicked without dragging any extra blocks -> cancel cleanly so they can interact normally
            cancel();
            return false;
        }
        long[] toSend = Arrays.copyOf(validPositions, validCount);
        if (mc.getConnection() != null) {
            ClientPlayNetworking.send(new PlaceFurnaceArrayPayload(
                    anchorPos, facing, anchorIsBlast, previewW, previewH, floorMode, toSend
            ));
        }
        mc.player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
        cancel();
        return true;
    }

    /** Called from {@link com.lucaciuc.bulkoresmelter.mixin.client.MinecraftArrayInputMixin} on Left-Click. */
    public static boolean handleCancelLeftClick(Minecraft mc) {
        if (!active || mc.gui.screen() != null) {
            return false;
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.75F, 0.25F));
        cancel();
        return true;
    }

    private static void onClientTick(Minecraft mc) {
        if (!active) return;
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || !player.isAlive() || mc.gui.screen() != null) {
            cancel();
            return;
        }
        // Cancel if player switched hotbar slots (unless empty after placing the last furnace in that slot!)
        int curSlot = player.getInventory().getSelectedSlot();
        if (curSlot != initialHotbarSlot) {
            cancel();
            return;
        }
        // Cancel if player walked too far or broke the anchor furnace
        if (player.distanceToSqr(anchorPos.getX() + 0.5, anchorPos.getY() + 0.5, anchorPos.getZ() + 0.5) > MAX_SESSION_DIST_SQR) {
            cancel();
            return;
        }
        BlockState anchorState = level.getBlockState(anchorPos);
        if (!anchorState.is(Blocks.FURNACE) && !anchorState.is(Blocks.BLAST_FURNACE)) {
            cancel();
            return;
        }
        if (!player.isCreative()) {
            Inventory inv = player.getInventory();
            int total = BulkOreSmelterMod.countInventoryItem(inv, Items.FURNACE)
                    + BulkOreSmelterMod.countInventoryItem(inv, Items.BLAST_FURNACE);
            if (total <= 0) {
                cancel();
            }
        }
    }

    private static RenderType getPeekRenderType() {
        if (peekRenderType == null) {
            RenderPipeline pipeline = RenderPipelines.lines(new RenderPipelines.LinesParameters(PEEK_VARIANT, null));
            registerIrisLinesPipeline(pipeline);
            peekRenderType = RenderType.create(
                    "bulkoresmelter:array_peek_lines",
                    RenderSetup.nonOitBuilder(pipeline)
                            .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                            .createRenderSetup()
            );
        }
        return peekRenderType;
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

    private static void recomputePreview(LocalPlayer player, ClientLevel level) {
        validCount = 0;
        blockedCount = 0;
        plannedBlast = 0;
        plannedRegular = 0;

        boolean isCreative = player.isCreative();
        if (isCreative) {
            availPrimary = PlaceFurnaceArrayPayload.MAX_POSITIONS;
            availSecondary = 0;
        } else {
            Inventory inv = player.getInventory();
            availPrimary = BulkOreSmelterMod.countInventoryItem(inv, anchorIsBlast ? Items.BLAST_FURNACE : Items.FURNACE);
            availSecondary = BulkOreSmelterMod.countInventoryItem(inv, anchorIsBlast ? Items.FURNACE : Items.BLAST_FURNACE);
        }
        int totalAvail = Math.min(PlaceFurnaceArrayPayload.MAX_POSITIONS, availPrimary + availSecondary);

        // Anchor center & orthonormal basis for WALL (wallRight, UP) or FLOOR (wallRight, back)
        double ax = anchorPos.getX() + 0.5;
        double ay = anchorPos.getY() + 0.5;
        double az = anchorPos.getZ() + 0.5;

        // Player standing in front of furnace looks toward facing.getOpposite(); wallRight is to the player's right!
        Direction wallRight = facing.getCounterClockWise();
        Direction axisB = floorMode ? facing.getOpposite() : Direction.UP;

        double normX, normY, normZ;
        if (floorMode) {
            normX = 0.0;
            normY = 1.0;
            normZ = 0.0;
        } else {
            normX = facing.getStepX();
            normY = 0.0;
            normZ = facing.getStepZ();
        }

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double denom = look.x * normX + look.y * normY + look.z * normZ;

        double hitX, hitY, hitZ;
        if (Math.abs(denom) > 0.06) {
            double t = ((ax - eye.x) * normX + (ay - eye.y) * normY + (az - eye.z) * normZ) / denom;
            if (t < 0.5 || t > 22.0) {
                t = Math.max(2.0, Math.min(12.0, eye.distanceTo(new Vec3(ax, ay, az))));
            }
            hitX = eye.x + look.x * t;
            hitY = eye.y + look.y * t;
            hitZ = eye.z + look.z * t;
        } else {
            double fallbackT = Math.max(2.0, Math.min(12.0, eye.distanceTo(new Vec3(ax, ay, az))));
            hitX = eye.x + look.x * fallbackT;
            hitY = eye.y + look.y * fallbackT;
            hitZ = eye.z + look.z * fallbackT;
        }

        double relX = hitX - ax;
        double relY = hitY - ay;
        double relZ = hitZ - az;

        int rawDu = (int) Math.round(relX * wallRight.getStepX() + relY * wallRight.getStepY() + relZ * wallRight.getStepZ());
        int rawDv = (int) Math.round(relX * axisB.getStepX() + relY * axisB.getStepY() + relZ * axisB.getStepZ());

        int du = Math.max(-MAX_DIM_EXTENT, Math.min(MAX_DIM_EXTENT, rawDu));
        int dv = Math.max(-MAX_DIM_EXTENT, Math.min(MAX_DIM_EXTENT, rawDv));

        int stepU = du >= 0 ? 1 : -1;
        int stepV = dv >= 0 ? 1 : -1;
        int absU = Math.abs(du);
        int absV = Math.abs(dv);
        previewW = absU + 1;
        previewH = absV + 1;

        int minY = level.getMinY();
        int maxY = level.getMaxY();
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        BlockState testState = (anchorIsBlast ? Blocks.BLAST_FURNACE : Blocks.FURNACE).defaultBlockState();

        int remainingPrimary = availPrimary;
        int remainingSecondary = availSecondary;

        // Fill smoothly row-by-row outward from the anchor so partial stacks form tidy walls/rows!
        for (int v = 0; v <= absV; v++) {
            int ov = v * stepV;
            for (int u = 0; u <= absU; u++) {
                if (u == 0 && v == 0) continue; // Skip anchor furnace itself
                int ou = u * stepU;
                int wx = anchorPos.getX() + ou * wallRight.getStepX() + ov * axisB.getStepX();
                int wy = anchorPos.getY() + ou * wallRight.getStepY() + ov * axisB.getStepY();
                int wz = anchorPos.getZ() + ou * wallRight.getStepZ() + ov * axisB.getStepZ();
                if (wy < minY || wy >= maxY) continue;

                mut.set(wx, wy, wz);
                BlockState cur = level.getBlockState(mut);
                boolean canPlace = cur.canBeReplaced() && level.isUnobstructed(testState, mut, CollisionContext.empty());
                if (!canPlace) {
                    if (blockedCount < blockedPositions.length) {
                        blockedPositions[blockedCount++] = BlockPos.asLong(wx, wy, wz);
                    }
                    continue;
                }
                if (validCount >= totalAvail) {
                    continue;
                }
                boolean useBlast;
                if (isCreative) {
                    useBlast = anchorIsBlast;
                } else if (remainingPrimary > 0) {
                    remainingPrimary--;
                    useBlast = anchorIsBlast;
                } else if (remainingSecondary > 0) {
                    remainingSecondary--;
                    useBlast = !anchorIsBlast;
                } else {
                    continue;
                }

                validPositions[validCount] = BlockPos.asLong(wx, wy, wz);
                validIsBlast[validCount] = useBlast;
                validCount++;
                if (useBlast) plannedBlast++;
                else plannedRegular++;
            }
        }
    }

    private static void onCollectSubmits(LevelSubmitContext context) {
        if (!active || anchorPos == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || mc.gui.screen() != null) return;

        recomputePreview(player, level);

        Vec3 camPos = context.levelState().cameraRenderState.pos;
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.linesDepthBias(), FRONT_RENDERER);
        context.submitNodeCollector().submitCustomGeometry(poseStack, getPeekRenderType(), PEEK_RENDERER);
        poseStack.popPose();
    }

    private static void emitAllBoxes(PoseStack.Pose pose, VertexConsumer vc, boolean peekPass) {
        float w = peekPass ? 1.3F : 2.4F;
        // Anchor box (gold highlight)
        if (!peekPass && anchorPos != null) {
            emitWireBoxWithFacing(pose, vc, anchorPos.getX(), anchorPos.getY(), anchorPos.getZ(), COL_ANCHOR, w, facing, false);
        }
        // Valid planned furnace slots
        for (int i = 0; i < validCount; i++) {
            long p = validPositions[i];
            int bx = BlockPos.getX(p), by = BlockPos.getY(p), bz = BlockPos.getZ(p);
            int col = peekPass ? COL_PEEK_VALID : (validIsBlast[i] ? COL_BLAST : COL_REGULAR);
            emitWireBoxWithFacing(pose, vc, bx, by, bz, col, w, facing, !peekPass);
        }
        // Obstructed slots (red wireframe + diagonal cross on front face)
        if (!peekPass) {
            for (int i = 0; i < blockedCount; i++) {
                long p = blockedPositions[i];
                emitWireBoxWithFacing(pose, vc, BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p), COL_BLOCKED, 1.8F, facing, false);
            }
        }
    }

    private static void emitWireBoxWithFacing(
            PoseStack.Pose pose,
            VertexConsumer vc,
            int bx, int by, int bz,
            int color,
            float width,
            Direction frontDir,
            boolean drawFrontIndicator
    ) {
        float x0 = bx + 0.02F, x1 = bx + 0.98F;
        float y0 = by + 0.02F, y1 = by + 0.98F;
        float z0 = bz + 0.02F, z1 = bz + 0.98F;

        // 4 X edges
        line(pose, vc, x0, y0, z0, x1, y0, z0, 1, 0, 0, color, width);
        line(pose, vc, x0, y1, z0, x1, y1, z0, 1, 0, 0, color, width);
        line(pose, vc, x0, y0, z1, x1, y0, z1, 1, 0, 0, color, width);
        line(pose, vc, x0, y1, z1, x1, y1, z1, 1, 0, 0, color, width);
        // 4 Y edges
        line(pose, vc, x0, y0, z0, x0, y1, z0, 0, 1, 0, color, width);
        line(pose, vc, x1, y0, z0, x1, y1, z0, 0, 1, 0, color, width);
        line(pose, vc, x0, y0, z1, x0, y1, z1, 0, 1, 0, color, width);
        line(pose, vc, x1, y0, z1, x1, y1, z1, 0, 1, 0, color, width);
        // 4 Z edges
        line(pose, vc, x0, y0, z0, x0, y0, z1, 0, 0, 1, color, width);
        line(pose, vc, x1, y0, z0, x1, y0, z1, 0, 0, 1, color, width);
        line(pose, vc, x0, y1, z0, x0, y1, z1, 0, 0, 1, color, width);
        line(pose, vc, x1, y1, z0, x1, y1, z1, 0, 0, 1, color, width);

        // Crisp furnace-mouth rectangle on the front facing side so orientation is crystal clear
        if (drawFrontIndicator && frontDir != null) {
            float fy0 = by + 0.25F, fy1 = by + 0.55F;
            switch (frontDir) {
                case NORTH -> {
                    float fz = bz + 0.015F;
                    line(pose, vc, bx + 0.25F, fy0, fz, bx + 0.75F, fy0, fz, 1, 0, 0, color, 1.8F);
                    line(pose, vc, bx + 0.25F, fy1, fz, bx + 0.75F, fy1, fz, 1, 0, 0, color, 1.8F);
                }
                case SOUTH -> {
                    float fz = bz + 0.985F;
                    line(pose, vc, bx + 0.25F, fy0, fz, bx + 0.75F, fy0, fz, 1, 0, 0, color, 1.8F);
                    line(pose, vc, bx + 0.25F, fy1, fz, bx + 0.75F, fy1, fz, 1, 0, 0, color, 1.8F);
                }
                case WEST -> {
                    float fx = bx + 0.015F;
                    line(pose, vc, fx, fy0, bz + 0.25F, fx, fy0, bz + 0.75F, 0, 0, 1, color, 1.8F);
                    line(pose, vc, fx, fy1, bz + 0.25F, fx, fy1, bz + 0.75F, 0, 0, 1, color, 1.8F);
                }
                case EAST -> {
                    float fx = bx + 0.985F;
                    line(pose, vc, fx, fy0, bz + 0.25F, fx, fy0, bz + 0.75F, 0, 0, 1, color, 1.8F);
                    line(pose, vc, fx, fy1, bz + 0.25F, fx, fy1, bz + 0.75F, 0, 0, 1, color, 1.8F);
                }
                default -> {}
            }
        }
    }

    private static void line(
            PoseStack.Pose pose, VertexConsumer vc,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float nx, float ny, float nz, int color, float width
    ) {
        vc.addVertex(pose, x0, y0, z0).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(width);
        vc.addVertex(pose, x1, y1, z1).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(width);
    }

    private static void renderHud(GuiGraphicsExtractor g) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.player == null) return;

        Font font = mc.font;
        int cx = g.guiWidth() / 2;
        int y = g.guiHeight() - 78;

        String modeLabel = floorMode ? "Floor" : "Wall";
        int totalAvail = availPrimary + availSecondary;
        String topLine;
        if (validCount > 0) {
            String mixNote = (plannedBlast > 0 && plannedRegular > 0)
                    ? (" (" + plannedBlast + " Blast + " + plannedRegular + " Reg)")
                    : "";
            topLine = "Furnace Array: " + previewW + "×" + previewH + " " + modeLabel
                    + " · +" + validCount + (mc.player.isCreative() ? " (Creative)" : (" / " + totalAvail + " left")) + mixNote;
        } else {
            topLine = "Furnace Array (" + modeLabel + "): Aim across to drag size (" + (mc.player.isCreative() ? "Creative" : (totalAvail + " ready")) + ")";
        }
        String botLine = "[Right-Click] Place All  ·  [Scroll] Wall/Floor  ·  [Left-Click] Cancel";

        int boxW = Math.max(font.width(topLine), font.width(botLine)) + 16;
        int boxH = 26;
        int bx = cx - boxW / 2;
        int accent = anchorIsBlast ? 0xFFFFAA2B : 0xFF38EEFF;

        g.fill(bx, y, bx + boxW, y + boxH, 0xD80A121D);
        g.outline(bx, y, boxW, boxH, accent);
        g.fill(bx + 1, y + 1, bx + 3, y + boxH - 1, accent);

        g.centeredText(font, topLine, cx, y + 4, 0xFFFFFFFF);
        g.centeredText(font, botLine, cx, y + 15, 0xFFAEC4DC);
    }
}
