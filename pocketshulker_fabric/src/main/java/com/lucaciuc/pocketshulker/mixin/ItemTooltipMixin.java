package com.lucaciuc.pocketshulker.mixin;

import com.lucaciuc.pocketshulker.PocketShulkerHelper;
import com.lucaciuc.pocketshulker.ShulkerTooltipComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(Item.class)
public abstract class ItemTooltipMixin {
    @Inject(method = "getTooltipImage", at = @At("HEAD"), cancellable = true)
    private void pocketshulker$visualGridTooltip(ItemStack stack, CallbackInfoReturnable<Optional<TooltipComponent>> cir) {
        if (!PocketShulkerHelper.isShulkerBox(stack)) {
            return;
        }
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        if (contents != null && contents.nonEmptyItemCopyStream().findAny().isPresent()) {
            cir.setReturnValue(Optional.of(new ShulkerTooltipComponent(PocketShulkerHelper.readContents(stack))));
        }
    }
}
