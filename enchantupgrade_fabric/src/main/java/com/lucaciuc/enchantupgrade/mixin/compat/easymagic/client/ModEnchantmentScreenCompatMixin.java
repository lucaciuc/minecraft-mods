package com.lucaciuc.enchantupgrade.mixin.compat.easymagic.client;

import com.lucaciuc.enchantupgrade.client.EnchantUpgradeScreenHelper;
import com.lucaciuc.enchantupgrade.client.EtableUpgradeButtonsAccess;
import fuzs.easymagic.common.client.gui.screens.inventory.ModEnchantmentScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModEnchantmentScreen.class)
public abstract class ModEnchantmentScreenCompatMixin extends EnchantmentScreen {
    protected ModEnchantmentScreenCompatMixin(EnchantmentMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    /**
     * ModEnchantmentScreen.init() calls clearWidgets() after super.init(),
     * so we attach our upgrade buttons right after Easy Magic rebuilds its widgets.
     */
    @Inject(method = "init", at = @At("TAIL"))
    private void enchantupgrade$readdEasyMagicUpgradeButtons(CallbackInfo ci) {
        Button[] buttons = EnchantUpgradeScreenHelper.createEtableUpgradeButtons(this.menu, this.leftPos, this.topPos);
        for (Button b : buttons) {
            this.addRenderableWidget(b);
        }
        if ((Object) this instanceof EtableUpgradeButtonsAccess access) {
            access.enchantupgrade$setEtableButtons(buttons);
        }
    }
}
