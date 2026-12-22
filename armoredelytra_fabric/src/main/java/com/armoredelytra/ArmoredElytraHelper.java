package com.armoredelytra;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.Repairable;
import net.minecraft.world.item.equipment.Equippable;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * Core combine, upgrade (Smithing Diamond -> Netherite), and Shears-separation logic for Armored Elytra.
 *
 * <p>Uses vanilla Chestplates enhanced with native MC 26.4 DataComponents ({@code GLIDER}, custom
 * {@code EQUIPPABLE} EquipmentAsset, custom {@code ITEM_MODEL}, dual {@code REPAIRABLE}, combined
 * {@code MAX_DAMAGE}) so every vanilla &amp; modded system (Armor Trims, Leather Dyeing, Netherite
 * Fireproof, Piglin Gold Neutrality, Enchanting Infuser, Easy Anvils, Durability HUD, world save
 * safety) works seamlessly out of the box.
 */
public final class ArmoredElytraHelper {
    private static final String TAG_COMBINED = "armoredelytra_combined";
    private static final String TAG_TIER = "armoredelytra_tier";
    private static final String TAG_CHEST_ENCHANTS = "armoredelytra_chest_enchants";
    private static final String TAG_ELYTRA_ENCHANTS = "armoredelytra_elytra_enchants";
    private static final int ELYTRA_BASE_MAX_DAMAGE = 432;

    public record CombineResult(ItemStack result, int xpCost) {}

    public record SplitResult(ItemStack elytra, ItemStack chestplate) {}

    private ArmoredElytraHelper() {}

