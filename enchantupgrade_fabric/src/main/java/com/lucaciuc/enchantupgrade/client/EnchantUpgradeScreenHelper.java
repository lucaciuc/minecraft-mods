package com.lucaciuc.enchantupgrade.client;

import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

import java.util.List;

public final class EnchantUpgradeScreenHelper {
    private EnchantUpgradeScreenHelper() {}

    public static Button[] createAnvilOrSmithingButtons(
            AbstractContainerMenu menu,
            int leftPos,
            int topPos,
            boolean isAnvil
    ) {
        int prevX = isAnvil ? leftPos + 109 : leftPos + 64;
        int nextX = isAnvil ? leftPos + 151 : leftPos + 104;
        int btnY = isAnvil ? topPos + 65 : topPos + 64;

        Button prevBtn = Button.builder(Component.literal("<"), b -> sendClick(menu, EnchantUpgradeHelper.BUTTON_PREV))
                .bounds(prevX, btnY, 14, 14)
                .build();
        Button nextBtn = Button.builder(Component.literal(">"), b -> sendClick(menu, EnchantUpgradeHelper.BUTTON_NEXT))
                .bounds(nextX, btnY, 14, 14)
                .build();

        prevBtn.setVisible(false);
        nextBtn.setVisible(false);

        if (!isAnvil) {
            return new Button[]{prevBtn, nextBtn, null};
        }

        Button repairBtn = Button.builder(Component.literal("Repair"), b -> sendClick(menu, EnchantUpgradeHelper.BUTTON_TOGGLE_REPAIR))
                .bounds(leftPos + 14, topPos + 65, 42, 14)
                .build();
        repairBtn.setVisible(false);
        return new Button[]{prevBtn, nextBtn, repairBtn};
    }

    public static void drawAnvilOrSmithingOverlay(
            GuiGraphicsExtractor extractor,
            Font font,
            UpgradeSelectionAccess access,
            boolean isAnvil,
            Button prevBtn,
            Button nextBtn,
            Button repairBtn
    ) {
        boolean active = access.enchantupgrade$isUpgradeMode();
        int count = access.enchantupgrade$getUpgradeableCount();
        boolean showCycle = active && count > 1;
        if (prevBtn != null) {
            prevBtn.setVisible(showCycle);
        }
        if (nextBtn != null) {
            nextBtn.setVisible(showCycle);
        }
        if (repairBtn != null) {
            boolean showRepairToggle = access.enchantupgrade$hasRepairConflict();
            repairBtn.setVisible(showRepairToggle);
            if (showRepairToggle) {
                if (access.enchantupgrade$isRepairOverride()) {
                    repairBtn.setMessage(Component.literal("Upgrade").withStyle(ChatFormatting.AQUA));
                } else {
                    repairBtn.setMessage(Component.literal("Repair").withStyle(ChatFormatting.YELLOW));
                }
            }
        }

        if (!active) {
            return;
        }

        String costText = EnchantUpgradeHelper.formatCostLabel(access.enchantupgrade$getCatalystType());
        if (!costText.isEmpty()) {
            int cw = font.width(costText);
            if (isAnvil) {
                int x = 168 - cw;
                int y = 41;
                extractor.fill(x - 2, y - 1, x + cw + 2, y + 9, 0x70000000);
                extractor.text(font, costText, x, y, 0xFF55FFFF, true);
            } else {
                int x = 104 - cw / 2;
                int y = 26;
                extractor.fill(x - 2, y - 1, x + cw + 2, y + 9, 0x70000000);
                extractor.text(font, costText, x, y, 0xFF55FFFF, true);
            }
        }

        ItemStack target = access.enchantupgrade$getTargetStack();
        List<EnchantmentInstance> list = EnchantUpgradeHelper.getUpgradeableEnchantments(target);
        if (!list.isEmpty()) {
            int idx = Math.floorMod(access.enchantupgrade$getSelectedIndex(), list.size());
            String label = EnchantUpgradeHelper.formatShortUpgrade(list.get(idx));
            int lw = font.width(label);
            int maxW = isAnvil ? 104 : 102;
            if (lw > maxW) {
                label = font.plainSubstrByWidth(label, maxW - 6) + "..";
                lw = font.width(label);
            }
            if (isAnvil) {
                int x = 114 - lw / 2;
                int y = 7;
                extractor.fill(x - 2, y - 1, x + lw + 2, y + 9, 0x70000000);
                extractor.text(font, label, x, y, 0xFFFFFF55, true);
            } else {
                int x = 104 - lw / 2;
                int y = 14;
                extractor.fill(x - 2, y - 1, x + lw + 2, y + 9, 0x70000000);
                extractor.text(font, label, x, y, 0xFFFFFF55, true);
            }
        }

        if (showCycle) {
            int idx = Math.floorMod(access.enchantupgrade$getSelectedIndex(), count) + 1;
            String counter = idx + "/" + count;
            int cw = font.width(counter);
            int cx = isAnvil ? 137 : 91;
            int cy = isAnvil ? 68 : 67;
            extractor.text(font, counter, cx - cw / 2, cy, 0xFF404040, false);
        }
    }

