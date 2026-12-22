package com.lucaciuc.bulkoresmelter.mixin.client;

import com.lucaciuc.bulkoresmelter.FurnaceClusterAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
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
public abstract class AbstractFurnaceScreenMixin<T extends AbstractContainerMenu> extends Screen {
    @Shadow
    @Final
    protected T menu;

    @Shadow
    protected int leftPos;

    @Shadow
    protected int topPos;

    @Unique
    private Button bosToggleBtn;
    @Unique
    private boolean bosLastEnabled = true;
    @Unique
    private int bosLastSize = -1;

    protected AbstractFurnaceScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void bulkoresmelter$addToggleButton(CallbackInfo ci) {
        if (!((Object) this instanceof AbstractFurnaceScreen<?>) || ((Object) this instanceof SmokerScreen)) {
            return;
        }
        this.bosLastSize = -1;
        this.bosToggleBtn = Button.builder(Component.literal("⇄"), btn -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.gameMode != null) {
                mc.gameMode.handleInventoryButtonClick(this.menu.containerId, FurnaceClusterAccess.BUTTON_TOGGLE_GROUP);
            }
        }).bounds(this.leftPos + 144, this.topPos + 15, 26, 14).build();
        this.bosToggleBtn.setVisible(false);
        this.addRenderableWidget(this.bosToggleBtn);
    }

    @Inject(method = "extractLabels", at = @At("TAIL"))
    private void bulkoresmelter$updateToggleButton(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        if (this.bosToggleBtn == null || !(this.menu instanceof FurnaceClusterAccess access)) {
            return;
        }
        int clusterSize = access.bulkoresmelter$getClusterSize();
        boolean enabled = access.bulkoresmelter$isGroupEnabled();
        boolean visible = clusterSize >= 2;
        this.bosToggleBtn.setVisible(visible);
        if (!visible) {
            return;
        }
        this.bosToggleBtn.setX(this.leftPos + 144);
        this.bosToggleBtn.setY(this.topPos + 15);
        if (enabled != this.bosLastEnabled || clusterSize != this.bosLastSize) {
            this.bosLastEnabled = enabled;
            this.bosLastSize = clusterSize;
            if (enabled) {
                this.bosToggleBtn.setMessage(Component.literal("⇄" + clusterSize).withStyle(ChatFormatting.GREEN));
                this.bosToggleBtn.setTooltip(Tooltip.create(Component.literal(
                        "Group Smelt: ON (" + clusterSize + " furnaces)\nInserting ores auto-sorts & spreads across the group.\nClick to switch to single-furnace mode."
                )));
            } else {
                this.bosToggleBtn.setMessage(Component.literal("1").withStyle(ChatFormatting.GRAY));
                this.bosToggleBtn.setTooltip(Tooltip.create(Component.literal(
                        "Group Smelt: OFF (" + clusterSize + " furnaces in group)\nClick to enable automatic group ore distribution."
                )));
            }
        }
    }
}
