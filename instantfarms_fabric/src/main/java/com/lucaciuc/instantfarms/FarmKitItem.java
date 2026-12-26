package com.lucaciuc.instantfarms;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/**
 * Placeable Instant Farm Kit item. Interaction is driven cleanly by the client 3D wireframe
 * preview controller (Right-Click block -> preview, R -> rotate, Right-Click -> build!).
 */
public final class FarmKitItem extends Item {
    private final String farmId;

    public FarmKitItem(String farmId, Properties properties) {
        super(properties);
        this.farmId = farmId;
    }

    public String getFarmId() {
        return this.farmId;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        FarmBlueprint bp = FarmRegistry.get(this.farmId);
        if (bp != null) {
            tooltip.accept(Component.literal(bp.sizeX + "×" + bp.sizeY + "×" + bp.sizeZ + " · " + bp.totalBlockCount + " blocks")
                    .withStyle(ChatFormatting.AQUA));
            if (!bp.entitySummary.isEmpty()) {
                tooltip.accept(Component.literal("Includes: " + bp.entitySummary).withStyle(ChatFormatting.GOLD));
            }
            KitContents.missing(stack).forEach((key, n) -> tooltip.accept(
                    Component.literal("Missing: " + n + " " + KitContents.describe(key)).withStyle(ChatFormatting.RED)));
            tooltip.accept(Component.literal("R-Click ground: 3D Preview").withStyle(ChatFormatting.GRAY));
            tooltip.accept(Component.literal("R: Rotate · R-Click: Build · L-Click: Cancel").withStyle(ChatFormatting.DARK_GRAY));
            tooltip.accept(Component.literal("Sneak + hit the farm twice with an empty hand: Pack it back up").withStyle(ChatFormatting.GREEN));
        }
    }
}
