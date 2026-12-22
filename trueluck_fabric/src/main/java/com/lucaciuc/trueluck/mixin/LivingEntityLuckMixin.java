package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BiConsumer;

@Mixin(LivingEntity.class)
public abstract class LivingEntityLuckMixin {
    /**
     * Grants players with positive Luck a gentle bonus chance to preserve underwater air supply (like extra Respiration).
     */
    @Inject(method = "decreaseAirSupply", at = @At("HEAD"), cancellable = true)
    private void trueluck$respirationLuckBonus(int air, CallbackInfoReturnable<Integer> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self instanceof Player player) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                double saveChance = Math.min(0.35, luck * 0.035);
                if (player.getRandom().nextDouble() < saveChance) {
                    cir.setReturnValue(air);
                }
            }
        }
    }

    /**
     * Injects nearest player's positive Luck into Gift loot tables (Cat morning gifts, Hero of the Village, Sniffer digging).
     */
    @WrapOperation(
            method = "lambda$dropFromGiftLootTable$0",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;create(Lnet/minecraft/util/context/ContextKeySet;)Lnet/minecraft/world/level/storage/loot/LootParams;"
            )
    )
    private LootParams trueluck$passGiftLuck(LootParams.Builder builder, ContextKeySet keySet, Operation<LootParams> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 24.0);
        if (luck > 0.0f) {
            builder.withLuck(luck);
        }
        return original.call(builder, keySet);
    }

    /**
     * Gives Sniffers a chance to dig up a bonus 2nd ancient seed near lucky players.
     */
    @ModifyVariable(method = "dropFromGiftLootTable", at = @At("HEAD"), argsOnly = true, index = 3)
    private BiConsumer<ServerLevel, ItemStack> trueluck$bonusSnifferSeed(
            BiConsumer<ServerLevel, ItemStack> consumer,
            ServerLevel level,
            ResourceKey<LootTable> lootTable,
            BiConsumer<ServerLevel, ItemStack> origConsumer
    ) {
        if (!BuiltInLootTables.SNIFFER_DIGGING.equals(lootTable)) {
            return consumer;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, self, 24.0);
        if (luck <= 0.0f) {
            return consumer;
        }
        float bonusChance = Math.min(0.50f, luck * 0.05f);
        return (lvl, stack) -> {
            if (!stack.isEmpty() && stack.getCount() < stack.getMaxStackSize() && lvl.getRandom().nextFloat() < bonusChance) {
                stack.grow(1);
            }
            consumer.accept(lvl, stack);
        };
    }

    /**
     * Injects nearest player's positive Luck into Shearing loot tables (Sheep wool, Mooshroom, Bogged, Snow Golem).
     */
    @WrapOperation(
            method = "lambda$dropFromShearingLootTable$0",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;create(Lnet/minecraft/util/context/ContextKeySet;)Lnet/minecraft/world/level/storage/loot/LootParams;"
            )
    )
    private LootParams trueluck$passShearingLuck(LootParams.Builder builder, ContextKeySet keySet, Operation<LootParams> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 12.0);
        if (luck > 0.0f) {
            builder.withLuck(luck);
        }
        return original.call(builder, keySet);
    }

    /**
     * Chance for +1 bonus wool/mushroom when shearing near a lucky player.
     */
    @ModifyVariable(method = "dropFromShearingLootTable", at = @At("HEAD"), argsOnly = true, index = 4)
    private BiConsumer<ServerLevel, ItemStack> trueluck$bonusShearingDrop(
            BiConsumer<ServerLevel, ItemStack> consumer,
            ServerLevel level,
            ResourceKey<LootTable> lootTable,
            ItemInstance tool,
            BiConsumer<ServerLevel, ItemStack> origConsumer
    ) {
        LivingEntity self = (LivingEntity) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, self, 12.0);
        if (luck <= 0.0f) {
            return consumer;
        }
        float bonusChance = Math.min(0.60f, luck * 0.06f);
        return (lvl, stack) -> {
            if (!stack.isEmpty() && stack.getMaxStackSize() > 1 && stack.getCount() < stack.getMaxStackSize()
                    && lvl.getRandom().nextFloat() < bonusChance) {
                stack.grow(1);
            }
            consumer.accept(lvl, stack);
        };
    }
}
