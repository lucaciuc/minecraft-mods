package com.lucaciuc.bonemealsugarcane;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCrystalClusterBlock;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.BaseCoralPlantTypeBlock;
import net.minecraft.world.level.block.BaseCoralWallFanBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BuddingAmethystBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CoralBlock;
import net.minecraft.world.level.block.CoralFanBlock;
import net.minecraft.world.level.block.CoralPlantBlock;
import net.minecraft.world.level.block.CoralWallFanBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MultifaceSpreader;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SegmentableBlock;
import net.minecraft.world.level.block.SpeleothemBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Universal bone meal handler invoked through {@code BoneMealItem.growCrop}, so both player right-clicks
 * (with full Survival/Creative/Adventure/spawn-protection, sounds, particles, stats, and Sculk vibrations)
 * and Dispensers ({@code GrowPlantDispenseBehavior}) work natively.
 */
public final class UniversalBonemealHandler {

    private static final int MAX_COLUMN_HEIGHT = 64;
    private static final int MAX_VINE_SCAN = 64;
    private static final int MAX_SPELEOTHEM_LENGTH = 16;

    private static final Direction[] HORIZONTAL = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private static final Map<Block, Block> LEAF_TO_SAPLING = Map.ofEntries(
            Map.entry(Blocks.OAK_LEAVES, Blocks.OAK_SAPLING),
            Map.entry(Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_SAPLING),
            Map.entry(Blocks.BIRCH_LEAVES, Blocks.BIRCH_SAPLING),
            Map.entry(Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_SAPLING),
            Map.entry(Blocks.ACACIA_LEAVES, Blocks.ACACIA_SAPLING),
            Map.entry(Blocks.CHERRY_LEAVES, Blocks.CHERRY_SAPLING),
            Map.entry(Blocks.DARK_OAK_LEAVES, Blocks.DARK_OAK_SAPLING),
            Map.entry(Blocks.PALE_OAK_LEAVES, Blocks.PALE_OAK_SAPLING),
            Map.entry(Blocks.RED_POPLAR_LEAVES, Blocks.POPLAR_SAPLING),
            Map.entry(Blocks.ORANGE_POPLAR_LEAVES, Blocks.POPLAR_SAPLING),
            Map.entry(Blocks.YELLOW_POPLAR_LEAVES, Blocks.POPLAR_SAPLING),
            Map.entry(Blocks.AZALEA_LEAVES, Blocks.AZALEA),
            Map.entry(Blocks.FLOWERING_AZALEA_LEAVES, Blocks.FLOWERING_AZALEA)
    );

    private static final Map<Block, Block> MOSSY_CONVERSIONS = Map.of(
            Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE,
            Blocks.COBBLESTONE_STAIRS, Blocks.MOSSY_COBBLESTONE_STAIRS,
            Blocks.COBBLESTONE_SLAB, Blocks.MOSSY_COBBLESTONE_SLAB,
            Blocks.COBBLESTONE_WALL, Blocks.MOSSY_COBBLESTONE_WALL,
            Blocks.STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS,
            Blocks.STONE_BRICK_STAIRS, Blocks.MOSSY_STONE_BRICK_STAIRS,
            Blocks.STONE_BRICK_SLAB, Blocks.MOSSY_STONE_BRICK_SLAB,
            Blocks.STONE_BRICK_WALL, Blocks.MOSSY_STONE_BRICK_WALL
    );

    private record CoralFamily(Block plant, Block fan, Block wallFan) {}

    private static final Map<Block, CoralFamily> CORAL_FAMILIES = Map.of(
            Blocks.TUBE_CORAL_BLOCK, new CoralFamily(Blocks.TUBE_CORAL, Blocks.TUBE_CORAL_FAN, Blocks.TUBE_CORAL_WALL_FAN),
            Blocks.BRAIN_CORAL_BLOCK, new CoralFamily(Blocks.BRAIN_CORAL, Blocks.BRAIN_CORAL_FAN, Blocks.BRAIN_CORAL_WALL_FAN),
            Blocks.BUBBLE_CORAL_BLOCK, new CoralFamily(Blocks.BUBBLE_CORAL, Blocks.BUBBLE_CORAL_FAN, Blocks.BUBBLE_CORAL_WALL_FAN),
            Blocks.FIRE_CORAL_BLOCK, new CoralFamily(Blocks.FIRE_CORAL, Blocks.FIRE_CORAL_FAN, Blocks.FIRE_CORAL_WALL_FAN),
            Blocks.HORN_CORAL_BLOCK, new CoralFamily(Blocks.HORN_CORAL, Blocks.HORN_CORAL_FAN, Blocks.HORN_CORAL_WALL_FAN)
    );

