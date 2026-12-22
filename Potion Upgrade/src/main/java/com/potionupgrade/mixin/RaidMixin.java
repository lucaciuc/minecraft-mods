package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.potionupgrade.HeroStacking;
import com.potionupgrade.PotionUpgrades;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.UUID;

/**
 * Extends Raid Omen scaling from Level V to Level X, stacks Hero of the Village across repeat wins,
 * and prevents silent vanilla raid cancellations when players die/respawn across border chunks:
 * <ul>
 *   <li>Raises max raid omen level to 10 and scales raider enchantment odds up to 100%.</li>
 *   <li>Compounds Hero of the Village discounts &amp; villager gifts on consecutive wins.</li>
 *   <li>Pauses {@code Raid.tick} unless the raid center is entity-ticking (fixes border-chunk raider detachment
 *       when View Distance &gt; Simulation Distance).</li>
 *   <li>Retries wave spawn search after 5s instead of silently calling {@code stop()} when {@code failCount &gt; 5}.</li>
 *   <li>Holds final {@code VICTORY} payout briefly (up to 60s) if a participating hero is currently on the death screen.</li>
 * </ul>
 */
@Mixin(Raid.class)
public abstract class RaidMixin {
    @Unique
    private static final int MAX_DEAD_HERO_WAIT_TICKS = 1200; // 60 seconds

    @Shadow
    private BlockPos center;

    @Shadow
    private int raidCooldownTicks;

    @Shadow
    private int postRaidTicks;

    @Shadow
    @Final
    private Set<UUID> heroesOfTheVillage;

    @Unique
    private int potionupgrade$deadHeroWaitTicks = 0;

    @Shadow
    public abstract int getRaidOmenLevel();

    @ModifyReturnValue(method = "getMaxRaidOmenLevel", at = @At("RETURN"))
    private int potionupgrade$raiseMaxRaidOmenLevel(int original) {
        return Math.max(original, PotionUpgrades.MAX_AMPLIFIER + 1);
    }

    @ModifyReturnValue(method = "getEnchantOdds", at = @At("RETURN"))
    private float potionupgrade$scaleHighLevelEnchantOdds(float original) {
        int level = this.getRaidOmenLevel();
        if (level >= 6) {
            return Math.min(1.0f, 0.75f + (level - 5) * 0.05f);
        }
        return original;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void potionupgrade$waitForDeadHeroBeforeVictory(ServerLevel level, CallbackInfo ci) {
        if (this.postRaidTicks >= 39 && this.potionupgrade$deadHeroWaitTicks < MAX_DEAD_HERO_WAIT_TICKS) {
            if (potionupgrade$hasDeadOnlineHero(level)) {
                this.postRaidTicks = 38;
                this.potionupgrade$deadHeroWaitTicks++;
            }
        }
    }

    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;hasChunkAt(Lnet/minecraft/core/BlockPos;)Z"
            )
    )
    private boolean potionupgrade$requireEntityTickingChunk(
            ServerLevel level,
            BlockPos pos,
            Operation<Boolean> original
    ) {
        return original.call(level, pos) && level.isPositionEntityTicking(pos);
    }

    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/raid/Raid;stop()V",
                    ordinal = 3
            )
    )
    private void potionupgrade$retryInsteadOfCancellingOnSpawnFail(
            Raid self,
            Operation<Void> original,
            @Local(argsOnly = true) ServerLevel level
    ) {
        if (level.isVillage(this.center)) {
            this.raidCooldownTicks = Math.max(this.raidCooldownTicks, 100);
            return;
        }
        original.call(self);
    }

    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"
            )
    )
    private boolean potionupgrade$stackHeroOfTheVillage(
            LivingEntity entity,
            MobEffectInstance effect,
            Operation<Boolean> original
    ) {
        if (entity instanceof Player player && effect.is(MobEffects.HERO_OF_THE_VILLAGE)) {
            MobEffectInstance stacked = HeroStacking.recordVictoryAndBuildEffect(player, effect);
            return original.call(entity, stacked);
        }
        return original.call(entity, effect);
    }

    @Unique
    private boolean potionupgrade$hasDeadOnlineHero(ServerLevel level) {
        if (this.heroesOfTheVillage.isEmpty()) return false;
        var players = level.getServer().getPlayerList();
        for (UUID uuid : this.heroesOfTheVillage) {
            ServerPlayer player = players.getPlayer(uuid);
            if (player != null && !player.isAlive()) {
                return true;
            }
        }
        return false;
    }
}
