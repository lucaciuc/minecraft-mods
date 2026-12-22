package com.tradepredictor.client.mixin;

import com.tradepredictor.client.MerchantScreenHooks;
import com.tradepredictor.client.TradePredictorClientState;
import com.tradepredictor.client.gui.TradePredictorHudRenderer;
import com.tradepredictor.client.gui.TradePredictorScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MerchantMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MerchantScreen.class)
public abstract class MerchantScreenMixin implements MerchantScreenHooks {

    @Unique
    private Button tradepredictor$targetsBtn;

    @Unique
    private boolean tradepredictor$observedOpen = false;

    @Override
    @Unique
    public void tradepredictor$ensureOverlayButton() {
        AbstractContainerScreenAccessor acc = (AbstractContainerScreenAccessor) this;
        Screen screen = (Screen) (Object) this;
        int btnW = 54;
        int btnH = 18;
        int btnX = acc.tradepredictor$getLeftPos() + acc.tradepredictor$getImageWidth() - btnW;
        int btnY = Math.max(2, acc.tradepredictor$getTopPos() - btnH - 2);

        if (this.tradepredictor$targetsBtn == null || !screen.children().contains(this.tradepredictor$targetsBtn)) {
            this.tradepredictor$targetsBtn = Button.builder(Component.literal("Targets"), b -> {
                Minecraft client = Minecraft.getInstance();
                screen.onClose();
                client.setScreenAndShow(new TradePredictorScreen(null));
            }).bounds(btnX, btnY, btnW, btnH)
                    .tooltip(Tooltip.create(Component.literal("Configure Trade Predictor targets [K]")))
                    .build();
            ((ScreenInvoker) screen).tradepredictor$addRenderableWidget(this.tradepredictor$targetsBtn);
        } else {
            this.tradepredictor$targetsBtn.setX(btnX);
            this.tradepredictor$targetsBtn.setY(btnY);
        }

        @SuppressWarnings("unchecked")
        AbstractContainerScreen<MerchantMenu> container = (AbstractContainerScreen<MerchantMenu>) (Object) this;
        MerchantMenu menu = container.getMenu();
        if (menu != null && !menu.getOffers().isEmpty() && !this.tradepredictor$observedOpen) {
            this.tradepredictor$observedOpen = true;
            TradePredictorClientState.getFallback().onMerchantOffersReceived(
                    menu.getOffers(), menu.getTraderLevel(), menu.getTraderXp(), true);
        }
    }

    @Inject(method = "repositionElements", at = @At("TAIL"))
    private void tradepredictor$onReposition(CallbackInfo ci) {
        tradepredictor$ensureOverlayButton();
    }

    @Inject(method = "tradesChanged", at = @At("TAIL"))
    private void tradepredictor$onTradesChanged(CallbackInfo ci) {
        @SuppressWarnings("unchecked")
        AbstractContainerScreen<MerchantMenu> container = (AbstractContainerScreen<MerchantMenu>) (Object) this;
        MerchantMenu menu = container.getMenu();
        if (menu != null && !menu.getOffers().isEmpty()) {
            boolean firstOpen = !this.tradepredictor$observedOpen;
            this.tradepredictor$observedOpen = true;
            TradePredictorClientState.getFallback().onMerchantOffersReceived(
                    menu.getOffers(), menu.getTraderLevel(), menu.getTraderXp(), firstOpen);
        }
    }

    @Inject(method = "extractContents", at = @At("TAIL"))
    private void tradepredictor$renderSideOverlay(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        AbstractContainerScreenAccessor acc = (AbstractContainerScreenAccessor) this;
        TradePredictorHudRenderer.renderMerchantOverlay(
                (MerchantScreen) (Object) this,
                graphics,
                acc.tradepredictor$getLeftPos(),
                acc.tradepredictor$getTopPos(),
                acc.tradepredictor$getImageWidth(),
                acc.tradepredictor$getImageHeight()
        );
    }
}
