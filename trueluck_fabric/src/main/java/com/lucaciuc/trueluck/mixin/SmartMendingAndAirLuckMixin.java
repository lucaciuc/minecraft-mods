package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.function.Predicate;

@Mixin(ExperienceOrb.class)
public abstract class SmartMendingAndAirLuckMixin {
    /**
     * With positive Luck, Mending prefers the player's most damaged equipped item instead of picking randomly.
     */
    @WrapOperation(
            method = "repairPlayerItems",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getRandomItemWith(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Ljava/util/Optional;"
            )
    )
    private Optional<EnchantedItemInUse> trueluck$smartMending(
            DataComponentType<?> component,
            LivingEntity entity,
            Predicate<ItemStack> filter,
            Operation<Optional<EnchantedItemInUse>> original,
            @Local(argsOnly = true) ServerPlayer player
    ) {
        if (player != null) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                float smartChance = Math.min(1.0f, luck * 0.15f);
                if (player.getRandom().nextFloat() < smartChance) {
                    EquipmentSlot bestSlot = null;
                    ItemStack bestStack = null;
                    float worstRatio = 2.0f;
                    for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                        ItemStack stack = player.getItemBySlot(slot);
                        if (!stack.isEmpty() && filter.test(stack) && stack.isDamageableItem() && stack.isDamaged()
                                && EnchantmentHelper.has(stack, component)) {
                            float ratio = 1.0f - ((float) stack.getDamageValue() / (float) stack.getMaxDamage());
                            if (ratio < worstRatio) {
                                worstRatio = ratio;
                                bestSlot = slot;
                                bestStack = stack;
                            }
                        }
                    }
                    if (bestStack != null && bestSlot != null) {
                        return Optional.of(new EnchantedItemInUse(bestStack, bestSlot, player));
                    }
                }
            }
        }
        return original.call(component, entity, filter);
    }
}
