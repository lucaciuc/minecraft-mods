package com.lucaciuc.enchantupgrade.mixin.client;

import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import com.lucaciuc.enchantupgrade.client.EnchantUpgradeScreenHelper;
import com.lucaciuc.enchantupgrade.client.EtableUpgradeButtonsAccess;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
public abstract class EnchantUpgradeScreenMixin<T extends AbstractContainerMenu> extends Screen implements EtableUpgradeButtonsAccess {
    @Shadow
    @Final
    protected T menu;

    @Shadow
    protected int leftPos;

    @Shadow
    protected int topPos;

    @Unique
    protected Button euPrevBtn;
    @Unique
    protected Button euNextBtn;
    @Unique
    protected Button euRepairBtn;
    @Unique
    protected Button[] euEtableButtons;

    protected EnchantUpgradeScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void enchantupgrade$addScreenButtons(CallbackInfo ci) {
        if ((Object) this instanceof AnvilScreen && !this.getClass().getName().endsWith("ModAnvilScreen")) {
            Button[] btns = EnchantUpgradeScreenHelper.createAnvilOrSmithingButtons(this.menu, this.leftPos, this.topPos, true);
            this.euPrevBtn = btns[0];
            this.euNextBtn = btns[1];
            this.euRepairBtn = btns[2];
            this.addRenderableWidget(this.euPrevBtn);
            this.addRenderableWidget(this.euNextBtn);
            if (this.euRepairBtn != null) {
                this.addRenderableWidget(this.euRepairBtn);
            }
            return;
        }
        if ((Object) this instanceof SmithingScreen) {
            Button[] btns = EnchantUpgradeScreenHelper.createAnvilOrSmithingButtons(this.menu, this.leftPos, this.topPos, false);
            this.euPrevBtn = btns[0];
            this.euNextBtn = btns[1];
            this.euRepairBtn = null;
            this.addRenderableWidget(this.euPrevBtn);
            this.addRenderableWidget(this.euNextBtn);
            return;
        }
        if ((Object) this instanceof EnchantmentScreen && !this.getClass().getName().endsWith("ModEnchantmentScreen")) {
            this.euEtableButtons = EnchantUpgradeScreenHelper.createEtableUpgradeButtons(this.menu, this.leftPos, this.topPos);
            for (Button b : this.euEtableButtons) {
                this.addRenderableWidget(b);
            }
        }
    }

    @Inject(method = "extractLabels", at = @At("TAIL"))
    private void enchantupgrade$drawScreenOverlay(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        if (!(this.menu instanceof UpgradeSelectionAccess access)) {
            return;
        }
        if ((Object) this instanceof AnvilScreen && !this.getClass().getName().endsWith("ModAnvilScreen")) {
            EnchantUpgradeScreenHelper.drawAnvilOrSmithingOverlay(
                    extractor, this.font, access, true, this.euPrevBtn, this.euNextBtn, this.euRepairBtn
            );
        } else if ((Object) this instanceof SmithingScreen) {
            EnchantUpgradeScreenHelper.drawAnvilOrSmithingOverlay(
                    extractor, this.font, access, false, this.euPrevBtn, this.euNextBtn, null
            );
        } else if ((Object) this instanceof EnchantmentScreen && this.euEtableButtons != null) {
            EnchantUpgradeScreenHelper.updateAndDrawEtableOverlay(
                    extractor, this.font, access, this.euEtableButtons
            );
        }
    }

    @Override
    public void enchantupgrade$setEtableButtons(Button[] buttons) {
        this.euEtableButtons = buttons;
    }
}
