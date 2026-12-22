package com.potionupgrade;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;

/**
 * Compound Hero of the Village stacking, extended Omen VI-X durations, and the Omen X
 * progression:
 * <ul>
 *   <li>Duration: Omen I-V = 40m (vanilla), VI = 50m, VII = 65m, VIII = 80m, IX = 100m, X = 120m (2 hours).</li>
 *   <li>1st Omen X win: the 120m Hero X buff is immune to Milk, Totems of Undying, and Death/Respawn,
 *       AND permanently unlocks a Worldwide Hero Aura (30% off + 1x villager gifts in ANY village forever).</li>
 *   <li>5th Omen X win (lifetime): upgrades to Permanent Hero of the Village X (infinite duration,
 *       Milk/Totem/Death-proof, 99.9% max discount, 5x villager gifts, and fast cooldowns forever in every village).</li>
 *   <li>Compound stacking: repeat victories while Hero is active multiply the remaining price factor.</li>
 * </ul>
 */
public final class HeroStacking {
    public static final int OMEN_X_WINS_FOR_PERMANENT_HERO_X = 5;

    private static final int TICKS_PER_MINUTE = 1200;
    private static final int HERO_DURATION_TICKS = 40 * TICKS_PER_MINUTE; // 40 min (vanilla, Omen I-V)
    private static final double PERMANENT_WORLD_HERO_DISCOUNT = 0.30; // Hero I (30% off) everywhere permanently after 1st Omen X win
    private static final double PERMANENT_HERO_X_DISCOUNT = 0.999; // 5-win stacked Omen X max discount (99.9% off)
    private static final int MAX_GIFT_ROLLS = 5;
    private static final int MIN_GIFT_COOLDOWN_TICKS = 200; // 10 seconds

    private HeroStacking() {
    }

    /**
     * Hero of the Village duration in ticks:
     * Omen I-V = 40m (vanilla), VI = 50m, VII = 65m, VIII = 80m, IX = 100m, X = 120m (2 hours).
     */
    public static int durationForHeroLevel(int heroLevel) {
        if (heroLevel <= 5) return HERO_DURATION_TICKS;
        return switch (heroLevel) {
            case 6 -> 50 * TICKS_PER_MINUTE;
            case 7 -> 65 * TICKS_PER_MINUTE;
            case 8 -> 80 * TICKS_PER_MINUTE;
            case 9 -> 100 * TICKS_PER_MINUTE;
            default -> 120 * TICKS_PER_MINUTE; // Omen X (10+) = 120 minutes!
        };
    }

    public static double baseDiscountForAmplifier(int amplifier) {
        return Math.clamp(0.30 + 0.0625 * Math.max(0, amplifier), 0.0, 0.99);
    }

    /** True if {@code player} has permanently unlocked the Omen X Worldwide Hero aura (1+ Omen X wins). */
    public static boolean hasPermanentWorldHero(Player player) {
        return player instanceof HeroStackHolder holder && holder.potionupgrade$hasWorldHero();
    }

    /** True if {@code player} has permanently unlocked Hero of the Village X (5+ lifetime Omen X wins). */
    public static boolean hasPermanentHeroX(Player player) {
        return player instanceof HeroStackHolder holder
                && holder.potionupgrade$getOmenXWins() >= OMEN_X_WINS_FOR_PERMANENT_HERO_X;
    }

    /** Lifetime count of Omen X (Level 10+) raid victories for {@code player}. */
    public static int getOmenXWins(Player player) {
        return player instanceof HeroStackHolder holder ? holder.potionupgrade$getOmenXWins() : 0;
    }

    /** Builds an infinite-duration Hero of the Village X effect matching vanilla raid visibility flags. */
    public static MobEffectInstance buildPermanentHeroXEffect() {
        return new MobEffectInstance(
                MobEffects.HERO_OF_THE_VILLAGE,
                MobEffectInstance.INFINITE_DURATION,
                PotionUpgrades.MAX_AMPLIFIER,
                false,
                false,
                true
        );
    }

    /** True if {@code heroEffect} is an Omen X (Level 10+) Hero buff protected from Milk, Totems, and Death. */
    public static boolean isProtectedOmenXHero(Player player, MobEffectInstance heroEffect) {
        return heroEffect != null
                && heroEffect.is(MobEffects.HERO_OF_THE_VILLAGE)
                && heroEffect.getAmplifier() >= PotionUpgrades.MAX_AMPLIFIER;
    }

