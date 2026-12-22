package com.truesilktouch.mixin;

import com.truesilktouch.TrueSilkTouchHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses Spawner XP drops when harvested with Silk Touch so players cannot farm infinite XP. */
@Mixin(SpawnerBlock.class)
public abstract class SpawnerBlockMixin {

    @Inject(method = "spawnAfterBreak", at = @At("HEAD"), cancellable = true)
    private void truesilktouch$skipXpOnSilkTouch(
            BlockState state,
            ServerLevel level,
            BlockPos pos,
            ItemStack tool,
            boolean dropExperience,
            Entity breaker,
            CallbackInfo ci
    ) {
        if (TrueSilkTouchHelper.hasSilkTouch(tool, level) && TrueSilkTouchHelper.isPickaxe(tool)) {
            ci.cancel();
        }
    }
}
