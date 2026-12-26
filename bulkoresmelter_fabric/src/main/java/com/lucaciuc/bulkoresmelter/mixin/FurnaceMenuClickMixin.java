package com.lucaciuc.bulkoresmelter.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.lucaciuc.bulkoresmelter.FurnaceXpCollector;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;

/** Wraps a whole furnace-screen click, including the collect-from-all-furnaces step that runs after it. */
@Mixin(AbstractContainerMenu.class)
public abstract class FurnaceMenuClickMixin {
    @WrapMethod(method = "clicked")
    private void bulkoresmelter$oneXpOrbPerClick(
            int slotIndex, int button, ContainerInput input, Player player, Operation<Void> original
    ) {
        if (!((Object) this instanceof AbstractFurnaceMenu)
                || !(player instanceof ServerPlayer serverPlayer)
                || !FurnaceXpCollector.begin()) {
            original.call(slotIndex, button, input, player);
            return;
        }
        try {
            original.call(slotIndex, button, input, player);
        } finally {
            FurnaceXpCollector.finish(serverPlayer);
        }
    }
}
