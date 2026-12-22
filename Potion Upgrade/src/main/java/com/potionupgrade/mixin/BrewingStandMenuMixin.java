package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.potionupgrade.ExtraIngredientSlot;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeAccess;
import net.minecraft.world.item.crafting.RecipePropertySet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BrewingStandMenu.class)
public abstract class BrewingStandMenuMixin extends AbstractContainerMenu {
    @Unique
    private static final int EXTRA_CONTAINER_SLOT = 5;
    @Unique
    private static final int EXTRA_MENU_SLOT = 41;

    @Shadow
    @Final
    private Container brewingStand;

    protected BrewingStandMenuMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    /** Expands the client-side SimpleContainer created by MenuType.BREWING_STAND from 5 to 6 slots. */
    @WrapOperation(
            method = "<init>(ILnet/minecraft/world/entity/player/Inventory;)V",
            at = @At(
                    value = "NEW",
                    target = "(I)Lnet/minecraft/world/SimpleContainer;"
            )
    )
    private static SimpleContainer potionupgrade$expandClientContainer(int size, Operation<SimpleContainer> original) {
        return original.call(6);
    }

    /**
     * Adds Ingredient 2 as menu slot 41 (container slot 5) at (108, 17), mirrored cleanly across the
     * brew progress arrow from Ingredient 1 at (79, 17) while preserving vanilla player inventory indices 5..40.
     */
    @Inject(
            method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/Container;Lnet/minecraft/world/inventory/ContainerData;)V",
            at = @At("TAIL")
    )
    private void potionupgrade$addExtraIngredientSlot(
            int containerId,
            Inventory playerInventory,
            Container container,
            ContainerData data,
            CallbackInfo ci
    ) {
        if (this.brewingStand.getContainerSize() > EXTRA_CONTAINER_SLOT) {
            RecipeAccess recipeAccess = playerInventory.player.level().recipeAccess();
            RecipePropertySet reagents = recipeAccess.propertySet(RecipePropertySet.BREWING_REAGENTS);
            this.addSlot(new ExtraIngredientSlot(reagents, this.brewingStand, EXTRA_CONTAINER_SLOT, 108, 17));
        }
    }

    /** Handles shift-clicking items out of Ingredient 2 (menu slot 41) back into the player's inventory. */
    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void potionupgrade$quickMoveFromExtraSlot(Player player, int slotIndex, CallbackInfoReturnable<ItemStack> cir) {
        if (slotIndex == EXTRA_MENU_SLOT && this.slots.size() > EXTRA_MENU_SLOT) {
            Slot slot = this.slots.get(EXTRA_MENU_SLOT);
            if (slot == null || !slot.hasItem()) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            ItemStack stack = slot.getItem();
            ItemStack copy = stack.copy();
            if (!this.moveItemStackTo(stack, 5, 41, true)) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            slot.onQuickCraft(stack, copy);
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if (stack.getCount() == copy.getCount()) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            slot.onTake(player, copy);
            cir.setReturnValue(copy);
        }
    }

    /**
     * When shift-clicking an ingredient from player inventory, tries Ingredient 1 (slot 3) first and
     * automatically overflows into Ingredient 2 (menu slot 41) if slot 3 is occupied or full.
     */
    @WrapOperation(
            method = "quickMoveStack",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/inventory/BrewingStandMenu;moveItemStackTo(Lnet/minecraft/world/item/ItemStack;IIZ)Z"
            )
    )
    private boolean potionupgrade$quickMoveToDualIngredients(
            BrewingStandMenu instance,
            ItemStack stack,
            int startIndex,
            int endIndex,
            boolean reverseDirection,
            Operation<Boolean> original
    ) {
        boolean moved = original.call(instance, stack, startIndex, endIndex, reverseDirection);
        if (startIndex == 3 && endIndex == 4 && !stack.isEmpty() && this.slots.size() > EXTRA_MENU_SLOT) {
            moved |= original.call(instance, stack, EXTRA_MENU_SLOT, EXTRA_MENU_SLOT + 1, false);
        }
        return moved;
    }
}
