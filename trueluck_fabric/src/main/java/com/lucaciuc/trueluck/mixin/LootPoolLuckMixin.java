package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntry;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

@Mixin(LootPool.class)
public abstract class LootPoolLuckMixin {
    @Shadow
    @Final
    private List<LootPoolEntryContainer> entries;

    @Shadow
    @Final
    private Optional<Holder<LootItemCondition>> condition;

    @Shadow
    @Final
    private Optional<Holder<LootItemFunction>> modifier;

    @Shadow
    protected abstract void addRandomItem(Consumer<ItemStack> consumer, LootContext context);

    @Inject(method = "addRandomItem", at = @At("HEAD"), cancellable = true)
    private void trueluck$shiftRarityWeights(Consumer<ItemStack> consumer, LootContext context, CallbackInfo ci) {
        float luck = context.getLuck();
        if (luck <= 0.0f || TrueLuckHelper.IS_FISHING_LOOT.get()) {
            return;
        }
        List<LootPoolEntry> expanded = new ArrayList<>();
        List<Integer> rawWeights = new ArrayList<>();
        int minWeight = Integer.MAX_VALUE;
        int maxWeight = 0;

        for (LootPoolEntryContainer container : this.entries) {
            container.expand(context, entry -> {
                int w = entry.getWeight(luck);
                if (w > 0) {
                    expanded.add(entry);
                    rawWeights.add(w);
                }
            });
        }

        int size = expanded.size();
        if (size <= 1) {
            return;
        }
        for (int w : rawWeights) {
            if (w < minWeight) minWeight = w;
            if (w > maxWeight) maxWeight = w;
        }
        if (minWeight >= maxWeight) {
            return;
        }

        int totalAdjusted = 0;
        int[] adjustedWeights = new int[size];
        for (int i = 0; i < size; i++) {
            int adj = TrueLuckHelper.adjustWeightForRarity(rawWeights.get(i), maxWeight, luck);
            adjustedWeights[i] = adj;
            totalAdjusted += adj;
        }
        if (totalAdjusted <= 0) {
            return;
        }

        int roll = context.getRandom().nextInt(totalAdjusted);
        for (int i = 0; i < size; i++) {
            roll -= adjustedWeights[i];
            if (roll < 0) {
                expanded.get(i).createItemStack(consumer, context);
                ci.cancel();
                return;
            }
        }
        ci.cancel();
    }

    /**
     * Scales single-entry stackable entity drops (e.g., Ghast Tears, Gunpowder, Blaze Rods, Ender Pearls)
     * that lack random_chance conditions. Never duplicates unstackable items (music discs, totems, nether stars)
     * or placeable blocks.
     */
    @ModifyVariable(method = "addRandomItems", at = @At("HEAD"), argsOnly = true, index = 1)
    private Consumer<ItemStack> trueluck$scaleSingleEntryEntityDrops(Consumer<ItemStack> consumer, Consumer<ItemStack> origConsumer, LootContext context) {
        float luck = context.getLuck();
        if (luck <= 0.0f
                || TrueLuckHelper.IS_FISHING_LOOT.get()
                || this.entries.size() != 1
                || context.hasParameter(LootContextParams.BLOCK_STATE)
                || !context.hasParameter(LootContextParams.DAMAGE_SOURCE)) {
            return consumer;
        }
        // Only boost unconditional single-entry pools (leaves skull/rare chance pools to RandomChance mixins).
        if (this.condition.isPresent()) {
            return consumer;
        }
        float bonusChance = Math.min(0.75f, luck * 0.06f);
        return stack -> {
            if (TrueLuckHelper.isSafeBonusDropStack(stack) && context.getRandom().nextFloat() < bonusChance) {
                int extra = 1;
                if (luck >= 10.0f && context.getRandom().nextFloat() < 0.35f) {
                    extra = 2;
                }
                int space = stack.getMaxStackSize() - stack.getCount();
                if (space > 0) {
                    stack.grow(Math.min(extra, space));
                }
            }
            consumer.accept(stack);
        };
    }

    @Inject(method = "addRandomItems", at = @At("TAIL"))
    private void trueluck$grantBonusRolls(Consumer<ItemStack> consumer, LootContext context, CallbackInfo ci) {
        float luck = context.getLuck();
        if (luck <= 0.0f || TrueLuckHelper.IS_FISHING_LOOT.get()) {
            return;
        }
        // Bonus rolls on multi-entry non-block loot pools (chests, vaults, bartering, archaeology, gifts, mob tables).
        if (this.entries.size() < 2 || context.hasParameter(LootContextParams.BLOCK_STATE)) {
            return;
        }
        if (this.condition.isPresent() && !this.condition.get().value().test(context)) {
            return;
        }
        RandomSource random = context.getRandom();
        int bonusRolls = TrueLuckHelper.computeBonusLootRolls(luck, random);
        if (bonusRolls <= 0) {
            return;
        }
        Consumer<ItemStack> decorated = LootItemFunction.decorate(this.modifier, consumer, context);
        for (int i = 0; i < bonusRolls; i++) {
            this.addRandomItem(decorated, context);
        }
    }
}
