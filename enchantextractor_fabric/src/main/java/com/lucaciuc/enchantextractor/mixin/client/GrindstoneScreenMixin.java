package com.lucaciuc.enchantextractor.mixin.client;

import com.lucaciuc.enchantextractor.EnchantExtractorHelper;
import com.lucaciuc.enchantextractor.GrindstoneExtractorAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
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
public abstract class GrindstoneScreenMixin<T extends AbstractContainerMenu> extends Screen {
    @Shadow
    @Final
    protected T menu;

    @Shadow
    protected int leftPos;

    @Shadow
    protected int topPos;

    @Unique
    private Button eePrevBtn;
    @Unique
    private Button eeNextBtn;

    protected GrindstoneScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void enchantextractor$addCycleButtons(CallbackInfo ci) {
        if (!((Object) this instanceof GrindstoneScreen)) {
            return;
        }
        this.eePrevBtn = Button.builder(Component.literal("<"), btn -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.gameMode != null) {
                mc.gameMode.handleInventoryButtonClick(this.menu.containerId, EnchantExtractorHelper.BUTTON_PREV);
            }
        }).bounds(this.leftPos + 111, this.topPos + 55, 14, 14).build();

        this.eeNextBtn = Button.builder(Component.literal(">"), btn -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.gameMode != null) {
                mc.gameMode.handleInventoryButtonClick(this.menu.containerId, EnchantExtractorHelper.BUTTON_NEXT);
            }
        }).bounds(this.leftPos + 151, this.topPos + 55, 14, 14).build();

        this.eePrevBtn.setVisible(false);
        this.eeNextBtn.setVisible(false);
        this.addRenderableWidget(this.eePrevBtn);
        this.addRenderableWidget(this.eeNextBtn);
    }

    @Inject(method = "extractLabels", at = @At("TAIL"))
    private void enchantextractor$drawExtractionInfo(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        if (!((Object) this instanceof GrindstoneScreen)) {
            return;
        }
        if (!(this.menu instanceof GrindstoneExtractorAccess access)) {
            return;
        }
        boolean active = access.enchantextractor$isExtractionMode();
        int count = access.enchantextractor$getRemovableCount();
        boolean showCycle = active && count > 1;
        if (this.eePrevBtn != null) {
            this.eePrevBtn.setVisible(showCycle);
        }
        if (this.eeNextBtn != null) {
            this.eeNextBtn.setVisible(showCycle);
        }

        if (!active) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        int xpCost = access.enchantextractor$getXpCost();
        boolean canAfford = mc.player != null && (mc.player.hasInfiniteMaterials() || mc.player.experienceLevel >= xpCost);

        String xpLabel = "XP: " + xpCost + (xpCost == 1 ? " Lvl" : " Lvls");
        int textW = this.font.width(xpLabel);
        int pillX = 106 - textW / 2;
        int pillY = 16;
        extractor.fill(pillX - 2, pillY - 1, pillX + textW + 2, pillY + 9, 0x60000000);
        int color = canAfford ? 0xFF80FF20 : 0xFFFF6060;
        extractor.text(this.font, xpLabel, pillX, pillY, color, true);

        if (showCycle) {
            int idx = access.enchantextractor$getSelectedIndex() + 1;
            String counter = idx + "/" + count;
            int cw = this.font.width(counter);
            extractor.text(this.font, counter, 138 - cw / 2, 58, 0xFF404040, false);
        }
    }
}
