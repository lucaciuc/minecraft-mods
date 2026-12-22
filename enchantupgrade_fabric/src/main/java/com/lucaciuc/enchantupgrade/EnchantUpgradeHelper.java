package com.lucaciuc.enchantupgrade;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class EnchantUpgradeHelper {
    public static final int MAX_OVERLEVEL = 10;
    public static final int NETHERITE_COST = 1;
    public static final int DIAMOND_COST = 5;

    public static final int CATALYST_NONE = 0;
    public static final int CATALYST_NETHERITE = 1;
    public static final int CATALYST_DIAMOND = 2;

    public static final int BUTTON_PREV = 130;
    public static final int BUTTON_NEXT = 131;
    public static final int BUTTON_TOGGLE_REPAIR = 132;
    public static final int BUTTON_ETABLE_ROW_0 = 133;
    public static final int BUTTON_ETABLE_ROW_1 = 134;
    public static final int BUTTON_ETABLE_ROW_2 = 135;

    private EnchantUpgradeHelper() {}

    public record UpgradePlan(
            List<EnchantmentInstance> upgradeable,
            int selectedIndex,
            EnchantmentInstance selected,
            int catalystType,
            int catalystCost,
            ItemStack upgradedStack
    ) {}

    public static boolean isScalable(Holder<Enchantment> holder) {
        if (holder == null) {
            return false;
        }
        return holder.value().getMaxLevel() > 1 && !holder.is(EnchantmentTags.CURSE);
    }

    public static int getEffectiveMaxLevel(Holder<Enchantment> holder) {
        int vanillaMax = holder.value().getMaxLevel();
        return isScalable(holder) ? Math.max(vanillaMax, MAX_OVERLEVEL) : vanillaMax;
    }

    /**
     * Preserves any existing overlevels (up to Level X) during normal Anvil combining/repairing,
     * while preventing free combining above vanilla max level without paying Netherite/Diamonds.
     */
    public static int getPreservedMaxLevel(ItemStack left, ItemStack right, Enchantment enchantment, int vanillaMax) {
        int best = vanillaMax;
        best = Math.max(best, findEnchantmentLevel(left, enchantment));
        best = Math.max(best, findEnchantmentLevel(right, enchantment));
        return Math.min(Math.max(vanillaMax, MAX_OVERLEVEL), best);
    }

    private static int findEnchantmentLevel(ItemStack stack, Enchantment target) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        ItemEnchantments enchants = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            if (entry.getKey().value() == target) {
                return entry.getIntValue();
            }
        }
        return 0;
    }

    public static boolean isCatalyst(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.NETHERITE_INGOT) || stack.is(Items.DIAMOND));
    }

    public static int getCatalystType(ItemStack stack) {
        if (stack.isEmpty()) {
            return CATALYST_NONE;
        }
        if (stack.is(Items.NETHERITE_INGOT)) {
            return CATALYST_NETHERITE;
        }
        if (stack.is(Items.DIAMOND)) {
            return CATALYST_DIAMOND;
        }
        return CATALYST_NONE;
    }

    public static int getCatalystCostForType(int catalystType) {
        return switch (catalystType) {
            case CATALYST_NETHERITE -> NETHERITE_COST;
            case CATALYST_DIAMOND -> DIAMOND_COST;
            default -> 0;
        };
    }

    public static boolean hasEnoughCatalyst(ItemStack catalyst) {
        int type = getCatalystType(catalyst);
        if (type == CATALYST_NONE) {
            return false;
        }
        return catalyst.getCount() >= getCatalystCostForType(type);
    }

    public static List<EnchantmentInstance> getUpgradeableEnchantments(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        ItemEnchantments enchants = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        if (enchants.isEmpty()) {
            return List.of();
        }
        List<EnchantmentInstance> list = new ArrayList<>();
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int level = entry.getIntValue();
            if (level > 0 && isScalable(holder) && level < getEffectiveMaxLevel(holder)) {
                list.add(new EnchantmentInstance(holder, level));
            }
        }
        list.sort(Comparator.comparing((EnchantmentInstance inst) -> inst.enchantment().getRegisteredName())
                .thenComparingInt(EnchantmentInstance::level));
        return list;
    }

    public static boolean hasUpgradeableEnchantments(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ItemEnchantments enchants = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        if (enchants.isEmpty()) {
            return false;
        }
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int level = entry.getIntValue();
            if (level > 0 && isScalable(holder) && level < getEffectiveMaxLevel(holder)) {
                return true;
            }
        }
        return false;
    }

    public static UpgradePlan planUpgrade(ItemStack target, ItemStack catalyst, int rawSelectedIndex) {
        if (target == null || target.isEmpty() || target.getCount() != 1 || catalyst == null || catalyst.isEmpty()) {
            return null;
        }
        int catalystType = getCatalystType(catalyst);
        if (catalystType == CATALYST_NONE) {
            return null;
        }
        int cost = getCatalystCostForType(catalystType);
        if (catalyst.getCount() < cost) {
            return null;
        }
        List<EnchantmentInstance> upgradeable = getUpgradeableEnchantments(target);
        if (upgradeable.isEmpty()) {
            return null;
        }
        int idx = Math.floorMod(rawSelectedIndex, upgradeable.size());
        EnchantmentInstance selected = upgradeable.get(idx);
        ItemStack upgraded = applyPush(target, selected.enchantment(), selected.level() + 1);
        return new UpgradePlan(upgradeable, idx, selected, catalystType, cost, upgraded);
    }

    public static ItemStack applyPush(ItemStack target, Holder<Enchantment> enchant, int newLevel) {
        ItemStack copy = target.copyWithCount(1);
        int clamped = Math.min(getEffectiveMaxLevel(enchant), Math.max(1, newLevel));
        EnchantmentHelper.updateEnchantments(copy, mutable -> mutable.set(enchant, clamped));
        return copy;
    }

    public static boolean isAnvilRepairConflict(ItemStack target, ItemStack catalyst) {
        return !target.isEmpty()
                && !catalyst.isEmpty()
                && target.isDamageableItem()
                && target.isDamaged()
                && target.isValidRepairItem(catalyst);
    }

    public static int countInventoryItem(Player player, net.minecraft.world.item.Item item) {
        if (player == null) {
            return 0;
        }
        Inventory inv = player.getInventory();
        int total = 0;
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(item)) {
                total += s.getCount();
            }
        }
        return total;
    }

    public static int getAffordableSteps(Player player) {
        if (player == null) {
            return 0;
        }
        if (player.hasInfiniteMaterials()) {
            return Integer.MAX_VALUE;
        }
        int netherite = countInventoryItem(player, Items.NETHERITE_INGOT);
        int diamonds = countInventoryItem(player, Items.DIAMOND);
        return netherite + (diamonds / DIAMOND_COST);
    }

    public static boolean canAffordInventoryCatalyst(Player player, int steps) {
        if (steps <= 0) {
            return true;
        }
        if (player == null) {
            return false;
        }
        return player.hasInfiniteMaterials() || getAffordableSteps(player) >= steps;
    }

    /**
     * Consumes catalysts for {@code steps} overlevel pushes from the player's inventory.
     * Prefers Netherite Ingots (1 per step), then Diamonds (5 per remaining step).
     */
    public static boolean consumeInventoryCatalyst(Player player, int steps) {
        if (steps <= 0) {
            return true;
        }
        if (player == null) {
            return false;
        }
        if (player.hasInfiniteMaterials()) {
            return true;
        }
        int netheriteHave = countInventoryItem(player, Items.NETHERITE_INGOT);
        int diamondsHave = countInventoryItem(player, Items.DIAMOND);
        int useNetherite = Math.min(steps, netheriteHave);
        int remainingSteps = steps - useNetherite;
        int useDiamonds = remainingSteps * DIAMOND_COST;
        if (diamondsHave < useDiamonds) {
            return false;
        }

        if (useNetherite > 0) {
            removeFromInventory(player, Items.NETHERITE_INGOT, useNetherite);
        }
        if (useDiamonds > 0) {
            removeFromInventory(player, Items.DIAMOND, useDiamonds);
        }
        player.getInventory().setChanged();
        return true;
    }

    private static void removeFromInventory(Player player, net.minecraft.world.item.Item item, int amount) {
        Inventory inv = player.getInventory();
        int remaining = amount;
        int size = inv.getContainerSize();
        for (int i = 0; i < size && remaining > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(item)) {
                int take = Math.min(remaining, s.getCount());
                s.shrink(take);
                if (s.isEmpty()) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                remaining -= take;
            }
        }
    }

    public static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(level);
        };
    }

    public static String formatCostLabel(int catalystType) {
        return switch (catalystType) {
            case CATALYST_NETHERITE -> "1 Netherite";
            case CATALYST_DIAMOND -> "5 Diamonds";
            default -> "";
        };
    }

    public static String formatShortCostTag(int catalystType) {
        return switch (catalystType) {
            case CATALYST_NETHERITE -> "1N";
            case CATALYST_DIAMOND -> "5D";
            default -> "";
        };
    }

    public static String formatShortUpgrade(EnchantmentInstance inst) {
        String name = inst.enchantment().value().description().getString();
        return name + " " + roman(inst.level()) + " → " + roman(inst.level() + 1);
    }
}
