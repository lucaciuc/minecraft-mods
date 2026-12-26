package com.lucaciuc.dualwield;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Mining with a fitting tool in each hand. */
public final class DualTools {
    private DualTools() {
    }

    public static boolean bothFit(Player player, BlockState block) {
        return DualConfig.get().twoToolsMineFaster
                && player.getMainHandItem().getDestroySpeed(block) > 1.0F
                && player.getOffhandItem().getDestroySpeed(block) > 1.0F;
    }

    /** Adds the off hand tool, with its own Efficiency, to a speed that already has Haste, water and so on applied. */
    public static float mineWithBoth(Player player, BlockState block, float mainSpeed) {
        if (!bothFit(player, block)) {
            return mainSpeed;
        }
        ItemStack offHand = player.getOffhandItem();
        float[] off = {offHand.getDestroySpeed(block)};
        offHand.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.value() == Attributes.MINING_EFFICIENCY.value()) {
                off[0] += (float) modifier.amount();
            }
        });
        float main = player.getMainHandItem().getDestroySpeed(block) + (float) player.getAttributeValue(Attributes.MINING_EFFICIENCY);
        return mainSpeed * (1.0F + off[0] / main);
    }
}
