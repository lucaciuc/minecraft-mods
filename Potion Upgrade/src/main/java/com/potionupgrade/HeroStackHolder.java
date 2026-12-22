package com.potionupgrade;

/**
 * Duck interface mixed onto {@link net.minecraft.world.entity.player.Player} to persist stacked raid
 * victories and the permanent Omen X worldwide Hero of the Village aura.
 */
public interface HeroStackHolder {
    int potionupgrade$getHeroWins();

    void potionupgrade$setHeroWins(int wins);

    double potionupgrade$getHeroPriceFactor();

    void potionupgrade$setHeroPriceFactor(double factor);

    boolean potionupgrade$hasWorldHero();

    void potionupgrade$setWorldHero(boolean worldHero);
}
