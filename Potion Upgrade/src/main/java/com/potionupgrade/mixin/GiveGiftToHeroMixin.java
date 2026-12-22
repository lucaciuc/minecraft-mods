package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.potionupgrade.HeroStacking;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.behavior.GiveGiftToHero;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Rewards high-level and stacked Hero of the Village victories with extra villager gifts and shorter cooldowns. */
@Mixin(GiveGiftToHero.class)
public abstract class GiveGiftToHeroMixin {

    @Shadow
    private static ResourceKey<LootTable> getLootTableToThrow(Villager villager) {
        throw new AssertionError();
    }

    @ModifyReturnValue(method = "isHero", at = @At("RETURN"))
    private boolean potionupgrade$recognizePermanentWorldHero(boolean original, Player player) {
        return original || HeroStacking.hasPermanentWorldHero(player) || HeroStacking.hasPermanentHeroX(player);
    }

    @Inject(method = "throwGift", at = @At("TAIL"))
    private void potionupgrade$throwExtraHeroGifts(ServerLevel level, Villager villager, LivingEntity target, CallbackInfo ci) {
        int totalRolls = HeroStacking.getGiftRolls(target);
        if (totalRolls <= 1) return;

        ResourceKey<LootTable> lootTable = getLootTableToThrow(villager);
        for (int i = 1; i < totalRolls; i++) {
            villager.dropFromGiftLootTable(
                    level,
                    lootTable,
                    (srv, stack) -> BehaviorUtils.throwItem(villager, stack, target.position())
            );
        }
    }

    @WrapOperation(
            method = "stop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/villager/Villager;J)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/GiveGiftToHero;calculateTimeUntilNextGift(Lnet/minecraft/server/level/ServerLevel;)I"
            )
    )
    private int potionupgrade$scaleGiftCooldown(
            ServerLevel level,
            Operation<Integer> original,
            @Local(argsOnly = true) Villager villager
    ) {
        int vanillaTicks = original.call(level);
        LivingEntity recipient = villager.getBrain()
                .getMemory(MemoryModuleType.INTERACTION_TARGET)
                .orElse(null);
        return HeroStacking.scaleGiftCooldown(vanillaTicks, recipient);
    }
}
