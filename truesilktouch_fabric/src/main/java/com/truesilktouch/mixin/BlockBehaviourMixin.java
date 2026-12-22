package com.truesilktouch.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.truesilktouch.TrueSilkTouchHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Makes Reinforced Deepslate mineable at Obsidian-like speed when using a Silk Touch pickaxe. */
@Mixin(BlockBehaviour.class)
public abstract class BlockBehaviourMixin {

    @ModifyReturnValue(method = "getDestroyProgress", at = @At("RETURN"))
    private float truesilktouch$practicalReinforcedDeepslateSpeed(
            float original,
            BlockState state,
            Player player,
            BlockGetter level,
            BlockPos pos
    ) {
        if (state.is(Blocks.REINFORCED_DEEPSLATE)) {
            ItemStack mainHand = player.getMainHandItem();
            if (TrueSilkTouchHelper.isPickaxe(mainHand) && TrueSilkTouchHelper.hasSilkTouch(mainHand, player.level())) {
                float speed = player.getDestroySpeed(Blocks.OBSIDIAN.defaultBlockState());
                return Math.max(original, speed / 50.0f / 30.0f);
            }
        }
        return original;
    }
}
