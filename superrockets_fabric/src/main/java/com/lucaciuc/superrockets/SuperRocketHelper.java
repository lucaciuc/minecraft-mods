package com.lucaciuc.superrockets;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.List;

/**
 * Core stacking logic, direct plain-rocket conversion, and exact vanilla damage math for Super Rockets by lucaciuc.
 * <p>
 * Minecraft Java Edition already stores up to {@link Fireworks#MAX_EXPLOSIONS} (256) explosions
 * natively and computes unclamped point-blank damage as {@code 5 + 2 * stars} HP (up to 517 HP /
 * 258.5 hearts), falling off smoothly within a 5-block line-of-sight radius.
 */
public final class SuperRocketHelper {
    public static final int MAX_STARS = Fireworks.MAX_EXPLOSIONS; // 256 (native MC limit)
    public static final int MAX_DURATION = 3;
    public static final int MAX_CLIENT_VISUAL_EXPLOSIONS = 16;

    public record AnvilPlan(ItemStack result, int rightConsume, int xpCost) {
    }

    private SuperRocketHelper() {
    }

    /** Exact vanilla Minecraft Java Edition firework damage formula (in HP / half-hearts). */
    public static int calculateMaxDamageHp(int stars) {
        return stars <= 0 ? 0 : 5 + 2 * stars;
    }

    public static String formatHearts(int hp) {
        if ((hp & 1) == 0) {
            return String.valueOf(hp / 2);
        }
        return (hp / 2) + ".5";
    }

    public static List<FireworkExplosion> getExplosions(ItemStack rocket) {
        Fireworks fw = rocket.get(DataComponents.FIREWORKS);
        return (fw != null && fw.explosions() != null) ? fw.explosions() : List.of();
    }

    public static int getFlightDuration(ItemStack rocket) {
        Fireworks fw = rocket.get(DataComponents.FIREWORKS);
        return fw != null ? fw.flightDuration() : 1;
    }

    private static FireworkExplosion getStarExplosion(ItemStack star) {
        FireworkExplosion exp = star.get(DataComponents.FIREWORK_EXPLOSION);
        return exp != null ? exp : FireworkExplosion.DEFAULT;
    }

    private static boolean hasHigherEnchantment(ItemStack target, ItemStack source) {
        ItemEnchantments srcEnch = EnchantmentHelper.getEnchantmentsForCrafting(source);
        if (srcEnch.isEmpty()) return false;
        ItemEnchantments tgtEnch = EnchantmentHelper.getEnchantmentsForCrafting(target);
        for (var entry : srcEnch.entrySet()) {
            if (entry.getIntValue() > tgtEnch.getLevel(entry.getKey())) {
                return true;
            }
        }
        return false;
    }

    private static void mergeMaxEnchantments(ItemStack target, ItemStack source) {
        ItemEnchantments srcEnch = EnchantmentHelper.getEnchantmentsForCrafting(source);
        if (srcEnch.isEmpty()) return;
        EnchantmentHelper.updateEnchantments(target, mutable -> {
            for (var entry : srcEnch.entrySet()) {
                var holder = entry.getKey();
                int lvl = entry.getIntValue();
                if (lvl > mutable.getLevel(holder)) {
                    mutable.set(holder, lvl);
                }
            }
        });
    }

    /**
     * Validates and builds the result for the shapeless Crafting Table recipe (never overlaps vanilla Paper recipes):
     * <ul>
     *   <li>{@code 1 Rocket + 1..8 Stars} (+ optional Gunpowder up to duration 3) -&gt; converts/upgrades rocket</li>
     *   <li>{@code 1 Rocket + 1..4 (Gunpowder + Dye) pairs} (+ optional Stars) -&gt; converts already-made plain
     *       rockets directly without needing to pre-craft Firework Stars!</li>
     *   <li>{@code 1 Rocket + 1..2 Gunpowder} -&gt; boosts Flight Duration up to 3 without losing stars</li>
     *   <li>{@code 2..9 Rockets} -&gt; merges all stars into 1 rocket (up to 256)</li>
     * </ul>
     */
    public static ItemStack tryAssembleCrafting(CraftingInput input) {
        if (input == null || input.ingredientCount() < 2) {
            return ItemStack.EMPTY;
        }

        ItemStack primaryRocket = ItemStack.EMPTY;
        int rocketCount = 0;
        int starCount = 0;
        int gunpowderCount = 0;
        int dyeCount = 0;
        int totalStars = 0;

        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;

            if (stack.is(Items.FIREWORK_ROCKET)) {
                if (primaryRocket.isEmpty()) {
                    primaryRocket = stack;
                }
                rocketCount++;
                totalStars += getExplosions(stack).size();
            } else if (stack.is(Items.FIREWORK_STAR)) {
                starCount++;
                totalStars++;
            } else if (stack.is(Items.GUNPOWDER)) {
                gunpowderCount++;
            } else if (stack.getItem() instanceof DyeItem && stack.has(DataComponents.DYE)) {
                dyeCount++;
            } else {
                return ItemStack.EMPTY;
            }
        }

        if (rocketCount == 0) {
            return ItemStack.EMPTY;
        }

