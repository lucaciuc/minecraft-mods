package com.lucaciuc.enchantextractor;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class EnchantExtractorHelper {
    public static final int BUTTON_PREV = 100;
    public static final int BUTTON_NEXT = 101;

    private EnchantExtractorHelper() {}

    public record ExtractionPlan(
            int sourceSlot,
            int bookSlot,
            ItemStack sourceStack,
            ItemStack bookStack,
            List<EnchantmentInstance> removable,
            int selectedIndex,
            EnchantmentInstance selected,
            int xpCost
    ) {}

    public static boolean isPlainBook(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.BOOK) && !EnchantmentHelper.hasAnyEnchantments(stack);
    }

    public static List<EnchantmentInstance> getRemovableEnchantments(ItemStack source) {
        if (source.isEmpty() || isPlainBook(source)) {
            return List.of();
        }
        ItemEnchantments enchants = EnchantmentHelper.getEnchantmentsForCrafting(source);
        if (enchants.isEmpty()) {
            return List.of();
        }
        int totalCount = enchants.size();
        if (source.is(Items.ENCHANTED_BOOK) && totalCount < 2) {
            return List.of();
        }
        List<EnchantmentInstance> list = new ArrayList<>();
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int level = entry.getIntValue();
            if (level > 0 && !holder.is(EnchantmentTags.CURSE)) {
                list.add(new EnchantmentInstance(holder, level));
            }
        }
        list.sort(Comparator.comparing((EnchantmentInstance inst) -> inst.enchantment().getRegisteredName())
                .thenComparingInt(EnchantmentInstance::level));
        return list;
    }

    public static int computeXpCost(EnchantmentInstance inst) {
        int lvl = inst.level();
        int cost = lvl <= 1 ? 1 : (lvl <= 3 ? 2 : 3);
        if (inst.enchantment().is(EnchantmentTags.TREASURE)) {
            cost = Math.min(4, cost + 1);
        }
        return cost;
    }

    public static ExtractionPlan plan(Container repairSlots, int rawSelectedIndex) {
        ItemStack first = repairSlots.getItem(0);
        ItemStack second = repairSlots.getItem(1);
        if (first.isEmpty() || second.isEmpty()) {
            return null;
        }
        int sourceSlot;
        int bookSlot;
        ItemStack source;
        ItemStack book;
        if (isPlainBook(second) && !isPlainBook(first)) {
            sourceSlot = 0;
            bookSlot = 1;
            source = first;
            book = second;
        } else if (isPlainBook(first) && !isPlainBook(second)) {
            sourceSlot = 1;
            bookSlot = 0;
            source = second;
            book = first;
        } else {
            return null;
        }

        List<EnchantmentInstance> removable = getRemovableEnchantments(source);
        if (removable.isEmpty()) {
            return null;
        }
        int idx = Math.floorMod(rawSelectedIndex, removable.size());
        EnchantmentInstance selected = removable.get(idx);
        int xpCost = computeXpCost(selected);
        return new ExtractionPlan(sourceSlot, bookSlot, source, book, removable, idx, selected, xpCost);
    }

    public static ItemStack createExtractedBook(ExtractionPlan plan) {
        return EnchantmentHelper.createBook(plan.selected());
    }

    public static ItemStack createRemainderSource(ExtractionPlan plan) {
        ItemStack remainder = plan.sourceStack().copyWithCount(1);
        Holder<Enchantment> target = plan.selected().enchantment();
        ItemEnchantments updated = EnchantmentHelper.updateEnchantments(
                remainder,
                mutable -> mutable.removeIf(holder -> holder.equals(target))
        );
        if (remainder.is(Items.ENCHANTED_BOOK) && updated.isEmpty()) {
            return new ItemStack(Items.BOOK);
        }
        return remainder;
    }
}
