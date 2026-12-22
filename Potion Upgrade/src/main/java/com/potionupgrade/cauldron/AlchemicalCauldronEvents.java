package com.potionupgrade.cauldron;

import com.potionupgrade.PotionUpgradeMod;
import com.potionupgrade.PotionUpgrades;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Hooks right-clicks on vanilla empty and water cauldrons so players can:
 * <ul>
 *   <li>Attune a full {@link Blocks#WATER_CAULDRON} with an {@link Items#AMETHYST_SHARD} (ready for 1 -> 3 dilution).</li>
 *   <li>Pour any clonable potion directly into an empty {@link Blocks#CAULDRON} (1 -> 1 storage, refillable with Amethyst).</li>
 * </ul>
 */
public final class AlchemicalCauldronEvents {
    private AlchemicalCauldronEvents() {
    }

    public static void register() {
        UseBlockCallback.EVENT.register(AlchemicalCauldronEvents::onUseBlock);
    }

    private static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (player.isSpectator()) return InteractionResult.PASS;

        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return InteractionResult.PASS;

        // 1. Full Water Cauldron + Amethyst Shard -> Attuned Alchemical Cauldron (ready for 1 -> 3 dilution)
        if (state.is(Blocks.WATER_CAULDRON) && stack.is(Items.AMETHYST_SHARD)) {
            int waterLevel = state.getValue(LayeredCauldronBlock.LEVEL);
            if (waterLevel < LayeredCauldronBlock.MAX_FILL_LEVEL) {
                if (!level.isClientSide()) {
                    player.sendOverlayMessage(Component.translatable("message.potionupgrade.cauldron.need_full_water"));
                }
                return InteractionResult.SUCCESS;
            }

            if (!level.isClientSide()) {
                stack.consume(1, player);
                BlockState attunedState = PotionUpgradeMod.POTION_CAULDRON.defaultBlockState()
                        .setValue(PotionCauldronBlock.LEVEL, LayeredCauldronBlock.MAX_FILL_LEVEL)
                        .setValue(PotionCauldronBlock.ATTUNED, true);
                level.setBlock(pos, attunedState, Block.UPDATE_ALL);
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 1.0f);
                PotionCauldronBlock.spawnBurst(level, pos, attunedState, PotionCauldronBlockEntity.AMETHYST_ATTUNED_COLOR, true);
                level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos);
                player.sendOverlayMessage(Component.translatable("message.potionupgrade.cauldron.attuned"));
            }
            return InteractionResult.SUCCESS;
        }

        // 2. Empty Cauldron + any clonable potion -> Level 1 Potion Cauldron (returns empty Glass Bottle)
        if (state.is(Blocks.CAULDRON) && PotionUpgrades.isClonablePotion(stack)) {
            if (!level.isClientSide()) {
                ItemStack sourceCopy = stack.copyWithCount(1);
                BlockState potionState = PotionUpgradeMod.POTION_CAULDRON.defaultBlockState()
                        .setValue(PotionCauldronBlock.LEVEL, 1)
                        .setValue(PotionCauldronBlock.ATTUNED, false);
                level.setBlock(pos, potionState, Block.UPDATE_ALL);
                if (level.getBlockEntity(pos) instanceof PotionCauldronBlockEntity be) {
                    be.setPotion(sourceCopy);
                }
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                level.playSound(null, pos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f);
                PotionCauldronBlock.spawnBurst(level, pos, potionState, PotionUpgrades.getPotionLiquidColor(sourceCopy), false);
                level.gameEvent(player, GameEvent.FLUID_PLACE, pos);
            }
            return InteractionResult.SUCCESS;
        }

        return InteractionResult.PASS;
    }
}
