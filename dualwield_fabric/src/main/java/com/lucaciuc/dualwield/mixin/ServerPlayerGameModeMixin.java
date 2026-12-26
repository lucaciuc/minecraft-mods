package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.dualwield.DualMelee;
import com.lucaciuc.dualwield.DualTools;
import com.lucaciuc.dualwield.PairState;
import com.lucaciuc.dualwield.PairUser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
    /** Two tools wear out in turns. */
    @WrapOperation(
            method = "destroyBlock",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;mineBlock(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)V")
    )
    private void dualwield$shareWear(ItemStack tool, Level level, BlockState block, BlockPos pos, Player player, Operation<Void> original) {
        if (!DualTools.bothFit(player, block)) {
            original.call(tool, level, block, pos, player);
            return;
        }
        PairState state = PairUser.state(player);
        boolean offHand = state.offMinesNext;
        state.offMinesNext = !offHand;
        if (offHand) {
            DualMelee.withOffHand(player, () -> original.call(player.getMainHandItem(), level, block, pos, player));
        } else {
            original.call(tool, level, block, pos, player);
        }
    }
}
