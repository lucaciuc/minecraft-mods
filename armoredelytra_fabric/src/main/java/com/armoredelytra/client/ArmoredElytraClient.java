package com.armoredelytra.client;

import com.armoredelytra.ArmoredElytraHelper;
import com.armoredelytra.ArmoredElytraTier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public final class ArmoredElytraClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (!ArmoredElytraHelper.isArmoredElytra(stack)) {
                return;
            }
            int insertAt = Math.min(1, lines.size());
            if (stack.nextDamageWillBreak()) {
                lines.add(insertAt, Component.literal("✖ Wings Broken — Repair to Glide").withStyle(ChatFormatting.RED));
            } else {
                lines.add(insertAt, Component.literal("✦ Winged Armor · Glider Active").withStyle(ChatFormatting.AQUA));
            }
            ArmoredElytraTier tier = ArmoredElytraTier.fromChestplate(stack);
            String repairName = tier != null ? tier.repairLabel() : "Armor Material";
            lines.add(Component.literal("Repair: " + repairName + " or Phantom Membrane").withStyle(ChatFormatting.DARK_GRAY));
            lines.add(Component.literal("Craft with Shears to separate").withStyle(ChatFormatting.DARK_GRAY));
        });
    }
}
