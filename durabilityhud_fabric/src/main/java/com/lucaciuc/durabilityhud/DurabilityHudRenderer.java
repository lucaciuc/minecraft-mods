package com.lucaciuc.durabilityhud;

import com.lucaciuc.durabilityhud.config.DurabilityHudConfig;
import com.lucaciuc.durabilityhud.config.DurabilityHudConfig.ArmorLayout;
import com.lucaciuc.durabilityhud.config.DurabilityHudConfig.ArmorOrder;
import com.lucaciuc.durabilityhud.config.DurabilityHudConfig.ElementConfig;
import com.lucaciuc.durabilityhud.config.DurabilityHudConfig.TextSide;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

public final class DurabilityHudRenderer {
    public static final String ID_MAINHAND = "mainhand";
    public static final String ID_OFFHAND = "offhand";
    public static final String ID_ARMOR = "armor";
    public static final String ID_HELMET = "helmet";
    public static final String ID_CHESTPLATE = "chestplate";
    public static final String ID_LEGGINGS = "leggings";
    public static final String ID_BOOTS = "boots";

    private static final int TEXT_GREEN = 0xFF55FF55;
    private static final int TEXT_YELLOW = 0xFFFFFF55;
    private static final int TEXT_RED = 0xFFFF5555;
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF888888;

    private static final int ICON_SIZE = 16;
    private static final int LINE_HEIGHT = 18;
    private static final int TEXT_HEIGHT = 8;

    private static ItemStack sampleMainHand;
    private static ItemStack sampleOffhand;
    private static ItemStack sampleHelmet;
    private static ItemStack sampleChestplate;
    private static ItemStack sampleLeggings;
    private static ItemStack sampleBoots;

    private DurabilityHudRenderer() {
    }

