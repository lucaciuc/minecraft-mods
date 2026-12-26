package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.animal.equine.ZombieHorse;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ZombieHorse.class)
public abstract class ZombieHorseMixin {
    /** Adds the golden foods that put horses in the mood. Red Mushrooms only tame and heal. */
    @ModifyReturnValue(method = "isFood", at = @At("RETURN"))
    private boolean rarehorsebreeding$goldenFood(boolean original, ItemStack food) {
        return original || food.is(ItemTags.HORSE_TEMPT_ITEMS);
    }
}
