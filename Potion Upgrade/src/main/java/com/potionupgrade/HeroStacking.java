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
 * exclusive Legendary Worldwide Hero aura:
 * <ul>
 *   <li>Duration: Omen I-V = 40m (vanilla), VI = 50m, VII = 65m, VIII = 80m, IX = 100m, X = 120m (2 hours).</li>
 *   <li>Omen X exclusive: the 120m Hero X buff is immune to Milk, Totems of Undying, and Death/Respawn,
 *       AND permanently unlocks a Worldwide Hero Aura (30% off + villager gifts in ANY village forever).</li>
 *   <li>Compound stacking: repeat victories while Hero is active multiply the remaining price factor.</li>
 * </ul>
 */
public final class HeroStacking {
    private static final int TICKS_PER_MINUTE = 1200;
    private static final int HERO_DURATION_TICKS = 40 * TICKS_PER_MINUTE; // 40 min (vanilla, Omen I-V)
    private static final double PERMANENT_WORLD_HERO_DISCOUNT = 0.30; // Hero I (30% off) everywhere permanently after Omen X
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

    /** True if {@code player} has permanently unlocked the Omen X Worldwide Hero aura. */
    public static boolean hasPermanentWorldHero(Player player) {
        return player instanceof HeroStackHolder holder && holder.potionupgrade$hasWorldHero();
    }

    /** True if {@code heroEffect} is an Omen X (Level 10+) Hero buff protected from Milk, Totems, and Death. */
    public static boolean isProtectedOmenXHero(Player player, MobEffectInstance heroEffect) {
        return heroEffect != null
                && heroEffect.is(MobEffects.HERO_OF_THE_VILLAGE)
                && heroEffect.getAmplifier() >= PotionUpgrades.MAX_AMPLIFIER;
    }

    /**
     * Records a raid victory for {@code player}, compounding discounts if Hero is already active,
     * scaling duration for Omen VI-X (120m at Omen X), and unlocking the permanent Worldwide Hero
     * aura on Omen X victory.
     */
    public static MobEffectInstance recordVictoryAndBuildEffect(Player player, MobEffectInstance incoming) {
        MobEffectInstance existing = player.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
        int incomingAmp = incoming.getAmplifier();
        double raidDiscount = baseDiscountForAmplifier(incomingAmp);

        int keptAmp = incomingAmp;
        int wins = 1;
        double priceFactor = 1.0 - raidDiscount;
        boolean unlockedWorldHeroNow = false;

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
            holder.potionupgrade$setHeroWins(wins);
            holder.potionupgrade$setHeroPriceFactor(priceFactor);

            // Omen X (Level 10, amplifier 9) permanently unlocks the Worldwide Hero Aura!
            if (incomingAmp >= PotionUpgrades.MAX_AMPLIFIER && !holder.potionupgrade$hasWorldHero()) {
                holder.potionupgrade$setWorldHero(true);
                unlockedWorldHeroNow = true;
            }
        }

        int targetDuration = Math.max(durationForHeroLevel(keptAmp + 1), incoming.getDuration());
        if (existing != null) {
            targetDuration = Math.max(targetDuration, existing.getDuration());
        }
        int durationMinutes = Math.round(targetDuration / (float) TICKS_PER_MINUTE);

        if (player instanceof ServerPlayer serverPlayer) {
            double totalDiscountPct = Math.min(99.9, (1.0 - priceFactor) * 100.0);
            int giftRolls = computeGiftRolls(keptAmp + 1, wins);
            String discountStr = String.format(Locale.ROOT, "%.1f%%", totalDiscountPct);
            String durationStr = " | Duration: " + durationMinutes + "m";
            boolean isOmenX = (keptAmp >= PotionUpgrades.MAX_AMPLIFIER);
            String omenXTag = isOmenX ? " (Milk & Death-Proof)" : "";
            String msg = wins > 1
                    ? "Hero of the Village x" + wins + "! Villager discount: " + discountStr + " | Villager gifts: " + giftRolls + "x" + durationStr + omenXTag
                    : "Hero of the Village! Villager discount: " + discountStr + (giftRolls > 1 ? " | Villager gifts: " + giftRolls + "x" : "") + durationStr + omenXTag;
            serverPlayer.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.GOLD));

            if (unlockedWorldHeroNow) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "★ Omen X Mastery Unlocked: Permanent Worldwide Hero Aura! Every village now honors you forever."
                ).withStyle(ChatFormatting.AQUA));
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
     * - While Hero of the Village is active: full stacked discount (86.25% -> 99.7% at Omen X).
     * - After it expires: permanent 30% worldwide Hero discount if Omen X was conquered.
     */
    public static double getEffectiveDiscount(Player player, double vanillaDiscount) {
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
