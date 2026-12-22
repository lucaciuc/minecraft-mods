package com.lucaciuc.pocketshulker.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

public final class ClientShulkerTooltipComponent implements ClientTooltipComponent {
    private static final int COLS = 9;
    private static final int ROWS = 3;
    private static final int SLOT_SIZE = 18;
    private static final int PADDING = 2;

    private final NonNullList<ItemStack> items;

    public ClientShulkerTooltipComponent(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    public int getHeight(Font font) {
        return ROWS * SLOT_SIZE + PADDING * 2 + 2;
    }

    @Override
    public int getWidth(Font font) {
        return COLS * SLOT_SIZE + PADDING * 2;
    }

    @Override
    public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor extractor) {
        int gridW = COLS * SLOT_SIZE + PADDING * 2;
        int gridH = ROWS * SLOT_SIZE + PADDING * 2;

        // Crisp dark container panel + subtle inner slot grid.
        extractor.fill(x, y, x + gridW, y + gridH, 0xE0181620);
        extractor.outline(x, y, gridW, gridH, 0xFF6B5B8A);

        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int idx = row * COLS + col;
                int sx = x + PADDING + col * SLOT_SIZE;
                int sy = y + PADDING + row * SLOT_SIZE;

                extractor.fill(sx + 1, sy + 1, sx + SLOT_SIZE - 1, sy + SLOT_SIZE - 1, 0x902C2A36);
                extractor.outline(sx, sy, SLOT_SIZE, SLOT_SIZE, 0x60484458);

                if (idx < this.items.size()) {
                    ItemStack stack = this.items.get(idx);
                    if (!stack.isEmpty()) {
                        extractor.item(stack, sx + 1, sy + 1);
                        extractor.itemDecorations(font, stack, sx + 1, sy + 1);
                    }
                }
            }
        }
    }
}