    public static boolean isArmoredElytra(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.GLIDER)) {
            return false;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr(TAG_COMBINED, false);
    }

    public static boolean isCombinableChestplate(ItemStack stack) {
        return !stack.isEmpty()
                && ArmoredElytraTier.fromChestplate(stack) != null
                && !stack.has(DataComponents.GLIDER)
                && !isArmoredElytra(stack);
    }

    public static boolean isPlainElytra(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.ELYTRA);
    }

    /**
     * Combines a chestplate and an elytra into a single Winged Armor item, preserving Armor Trims,
     * Leather dye color, fire resistance, merged enchantments, and summed durability.
     */
    public static CombineResult combine(ItemStack chestplate, ItemStack elytra, @Nullable String customRename) {
        ArmoredElytraTier tier = ArmoredElytraTier.fromChestplate(chestplate);
        if (tier == null) {
            return new CombineResult(ItemStack.EMPTY, 0);
        }

        ItemStack result = chestplate.copyWithCount(1);

        // 1. Snapshot original enchantment maps for exploit-free Shears separation later
        ItemEnchantments chestEnchants = EnchantmentHelper.getEnchantmentsForCrafting(chestplate);
        ItemEnchantments elytraEnchants = EnchantmentHelper.getEnchantmentsForCrafting(elytra);

        CompoundTag chestSnap = snapshotEnchants(chestEnchants);
        CompoundTag elytraSnap = snapshotEnchants(elytraEnchants);

        // 2. Merge enchantments from both items (respecting compatibility & vanilla level-up rules)
        ItemEnchantments.Mutable merged = new ItemEnchantments.Mutable(chestEnchants);
        int extraCost = 0;
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : elytraEnchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int incomingLevel = entry.getIntValue();
            int existingLevel = merged.getLevel(holder);

            boolean compatible = true;
            for (Holder<Enchantment> existing : merged.keySet()) {
                if (!existing.equals(holder) && !Enchantment.areCompatible(existing, holder)) {
                    compatible = false;
                    break;
                }
            }
            if (!compatible) {
                continue;
            }

            int finalLevel;
            if (existingLevel == incomingLevel && incomingLevel < holder.value().getMaxLevel()) {
                finalLevel = incomingLevel + 1;
                extraCost += 2;
            } else {
                finalLevel = Math.max(existingLevel, incomingLevel);
                if (finalLevel > existingLevel) {
                    extraCost += finalLevel;
                }
            }
            merged.set(holder, finalLevel);
        }
        EnchantmentHelper.setEnchantments(result, merged.toImmutable());

        // 3. Combined durability: chestplate max + elytra max (e.g. Netherite 592 + 432 = 1024)
        int chestMax = Math.max(1, chestplate.getMaxDamage());
        int elytraMax = Math.max(1, elytra.getMaxDamage());
        int combinedMax = chestMax + elytraMax;
        int remaining = Math.max(0, chestMax - chestplate.getDamageValue())
                + Math.max(0, elytraMax - elytra.getDamageValue());
        int newDamage = Math.clamp(combinedMax - remaining, 0, Math.max(0, combinedMax - 1));
        result.set(DataComponents.MAX_DAMAGE, combinedMax);
        result.setDamageValue(newDamage);

        // 4. Native MC 26.4 Glider + custom tiered EquipmentAsset (3D armor + matching 3D wings) + custom icon + dual repair
        applyTierComponents(result, tier);

        // 5. Display name: preserve explicit Anvil rename or existing custom name; otherwise clean non-italic ITEM_NAME
        boolean renameApplied = false;
        if (customRename != null && !customRename.isBlank()) {
            String trimmed = customRename.trim();
            String currentHover = chestplate.getHoverName().getString();
            if (!trimmed.equals(currentHover) && !trimmed.equals(tier.displayName())) {
                result.set(DataComponents.CUSTOM_NAME, Component.literal(trimmed));
                renameApplied = true;
                extraCost += 1;
            }
        }
        if (!renameApplied && !chestplate.has(DataComponents.CUSTOM_NAME) && elytra.has(DataComponents.CUSTOM_NAME)) {
            result.set(DataComponents.CUSTOM_NAME, elytra.get(DataComponents.CUSTOM_NAME));
        }

        // 6. Store metadata tag for detection, Smithing upgrade tracking, and safe Shears separation
        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> {
            tag.putBoolean(TAG_COMBINED, true);
            tag.putString(TAG_TIER, tier.id());
            tag.put(TAG_CHEST_ENCHANTS, chestSnap);
            tag.put(TAG_ELYTRA_ENCHANTS, elytraSnap);
        });

        int basePriorWork = Math.min(8,
                chestplate.getOrDefault(DataComponents.REPAIR_COST, 0)
                        + elytra.getOrDefault(DataComponents.REPAIR_COST, 0));
        int xpCost = Math.clamp(8 + extraCost + basePriorWork, 5, 30);
        return new CombineResult(result, xpCost);
    }

    /**
     * Automatically upgrades an Armored Diamond Elytra -> Armored Netherite Elytra when run through
     * a vanilla Smithing Table Netherite Upgrade template.
     */
    public static void upgradeAfterSmithing(ItemStack result) {
        if (!isArmoredElytra(result)) {
            return;
        }
        ArmoredElytraTier newTier = ArmoredElytraTier.fromChestplate(result);
        if (newTier == null) {
            return;
        }
        CustomData data = result.get(DataComponents.CUSTOM_DATA);
        String oldTierId = data != null ? data.copyTag().getStringOr(TAG_TIER, "") : "";
        if (newTier.id().equals(oldTierId)) {
            return;
        }

        // Scale durability smoothly from old combined max to new combined max
        int oldMax = Math.max(1, result.getMaxDamage());
        int oldDamage = result.getDamageValue();
        int newBaseChestMax = Math.max(1, newTier.chestplate().components().getOrDefault(DataComponents.MAX_DAMAGE, 592));
        int newCombinedMax = newBaseChestMax + ELYTRA_BASE_MAX_DAMAGE;
        int scaledDamage = Math.clamp((int) Math.round((double) oldDamage * newCombinedMax / oldMax), 0, newCombinedMax - 1);

        result.set(DataComponents.MAX_DAMAGE, newCombinedMax);
        result.setDamageValue(scaledDamage);
        applyTierComponents(result, newTier);

        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> tag.putString(TAG_TIER, newTier.id()));
    }

    /**
     * Separates an Armored Elytra cleanly back into its standalone Elytra and Chestplate
     * with proportional durability and conservation of enchantments (zero enchantment duping).
     */
    public static SplitResult split(ItemStack armored) {
        if (!isArmoredElytra(armored)) {
            return new SplitResult(ItemStack.EMPTY, ItemStack.EMPTY);
        }

        double damageRatio = armored.getMaxDamage() > 0
                ? Math.clamp((double) armored.getDamageValue() / armored.getMaxDamage(), 0.0, 1.0)
                : 0.0;

        CustomData data = armored.get(DataComponents.CUSTOM_DATA);
        CompoundTag rootTag = data != null ? data.copyTag() : new CompoundTag();
        Optional<CompoundTag> chestSnapOpt = rootTag.getCompound(TAG_CHEST_ENCHANTS);
        Optional<CompoundTag> elytraSnapOpt = rootTag.getCompound(TAG_ELYTRA_ENCHANTS);
        CompoundTag chestSnap = chestSnapOpt.orElseGet(CompoundTag::new);
        CompoundTag elytraSnap = elytraSnapOpt.orElseGet(CompoundTag::new);

        // 1. Rebuild clean vanilla Chestplate preserving trims, leather dye, and custom name
        ItemStack chestplate = armored.copyWithCount(1);
        DataComponentMap defaults = chestplate.getItem().components();

        chestplate.remove(DataComponents.GLIDER);
        restoreDefaultComponent(chestplate, defaults, DataComponents.EQUIPPABLE);
        restoreDefaultComponent(chestplate, defaults, DataComponents.ITEM_MODEL);
        restoreDefaultComponent(chestplate, defaults, DataComponents.MAX_DAMAGE);
        restoreDefaultComponent(chestplate, defaults, DataComponents.REPAIRABLE);
        restoreDefaultComponent(chestplate, defaults, DataComponents.ITEM_NAME);

        // Strip our internal tags from CUSTOM_DATA (removing CUSTOM_DATA completely if nothing else remains)
        rootTag.remove(TAG_COMBINED);
        rootTag.remove(TAG_TIER);
        rootTag.remove(TAG_CHEST_ENCHANTS);
        rootTag.remove(TAG_ELYTRA_ENCHANTS);
        if (rootTag.isEmpty()) {
            chestplate.remove(DataComponents.CUSTOM_DATA);
        } else {
            CustomData.set(DataComponents.CUSTOM_DATA, chestplate, rootTag);
        }

        // 2. Rebuild standalone Elytra
        ItemStack elytra = new ItemStack(Items.ELYTRA);

        // 3. Conserve enchantments without duplication:
        //    - Enchantments originally from the Elytra return to the Elytra (up to current level).
        //    - Enchantments originally on the Chestplate OR newly enchanted after combining stay on the Chestplate.
        //    - Enchantments that came ONLY from the Elytra are removed from the Chestplate so split can't dupe Mending/Unbreaking.
        ItemEnchantments currentEnchants = EnchantmentHelper.getEnchantmentsForCrafting(armored);
        ItemEnchantments.Mutable chestFinal = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        ItemEnchantments.Mutable elytraFinal = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);

        for (Object2IntMap.Entry<Holder<Enchantment>> entry : currentEnchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int curLvl = entry.getIntValue();
            String key = holder.getRegisteredName();
            int origChestLvl = chestSnap.getIntOr(key, 0);
            int origElytraLvl = elytraSnap.getIntOr(key, 0);

            if (origElytraLvl > 0) {
                elytraFinal.set(holder, Math.min(curLvl, origElytraLvl));
            }
            // Keep on chestplate if it originally had it, or wasn't solely brought in by the elytra
            if (origChestLvl > 0 || origElytraLvl == 0 || curLvl > origElytraLvl) {
                chestFinal.set(holder, curLvl);
            }
        }
        EnchantmentHelper.setEnchantments(chestplate, chestFinal.toImmutable());
        EnchantmentHelper.setEnchantments(elytra, elytraFinal.toImmutable());

        // 4. Proportional durability on both returned items (clamped to max-1 so neither vanishes on split)
        int chestMax = Math.max(1, chestplate.getMaxDamage());
        int elytraMax = Math.max(1, elytra.getMaxDamage());
        chestplate.setDamageValue(Math.clamp((int) Math.round(damageRatio * chestMax), 0, Math.max(0, chestMax - 1)));
        elytra.setDamageValue(Math.clamp((int) Math.round(damageRatio * elytraMax), 0, Math.max(0, elytraMax - 1)));

        return new SplitResult(elytra, chestplate);
    }

    private static void applyTierComponents(ItemStack stack, ArmoredElytraTier tier) {
        stack.set(DataComponents.GLIDER, Unit.INSTANCE);
        stack.set(DataComponents.ITEM_MODEL, tier.itemModel());
        stack.set(DataComponents.ITEM_NAME, Component.literal(tier.displayName()));

        Equippable baseEq = stack.getItem().components().get(DataComponents.EQUIPPABLE);
        Equippable.Builder eqBuilder = Equippable.builder(EquipmentSlot.CHEST)
                .setAsset(tier.equipmentAsset());
        if (baseEq != null) {
            baseEq.equipSound().ifPresent(eqBuilder::setEquipSound);
            eqBuilder.setDispensable(baseEq.dispensable());
            eqBuilder.setSwappable(baseEq.swappable());
            eqBuilder.setDamageOnHurt(baseEq.damageOnHurt());
            eqBuilder.setEquipOnInteract(baseEq.equipOnInteract());
        }
        stack.set(DataComponents.EQUIPPABLE, eqBuilder.build());

        stack.set(DataComponents.REPAIRABLE, new Repairable(HolderSet.direct(
                tier.repairMaterial().builtInRegistryHolder(),
                Items.PHANTOM_MEMBRANE.builtInRegistryHolder()
        )));
    }

    private static <T> void restoreDefaultComponent(
            ItemStack stack,
            DataComponentMap defaults,
            net.minecraft.core.component.DataComponentType<T> type
    ) {
        T defVal = defaults.get(type);
        if (defVal != null) {
            stack.set(type, defVal);
        } else {
            stack.remove(type);
        }
    }

    private static CompoundTag snapshotEnchants(ItemEnchantments enchants) {
        CompoundTag tag = new CompoundTag();
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            tag.putInt(entry.getKey().getRegisteredName(), entry.getIntValue());
        }
        return tag;
    }
}
