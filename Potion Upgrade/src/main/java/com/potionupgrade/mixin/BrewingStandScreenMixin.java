package com.potionupgrade.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.BrewingStandMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the 2nd top ingredient slot frame (blitted straight from brewing_stand.png so custom UI packs
 * match seamlessly) and a clean vanilla-style glass brewing tube connecting it into the main manifold.
 */
@Mixin(BrewingStandScreen.class)
public abstract class BrewingStandScreenMixin extends AbstractContainerScreen<BrewingStandMenu> {
    @Shadow
    @Final
    private static Identifier BREWING_STAND_LOCATION;

    protected BrewingStandScreenMixin(BrewingStandMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void potionupgrade$drawExtraIngredientSlot(GuiGraphicsExtractor guiGraphics, CallbackInfo ci) {
        if (this.menu.slots.size() <= 41) {
            return;
        }
        int left = (this.width - this.imageWidth) / 2;
        int top = (this.height - this.imageHeight) / 2;

        // Blit a clean 18x18 recessed slot from the vanilla texture's inventory grid (u=7, v=83)
        // to (left + 107, top + 16), cleanly mirrored across the progress arrow from slot 1 (78, 16).
        guiGraphics.blit(
                GuiPipeline.TEXTURED,
                BREWING_STAND_LOCATION,
                left + 107,
                top + 16,
                7.0F,
                83.0F,
                18,
                18,
                256,
                256
        );

        // Matching 4px vanilla brewing tube (#373737 shadow, #8B8B8B fill, #FFFFFF bevel) connecting
        // the bottom of Ingredient 2 (114..117, 33) cleanly beneath the brew arrow (y=45..48)
        // into the main right-hand brewing pipe (x=93) without overlapping the arrow or bottle slots.
        final int shadow = 0xFF373737;
        final int fill = 0xFF8B8B8B;
        final int highlight = 0xFFFFFFFF;

        // Open notch in bottom edge of Ingredient 2 slot (y=33)
        guiGraphics.fill(left + 114, top + 33, left + 115, top + 34, shadow);
        guiGraphics.fill(left + 115, top + 33, left + 117, top + 34, fill);

        // Vertical shaft down from Ingredient 2 (x=114..117, y=34..47)
        guiGraphics.fill(left + 114, top + 34, left + 115, top + 46, shadow);
        guiGraphics.fill(left + 115, top + 34, left + 117, top + 48, fill);
        guiGraphics.fill(left + 117, top + 34, left + 118, top + 49, highlight);

        // Horizontal manifold join cleanly between arrow tip (y=42) and bottle slot 2 (y=50)
        guiGraphics.fill(left + 94, top + 45, left + 115, top + 46, shadow);
        guiGraphics.fill(left + 93, top + 46, left + 117, top + 48, fill);
        guiGraphics.fill(left + 94, top + 48, left + 118, top + 49, highlight);
    }
}