    private UniversalBonemealHandler() {
    }

    /**
     * Runs BEFORE vanilla {@code BonemealableBlock} handling for blocks where vanilla either stops too early
     * (mature Pumpkin/Melon stems) or wastes bone meal on failed giant-mushroom rolls (Red/Brown Mushrooms).
     */
    public static boolean tryOverrideBonemeal(ItemStack stack, Level level, BlockPos pos, boolean sneaking) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();

        if (block instanceof MushroomBlock mushroom) {
            return handleMushroom(stack, level, pos, state, mushroom, sneaking);
        }

        if ((block == Blocks.PUMPKIN_STEM || block == Blocks.MELON_STEM)
                && state.getValue(StemBlock.AGE) >= StemBlock.MAX_AGE) {
            return handleMatureStem(stack, level, pos, block);
        }

        return false;
    }

    /**
     * Runs AFTER vanilla {@code BonemealableBlock} handling returns {@code false}.
     */
    public static boolean tryFallbackBonemeal(ItemStack stack, Level level, BlockPos pos, boolean sneaking) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();

        if (block == Blocks.SUGAR_CANE) {
            return handleSugarCane(stack, level, pos);
        }
        if (block == Blocks.CACTUS) {
            return handleCactus(stack, level, pos, sneaking);
        }
        if (block == Blocks.NETHER_WART) {
            return handleNetherWart(stack, level, pos, state);
        }
        if (block == Blocks.MYCELIUM) {
            return handleMycelium(stack, level, pos);
        }
        if (block == Blocks.PODZOL) {
            return handlePodzol(stack, level, pos);
        }
        if (block == Blocks.LEAF_LITTER) {
            return handleLeafLitter(stack, level, pos, state);
        }
        if (block == Blocks.VINE) {
            return handleVine(stack, level, pos);
        }
        if (block == Blocks.CHORUS_FLOWER) {
            return handleChorusFlower(stack, level, pos, state);
        }
        if (block == Blocks.LILY_PAD) {
            return handleLilyPad(stack, level, pos);
        }
        if (block == Blocks.DEAD_BUSH) {
            return handleSpreadableOrDrop(stack, level, pos, state, 2);
        }
        if (block == Blocks.CRIMSON_ROOTS || block == Blocks.WARPED_ROOTS || block == Blocks.NETHER_SPROUTS) {
            return handleSpreadableOrDrop(stack, level, pos, state, 2);
        }
        if (block == Blocks.SPORE_BLOSSOM
                || block == Blocks.HANGING_ROOTS
                || block == Blocks.CACTUS_FLOWER
                || block == Blocks.PITCHER_PLANT
                || state.is(BlockTags.SMALL_FLOWERS)) {
            return handleDuplicateDrop(stack, level, pos, block);
        }
        if (LEAF_TO_SAPLING.containsKey(block)) {
            return handleDuplicateDrop(stack, level, pos, LEAF_TO_SAPLING.get(block));
        }
        if (block instanceof CoralBlock && CORAL_FAMILIES.containsKey(block)) {
            return handleCoralBlock(stack, level, pos, CORAL_FAMILIES.get(block));
        }
        if (block instanceof CoralPlantBlock || block instanceof CoralFanBlock || block instanceof CoralWallFanBlock) {
            return handleLiveCoralPlant(stack, level, pos, state, block);
        }
        if (block == Blocks.DIRT) {
            return handleDirtSpread(stack, level, pos);
        }
        if (block == Blocks.RESIN_CLUMP || block == Blocks.SCULK_VEIN) {
            return handleMultifaceSpread(stack, level, pos, state, (MultifaceBlock) block);
        }
        if (block == Blocks.BUDDING_AMETHYST) {
            return handleBuddingAmethyst(stack, level, pos);
        }
        if (block == Blocks.SMALL_AMETHYST_BUD || block == Blocks.MEDIUM_AMETHYST_BUD || block == Blocks.LARGE_AMETHYST_BUD) {
            return handleAmethystBud(stack, level, pos, state, block);
        }
        if (block instanceof SpeleothemBlock) {
            return handleSpeleothem(stack, level, pos, state, block);
        }
        if (MOSSY_CONVERSIONS.containsKey(block)) {
            return handleMossySpread(stack, level, pos, state, MOSSY_CONVERSIONS.get(block));
        }

        return false;
    }

    // -------------------------------------------------------------------------
    // Individual Block Handlers
    // -------------------------------------------------------------------------

    private static boolean handleSugarCane(ItemStack stack, Level level, BlockPos pos) {
        BlockPos top = pos;
        int upSteps = 0;
        while (upSteps < MAX_COLUMN_HEIGHT && level.isInsideBuildHeight(top.above()) && level.getBlockState(top.above()).is(Blocks.SUGAR_CANE)) {
            top = top.above();
            upSteps++;
        }
        BlockPos bottom = pos;
        int downSteps = 0;
        while (downSteps < MAX_COLUMN_HEIGHT && level.isInsideBuildHeight(bottom.below()) && level.getBlockState(bottom.below()).is(Blocks.SUGAR_CANE)) {
            bottom = bottom.below();
            downSteps++;
        }

        int height = top.getY() - bottom.getY() + 1;
        BlockPos growPos = top.above();
        BlockState caneState = Blocks.SUGAR_CANE.defaultBlockState();
        if (height >= MAX_COLUMN_HEIGHT
                || !level.isInsideBuildHeight(growPos)
                || !level.isEmptyBlock(growPos)
                || !caneState.canSurvive(level, growPos)) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            if (!serverLevel.setBlock(growPos, caneState, 3)) {
                return false;
            }
            stack.shrink(1);
            spawnExtraParticlesIfMoved(serverLevel, pos, growPos);
        }
        return true;
    }

    private static boolean handleCactus(ItemStack stack, Level level, BlockPos pos, boolean sneaking) {
        BlockPos top = pos;
        int upSteps = 0;
        while (upSteps < MAX_COLUMN_HEIGHT && level.isInsideBuildHeight(top.above()) && level.getBlockState(top.above()).is(Blocks.CACTUS)) {
            top = top.above();
            upSteps++;
        }
        BlockPos bottom = pos;
        int downSteps = 0;
        while (downSteps < MAX_COLUMN_HEIGHT && level.isInsideBuildHeight(bottom.below()) && level.getBlockState(bottom.below()).is(Blocks.CACTUS)) {
            bottom = bottom.below();
            downSteps++;
        }

        int height = top.getY() - bottom.getY() + 1;
        BlockPos aboveTop = top.above();
        if (!level.isInsideBuildHeight(aboveTop) || !level.isEmptyBlock(aboveTop)) {
            return false;
        }

        BlockState cactusState = Blocks.CACTUS.defaultBlockState();
        BlockState flowerState = Blocks.CACTUS_FLOWER.defaultBlockState();

        boolean canGrowCactus = height < MAX_COLUMN_HEIGHT && cactusState.canSurvive(level, aboveTop);
        boolean wantsBloom = sneaking || height >= MAX_COLUMN_HEIGHT || !canGrowCactus;

        BlockState toPlace;
        if (wantsBloom) {
            if (!flowerState.canSurvive(level, aboveTop)) {
                return false;
            }
            toPlace = flowerState;
        } else {
            toPlace = cactusState;
        }

        if (level instanceof ServerLevel serverLevel) {
            if (!serverLevel.setBlock(aboveTop, toPlace, 3)) {
                return false;
            }
            stack.shrink(1);
            spawnExtraParticlesIfMoved(serverLevel, pos, aboveTop);
        }
        return true;
    }

    private static boolean handleNetherWart(ItemStack stack, Level level, BlockPos pos, BlockState state) {
        int age = state.getValue(NetherWartBlock.AGE);
        if (age >= NetherWartBlock.MAX_AGE) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            int nextAge = Math.min(NetherWartBlock.MAX_AGE, age + 1 + serverLevel.getRandom().nextInt(2));
            serverLevel.setBlock(pos, state.setValue(NetherWartBlock.AGE, nextAge), 2);
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleMatureStem(ItemStack stack, Level level, BlockPos pos, Block stemBlock) {
        List<Direction> validDirs = new ArrayList<>(4);
        for (Direction dir : HORIZONTAL) {
            BlockPos fruitPos = pos.relative(dir);
            if (!level.isInsideBuildHeight(fruitPos) || !level.isEmptyBlock(fruitPos)) continue;
            BlockState below = level.getBlockState(fruitPos.below());
            if (below.is(Blocks.FARMLAND) || below.is(BlockTags.DIRT)) {
                validDirs.add(dir);
            }
        }
        if (validDirs.isEmpty()) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            Direction chosen = validDirs.get(serverLevel.getRandom().nextInt(validDirs.size()));
            BlockPos fruitPos = pos.relative(chosen);
            Block fruitBlock = (stemBlock == Blocks.PUMPKIN_STEM) ? Blocks.PUMPKIN : Blocks.MELON;
            Block attachedStem = (stemBlock == Blocks.PUMPKIN_STEM) ? Blocks.ATTACHED_PUMPKIN_STEM : Blocks.ATTACHED_MELON_STEM;

            serverLevel.setBlock(fruitPos, fruitBlock.defaultBlockState(), 3);
            serverLevel.setBlock(pos, attachedStem.defaultBlockState().setValue(AttachedStemBlock.FACING, chosen), 3);
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleMushroom(ItemStack stack, Level level, BlockPos pos, BlockState state, MushroomBlock mushroom, boolean sneaking) {
        if (level instanceof ServerLevel serverLevel) {
            RandomSource random = serverLevel.getRandom();
            boolean grew = false;
            if (!sneaking) {
                grew = mushroom.growMushroom(serverLevel, pos, state, random);
            }
            if (!grew) {
                int placed = spreadSmallMushroom(serverLevel, pos, state, random, sneaking ? 2 : 1);
                if (placed == 0) {
                    // Completely boxed in with no valid ground nearby: drop 1 small mushroom so bone meal isn't wasted
                    Block.popResource(serverLevel, pos, new ItemStack(mushroom));
                }
            }
            stack.shrink(1);
        }
        return true;
    }

    private static int spreadSmallMushroom(ServerLevel level, BlockPos origin, BlockState mushroomState, RandomSource random, int maxToPlace) {
        int placed = 0;
        for (int attempt = 0; attempt < 24 && placed < maxToPlace; attempt++) {
            int dx = random.nextInt(7) - 3;
            int dy = random.nextInt(3) - 1;
            int dz = random.nextInt(7) - 3;
            if (dx == 0 && dy == 0 && dz == 0) continue;

            BlockPos candidate = origin.offset(dx, dy, dz);
            if (!level.isInsideBuildHeight(candidate) || !level.isEmptyBlock(candidate)) continue;

            if (MushroomBlock.canSpreadTo(level, candidate) || mushroomState.canSurvive(level, candidate)) {
                if (level.setBlock(candidate, mushroomState, 3)) {
                    placed++;
                    spawnExtraParticlesIfMoved(level, origin, candidate);
                }
            }
        }
        return placed;
    }

    private static boolean handleMycelium(ItemStack stack, Level level, BlockPos pos) {
        if (!level.isInsideBuildHeight(pos.above()) || !level.isEmptyBlock(pos.above())) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            RandomSource random = serverLevel.getRandom();
            int placed = 0;
            for (int attempt = 0; attempt < 20 && placed < 4; attempt++) {
                BlockPos target = (attempt == 0)
                        ? pos.above()
                        : pos.offset(random.nextInt(5) - 2, random.nextInt(3) - 1, random.nextInt(5) - 2).above();
                if (!serverLevel.isInsideBuildHeight(target) || !serverLevel.isEmptyBlock(target)) continue;
                BlockState below = serverLevel.getBlockState(target.below());
                if (!below.is(Blocks.MYCELIUM) && !below.is(Blocks.PODZOL) && !below.is(BlockTags.DIRT)) continue;

                BlockState mushroom = random.nextBoolean()
                        ? Blocks.RED_MUSHROOM.defaultBlockState()
                        : Blocks.BROWN_MUSHROOM.defaultBlockState();
                if (mushroom.canSurvive(serverLevel, target) && serverLevel.setBlock(target, mushroom, 3)) {
                    placed++;
                }
            }
            if (placed == 0) return false;
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handlePodzol(ItemStack stack, Level level, BlockPos pos) {
        if (!level.isInsideBuildHeight(pos.above()) || !level.isEmptyBlock(pos.above())) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            RandomSource random = serverLevel.getRandom();
            int placed = 0;
            for (int attempt = 0; attempt < 20 && placed < 4; attempt++) {
                BlockPos target = (attempt == 0)
                        ? pos.above()
                        : pos.offset(random.nextInt(5) - 2, random.nextInt(3) - 1, random.nextInt(5) - 2).above();
                if (!serverLevel.isInsideBuildHeight(target) || !serverLevel.isEmptyBlock(target)) continue;
                BlockState below = serverLevel.getBlockState(target.below());
                if (!below.is(Blocks.PODZOL) && !below.is(BlockTags.DIRT)) continue;

                int roll = random.nextInt(10);
                BlockState plant;
                if (roll < 4) {
                    plant = Blocks.FERN.defaultBlockState();
                } else if (roll < 6) {
                    plant = Blocks.SHORT_GRASS.defaultBlockState();
                } else if (roll < 8) {
                    plant = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
                } else if (roll == 8) {
                    plant = Blocks.RED_MUSHROOM.defaultBlockState();
                } else {
                    plant = Blocks.BROWN_MUSHROOM.defaultBlockState();
                }

                if (plant.canSurvive(serverLevel, target) && serverLevel.setBlock(target, plant, 3)) {
                    placed++;
                }
            }
            if (placed == 0) return false;
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleLeafLitter(ItemStack stack, Level level, BlockPos pos, BlockState state) {
        var amountProp = ((SegmentableBlock) state.getBlock()).getSegmentAmountProperty();
        int amount = state.getValue(amountProp);
        if (level instanceof ServerLevel serverLevel) {
            if (amount < SegmentableBlock.MAX_SEGMENT) {
                serverLevel.setBlock(pos, state.setValue(amountProp, amount + 1), 2);
            } else {
                Block.popResource(serverLevel, pos, new ItemStack(Blocks.LEAF_LITTER));
            }
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleVine(ItemStack stack, Level level, BlockPos pos) {
        BlockPos bottom = pos;
        int steps = 0;
        while (steps < MAX_VINE_SCAN && level.isInsideBuildHeight(bottom.below()) && level.getBlockState(bottom.below()).is(Blocks.VINE)) {
            bottom = bottom.below();
            steps++;
        }

        BlockPos growPos = bottom.below();
        if (!level.isInsideBuildHeight(growPos) || !level.isEmptyBlock(growPos)) {
            return false;
        }

        BlockState bottomState = level.getBlockState(bottom);
        BlockState nextState = Blocks.VINE.defaultBlockState();
        boolean anyHorizontal = false;
        for (Direction dir : HORIZONTAL) {
            BooleanProperty prop = VineBlock.getPropertyForFace(dir);
            if (bottomState.getValue(prop)) {
                nextState = nextState.setValue(prop, true);
                anyHorizontal = true;
            }
        }
        // Ceiling-only vine: attach to any sturdy horizontal wall beside growPos
        if (!anyHorizontal) {
            for (Direction dir : HORIZONTAL) {
                if (VineBlock.isAcceptableNeighbour(level, growPos.relative(dir), dir)) {
                    nextState = nextState.setValue(VineBlock.getPropertyForFace(dir), true);
                    anyHorizontal = true;
                }
            }
        }
        if (!anyHorizontal || !nextState.canSurvive(level, growPos)) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            if (!serverLevel.setBlock(growPos, nextState, 3)) {
                return false;
            }
            stack.shrink(1);
            spawnExtraParticlesIfMoved(serverLevel, pos, growPos);
        }
        return true;
    }

    private static boolean handleChorusFlower(ItemStack stack, Level level, BlockPos pos, BlockState state) {
        int age = state.getValue(ChorusFlowerBlock.AGE);
        BlockPos above = pos.above();
        if (age >= ChorusFlowerBlock.DEAD_AGE || !level.isInsideBuildHeight(above) || !level.isEmptyBlock(above)) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            state.randomTick(serverLevel, pos, serverLevel.getRandom());
            // Verify growth actually occurred (flower moved/branched or aged)
            if (serverLevel.getBlockState(pos).equals(state) && serverLevel.isEmptyBlock(above)) {
                return false;
            }
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleLilyPad(ItemStack stack, Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            RandomSource random = serverLevel.getRandom();
            BlockState lilyState = Blocks.LILY_PAD.defaultBlockState();
            boolean placed = false;
            for (int attempt = 0; attempt < 16; attempt++) {
                int dx = random.nextInt(5) - 2;
                int dz = random.nextInt(5) - 2;
                if (dx == 0 && dz == 0) continue;
                BlockPos candidate = pos.offset(dx, 0, dz);
                if (serverLevel.isEmptyBlock(candidate) && lilyState.canSurvive(serverLevel, candidate)) {
                    if (serverLevel.setBlock(candidate, lilyState, 3)) {
                        placed = true;
                        spawnExtraParticlesIfMoved(serverLevel, pos, candidate);
                        break;
                    }
                }
            }
            if (!placed) {
                Block.popResource(serverLevel, pos, new ItemStack(Blocks.LILY_PAD));
            }
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleSpreadableOrDrop(ItemStack stack, Level level, BlockPos pos, BlockState state, int maxSpread) {
        if (level instanceof ServerLevel serverLevel) {
            RandomSource random = serverLevel.getRandom();
            BlockState defaultState = state.getBlock().defaultBlockState();
            int placed = 0;
            for (int attempt = 0; attempt < 18 && placed < maxSpread; attempt++) {
                int dx = random.nextInt(5) - 2;
                int dy = random.nextInt(3) - 1;
                int dz = random.nextInt(5) - 2;
                if (dx == 0 && dy == 0 && dz == 0) continue;
                BlockPos candidate = pos.offset(dx, dy, dz);
                if (serverLevel.isInsideBuildHeight(candidate)
                        && serverLevel.isEmptyBlock(candidate)
                        && defaultState.canSurvive(serverLevel, candidate)) {
                    if (serverLevel.setBlock(candidate, defaultState, 3)) {
                        placed++;
                        spawnExtraParticlesIfMoved(serverLevel, pos, candidate);
                    }
                }
            }
            if (placed == 0) {
                Block.popResource(serverLevel, pos, new ItemStack(state.getBlock()));
            }
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleDuplicateDrop(ItemStack stack, Level level, BlockPos pos, Block dropBlock) {
        if (level instanceof ServerLevel serverLevel) {
            Block.popResource(serverLevel, pos, new ItemStack(dropBlock));
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleCoralBlock(ItemStack stack, Level level, BlockPos pos, CoralFamily family) {
        List<Direction> waterSides = new ArrayList<>();
        for (Direction dir : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos sidePos = pos.relative(dir);
            if (!level.isInsideBuildHeight(sidePos)) continue;
            BlockState sideState = level.getBlockState(sidePos);
            if (sideState.is(Blocks.WATER) && sideState.getFluidState().isSource()) {
                waterSides.add(dir);
            }
        }
        if (waterSides.isEmpty()) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            RandomSource random = serverLevel.getRandom();
            Collections.shuffle(waterSides, new java.util.Random(random.nextLong()));
            int targetCount = Math.min(waterSides.size(), 1 + random.nextInt(2));
            int placed = 0;
            for (int i = 0; i < targetCount; i++) {
                Direction dir = waterSides.get(i);
                BlockPos sidePos = pos.relative(dir);
                BlockState toPlace;
                if (dir == Direction.UP) {
                    toPlace = (random.nextBoolean() ? family.plant() : family.fan())
                            .defaultBlockState()
                            .setValue(BaseCoralPlantTypeBlock.WATERLOGGED, true);
                } else {
                    toPlace = family.wallFan()
                            .defaultBlockState()
                            .setValue(BaseCoralWallFanBlock.FACING, dir)
                            .setValue(BaseCoralPlantTypeBlock.WATERLOGGED, true);
                }
                if (toPlace.canSurvive(serverLevel, sidePos) && serverLevel.setBlock(sidePos, toPlace, 3)) {
                    placed++;
                }
            }
            if (placed == 0) return false;
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleLiveCoralPlant(ItemStack stack, Level level, BlockPos pos, BlockState state, Block block) {
        if (!state.getValue(BaseCoralPlantTypeBlock.WATERLOGGED)) {
            return false;
        }
        return handleDuplicateDrop(stack, level, pos, block);
    }

    private static boolean handleDirtSpread(ItemStack stack, Level level, BlockPos pos) {
        if (!level.isInsideBuildHeight(pos.above()) || !level.isEmptyBlock(pos.above())) {
            return false;
        }
        List<Block> spreadSources = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos neighbor = pos.offset(dx, dy, dz);
                    if (!level.isInsideBuildHeight(neighbor)) continue;
                    Block nb = level.getBlockState(neighbor).getBlock();
                    if (nb == Blocks.GRASS_BLOCK || nb == Blocks.MYCELIUM || nb == Blocks.PODZOL) {
                        spreadSources.add(nb);
                    }
                }
            }
        }
        if (spreadSources.isEmpty()) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            Block chosen = spreadSources.get(serverLevel.getRandom().nextInt(spreadSources.size()));
            serverLevel.setBlock(pos, chosen.defaultBlockState(), 3);
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleMultifaceSpread(ItemStack stack, Level level, BlockPos pos, BlockState state, MultifaceBlock block) {
        MultifaceSpreader spreader = new MultifaceSpreader(block);
        boolean canSpread = false;
        for (Direction dir : Direction.values()) {
            if (spreader.canSpreadInAnyDirection(state, level, pos, dir)) {
                canSpread = true;
                break;
            }
        }
        if (!canSpread) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            if (spreader.spreadFromRandomFaceTowardRandomDirection(state, serverLevel, pos, serverLevel.getRandom()).isEmpty()) {
                return false;
            }
            stack.shrink(1);
        }
        return true;
    }

    private static boolean handleBuddingAmethyst(ItemStack stack, Level level, BlockPos pos) {
        List<Direction> growableDirs = new ArrayList<>();
        for (Direction dir : Direction.values()) {
            BlockPos sidePos = pos.relative(dir);
            if (!level.isInsideBuildHeight(sidePos)) continue;
            BlockState sideState = level.getBlockState(sidePos);
            if (BuddingAmethystBlock.canClusterGrowAtState(sideState)) {
                growableDirs.add(dir);
            } else if (nextAmethystStage(sideState.getBlock()) != null
                    && sideState.getValue(AbstractCrystalClusterBlock.FACING) == dir) {
                growableDirs.add(dir);
            }
        }
        if (growableDirs.isEmpty()) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            Direction dir = growableDirs.get(serverLevel.getRandom().nextInt(growableDirs.size()));
            BlockPos sidePos = pos.relative(dir);
            BlockState sideState = serverLevel.getBlockState(sidePos);
            Block nextBlock = BuddingAmethystBlock.canClusterGrowAtState(sideState)
                    ? Blocks.SMALL_AMETHYST_BUD
                    : nextAmethystStage(sideState.getBlock());
            if (nextBlock == null) return false;

            boolean waterlogged = sideState.getFluidState().getType() == Fluids.WATER;
            BlockState nextState = nextBlock.defaultBlockState()
                    .setValue(AbstractCrystalClusterBlock.FACING, dir)
                    .setValue(AbstractCrystalClusterBlock.WATERLOGGED, waterlogged);
            serverLevel.setBlock(sidePos, nextState, 3);
            stack.shrink(1);
            spawnExtraParticlesIfMoved(serverLevel, pos, sidePos);
        }
        return true;
    }

    private static boolean handleAmethystBud(ItemStack stack, Level level, BlockPos pos, BlockState state, Block block) {
        Block nextBlock = nextAmethystStage(block);
        if (nextBlock == null) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            BlockState nextState = nextBlock.defaultBlockState()
                    .setValue(AbstractCrystalClusterBlock.FACING, state.getValue(AbstractCrystalClusterBlock.FACING))
                    .setValue(AbstractCrystalClusterBlock.WATERLOGGED, state.getValue(AbstractCrystalClusterBlock.WATERLOGGED));
            serverLevel.setBlock(pos, nextState, 3);
            stack.shrink(1);
        }
        return true;
    }

    private static Block nextAmethystStage(Block block) {
        if (block == Blocks.SMALL_AMETHYST_BUD) return Blocks.MEDIUM_AMETHYST_BUD;
        if (block == Blocks.MEDIUM_AMETHYST_BUD) return Blocks.LARGE_AMETHYST_BUD;
        if (block == Blocks.LARGE_AMETHYST_BUD) return Blocks.AMETHYST_CLUSTER;
        return null;
    }

    private static boolean handleSpeleothem(ItemStack stack, Level level, BlockPos pos, BlockState state, Block block) {
        Direction tipDir = state.getValue(SpeleothemBlock.TIP_DIRECTION);
        Direction opposite = tipDir.getOpposite();

        // Walk toward the tip
        BlockPos tip = pos;
        int toTip = 0;
        while (toTip < MAX_SPELEOTHEM_LENGTH) {
            BlockPos next = tip.relative(tipDir);
            if (!level.isInsideBuildHeight(next)) break;
            BlockState nextState = level.getBlockState(next);
            if (nextState.is(block) && nextState.getValue(SpeleothemBlock.TIP_DIRECTION) == tipDir) {
                tip = next;
                toTip++;
            } else {
                break;
            }
        }

        // Measure total length back toward base
        BlockPos base = tip;
        int length = 1;
        while (length < MAX_SPELEOTHEM_LENGTH) {
            BlockPos prev = base.relative(opposite);
            if (!level.isInsideBuildHeight(prev)) break;
            BlockState prevState = level.getBlockState(prev);
            if (prevState.is(block) && prevState.getValue(SpeleothemBlock.TIP_DIRECTION) == tipDir) {
                base = prev;
                length++;
            } else {
                break;
            }
        }

        BlockPos growPos = tip.relative(tipDir);
        if (length >= MAX_SPELEOTHEM_LENGTH || !level.isInsideBuildHeight(growPos)) {
            return false;
        }
        BlockState growTargetState = level.getBlockState(growPos);
        boolean isAir = growTargetState.isAir();
        boolean isWaterSource = growTargetState.is(Blocks.WATER) && growTargetState.getFluidState().isSource();
        if (!isAir && !isWaterSource) {
            return false;
        }

        BlockState newTip = block.defaultBlockState()
                .setValue(SpeleothemBlock.TIP_DIRECTION, tipDir)
                .setValue(SpeleothemBlock.THICKNESS, SpeleothemThickness.TIP)
                .setValue(SpeleothemBlock.WATERLOGGED, isWaterSource);

        if (level instanceof ServerLevel serverLevel) {
            BlockState updatedTip = Block.updateFromNeighbourShapes(newTip, serverLevel, growPos);
            if (!serverLevel.setBlock(growPos, updatedTip, 3)) {
                return false;
            }
            stack.shrink(1);
            spawnExtraParticlesIfMoved(serverLevel, pos, growPos);
        }
        return true;
    }

    private static boolean handleMossySpread(ItemStack stack, Level level, BlockPos pos, BlockState state, Block mossyVariant) {
        boolean nearMoss = false;
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = pos.relative(dir);
            if (!level.isInsideBuildHeight(neighbor)) continue;
            Block nb = level.getBlockState(neighbor).getBlock();
            if (nb == Blocks.MOSS_BLOCK
                    || nb == Blocks.MOSS_CARPET
                    || nb == Blocks.PALE_MOSS_BLOCK
                    || nb == Blocks.PALE_MOSS_CARPET
                    || nb == Blocks.VINE
                    || MOSSY_CONVERSIONS.containsValue(nb)) {
                nearMoss = true;
                break;
            }
        }
        if (!nearMoss) {
            return false;
        }

        if (level instanceof ServerLevel serverLevel) {
            serverLevel.setBlock(pos, mossyVariant.withPropertiesOf(state), 3);
            stack.shrink(1);
        }
        return true;
    }

    private static void spawnExtraParticlesIfMoved(ServerLevel level, BlockPos clickedPos, BlockPos effectPos) {
        if (!clickedPos.equals(effectPos)) {
            level.sendParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    effectPos.getX() + 0.5,
                    effectPos.getY() + 0.5,
                    effectPos.getZ() + 0.5,
                    10, 0.35, 0.35, 0.35, 0.0
            );
        }
    }
}
