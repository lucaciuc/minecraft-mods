package com.veinminer.client.gui;

import com.veinminer.MiningShape;
import com.veinminer.VeinMinerConfig;
import com.veinminer.client.VeinPreviewRenderer;
import com.veinminer.network.SaveConfigPayload;
import com.veinminer.network.SelectShapePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Real-time 3D Interactive Voxel Pattern Studio for Vein Miner 2.0.0 by lucaciuc.
 * <p>
 * Features a strictly non-overlapping 3-column responsive layout (Shape Sidebar, Real-Time 3D Shaded
 * Voxel Viewport, Context Inspector), smooth 360° orbit &amp; scroll zoom, Minecraft-style 3D
 * face-attach building (Right-Click face to place, Left-Click block to break), optional slice-by-slice
 * painting, built-in preset cloning, undo stack, and VM3D clipboard share codes.
 */
public class MiningPatternScreen extends Screen {
    private static final Component TITLE_TEXT = Component.literal("3D Shape Studio");
    private static final int GRID_SIZE = MiningShape.GRID_RADIUS * 2 + 1; // 7
    private static final int CARD_HEIGHT = 22;
    private static final int CARD_GAP = 2;
    private static final double DRAG_THRESHOLD_PX = 4.0;

    private final Screen parent;
    private final VoxelViewportRenderer viewport3D = new VoxelViewportRenderer();

    // Non-overlapping 3-column layout bounds (recomputed cleanly on init/resize)
    private int listX, listY, listW, listH;
    private int vpX, vpY, vpW, vpH;
    private int inspX, inspY, inspW, inspH;

    /** Default true: Minecraft-style 3D face-attach building across the whole 7x7x8 volume. */
    private boolean build3DMode = true;
    private int selectedLayer = 0; // 0..7 forward depth slice (used in Slice Paint mode)
    private int listScroll = 0;

    // 3D viewport interaction state
    private boolean isOrbiting = false;
    private boolean isPainting3D = false;
    private boolean paintAddMode = true;
    private int lastPaintedR = Integer.MIN_VALUE;
    private int lastPaintedU = Integer.MIN_VALUE;
    private boolean rightPressedInVp = false;
    private boolean rightDragged = false;
    private double rightPressX = 0.0;
    private double rightPressY = 0.0;
    private boolean leftPressedInVp = false;
    private boolean leftDragged = false;
    private double leftPressX = 0.0;
    private double leftPressY = 0.0;
    private int[] hoveredCell = null;
    private int[] hoveredFacePick = null;

    // Transient status toast inside viewport
    private String toastMessage = "";
    private int toastColor = 0xFF66FFAA;
    private long toastUntilMs = 0L;

    // Undo snapshots for custom pattern editing (per open session, max 20)
    private final ArrayDeque<List<int[]>> editUndoStack = new ArrayDeque<>();

    // Active custom grid occupancy [layer 0..7][row 0..6 (up=+3..-3)][col 0..6 (right=-3..+3)]
    private final boolean[][][] gridCells = new boolean[MiningShape.MAX_CUSTOM_DEPTH][GRID_SIZE][GRID_SIZE];
    private final boolean[] layerHasCells = new boolean[MiningShape.MAX_CUSTOM_DEPTH];
    private List<int[]> cachedBuiltInOffsets = List.of();

    // Top bar toggles
    private Button outlineBtn;
    private Button peekBtn;
    private Button groupsBtn;
    private Button sameBlkBtn;

    // Left sidebar bottom buttons
    private Button newCustomBtn;
    private Button importCodeBtn;

    // Viewport camera quick presets
    private Button camIsoBtn;
    private Button camFrontBtn;
    private Button camTopBtn;
    private Button camSideBtn;

    // Right inspector widgets (built-in mode vs custom mode)
    private Button depthMinusBtn;
    private Button depthPlusBtn;
    private Button cloneOrNewBtn;

    private EditBox patternNameBox;
    private Button modeToggleBtn;
    private final Button[] layerBtns = new Button[MiningShape.MAX_CUSTOM_DEPTH];
    private Button repeatMinusBtn;
    private Button repeatPlusBtn;
    private Button fill3x3Btn;
    private Button mirrorXBtn;
    private Button copyPrevBtn;
    private Button clearSliceBtn;
    private Button undoEditBtn;
    private Button copyCodeBtn;
    private Button deleteCustomBtn;

    private static final class ShapeCard {
        final String id;
        final String name;
        final String badge;
        final boolean custom;
        final int accentColor;

        ShapeCard(String id, String name, String badge, boolean custom, int accentColor) {
            this.id = id;
            this.name = name;
            this.badge = badge;
            this.custom = custom;
            this.accentColor = accentColor;
        }
    }

    private final List<ShapeCard> cards = new ArrayList<>();

    public MiningPatternScreen(Screen parent) {
        super(TITLE_TEXT);
        this.parent = parent;
    }

    private void showToast(String msg, int color) {
        this.toastMessage = msg;
        this.toastColor = color;
        this.toastUntilMs = System.currentTimeMillis() + 2600L;
    }

    private boolean isEditingCustom() {
        return VeinMinerConfig.get().findCustomPattern(VeinMinerConfig.get().activeMiningShape) != null;
    }

    private VeinMinerConfig.CustomPattern getActiveCustom() {
        return VeinMinerConfig.get().findCustomPattern(VeinMinerConfig.get().activeMiningShape);
    }

