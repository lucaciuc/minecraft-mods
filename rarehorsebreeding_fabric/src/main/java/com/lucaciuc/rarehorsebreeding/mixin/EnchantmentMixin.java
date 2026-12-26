package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Allows Feather Falling on Horse Armor. It shares its item list with boots only enchantments, such as Depth Strider,
 * that do nothing on a horse. Protection and Thorns have a list of their own, see tags/item/enchantable/armor.json.
 */
@Mixin(Enchantment.class)
public abstract class EnchantmentMixin {
    @Unique
    private static final TagKey<Item> rarehorsebreeding$HORSE_ARMOR =
            TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("rarehorsebreeding", "horse_armor"));

    @ModifyReturnValue(method = {"isSupportedItem", "canEnchant"}, at = @At("RETURN"))
    private boolean rarehorsebreeding$featherFalling(boolean original, ItemStack item) {
        return original || item.is(rarehorsebreeding$HORSE_ARMOR)
                && ((Enchantment) (Object) this).description().getContents() instanceof TranslatableContents name
                && name.getKey().equals("enchantment.minecraft.feather_falling");
    }
}
