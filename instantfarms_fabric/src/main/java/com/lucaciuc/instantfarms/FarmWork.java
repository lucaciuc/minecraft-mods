package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** The jobs the mod does itself in a placed farm, with or without a player nearby: spawn mobs, feed cows, mine. */
final class FarmWork {
    private FarmWork() {
    }

    static void tick(ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction facing, AABB box, long time) {
        FarmConfig config = FarmConfig.get();
        if (bp.spawns != null) {
            int every = switch (bp.spawns) {
                case MONSTERS -> config.mobGrinderTicks;
                case CREEPER -> config.creeperTicks;
                case SKELETON -> config.boneMealSkeletonTicks;
            };
            if (due(time, every)) spawn(level, bp, origin, facing, box);
        }
        if (!bp.mineSpots.isEmpty() && due(time, config.autoMineTicks)) mine(level, bp, origin, facing);
        if (bp.feeder != null && config.feedCows && time % 40 == 0) feedCows(level, bp, origin, facing, box, config.cowsNeedWheat);
    }

    private static boolean due(long time, int every) {
        return every > 0 && time % Math.max(5, every / 5 * 5) == 0; // farms are only looked at every 5 ticks
    }

    /**
     * Runs at every distance from the player. Natural spawning needs a player 24 to 128 blocks away, and the
     * mob grinder and bone meal towers have no floor where the game could spawn anything.
     */
    private static void spawn(ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction facing, AABB box) {
        if (level.getDifficulty() == Difficulty.PEACEFUL || !Boolean.TRUE.equals(level.getGameRules().get(GameRules.SPAWN_MOBS))) return;
        int cap = bp.spawns == FarmBlueprint.Spawns.CREEPER ? 24 : 8;
        if (level.getEntitiesOfClass(Monster.class, box, Entity::isAlive).size() >= cap) return;
        for (int attempt = 0; attempt < 6; attempt++) {
            BlockPos spot = bp.spawnSpots.get(level.getRandom().nextInt(bp.spawnSpots.size()));
            BlockPos pos = bp.transformPos(origin, spot.getX(), spot.getY(), spot.getZ(), facing);
            if (!level.getBlockState(pos).isAir() || level.getMaxLocalRawBrightness(pos) > 0) continue;
            EntityType<? extends Mob> type = switch (bp.spawns) {
                case CREEPER -> EntityTypes.CREEPER;
                case SKELETON -> EntityTypes.SKELETON;
                case MONSTERS -> FarmChunkManager.pickMobGrinderType(level);
            };
            Mob mob = type.create(level, EntitySpawnReason.NATURAL);
            if (mob == null) return;
            // Exact middle of the block: spiders that appear off-centre cling to the shaft wall.
            mob.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            mob.setYRot(level.getRandom().nextFloat() * 360.0F);
            if (!level.noCollision(mob)) continue;
            mob.setPersistenceRequired(); // or it vanishes at once when no player is within 128 blocks
            level.addFreshEntity(mob);
            return;
        }
    }

    private static void mine(ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction facing) {
        int first = level.getRandom().nextInt(bp.mineSpots.size());
        for (int i = 0; i < bp.mineSpots.size(); i++) {
            BlockPos spot = bp.mineSpots.get((first + i) % bp.mineSpots.size());
            BlockPos pos = bp.transformPos(origin, spot.getX(), spot.getY(), spot.getZ(), facing);
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.STONE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.BASALT)) {
                level.destroyBlock(pos, true);
                return;
            }
        }
    }

    /** Two ready cows at a time, one wheat each. A single ready cow waits for a partner. */
    private static void feedCows(ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction facing, AABB box, boolean needWheat) {
        List<Cow> ready = level.getEntitiesOfClass(Cow.class, box, c -> c.isAlive() && !c.isBaby() && c.getAge() == 0 && !c.isInLove());
        if (ready.size() < 2) return;
        if (needWheat) {
            BlockPos barrel = bp.transformPos(origin, bp.feeder.getX(), bp.feeder.getY(), bp.feeder.getZ(), facing);
            if (!(level.getBlockEntity(barrel) instanceof Container store) || !takeWheat(store, 2)) return;
        }
        ready.get(0).setInLove(null);
        ready.get(1).setInLove(null);
    }

    private static boolean takeWheat(Container store, int amount) {
        int have = 0;
        for (int i = 0; i < store.getContainerSize(); i++) {
            if (store.getItem(i).is(Items.WHEAT)) have += store.getItem(i).getCount();
        }
        if (have < amount) return false;
        for (int i = 0; i < store.getContainerSize() && amount > 0; i++) {
            ItemStack stack = store.getItem(i);
            if (stack.is(Items.WHEAT)) amount -= store.removeItem(i, amount).getCount();
        }
        store.setChanged();
        return true;
    }
}