        int finalDur;
        if (rocketCount == 1) {
            int curDur = getFlightDuration(primaryRocket);
            if (dyeCount > 0) {
                // Direct conversion: each Dye pairs with 1 Gunpowder to form 1 Firework Star on the rocket.
                if (gunpowderCount < dyeCount) {
                    return ItemStack.EMPTY;
                }
                int extraFuel = gunpowderCount - dyeCount;
                if (extraFuel > 0 && curDur + extraFuel > MAX_DURATION) {
                    return ItemStack.EMPTY;
                }
                totalStars += dyeCount;
                finalDur = Math.min(MAX_DURATION, curDur + extraFuel);
            } else {
                if (starCount == 0 && gunpowderCount == 0) {
                    return ItemStack.EMPTY;
                }
                if (gunpowderCount > 0 && curDur + gunpowderCount > MAX_DURATION) {
                    return ItemStack.EMPTY;
                }
                finalDur = Math.min(MAX_DURATION, curDur + gunpowderCount);
            }
        } else {
            // Combining 2..9 rockets directly (no stars, dyes, or gunpowder mixed in)
            if (starCount > 0 || gunpowderCount > 0 || dyeCount > 0 || totalStars == 0) {
                return ItemStack.EMPTY;
            }
            finalDur = getFlightDuration(primaryRocket);
        }

        if (totalStars > MAX_STARS) {
            return ItemStack.EMPTY;
        }

        List<FireworkExplosion> merged = new ArrayList<>(Math.max(totalStars, 1));
        ItemStack out = primaryRocket.copyWithCount(1);

        boolean skippedFirst = false;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;
            if (stack.is(Items.FIREWORK_ROCKET)) {
                merged.addAll(getExplosions(stack));
                if (!skippedFirst) {
                    skippedFirst = true;
                } else {
                    mergeMaxEnchantments(out, stack);
                }
            } else if (stack.is(Items.FIREWORK_STAR)) {
                merged.add(getStarExplosion(stack));
            } else if (stack.getItem() instanceof DyeItem && stack.has(DataComponents.DYE)) {
                DyeColor color = stack.get(DataComponents.DYE);
                int rgb = FireworkExplosion.defaultFireworkTint(color != null ? color : DyeColor.WHITE);
                merged.add(new FireworkExplosion(
                        FireworkExplosion.Shape.SMALL_BALL,
                        IntList.of(rgb),
                        IntList.of(),
                        false,
                        false
                ));
            }
        }

        out.set(DataComponents.FIREWORKS, new Fireworks(finalDur, merged));
        return out;
    }

    /**
     * Plans an Anvil combination:
     * <ul>
     *   <li>{@code 1 Rocket + stack of Stars} -&gt; stacks up to 64 stars in 1 click (cap 256)</li>
     *   <li>{@code stack of N Rockets + stack of Stars} -&gt; bulk-converts/upgrades all N rockets evenly
     *       (consumes {@code N * starsPerRocket} stars, leaves any remainder in slot 1!)</li>
     *   <li>{@code 1 Rocket + 1 Rocket} -&gt; merges stars (up to 256) and max enchantments</li>
     *   <li>{@code 1 Rocket + Gunpowder} -&gt; extends Flight Duration up to 3</li>
     * </ul>
     */
    public static AnvilPlan planAnvil(ItemStack left, ItemStack right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) {
            return null;
        }
        if (!left.is(Items.FIREWORK_ROCKET)) {
            return null;
        }

        List<FireworkExplosion> leftExp = getExplosions(left);
        int leftStars = leftExp.size();
        int leftDur = getFlightDuration(left);
        int leftCount = left.getCount();

        // Case 1: 1..64 Rockets + Firework Stars -> convert whole stack of plain rockets OR stack up to 256!
        if (right.is(Items.FIREWORK_STAR)) {
            int room = MAX_STARS - leftStars;
            if (room <= 0) return null;
            int starsPerRocket = Math.min(right.getCount() / leftCount, room);
            if (starsPerRocket <= 0) return null;
            int consume = starsPerRocket * leftCount;

            List<FireworkExplosion> merged = new ArrayList<>(leftStars + starsPerRocket);
            merged.addAll(leftExp);
            FireworkExplosion addExp = getStarExplosion(right);
            for (int i = 0; i < starsPerRocket; i++) {
                merged.add(addExp);
            }
            ItemStack out = left.copyWithCount(leftCount);
            out.set(DataComponents.FIREWORKS, new Fireworks(leftDur, merged));
            return new AnvilPlan(out, consume, 1);
        }

        if (leftCount != 1) {
            return null;
        }

        // Case 2: 1 Rocket + 1 Rocket -> merge both rockets' explosions (up to 256 total) or higher enchantments
        if (right.is(Items.FIREWORK_ROCKET) && right.getCount() == 1) {
            List<FireworkExplosion> rightExp = getExplosions(right);
            int total = leftStars + rightExp.size();
            if (total > MAX_STARS) return null;
            boolean enchGain = hasHigherEnchantment(left, right);
            if (rightExp.isEmpty() && !enchGain) return null;
            List<FireworkExplosion> merged = new ArrayList<>(total);
            merged.addAll(leftExp);
            merged.addAll(rightExp);
            ItemStack out = left.copyWithCount(1);
            mergeMaxEnchantments(out, right);
            out.set(DataComponents.FIREWORKS, new Fireworks(leftDur, merged));
            return new AnvilPlan(out, 1, 1);
        }

        // Case 3: 1 Rocket + Gunpowder -> extend Flight Duration up to 3
        if (right.is(Items.GUNPOWDER) && leftDur < MAX_DURATION) {
            int add = Math.min(right.getCount(), MAX_DURATION - leftDur);
            ItemStack out = left.copyWithCount(1);
            out.set(DataComponents.FIREWORKS, new Fireworks(leftDur + add, List.copyOf(leftExp)));
            return new AnvilPlan(out, add, 1);
        }

        return null;
    }
}