    public static Button[] createEtableUpgradeButtons(AbstractContainerMenu menu, int leftPos, int topPos) {
        Button[] buttons = new Button[5];
        for (int row = 0; row < 3; row++) {
            final int buttonId = EnchantUpgradeHelper.BUTTON_ETABLE_ROW_0 + row;
            Button rowBtn = Button.builder(Component.empty(), b -> sendClick(menu, buttonId))
                    .bounds(leftPos + 60, topPos + 14 + row * 19, 108, 19)
                    .build();
            rowBtn.setVisible(false);
            buttons[row] = rowBtn;
        }
        Button prevPage = Button.builder(Component.literal("<"), b -> sendClick(menu, EnchantUpgradeHelper.BUTTON_PREV))
                .bounds(leftPos + 14, topPos + 67, 14, 12)
                .build();
        Button nextPage = Button.builder(Component.literal(">"), b -> sendClick(menu, EnchantUpgradeHelper.BUTTON_NEXT))
                .bounds(leftPos + 42, topPos + 67, 14, 12)
                .build();
        prevPage.setVisible(false);
        nextPage.setVisible(false);
        buttons[3] = prevPage;
        buttons[4] = nextPage;
        return buttons;
    }

    public static void updateAndDrawEtableOverlay(
            GuiGraphicsExtractor extractor,
            Font font,
            UpgradeSelectionAccess access,
            Button[] etableButtons
    ) {
        if (etableButtons == null || etableButtons.length < 5) {
            return;
        }
        boolean active = access.enchantupgrade$isUpgradeMode();
        if (!active) {
            for (Button b : etableButtons) {
                if (b != null) {
                    b.setVisible(false);
                }
            }
            return;
        }

        ItemStack target = access.enchantupgrade$getTargetStack();
        ItemStack catalyst = access.enchantupgrade$getCatalystStack();
        List<EnchantmentInstance> list = EnchantUpgradeHelper.getUpgradeableEnchantments(target);
        int totalPages = Math.max(1, (list.size() + 2) / 3);
        int page = Math.floorMod(access.enchantupgrade$getSelectedIndex(), totalPages);
        int catType = access.enchantupgrade$getCatalystType();
        int cost = EnchantUpgradeHelper.getCatalystCostForType(catType);
        Minecraft mc = Minecraft.getInstance();
        boolean canAfford = (mc.player != null && mc.player.hasInfiniteMaterials())
                || (cost > 0 && catalyst.getCount() >= cost);
        String costTag = EnchantUpgradeHelper.formatShortCostTag(catType);
        String fullCost = EnchantUpgradeHelper.formatCostLabel(catType);

        for (int row = 0; row < 3; row++) {
            Button btn = etableButtons[row];
            int idx = page * 3 + row;
            if (idx < list.size()) {
                EnchantmentInstance inst = list.get(idx);
                String fullLabel = EnchantUpgradeHelper.formatShortUpgrade(inst);
                String suffix = " " + costTag;
                int availW = 100 - font.width(suffix);
                String trimmed = font.width(fullLabel) > availW
                        ? font.plainSubstrByWidth(fullLabel, Math.max(20, availW - 6)) + ".."
                        : fullLabel;

                ChatFormatting color = canAfford ? ChatFormatting.AQUA : ChatFormatting.RED;
                btn.setMessage(Component.literal(trimmed).withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal(suffix).withStyle(color)));
                btn.active = canAfford;
                btn.setVisible(true);
                btn.setTooltip(Tooltip.create(Component.literal(
                        fullLabel + "\nCost: " + fullCost + " (No XP)"
                                + (canAfford ? "" : "\nNot enough catalyst!")
                )));
            } else {
                btn.setVisible(false);
            }
        }

        boolean showPages = totalPages > 1;
        etableButtons[3].setVisible(showPages);
        etableButtons[4].setVisible(showPages);
        if (showPages) {
            String pText = (page + 1) + "/" + totalPages;
            int pw = font.width(pText);
            extractor.text(font, pText, 35 - pw / 2, 69, 0xFF404040, false);
        }
    }

    private static void sendClick(AbstractContainerMenu menu, int buttonId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode != null) {
            mc.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }
}
