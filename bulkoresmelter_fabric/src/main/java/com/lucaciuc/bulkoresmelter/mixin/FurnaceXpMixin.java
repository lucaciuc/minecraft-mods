package com.lucaciuc.bulkoresmelter.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.bulkoresmelter.FurnaceXpCollector;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractFurnaceBlockEntity.class)
public abstract class FurnaceXpMixin {
    /** XP released by a furnace-screen click goes into the click's single orb; a broken furnace still drops it normally. */
    @WrapOperation(
            method = "createExperience",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ExperienceOrb;award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V"
            )
    )
    private static void bulkoresmelter$collectXp(ServerLevel level, Vec3 position, int amount, Operation<Void> original) {
        if (!FurnaceXpCollector.collect(amount)) {
            original.call(level, position, amount);
        }
    }
}
