package com.potionupgrade.mixin;

import com.potionupgrade.HeroStackHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stores and persists stacked Hero of the Village raid victories and Omen X worldwide Hero status on each player. */
@Mixin(Player.class)
public abstract class PlayerMixin implements HeroStackHolder {
    @Unique
    private int potionupgrade$heroWins = 0;

    @Unique
    private double potionupgrade$heroPriceFactor = 1.0;

    @Unique
    private boolean potionupgrade$worldHero = false;

    @Unique
    private int potionupgrade$omenXWins = 0;

    @Override
    public int potionupgrade$getHeroWins() {
        return this.potionupgrade$heroWins;
    }

    @Override
    public void potionupgrade$setHeroWins(int wins) {
        this.potionupgrade$heroWins = Math.max(0, wins);
    }

    @Override
    public double potionupgrade$getHeroPriceFactor() {
        return this.potionupgrade$heroPriceFactor;
    }

    @Override
    public void potionupgrade$setHeroPriceFactor(double factor) {
        this.potionupgrade$heroPriceFactor = Math.clamp(factor, 0.0, 1.0);
    }

    @Override
    public boolean potionupgrade$hasWorldHero() {
        return this.potionupgrade$worldHero;
    }

    @Override
    public void potionupgrade$setWorldHero(boolean worldHero) {
        this.potionupgrade$worldHero = worldHero;
    }

    @Override
    public int potionupgrade$getOmenXWins() {
        return this.potionupgrade$omenXWins;
    }

    @Override
    public void potionupgrade$setOmenXWins(int wins) {
        this.potionupgrade$omenXWins = Math.max(0, wins);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void potionupgrade$saveHeroStack(ValueOutput output, CallbackInfo ci) {
        if (this.potionupgrade$heroWins > 0) {
            output.putInt("potionupgrade_hero_wins", this.potionupgrade$heroWins);
            output.putDouble("potionupgrade_hero_price_factor", this.potionupgrade$heroPriceFactor);
        }
        if (this.potionupgrade$worldHero) {
            output.putBoolean("potionupgrade_world_hero", true);
        }
        if (this.potionupgrade$omenXWins > 0) {
            output.putInt("potionupgrade_omen_x_wins", this.potionupgrade$omenXWins);
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void potionupgrade$loadHeroStack(ValueInput input, CallbackInfo ci) {
        this.potionupgrade$heroWins = Math.max(0, input.getIntOr("potionupgrade_hero_wins", 0));
        this.potionupgrade$heroPriceFactor = Math.clamp(input.getDoubleOr("potionupgrade_hero_price_factor", 1.0), 0.0, 1.0);
        this.potionupgrade$worldHero = input.getBooleanOr("potionupgrade_world_hero", false);
        int loadedOmenXWins = input.getIntOr("potionupgrade_omen_x_wins", -1);
        this.potionupgrade$omenXWins = loadedOmenXWins < 0
                ? (this.potionupgrade$worldHero ? 1 : 0)
                : Math.max(0, loadedOmenXWins);
    }
}