    @Override
    protected void init() {
        super.init();
        VeinMinerConfig cfg = VeinMinerConfig.get();
        cfg.normalize();

        // Compute guaranteed non-overlapping 3-column geometry at ANY window size / GUI scale
        int margin = 8;
        int topBarBottom = 26;
        int footerTop = this.height - 26;

        this.listW = Math.max(118, Math.min(168, (int) (this.width * 0.27)));
        this.inspW = Math.max(124, Math.min(168, (int) (this.width * 0.27)));
        this.listX = margin;
        this.listY = topBarBottom + 2;
        this.listH = Math.max(60, footerTop - this.listY - 24);

        this.inspX = this.width - margin - this.inspW;
        this.inspY = topBarBottom + 2;
        this.inspH = Math.max(60, footerTop - this.inspY - 4);

        this.vpX = this.listX + this.listW + 6;
        this.vpY = topBarBottom + 2;
        this.vpW = Math.max(100, this.inspX - 6 - this.vpX);
        this.vpH = Math.max(80, footerTop - this.vpY - 22);

        // --- Top Bar Right-Aligned Quick Toggles ---
        int togH = 18;
        int togY = 5;
        int btnW = this.width >= 480 ? 64 : 52;
        int gap = 3;
        int totalTogW = btnW * 4 + gap * 3;
        int tx = this.width - margin - totalTogW;

        this.outlineBtn = Button.builder(
                Component.literal("Out:" + (cfg.showPreviewOutline ? "ON" : "OFF")),
                b -> {
                    cfg.showPreviewOutline = !cfg.showPreviewOutline;
                    b.setMessage(Component.literal("Out:" + (cfg.showPreviewOutline ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(tx, togY, btnW, togH)
                .tooltip(Tooltip.create(Component.literal("Toggle in-world wireframe outline preview.")))
                .build();
        this.addRenderableWidget(this.outlineBtn);

        this.peekBtn = Button.builder(
                Component.literal("Peek:" + (cfg.showPreviewThroughBlocks ? "ON" : "OFF")),
                b -> {
                    cfg.showPreviewThroughBlocks = !cfg.showPreviewThroughBlocks;
                    b.setMessage(Component.literal("Peek:" + (cfg.showPreviewThroughBlocks ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(tx + btnW + gap, togY, btnW, togH)
                .tooltip(Tooltip.create(Component.literal("Subtle behind-rock depth-peek wireframe (Iris compatible).")))
                .build();
        this.addRenderableWidget(this.peekBtn);

        this.groupsBtn = Button.builder(
                Component.literal("Grp:" + (cfg.enableBlockGroups ? "ON" : "OFF")),
                b -> {
                    cfg.enableBlockGroups = !cfg.enableBlockGroups;
                    b.setMessage(Component.literal("Grp:" + (cfg.enableBlockGroups ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(tx + (btnW + gap) * 2, togY, btnW, togH)
                .tooltip(Tooltip.create(Component.literal("Link block groups (Stone+Deepslate+Raw Ore blocks, Infested Stone).")))
                .build();
        this.addRenderableWidget(this.groupsBtn);

        this.sameBlkBtn = Button.builder(
                Component.literal("Same:" + (cfg.shapeMatchSameBlock ? "ON" : "OFF")),
                b -> {
                    cfg.shapeMatchSameBlock = !cfg.shapeMatchSameBlock;
                    b.setMessage(Component.literal("Same:" + (cfg.shapeMatchSameBlock ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(tx + (btnW + gap) * 3, togY, btnW, togH)
                .tooltip(Tooltip.create(Component.literal("When ON, geometric shapes (3x3, tunnels, custom) only break blocks matching the origin block.")))
                .build();
        this.addRenderableWidget(this.sameBlkBtn);

        // --- Left Sidebar Bottom Buttons (+ New / Import) ---
        int leftBtnY = this.listY + this.listH + 3;
        int halfLeft = (this.listW - 3) / 2;
        this.newCustomBtn = Button.builder(
                Component.literal("+ New"),
                b -> createAndSelectCustomPattern("Custom Pattern", null, 1)
        ).bounds(this.listX, leftBtnY, halfLeft, 18)
                .tooltip(Tooltip.create(Component.literal("Create a fresh custom 3D voxel pattern.")))
                .build();
        this.addRenderableWidget(this.newCustomBtn);

        this.importCodeBtn = Button.builder(
                Component.literal("Import"),
                b -> importPatternFromClipboard()
        ).bounds(this.listX + halfLeft + 3, leftBtnY, this.listW - halfLeft - 3, 18)
                .tooltip(Tooltip.create(Component.literal("Import a VM3D:... pattern share code from your clipboard.")))
                .build();
        this.addRenderableWidget(this.importCodeBtn);

        // --- Viewport Camera Preset Strip (cleanly BELOW the 3D viewport) ---
        int camY = this.vpY + this.vpH + 3;
        int camW = Math.min(44, (this.vpW - 9) / 4);
        int camStartX = this.vpX + (this.vpW - (camW * 4 + 9)) / 2;
        this.camIsoBtn = Button.builder(Component.literal("Iso"), b -> viewport3D.setPresetView(36.0F, 24.0F, 1.0F))
                .bounds(camStartX, camY, camW, 16).build();
        this.camFrontBtn = Button.builder(Component.literal("Front"), b -> viewport3D.setPresetView(0.0F, 0.0F, 1.05F))
                .bounds(camStartX + (camW + 3), camY, camW, 16).build();
        this.camTopBtn = Button.builder(Component.literal("Top"), b -> viewport3D.setPresetView(0.0F, 76.0F, 1.0F))
                .bounds(camStartX + (camW + 3) * 2, camY, camW, 16).build();
        this.camSideBtn = Button.builder(Component.literal("Side"), b -> viewport3D.setPresetView(90.0F, 8.0F, 1.0F))
                .bounds(camStartX + (camW + 3) * 3, camY, camW, 16).build();
        this.addRenderableWidget(this.camIsoBtn);
        this.addRenderableWidget(this.camFrontBtn);
        this.addRenderableWidget(this.camTopBtn);
        this.addRenderableWidget(this.camSideBtn);

        // --- Right Inspector Panel Widgets (never overlapping 3D viewport!) ---
        int ix = this.inspX + 5;
        int iw = this.inspW - 10;

        // Built-in inspector controls
        int depthRowY = this.inspY + 72;
        this.depthMinusBtn = Button.builder(Component.literal("-"), b -> adjustTunnelDepth(-1))
                .bounds(ix, depthRowY, 20, 18).build();
        this.depthPlusBtn = Button.builder(Component.literal("+"), b -> adjustTunnelDepth(1))
                .bounds(ix + iw - 20, depthRowY, 20, 18).build();
        this.addRenderableWidget(this.depthMinusBtn);
        this.addRenderableWidget(this.depthPlusBtn);

        this.cloneOrNewBtn = Button.builder(
                Component.literal("Clone to Edit"),
                b -> cloneActiveBuiltInToCustom()
        ).bounds(ix, depthRowY + 24, iw, 20)
                .tooltip(Tooltip.create(Component.literal("Copy this preset into a custom pattern so you can sculpt it in 3D.")))
                .build();
        this.addRenderableWidget(this.cloneOrNewBtn);

        // Custom pattern inspector controls (fixed non-overlapping geometry even at 270p scaled height)
        this.patternNameBox = new EditBox(this.font, ix, this.inspY + 18, iw, 16, Component.literal("Pattern Name"));
        this.patternNameBox.setMaxLength(28);
        this.patternNameBox.setResponder(val -> {
            VeinMinerConfig.CustomPattern cur = getActiveCustom();
            if (cur != null && !val.trim().isEmpty()) {
                cur.name = val.trim();
                rebuildCards();
            }
        });
        this.addRenderableWidget(this.patternNameBox);

        this.modeToggleBtn = Button.builder(
                Component.literal(this.build3DMode ? "Mode: 3D Build" : "Mode: Slice Paint"),
                b -> {
                    this.build3DMode = !this.build3DMode;
                    this.hoveredCell = null;
                    this.hoveredFacePick = null;
                    updateInspectorWidgets();
                    showToast(this.build3DMode
                            ? "3D Build: R-Click any face to attach · L-Click to break!"
                            : "Slice Paint: L-Click/Drag on active D1..D8 grid!", 0xFF66EEFF);
                }
        ).bounds(ix, this.inspY + 37, iw, 16)
                .tooltip(Tooltip.create(Component.literal(
                        "Switch between:\n• 3D Build: Click any 3D block face to attach new blocks in any direction (Minecraft-style).\n• Slice Paint: Fast flat layer-by-layer painting on D1..D8.")))
                .build();
        this.addRenderableWidget(this.modeToggleBtn);

        // 4x2 neat grid of D1..D8 slice selector buttons (visible in Slice Paint mode)
        int sliceTopY = this.inspY + 66;
        int sliceGap = 2;
        int sliceW = (iw - sliceGap * 3) / 4;
        for (int i = 0; i < MiningShape.MAX_CUSTOM_DEPTH; i++) {
            final int layerIdx = i;
            int col = i & 3;
            int row = i >>> 2;
            int bx = ix + col * (sliceW + sliceGap);
            int by = sliceTopY + row * 18;
            this.layerBtns[i] = Button.builder(
                    Component.literal("D" + (i + 1)),
                    b -> {
                        this.selectedLayer = layerIdx;
                        updateInspectorWidgets();
                    }
            ).bounds(bx, by, sliceW, 16)
                    .tooltip(Tooltip.create(Component.literal("Edit depth slice D" + (i + 1) + " (distance +" + i + " into wall).")))
                    .build();
            this.addRenderableWidget(this.layerBtns[i]);
        }

        // Repeat extrusion stepper
        int repY = this.inspY + 104;
        this.repeatMinusBtn = Button.builder(Component.literal("-"), b -> adjustCustomRepeat(-1))
                .bounds(ix, repY, 18, 16).build();
        this.repeatPlusBtn = Button.builder(Component.literal("+"), b -> adjustCustomRepeat(1))
                .bounds(ix + iw - 18, repY, 18, 16).build();
        this.addRenderableWidget(this.repeatMinusBtn);
        this.addRenderableWidget(this.repeatPlusBtn);

        // 2x3 Compact 3D Sculpting Toolbar
        int toolY = this.inspY + 124;
        int halfIw = (iw - 3) / 2;
        int rightColW = iw - halfIw - 3;

        this.fill3x3Btn = Button.builder(Component.literal("Fill 3x3"), b -> fillActiveSlice3x3())
                .bounds(ix, toolY, halfIw, 16)
                .tooltip(Tooltip.create(Component.literal("Add a 3x3 pad on the front/active slice.")))
                .build();
        this.mirrorXBtn = Button.builder(Component.literal("Mirror X"), b -> mirrorActiveSliceX())
                .bounds(ix + halfIw + 3, toolY, rightColW, 16)
                .tooltip(Tooltip.create(Component.literal("Symmetrically mirror voxels across X=0 (entire 3D shape in 3D Build mode).")))
                .build();

        this.copyPrevBtn = Button.builder(Component.literal("Copy D-1"), b -> {
            if (this.build3DMode) {
                this.viewport3D.setPresetView(36.0F, 24.0F, 1.0F);
            } else {
                copyPreviousSlice();
            }
        }).bounds(ix, toolY + 18, halfIw, 16).build();
        this.clearSliceBtn = Button.builder(Component.literal("Clear Slc"), b -> {
            if (this.build3DMode) {
                clearAllKeepOrigin();
            } else {
                clearActiveSlice();
            }
        }).bounds(ix + halfIw + 3, toolY + 18, rightColW, 16).build();

        this.undoEditBtn = Button.builder(Component.literal("Undo"), b -> undoLastEdit())
                .bounds(ix, toolY + 36, halfIw, 16).build();
        this.copyCodeBtn = Button.builder(Component.literal("Copy Code"), b -> copyActivePatternShareCode())
                .bounds(ix + halfIw + 3, toolY + 36, rightColW, 16)
                .tooltip(Tooltip.create(Component.literal("Copy a compact VM3D:... share code to clipboard.")))
                .build();

        this.deleteCustomBtn = Button.builder(Component.literal("Delete Pattern"), b -> deleteActiveCustomPattern())
                .bounds(ix, Math.min(this.inspY + this.inspH - 20, this.inspY + 180), iw, 16).build();

        this.addRenderableWidget(this.fill3x3Btn);
        this.addRenderableWidget(this.mirrorXBtn);
        this.addRenderableWidget(this.copyPrevBtn);
        this.addRenderableWidget(this.clearSliceBtn);
        this.addRenderableWidget(this.undoEditBtn);
        this.addRenderableWidget(this.copyCodeBtn);
        this.addRenderableWidget(this.deleteCustomBtn);

        // --- Footer Done & Save Button ---
        int doneW = 98;
        this.addRenderableWidget(Button.builder(Component.literal("Done & Save"), b -> saveAndClose())
                .bounds(this.width - margin - doneW, footerTop + 2, doneW, 20)
                .build());

        rebuildCards();
        loadSelectedShapeIntoBuffers();
        updateInspectorWidgets();
    }

    private void saveAndClose() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        if (this.minecraft != null) {
            if (this.minecraft.hasSingleplayerServer()) {
                cfg.save();
            }
            if (this.minecraft.getConnection() != null) {
                ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
                ClientPlayNetworking.send(new SaveConfigPayload(cfg.toNetworkJson()));
            }
            VeinPreviewRenderer.invalidate();
            if (this.parent instanceof VeinMinerScreen vms) {
                vms.refreshSavedSnapshot();
            }
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    @Override
    public void onClose() {
        saveAndClose();
    }

    private void rebuildCards() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        this.cards.clear();
        for (MiningShape.BuiltInInfo info : MiningShape.BUILT_INS) {
            String badge;
            int accent;
            if (MiningShape.isShapeless(info.id())) {
                badge = "Vein";
                accent = 0xFF38EEFF;
            } else if (MiningShape.isPlaneFloodShape(info.id())) {
                badge = "2D";
                accent = 0xFF45E8B4;
            } else {
                badge = MiningShape.countShapeBlocks(cfg, info.id(), cfg.shapedTunnelDepth) + "b";
                accent = 0xFFFFCC33;
            }
            this.cards.add(new ShapeCard(info.id(), info.displayName(), badge, false, accent));
        }
        if (cfg.customPatterns != null) {
            for (VeinMinerConfig.CustomPattern cp : cfg.customPatterns) {
                if (cp == null || cp.id == null) continue;
                int blkCount = MiningShape.countShapeBlocks(cfg, cp.id, cfg.shapedTunnelDepth);
                this.cards.add(new ShapeCard(cp.id, cp.name, blkCount + "b", true, 0xFF7B9CFF));
            }
        }
        clampListScroll();
    }

    private void clampListScroll() {
        int contentH = this.cards.size() * (CARD_HEIGHT + CARD_GAP);
        int maxScroll = Math.max(0, contentH - this.listH + 4);
        if (this.listScroll < 0) this.listScroll = 0;
        if (this.listScroll > maxScroll) this.listScroll = maxScroll;
    }

    private void selectShape(String shapeId) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        if (shapeId == null || shapeId.equals(cfg.activeMiningShape)) return;
        cfg.activeMiningShape = shapeId;
        this.selectedLayer = 0;
        this.editUndoStack.clear();
        this.hoveredCell = null;
        loadSelectedShapeIntoBuffers();
        updateInspectorWidgets();
        VeinPreviewRenderer.invalidate();
        if (this.minecraft != null && this.minecraft.getConnection() != null) {
            ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
        }
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.1F, 0.25F));
        }
    }

    private void loadSelectedShapeIntoBuffers() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        clearGridArrays();
        if (custom != null) {
            this.cachedBuiltInOffsets = List.of();
            if (custom.offsets != null) {
                for (int[] off : custom.offsets) {
                    if (off != null && off.length == 3) {
                        int r = off[0], u = off[1], f = off[2];
                        if (r >= -3 && r <= 3 && u >= -3 && u <= 3 && f >= 0 && f < MiningShape.MAX_CUSTOM_DEPTH) {
                            this.gridCells[f][3 - u][r + 3] = true;
                        }
                    }
                }
            }
            this.gridCells[0][3][3] = true; // Origin always active
            recomputeLayerOccupancy();
        } else {
            this.cachedBuiltInOffsets = MiningShape.getLocalOffsets(cfg, cfg.activeMiningShape, cfg.shapedTunnelDepth);
        }
    }

    private void clearGridArrays() {
        for (int f = 0; f < MiningShape.MAX_CUSTOM_DEPTH; f++) {
            this.layerHasCells[f] = false;
            for (int r = 0; r < GRID_SIZE; r++) {
                for (int c = 0; c < GRID_SIZE; c++) {
                    this.gridCells[f][r][c] = false;
                }
            }
        }
    }

    private void recomputeLayerOccupancy() {
        for (int f = 0; f < MiningShape.MAX_CUSTOM_DEPTH; f++) {
            boolean any = false;
            outer:
            for (int row = 0; row < GRID_SIZE; row++) {
                for (int col = 0; col < GRID_SIZE; col++) {
                    if (this.gridCells[f][row][col]) {
                        any = true;
                        break outer;
                    }
                }
            }
            this.layerHasCells[f] = any;
        }
    }

    private void commitGridToCustomPattern() {
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        if (custom == null) return;
        this.gridCells[0][3][3] = true;
        List<int[]> next = new ArrayList<>();
        for (int f = 0; f < MiningShape.MAX_CUSTOM_DEPTH; f++) {
            for (int row = 0; row < GRID_SIZE; row++) {
                int u = 3 - row;
                for (int col = 0; col < GRID_SIZE; col++) {
                    if (this.gridCells[f][row][col]) {
                        next.add(new int[]{col - 3, u, f});
                    }
                }
            }
        }
        custom.offsets = next;
        custom.invalidateFlatCache();
        recomputeLayerOccupancy();
        rebuildCards();
        updateInspectorWidgets();
        VeinPreviewRenderer.invalidate();
    }

    private void pushUndoSnapshot() {
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        if (custom == null || custom.offsets == null) return;
        List<int[]> copy = new ArrayList<>(custom.offsets.size());
        for (int[] off : custom.offsets) {
            if (off != null && off.length == 3) {
                copy.add(new int[]{off[0], off[1], off[2]});
            }
        }
        while (this.editUndoStack.size() >= 20) {
            this.editUndoStack.removeFirst();
        }
        this.editUndoStack.addLast(copy);
    }

    private void undoLastEdit() {
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        if (custom == null || this.editUndoStack.isEmpty()) return;
        custom.offsets = this.editUndoStack.pollLast();
        custom.invalidateFlatCache();
        loadSelectedShapeIntoBuffers();
        rebuildCards();
        updateInspectorWidgets();
        VeinPreviewRenderer.invalidate();
        showToast("Undid last voxel edit", 0xFF88DDFF);
    }

    private void updateInspectorWidgets() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        boolean isCustom = (custom != null);
        MiningShape.BuiltInInfo builtIn = isCustom ? null : MiningShape.getBuiltIn(cfg.activeMiningShape);
        boolean usesDepth = (builtIn != null && builtIn.usesTunnelDepth());

        // Built-in widgets
        this.depthMinusBtn.setVisible(!isCustom && usesDepth);
        this.depthPlusBtn.setVisible(!isCustom && usesDepth);
        this.cloneOrNewBtn.setVisible(!isCustom);
        if (!isCustom) {
            boolean clonable = builtIn != null
                    && !MiningShape.isShapeless(builtIn.id())
                    && !MiningShape.isPlaneFloodShape(builtIn.id());
            this.cloneOrNewBtn.setMessage(Component.literal(clonable ? "Clone to Edit 3D" : "+ New 3D Pattern"));
        }

        // Custom widgets
        this.patternNameBox.setVisible(isCustom);
        this.modeToggleBtn.setVisible(isCustom);
        this.repeatMinusBtn.setVisible(isCustom);
        this.repeatPlusBtn.setVisible(isCustom);
        this.fill3x3Btn.setVisible(isCustom);
        this.mirrorXBtn.setVisible(isCustom);
        this.copyPrevBtn.setVisible(isCustom);
        this.clearSliceBtn.setVisible(isCustom);
        this.undoEditBtn.setVisible(isCustom);
        this.copyCodeBtn.setVisible(isCustom);
        this.deleteCustomBtn.setVisible(isCustom);

        if (isCustom) {
            if (!this.patternNameBox.getValue().equals(custom.name)) {
                this.patternNameBox.setValue(custom.name);
            }
            this.modeToggleBtn.setMessage(Component.literal(this.build3DMode ? "Mode: 3D Build" : "Mode: Slice Paint"));
            if (this.build3DMode) {
                this.copyPrevBtn.setMessage(Component.literal("Reset Cam"));
                this.copyPrevBtn.setTooltip(Tooltip.create(Component.literal("Re-center the 3D orbit camera.")));
                this.copyPrevBtn.active = true;
                this.clearSliceBtn.setMessage(Component.literal("Clear All"));
                this.clearSliceBtn.setTooltip(Tooltip.create(Component.literal("Remove all blocks except the gold Origin block.")));
            } else {
                this.copyPrevBtn.setMessage(Component.literal("Copy D-1"));
                this.copyPrevBtn.setTooltip(Tooltip.create(Component.literal("Copy voxels from the previous depth slice into this slice.")));
                this.copyPrevBtn.active = this.selectedLayer > 0;
                this.clearSliceBtn.setMessage(Component.literal("Clear Slc"));
                this.clearSliceBtn.setTooltip(Tooltip.create(Component.literal("Clear all blocks on the active depth slice.")));
            }
            this.undoEditBtn.active = !this.editUndoStack.isEmpty();
        }
        boolean showSlices = isCustom && !this.build3DMode;
        for (int i = 0; i < MiningShape.MAX_CUSTOM_DEPTH; i++) {
            this.layerBtns[i].setVisible(showSlices);
            if (showSlices) {
                String tag = (i == this.selectedLayer ? ">" : "") + "D" + (i + 1) + (this.layerHasCells[i] ? "*" : "");
                this.layerBtns[i].setMessage(Component.literal(tag));
                this.layerBtns[i].active = (i != this.selectedLayer);
            }
        }
    }

    private void adjustTunnelDepth(int delta) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        int next = VeinMinerConfig.clamp(cfg.shapedTunnelDepth + delta, MiningShape.MIN_TUNNEL_DEPTH, MiningShape.MAX_TUNNEL_DEPTH);
        if (next != cfg.shapedTunnelDepth) {
            cfg.shapedTunnelDepth = next;
            loadSelectedShapeIntoBuffers();
            rebuildCards();
            VeinPreviewRenderer.invalidate();
            if (this.minecraft != null && this.minecraft.getConnection() != null) {
                ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
            }
        }
    }

    private void adjustCustomRepeat(int delta) {
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        if (custom == null) return;
        int next = VeinMinerConfig.clamp(custom.repeatDepth + delta, 1, MiningShape.MAX_TUNNEL_DEPTH);
        if (next != custom.repeatDepth) {
            custom.repeatDepth = next;
            custom.invalidateFlatCache();
            rebuildCards();
            VeinPreviewRenderer.invalidate();
        }
    }

    private void createAndSelectCustomPattern(String baseName, List<int[]> initialOffsets, int repeat) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        VeinMinerConfig.CustomPattern created = cfg.createCustomPattern(baseName);
        created.repeatDepth = VeinMinerConfig.clamp(repeat, 1, MiningShape.MAX_TUNNEL_DEPTH);
        if (initialOffsets != null && !initialOffsets.isEmpty()) {
            List<int[]> clamped = new ArrayList<>();
            boolean hasOrigin = false;
            for (int[] off : initialOffsets) {
                if (off == null || off.length != 3) continue;
                int r = off[0], u = off[1], f = off[2];
                if (r >= -3 && r <= 3 && u >= -3 && u <= 3 && f >= 0 && f < MiningShape.MAX_CUSTOM_DEPTH) {
                    clamped.add(new int[]{r, u, f});
                    if (r == 0 && u == 0 && f == 0) hasOrigin = true;
                }
            }
            if (!hasOrigin) clamped.add(0, new int[]{0, 0, 0});
            created.offsets = clamped;
            created.invalidateFlatCache();
        }
        cfg.activeMiningShape = created.id;
        this.selectedLayer = 0;
        this.editUndoStack.clear();
        loadSelectedShapeIntoBuffers();
        rebuildCards();
        updateInspectorWidgets();
        VeinPreviewRenderer.invalidate();
        if (this.minecraft != null && this.minecraft.getConnection() != null) {
            ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
        }
        showToast(this.build3DMode
                ? "Created '" + created.name + "' — R-Click any face to build in 3D!"
                : "Created '" + created.name + "' — left-click in 3D to sculpt!", 0xFF66FFAA);
    }

    private void cloneActiveBuiltInToCustom() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        MiningShape.BuiltInInfo info = MiningShape.getBuiltIn(cfg.activeMiningShape);
        if (info == null || MiningShape.isShapeless(info.id()) || MiningShape.isPlaneFloodShape(info.id())) {
            createAndSelectCustomPattern("Custom Pattern", null, 1);
            return;
        }
        List<int[]> src = MiningShape.getLocalOffsets(cfg, info.id(), Math.min(cfg.shapedTunnelDepth, MiningShape.MAX_CUSTOM_DEPTH));
        createAndSelectCustomPattern(info.displayName() + " Copy", src, 1);
    }

    private void fillActiveSlice3x3() {
        if (!isEditingCustom()) return;
        pushUndoSnapshot();
        int targetF = this.build3DMode ? 0 : this.selectedLayer;
        for (int u = -1; u <= 1; u++) {
            for (int r = -1; r <= 1; r++) {
                this.gridCells[targetF][3 - u][r + 3] = true;
            }
        }
        commitGridToCustomPattern();
    }

    private void mirrorActiveSliceX() {
        if (!isEditingCustom()) return;
        pushUndoSnapshot();
        int fStart = this.build3DMode ? 0 : this.selectedLayer;
        int fEnd = this.build3DMode ? MiningShape.MAX_CUSTOM_DEPTH : (this.selectedLayer + 1);
        for (int f = fStart; f < fEnd; f++) {
            for (int row = 0; row < GRID_SIZE; row++) {
                for (int col = 0; col < 3; col++) {
                    boolean any = this.gridCells[f][row][col] || this.gridCells[f][row][6 - col];
                    this.gridCells[f][row][col] = any;
                    this.gridCells[f][row][6 - col] = any;
                }
            }
        }
        commitGridToCustomPattern();
    }

    private void clearAllKeepOrigin() {
        if (!isEditingCustom()) return;
        pushUndoSnapshot();
        clearGridArrays();
        this.gridCells[0][3][3] = true;
        commitGridToCustomPattern();
        showToast("Cleared all blocks (kept Origin)", 0xFF88DDFF);
    }

    private void copyPreviousSlice() {
        if (!isEditingCustom() || this.selectedLayer <= 0) return;
        pushUndoSnapshot();
        int prev = this.selectedLayer - 1;
        for (int row = 0; row < GRID_SIZE; row++) {
            System.arraycopy(this.gridCells[prev][row], 0, this.gridCells[this.selectedLayer][row], 0, GRID_SIZE);
        }
        commitGridToCustomPattern();
    }

    private void clearActiveSlice() {
        if (!isEditingCustom()) return;
        pushUndoSnapshot();
        for (int row = 0; row < GRID_SIZE; row++) {
            for (int col = 0; col < GRID_SIZE; col++) {
                this.gridCells[this.selectedLayer][row][col] = false;
            }
        }
        if (this.selectedLayer == 0) {
            this.gridCells[0][3][3] = true;
        }
        commitGridToCustomPattern();
    }

    private void copyActivePatternShareCode() {
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        if (custom == null || this.minecraft == null) return;
        String code = custom.encodeShareCode();
        this.minecraft.keyboardHandler.setClipboard(code);
        showToast("Copied share code (" + code.length() + " chars)!", 0xFF66FFAA);
    }

    private void importPatternFromClipboard() {
        if (this.minecraft == null) return;
        String clip = this.minecraft.keyboardHandler.getClipboard();
        VeinMinerConfig cfg = VeinMinerConfig.get();
        int num = 1;
        while (cfg.findCustomPattern("custom_" + num) != null) num++;
        VeinMinerConfig.CustomPattern decoded = VeinMinerConfig.CustomPattern.decodeShareCode(clip, "custom_" + num);
        if (decoded == null) {
            showToast("Copy a VM3D:... share code to clipboard first!", 0xFFFF8866);
            return;
        }
        if (cfg.customPatterns == null) cfg.customPatterns = new ArrayList<>();
        cfg.customPatterns.add(decoded);
        cfg.activeMiningShape = decoded.id;
        this.selectedLayer = 0;
        this.editUndoStack.clear();
        loadSelectedShapeIntoBuffers();
        rebuildCards();
        updateInspectorWidgets();
        VeinPreviewRenderer.invalidate();
        if (this.minecraft.getConnection() != null) {
            ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
        }
        showToast("Imported '" + decoded.name + "'!", 0xFF66FFAA);
    }

    private void deleteActiveCustomPattern() {
        VeinMinerConfig.CustomPattern custom = getActiveCustom();
        if (custom == null) return;
        String oldName = custom.name;
        VeinMinerConfig.get().deleteCustomPattern(custom.id);
        this.selectedLayer = 0;
        this.editUndoStack.clear();
        loadSelectedShapeIntoBuffers();
        rebuildCards();
        updateInspectorWidgets();
        VeinPreviewRenderer.invalidate();
        if (this.minecraft != null && this.minecraft.getConnection() != null) {
            ClientPlayNetworking.send(new SelectShapePayload(VeinMinerConfig.get().activeMiningShape, VeinMinerConfig.get().shapedTunnelDepth));
        }
        showToast("Deleted '" + oldName + "'", 0xFFFF9966);
    }

    private boolean isInsideViewport(double mx, double my) {
        return mx >= this.vpX && mx < this.vpX + this.vpW && my >= this.vpY && my < this.vpY + this.vpH;
    }

    private boolean isInsideList(double mx, double my) {
        return mx >= this.listX && mx < this.listX + this.listW && my >= this.listY && my < this.listY + this.listH;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();

        // 1. Left-click inside shape sidebar list -> instant selection!
        if (event.isLeftMouse() && isInsideList(mx, my)) {
            int relY = (int) (my - this.listY + this.listScroll - 2);
            int idx = relY / (CARD_HEIGHT + CARD_GAP);
            if (idx >= 0 && idx < this.cards.size()) {
                selectShape(this.cards.get(idx).id);
                return true;
            }
        }

        // 2. Inside 3D viewport
        if (isInsideViewport(mx, my)) {
            if (isEditingCustom() && this.build3DMode) {
                // Minecraft-style 3D Build mode:
                //   Short R-Click on face = place new block on that face
                //   Short L-Click on block = break block
                //   Dragging (either button) or Middle-Drag = smoothly orbit 3D view
                if (event.isMiddleMouse()) {
                    this.isOrbiting = true;
                    return true;
                }
                if (event.isRightMouse()) {
                    this.rightPressedInVp = true;
                    this.rightDragged = false;
                    this.rightPressX = mx;
                    this.rightPressY = my;
                    return true;
                }
                if (event.isLeftMouse()) {
                    this.leftPressedInVp = true;
                    this.leftDragged = false;
                    this.leftPressX = mx;
                    this.leftPressY = my;
                    return true;
                }
            }

            if (event.isRightMouse() || event.isMiddleMouse()) {
                this.isOrbiting = true;
                return true;
            }
            if (event.isLeftMouse()) {
                if (!isEditingCustom()) {
                    showToast("Built-in preset — click 'Clone to Edit 3D' on the right!", 0xFFFFDD66);
                    return true;
                }
                int[] pick = this.viewport3D.pickActiveSliceCell(
                        mx, my, this.vpX, this.vpY, this.vpW, this.vpH, this.selectedLayer, this.gridCells
                );
                if (pick != null) {
                    int r = pick[0], u = pick[1], f = pick[2];
                    if (r == 0 && u == 0 && f == 0) {
                        showToast("Origin block (gold) is always mined!", 0xFFFFDD66);
                        return true;
                    }
                    pushUndoSnapshot();
                    boolean currentlyFilled = this.gridCells[f][3 - u][r + 3];
                    this.paintAddMode = !currentlyFilled;
                    this.gridCells[f][3 - u][r + 3] = this.paintAddMode;
                    this.isPainting3D = true;
                    this.lastPaintedR = r;
                    this.lastPaintedU = u;
                    commitGridToCustomPattern();
                    if (this.minecraft != null) {
                        this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                                SoundEvents.UI_BUTTON_CLICK, this.paintAddMode ? 1.35F : 0.85F, 0.22F
                        ));
                    }
                    return true;
                } else {
                    this.isOrbiting = true;
                    return true;
                }
            }
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (this.rightPressedInVp) {
            if (!this.rightDragged && Math.hypot(event.x() - this.rightPressX, event.y() - this.rightPressY) >= DRAG_THRESHOLD_PX) {
                this.rightDragged = true;
                this.isOrbiting = true;
            }
            if (this.rightDragged) {
                this.viewport3D.orbitBy(dragX, dragY);
                return true;
            }
            return true;
        }
        if (this.leftPressedInVp) {
            if (!this.leftDragged && Math.hypot(event.x() - this.leftPressX, event.y() - this.leftPressY) >= DRAG_THRESHOLD_PX) {
                this.leftDragged = true;
                this.isOrbiting = true;
            }
            if (this.leftDragged) {
                this.viewport3D.orbitBy(dragX, dragY);
                return true;
            }
            return true;
        }
        if (this.isOrbiting) {
            this.viewport3D.orbitBy(dragX, dragY);
            return true;
        }
        if (this.isPainting3D && isEditingCustom()) {
            int[] pick = this.viewport3D.pickActiveSliceCell(
                    event.x(), event.y(), this.vpX, this.vpY, this.vpW, this.vpH, this.selectedLayer, this.gridCells
            );
            if (pick != null) {
                int r = pick[0], u = pick[1], f = pick[2];
                if ((r != this.lastPaintedR || u != this.lastPaintedU) && !(r == 0 && u == 0 && f == 0)) {
                    this.lastPaintedR = r;
                    this.lastPaintedU = u;
                    if (this.gridCells[f][3 - u][r + 3] != this.paintAddMode) {
                        this.gridCells[f][3 - u][r + 3] = this.paintAddMode;
                        commitGridToCustomPattern();
                    }
                }
            }
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.isRightMouse() && this.rightPressedInVp) {
            boolean wasClick = !this.rightDragged;
            double px = this.rightPressX;
            double py = this.rightPressY;
            this.rightPressedInVp = false;
            this.rightDragged = false;
            this.isOrbiting = false;
            if (wasClick && isEditingCustom() && this.build3DMode) {
                int[] pick = this.viewport3D.pickVoxelFace3D(px, py, this.vpX, this.vpY, this.vpW, this.vpH, this.gridCells);
                if (pick != null) {
                    if (pick[9] == 1) {
                        int pr = pick[6], pu = pick[7], pf = pick[8];
                        pushUndoSnapshot();
                        this.gridCells[pf][3 - pu][pr + 3] = true;
                        commitGridToCustomPattern();
                        if (this.minecraft != null) {
                            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.42F, 0.24F));
                        }
                    } else {
                        showToast("Outside 7x7x8 build bounds (D1..D8)!", 0xFFFF8866);
                    }
                }
                return true;
            }
        }
        if (event.isLeftMouse() && this.leftPressedInVp) {
            boolean wasClick = !this.leftDragged;
            double px = this.leftPressX;
            double py = this.leftPressY;
            this.leftPressedInVp = false;
            this.leftDragged = false;
            this.isOrbiting = false;
            if (wasClick && isEditingCustom() && this.build3DMode) {
                int[] pick = this.viewport3D.pickVoxelFace3D(px, py, this.vpX, this.vpY, this.vpW, this.vpH, this.gridCells);
                if (pick != null) {
                    int hr = pick[0], hu = pick[1], hf = pick[2];
                    if (hr == 0 && hu == 0 && hf == 0) {
                        showToast("Origin block (gold) is always mined!", 0xFFFFDD66);
                    } else {
                        pushUndoSnapshot();
                        this.gridCells[hf][3 - hu][hr + 3] = false;
                        commitGridToCustomPattern();
                        if (this.minecraft != null) {
                            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.80F, 0.24F));
                        }
                    }
                }
                return true;
            }
        }
        this.isOrbiting = false;
        this.isPainting3D = false;
        this.rightPressedInVp = false;
        this.rightDragged = false;
        this.leftPressedInVp = false;
        this.leftDragged = false;
        this.lastPaintedR = Integer.MIN_VALUE;
        this.lastPaintedU = Integer.MIN_VALUE;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isInsideList(mouseX, mouseY)) {
            this.listScroll -= (int) Math.round(scrollY * 18.0);
            clampListScroll();
            return true;
        }
        if (isInsideViewport(mouseX, mouseY)) {
            this.viewport3D.zoomBy(scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX();
        int mouseY = g.mouseY();
        VeinMinerConfig cfg = VeinMinerConfig.get();

        // Soft full-screen backdrop
        g.fill(0, 0, this.width, this.height, 0xA8070B12);

        // Header title on left
        g.text(this.font, TITLE_TEXT, 10, 10, 0xFFEAF6FF, true);

        // --- 1. Left Shape Sidebar Frame + Scissored Card List ---
        g.fill(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH, 0xCC0D1420);
        g.outline(this.listX, this.listY, this.listW, this.listH, 0xFF283B52);

        g.enableScissor(this.listX + 1, this.listY + 1, this.listX + this.listW - 1, this.listY + this.listH - 1);
        int cardY = this.listY + 2 - this.listScroll;
        for (int i = 0; i < this.cards.size(); i++) {
            ShapeCard card = this.cards.get(i);
            if (cardY + CARD_HEIGHT >= this.listY && cardY <= this.listY + this.listH) {
                boolean selected = card.id.equals(cfg.activeMiningShape);
                boolean hovered = isInsideList(mouseX, mouseY)
                        && mouseY >= cardY && mouseY < cardY + CARD_HEIGHT;

                int bg = selected ? 0xDD173852 : (hovered ? 0xAA1A2738 : 0x66111B29);
                g.fill(this.listX + 2, cardY, this.listX + this.listW - 2, cardY + CARD_HEIGHT, bg);
                if (selected) {
                    g.outline(this.listX + 2, cardY, this.listW - 4, CARD_HEIGHT, card.accentColor);
                }
                // Crisp left accent bar
                g.fill(this.listX + 2, cardY + 2, this.listX + 5, cardY + CARD_HEIGHT - 2, card.accentColor);

                // Badge on right
                int badgeW = this.font.width(card.badge);
                int badgeX = this.listX + this.listW - badgeW - 6;
                g.text(this.font, card.badge, badgeX, cardY + 7, selected ? card.accentColor : 0xFF8AA2BC, false);

                // Shape name cleanly trimmed so it NEVER collides with badge
                int maxNameW = Math.max(24, badgeX - (this.listX + 10) - 4);
                String trimmedName = this.font.plainSubstrByWidth(card.name, maxNameW);
                g.text(this.font, trimmedName, this.listX + 9, cardY + 7, selected ? 0xFFFFFFFF : 0xFFD0DCE8, false);
            }
            cardY += CARD_HEIGHT + CARD_GAP;
        }
        g.disableScissor();

        // --- 2. Center Interactive 3D Viewport ---
        g.fillGradient(this.vpX, this.vpY, this.vpX + this.vpW, this.vpY + this.vpH, 0xD80A111C, 0xD8111D2D);
        g.outline(this.vpX, this.vpY, this.vpW, this.vpH, isEditingCustom() ? 0xFF38E4FF : 0xFF3B5A7A);

        boolean customMode = isEditingCustom();
        if (customMode && this.build3DMode) {
            this.hoveredCell = null;
            this.hoveredFacePick = (this.rightDragged || this.leftDragged || this.isOrbiting)
                    ? null
                    : this.viewport3D.pickVoxelFace3D(mouseX, mouseY, this.vpX, this.vpY, this.vpW, this.vpH, this.gridCells);
            this.viewport3D.renderCustomBuild3DScene(g, this.vpX, this.vpY, this.vpW, this.vpH, this.gridCells, this.hoveredFacePick);
        } else if (customMode) {
            this.hoveredFacePick = null;
            this.hoveredCell = this.viewport3D.pickActiveSliceCell(
                    mouseX, mouseY, this.vpX, this.vpY, this.vpW, this.vpH, this.selectedLayer, this.gridCells
            );
            this.viewport3D.renderCustomScene(g, this.vpX, this.vpY, this.vpW, this.vpH, this.gridCells, this.selectedLayer, this.hoveredCell);
        } else {
            this.hoveredCell = null;
            this.hoveredFacePick = null;
            this.viewport3D.renderBuiltInScene(g, this.vpX, this.vpY, this.vpW, this.vpH, this.cachedBuiltInOffsets);
        }

        // Top-left floating viewport badge (always clear, never overlaps any button!)
        String activeName = MiningShape.getDisplayName(cfg, cfg.activeMiningShape);
        int blkCount = MiningShape.countShapeBlocks(cfg, cfg.activeMiningShape, cfg.shapedTunnelDepth);
        String vpHeader = customMode
                ? (this.build3DMode
                        ? (activeName + " · 3D Build · " + blkCount + " blk")
                        : (activeName + " · Slice D" + (this.selectedLayer + 1) + " · " + blkCount + " blk"))
                : (activeName + " · " + (MiningShape.isShapeless(cfg.activeMiningShape) ? "Connected Vein"
                        : (MiningShape.isPlaneFloodShape(cfg.activeMiningShape) ? "2D Flood" : blkCount + " blk")));
        String trimmedVpHeader = this.font.plainSubstrByWidth(vpHeader, this.vpW - 14);
        g.fill(this.vpX + 4, this.vpY + 4, this.vpX + 10 + this.font.width(trimmedVpHeader), this.vpY + 16, 0xB0070D15);
        g.text(this.font, trimmedVpHeader, this.vpX + 7, this.vpY + 6, customMode ? 0xFF5CEBFF : 0xFFFFD866, false);

        // Top-right mini axis legend matching the 3D compass gizmo (only when viewport is wide enough)
        if (this.vpW >= 220) {
            int axX = this.vpX + this.vpW - 88;
            int axY = this.vpY + 6;
            g.fill(axX - 4, this.vpY + 4, this.vpX + this.vpW - 4, this.vpY + 16, 0xB0070D15);
            g.text(this.font, "X", axX, axY, 0xFFFF6670, false);
            g.text(this.font, "R", axX + 7, axY, 0xFFAAB8C8, false);
            g.text(this.font, "Y", axX + 26, axY, 0xFF66EE88, false);
            g.text(this.font, "U", axX + 33, axY, 0xFFAAB8C8, false);
            g.text(this.font, "Z", axX + 52, axY, 0xFF55CCFF, false);
            g.text(this.font, "Fwd", axX + 59, axY, 0xFFAAB8C8, false);
        }

        // Hover coordinate chip in bottom-left of 3D viewport while editing
        if (customMode && this.build3DMode && this.hoveredFacePick != null) {
            boolean isOrigin = this.hoveredFacePick[0] == 0 && this.hoveredFacePick[1] == 0 && this.hoveredFacePick[2] == 0;
            String placePart = this.hoveredFacePick[9] == 1
                    ? ("R-Click: Place (" + this.hoveredFacePick[6] + "," + this.hoveredFacePick[7] + ",D" + (this.hoveredFacePick[8] + 1) + ")")
                    : "Out of 7x7x8 bounds";
            String breakPart = isOrigin ? "Origin (locked)" : "L-Click: Break";
            String coordTxt = placePart + " · " + breakPart;
            coordTxt = this.font.plainSubstrByWidth(coordTxt, this.vpW - 16);
            int cw = this.font.width(coordTxt) + 8;
            g.fill(this.vpX + 4, this.vpY + this.vpH - 16, this.vpX + 4 + cw, this.vpY + this.vpH - 4, 0xC008101A);
            g.text(this.font, coordTxt, this.vpX + 8, this.vpY + this.vpH - 14,
                    this.hoveredFacePick[9] == 1 ? 0xFF77FFAA : 0xFFFF9977, false);
        } else if (customMode && this.hoveredCell != null) {
            String action = (this.hoveredCell[0] == 0 && this.hoveredCell[1] == 0 && this.hoveredCell[2] == 0)
                    ? "Origin (locked)"
                    : (this.hoveredCell[3] == 1 ? "Click: Erase" : "Click: Place");
            String coordTxt = "(" + this.hoveredCell[0] + "," + this.hoveredCell[1] + ",D" + (this.hoveredCell[2] + 1) + ") " + action;
            int cw = this.font.width(coordTxt) + 8;
            g.fill(this.vpX + 4, this.vpY + this.vpH - 16, this.vpX + 4 + cw, this.vpY + this.vpH - 4, 0xC008101A);
            g.text(this.font, coordTxt, this.vpX + 8, this.vpY + this.vpH - 14,
                    this.hoveredCell[3] == 1 ? 0xFFFF8899 : 0xFF77FFAA, false);
        }

        // Transient feedback toast cleanly centered at bottom of viewport
        if (System.currentTimeMillis() < this.toastUntilMs && !this.toastMessage.isEmpty()) {
            String t = this.font.plainSubstrByWidth(this.toastMessage, this.vpW - 16);
            int tw = this.font.width(t) + 12;
            int tx = this.vpX + (this.vpW - tw) / 2;
            int ty = this.vpY + this.vpH - 32;
            g.fill(tx, ty, tx + tw, ty + 14, 0xDC08101A);
            g.outline(tx, ty, tw, 14, this.toastColor);
            g.centeredText(this.font, t, this.vpX + this.vpW / 2, ty + 3, this.toastColor);
        }

        // --- 3. Right Context Inspector Panel ---
        g.fill(this.inspX, this.inspY, this.inspX + this.inspW, this.inspY + this.inspH, 0xCC0D1420);
        g.outline(this.inspX, this.inspY, this.inspW, this.inspH, 0xFF283B52);

        int ix = this.inspX + 6;
        int iw = this.inspW - 12;
        if (customMode) {
            VeinMinerConfig.CustomPattern custom = getActiveCustom();
            g.text(this.font, "CUSTOM 3D PATTERN", ix, this.inspY + 6, 0xFF7B9CFF, false);
            if (this.build3DMode) {
                g.text(this.font, "R-Click Face: Place", ix, this.inspY + 59, 0xFF77FFAA, false);
                g.text(this.font, "L-Click Block: Break", ix, this.inspY + 71, 0xFFFF8899, false);
                g.text(this.font, "Drag: Orbit · Scroll: Zoom", ix, this.inspY + 83, 0xFFAAC2D8, false);
            } else {
                g.text(this.font, "Active Depth Slice:", ix, this.inspY + 56, 0xFFAAC2D8, false);
            }
            int repY = this.inspY + 104;
            String repTxt = "Repeat: x" + (custom != null ? custom.repeatDepth : 1);
            g.centeredText(this.font, repTxt, this.inspX + this.inspW / 2, repY + 4, 0xFFEAF6FF);
        } else {
            MiningShape.BuiltInInfo info = MiningShape.getBuiltIn(cfg.activeMiningShape);
            g.text(this.font, "BUILT-IN PRESET", ix, this.inspY + 6, 0xFFFFCC33, false);
            String nameTrim = this.font.plainSubstrByWidth(activeName, iw);
            g.text(this.font, nameTrim, ix, this.inspY + 18, 0xFFFFFFFF, true);
            if (info != null) {
                g.textWithWordWrap(this.font, Component.literal(info.subtitle()), ix, this.inspY + 32, iw, 0xFFAABED4, false);
                if (info.usesTunnelDepth()) {
                    g.centeredText(this.font, "Depth: " + cfg.shapedTunnelDepth, this.inspX + this.inspW / 2, this.inspY + 77, 0xFF5CEBFF);
                }
            }
            // Legend cleanly at bottom of built-in inspector
            int legY = this.inspY + this.inspH - 36;
            if (legY > this.inspY + 124) {
                g.fill(ix, legY + 1, ix + 7, legY + 8, 0xFFFFC832);
                g.text(this.font, "Origin Block", ix + 11, legY + 1, 0xFFD8E4F0, false);
                g.fill(ix, legY + 13, ix + 7, legY + 20, 0xFF3CE3B8);
                g.text(this.font, "Mined Volume", ix + 11, legY + 13, 0xFFD8E4F0, false);
            }
        }

        // --- 4. Footer Controls Hint ---
        String hint = customMode
                ? (this.build3DMode
                        ? "R-Click Face: Place · L-Click: Break · Drag: Orbit · Scroll: Zoom"
                        : "L-Click/Drag: Paint Slice · R-Drag: Orbit · Scroll: Zoom")
                : "R-Drag: Orbit 3D · Scroll: Zoom · Click any shape on left";
        int maxHintW = Math.max(40, this.width - 120);
        g.text(this.font, this.font.plainSubstrByWidth(hint, maxHintW), 10, this.height - 17, 0xFF8CA4BE, false);

        // Render all interactive widgets cleanly on top
        super.extractRenderState(g);
    }
}
