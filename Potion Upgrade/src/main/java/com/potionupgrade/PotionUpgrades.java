package com.potionupgrade;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.OminousBottleAmplifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The brewing rules of the mod:
 * <ul>
 *   <li>Glowstone dust: +1 level on every effect that scales with level, up to level X ({@link #MAX_AMPLIFIER} = 9).</li>
 *   <li>Redstone dust: +{@link #DURATION_STEP_TICKS} (5 min) on every timed effect, up to {@link #MAX_DURATION_TICKS} (30 min).</li>
 *   <li>Emerald on Awkward Potion: brews a Potion of Luck (Luck I, 5:00).</li>
 *   <li>Fermented Spider Eye: corrupts Luck -> Bad Luck and preserves upgraded levels/durations on Night Vision -> Invisibility,
 *       Healing/Poison -> Harming, and Swiftness/Leaping -> Slowness.</li>
 *   <li>Gunpowder &amp; Dragon's Breath: converts upgraded, custom-effect, and Luck potions to Splash/Lingering while keeping
 *       custom item components (e.g. Anvil names).</li>
 * </ul>
 */
public final class PotionUpgrades {
    /** Amplifier 9 is shown as level X. */
    public static final int MAX_AMPLIFIER = 9;
    public static final int MAX_DURATION_TICKS = 30 * 60 * 20;
    public static final int DURATION_STEP_TICKS = 5 * 60 * 20;

    /** All status effects in Minecraft whose strength actually scales with amplifier. */
    private static final List<Holder<MobEffect>> LEVELED_EFFECTS = List.of(
            // Vanilla brewable leveled effects (plus Luck / Bad Luck)
            MobEffects.SPEED,
            MobEffects.SLOWNESS,
            MobEffects.STRENGTH,
            MobEffects.WEAKNESS,
            MobEffects.INSTANT_HEALTH,
            MobEffects.INSTANT_DAMAGE,
            MobEffects.JUMP_BOOST,
            MobEffects.POISON,
            MobEffects.REGENERATION,
            MobEffects.RESISTANCE,
            MobEffects.LUCK,
            MobEffects.UNLUCK,
            // Non-brewable leveled effects (from loot, commands, suspicious stew, or other mods)
            MobEffects.HASTE,
            MobEffects.MINING_FATIGUE,
            MobEffects.WITHER,
            MobEffects.HEALTH_BOOST,
            MobEffects.ABSORPTION,
            MobEffects.SATURATION,
            MobEffects.HUNGER,
            MobEffects.LEVITATION,
            MobEffects.BAD_OMEN,
            MobEffects.HERO_OF_THE_VILLAGE
    );

    /** Added to the brewing stand's accepted ingredients; brewed on an Awkward Potion to make Luck. */
    public static final Item LUCK_INGREDIENT = Items.EMERALD;

    /** Added to the brewing stand's accepted ingredients; brewed on any Splash Potion to revert it to a Normal Potion. */
    public static final Item REVERT_INGREDIENT = Items.GLASS_BOTTLE;

    /** True if {@code stack} is one of this mod's custom Brewing Stand reagents (Emerald or Glass Bottle). */
    public static boolean isCustomReagent(ItemStack stack) {
        return stack.is(LUCK_INGREDIENT) || stack.is(REVERT_INGREDIENT);
    }

    private PotionUpgrades() {
    }

    /**
     * @param bottle  the stack in one of the three bottle slots
     * @param reagent the stack in the ingredient slot
     * @return the brewed stack, or empty if this mod has no say (vanilla brewing then applies)
     */
    public static Optional<ItemStack> brew(ItemStack bottle, ItemStack reagent) {
        if (bottle.isEmpty() || reagent.isEmpty()) return Optional.empty();

        // Ominous Bottles store Bad Omen in OMINOUS_BOTTLE_AMPLIFIER rather than POTION_CONTENTS.
        // Glowstone Dust upgrades them +1 level per brew up to Bad Omen X (amplifier 9).
        if (bottle.is(Items.OMINOUS_BOTTLE)) {
            if (reagent.is(Items.GLOWSTONE_DUST)) {
                OminousBottleAmplifier current = bottle.getOrDefault(
                        DataComponents.OMINOUS_BOTTLE_AMPLIFIER,
                        new OminousBottleAmplifier(0)
                );
                if (current.value() >= MAX_AMPLIFIER) return Optional.empty();
                ItemStack result = bottle.copy();
                result.setCount(1);
                result.set(DataComponents.OMINOUS_BOTTLE_AMPLIFIER, new OminousBottleAmplifier(current.value() + 1));
                return Optional.of(result);
            }
            return Optional.empty();
        }

        // Reverse any Splash Potion back into a Normal Drinkable Potion with a Glass Bottle.
        // Scoped to SPLASH_POTION (not LINGERING_POTION) so Dragon's Breath's leftover Glass Bottle
        // can never accidentally undo freshly brewed Lingering Potions.
        if (bottle.is(Items.SPLASH_POTION) && reagent.is(REVERT_INGREDIENT)) {
            return Optional.of(convertForm(bottle, Items.POTION));
        }

        PotionContents contents = bottle.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return Optional.empty();

        // Luck can't be brewed in vanilla: an emerald on an Awkward Potion makes one (Luck I, 5:00).
        if (reagent.is(LUCK_INGREDIENT) && contents.is(Potions.AWKWARD)) {
            ItemStack luck = bottle.copy();
            luck.setCount(1);
            luck.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.LUCK));
            return Optional.of(luck);
        }

        if (!contents.hasEffects()) return Optional.empty();

        if (reagent.is(Items.GLOWSTONE_DUST)) return upgrade(bottle, contents, true);
        if (reagent.is(Items.REDSTONE)) return upgrade(bottle, contents, false);

        // Handle custom/upgraded potions and Potions.LUCK (which has zero vanilla Gunpowder/Dragon's Breath/FSE recipes).
        boolean customOrLuck = contents.potion().isEmpty()
                || !contents.customEffects().isEmpty()
                || contents.is(Potions.LUCK);

        if (reagent.is(Items.FERMENTED_SPIDER_EYE)
                && (customOrLuck || contents.is(Potions.STRONG_SWIFTNESS) || contents.is(Potions.STRONG_LEAPING))) {
            return corrupt(bottle, contents);
        }

        if (customOrLuck) {
            if (reagent.is(Items.GUNPOWDER) && bottle.is(Items.POTION)) {
                return Optional.of(convert(bottle, contents, Items.SPLASH_POTION));
            }
            if (reagent.is(Items.DRAGON_BREATH) && bottle.is(Items.SPLASH_POTION)) {
                return Optional.of(convert(bottle, contents, Items.LINGERING_POTION));
            }
        }
        return Optional.empty();
    }

    private static Optional<ItemStack> upgrade(ItemStack bottle, PotionContents contents, boolean raiseLevel) {
        List<MobEffectInstance> effects = new ArrayList<>();
        boolean changed = false;

        for (MobEffectInstance effect : contents.getAllEffects()) {
            MobEffectInstance next = effect;
            if (raiseLevel) {
                if (hasLevels(effect) && effect.getAmplifier() < MAX_AMPLIFIER) {
                    next = copy(effect, effect.getDuration(), effect.getAmplifier() + 1);
                }
            } else if (hasDuration(effect) && effect.getDuration() < MAX_DURATION_TICKS) {
                next = copy(effect, Math.min(MAX_DURATION_TICKS, effect.getDuration() + DURATION_STEP_TICKS), effect.getAmplifier());
            }
            changed |= next != effect;
            effects.add(next);
        }
        if (!changed) return Optional.empty();

        // Keep an explicit customName first, otherwise preserve the original potion's translation key ("swiftness").
        Optional<String> name = contents.customName().isPresent()
                ? contents.customName()
                : contents.potion().map(p -> p.value().name());

        ItemStack result = bottle.copy();
        result.setCount(1);
        result.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), contents.customColor(), effects, name));
        return Optional.of(result);
    }

    private static Optional<ItemStack> corrupt(ItemStack bottle, PotionContents contents) {
        List<MobEffectInstance> effects = new ArrayList<>();
        boolean changed = false;
        boolean allCorruptedToSameName = true;
        String sharedName = null;

        for (MobEffectInstance effect : contents.getAllEffects()) {
            CorruptionTarget target = corruptionFor(effect.getEffect());
            if (target == null) {
                effects.add(effect);
                allCorruptedToSameName = false;
                continue;
            }
            changed = true;
            if (sharedName == null) {
                sharedName = target.potionName;
            } else if (!sharedName.equals(target.potionName)) {
                allCorruptedToSameName = false;
            }

            // Instantaneous corrupted targets (e.g. Poison -> Instant Damage) must have 1-tick duration,
            // and non-leveled targets (Night Vision -> Invisibility) must reset amplifier to 0.
            int duration = target.effect.value().isInstantaneous() ? 1 : effect.getDuration();
            int amplifier = isLeveledEffect(target.effect) ? effect.getAmplifier() : 0;
            effects.add(new MobEffectInstance(
                    target.effect, duration, amplifier,
                    effect.isAmbient(), effect.isVisible(), effect.showIcon()
            ));
        }
        if (!changed) return Optional.empty();

        Optional<String> name = (allCorruptedToSameName && sharedName != null)
                ? Optional.of(sharedName)
                : (contents.customName().isPresent()
                ? contents.customName()
                : contents.potion().map(p -> p.value().name()));

        ItemStack result = bottle.copy();
        result.setCount(1);
        result.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), contents.customColor(), effects, name));
        return Optional.of(result);
    }

    private record CorruptionTarget(Holder<MobEffect> effect, String potionName) {}

    private static CorruptionTarget corruptionFor(Holder<MobEffect> effect) {
        MobEffect value = effect.value();
        if (value == MobEffects.NIGHT_VISION.value()) return new CorruptionTarget(MobEffects.INVISIBILITY, "invisibility");
        if (value == MobEffects.INSTANT_HEALTH.value()) return new CorruptionTarget(MobEffects.INSTANT_DAMAGE, "harming");
        if (value == MobEffects.POISON.value()) return new CorruptionTarget(MobEffects.INSTANT_DAMAGE, "harming");
        if (value == MobEffects.SPEED.value()) return new CorruptionTarget(MobEffects.SLOWNESS, "slowness");
        if (value == MobEffects.JUMP_BOOST.value()) return new CorruptionTarget(MobEffects.SLOWNESS, "slowness");
        if (value == MobEffects.LUCK.value()) return new CorruptionTarget(MobEffects.UNLUCK, "unluck");
        return null;
    }

    /** Preserves custom item components (Anvil names, lore, etc.) while switching to Splash or Lingering defaults. */
    public static ItemStack convertForm(ItemStack bottle, Item targetItem) {
        PotionContents contents = bottle.get(DataComponents.POTION_CONTENTS);
        ItemStack result = bottle.transmuteCopy(targetItem, 1);
        if (contents != null) {
            result.set(DataComponents.POTION_CONTENTS, contents);
        }
        return result;
    }

    private static ItemStack convert(ItemStack bottle, PotionContents contents, Item item) {
        ItemStack result = bottle.transmuteCopy(item, 1);
        result.set(DataComponents.POTION_CONTENTS, contents);
        return result;
    }

    /** True if {@code stack} is a potion with effects (normal/splash/lingering) or an Ominous Bottle. */
    public static boolean isClonablePotion(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.OMINOUS_BOTTLE)) return true;
        if (stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) {
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            return contents != null && contents.hasEffects();
        }
        return false;
    }

    /**
     * True if {@code stack} is an empty glass bottle or an effectless base bottle (Water, Awkward, Mundane, Thick).
     * Strictly disjoint from {@link #isClonablePotion(ItemStack)}.
     */
    public static boolean isBlankVessel(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.GLASS_BOTTLE)) return true;
        if (stack.is(Items.POTION)) {
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            return contents == null || !contents.hasEffects();
        }
        return false;
    }

    /** Exact equality for cauldron stacking (item type + all components, ignoring stack count). */
    public static boolean isSamePotion(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        return ItemStack.isSameItemSameComponents(a, b);
    }

    /** Full-alpha ARGB liquid color for cauldron rendering and particles. */
    public static int getPotionLiquidColor(ItemStack stack) {
        if (stack.is(Items.OMINOUS_BOTTLE)) {
            return 0xFF000000 | MobEffects.BAD_OMEN.value().getColor();
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents != null) {
            return 0xFF000000 | contents.getColor();
        }
        return 0xFF000000 | PotionContents.BASE_POTION_COLOR;
    }

    /** Human-readable potion label (includes Bad Omen level for Ominous Bottles or strongest upgraded potency). */
    public static Component describePotion(ItemStack stack) {
        MutableComponent base = stack.getHoverName().copy();
        if (stack.is(Items.OMINOUS_BOTTLE)) {
            int amp = stack.getOrDefault(DataComponents.OMINOUS_BOTTLE_AMPLIFIER, new OminousBottleAmplifier(0)).value();
            return base.append(" (")
                    .append(PotionContents.getPotionDescription(MobEffects.BAD_OMEN, amp))
                    .append(")");
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents != null) {
            MobEffectInstance first = null;
            int count = 0;
            for (MobEffectInstance eff : contents.getAllEffects()) {
                if (first == null) first = eff;
                count++;
            }
            if (first != null && first.getAmplifier() > 0) {
                base.append(" (")
                        .append(PotionContents.getPotionDescription(first.getEffect(), first.getAmplifier()));
                if (count > 1) {
                    base.append(" +").append(String.valueOf(count - 1));
                }
                base.append(")");
            }
        }
        return base;
    }

    private static boolean isLeveledEffect(Holder<MobEffect> effect) {
        for (Holder<MobEffect> leveled : LEVELED_EFFECTS) {
            if (leveled.value() == effect.value()) return true;
        }
        return false;
    }

    private static boolean hasLevels(MobEffectInstance effect) {
        return isLeveledEffect(effect.getEffect());
    }

    private static boolean hasDuration(MobEffectInstance effect) {
        return !effect.getEffect().value().isInstantaneous() && !effect.isInfiniteDuration();
    }

    private static MobEffectInstance copy(MobEffectInstance effect, int duration, int amplifier) {
        return new MobEffectInstance(effect.getEffect(), duration, amplifier, effect.isAmbient(), effect.isVisible(), effect.showIcon());
    }
}
