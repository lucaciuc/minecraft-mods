package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * Enhances {@link EnchantRandomlyFunction} deterministically using {@code context.getRandom()} and
 * {@code context.getLuck()} so Villager Trade predictions (e.g. Trade Predictor) stay 100% synced:
 * <ul>
 *   <li>Villager trades: boosts rolled enchantment level (+1 chance) and discounts emerald cost.</li>
 *   <li>Non-villager loot (chests, fishing, archaeology): chance to reroll/avoid Curse enchantments.</li>
 * </ul>
 */
@Mixin(EnchantRandomlyFunction.class)
public abstract class EnchantRandomlyLuckMixin {
    @Shadow
    @Final
    private boolean includeAdditionalCostComponent;

    @WrapOperation(
            method = "run",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/functions/EnchantRandomlyFunction;enchantItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;"
            )
    )
    private ItemStack trueluck$avoidCursesOnLoot(
            EnchantRandomlyFunction self,
            ItemStack stack,
            Holder<Enchantment> chosen,
            LootContext context,
            Operation<ItemStack> original,
            @Local List<Holder<Enchantment>> candidates
    ) {
        float luck = context.getLuck();
        boolean isVillagerTrade = context.hasParameter(LootContextParams.ADDITIONAL_COST_COMPONENT_ALLOWED);

        if (luck > 0.0f && !isVillagerTrade && chosen.is(EnchantmentTags.CURSE) && candidates != null && candidates.size() > 1) {
            RandomSource random = context.getRandom();
            float avoidChance = Math.min(0.85f, luck * 0.085f);
            if (random.nextFloat() < avoidChance) {
                List<Holder<Enchantment>> nonCurses = candidates.stream()
                        .filter(h -> !h.is(EnchantmentTags.CURSE))
                        .toList();
                if (!nonCurses.isEmpty()) {
                    chosen = nonCurses.get(random.nextInt(nonCurses.size()));
                }
            }
        }

        return original.call(self, stack, chosen, context);
    }

    @WrapOperation(
            method = "enchantItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/Mth;nextInt(Lnet/minecraft/util/RandomSource;II)I"
            )
    )
    private int trueluck$boostTradeBookLevel(
            RandomSource random,
            int minLevel,
            int maxLevel,
            Operation<Integer> original,
            @Local(argsOnly = true) LootContext context
    ) {
        int rolled = original.call(random, minLevel, maxLevel);
        float luck = context.getLuck();
        if (luck > 0.0f
                && this.includeAdditionalCostComponent
                && context.hasParameter(LootContextParams.ADDITIONAL_COST_COMPONENT_ALLOWED)
                && rolled < maxLevel) {
            float bumpChance = Math.min(0.65f, luck * 0.06f);
            if (random.nextFloat() < bumpChance) {
                return rolled + 1;
            }
        }
        return rolled;
    }

    @ModifyReturnValue(method = "enchantItem", at = @At("RETURN"))
    private ItemStack trueluck$discountTradeBookCost(
            ItemStack result,
            ItemStack input,
            Holder<Enchantment> enchantment,
            LootContext context
    ) {
        float luck = context.getLuck();
        if (luck > 0.0f
                && this.includeAdditionalCostComponent
                && context.hasParameter(LootContextParams.ADDITIONAL_COST_COMPONENT_ALLOWED)) {
            Integer addCost = result.get(DataComponents.ADDITIONAL_TRADE_COST);
            if (addCost != null && addCost > 2) {
                int discount = Math.round(Math.min(luck, 20.0f) * 1.2f);
                result.set(DataComponents.ADDITIONAL_TRADE_COST, Math.clamp(addCost - discount, 2, addCost));
            }
        }
        return result;
    }
}
