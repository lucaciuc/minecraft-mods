package com.lucaciuc.durabilityhud.gui;

import com.lucaciuc.durabilityhud.DurabilityHudRenderer;
import com.lucaciuc.durabilityhud.DurabilityHudRenderer.ElementBox;
import com.lucaciuc.durabilityhud.config.DurabilityHudConfig;
import com.lucaciuc.durabilityhud.config.DurabilityHudConfig.ElementConfig;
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

public class DurabilityHudEditorScreen extends Screen {
    private static final int SNAP_MARGIN = 4;
    private static final int SNAP_THRESHOLD = 5;

    private final Screen parent;
    private final DurabilityHudConfig snapshot;

    private String selectedId = DurabilityHudRenderer.ID_ARMOR;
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

    public DurabilityHudEditorScreen(Screen parent) {
        super(Component.literal("Durability HUD Layout Editor"));
        this.parent = parent;
        DurabilityHudConfig cfg = DurabilityHudConfig.get();
        this.snapshot = cfg.copy();
        this.selectedId = cfg.separateArmor ? DurabilityHudRenderer.ID_HELMET : DurabilityHudRenderer.ID_ARMOR;
    }

    private List<String> activeElementIds() {
        DurabilityHudConfig cfg = DurabilityHudConfig.get();
        if (!cfg.separateArmor) {
            return List.of(
                    DurabilityHudRenderer.ID_MAINHAND,
                    DurabilityHudRenderer.ID_OFFHAND,
                    DurabilityHudRenderer.ID_ARMOR
            );
        }
        return List.of(
                DurabilityHudRenderer.ID_MAINHAND,
                DurabilityHudRenderer.ID_OFFHAND,
                DurabilityHudRenderer.ID_HELMET,
                DurabilityHudRenderer.ID_CHESTPLATE,
                DurabilityHudRenderer.ID_LEGGINGS,
                DurabilityHudRenderer.ID_BOOTS
        );
    }

    private ElementConfig selectedConfig() {
        DurabilityHudConfig cfg = DurabilityHudConfig.get();
        List<String> valid = activeElementIds();
        if (!valid.contains(this.selectedId)) {
            this.selectedId = valid.getFirst();
        }
        return switch (this.selectedId) {
            case DurabilityHudRenderer.ID_MAINHAND -> cfg.mainHand;
            case DurabilityHudRenderer.ID_OFFHAND -> cfg.offhand;
            case DurabilityHudRenderer.ID_HELMET -> cfg.helmet;
            case DurabilityHudRenderer.ID_CHESTPLATE -> cfg.chestplate;
            case DurabilityHudRenderer.ID_LEGGINGS -> cfg.leggings;
            case DurabilityHudRenderer.ID_BOOTS -> cfg.boots;
            default -> cfg.armorGroup;
        };
    }

    private static String shortTabLabel(String id) {
        return switch (id) {
            case DurabilityHudRenderer.ID_MAINHAND -> "Main";
            case DurabilityHudRenderer.ID_OFFHAND -> "Off";
            case DurabilityHudRenderer.ID_ARMOR -> "Armor";
            case DurabilityHudRenderer.ID_HELMET -> "Helm";
            case DurabilityHudRenderer.ID_CHESTPLATE -> "Chest";
            case DurabilityHudRenderer.ID_LEGGINGS -> "Legs";
            case DurabilityHudRenderer.ID_BOOTS -> "Boots";
            default -> id;
        };
    }

