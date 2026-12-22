package com.lucaciuc.trueluck;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BuddingAmethystBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public final class TrueLuckHelper {
    public static final ThreadLocal<Float> ENCHANTING_LUCK = ThreadLocal.withInitial(() -> 0.0f);
    public static final ThreadLocal<Boolean> IS_FISHING_LOOT = ThreadLocal.withInitial(() -> false);
    public static final ThreadLocal<Float> THORNS_LUCK = ThreadLocal.withInitial(() -> 0.0f);
    public static final ThreadLocal<Float> SHEEP_SPAWN_LUCK = ThreadLocal.withInitial(() -> 0.0f);
    public static final ThreadLocal<Float> PANDA_SPAWN_LUCK = ThreadLocal.withInitial(() -> 0.0f);
    public static final ThreadLocal<Float> HORSE_BREED_LUCK = ThreadLocal.withInitial(() -> 0.0f);
    public static final ThreadLocal<Boolean> IN_EXTRA_TICK = ThreadLocal.withInitial(() -> false);
    public static final ThreadLocal<Boolean> IN_TWIN_SPAWN = ThreadLocal.withInitial(() -> false);

    private TrueLuckHelper() {}

    public static Player resolveAttackerPlayer(DamageSource source) {
        if (source == null) {
            return null;
        }
        Entity attacker = source.getEntity();
        if (attacker instanceof Player player) {
            return player;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof Player player) {
            return player;
        }
        if (direct instanceof Projectile projectile && projectile.getOwner() instanceof Player owner) {
            return owner;
        }
        return null;
    }

    /**
     * Scales a base probability (0..1) upward using positive Luck.
     * Bad Luck (&lt;= 0) is intentionally left vanilla.
     */
    public static float adjustRandomChance(float baseChance, float luck) {
        if (luck <= 0.0f || baseChance <= 0.0f || baseChance >= 1.0f) {
            return baseChance;
        }
        float clamped = Math.min(luck, 20.0f);
        float boosted = baseChance * (1.0f + clamped * 0.15f) + clamped * 0.012f;
        float cap = (luck >= 10.0f && baseChance >= 0.35f) ? 1.0f : 0.95f;
        return Math.max(baseChance, Math.min(cap, boosted));
    }

    /**
     * Scales Thorns trigger chance upward gently with positive Luck (capped at 90%).
     */
    public static float adjustThornsChance(float baseChance, float luck) {
        if (luck <= 0.0f || baseChance <= 0.0f || baseChance >= 1.0f) {
            return baseChance;
        }
        float bonus = Math.min(0.45f, luck * 0.03f);
        return Math.max(baseChance, Math.min(0.90f, baseChance + bonus));
    }

    /**
     * Shifts weighted entries toward rarer (lower-weight) items/mobs with positive Luck.
     * Bad Luck (&lt;= 0) is intentionally left vanilla.
     */
    public static int adjustWeightForRarity(int baseWeight, int maxWeight, float luck) {
        if (baseWeight <= 0 || maxWeight <= 0 || luck <= 0.0f) {
            return baseWeight;
        }
        float rarity = Math.clamp(1.0f - ((float) baseWeight / (float) maxWeight), 0.0f, 1.0f);
        if (rarity <= 0.001f) {
            return baseWeight;
        }
        float clamped = Math.min(luck, 20.0f);
        float factor = 1.0f + rarity * clamped * 0.25f;
        return Math.max(1, Math.round(baseWeight * factor));
    }

    /**
     * Extra rolls for multi-entry loot pools (chests, vaults, bartering, mob tables).
     * Grants +1 roll per 5 Luck (fractional chance for remainder), capped at +2 extra rolls.
     */
    public static int computeBonusLootRolls(float luck, RandomSource random) {
        if (luck <= 0.0f) {
            return 0;
        }
        float scaled = Math.min(luck, 10.0f) / 5.0f; // 0.0 .. 2.0
        int guaranteed = Mth.floor(scaled);
        float remainder = scaled - guaranteed;
        int extra = guaranteed + (random.nextFloat() < remainder ? 1 : 0);
        return Math.min(2, extra);
    }

    /**
     * Returns the highest positive Luck among non-spectator players within {@code range} blocks,
     * or 0 if none have positive Luck.
     */
    public static float getMaxNearbyPlayerLuck(Level level, double x, double y, double z, double range) {
        if (level == null) {
            return 0.0f;
        }
        double rangeSqr = range * range;
        float best = 0.0f;
        List<? extends Player> players = level.players();
        for (int i = 0, n = players.size(); i < n; i++) {
            Player p = players.get(i);
            if (!p.isAlive() || p.isSpectator()) {
                continue;
            }
            if (p.distanceToSqr(x, y, z) <= rangeSqr) {
                float luck = p.getLuck();
                if (luck > best) {
                    best = luck;
                }
            }
        }
        return best;
    }

    public static float getMaxNearbyPlayerLuck(Level level, BlockPos pos, double range) {
        return getMaxNearbyPlayerLuck(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, range);
    }

    public static float getMaxNearbyPlayerLuck(Level level, Entity entity, double range) {
        return getMaxNearbyPlayerLuck(level, entity.getX(), entity.getY(), entity.getZ(), range);
    }

    public static float getMaxLevelPlayerLuck(ServerLevel level) {
        float best = 0.0f;
        List<? extends Player> players = level.players();
        for (int i = 0, n = players.size(); i < n; i++) {
            Player p = players.get(i);
            if (!p.isAlive() || p.isSpectator()) {
                continue;
            }
            float luck = p.getLuck();
            if (luck > best) {
                best = luck;
            }
        }
        return best;
    }

    public static float getNearestPlayerLuck(Level level, double x, double y, double z, double range) {
        if (level == null) {
            return 0.0f;
        }
        double bestDistSqr = range * range;
        Player nearest = null;
        List<? extends Player> players = level.players();
        for (int i = 0, n = players.size(); i < n; i++) {
            Player p = players.get(i);
            if (!p.isAlive() || p.isSpectator()) {
                continue;
            }
            double d = p.distanceToSqr(x, y, z);
            if (d <= bestDistSqr) {
                bestDistSqr = d;
                nearest = p;
            }
        }
        return nearest != null ? Math.max(0.0f, nearest.getLuck()) : 0.0f;
    }

    public static float getNearestPlayerLuck(Level level, Entity entity, double range) {
        return getNearestPlayerLuck(level, entity.getX(), entity.getY(), entity.getZ(), range);
    }

    /**
     * Checks whether the player carries a Rabbit's Foot anywhere in their inventory or offhand.
     * Grants a flat passive +1 Luck charm bonus (does not stack per item).
     */
    public static boolean hasRabbitsFoot(Player player) {
        if (player == null) {
            return false;
        }
        Inventory inv = player.getInventory();
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.is(Items.RABBIT_FOOT)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks if a mined block is eligible for a non-Silk-Touch Luck bonus drop
     * (raw ores, gems, redstone, lapis, quartz, glowstone, or mature crops).
     */
    public static boolean isLuckBonusHarvestBlock(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof DropExperienceBlock
                || block instanceof RedStoneOreBlock
                || state.is(BlockTags.IRON_ORES)
                || state.is(BlockTags.GOLD_ORES)
                || state.is(BlockTags.COPPER_ORES)
                || state.is(Blocks.GLOWSTONE)) {
            return true;
        }
        if (block instanceof CropBlock crop && crop.isMaxAge(state)) {
            return true;
        }
        if (block instanceof NetherWartBlock && state.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE) {
            return true;
        }
        if (block instanceof CocoaBlock && state.getValue(CocoaBlock.AGE) >= CocoaBlock.MAX_AGE) {
            return true;
        }
        if (block instanceof SweetBerryBushBlock && state.getValue(SweetBerryBushBlock.AGE) >= SweetBerryBushBlock.MAX_AGE) {
            return true;
        }
        return false;
    }

    /**
     * Checks if a random-ticked block qualifies for a bonus growth/oxidation tick near a lucky player.
     */
    public static boolean isLuckyGrowthBlock(BlockState state) {
        Block block = state.getBlock();
        return block instanceof BuddingAmethystBlock
                || block instanceof AmethystClusterBlock
                || block instanceof PointedDripstoneBlock
                || block instanceof VineBlock
                || block instanceof GrowingPlantHeadBlock
                || block instanceof BambooStalkBlock
                || block instanceof ChorusFlowerBlock
                || block instanceof MushroomBlock
                || block instanceof CropBlock
                || block instanceof NetherWartBlock
                || block instanceof SugarCaneBlock
                || block instanceof CactusBlock
                || block instanceof SweetBerryBushBlock
                || block instanceof CocoaBlock
                || block instanceof WeatheringCopper;
    }

    public static boolean isSafeBonusDropStack(ItemStack stack) {
        // Never duplicate whole placeable ore blocks or unstackable trophy items.
        return !stack.isEmpty()
                && !(stack.getItem() instanceof BlockItem)
                && stack.getMaxStackSize() > 1
                && stack.getCount() < stack.getMaxStackSize();
    }
}
