package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AnvilMenu.class)
public abstract class AnvilMenuLuckMixin {
    @WrapOperation(
            method = "lambda$onTake$0",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/AnvilBlock;damage(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"
            )
    )
    private static BlockState trueluck$reduceAnvilDamage(
            BlockState state,
            Operation<BlockState> original,
            @Local(argsOnly = true) Player player
    ) {
        if (player != null) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                float saveChance = Math.min(0.60f, luck * 0.06f);
                if (player.getRandom().nextFloat() < saveChance) {
                    return state;
                }
            }
        }
        return original.call(state);
    }
}