    public record ElementBox(
            String id,
            String displayName,
            int x,
            int y,
            int width,
            int height,
            boolean visible,
            ElementConfig config
    ) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx <= x + width && my >= y && my <= y + height;
        }
    }

    private record Entry(ItemStack stack, String text, int color) {
    }

    public static List<ElementBox> render(GuiGraphicsExtractor graphics, Minecraft client, DurabilityHudConfig cfg,
                                          int screenWidth, int screenHeight, boolean editorMode) {
        List<ElementBox> boxes = new ArrayList<>(6);
        Font font = client.font;
        LocalPlayer player = client.player;

        // Main Hand
        ItemStack mainStack = resolveStack(player != null ? player.getMainHandItem() : ItemStack.EMPTY,
                editorMode ? getSampleMainHand() : ItemStack.EMPTY);
        renderSingleSlot(boxes, graphics, font, ID_MAINHAND, "Main Hand", cfg.mainHand,
                mainStack, screenWidth, screenHeight, editorMode);

        // Offhand
        ItemStack offStack = resolveStack(player != null ? player.getOffhandItem() : ItemStack.EMPTY,
                editorMode ? getSampleOffhand() : ItemStack.EMPTY);
        renderSingleSlot(boxes, graphics, font, ID_OFFHAND, "Offhand", cfg.offhand,
                offStack, screenWidth, screenHeight, editorMode);

        // Armor (Grouped vs Individual)
        if (!cfg.separateArmor) {
            renderArmorGroup(boxes, graphics, font, cfg, player, screenWidth, screenHeight, editorMode);
        } else {
            renderSingleSlot(boxes, graphics, font, ID_HELMET, "Helmet", cfg.helmet,
                    resolveStack(player != null ? player.getItemBySlot(EquipmentSlot.HEAD) : ItemStack.EMPTY,
                            editorMode ? getSampleHelmet() : ItemStack.EMPTY),
                    screenWidth, screenHeight, editorMode);

            renderSingleSlot(boxes, graphics, font, ID_CHESTPLATE, "Chestplate", cfg.chestplate,
                    resolveStack(player != null ? player.getItemBySlot(EquipmentSlot.CHEST) : ItemStack.EMPTY,
                            editorMode ? getSampleChestplate() : ItemStack.EMPTY),
                    screenWidth, screenHeight, editorMode);

            renderSingleSlot(boxes, graphics, font, ID_LEGGINGS, "Leggings", cfg.leggings,
                    resolveStack(player != null ? player.getItemBySlot(EquipmentSlot.LEGS) : ItemStack.EMPTY,
                            editorMode ? getSampleLeggings() : ItemStack.EMPTY),
                    screenWidth, screenHeight, editorMode);

            renderSingleSlot(boxes, graphics, font, ID_BOOTS, "Boots", cfg.boots,
                    resolveStack(player != null ? player.getItemBySlot(EquipmentSlot.FEET) : ItemStack.EMPTY,
                            editorMode ? getSampleBoots() : ItemStack.EMPTY),
                    screenWidth, screenHeight, editorMode);
        }

        return boxes;
    }

    private static ItemStack resolveStack(ItemStack real, ItemStack fallback) {
        if (real != null && !real.isEmpty() && real.isDamageableItem()) {
            return real;
        }
        return fallback;
    }

    private static Entry buildEntry(ItemStack stack, ElementConfig elem, boolean visible) {
        int max = Math.max(1, stack.getMaxDamage());
        int current = Math.max(0, max - stack.getDamageValue());
        String text = elem.displayFormat.format(current, max);
        int color = !visible ? TEXT_DIM : (elem.colorCoded ? getDurabilityColor(current, max) : TEXT_WHITE);
        return new Entry(stack, text, color);
    }

    private static void renderSingleSlot(List<ElementBox> boxes, GuiGraphicsExtractor graphics, Font font,
                                         String id, String label, ElementConfig elem, ItemStack stack,
                                         int screenWidth, int screenHeight, boolean editorMode) {
        boolean visible = elem.enabled;
        if ((!visible || stack.isEmpty()) && !editorMode) {
            return;
        }
        if (stack.isEmpty()) {
            return;
        }

        Entry entry = buildEntry(stack, elem, visible);
        int textW = font.width(entry.text());

        int unscaledW;
        int unscaledH;

        if (!elem.showIcon) {
            // Exact v1.0.0 MainHand / Offhand geometry: fill(x-2, y-2, x+textW+2, y+10) -> w=textW+4, h=12
            unscaledW = textW + 4;
            unscaledH = 12;
        } else {
            unscaledW = cellWidth(textW, elem.textSide) + 6;
            unscaledH = cellHeight(elem.textSide) + 4;
        }

        float scale = elem.scale;
        int scaledW = Math.max(8, Math.round(unscaledW * scale));
        int scaledH = Math.max(8, Math.round(unscaledH * scale));
        int screenX = elem.computeScreenX(scaledW, screenWidth);
        int screenY = elem.computeScreenY(scaledH, screenHeight);

        graphics.pose().pushMatrix();
        graphics.pose().translate(screenX, screenY);
        graphics.pose().scale(scale, scale);

        drawBackground(graphics, unscaledW, unscaledH, elem, visible, editorMode);

        if (!elem.showIcon) {
            graphics.text(font, entry.text(), 2, 2, entry.color(), elem.textShadow);
        } else {
            drawCell(graphics, font, entry, 3, 2, cellWidth(textW, elem.textSide), cellHeight(elem.textSide),
                    elem.textSide, elem.textShadow, false);
        }

        graphics.pose().popMatrix();

        boxes.add(new ElementBox(id, label, screenX, screenY, scaledW, scaledH, visible, elem));
    }

    private static void renderArmorGroup(List<ElementBox> boxes, GuiGraphicsExtractor graphics, Font font,
                                         DurabilityHudConfig cfg, LocalPlayer player,
                                         int screenWidth, int screenHeight, boolean editorMode) {
        ElementConfig elem = cfg.armorGroup;
        boolean visible = elem.enabled;
        if (!visible && !editorMode) {
            return;
        }

        EquipmentSlot[] slots = cfg.armorOrder == ArmorOrder.HEAD_TO_FEET
                ? new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}
                : new EquipmentSlot[]{EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};

        List<Entry> entries = new ArrayList<>(4);
        int maxTextW = 0;

        for (EquipmentSlot slot : slots) {
            ItemStack real = player != null ? player.getItemBySlot(slot) : ItemStack.EMPTY;
            ItemStack fallback = editorMode ? getSampleArmor(slot) : ItemStack.EMPTY;
            ItemStack chosen = resolveStack(real, fallback);
            if (!chosen.isEmpty()) {
                Entry entry = buildEntry(chosen, elem, visible);
                entries.add(entry);
                maxTextW = Math.max(maxTextW, font.width(entry.text()));
            }
        }

        if (entries.isEmpty()) {
            return;
        }

        ArmorLayout layout = cfg.armorLayout;
        int cellW = elem.showIcon ? cellWidth(maxTextW, elem.textSide) : maxTextW;
        int cellH = elem.showIcon ? cellHeight(elem.textSide) : 12;

        int unscaledW;
        int unscaledH;

        if (layout == ArmorLayout.VERTICAL) {
            if (elem.showIcon && (elem.textSide == TextSide.RIGHT || elem.textSide == TextSide.LEFT)) {
                // Exact v1.0.0 Armor geometry: fill(x - totalW - 4, y - 2, x + 2, y + totalH + 2)
                unscaledW = cellW + 6;
                unscaledH = entries.size() * LINE_HEIGHT + 4;
            } else {
                int stepY = cellH + 2;
                unscaledW = cellW + 6;
                unscaledH = entries.size() * stepY + 2;
            }
        } else if (layout == ArmorLayout.HORIZONTAL) {
            int gap = 6;
            unscaledW = entries.size() * cellW + Math.max(0, entries.size() - 1) * gap + 6;
            unscaledH = cellH + 4;
        } else {
            // GRID_2X2
            int cols = Math.min(2, entries.size());
            int rows = (entries.size() + 1) / 2;
            int gapX = 6;
            int gapY = 4;
            unscaledW = cols * cellW + Math.max(0, cols - 1) * gapX + 6;
            unscaledH = rows * cellH + Math.max(0, rows - 1) * gapY + 4;
        }

        float scale = elem.scale;
        int scaledW = Math.max(8, Math.round(unscaledW * scale));
        int scaledH = Math.max(8, Math.round(unscaledH * scale));
        int screenX = elem.computeScreenX(scaledW, screenWidth);
        int screenY = elem.computeScreenY(scaledH, screenHeight);

        graphics.pose().pushMatrix();
        graphics.pose().translate(screenX, screenY);
        graphics.pose().scale(scale, scale);

        drawBackground(graphics, unscaledW, unscaledH, elem, visible, editorMode);

        if (layout == ArmorLayout.VERTICAL) {
            int stepY = (elem.showIcon && (elem.textSide == TextSide.RIGHT || elem.textSide == TextSide.LEFT))
                    ? LINE_HEIGHT : (cellH + 2);
            int cy = 2;
            for (Entry entry : entries) {
                if (elem.showIcon) {
                    drawCell(graphics, font, entry, 4, cy, cellW, cellH, elem.textSide, elem.textShadow, true);
                } else {
                    int tx = elem.anchorX >= 0.75f ? (3 + maxTextW - font.width(entry.text())) : 3;
                    graphics.text(font, entry.text(), tx, cy + 2, entry.color(), elem.textShadow);
                }
                cy += stepY;
            }
        } else if (layout == ArmorLayout.HORIZONTAL) {
            int gap = 6;
            int cx = 3;
            for (Entry entry : entries) {
                if (elem.showIcon) {
                    drawCell(graphics, font, entry, cx, 2, cellW, cellH, elem.textSide, elem.textShadow, false);
                } else {
                    int tx = cx + (cellW - font.width(entry.text())) / 2;
                    graphics.text(font, entry.text(), tx, 4, entry.color(), elem.textShadow);
                }
                cx += cellW + gap;
            }
        } else {
            int gapX = 6;
            int gapY = 4;
            for (int i = 0; i < entries.size(); i++) {
                int col = i % 2;
                int row = i / 2;
                int cx = 3 + col * (cellW + gapX);
                int cy = 2 + row * (cellH + gapY);
                Entry entry = entries.get(i);
                if (elem.showIcon) {
                    drawCell(graphics, font, entry, cx, cy, cellW, cellH, elem.textSide, elem.textShadow, false);
                } else {
                    int tx = cx + (cellW - font.width(entry.text())) / 2;
                    graphics.text(font, entry.text(), tx, cy + 2, entry.color(), elem.textShadow);
                }
            }
        }

        graphics.pose().popMatrix();

        boxes.add(new ElementBox(ID_ARMOR, "Armor", screenX, screenY, scaledW, scaledH, visible, elem));
    }

    private static int cellWidth(int textW, TextSide side) {
        return switch (side) {
            case RIGHT, LEFT -> ICON_SIZE + 4 + textW;
            case ABOVE, BELOW -> Math.max(ICON_SIZE, textW);
        };
    }

    private static int cellHeight(TextSide side) {
        return switch (side) {
            case RIGHT, LEFT -> ICON_SIZE;
            case ABOVE, BELOW -> ICON_SIZE + 2 + TEXT_HEIGHT;
        };
    }

    private static void drawCell(GuiGraphicsExtractor graphics, Font font, Entry entry,
                                 int x, int y, int cellW, int cellH, TextSide side,
                                 boolean shadow, boolean alignNumbersRight) {
        int textW = font.width(entry.text());
        switch (side) {
            case RIGHT -> {
                graphics.item(entry.stack(), x, y);
                int textX = alignNumbersRight ? (x + cellW - textW) : (x + ICON_SIZE + 4);
                graphics.text(font, entry.text(), textX, y + 4, entry.color(), shadow);
            }
            case LEFT -> {
                int iconX = x + cellW - ICON_SIZE;
                int textX = iconX - 4 - textW;
                graphics.text(font, entry.text(), textX, y + 4, entry.color(), shadow);
                graphics.item(entry.stack(), iconX, y);
            }
            case ABOVE -> {
                int textX = x + (cellW - textW) / 2;
                int iconX = x + (cellW - ICON_SIZE) / 2;
                graphics.text(font, entry.text(), textX, y, entry.color(), shadow);
                graphics.item(entry.stack(), iconX, y + TEXT_HEIGHT + 2);
            }
            case BELOW -> {
                int iconX = x + (cellW - ICON_SIZE) / 2;
                int textX = x + (cellW - textW) / 2;
                graphics.item(entry.stack(), iconX, y);
                graphics.text(font, entry.text(), textX, y + ICON_SIZE + 2, entry.color(), shadow);
            }
        }
    }

    private static void drawBackground(GuiGraphicsExtractor graphics, int w, int h,
                                       ElementConfig elem, boolean visible, boolean editorMode) {
        if (elem.showBackground && elem.backgroundOpacity > 0.005f) {
            int bg = visible ? elem.backgroundArgb() : 0x55101010;
            graphics.fill(0, 0, w, h, bg);
        } else if (editorMode && !visible) {
            graphics.fill(0, 0, w, h, 0x44101010);
        }
    }

    private static int getDurabilityColor(int current, int max) {
        float percent = (float) current / Math.max(1, max);
        if (percent > 0.5f) {
            return TEXT_GREEN;
        } else if (percent > 0.25f) {
            return TEXT_YELLOW;
        } else {
            return TEXT_RED;
        }
    }

    private static ItemStack getSampleMainHand() {
        if (sampleMainHand == null) {
            sampleMainHand = new ItemStack(Items.DIAMOND_PICKAXE);
            sampleMainHand.setDamageValue(437);
        }
        return sampleMainHand;
    }

    private static ItemStack getSampleOffhand() {
        if (sampleOffhand == null) {
            sampleOffhand = new ItemStack(Items.SHIELD);
            sampleOffhand.setDamageValue(188);
        }
        return sampleOffhand;
    }

    private static ItemStack getSampleHelmet() {
        if (sampleHelmet == null) {
            sampleHelmet = new ItemStack(Items.DIAMOND_HELMET);
            sampleHelmet.setDamageValue(21);
        }
        return sampleHelmet;
    }

    private static ItemStack getSampleChestplate() {
        if (sampleChestplate == null) {
            sampleChestplate = new ItemStack(Items.DIAMOND_CHESTPLATE);
            sampleChestplate.setDamageValue(288);
        }
        return sampleChestplate;
    }

    private static ItemStack getSampleLeggings() {
        if (sampleLeggings == null) {
            sampleLeggings = new ItemStack(Items.DIAMOND_LEGGINGS);
            sampleLeggings.setDamageValue(315);
        }
        return sampleLeggings;
    }

    private static ItemStack getSampleBoots() {
        if (sampleBoots == null) {
            sampleBoots = new ItemStack(Items.DIAMOND_BOOTS);
            sampleBoots.setDamageValue(365);
        }
        return sampleBoots;
    }

    private static ItemStack getSampleArmor(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> getSampleHelmet();
            case CHEST -> getSampleChestplate();
            case LEGS -> getSampleLeggings();
            case FEET -> getSampleBoots();
            default -> ItemStack.EMPTY;
        };
    }
}