    /**
     * Records a raid victory for {@code player}, compounding discounts if Hero is already active,
     * scaling duration for Omen VI-X (120m at Omen X wins 1-4), unlocking the permanent Worldwide
     * Hero aura on the 1st Omen X win, and unlocking permanent Hero of the Village X on the 5th win.
     */
    public static MobEffectInstance recordVictoryAndBuildEffect(Player player, MobEffectInstance incoming) {
        MobEffectInstance existing = player.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        int incomingAmp = incoming.getAmplifier();
        boolean isIncomingOmenX = incomingAmp >= PotionUpgrades.MAX_AMPLIFIER;
        double raidDiscount = baseDiscountForAmplifier(incomingAmp);

        int keptAmp = incomingAmp;
        int wins = 1;
        double priceFactor = 1.0 - raidDiscount;
        int omenXWins = 0;
        boolean unlockedWorldHeroNow = false;
        boolean unlockedPermanentHeroXNow = false;
        boolean hasPermaHeroX = false;

        if (player instanceof HeroStackHolder holder) {
            if (existing != null) {
                keptAmp = Math.max(existing.getAmplifier(), incomingAmp);
                int prevWins = holder.potionupgrade$getHeroWins();
                double prevFactor = holder.potionupgrade$getHeroPriceFactor();
                if (prevWins <= 0 || prevFactor >= 1.0) {
                    prevWins = 1;
                    prevFactor = 1.0 - baseDiscountForAmplifier(existing.getAmplifier());
                }
                wins = prevWins + 1;
                priceFactor = Math.max(0.0, prevFactor * (1.0 - raidDiscount));
            }

            if (isIncomingOmenX) {
                omenXWins = holder.potionupgrade$getOmenXWins() + 1;
                holder.potionupgrade$setOmenXWins(omenXWins);

                // 1st Omen X win permanently unlocks the Worldwide Hero Aura (30% off + 1x gifts).
                if (!holder.potionupgrade$hasWorldHero()) {
                    holder.potionupgrade$setWorldHero(true);
                    unlockedWorldHeroNow = true;
                }
                if (omenXWins == OMEN_X_WINS_FOR_PERMANENT_HERO_X) {
                    unlockedPermanentHeroXNow = true;
                }
            } else {
                omenXWins = holder.potionupgrade$getOmenXWins();
            }

            hasPermaHeroX = omenXWins >= OMEN_X_WINS_FOR_PERMANENT_HERO_X;
            if (hasPermaHeroX) {
                keptAmp = Math.max(keptAmp, PotionUpgrades.MAX_AMPLIFIER);
                wins = Math.max(wins, OMEN_X_WINS_FOR_PERMANENT_HERO_X);
                priceFactor = Math.min(priceFactor, 1.0 - PERMANENT_HERO_X_DISCOUNT);
                holder.potionupgrade$setWorldHero(true);
            }

            holder.potionupgrade$setHeroWins(wins);
            holder.potionupgrade$setHeroPriceFactor(priceFactor);
        }

        int targetDuration;
        if (hasPermaHeroX) {
            targetDuration = MobEffectInstance.INFINITE_DURATION;
        } else {
            targetDuration = Math.max(durationForHeroLevel(keptAmp + 1), incoming.getDuration());
            if (existing != null && !existing.isInfiniteDuration()) {
                targetDuration = Math.max(targetDuration, existing.getDuration());
            }
        }

        if (player instanceof ServerPlayer serverPlayer) {
            double totalDiscountPct = Math.min(99.9, (1.0 - priceFactor) * 100.0);
            int giftRolls = computeGiftRolls(keptAmp + 1, wins);
            String discountStr = String.format(Locale.ROOT, "%.1f%%", totalDiscountPct);
            String durationStr = hasPermaHeroX
                    ? " | Duration: Permanent"
                    : " | Duration: " + Math.round(targetDuration / (float) TICKS_PER_MINUTE) + "m";
            boolean isOmenX = (keptAmp >= PotionUpgrades.MAX_AMPLIFIER);
            String omenXTag = isOmenX ? " (Milk & Death-Proof)" : "";
            String msg = wins > 1
                    ? "Hero of the Village x" + wins + "! Villager discount: " + discountStr + " | Villager gifts: " + giftRolls + "x" + durationStr + omenXTag
                    : "Hero of the Village! Villager discount: " + discountStr + (giftRolls > 1 ? " | Villager gifts: " + giftRolls + "x" : "") + durationStr + omenXTag;
            serverPlayer.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.GOLD));

