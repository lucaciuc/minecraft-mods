package com.bowlooting;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.Set;

/** Shared helpers for Bow &amp; Crossbow enchantments, crossbow fireworks, and arrow-redirected projectiles. */
public final class BowLootingHelper {
    private static final String LOOTING_TRANSLATION_KEY = "enchantment.minecraft.looting";
    private static final String INFINITY_TRANSLATION_KEY = "enchantment.minecraft.infinity";
    private static final String MENDING_TRANSLATION_KEY = "enchantment.minecraft.mending";

    private static final Set<String> BOW_TO_CROSSBOW_KEYS = Set.of(
            "enchantment.minecraft.power",
            "enchantment.minecraft.punch",
            "enchantment.minecraft.flame",
            INFINITY_TRANSLATION_KEY
    );

    private static final Set<String> CROSSBOW_TO_BOW_KEYS = Set.of(
            "enchantment.minecraft.piercing",
            "enchantment.minecraft.multishot",
            "enchantment.minecraft.quick_charge"
    );

    private BowLootingHelper() {
    }

    public static String translationKey(Enchantment enchantment) {
        if (enchantment != null && enchantment.description().getContents() instanceof TranslatableContents tc) {
            return tc.getKey();
        }
        return "";
    }

    public static boolean isLooting(Enchantment enchantment) {
        return LOOTING_TRANSLATION_KEY.equals(translationKey(enchantment));
    }

    /** Returns true for Infinity and Mending, in either order: the one vanilla exclusivity this mod lifts. */
    public static boolean isInfinityWithMending(Enchantment first, Enchantment second) {
        String a = translationKey(first);
        String b = translationKey(second);
        return (INFINITY_TRANSLATION_KEY.equals(a) && MENDING_TRANSLATION_KEY.equals(b))
                || (MENDING_TRANSLATION_KEY.equals(a) && INFINITY_TRANSLATION_KEY.equals(b));
    }

    public static boolean isBowOrCrossbow(ItemStack stack) {
        return stack != null && !stack.isEmpty() && (stack.is(Items.BOW) || stack.is(Items.CROSSBOW));
    }

    /**
     * Returns true if {@code enchantment} is permitted on {@code stack} by this mod
     * (Looting on Bows &amp; Crossbows, Power/Punch/Flame/Infinity on Crossbow,
     * Piercing/Multishot/Quick Charge on Bow). Which of them can be combined is decided by
     * {@link Enchantment#areCompatible}, not here.
     */
    public static boolean isAllowedOnWeapon(Enchantment enchantment, ItemStack stack) {
        if (stack == null || stack.isEmpty() || enchantment == null) {
            return false;
        }
        String key = translationKey(enchantment);
        if (LOOTING_TRANSLATION_KEY.equals(key)) {
            return stack.is(Items.BOW) || stack.is(Items.CROSSBOW);
        }
        if (stack.is(Items.CROSSBOW)) {
            return BOW_TO_CROSSBOW_KEYS.contains(key);
        }
        if (stack.is(Items.BOW)) {
            return CROSSBOW_TO_BOW_KEYS.contains(key);
        }
        return false;
    }

    /**
     * Resolves the Bow or Crossbow that produced {@code direct} (covers fired arrows, Crossbow fireworks,
     * and projectiles like Ghast fireballs redirected by a Bow/Crossbow arrow).
     */
    public static ItemStack resolveProjectileWeapon(Entity direct) {
        if (direct == null) {
            return ItemStack.EMPTY;
        }
        if (direct instanceof AbstractArrow arrow && !(direct instanceof ThrownTrident)) {
            ItemStack weapon = arrow.getWeaponItem();
            if (isBowOrCrossbow(weapon)) {
                return weapon;
            }
        }
        if (direct instanceof SourceWeaponAccess access) {
            ItemStack tracked = access.bowlooting$getSourceWeapon();
            if (isBowOrCrossbow(tracked)) {
                return tracked;
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * Returns the Looting level of the Bow or Crossbow tied to the killing projectile in {@code context},
     * ensuring off-hand shots, crossbow fireworks, redirected fireballs, and mid-flight hotbar swaps keep full Looting.
     */
    public static int getFiredBowLevel(Holder<Enchantment> enchantment, LootContext context) {
        if (enchantment == null || !isLooting(enchantment.value())) {
            return 0;
        }
        ItemStack weapon = resolveProjectileWeapon(context.getOptional(LootContextParams.DIRECT_ATTACKING_ENTITY));
        return weapon.isEmpty() ? 0 : EnchantmentHelper.getItemEnchantmentLevel(enchantment, weapon);
    }
}
