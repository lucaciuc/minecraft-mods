package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(Block.class)
public abstract class BlockDropsLuckMixin {
    @WrapOperation(
            method = "getDrops(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemInstance;)Ljava/util/List;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;getDrops(Lnet/minecraft/world/level/storage/loot/LootParams$Builder;)Ljava/util/List;"
            )
    )
    private static List<ItemStack> trueluck$passBlockDropLuck(
            BlockState state,
            LootParams.Builder builder,
            Operation<List<ItemStack>> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Entity entity,
            @Local(argsOnly = true) ItemInstance tool
    ) {
        if (entity instanceof Player player) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                builder.withLuck(luck);
            }
            List<ItemStack> drops = original.call(state, builder);
            if (luck > 0.0f && !drops.isEmpty() && TrueLuckHelper.isLuckBonusHarvestBlock(state)) {
                boolean hasSilkTouch = false;
                if (tool instanceof ItemStack stack && !stack.isEmpty()) {
                    var silkHolder = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.SILK_TOUCH);
                    hasSilkTouch = silkHolder.isPresent() && EnchantmentHelper.getItemEnchantmentLevel(silkHolder.get(), stack) > 0;
                }
                if (!hasSilkTouch) {
                    float bonusChance = Math.min(0.50f, luck * 0.05f);
                    if (level.getRandom().nextFloat() < bonusChance) {
                        for (ItemStack drop : drops) {
                            if (TrueLuckHelper.isSafeBonusDropStack(drop)) {
                                drop.grow(1);
                                break;
                            }
                        }
                    }
                }
            }
            return drops;
        }
        // Natural leaf decay (no breaking entity): pass nearest lucky player's Luck within 24m.
        if (entity == null && state.is(BlockTags.LEAVES)) {
            float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 24.0);
            if (luck > 0.0f) {
                builder.withLuck(luck);
            }
        }
        return original.call(state, builder);
    }
}
