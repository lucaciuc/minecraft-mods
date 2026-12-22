package com.truesilktouch.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.truesilktouch.TrueSilkTouchHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Restores Silk-Touched Spawner, Trial Spawner, and Suspicious Sand/Gravel NBT on Survival placement. */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {

    @ModifyReturnValue(method = "updateCustomBlockEntityTag", at = @At("RETURN"))
    private static boolean truesilktouch$restoreBeOnPlace(
            boolean original,
            Level level,
            Player player,
            BlockPos pos,
            ItemStack stack
    ) {
        return TrueSilkTouchHelper.restorePlacedBlockEntity(level, pos, stack) || original;
    }
}