            if (isIncomingOmenX) {
                if (unlockedWorldHeroNow && !unlockedPermanentHeroXNow) {
                    int remaining = OMEN_X_WINS_FOR_PERMANENT_HERO_X - omenXWins;
                    serverPlayer.sendSystemMessage(Component.literal(
                            "★ Omen X Mastery (" + omenXWins + "/" + OMEN_X_WINS_FOR_PERMANENT_HERO_X
                                    + "): Permanent Worldwide Hero Aura unlocked! Win " + remaining
                                    + " more Omen X raid" + (remaining == 1 ? "" : "s") + " for Permanent Hero X."
                    ).withStyle(ChatFormatting.AQUA));
                } else if (unlockedPermanentHeroXNow) {
                    serverPlayer.sendSystemMessage(Component.literal(
                            "★ Omen X Mastery (" + OMEN_X_WINS_FOR_PERMANENT_HERO_X + "/" + OMEN_X_WINS_FOR_PERMANENT_HERO_X
                                    + "): PERMANENT HERO OF THE VILLAGE X UNLOCKED! 99.9% max discount, 5x gifts & fast cooldowns forever in every village."
                    ).withStyle(ChatFormatting.LIGHT_PURPLE));
                } else if (omenXWins < OMEN_X_WINS_FOR_PERMANENT_HERO_X) {
                    int remaining = OMEN_X_WINS_FOR_PERMANENT_HERO_X - omenXWins;
                    serverPlayer.sendSystemMessage(Component.literal(
                            "★ Omen X Mastery (" + omenXWins + "/" + OMEN_X_WINS_FOR_PERMANENT_HERO_X
                                    + "): Win " + remaining + " more Omen X raid" + (remaining == 1 ? "" : "s")
                                    + " for Permanent Hero X!"
                    ).withStyle(ChatFormatting.AQUA));
                }
            }
        }

        return new MobEffectInstance(
                MobEffects.HERO_OF_THE_VILLAGE,
                targetDuration,
                keptAmp,
                incoming.isAmbient(),
                incoming.isVisible(),
                incoming.showIcon()
        );
    }

    /**
     * Returns the effective villager trade discount:
     * - After 5 lifetime Omen X wins: permanent 99.9% max stacked Hero X discount everywhere.
     * - While Hero of the Village is active: full stacked discount (86.25% -> 99.9% at Omen X).
     * - After it expires: permanent 30% worldwide Hero discount if Omen X was conquered once.
     */
    public static double getEffectiveDiscount(Player player, double vanillaDiscount) {
        if (hasPermanentHeroX(player)) {
            return Math.max(vanillaDiscount, PERMANENT_HERO_X_DISCOUNT);
        }
        if (!player.hasEffect(MobEffects.HERO_OF_THE_VILLAGE)) {
            resetIfPresent(player);
            if (hasPermanentWorldHero(player)) {
                return Math.max(vanillaDiscount, PERMANENT_WORLD_HERO_DISCOUNT);
            }
            return vanillaDiscount;
        }
        if (player instanceof HeroStackHolder holder && holder.potionupgrade$getHeroWins() >= 2) {
            double stacked = 1.0 - holder.potionupgrade$getHeroPriceFactor();
            return Math.max(vanillaDiscount, Math.min(0.999, stacked));
        }
        return vanillaDiscount;
    }

    /** Number of gift loot-table rolls a villager throws to {@code target} per gift event (1..5). */
    public static int getGiftRolls(LivingEntity target) {
        if (!(target instanceof Player player)) return 1;
        if (hasPermanentHeroX(player)) {
            return MAX_GIFT_ROLLS;
        }
        MobEffectInstance effect = player.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        if (effect == null) {
            resetIfPresent(player);
            return 1; // Permanent World Hero still gets normal 1x gifts in any village!
        }
        int heroLevel = effect.getAmplifier() + 1;
        int wins = (player instanceof HeroStackHolder holder && holder.potionupgrade$getHeroWins() > 0)
                ? holder.potionupgrade$getHeroWins()
                : 1;
        return computeGiftRolls(heroLevel, wins);
    }

    private static int computeGiftRolls(int heroLevel, int wins) {
        int levelBonus = heroLevel >= 6 ? 1 : 0;
        return Math.clamp(wins + levelBonus, 1, MAX_GIFT_ROLLS);
    }

    /** Shortens the delay between villager Hero gifts based on active Hero level and win streak. */
    public static int scaleGiftCooldown(int vanillaTicks, LivingEntity recipient) {
        if (!(recipient instanceof Player player)) return vanillaTicks;
        if (hasPermanentHeroX(player)) {
            int storedWins = (player instanceof HeroStackHolder holder) ? holder.potionupgrade$getHeroWins() : 0;
            int wins = Math.max(storedWins, OMEN_X_WINS_FOR_PERMANENT_HERO_X);
            double divisor = wins + 0.5;
            return Math.max(MIN_GIFT_COOLDOWN_TICKS, (int) Math.round(vanillaTicks / divisor));
        }
        MobEffectInstance effect = player.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        if (effect == null) {
            resetIfPresent(player);
            return vanillaTicks;
        }
        int heroLevel = effect.getAmplifier() + 1;
        int wins = (player instanceof HeroStackHolder holder && holder.potionupgrade$getHeroWins() > 0)
                ? holder.potionupgrade$getHeroWins()
                : 1;
        double divisor = wins + (heroLevel >= 6 ? 0.5 : 0.0);
        if (divisor <= 1.0) return vanillaTicks;
        return Math.max(MIN_GIFT_COOLDOWN_TICKS, (int) Math.round(vanillaTicks / divisor));
    }

    private static void resetIfPresent(Player player) {
        if (player instanceof HeroStackHolder holder && holder.potionupgrade$getHeroWins() != 0) {
            holder.potionupgrade$setHeroWins(0);
            holder.potionupgrade$setHeroPriceFactor(1.0);
        }
    }
}
