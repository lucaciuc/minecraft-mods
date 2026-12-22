package com.lucaciuc.enchantupgrade.mixin.compat.easyanvils.client;

import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import com.lucaciuc.enchantupgrade.client.EnchantUpgradeScreenHelper;
import fuzs.easyanvils.common.client.gui.screens.inventory.ModAnvilScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModAnvilScreen.class)
public abstract class ModAnvilScreenCompatMixin extends AnvilScreen {
    @Unique
    private Button euEasyPrevBtn;
    @Unique
    private Button euEasyNextBtn;
    @Unique
    private Button euEasyRepairBtn;

    protected ModAnvilScreenCompatMixin(AnvilMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "subInit", at = @At("TAIL"))
    private void enchantupgrade$addEasyAnvilButtons(CallbackInfo ci) {
        Button[] btns = EnchantUpgradeScreenHelper.createAnvilOrSmithingButtons(this.menu, this.leftPos, this.topPos, true);
        this.euEasyPrevBtn = btns[0];
        this.euEasyNextBtn = btns[1];
        this.euEasyRepairBtn = btns[2];
        this.addRenderableWidget(this.euEasyPrevBtn);
        this.addRenderableWidget(this.euEasyNextBtn);
        if (this.euEasyRepairBtn != null) {
            this.addRenderableWidget(this.euEasyRepairBtn);
        }
    }

    /**
     * ModAnvilScreen overrides extractLabels without calling super, so we draw our overlay here.
     */
    @Inject(method = "extractLabels", at = @At("TAIL"))
    private void enchantupgrade$drawEasyAnvilOverlay(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        if (this.menu instanceof UpgradeSelectionAccess access) {
            EnchantUpgradeScreenHelper.drawAnvilOrSmithingOverlay(
                    extractor, this.font, access, true, this.euEasyPrevBtn, this.euEasyNextBtn, this.euEasyRepairBtn
            );
        }
    }
}
