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
 * Preserves the permanent Omen X Worldwide Hero aura, lifetime Omen X win count, and permanent
 * Hero of the Village X unlock across Death/Respawn and End-portal travel, and restores an active
 * 120-minute Omen X Hero of the Village X buff (with exact remaining time and stacked win discount)
 * when respawning after death.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void potionupgrade$preserveOmenXHeroAcrossRespawn(ServerPlayer oldPlayer, boolean alive, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (!(oldPlayer instanceof HeroStackHolder oldHolder) || !(self instanceof HeroStackHolder newHolder)) {
            return;
        }

        // Permanent Omen X Worldwide Hero aura and lifetime Omen X win count ALWAYS survive death & End portals
        if (oldHolder.potionupgrade$hasWorldHero()) {
            newHolder.potionupgrade$setWorldHero(true);
        }
        newHolder.potionupgrade$setOmenXWins(oldHolder.potionupgrade$getOmenXWins());

        // 5+ Omen X wins: permanent infinite-duration Hero of the Village X ALWAYS survives death & End portals
        if (HeroStacking.hasPermanentHeroX(oldPlayer)) {
            newHolder.potionupgrade$setHeroWins(Math.max(
                    oldHolder.potionupgrade$getHeroWins(),
                    HeroStacking.OMEN_X_WINS_FOR_PERMANENT_HERO_X
            ));
            newHolder.potionupgrade$setHeroPriceFactor(Math.min(oldHolder.potionupgrade$getHeroPriceFactor(), 0.001));
            MobEffectInstance current = self.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
            if (!alive
                    || current == null
                    || !current.isInfiniteDuration()
                    || current.getAmplifier() < com.potionupgrade.PotionUpgrades.MAX_AMPLIFIER) {
                self.addEffect(HeroStacking.buildPermanentHeroXEffect());
            }
            return;
        }

        if (alive) {
            // End-portal return: preserve active Hero win streak too
            newHolder.potionupgrade$setHeroWins(oldHolder.potionupgrade$getHeroWins());
            newHolder.potionupgrade$setHeroPriceFactor(oldHolder.potionupgrade$getHeroPriceFactor());
            return;
        }

        // Death & Respawn (Omen X wins 1-4): restore active 120m Omen X Hero buff + remaining timer + stacked discount
        MobEffectInstance oldHero = oldPlayer.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        if (HeroStacking.isProtectedOmenXHero(oldPlayer, oldHero)) {
            newHolder.potionupgrade$setHeroWins(oldHolder.potionupgrade$getHeroWins());
            newHolder.potionupgrade$setHeroPriceFactor(oldHolder.potionupgrade$getHeroPriceFactor());
            self.addEffect(new MobEffectInstance(oldHero));
        }
    }
}
