package com.craftabletrident;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** Shared helpers for Trident Looting enchantment checks and thrown-Trident loot resolution. */
public final class TridentLootingHelper {
    private static final String LOOTING_TRANSLATION_KEY = "enchantment.minecraft.looting";

    private TridentLootingHelper() {
    }

    public static boolean isLooting(Enchantment enchantment) {
        return enchantment != null
                && enchantment.description().getContents() instanceof TranslatableContents tc
                && LOOTING_TRANSLATION_KEY.equals(tc.getKey());
    }

    /**
     * Returns the Looting level of a thrown Trident from {@code context}, or 0 if this kill was not
     * made by a thrown Trident carrying {@code enchantment}.
     */
    public static int getThrownTridentLevel(Holder<Enchantment> enchantment, LootContext context) {
        if (enchantment == null || !isLooting(enchantment.value())) return 0;
        Entity direct = context.getOptional(LootContextParams.DIRECT_ATTACKING_ENTITY);
        if (direct instanceof ThrownTrident trident) {
            ItemStack weapon = trident.getWeaponItem();
            if (weapon != null && !weapon.isEmpty() && weapon.is(Items.TRIDENT)) {
                return EnchantmentHelper.getItemEnchantmentLevel(enchantment, weapon);
            }
        }
        return 0;
    }
}