    @Override
    protected void init() {
        super.init();
        this.clearWidgets();
        this.dockWidgets.clear();

        DurabilityHudConfig cfg = DurabilityHudConfig.get();
        ElementConfig sel = selectedConfig();
        List<String> ids = activeElementIds();

        int gap = 3;
        int rowH = 20;
        this.dockW = Math.min(416, this.width - 12);
        this.dockH = 106;
        this.dockX = (this.width - this.dockW) / 2;
        this.dockY = cfg.dockTop ? 6 : (this.height - this.dockH - 6);

        int innerX = this.dockX + 6;
        int innerW = this.dockW - 12;
        int y1 = this.dockY + 14;
        int y2 = y1 + rowH + 3;
        int y3 = y2 + rowH + 3;
        int y4 = y3 + rowH + 3;

        // Row 1: Armor Mode (Grouped/Split) | Element Selector Tabs | Snap | Dock
        int wMode = 84;
        int wSnap = 62;
        int wDock = 60;
        int tabsAreaW = Math.max(96, innerW - wMode - wSnap - wDock - gap * 3);

        addDockWidget(Button.builder(Component.literal(cfg.separateArmor ? "Armor: Split" : "Armor: Group"), b -> {
            cfg.separateArmor = !cfg.separateArmor;
            this.selectedId = cfg.separateArmor ? DurabilityHudRenderer.ID_HELMET : DurabilityHudRenderer.ID_ARMOR;
            cfg.save();
            rebuildWidgets();
        }).bounds(innerX, y1, wMode, rowH)
                .tooltip(Tooltip.create(Component.literal("Switch between one combined Armor panel or 4 independent armor slots.")))
                .build());

        int tabCount = ids.size();
        int tabGap = 2;
        int baseTabW = (tabsAreaW - tabGap * (tabCount - 1)) / tabCount;
        int tabX = innerX + wMode + gap;
        for (int i = 0; i < tabCount; i++) {
            String id = ids.get(i);
            int tw = (i == tabCount - 1) ? (innerX + wMode + gap + tabsAreaW - tabX) : baseTabW;
            boolean activeSel = id.equals(this.selectedId);
            String label = shortTabLabel(id);
            addDockWidget(Button.builder(
                    Component.literal(activeSel ? "[" + label + "]" : label)
                            .withStyle(activeSel ? ChatFormatting.AQUA : ChatFormatting.WHITE),
                    b -> {
                        this.selectedId = id;
                        rebuildWidgets();
                    }).bounds(tabX, y1, tw, rowH).build());
            tabX += tw + tabGap;
        }

        int rightStart = innerX + wMode + gap + tabsAreaW + gap;
        addDockWidget(Button.builder(toggleLabel("Snap", cfg.snapToGuides), b -> {
            cfg.snapToGuides = !cfg.snapToGuides;
            cfg.save();
            b.setMessage(toggleLabel("Snap", cfg.snapToGuides));
        }).bounds(rightStart, y1, wSnap, rowH)
                .tooltip(Tooltip.create(Component.literal("Snap to edges, centerlines, and sibling elements (hold Alt to bypass).")))
                .build());

        addDockWidget(Button.builder(Component.literal(cfg.dockTop ? "Bar: Top" : "Bar: Bot"), b -> {
            cfg.dockTop = !cfg.dockTop;
            cfg.save();
            rebuildWidgets();
        }).bounds(rightStart + wSnap + gap, y1, wDock, rowH).build());

        // Row 2: Visible | Icon | Text Side | Format | Armor Layout or Color Mode
        boolean isArmorGroup = !cfg.separateArmor && DurabilityHudRenderer.ID_ARMOR.equals(this.selectedId);

        int wVis = 64;
        int wIcon = 62;
        int wSide = 74;
        int wFmt = 86;
        int wR2End = Math.max(60, innerW - wVis - wIcon - wSide - wFmt - gap * 4);

        addDockWidget(Button.builder(toggleLabel("Show", sel.enabled), b -> {
            sel.enabled = !sel.enabled;
            cfg.save();
            b.setMessage(toggleLabel("Show", sel.enabled));
        }).bounds(innerX, y2, wVis, rowH).build());

        addDockWidget(Button.builder(toggleLabel("Icon", sel.showIcon), b -> {
            sel.showIcon = !sel.showIcon;
            cfg.save();
            rebuildWidgets();
        }).bounds(innerX + wVis + gap, y2, wIcon, rowH).build());

        Button sideBtn = Button.builder(Component.literal("Text: " + sel.textSide.label), b -> {
            sel.textSide = sel.textSide.next();
            cfg.save();
            b.setMessage(Component.literal("Text: " + sel.textSide.label));
        }).bounds(innerX + wVis + gap + wIcon + gap, y2, wSide, rowH)
                .tooltip(Tooltip.create(Component.literal("Position of durability text relative to the item icon.")))
                .build();
        sideBtn.active = sel.showIcon;
        addDockWidget(sideBtn);

        addDockWidget(Button.builder(Component.literal("Fmt: " + sel.displayFormat.label), b -> {
            sel.displayFormat = sel.displayFormat.next();
            cfg.save();
            b.setMessage(Component.literal("Fmt: " + sel.displayFormat.label));
        }).bounds(innerX + wVis + gap + wIcon + gap + wSide + gap, y2, wFmt, rowH).build());

        int r2EndX = innerX + wVis + gap + wIcon + gap + wSide + gap + wFmt + gap;
        if (isArmorGroup) {
            addDockWidget(Button.builder(Component.literal(cfg.armorLayout.label), b -> {
                cfg.armorLayout = cfg.armorLayout.next();
                cfg.save();
                b.setMessage(Component.literal(cfg.armorLayout.label));
            }).bounds(r2EndX, y2, wR2End, rowH)
                    .tooltip(Tooltip.create(Component.literal("Arrange armor Vertically, Horizontally, or as a 2x2 Grid.")))
                    .build());
        } else {
            addDockWidget(Button.builder(Component.literal(sel.colorCoded ? "Color: Auto" : "Color: White"), b -> {
                sel.colorCoded = !sel.colorCoded;
                cfg.save();
                b.setMessage(Component.literal(sel.colorCoded ? "Color: Auto" : "Color: White"));
            }).bounds(r2EndX, y2, wR2End, rowH)
                    .tooltip(Tooltip.create(Component.literal("Auto shifts Green -> Yellow -> Red based on remaining durability.")))
                    .build());
        }

        // Row 3: Scale Slider | BG Opacity Slider | Shadow | Extra (Order for ArmorGroup, Reset Item otherwise)
        int wScale = 100;
        int wBg = 96;
        int wShad = 74;
        int wR3Extra = Math.max(70, innerW - wScale - wBg - wShad - gap * 3);

        addDockWidget(new ScaleSlider(innerX, y3, wScale, rowH, sel));
        addDockWidget(new OpacitySlider(innerX + wScale + gap, y3, wBg, rowH, sel));

        addDockWidget(Button.builder(toggleLabel("Shadow", sel.textShadow), b -> {
            sel.textShadow = !sel.textShadow;
            cfg.save();
            b.setMessage(toggleLabel("Shadow", sel.textShadow));
        }).bounds(innerX + wScale + gap + wBg + gap, y3, wShad, rowH).build());

        int r3EndX = innerX + wScale + gap + wBg + gap + wShad + gap;
        if (isArmorGroup) {
            int wOrd = wR3Extra / 2;
            int wCol = wR3Extra - wOrd - 2;
            addDockWidget(Button.builder(Component.literal(cfg.armorOrder == DurabilityHudConfig.ArmorOrder.HEAD_TO_FEET ? "H->F" : "F->H"), b -> {
                cfg.armorOrder = cfg.armorOrder.next();
                cfg.save();
                b.setMessage(Component.literal(cfg.armorOrder == DurabilityHudConfig.ArmorOrder.HEAD_TO_FEET ? "H->F" : "F->H"));
            }).bounds(r3EndX, y3, wOrd, rowH)
                    .tooltip(Tooltip.create(Component.literal("Armor order: Head -> Feet or Feet -> Head.")))
                    .build());

            addDockWidget(Button.builder(Component.literal(sel.colorCoded ? "Auto" : "White"), b -> {
                sel.colorCoded = !sel.colorCoded;
                cfg.save();
                b.setMessage(Component.literal(sel.colorCoded ? "Auto" : "White"));
            }).bounds(r3EndX + wOrd + 2, y3, wCol, rowH)
                    .tooltip(Tooltip.create(Component.literal("Color coding: Auto (Green/Yellow/Red) or White.")))
                    .build());
        } else {
            addDockWidget(Button.builder(Component.literal("Reset " + shortTabLabel(this.selectedId)), b -> {
                cfg.resetElement(this.selectedId);
                cfg.save();
                rebuildWidgets();
            }).bounds(r3EndX, y3, wR3Extra, rowH).build());
        }

        // Row 4: Presets (Default / Hotbar / Left / Right) | Cancel | Done
        int wP1 = 56;
        int wP2 = 56;
        int wP3 = 44;
        int wP4 = 48;
        int cx = innerX;

        addDockWidget(Button.builder(Component.literal("Default"), b -> {
            cfg.resetDefaults();
            this.selectedId = DurabilityHudRenderer.ID_ARMOR;
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wP1, rowH).tooltip(Tooltip.create(Component.literal("Restore classic Durability HUD positions."))).build());
        cx += wP1 + 2;

        addDockWidget(Button.builder(Component.literal("Hotbar"), b -> {
            cfg.applyPresetHotbarSides();
            this.selectedId = DurabilityHudRenderer.ID_ARMOR;
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wP2, rowH).tooltip(Tooltip.create(Component.literal("Place Armor right next to the hotbar."))).build());
        cx += wP2 + 2;

        addDockWidget(Button.builder(Component.literal("Left"), b -> {
            cfg.applyPresetCompactEdge(false);
            this.selectedId = DurabilityHudRenderer.ID_ARMOR;
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wP3, rowH).tooltip(Tooltip.create(Component.literal("Stack all elements cleanly on the Left edge."))).build());
        cx += wP3 + 2;

        addDockWidget(Button.builder(Component.literal("Right"), b -> {
            cfg.applyPresetCompactEdge(true);
            this.selectedId = DurabilityHudRenderer.ID_ARMOR;
            cfg.save();
            rebuildWidgets();
        }).bounds(cx, y4, wP4, rowH).tooltip(Tooltip.create(Component.literal("Stack all elements cleanly on the Right edge."))).build());
        cx += wP4 + gap;

        int rem = innerX + innerW - cx;
        int wCancel = 66;
        int wDone = Math.max(66, rem - wCancel - gap);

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
            if (!visible) {
                w.active = false;
            }
        }
        if (visible) {
            rebuildWidgets();
        }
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

        int offX = (this.width / 2) - 91 - 29;
        int offY = this.height - 22;
        g.fill(offX, offY, offX + 22, offY + 22, 0x66111111);
        g.outline(offX, offY, 22, 22, 0x88AAAAAA);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        DurabilityHudConfig cfg = DurabilityHudConfig.get();
        boolean dragging = this.draggingId != null;

        if (dragging) {
            if (this.activeGuideX != null) {
                g.verticalLine(this.activeGuideX, 0, this.height, 0xCC55FFFF);
            }
            if (this.activeGuideY != null) {
                g.horizontalLine(0, this.width, this.activeGuideY, 0xCC55FFFF);
            }
        }

        this.lastBoxes = DurabilityHudRenderer.render(g, this.minecraft, cfg, this.width, this.height, true);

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
                String hiddenTag = box.visible() ? "" : " [Hidden]";
                String tag = box.displayName() + hiddenTag + " (" + box.x() + ", " + box.y() + ")";
                int tagW = this.font.width(tag);
                int tagX = Math.clamp(box.x(), 2, Math.max(2, this.width - tagW - 4));
                int tagY = box.y() >= 14 ? box.y() - 12 : box.y() + box.height() + 3;
                g.fill(tagX - 2, tagY - 1, tagX + tagW + 2, tagY + 10, 0xCC0D1117);
                g.text(this.font, tag, tagX, tagY, isDragged ? 0xFF55FF55 : 0xFF55FFFF, false);
            }
        }

        if (!dragging) {
            g.fill(this.dockX, this.dockY, this.dockX + this.dockW, this.dockY + this.dockH, 0xD810141C);
            g.outline(this.dockX, this.dockY, this.dockW, this.dockH, 0xFF3E4C66);
            String header = "Durability HUD Layout — Drag anywhere | Arrows: Nudge (Shift=10px) | Tab: Next";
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

                DurabilityHudConfig cfg = DurabilityHudConfig.get();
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
            DurabilityHudConfig.get().save();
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
            DurabilityHudConfig.get().save();
            closeToParent();
            return true;
        }

        DurabilityHudConfig cfg = DurabilityHudConfig.get();
        if (key == InputConstants.KEY_TAB) {
            List<String> ids = activeElementIds();
            int idx = ids.indexOf(this.selectedId);
            this.selectedId = ids.get((idx + 1) % ids.size());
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
        DurabilityHudConfig.get().save();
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
            DurabilityHudConfig.get().save();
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
            DurabilityHudConfig.get().save();
        }
    }
}
