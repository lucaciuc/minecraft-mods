package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.potionupgrade.PotionUpgrades;
import com.potionupgrade.UpgradeRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.BrewingInput;
import net.minecraft.world.item.crafting.BrewingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipePropertySet;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(BrewingStandBlockEntity.class)
public abstract class BrewingStandBlockEntityMixin {
    @Unique
    private static final int EXTRA_INGREDIENT_SLOT = 5;
    @Unique
    private static final int[] DUAL_SLOTS_FOR_UP = new int[]{3, EXTRA_INGREDIENT_SLOT};
    @Unique
    private static final int[] DUAL_SLOTS_FOR_DOWN = new int[]{0, 1, 2, 3, EXTRA_INGREDIENT_SLOT};

    @Shadow
    private NonNullList<ItemStack> items;

    @Shadow
    private int brewTime;

    @Shadow
    private Item ingredient;

    @Shadow
    @Final
    private RecipeManager.CachedCheck<BrewingInput, BrewingRecipe> quickCheck;

    @Shadow
    protected abstract NonNullList<ItemStack> getItems();

    @Unique
    private Item potionupgrade$ingredient2 = Items.AIR;

    /**
     * Expands the Brewing Stand inventory from 5 slots to 6 slots (0-2 bottles, 3 ingredient 1, 4 fuel, 5 ingredient 2).
     * Existing 5-slot stands in saved worlds load cleanly with slot 5 initialized to EMPTY, and Lithium's
     * stack-list tracking automatically observes all 6 slots.
     */
    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"
            ),
            index = 0
    )
    private int potionupgrade$expandItemsSize(int size) {
        return 6;
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void potionupgrade$restoreSecondIngredient(ValueInput input, CallbackInfo ci) {
        if (this.brewTime > 0 && this.items.size() > EXTRA_INGREDIENT_SLOT) {
            this.potionupgrade$ingredient2 = this.items.get(EXTRA_INGREDIENT_SLOT).getItem();
        } else {
            this.potionupgrade$ingredient2 = Items.AIR;
        }
    }

    /** Dual-slot brewability: brews whenever EITHER slot 3 OR slot 5 (or both!) can process any bottle. */
    @Inject(method = "isBrewable", at = @At("HEAD"), cancellable = true)
    private static void potionupgrade$dualIsBrewable(
            ServerLevel level,
            BrewingStandBlockEntity stand,
            CallbackInfoReturnable<Boolean> cir
    ) {
        NonNullList<ItemStack> items = ((BrewingStandBlockEntityMixin) (Object) stand).getItems();
        boolean can1 = potionupgrade$canBrewWith(level, stand, items, items.get(3));
        boolean can2 = items.size() > EXTRA_INGREDIENT_SLOT
                && potionupgrade$canBrewWith(level, stand, items, items.get(EXTRA_INGREDIENT_SLOT));
        cir.setReturnValue(can1 || can2);
    }

    /**
     * Dual-slot simultaneous brewing: applies both top ingredient slots in a single brew cycle
     * (e.g., Glowstone + Redstone at the same time, or chained Nether Wart + Blaze Powder in either order).
     * An ingredient slot is only consumed if it actually modifies at least one bottle.
     */
    @Inject(method = "doBrew", at = @At("HEAD"), cancellable = true)
    private static void potionupgrade$dualDoBrew(
            ServerLevel level,
            BlockPos pos,
            BrewingStandBlockEntity stand,
            CallbackInfo ci
    ) {
        NonNullList<ItemStack> items = ((BrewingStandBlockEntityMixin) (Object) stand).getItems();
        boolean hasSlot2 = items.size() > EXTRA_INGREDIENT_SLOT;
        boolean applied1 = potionupgrade$applySlot(level, pos, stand, items, 3);
        boolean applied2 = hasSlot2 && potionupgrade$applySlot(level, pos, stand, items, EXTRA_INGREDIENT_SLOT);
        // Support reverse-order chained recipes (e.g. Blaze Powder in slot 3 + Nether Wart in slot 5)
        if (!applied1 && applied2) {
            potionupgrade$applySlot(level, pos, stand, items, 3);
        }
        level.levelEvent(1035, pos, 0);
        ci.cancel();
    }

    /** Records the 2nd ingredient slot's item alongside vanilla's ingredient field when a brew cycle starts. */
    @Inject(
            method = "serverTick",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;ingredient:Lnet/minecraft/world/item/Item;",
                    opcode = Opcodes.PUTFIELD,
                    shift = At.Shift.AFTER
            )
    )
    private static void potionupgrade$recordSecondIngredient(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            BrewingStandBlockEntity stand,
            CallbackInfo ci
    ) {
        BrewingStandBlockEntityMixin self = (BrewingStandBlockEntityMixin) (Object) stand;
        self.potionupgrade$ingredient2 = self.items.size() > EXTRA_INGREDIENT_SLOT
                ? self.items.get(EXTRA_INGREDIENT_SLOT).getItem()
                : Items.AIR;
    }

    /**
     * Keeps brewing active when either top ingredient slot is being used, and allows adding a second
     * ingredient mid-brew without resetting progress or wasting Blaze fuel.
     */
    @WrapOperation(
            method = "serverTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;is(Ljava/lang/Object;)Z"
            )
    )
    private static boolean potionupgrade$keepBrewingWithDualIngredients(
            ItemStack slot3Stack,
            Object expectedIngredient1,
            Operation<Boolean> original,
            @Local(argsOnly = true) BrewingStandBlockEntity stand
    ) {
        BrewingStandBlockEntityMixin self = (BrewingStandBlockEntityMixin) (Object) stand;
        ItemStack slot5Stack = self.items.size() > EXTRA_INGREDIENT_SLOT
                ? self.items.get(EXTRA_INGREDIENT_SLOT)
                : ItemStack.EMPTY;
        Item ing1 = self.ingredient;
        Item ing2 = self.potionupgrade$ingredient2;

        boolean had1 = ing1 != null && ing1 != Items.AIR;
        boolean had2 = ing2 != null && ing2 != Items.AIR;
        boolean kept1 = had1 && original.call(slot3Stack, ing1);
        boolean kept2 = had2 && slot5Stack.is(ing2);

        if (kept1 || kept2) {
            if (!had1 && !slot3Stack.isEmpty()) {
                self.ingredient = slot3Stack.getItem();
            }
            if (!had2 && !slot5Stack.isEmpty()) {
                self.potionupgrade$ingredient2 = slot5Stack.getItem();
            }
            return true;
        }
        return false;
    }

    /** Lets slot 5 (Ingredient 2) accept all brewing reagents + Emerald just like slot 3. */
    @Inject(method = "canPlaceItem", at = @At("HEAD"), cancellable = true)
    private void potionupgrade$canPlaceExtraIngredient(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (slot == EXTRA_INGREDIENT_SLOT) {
            Level lvl = ((BrewingStandBlockEntity) (Object) this).getLevel();
            if (lvl == null) {
                cir.setReturnValue(false);
                return;
            }
            boolean ok = lvl.recipeAccess().propertySet(RecipePropertySet.BREWING_REAGENTS).test(stack)
                    || PotionUpgrades.isCustomReagent(stack);
            cir.setReturnValue(ok);
        }
    }

    /** Lets slot 3 (and hoppers) accept custom reagents (Emerald & Glass Bottle), which aren't vanilla brewing reagents. */
    @WrapOperation(
            method = "canPlaceItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/crafting/RecipePropertySet;test(Lnet/minecraft/world/item/ItemStack;)Z"
            )
    )
    private boolean potionupgrade$acceptLuckIngredient(RecipePropertySet reagents, ItemStack stack, Operation<Boolean> original) {
        return original.call(reagents, stack) || PotionUpgrades.isCustomReagent(stack);
    }

    /** Exposes both top ingredient slots (3 & 5) to hoppers from above, and glass-bottle remainders from below. */
    @ModifyReturnValue(method = "getSlotsForFace", at = @At("RETURN"))
    private int[] potionupgrade$exposeDualSlotsForHoppers(int[] original, Direction direction) {
        if (direction == Direction.UP) {
            return DUAL_SLOTS_FOR_UP;
        }
        if (direction == Direction.DOWN) {
            return DUAL_SLOTS_FOR_DOWN;
        }
        return original;
    }

    /**
     * Prevents hoppers underneath from pulling active reagents out of slots 3 or 5, and keeps
     * Glass Bottles from being sucked out while Splash Potions are waiting to be reverted.
     */
    @Inject(method = "canTakeItemThroughFace", at = @At("HEAD"), cancellable = true)
    private void potionupgrade$canTakeExtraIngredient(
            int slot,
            ItemStack stack,
            Direction direction,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (slot == 3 || slot == EXTRA_INGREDIENT_SLOT) {
            cir.setReturnValue(stack.is(Items.GLASS_BOTTLE) && !this.potionupgrade$hasSplashBottle());
        }
    }

    @Unique
    private boolean potionupgrade$hasSplashBottle() {
        for (int i = 0; i < 3; i++) {
            if (this.items.get(i).is(Items.SPLASH_POTION)) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private static boolean potionupgrade$isValidReagent(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return level.recipeAccess().propertySet(RecipePropertySet.BREWING_REAGENTS).test(stack)
                || PotionUpgrades.isCustomReagent(stack);
    }

    @Unique
    private static Optional<RecipeHolder<BrewingRecipe>> potionupgrade$findRecipe(
            ServerLevel level,
            BrewingStandBlockEntity stand,
            ItemStack bottle,
            ItemStack reagent
    ) {
        Optional<ItemStack> custom = PotionUpgrades.brew(bottle, reagent);
        if (custom.isPresent()) {
            return Optional.of(new RecipeHolder<>(UpgradeRecipe.KEY, new UpgradeRecipe(custom.get())));
        }
        BrewingStandBlockEntityMixin self = (BrewingStandBlockEntityMixin) (Object) stand;
        return self.quickCheck.getRecipeFor(new BrewingInput(bottle, reagent), level);
    }

    @Unique
    private static boolean potionupgrade$canBrewWith(
            ServerLevel level,
            BrewingStandBlockEntity stand,
            NonNullList<ItemStack> items,
            ItemStack reagent
    ) {
        if (!potionupgrade$isValidReagent(level, reagent)) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            ItemStack bottle = items.get(i);
            if (!bottle.isEmpty() && potionupgrade$findRecipe(level, stand, bottle, reagent).isPresent()) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private static boolean potionupgrade$applySlot(
            ServerLevel level,
            BlockPos pos,
            BrewingStandBlockEntity stand,
            NonNullList<ItemStack> items,
            int slotIndex
    ) {
        ItemStack reagent = items.get(slotIndex);
        if (!potionupgrade$isValidReagent(level, reagent)) {
            return false;
        }
        boolean anyChanged = false;
        for (int i = 0; i < 3; i++) {
            ItemStack bottle = items.get(i);
            if (bottle.isEmpty()) {
                continue;
            }
            BrewingInput input = new BrewingInput(bottle, reagent);
            Optional<RecipeHolder<BrewingRecipe>> recipe = potionupgrade$findRecipe(level, stand, bottle, reagent);
            if (recipe.isPresent()) {
                items.set(i, recipe.get().value().assemble(input));
                anyChanged = true;
            }
        }
        if (!anyChanged) {
            return false;
        }

        ItemStackTemplate remainder = reagent.getItem().getCraftingRemainder();
        reagent.shrink(1);
        if (remainder != null) {
            if (reagent.isEmpty()) {
                reagent = remainder.create();
            } else {
                Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), remainder.create());
            }
        }
        items.set(slotIndex, reagent);
        return true;
    }
}
