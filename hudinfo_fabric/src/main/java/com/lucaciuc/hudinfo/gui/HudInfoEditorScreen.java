package com.lucaciuc.hudinfo.gui;

import com.lucaciuc.hudinfo.HudInfoRenderer;
import com.lucaciuc.hudinfo.HudInfoRenderer.ElementBox;
import com.lucaciuc.hudinfo.config.HudInfoConfig;
import com.lucaciuc.hudinfo.config.HudInfoConfig.ElementConfig;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class HudInfoEditorScreen extends Screen {
    private static final int SNAP_MARGIN = 4;
    private static final int SNAP_THRESHOLD = 5;

    private final Screen parent;
    private final HudInfoConfig snapshot;

    private String selectedId;
    private String draggingId = null;
    private double dragGrabOffsetX = 0.0;
    private double dragGrabOffsetY = 0.0;

    private Integer activeGuideX = null;
    private Integer activeGuideY = null;

    private List<ElementBox> lastBoxes = List.of();
    private final List<AbstractWidget> dockWidgets = new ArrayList<>();

    private int dockX;
    private int dockY;
    private int dockW;
    private int dockH;

    public HudInfoEditorScreen(Screen parent) {
        super(Component.literal("HUD Info Layout Editor"));
        this.parent = parent;
        HudInfoConfig cfg = HudInfoConfig.get();
        this.snapshot = cfg.copy();
        this.selectedId = cfg.separateElements ? HudInfoRenderer.ID_FPS : HudInfoRenderer.ID_GROUPED;
    }

    private ElementConfig selectedConfig() {
        HudInfoConfig cfg = HudInfoConfig.get();
        if (!cfg.separateElements) {
            this.selectedId = HudInfoRenderer.ID_GROUPED;
            return cfg.grouped;
        }
        if (HudInfoRenderer.ID_COORDS.equals(this.selectedId)) {
            return cfg.coords;
        }
        this.selectedId = HudInfoRenderer.ID_FPS;
        return cfg.fps;
    }

    @Override
    protected void init() {
        super.init();
        this.clearWidgets();
        this.dockWidgets.clear();

        HudInfoConfig cfg = HudInfoConfig.get();
        ElementConfig sel = selectedConfig();

        int gap = 4;
        int rowH = 20;
        this.dockW = Math.min(392, this.width - 12);
        this.dockH = 104;
        this.dockX = (this.width - this.dockW) / 2;
        this.dockY = cfg.dockTop ? 6 : (this.height - this.dockH - 6);

        int innerX = this.dockX + 6;
        int innerW = this.dockW - 12;
        int y1 = this.dockY + 14;
        int y2 = y1 + rowH + 3;
        int y3 = y2 + rowH + 3;
        int y4 = y3 + rowH + 3;

        // Row 1: Mode | Element Tabs | Snap | Dock
        if (!cfg.separateElements) {
            int wMode = 112;
            int wSnap = 72;
            int wDock = 72;
            int wSel = Math.max(60, innerW - wMode - wSnap - wDock - gap * 3);

            addDockWidget(Button.builder(Component.literal("Mode: Grouped"), b -> {
                cfg.separateElements = true;
                this.selectedId = HudInfoRenderer.ID_FPS;
                cfg.save();
                rebuildWidgets();
            }).bounds(innerX, y1, wMode, rowH)
                    .tooltip(Tooltip.create(Component.literal("Split FPS and XYZ into independent draggable elements.")))
                    .build());

            addDockWidget(Button.builder(Component.literal("Editing: HUD Panel").withStyle(ChatFormatting.AQUA), b -> {
            }).bounds(innerX + wMode + gap, y1, wSel, rowH).build());

            addDockWidget(Button.builder(snapLabel(cfg), b -> {
                cfg.snapToGuides = !cfg.snapToGuides;
                cfg.save();
                b.setMessage(snapLabel(cfg));
            }).bounds(innerX + wMode + gap + wSel + gap, y1, wSnap, rowH)
                    .tooltip(Tooltip.create(Component.literal("Snap to edges, centerlines, and other elements (hold Alt to bypass).")))
                    .build());

            addDockWidget(Button.builder(Component.literal(cfg.dockTop ? "Bar: Top" : "Bar: Bottom"), b -> {
                cfg.dockTop = !cfg.dockTop;
                cfg.save();
                rebuildWidgets();
            }).bounds(innerX + wMode + gap + wSel + gap + wSnap + gap, y1, wDock, rowH).build());
        } else {
            int wMode = 104;
            int wSnap = 68;
            int wDock = 68;
            int rem = Math.max(80, innerW - wMode - wSnap - wDock - gap * 4);
            int wFps = rem / 2;
            int wCoords = rem - wFps;

            addDockWidget(Button.builder(Component.literal("Mode: Separate"), b -> {
                cfg.separateElements = false;
                this.selectedId = HudInfoRenderer.ID_GROUPED;
                cfg.save();
                rebuildWidgets();
            }).bounds(innerX, y1, wMode, rowH)
                    .tooltip(Tooltip.create(Component.literal("Combine FPS and XYZ back into one unified panel.")))
                    .build());

            boolean fpsSel = HudInfoRenderer.ID_FPS.equals(this.selectedId);
            addDockWidget(Button.builder(
                    Component.literal(fpsSel ? "> FPS <" : "FPS").withStyle(fpsSel ? ChatFormatting.AQUA : ChatFormatting.WHITE),
                    b -> {
                        this.selectedId = HudInfoRenderer.ID_FPS;
                        rebuildWidgets();
                    }).bounds(innerX + wMode + gap, y1, wFps, rowH).build());

            boolean coordsSel = HudInfoRenderer.ID_COORDS.equals(this.selectedId);
            addDockWidget(Button.builder(
                    Component.literal(coordsSel ? "> XYZ <" : "XYZ").withStyle(coordsSel ? ChatFormatting.AQUA : ChatFormatting.WHITE),
                    b -> {
                        this.selectedId = HudInfoRenderer.ID_COORDS;
                        rebuildWidgets();
                    }).bounds(innerX + wMode + gap + wFps + gap, y1, wCoords, rowH).build());

            addDockWidget(Button.builder(snapLabel(cfg), b -> {
                cfg.snapToGuides = !cfg.snapToGuides;
                cfg.save();
                b.setMessage(snapLabel(cfg));
            }).bounds(innerX + wMode + gap + wFps + gap + wCoords + gap, y1, wSnap, rowH)
                    .tooltip(Tooltip.create(Component.literal("Snap to edges, centerlines, and other elements (hold Alt to bypass).")))
                    .build());

            addDockWidget(Button.builder(Component.literal(cfg.dockTop ? "Bar: Top" : "Bar: Bottom"), b -> {
                cfg.dockTop = !cfg.dockTop;
                cfg.save();
                rebuildWidgets();
            }).bounds(innerX + wMode + gap + wFps + gap + wCoords + gap + wSnap + gap, y1, wDock, rowH).build());
        }

        // Row 2: Visibility / Layout / Coords format / Order / Alignment
        if (!cfg.separateElements) {
            int wFpsT = 56;
            int wXyzT = 56;
            int wOrient = 76;
            int wOrder = 78;
            int wFmt = Math.max(70, innerW - wFpsT - wXyzT - wOrient - wOrder - gap * 4);

            addDockWidget(Button.builder(toggleLabel("FPS", cfg.fps.enabled), b -> {
                cfg.fps.enabled = !cfg.fps.enabled;
                cfg.save();
                b.setMessage(toggleLabel("FPS", cfg.fps.enabled));
            }).bounds(innerX, y2, wFpsT, rowH).build());

            addDockWidget(Button.builder(toggleLabel("XYZ", cfg.coords.enabled), b -> {
                cfg.coords.enabled = !cfg.coords.enabled;
                cfg.save();
                b.setMessage(toggleLabel("XYZ", cfg.coords.enabled));
            }).bounds(innerX + wFpsT + gap, y2, wXyzT, rowH).build());

            addDockWidget(Button.builder(Component.literal(cfg.groupOrientation.label), b -> {
                cfg.groupOrientation = cfg.groupOrientation.next();
                cfg.save();
                b.setMessage(Component.literal(cfg.groupOrientation.label));
            }).bounds(innerX + wFpsT + gap + wXyzT + gap, y2, wOrient, rowH)
                    .tooltip(Tooltip.create(Component.literal("Vertical stack or Horizontal single-line bar.")))
                    .build());

            addDockWidget(Button.builder(Component.literal(cfg.groupOrder.label), b -> {
                cfg.groupOrder = cfg.groupOrder.next();
                cfg.save();
                b.setMessage(Component.literal(cfg.groupOrder.label));
            }).bounds(innerX + wFpsT + gap + wXyzT + gap + wOrient + gap, y2, wOrder, rowH).build());

            addDockWidget(Button.builder(Component.literal(cfg.coordsFormat.label), b -> {
                cfg.coordsFormat = cfg.coordsFormat.next();
                cfg.save();
                b.setMessage(Component.literal(cfg.coordsFormat.label));
            }).bounds(innerX + wFpsT + gap + wXyzT + gap + wOrient + gap + wOrder + gap, y2, wFmt, rowH).build());
        } else {
            boolean isCoords = HudInfoRenderer.ID_COORDS.equals(this.selectedId);
            int wVis = 78;
            int wAlign = 82;
            int wShadow = 74;
            int wExtra = Math.max(70, innerW - wVis - wAlign - wShadow - gap * 3);

            addDockWidget(Button.builder(toggleLabel("Visible", sel.enabled), b -> {
                sel.enabled = !sel.enabled;
                cfg.save();
                b.setMessage(toggleLabel("Visible", sel.enabled));
            }).bounds(innerX, y2, wVis, rowH).build());

            addDockWidget(Button.builder(Component.literal("Align: " + sel.textAlign.label), b -> {
                sel.textAlign = sel.textAlign.next();
                cfg.save();
                b.setMessage(Component.literal("Align: " + sel.textAlign.label));
            }).bounds(innerX + wVis + gap, y2, wAlign, rowH).build());

            addDockWidget(Button.builder(toggleLabel("Shadow", sel.textShadow), b -> {
                sel.textShadow = !sel.textShadow;
                cfg.save();
                b.setMessage(toggleLabel("Shadow", sel.textShadow));
            }).bounds(innerX + wVis + gap + wAlign + gap, y2, wShadow, rowH).build());

            if (isCoords) {
                addDockWidget(Button.builder(Component.literal(cfg.coordsFormat.label), b -> {
                    cfg.coordsFormat = cfg.coordsFormat.next();
                    cfg.save();
                    b.setMessage(Component.literal(cfg.coordsFormat.label));
                }).bounds(innerX + wVis + gap + wAlign + gap + wShadow + gap, y2, wExtra, rowH).build());
            } else {
                addDockWidget(Button.builder(Component.literal("Reset FPS"), b -> {
                    cfg.resetElement(HudInfoRenderer.ID_FPS);
                    cfg.save();
                    rebuildWidgets();
                }).bounds(innerX + wVis + gap + wAlign + gap + wShadow + gap, y2, wExtra, rowH).build());
            }
        }

        // Row 3: Scale Slider | BG Opacity Slider | Align/Shadow/Color
        int wScale = 104;
        int wBg = 104;
        int wTail1 = (innerW - wScale - wBg - gap * 3) / 2;
        int wTail2 = innerW - wScale - wBg - wTail1 - gap * 3;

        addDockWidget(new ScaleSlider(innerX, y3, wScale, rowH, sel));
        addDockWidget(new OpacitySlider(innerX + wScale + gap, y3, wBg, rowH, sel));

        if (!cfg.separateElements) {
            addDockWidget(Button.builder(Component.literal("Align: " + sel.textAlign.label), b -> {
                sel.textAlign = sel.textAlign.next();
                cfg.save();
                b.setMessage(Component.literal("Align: " + sel.textAlign.label));
            }).bounds(innerX + wScale + gap + wBg + gap, y3, wTail1, rowH).build());

            addDockWidget(Button.builder(Component.literal("Color: " + sel.colorName()), b -> {
                sel.cycleColor();
                cfg.save();
                b.setMessage(Component.literal("Color: " + sel.colorName()));
            }).bounds(innerX + wScale + gap + wBg + gap + wTail1 + gap, y3, wTail2, rowH).build());
        } else {
            addDockWidget(Button.builder(toggleLabel("BG", sel.showBackground), b -> {
                sel.showBackground = !sel.showBackground;
                if (sel.showBackground && sel.backgroundOpacity <= 0.005f) {
                    sel.backgroundOpacity = 0.565f;
                }
                cfg.save();
                rebuildWidgets();
            }).bounds(innerX + wScale + gap + wBg + gap, y3, wTail1, rowH).build());

            addDockWidget(Button.builder(Component.literal("Color: " + sel.colorName()), b -> {
                sel.cycleColor();
                cfg.save();
                b.setMessage(Component.literal("Color: " + sel.colorName()));
            }).bounds(innerX + wScale + gap + wBg + gap + wTail1 + gap, y3, wTail2, rowH).build());
        }

        // Row 4: Quick Corners (TL, TR, BL, BR) | Shadow (grouped) / Reset | Cancel | Done
        int wCorner = 28;
        int cx = innerX;
        addDockWidget(Button.builder(Component.literal("TL"), b -> {
            cfg.applyCornerPreset(this.selectedId, 0.0f, 0.0f);
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wCorner, rowH).tooltip(Tooltip.create(Component.literal("Snap selected to Top-Left"))).build());
        cx += wCorner + 2;

        addDockWidget(Button.builder(Component.literal("TR"), b -> {
            cfg.applyCornerPreset(this.selectedId, 1.0f, 0.0f);
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wCorner, rowH).tooltip(Tooltip.create(Component.literal("Snap selected to Top-Right"))).build());
        cx += wCorner + 2;

        addDockWidget(Button.builder(Component.literal("BL"), b -> {
            cfg.applyCornerPreset(this.selectedId, 0.0f, 1.0f);
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wCorner, rowH).tooltip(Tooltip.create(Component.literal("Snap selected to Bottom-Left"))).build());
        cx += wCorner + 2;

        addDockWidget(Button.builder(Component.literal("BR"), b -> {
            cfg.applyCornerPreset(this.selectedId, 1.0f, 1.0f);
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wCorner, rowH).tooltip(Tooltip.create(Component.literal("Snap selected to Bottom-Right"))).build());
        cx += wCorner + gap;

        int remaining = innerX + innerW - cx;
        int wReset = 56;
        int wCancel = 56;
        int wExtraBtn = !cfg.separateElements ? 66 : 0;
        int gaps = !cfg.separateElements ? gap * 3 : gap * 2;
        int wDone = Math.max(54, remaining - wReset - wCancel - wExtraBtn - gaps);

        if (!cfg.separateElements) {
            addDockWidget(Button.builder(toggleLabel("Shad", sel.textShadow), b -> {
                sel.textShadow = !sel.textShadow;
                cfg.save();
                b.setMessage(toggleLabel("Shad", sel.textShadow));
            }).bounds(cx, y4, wExtraBtn, rowH)
                    .tooltip(Tooltip.create(Component.literal("Toggle text drop shadow.")))
                    .build());
            cx += wExtraBtn + gap;
        }

        addDockWidget(Button.builder(Component.literal("Reset"), b -> {
            cfg.resetDefaults();
            this.selectedId = HudInfoRenderer.ID_GROUPED;
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wReset, rowH)
                .tooltip(Tooltip.create(Component.literal("Reset all HUD Info positions and styles to default.")))
                .build());
        cx += wReset + gap;

        addDockWidget(Button.builder(Component.literal("Cancel"), b -> {
            cfg.copyFrom(this.snapshot);
            cfg.save();
            closeToParent();
        }).bounds(cx, y4, wCancel, rowH).build());
        cx += wCancel + gap;

        addDockWidget(Button.builder(Component.literal("Done").withStyle(ChatFormatting.GREEN), b -> {
            cfg.save();
            closeToParent();
        }).bounds(cx, y4, wDone, rowH).build());
    }

    private <T extends AbstractWidget> void addDockWidget(T widget) {
        this.dockWidgets.add(widget);
        this.addRenderableWidget(widget);
    }

    private void setDockVisible(boolean visible) {
        for (AbstractWidget w : this.dockWidgets) {
            w.setVisible(visible);
            w.active = visible;
        }
    }

    private static Component snapLabel(HudInfoConfig cfg) {
        return toggleLabel("Snap", cfg.snapToGuides);
    }

    private static Component toggleLabel(String name, boolean on) {
        return Component.literal(name + ": ").append(
                Component.literal(on ? "ON" : "OFF").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED)
        );
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        if (this.minecraft != null && this.minecraft.level == null) {
            this.extractPanorama(g);
            g.fill(0, 0, this.width, this.height, 0x55000000);
            drawMockHotbar(g);
        } else {
            g.fill(0, 0, this.width, this.height, 0x26000000);
        }
    }

    private void drawMockHotbar(GuiGraphicsExtractor g) {
        int hotbarW = 182;
        int hotbarH = 22;
        int hx = (this.width - hotbarW) / 2;
        int hy = this.height - hotbarH;
        g.fill(hx, hy, hx + hotbarW, hy + hotbarH, 0x66111111);
        g.outline(hx, hy, hotbarW, hotbarH, 0x88AAAAAA);
        g.centeredText(this.font, "Hotbar Preview", this.width / 2, hy + 7, 0x99CCCCCC);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        HudInfoConfig cfg = HudInfoConfig.get();
        boolean dragging = this.draggingId != null;

        // Draw magnetic snap guide lines while dragging
        if (dragging) {
            if (this.activeGuideX != null) {
                g.verticalLine(this.activeGuideX, 0, this.height, 0xCC55FFFF);
            }
            if (this.activeGuideY != null) {
                g.horizontalLine(0, this.width, this.activeGuideY, 0xCC55FFFF);
            }
        }

        // Render live HUD elements
        this.lastBoxes = HudInfoRenderer.render(g, this.minecraft, cfg, this.width, this.height, true);

        int mx = g.mouseX();
        int my = g.mouseY();
        boolean overDock = !dragging && isInsideDock(mx, my);

        ElementBox draggedBox = null;
        for (ElementBox box : this.lastBoxes) {
            boolean isSelected = box.id().equals(this.selectedId);
            boolean isDragged = box.id().equals(this.draggingId);
            boolean isHovered = !overDock && box.contains(mx, my);
            if (isDragged) {
                draggedBox = box;
            }

            int outlineColor;
            if (isDragged) {
                outlineColor = 0xFF55FF55;
            } else if (isSelected) {
                outlineColor = 0xFF55FFFF;
            } else if (isHovered) {
                outlineColor = 0xFFFFFF55;
            } else {
                outlineColor = 0x88CCCCCC;
            }
            g.outline(box.x() - 1, box.y() - 1, box.width() + 2, box.height() + 2, outlineColor);

            if (isSelected || isHovered || isDragged) {
                String tag = box.displayName() + " (" + box.x() + ", " + box.y() + ")";
                int tagW = this.font.width(tag);
                int tagX = Math.clamp(box.x(), 2, Math.max(2, this.width - tagW - 4));
                int tagY = box.y() >= 14 ? box.y() - 12 : box.y() + box.height() + 3;
                g.fill(tagX - 2, tagY - 1, tagX + tagW + 2, tagY + 10, 0xCC0D1117);
                g.text(this.font, tag, tagX, tagY, isDragged ? 0xFF55FF55 : 0xFF55FFFF, false);
            }
        }

        if (!dragging) {
            // Draw dock panel backdrop
            g.fill(this.dockX, this.dockY, this.dockX + this.dockW, this.dockY + this.dockH, 0xD810141C);
            g.outline(this.dockX, this.dockY, this.dockW, this.dockH, 0xFF3E4C66);
            String header = "HUD Info Layout — Drag elements freely | Arrows: Nudge (Shift=10px) | Alt: Free";
            g.centeredText(this.font, header, this.dockX + this.dockW / 2, this.dockY + 4, 0xFFD0DCEB);
            super.extractRenderState(g);
        } else if (draggedBox != null) {
            String hint = "Dragging " + draggedBox.displayName() + " (" + draggedBox.x() + ", " + draggedBox.y() + ") — Release to drop | Alt = no snap";
            int hw = this.font.width(hint) + 10;
            int hx = (this.width - hw) / 2;
            int hy = my < this.height / 2 ? this.height - 20 : 6;
            g.fill(hx, hy, hx + hw, hy + 14, 0xCC0D1117);
            g.outline(hx, hy, hw, 14, 0xFF55FF55);
            g.centeredText(this.font, hint, this.width / 2, hy + 3, 0xFF55FF55);
        }
    }

    private boolean isInsideDock(double mx, double my) {
        return mx >= this.dockX && mx <= this.dockX + this.dockW
                && my >= this.dockY && my <= this.dockY + this.dockH;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (this.draggingId == null && isInsideDock(event.x(), event.y())) {
            if (super.mouseClicked(event, doubleClick)) {
                return true;
            }
            return true;
        }

        // Hit-test HUD elements (topmost first)
        for (int i = this.lastBoxes.size() - 1; i >= 0; i--) {
            ElementBox box = this.lastBoxes.get(i);
            if (box.contains(event.x(), event.y())) {
                boolean changedSelection = !box.id().equals(this.selectedId);
                this.selectedId = box.id();
                this.clearFocus();
                if (changedSelection) {
                    rebuildWidgets();
                }
                if (event.isLeftMouse()) {
                    this.draggingId = box.id();
                    this.dragGrabOffsetX = event.x() - box.x();
                    this.dragGrabOffsetY = event.y() - box.y();
                    setDockVisible(false);
                }
                return true;
            }
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (this.draggingId != null && event.isLeftMouse()) {
            ElementBox box = findBox(this.draggingId);
            if (box != null) {
                int rawX = (int) Math.round(event.x() - this.dragGrabOffsetX);
                int rawY = (int) Math.round(event.y() - this.dragGrabOffsetY);
                rawX = Math.clamp(rawX, 0, Math.max(0, this.width - box.width()));
                rawY = Math.clamp(rawY, 0, Math.max(0, this.height - box.height()));

                HudInfoConfig cfg = HudInfoConfig.get();
                this.activeGuideX = null;
                this.activeGuideY = null;

                if (cfg.snapToGuides && !event.hasAltDown()) {
                    int[] snapped = applyMagneticSnap(rawX, rawY, box);
                    rawX = snapped[0];
                    rawY = snapped[1];
                }

                box.config().setFromScreenPos(rawX, rawY, box.width(), box.height(), this.width, this.height);
                return true;
            }
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.draggingId != null && event.isLeftMouse()) {
            this.draggingId = null;
            this.activeGuideX = null;
            this.activeGuideY = null;
            setDockVisible(true);
            HudInfoConfig.get().save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            if (this.draggingId != null) {
                this.draggingId = null;
                this.activeGuideX = null;
                this.activeGuideY = null;
                setDockVisible(true);
                return true;
            }
            HudInfoConfig.get().save();
            closeToParent();
            return true;
        }

        HudInfoConfig cfg = HudInfoConfig.get();
        if (key == InputConstants.KEY_TAB && cfg.separateElements) {
            this.selectedId = HudInfoRenderer.ID_FPS.equals(this.selectedId)
                    ? HudInfoRenderer.ID_COORDS : HudInfoRenderer.ID_FPS;
            this.clearFocus();
            rebuildWidgets();
            return true;
        }

        if (key == InputConstants.KEY_G) {
            cfg.snapToGuides = !cfg.snapToGuides;
            cfg.save();
            rebuildWidgets();
            return true;
        }

        if (key == InputConstants.KEY_R) {
            cfg.resetElement(this.selectedId);
            cfg.save();
            rebuildWidgets();
            return true;
        }

        // Arrow-key pixel nudging (unless a slider is actively focused)
        if (!(this.getFocused() instanceof AbstractSliderButton)) {
            int step = event.hasShiftDown() ? 10 : 1;
            int dx = 0;
            int dy = 0;
            if (key == InputConstants.KEY_LEFT) dx = -step;
            else if (key == InputConstants.KEY_RIGHT) dx = step;
            else if (key == InputConstants.KEY_UP) dy = -step;
            else if (key == InputConstants.KEY_DOWN) dy = step;

            if (dx != 0 || dy != 0) {
                ElementBox box = findBox(this.selectedId);
                if (box != null) {
                    box.config().setFromScreenPos(box.x() + dx, box.y() + dy, box.width(), box.height(), this.width, this.height);
                    cfg.save();
                }
                return true;
            }
        }

        return super.keyPressed(event);
    }

    private ElementBox findBox(String id) {
        for (ElementBox box : this.lastBoxes) {
            if (box.id().equals(id)) {
                return box;
            }
        }
        return null;
    }

    private int[] applyMagneticSnap(int x, int y, ElementBox moving) {
        int bestX = x;
        int bestDistX = SNAP_THRESHOLD + 1;
        Integer guideX = null;

        int bestY = y;
        int bestDistY = SNAP_THRESHOLD + 1;
        Integer guideY = null;

        int w = moving.width();
        int h = moving.height();

        // Screen edges & center X
        int[] screenXTargets = {
                SNAP_MARGIN,
                this.width - SNAP_MARGIN - w,
                (this.width - w) / 2
        };
        int[] screenXGuides = {
                SNAP_MARGIN,
                this.width - SNAP_MARGIN,
                this.width / 2
        };
        for (int i = 0; i < screenXTargets.length; i++) {
            int dist = Math.abs(x - screenXTargets[i]);
            if (dist < bestDistX) {
                bestDistX = dist;
                bestX = screenXTargets[i];
                guideX = screenXGuides[i];
            }
        }

        // Screen edges & center Y
        int[] screenYTargets = {
                SNAP_MARGIN,
                this.height - SNAP_MARGIN - h,
                (this.height - h) / 2
        };
        int[] screenYGuides = {
                SNAP_MARGIN,
                this.height - SNAP_MARGIN,
                this.height / 2
        };
        for (int i = 0; i < screenYTargets.length; i++) {
            int dist = Math.abs(y - screenYTargets[i]);
            if (dist < bestDistY) {
                bestDistY = dist;
                bestY = screenYTargets[i];
                guideY = screenYGuides[i];
            }
        }

        // Align against sibling HUD elements
        for (ElementBox other : this.lastBoxes) {
            if (other.id().equals(moving.id())) continue;

            int[] candX = {
                    other.x(),
                    other.x() + other.width() - w,
                    other.x() + (other.width() - w) / 2,
                    other.x() + other.width() + 4,
                    other.x() - w - 4
            };
            int[] candGX = {
                    other.x(),
                    other.x() + other.width(),
                    other.x() + other.width() / 2,
                    other.x() + other.width() + 4,
                    other.x() - 4
            };
            for (int i = 0; i < candX.length; i++) {
                int dist = Math.abs(x - candX[i]);
                if (dist < bestDistX) {
                    bestDistX = dist;
                    bestX = candX[i];
                    guideX = candGX[i];
                }
            }

            int[] candY = {
                    other.y(),
                    other.y() + other.height() - h,
                    other.y() + (other.height() - h) / 2,
                    other.y() + other.height() + 4,
                    other.y() - h - 4
            };
            int[] candGY = {
                    other.y(),
                    other.y() + other.height(),
                    other.y() + other.height() / 2,
                    other.y() + other.height() + 4,
                    other.y() - 4
            };
            for (int i = 0; i < candY.length; i++) {
                int dist = Math.abs(y - candY[i]);
                if (dist < bestDistY) {
                    bestDistY = dist;
                    bestY = candY[i];
                    guideY = candGY[i];
                }
            }
        }

        this.activeGuideX = guideX;
        this.activeGuideY = guideY;
        return new int[]{
                Math.clamp(bestX, 0, Math.max(0, this.width - w)),
                Math.clamp(bestY, 0, Math.max(0, this.height - h))
        };
    }

    @Override
    public void onClose() {
        HudInfoConfig.get().save();
        closeToParent();
    }

    private void closeToParent() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    private static class ScaleSlider extends AbstractSliderButton {
        private final ElementConfig target;

        ScaleSlider(int x, int y, int width, int height, ElementConfig target) {
            super(x, y, width, height, Component.empty(), (target.scale - 0.5) / 1.5);
            this.target = target;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.literal(String.format("Scale: %.2fx", this.target.scale)));
        }

        @Override
        protected void applyValue() {
            float raw = (float) (0.5 + this.value * 1.5);
            this.target.scale = Math.round(raw * 20.0f) / 20.0f;
            HudInfoConfig.get().save();
        }
    }

    private static class OpacitySlider extends AbstractSliderButton {
        private final ElementConfig target;

        OpacitySlider(int x, int y, int width, int height, ElementConfig target) {
            super(x, y, width, height, Component.empty(), target.showBackground ? target.backgroundOpacity : 0.0);
            this.target = target;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            int pct = this.target.showBackground ? Math.round(this.target.backgroundOpacity * 100.0f) : 0;
            this.setMessage(Component.literal(pct == 0 ? "BG: Off" : "BG: " + pct + "%"));
        }

        @Override
        protected void applyValue() {
            float op = Math.round((float) this.value * 20.0f) / 20.0f;
            this.target.backgroundOpacity = op;
            this.target.showBackground = op > 0.005f;
            HudInfoConfig.get().save();
        }
    }
}
