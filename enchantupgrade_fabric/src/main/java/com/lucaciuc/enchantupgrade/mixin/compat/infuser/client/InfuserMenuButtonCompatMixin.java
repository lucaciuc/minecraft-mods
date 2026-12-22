package com.lucaciuc.enchantupgrade.mixin.compat.infuser.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.InfuserOverlevelAccess;
import fuzs.enchantinginfuser.common.client.gui.components.InfuserEnchantButton;
import fuzs.enchantinginfuser.common.client.gui.components.InfuserMenuButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(InfuserMenuButton.class)
public abstract class InfuserMenuButtonCompatMixin {
    @Shadow
    public abstract void setMessage(Component message);

    @Unique
    private int enchantupgrade$getActiveOverlevelSteps() {
        if (!((Object) this instanceof InfuserEnchantButton)) {
            return 0;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.containerMenu instanceof InfuserOverlevelAccess access) {
            return access.enchantupgrade$getOverlevelSteps();
        }
        return 0;
    }

    @Inject(method = "refreshMessage", at = @At("TAIL"))
    private void enchantupgrade$showOverlevelBadgeOnZeroXp(int value, boolean mayApply, CallbackInfo ci) {
        if (value != 0) {
            return;
        }
        int steps = this.enchantupgrade$getActiveOverlevelSteps();
        if (steps > 0) {
            ChatFormatting color = mayApply ? ChatFormatting.AQUA : ChatFormatting.RED;
            this.setMessage(Component.literal("+" + steps).withStyle(color));
        }
    }

    @ModifyReturnValue(method = "getTooltipLines", at = @At("RETURN"))
    private List<Component> enchantupgrade$appendOverlevelCatalystTooltip(
            List<Component> original,
            ItemStack itemStack,
            ItemEnchantments itemEnchantments,
            int value,
            boolean mayApply
    ) {
        int steps = this.enchantupgrade$getActiveOverlevelSteps();
        if (steps <= 0) {
            return original;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean canAffordCatalyst = EnchantUpgradeHelper.canAffordInventoryCatalyst(mc.player, steps);
        int netheriteCost = steps * EnchantUpgradeHelper.NETHERITE_COST;
        int diamondCost = steps * EnchantUpgradeHelper.DIAMOND_COST;

        List<Component> out = new ArrayList<>(original);
        if (!out.isEmpty()) {
            out.add(CommonComponents.EMPTY);
        }
        String text = (canAffordCatalyst ? "Overlevel Cost: " : "Missing Catalyst: ")
                + netheriteCost + " Netherite or " + diamondCost + " Diamonds";
        out.add(Component.literal(text).withStyle(canAffordCatalyst ? ChatFormatting.AQUA : ChatFormatting.RED));
        return out;
    }
}
