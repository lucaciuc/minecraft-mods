package com.potionupgrade.mixin;

import com.potionupgrade.HeroStackHolder;
import com.potionupgrade.HeroStacking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Preserves the permanent Omen X Worldwide Hero aura across Death/Respawn and End-portal travel,
 * AND restores an active 120-minute Omen X Hero of the Village X buff (with exact remaining time
 * and stacked win discount) when respawning after death.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void potionupgrade$preserveOmenXHeroAcrossRespawn(ServerPlayer oldPlayer, boolean alive, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (!(oldPlayer instanceof HeroStackHolder oldHolder) || !(self instanceof HeroStackHolder newHolder)) {
            return;
        }

        // Permanent Omen X Worldwide Hero aura ALWAYS survives death and End-portal transitions
        if (oldHolder.potionupgrade$hasWorldHero()) {
            newHolder.potionupgrade$setWorldHero(true);
        }

        if (alive) {
            // End-portal return: preserve active Hero win streak too
            newHolder.potionupgrade$setHeroWins(oldHolder.potionupgrade$getHeroWins());
            newHolder.potionupgrade$setHeroPriceFactor(oldHolder.potionupgrade$getHeroPriceFactor());
            return;
        }

        // Death & Respawn: restore active Omen X (Level 10+) Hero buff + remaining timer + stacked discount
        MobEffectInstance oldHero = oldPlayer.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        if (HeroStacking.isProtectedOmenXHero(oldPlayer, oldHero)) {
            newHolder.potionupgrade$setHeroWins(oldHolder.potionupgrade$getHeroWins());
            newHolder.potionupgrade$setHeroPriceFactor(oldHolder.potionupgrade$getHeroPriceFactor());
            self.addEffect(new MobEffectInstance(oldHero));
        }
    }
}
