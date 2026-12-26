package com.lucaciuc.instantfarms;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * All farms. The current layouts live in PlantFarms, FieldFarms, StoneFarms and MobFarms. The build methods
 * in this class are the layouts from before 1.3.0 and 1.4.0: nobody can craft them any more, but farms that already stand
 * in a world still need them to be protected and packed up. Local {@code +Z} (SOUTH) faces the player.
 */
public final class FarmRegistry {
    private static final Map<String, FarmBlueprint> BY_ID = new LinkedHashMap<>();
    private static final List<FarmBlueprint> ALL = new ArrayList<>();
    /** Layouts from before 1.3.0 and 1.4.0. Not craftable any more, but farms already placed in a world still use them. */
    private static final List<FarmBlueprint> LEGACY = new ArrayList<>();

    static {
        register(PlantFarms.crops());
        register(PlantFarms.megaCrops());
        register(PlantFarms.sugarCane());
        register(PlantFarms.megaSugarCane());
        register(PlantFarms.bamboo());
        register(PlantFarms.megaBamboo());
        register(PlantFarms.pumpkinMelon());
        register(PlantFarms.megaPumpkinMelon());
        register(FieldFarms.kelp());
        register(FieldFarms.cactus());
        register(FieldFarms.berries());
        register(FieldFarms.cocoa());
        register(FieldFarms.netherWart());
        register(StoneFarms.cobblestone());
        register(StoneFarms.stoneBasalt());
        register(StoneFarms.dripstoneLava());
        register(StoneFarms.boneMeal());
        register(StoneFarms.superSmelter());
        register(MobFarms.wool());
        register(MobFarms.honey());
        register(MobFarms.chicken());
        register(MobFarms.cow());
        register(MobFarms.iron());
        register(MobFarms.mobGrinder());
        register(MobFarms.creeper());
        LEGACY.add(buildWheatFarm());
        LEGACY.add(buildSugarCaneFarm());
        LEGACY.add(buildBambooFarm());
        LEGACY.add(buildPumpkinMelonFarm());
        LEGACY.add(buildKelpFarm());
        LEGACY.add(buildCactusFarm());
        LEGACY.add(buildCobbleGen());
        LEGACY.add(buildStoneBasaltGen());
        LEGACY.add(buildWoolFarm());
        LEGACY.add(buildHoneyFarm());
        LEGACY.add(buildChickenCooker());
        LEGACY.add(buildCowPen());
        LEGACY.add(buildMossBonemealFarm());
        LEGACY.add(buildBerryFarm());
        LEGACY.add(buildCocoaFarm());
        LEGACY.add(buildDripstoneLavaFarm());
        LEGACY.add(buildNetherWartFarm());
        LEGACY.add(buildSuperSmelter());
        LEGACY.add(buildMobGrinder());
        LEGACY.add(buildCreeperGunpowderFarm());
        LEGACY.add(buildIronGolemFarm());
    }

    private FarmRegistry() {
    }

    private static void register(FarmBlueprint bp) {
        BY_ID.put(bp.id, bp);
        ALL.add(bp);
    }

    public static List<FarmBlueprint> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static FarmBlueprint get(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    /** The layout a placed farm was really built with, found by its saved size. Null if no known layout fits. */
    public static FarmBlueprint forPlaced(String id, int sizeX, int sizeY, int sizeZ) {
        FarmBlueprint now = get(id);
        if (now != null && now.sizeX == sizeX && now.sizeY == sizeY && now.sizeZ == sizeZ) return now;
        for (FarmBlueprint old : LEGACY) {
            if (old.id.equals(id) && old.sizeX == sizeX && old.sizeY == sizeY && old.sizeZ == sizeZ) return old;
        }
        return null;
    }

    // ---- Shared state helpers ----
    private static BlockState chest(Direction facing, ChestType type) {
        return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing).setValue(ChestBlock.TYPE, type);
    }

    private static void putDoubleChestSouth(FarmBlueprint.Builder b, int x, int y, int z) {
        b.setPass(x, y, z, chest(Direction.SOUTH, ChestType.RIGHT), 0);
        b.setPass(x + 1, y, z, chest(Direction.SOUTH, ChestType.LEFT), 0);
    }

    private static BlockState hopper(Direction facing) {
        return Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing);
    }

    private static BlockState observer(Direction facing) {
        return Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, facing);
    }

    private static BlockState piston(Direction facing) {
        return Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, facing);
    }

    private static BlockState dispenser(Direction facing) {
        return Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, facing);
    }

    private static BlockState bottomSlab(net.minecraft.world.level.block.Block block) {
        return block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    }

    private static BlockState topSlab(net.minecraft.world.level.block.Block block) {
        return block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
    }

    private static void putBed(FarmBlueprint.Builder b, int fx, int fy, int fz, Direction facing) {
        b.setPass(fx, fy, fz, Blocks.BED.red().defaultBlockState()
                .setValue(BedBlock.FACING, facing).setValue(BedBlock.PART, BedPart.FOOT), 1);
        int hx = fx + facing.getStepX();
        int hz = fz + facing.getStepZ();
        b.setPass(hx, fy, hz, Blocks.BED.red().defaultBlockState()
                .setValue(BedBlock.FACING, facing).setValue(BedBlock.PART, BedPart.HEAD), 1);
    }

    // 1. Wheat / Crop Farm (9x4x10)
    private static FarmBlueprint buildWheatFarm() {
        var b = new FarmBlueprint.Builder("wheat_farm", "Wheat & Crop Farm", FarmBlueprint.Category.CROP,
                "Fully irrigated 9x9 farmland with composter, lanterns, Lily Pad, and starter seeds.", 0xFF7BE85A, 9, 4, 10);
        b.fill(0, 0, 0, 8, 0, 8, Blocks.OAK_PLANKS);
        for (int x = 1; x <= 7; x++) {
            for (int z = 1; z <= 7; z++) {
                if (x == 4 && z == 4) {
                    b.setPass1(4, 0, 4, Blocks.WATER);
                    b.setPass1(4, 1, 4, Blocks.LILY_PAD);
                } else {
                    b.set(x, 0, z, Blocks.FARMLAND.defaultBlockState().setValue(BlockStateProperties.MOISTURE, 7));
                    b.setPass1(x, 1, z, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 3));
                }
            }
        }
        // Corner fence lamps
        int[][] corners = {{0, 0}, {8, 0}, {0, 8}, {8, 8}};
        for (int[] c : corners) {
            b.set(c[0], 1, c[1], Blocks.OAK_FENCE);
            b.setPass1(c[0], 2, c[1], Blocks.LANTERN);
        }
        // Front utility strip
        b.fill(0, 0, 9, 8, 0, 9, Blocks.COBBLESTONE);
        b.set(2, 1, 9, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, 0));
        putDoubleChestSouth(b, 3, 1, 9);
        b.set(6, 1, 9, Blocks.CRAFTING_TABLE);
        b.fillContainer(3, 1, 9, Items.WHEAT_SEEDS, 32);
        b.fillContainer(4, 1, 9, Items.BONE_MEAL, 16);
        return b.build();
    }

    // 2. Auto Sugar Cane Farm (10x4x5)
    private static FarmBlueprint buildSugarCaneFarm() {
        var b = new FarmBlueprint.Builder("sugar_cane", "Sugar Cane Farm", FarmBlueprint.Category.CROP,
                "8-wide observer + piston harvester with sealed water trench and hopper chest.", 0xFF55EE88, 10, 4, 5);
        b.fill(0, 0, 0, 9, 0, 4, Blocks.STONE_BRICKS);
        for (int x = 1; x <= 8; x++) {
            b.set(x, 1, 0, Blocks.STONE_BRICKS);
            b.set(x, 2, 0, Blocks.STONE_BRICKS);
            b.setPass1(x, 3, 0, Blocks.REDSTONE_WIRE);
            b.setPass1(x, 1, 1, Blocks.WATER); // Sealed irrigation source behind sand
            b.setPass1(x, 2, 1, piston(Direction.SOUTH));
            b.setPass1(x, 3, 1, observer(Direction.SOUTH));
            b.set(x, 1, 2, Blocks.SAND);
            b.setPass1(x, 2, 2, Blocks.SUGAR_CANE);
            b.setPass1(x, 1, 3, hopper(Direction.WEST)); // Open air above at y=2..3 for zero-loss drops!
        }
        // Seal water ends & sides
        b.fill(0, 1, 0, 0, 3, 2, Blocks.STONE_BRICKS);
        b.fill(9, 1, 0, 9, 3, 2, Blocks.STONE_BRICKS);
        b.set(0, 2, 3, Blocks.GLASS);
        b.set(0, 3, 3, Blocks.GLASS);
        b.set(9, 1, 3, Blocks.STONE_BRICKS);
        b.set(9, 2, 3, Blocks.GLASS);
        b.set(9, 3, 3, Blocks.GLASS);
        // Front collection chest fed by hopper(WEST) at (1,1,3)
        b.set(0, 1, 3, chest(Direction.SOUTH, ChestType.SINGLE));
        // Outer glass front wall at z=4 keeps every popped cane inside the hopper lane
        b.fill(0, 1, 4, 9, 3, 4, Blocks.GLASS);
        b.clear(0, 1, 4); // Clear space to open the chest cleanly
        return b.build();
    }

    // 3. Auto Bamboo Farm (10x5x5)
    private static FarmBlueprint buildBambooFarm() {
        var b = new FarmBlueprint.Builder("bamboo", "Bamboo Farm", FarmBlueprint.Category.CROP,
                "8-wide automated bamboo cutter for scaffolding, sticks, and endless furnace fuel.", 0xFF84E042, 10, 5, 5);
        b.fill(0, 0, 0, 9, 0, 4, Blocks.STONE_BRICKS);
        for (int x = 1; x <= 8; x++) {
            b.set(x, 1, 0, Blocks.STONE_BRICKS);
            b.set(x, 2, 0, Blocks.STONE_BRICKS);
            b.setPass1(x, 3, 0, Blocks.REDSTONE_WIRE);
            b.set(x, 1, 1, Blocks.STONE_BRICKS);
            b.setPass1(x, 2, 1, piston(Direction.SOUTH));
            b.setPass1(x, 3, 1, observer(Direction.SOUTH));
            b.set(x, 1, 2, Blocks.DIRT);
            b.setPass1(x, 2, 2, Blocks.BAMBOO);
            b.setPass1(x, 1, 3, hopper(Direction.WEST)); // Open air above at y=2..3 for zero-loss drops!
        }
        b.fill(0, 1, 0, 0, 4, 2, Blocks.STONE_BRICKS);
        b.fill(9, 1, 0, 9, 4, 2, Blocks.STONE_BRICKS);
        b.set(0, 2, 3, Blocks.GLASS);
        b.set(0, 3, 3, Blocks.GLASS);
        b.set(9, 1, 3, Blocks.STONE_BRICKS);
        b.set(9, 2, 3, Blocks.GLASS);
        b.set(9, 3, 3, Blocks.GLASS);
        b.fill(1, 4, 1, 8, 4, 4, Blocks.GLASS);
        b.set(0, 4, 3, Blocks.STONE_BRICKS);
        b.set(9, 4, 3, Blocks.STONE_BRICKS);
        b.set(0, 4, 4, Blocks.STONE_BRICKS);
        b.set(9, 4, 4, Blocks.STONE_BRICKS);
        b.set(0, 1, 3, chest(Direction.SOUTH, ChestType.SINGLE));
        b.fill(0, 1, 4, 9, 3, 4, Blocks.GLASS);
        b.clear(0, 1, 4);
        return b.build();
    }

    // 4. Auto Pumpkin & Melon Farm (10x6x5)
    private static FarmBlueprint buildPumpkinMelonFarm() {
        var b = new FarmBlueprint.Builder("pumpkin_melon", "Pumpkin & Melon Farm", FarmBlueprint.Category.CROP,
                "4 Pumpkin/Melon stems with observer-triggered pistons & Hopper Minecart collection.", 0xFFFF9A2E, 10, 6, 5);
        b.entitySummary("1 Hopper Minecart");
        b.fill(0, 0, 0, 9, 0, 4, Blocks.COBBLESTONE);
        // Sub-surface Hopper Minecart shuttle track at y=1, z=3 sucking drops straight through dirt!
        b.set(0, 1, 3, Blocks.REDSTONE_BLOCK);
        b.set(9, 1, 3, Blocks.REDSTONE_BLOCK);
        for (int x = 1; x <= 8; x++) {
            b.setPass1(x, 1, 3, (x == 1 || x == 8)
                    ? Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.POWERED, true)
                    : Blocks.RAIL.defaultBlockState());
        }
        // Hopper beneath east end (x=1, y=0, z=3) -> front chest at (1, 0, 4)
        b.setPass1(1, 0, 3, hopper(Direction.SOUTH));
        b.set(1, 0, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        b.fill(0, 1, 0, 9, 1, 2, Blocks.COBBLESTONE);
        b.fill(0, 1, 4, 9, 1, 4, Blocks.COBBLESTONE);
        b.clear(1, 1, 4); // Keep chest lid clear

        // Rear wall + glass enclosure
        b.fill(0, 2, 0, 9, 4, 0, Blocks.COBBLESTONE);
        b.fill(0, 2, 1, 0, 4, 4, Blocks.GLASS);
        b.fill(9, 2, 1, 9, 4, 4, Blocks.GLASS);
        b.fill(0, 2, 4, 9, 4, 4, Blocks.GLASS);
        b.setPass1(4, 4, 1, Blocks.GLOWSTONE);

        // Soil bed at y=2
        b.fill(1, 2, 1, 8, 2, 1, Blocks.STONE_BRICKS);
        b.fill(1, 2, 2, 8, 2, 2, Blocks.STONE_BRICKS);
        b.fill(1, 2, 3, 8, 2, 3, Blocks.DIRT);

        // 4 deterministic zero-QC units at x = 1, 3, 5, 7:
        // observer(DOWN) watches stem -> strongly powers (x,5,2) -> adjacent wire (x+1,5,2) -> (x+1,5,3)
        // -> weakly powers (x+1,4,3) solid block -> directly fires piston(DOWN) at (x,4,3)!
        for (int i = 0; i < 4; i++) {
            int x = 1 + i * 2;
            b.setPass1(x, 2, 1, Blocks.WATER);
            b.set(x, 2, 2, Blocks.FARMLAND.defaultBlockState().setValue(BlockStateProperties.MOISTURE, 7));
            b.setPass1(x, 3, 2, (i % 2 == 0 ? Blocks.PUMPKIN_STEM : Blocks.MELON_STEM).defaultBlockState());
            b.setPass1(x, 4, 2, observer(Direction.DOWN));
            b.set(x, 5, 2, Blocks.COBBLESTONE);
            b.set(x + 1, 4, 2, Blocks.COBBLESTONE);
            b.setPass1(x + 1, 5, 2, Blocks.REDSTONE_WIRE);
            b.set(x + 1, 4, 3, Blocks.COBBLESTONE);
            b.setPass1(x + 1, 5, 3, Blocks.REDSTONE_WIRE);
            b.setPass1(x, 4, 3, piston(Direction.DOWN));
        }
        b.spawnEntity(1.4, 1.15, 3.5, EntityTypes.HOPPER_MINECART, null, false); // Starts right on powered rail against bumper!
        b.addCost(Items.MINECART, 1);
        b.addCost(Items.CHEST, 1);
        return b.build();
    }

    // 5. Auto Kelp Aquarium Farm (9x7x4)
    private static FarmBlueprint buildKelpFarm() {
        var b = new FarmBlueprint.Builder("kelp", "Kelp Farm", FarmBlueprint.Category.CROP,
                "Enclosed kelp tank: pistons snap kelp, top stream flushes drops into hopper chest.", 0xFF2EC4B6, 9, 7, 4);
        b.fill(0, 0, 0, 8, 0, 3, Blocks.PRISMARINE_BRICKS);
        b.fill(0, 1, 0, 8, 6, 0, Blocks.PRISMARINE_BRICKS);
        b.fill(0, 1, 1, 0, 6, 3, Blocks.PRISMARINE_BRICKS); // Solid left wall seals top water cleanly!
        b.fill(8, 1, 1, 8, 6, 3, Blocks.PRISMARINE_BRICKS);
        // Hopper chimney at x=1 draining floating kelp straight into chest at (1,1,3)
        b.setPass1(1, 4, 2, hopper(Direction.DOWN));
        b.setPass1(1, 3, 2, hopper(Direction.DOWN));
        b.setPass1(1, 2, 2, hopper(Direction.DOWN));
        b.setPass1(1, 1, 2, hopper(Direction.SOUTH));
        b.set(1, 1, 3, chest(Direction.SOUTH, ChestType.SINGLE));
        b.set(1, 1, 1, Blocks.PRISMARINE_BRICKS);
        b.set(1, 2, 1, Blocks.PRISMARINE_BRICKS);
        b.set(1, 3, 1, Blocks.PRISMARINE_BRICKS);
        b.set(1, 4, 1, Blocks.PRISMARINE_BRICKS);
        b.set(1, 5, 1, Blocks.PRISMARINE_BRICKS);
        b.set(1, 2, 3, Blocks.GLASS);
        b.set(1, 3, 3, Blocks.GLASS);
        b.set(1, 4, 3, Blocks.GLASS);
        b.set(1, 5, 3, Blocks.GLASS);
        b.set(1, 6, 2, Blocks.GLASS);

        for (int x = 2; x <= 7; x++) {
            b.set(x, 1, 1, Blocks.PRISMARINE_BRICKS);
            b.set(x, 2, 1, Blocks.PRISMARINE_BRICKS);
            b.setPass1(x, 3, 1, piston(Direction.SOUTH));
            b.setPass1(x, 4, 1, observer(Direction.SOUTH));
            b.setPass1(x, 4, 0, Blocks.REDSTONE_WIRE); // Weakly powers (x,3,0) -> fires piston(SOUTH)!
            b.set(x, 5, 1, Blocks.PRISMARINE_BRICKS);
            b.set(x, 1, 2, Blocks.SAND);
            b.setPass1(x, 2, 2, Blocks.KELP_PLANT);
            b.setPass1(x, 3, 2, Blocks.KELP);
            b.setPass1(x, 4, 2, Blocks.WATER);
            // Glass viewing front wall seals all water cleanly inside z=2
            b.set(x, 1, 3, Blocks.PRISMARINE_BRICKS);
            b.set(x, 2, 3, Blocks.GLASS);
            b.set(x, 3, 3, Blocks.GLASS);
            b.set(x, 4, 3, Blocks.GLASS);
            b.set(x, 5, 3, Blocks.GLASS);
        }
        // Single top water source at (7,5,2) pushes floating kelp WEST into hopper chimney (1,4,2)!
        b.setPass1(7, 5, 2, Blocks.WATER);
        b.fill(1, 6, 1, 7, 6, 3, Blocks.GLASS);
        b.setPass1(3, 6, 2, Blocks.SEA_LANTERN);
        b.setPass1(6, 6, 2, Blocks.SEA_LANTERN);
        return b.build();
    }

    // 6. Auto Cactus Farm (7x6x7)
    private static FarmBlueprint buildCactusFarm() {
        var b = new FarmBlueprint.Builder("cactus", "Cactus Farm", FarmBlueprint.Category.CROP,
                "Classic 4-pillar auto-breaking cactus tower draining into a center hopper & chest.", 0xFF3CC14E, 7, 6, 7);
        b.fill(0, 0, 0, 6, 0, 6, Blocks.COBBLESTONE);
        b.walls(0, 1, 0, 6, 2, 6, Blocks.COBBLESTONE);
        b.walls(0, 3, 0, 6, 5, 6, Blocks.GLASS);
        // Corner water pushing popped cacti to center hopper
        b.setPass1(1, 1, 1, Blocks.WATER);
        b.setPass1(5, 1, 1, Blocks.WATER);
        b.setPass1(1, 1, 5, Blocks.WATER);
        b.setPass1(5, 1, 5, Blocks.WATER);
        // Center drain -> front chest at y=0
        b.setPass1(3, 0, 3, hopper(Direction.SOUTH));
        b.setPass1(3, 0, 4, hopper(Direction.SOUTH));
        b.setPass1(3, 0, 5, hopper(Direction.SOUTH));
        b.set(3, 0, 6, chest(Direction.SOUTH, ChestType.SINGLE));
        b.set(3, 1, 6, Blocks.GLASS); // Seals water while keeping chest lid operable!
        // 4 floating sand + cactus pillars
        int[][] pillars = {{2, 2}, {4, 2}, {2, 4}, {4, 4}};
        for (int[] p : pillars) {
            b.set(p[0], 2, p[1], Blocks.SAND);
            b.setPass1(p[0], 3, p[1], Blocks.CACTUS);
        }
        // Auto-break fence cross at height y=4 (orthogonal contact pops every cactus at height 2!)
        b.setPass1(3, 4, 2, Blocks.OAK_FENCE);
        b.setPass1(3, 4, 4, Blocks.OAK_FENCE);
        b.setPass1(2, 4, 3, Blocks.OAK_FENCE);
        b.setPass1(4, 4, 3, Blocks.OAK_FENCE);
        return b.build();
    }

    // 7. Safe Cobblestone Generator (5x3x5)
    private static FarmBlueprint buildCobbleGen() {
        var b = new FarmBlueprint.Builder("cobblestone_gen", "Cobblestone Gen Farm", FarmBlueprint.Category.RESOURCE,
                "Obsidian-backed infinite cobblestone generator with hopper & chest underneath.", 0xFF9EA8B4, 5, 3, 5);
        b.fill(0, 0, 0, 4, 0, 4, Blocks.STONE_BRICKS);
        b.setPass1(2, 0, 2, hopper(Direction.SOUTH));
        b.setPass1(2, 0, 3, hopper(Direction.SOUTH));
        b.set(2, 0, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        // Walls framing water + cobble + lava
        b.set(1, 1, 1, Blocks.STONE_BRICKS);
        b.set(2, 1, 1, Blocks.OBSIDIAN); // Stops accidental mining behind cobble!
        b.set(3, 1, 1, Blocks.STONE_BRICKS);
        b.set(0, 1, 2, Blocks.STONE_BRICKS);
        b.set(4, 1, 2, Blocks.STONE_BRICKS);
        b.set(1, 1, 3, Blocks.STONE_BRICKS);
        b.set(3, 1, 3, Blocks.STONE_BRICKS);
        b.setPass1(1, 1, 2, Blocks.WATER);
        b.set(2, 1, 2, Blocks.COBBLESTONE);
        b.setPass1(3, 1, 2, Blocks.LAVA);
        b.set(1, 2, 2, bottomSlab(Blocks.STONE_BRICK_SLAB));
        b.set(3, 2, 2, bottomSlab(Blocks.STONE_BRICK_SLAB));
        b.setPass1(2, 2, 1, Blocks.LANTERN);
        return b.build();
    }

    // 8. Dual Stone & Basalt Generator (7x3x5)
    private static FarmBlueprint buildStoneBasaltGen() {
        var b = new FarmBlueprint.Builder("stone_basalt_gen", "Basalt & Cobble Farm", FarmBlueprint.Category.RESOURCE,
                "Side-by-side Basalt (Blue Ice + Soul Soil) and Cobblestone generator over hoppers.", 0xFF6B778C, 7, 3, 5);
        b.fill(0, 0, 0, 6, 0, 4, Blocks.POLISHED_BLACKSTONE_BRICKS);
        // Left: Basalt generator (x=1..2; Blue Ice horizontally adjacent to target basalt block!)
        b.set(1, 1, 2, Blocks.BLUE_ICE);
        b.set(2, 0, 2, Blocks.SOUL_SOIL);
        b.set(2, 1, 2, Blocks.BASALT);
        b.setPass1(3, 1, 2, Blocks.LAVA); // Shared center lava pool!
        b.setPass1(2, 0, 3, hopper(Direction.SOUTH));
        b.set(2, 0, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        // Right: Cobble generator (x=4..5)
        b.set(4, 1, 2, Blocks.COBBLESTONE);
        b.setPass1(5, 1, 2, Blocks.WATER);
        b.setPass1(4, 0, 2, hopper(Direction.SOUTH));
        b.setPass1(4, 0, 3, hopper(Direction.SOUTH));
        b.set(4, 0, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        // Obsidian safety backing & stone brick frame
        b.fill(0, 1, 1, 6, 1, 1, Blocks.OBSIDIAN);
        b.set(0, 1, 2, Blocks.POLISHED_BLACKSTONE_BRICKS);
        b.set(6, 1, 2, Blocks.POLISHED_BLACKSTONE_BRICKS);
        b.set(3, 1, 3, Blocks.POLISHED_BLACKSTONE_BRICKS);
        b.set(1, 1, 3, Blocks.POLISHED_BLACKSTONE_BRICKS);
        b.set(5, 1, 3, Blocks.POLISHED_BLACKSTONE_BRICKS);
        b.set(3, 2, 2, bottomSlab(Blocks.STONE_BRICK_SLAB));
        b.set(5, 2, 2, bottomSlab(Blocks.STONE_BRICK_SLAB));
        b.setPass1(3, 2, 1, Blocks.SOUL_LANTERN);
        return b.build();
    }

    // 9. Auto Wool / Sheep Shearing Farm (5x4x5)
    private static FarmBlueprint buildWoolFarm() {
        var b = new FarmBlueprint.Builder("wool_farm", "Auto Wool Farm", FarmBlueprint.Category.ANIMAL,
                "Observer watches grass regrow -> shears Sheep automatically into a Hopper Minecart.", 0xFFF2F6FA, 5, 4, 5);
        b.entitySummary("1 Sheep + 1 Hopper Minecart + 4 Shears");
        b.fill(0, 0, 0, 4, 0, 4, Blocks.OAK_PLANKS);
        // Hopper under center rail -> chest on front (y=0)
        b.setPass1(2, 0, 2, hopper(Direction.SOUTH));
        b.setPass1(2, 0, 3, hopper(Direction.SOUTH));
        b.set(2, 0, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        // Lower regrowing grass ring + rail + Hopper Minecart underneath sheep grass block
        b.fill(1, 1, 1, 3, 1, 3, Blocks.GRASS_BLOCK);
        b.setPass1(2, 1, 2, Blocks.RAIL);
        b.set(2, 2, 2, Blocks.GRASS_BLOCK);
        // Observer watches (2,2,2) grass -> powers (2,2,0) -> wire (2,3,0) -> dispenser(SOUTH) at (2,3,1)
        b.setPass1(2, 2, 1, observer(Direction.SOUTH));
        b.set(2, 2, 0, Blocks.STONE_BRICKS);
        b.setPass1(2, 3, 0, Blocks.REDSTONE_WIRE);
        b.setPass1(2, 3, 1, dispenser(Direction.SOUTH));
        b.fillContainer(2, 3, 1, Items.SHEARS, 4);
        // Glass sheep cage (all 4 sides enclosed around (2,3,2))
        b.fill(1, 2, 3, 3, 3, 3, Blocks.GLASS);
        b.set(1, 2, 1, Blocks.GLASS);
        b.set(3, 2, 1, Blocks.GLASS);
        b.set(1, 3, 1, Blocks.GLASS);
        b.set(3, 3, 1, Blocks.GLASS);
        b.set(1, 2, 2, Blocks.GLASS);
        b.set(3, 2, 2, Blocks.GLASS);
        b.set(1, 3, 2, Blocks.GLASS);
        b.set(3, 3, 2, Blocks.GLASS);
        b.spawnEntity(2.5, 1.15, 2.5, EntityTypes.HOPPER_MINECART, null, false);
        b.spawnEntity(2.5, 3.05, 2.5, EntityTypes.SHEEP, null, true);
        b.addCost(Items.MINECART, 1);
        b.addCost(Items.CHEST, 1);
        b.addCost(Items.WHEAT, 2);
        b.addCost(Items.LEAD, 1);
        return b.build();
    }

    // 10. Honey & Honeycomb Farm (7x4x6)
    private static FarmBlueprint buildHoneyFarm() {
        var b = new FarmBlueprint.Builder("honey_farm", "Honey & Bee Farm", FarmBlueprint.Category.ANIMAL,
                "Enclosed flower greenhouse with 2 smoked Beehives, dispensers, bottles, shears & 3 Bees.", 0xFFFFC933, 7, 4, 6);
        b.entitySummary("3 Bees + Glass Bottles + Shears");
        b.fill(0, 0, 0, 6, 0, 5, Blocks.OAK_PLANKS);
        b.fill(1, 0, 2, 5, 0, 4, Blocks.GRASS_BLOCK);
        b.walls(0, 1, 0, 6, 3, 5, Blocks.GLASS);
        b.fill(0, 3, 0, 6, 3, 5, Blocks.GLASS);
        // Flowers inside greenhouse
        b.setPass1(1, 1, 3, Blocks.POPPY);
        b.setPass1(2, 1, 4, Blocks.DANDELION);
        b.setPass1(3, 1, 3, Blocks.CORNFLOWER);
        b.setPass1(4, 1, 4, Blocks.OXEYE_DAISY);
        b.setPass1(5, 1, 3, Blocks.POPPY);
        // 2 Beehives over campfires (calm smoke!) with rear dispensers + bottom hoppers
        for (int x : new int[]{2, 4}) {
            b.setPass1(x, 1, 1, Blocks.CAMPFIRE);
            b.set(x, 2, 1, Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.FACING, Direction.SOUTH));
            b.setPass1(x, 2, 0, dispenser(Direction.SOUTH));
            b.setPass1(x, 0, 1, hopper(Direction.SOUTH));
        }
        b.fillContainer(2, 2, 0, Items.GLASS_BOTTLE, 16);
        b.fillContainer(4, 2, 0, Items.SHEARS, 2);
        b.set(3, 0, 5, chest(Direction.SOUTH, ChestType.SINGLE));
        b.clear(3, 1, 5); // Open chest clearance in front wall (actually replace with glass lid)
        b.set(3, 1, 5, Blocks.GLASS);
        b.setPass1(2, 0, 2, hopper(Direction.EAST));
        b.setPass1(4, 0, 2, hopper(Direction.WEST));
        b.setPass1(3, 0, 2, hopper(Direction.SOUTH));
        b.setPass1(3, 0, 3, hopper(Direction.SOUTH));
        b.setPass1(3, 0, 4, hopper(Direction.SOUTH));
        b.setPass1(3, 2, 1, Blocks.LANTERN);
        b.spawnEntity(2.5, 1.8, 3.2, EntityTypes.BEE, null, true);
        b.spawnEntity(3.5, 2.0, 3.5, EntityTypes.BEE, null, true);
        b.spawnEntity(4.5, 1.8, 3.2, EntityTypes.BEE, null, true);
        b.addCost(Items.HONEYCOMB, 6);
        b.addCost(Items.OAK_PLANKS, 6);
        return b.build();
    }

    // 11. Auto Chicken Cooker (5x5x5)
    private static FarmBlueprint buildChickenCooker() {
        var b = new FarmBlueprint.Builder("chicken_cooker", "Auto Chicken Farm", FarmBlueprint.Category.ANIMAL,
                "Fully automatic egg dispenser + lava blade cooker delivering cooked chicken & feathers.", 0xFFFF9060, 5, 5, 5);
        b.entitySummary("4 Starter Chickens + Starter Eggs");
        b.fill(0, 0, 0, 4, 0, 4, Blocks.COBBLESTONE);
        b.walls(0, 1, 0, 4, 3, 4, Blocks.COBBLESTONE);
        // Output chest front + hopper underneath slab kill chamber
        b.set(2, 1, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        b.setPass1(2, 1, 3, hopper(Direction.SOUTH));
        b.setPass1(2, 2, 3, bottomSlab(Blocks.SMOOTH_STONE_SLAB));
        b.setPass1(2, 3, 3, Blocks.LAVA);
        // Viewing glass around kill chamber
        b.set(1, 2, 3, Blocks.GLASS);
        b.set(3, 2, 3, Blocks.GLASS);
        b.set(2, 2, 4, Blocks.GLASS);
        b.set(1, 3, 3, Blocks.GLASS);
        b.set(3, 3, 3, Blocks.GLASS);
        b.set(2, 3, 4, Blocks.GLASS);
        // Egg dispenser firing straight into slab chamber (2,2,2 -> 2,2,3)
        b.setPass1(2, 2, 2, dispenser(Direction.SOUTH));
        b.fillContainer(2, 2, 2, Items.EGG, 16);
        // Egg-laying chickens stand on hopper(DOWN) right above dispenser!
        b.setPass1(2, 3, 2, hopper(Direction.DOWN));
        b.walls(1, 4, 1, 3, 4, 3, Blocks.GLASS);
        b.clear(2, 4, 2);
        // 2-observer vertical clock directly under dispenser (output UP straight into (2,2,2)!)
        b.setPass1(2, 0, 2, observer(Direction.UP));
        b.setPass1(2, 1, 2, observer(Direction.DOWN));
        b.spawnEntity(2.5, 4.05, 2.5, EntityTypes.CHICKEN, null, true);
        b.spawnEntity(2.3, 4.05, 2.3, EntityTypes.CHICKEN, null, true);
        b.spawnEntity(2.7, 4.05, 2.3, EntityTypes.CHICKEN, null, true);
        b.spawnEntity(2.5, 4.05, 2.7, EntityTypes.CHICKEN, null, true);
        b.addCost(Items.EGG, 8);
        return b.build();
    }

    // 12. Cow & Animal Breeder Pen (9x4x9)
    private static FarmBlueprint buildCowPen() {
        var b = new FarmBlueprint.Builder("cow_pen", "Cow Breeder Farm", FarmBlueprint.Category.ANIMAL,
                "Lit fenced grass pasture with hay shelter, water trough, double gate, wheat chest & 4 Cows.", 0xFFC48B58, 9, 4, 9);
        b.entitySummary("4 Cows + Starter Wheat");
        b.fill(0, 0, 0, 8, 0, 8, Blocks.GRASS_BLOCK);
        // Perimeter oak fence + corner lanterns
        for (int i = 0; i <= 8; i++) {
            b.setPass1(i, 1, 0, Blocks.OAK_FENCE);
            b.setPass1(i, 1, 8, Blocks.OAK_FENCE);
            b.setPass1(0, 1, i, Blocks.OAK_FENCE);
            b.setPass1(8, 1, i, Blocks.OAK_FENCE);
        }
        // Double entry gate on front
        b.setPass1(4, 1, 8, Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH));
        int[][] corners = {{0, 0}, {8, 0}, {0, 8}, {8, 8}};
        for (int[] c : corners) {
            b.setPass1(c[0], 2, c[1], Blocks.LANTERN);
        }
        // Hay corner & water trough
        b.set(1, 1, 1, Blocks.HAY_BLOCK);
        b.set(2, 1, 1, Blocks.HAY_BLOCK);
        b.set(1, 2, 1, Blocks.HAY_BLOCK);
        b.setPass1(6, 0, 1, Blocks.WATER);
        b.setPass1(7, 0, 1, Blocks.WATER);
        // Supply chest with wheat
        b.set(6, 1, 7, chest(Direction.SOUTH, ChestType.SINGLE));
        b.fillContainer(6, 1, 7, Items.WHEAT, 32);
        b.spawnEntity(3.5, 1.05, 4.5, EntityTypes.COW, null, true);
        b.spawnEntity(5.5, 1.05, 4.5, EntityTypes.COW, null, true);
        b.spawnEntity(3.5, 1.05, 6.0, EntityTypes.COW, null, true);
        b.spawnEntity(5.5, 1.05, 6.0, EntityTypes.COW, null, true);
        b.addCost(Items.WHEAT, 8);
        b.addCost(Items.LEATHER, 4);
        return b.build();
    }

    // 13. Moss & Bone Meal Farm (9x4x7)
    private static FarmBlueprint buildMossBonemealFarm() {
        var b = new FarmBlueprint.Builder("moss_bonemeal", "Moss & Bone Meal Farm", FarmBlueprint.Category.RESOURCE,
                "Bone-meal moss converter with water flush, composter bank, and hopper-fed output chest.", 0xFF64B93C, 9, 4, 7);
        b.fill(0, 0, 0, 8, 0, 6, Blocks.STONE_BRICKS);
        b.walls(0, 1, 0, 8, 2, 6, Blocks.STONE_BRICKS);
        // Stone conversion bed inside
        b.fill(2, 1, 2, 6, 1, 4, Blocks.STONE);
        b.set(4, 1, 3, Blocks.MOSS_BLOCK);
        b.setPass1(4, 0, 3, dispenser(Direction.UP));
        b.fillContainer(4, 0, 3, Items.BONE_MEAL, 64);
        // Flush water tank behind stone bed
        b.set(4, 2, 0, Blocks.STONE_BRICKS);
        b.setPass1(4, 2, 1, Blocks.WATER);
        // Front composter loop into output chest at y=0
        b.set(2, 1, 5, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, 0));
        b.set(4, 1, 5, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, 0));
        b.set(6, 1, 5, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, 0));
        b.setPass1(2, 2, 5, hopper(Direction.DOWN));
        b.setPass1(4, 2, 5, hopper(Direction.DOWN));
        b.setPass1(6, 2, 5, hopper(Direction.DOWN));
        b.setPass1(2, 0, 5, hopper(Direction.EAST));
        b.setPass1(3, 0, 5, hopper(Direction.EAST));
        b.setPass1(4, 0, 5, hopper(Direction.SOUTH));
        b.setPass1(6, 0, 5, hopper(Direction.WEST));
        b.setPass1(5, 0, 5, hopper(Direction.WEST));
        putDoubleChestSouth(b, 4, 0, 6);
        b.clear(4, 1, 6);
        b.clear(5, 1, 6);
        b.setPass1(0, 3, 0, Blocks.LANTERN);
        b.setPass1(8, 3, 0, Blocks.LANTERN);
        b.setPass1(0, 3, 6, Blocks.LANTERN);
        b.setPass1(8, 3, 6, Blocks.LANTERN);
        return b.build();
    }

    // 14. Sweet & Glow Berry Farm (9x4x5)
    private static FarmBlueprint buildBerryFarm() {
        var b = new FarmBlueprint.Builder("berry_farm", "Sweet & Glow Berry Farm", FarmBlueprint.Category.CROP,
                "Lit berry hedge with overhead hanging Glow Berry trellis and storage barrel.", 0xFFFF5E7E, 9, 4, 5);
        b.fill(0, 0, 0, 8, 0, 4, Blocks.GRASS_BLOCK);
        // Rear & front slab borders
        b.fill(0, 1, 0, 8, 1, 0, Blocks.OAK_FENCE);
        for (int x = 1; x <= 7; x++) {
            b.setPass1(x, 1, 1, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3));
            b.setPass1(x, 1, 3, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3));
        }
        // Overhead Glow Berry trellis
        b.set(0, 1, 2, Blocks.OAK_FENCE);
        b.set(0, 2, 2, Blocks.OAK_FENCE);
        b.set(8, 1, 2, Blocks.OAK_FENCE);
        b.set(8, 2, 2, Blocks.OAK_FENCE);
        b.fill(0, 3, 2, 8, 3, 2, Blocks.OAK_PLANKS);
        for (int x = 1; x <= 7; x++) {
            b.setPass1(x, 2, 2, Blocks.CAVE_VINES.defaultBlockState().setValue(BlockStateProperties.BERRIES, true));
        }
        b.set(4, 1, 4, Blocks.BARREL);
        b.setPass1(0, 2, 0, Blocks.LANTERN);
        b.setPass1(8, 2, 0, Blocks.LANTERN);
        return b.build();
    }

    // 15. Cocoa Bean Tower Farm (7x5x7)
    private static FarmBlueprint buildCocoaFarm() {
        var b = new FarmBlueprint.Builder("cocoa_farm", "Cocoa Bean Farm", FarmBlueprint.Category.CROP,
                "4 Jungle Log pillars pre-planted with mature Cocoa pods on every face & storage chest.", 0xFF9E6235, 7, 5, 7);
        b.fill(0, 0, 0, 6, 0, 6, Blocks.MOSSY_COBBLESTONE);
        int[][] cols = {{1, 1}, {5, 1}, {1, 5}, {5, 5}};
        for (int[] c : cols) {
            for (int y = 1; y <= 4; y++) {
                b.set(c[0], y, c[1], Blocks.JUNGLE_LOG);
            }
            // Attach cocoa pods facing inward towards center on y=2..3
            for (int y = 2; y <= 3; y++) {
                if (c[0] == 1) {
                    b.setPass1(c[0] + 1, y, c[1], Blocks.COCOA.defaultBlockState()
                            .setValue(CocoaBlock.FACING, Direction.WEST).setValue(CocoaBlock.AGE, 2));
                } else {
                    b.setPass1(c[0] - 1, y, c[1], Blocks.COCOA.defaultBlockState()
                            .setValue(CocoaBlock.FACING, Direction.EAST).setValue(CocoaBlock.AGE, 2));
                }
                if (c[1] == 1) {
                    b.setPass1(c[0], y, c[1] + 1, Blocks.COCOA.defaultBlockState()
                            .setValue(CocoaBlock.FACING, Direction.NORTH).setValue(CocoaBlock.AGE, 2));
                } else {
                    b.setPass1(c[0], y, c[1] - 1, Blocks.COCOA.defaultBlockState()
                            .setValue(CocoaBlock.FACING, Direction.SOUTH).setValue(CocoaBlock.AGE, 2));
                }
            }
        }
        b.set(3, 1, 6, chest(Direction.SOUTH, ChestType.SINGLE));
        b.setPass1(3, 1, 3, Blocks.OAK_FENCE);
        b.setPass1(3, 2, 3, Blocks.LANTERN);
        return b.build();
    }

    // 16. Dripstone Lava Farm (8x5x5)
    private static FarmBlueprint buildDripstoneLavaFarm() {
        var b = new FarmBlueprint.Builder("dripstone_lava", "Lava Dripstone Farm", FarmBlueprint.Category.RESOURCE,
                "6-cauldron infinite lava drip farm with sealed overhead lava tank & starter buckets.", 0xFFFF6A1A, 8, 5, 5);
        b.fill(0, 0, 0, 7, 0, 4, Blocks.STONE_BRICKS);
        for (int x = 1; x <= 6; x++) {
            b.set(x, 1, 2, Blocks.CAULDRON);
            b.setPass1(x, 2, 2, Blocks.POINTED_DRIPSTONE.defaultBlockState()
                    .setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN));
            b.set(x, 3, 2, Blocks.STONE_BRICKS);
            b.setPass1(x, 4, 2, Blocks.LAVA);
        }
        // Seal lava tank safely on all 4 sides
        b.fill(0, 1, 2, 0, 4, 2, Blocks.STONE_BRICKS);
        b.fill(7, 1, 2, 7, 4, 2, Blocks.STONE_BRICKS);
        b.fill(1, 3, 1, 6, 4, 1, Blocks.GLASS);
        b.fill(1, 3, 3, 6, 4, 3, Blocks.GLASS);
        b.set(0, 4, 1, Blocks.STONE_BRICKS);
        b.set(7, 4, 1, Blocks.STONE_BRICKS);
        b.set(0, 4, 3, Blocks.STONE_BRICKS);
        b.set(7, 4, 3, Blocks.STONE_BRICKS);
        b.set(0, 1, 4, chest(Direction.SOUTH, ChestType.SINGLE));
        b.fillContainer(0, 1, 4, Items.BUCKET, 6);
        b.setPass1(7, 1, 4, Blocks.LANTERN);
        return b.build();
    }

    // 17. Nether Wart Farm (7x3x7)
    private static FarmBlueprint buildNetherWartFarm() {
        var b = new FarmBlueprint.Builder("nether_wart", "Nether Wart Farm", FarmBlueprint.Category.CROP,
                "5x5 Soul Sand plot planted with Nether Wart, Nether Brick trim & Glowstone corners.", 0xFFD93B4E, 7, 3, 7);
        b.fill(0, 0, 0, 6, 0, 6, Blocks.NETHER_BRICKS);
        for (int x = 1; x <= 5; x++) {
            for (int z = 1; z <= 5; z++) {
                b.set(x, 0, z, Blocks.SOUL_SAND);
                b.setPass1(x, 1, z, Blocks.NETHER_WART.defaultBlockState().setValue(NetherWartBlock.AGE, 3));
            }
        }
        int[][] corners = {{0, 0}, {6, 0}, {0, 6}, {6, 6}};
        for (int[] c : corners) {
            b.set(c[0], 1, c[1], Blocks.NETHER_BRICK_WALL);
            b.set(c[0], 2, c[1], Blocks.GLOWSTONE);
        }
        b.set(3, 1, 6, Blocks.BARREL);
        return b.build();
    }

    // 18. Auto Super Smelter Bank (10x4x4)
    private static FarmBlueprint buildSuperSmelter() {
        var b = new FarmBlueprint.Builder("super_smelter", "Super Smelter Farm", FarmBlueprint.Category.UTILITY,
                "Hopper-fed 8-furnace bank: top Input chests, rear Fuel chests, front Output chest + Coal.", 0xFF8C9EB5, 10, 4, 4);
        b.fill(0, 0, 0, 9, 0, 3, Blocks.STONE_BRICKS);
        for (int x = 1; x <= 8; x++) {
            b.setPass1(x, 0, 1, hopper(Direction.WEST)); // Output bus under furnaces -> (0,0,1)
            b.set(x, 1, 1, Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.SOUTH));
            b.setPass1(x, 1, 0, hopper(Direction.SOUTH)); // Rear fuel hoppers
            b.setPass1(x, 2, 1, hopper(Direction.DOWN));  // Top input hoppers
            b.set(x, 2, 0, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH).setValue(ChestBlock.TYPE, ChestType.SINGLE));
            b.set(x, 3, 1, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH).setValue(ChestBlock.TYPE, ChestType.SINGLE));
        }
        b.set(0, 0, 1, chest(Direction.SOUTH, ChestType.SINGLE));
        b.setPass1(0, 1, 1, Blocks.LANTERN);
        b.setPass1(9, 1, 1, Blocks.LANTERN);
        // Starter fuel inside center fuel chests
        b.fillContainer(4, 2, 0, Items.COAL, 32);
        b.fillContainer(5, 2, 0, Items.COAL, 32);
        return b.build();
    }

    // 19. Darkroom Flush Mob Grinder Tower (9x18x9)
    private static FarmBlueprint buildMobGrinder() {
        var b = new FarmBlueprint.Builder("mob_grinder", "Mob Grinder Farm", FarmBlueprint.Category.ANIMAL,
                "Classic darkroom mob tower with dry spawn pads, cross water canals & drop chute.", 0xFF9F70FF, 9, 18, 9);
        // Ground kill chamber (y=0..1)
        b.fill(0, 0, 0, 8, 0, 8, Blocks.COBBLESTONE);
        b.setPass1(4, 0, 4, hopper(Direction.SOUTH));
        b.setPass1(4, 0, 5, hopper(Direction.SOUTH));
        b.setPass1(4, 0, 6, hopper(Direction.SOUTH));
        b.setPass1(4, 0, 7, hopper(Direction.SOUTH));
        putDoubleChestSouth(b, 3, 0, 8);
        b.set(3, 1, 3, Blocks.COBBLESTONE);
        b.set(5, 1, 3, Blocks.COBBLESTONE);
        b.set(3, 1, 5, Blocks.COBBLESTONE);
        b.set(5, 1, 5, Blocks.COBBLESTONE);
        b.set(3, 1, 4, Blocks.COBBLESTONE);
        b.set(5, 1, 4, Blocks.COBBLESTONE);
        b.set(4, 1, 3, Blocks.COBBLESTONE);
        b.set(4, 1, 4, bottomSlab(Blocks.COBBLESTONE_SLAB)); // Mobs land on slab above (4,0,4) hopper
        // Open front kill window at (4,1,5) so player can hit mob feet safely for XP & looting!
        // Corner torches around ground base so spawns happen inside darkroom
        b.setPass1(1, 1, 1, Blocks.TORCH);
        b.setPass1(7, 1, 1, Blocks.TORCH);
        b.setPass1(1, 1, 7, Blocks.TORCH);
        b.setPass1(7, 1, 7, Blocks.TORCH);

        // Enclosed drop shaft (y=2..11) around central air column (4,y,4)
        for (int y = 2; y <= 11; y++) {
            b.set(3, y, 4, Blocks.COBBLESTONE);
            b.set(5, y, 4, Blocks.COBBLESTONE);
            b.set(4, y, 3, Blocks.COBBLESTONE);
            b.set(4, y, 5, Blocks.COBBLESTONE);
        }
        // Open fence gate at (4,11,4) stops canal water cleanly from entering the drop shaft!
        b.setPass1(4, 11, 4, Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(FenceGateBlock.FACING, Direction.SOUTH)
                .setValue(FenceGateBlock.OPEN, true));

        // Darkroom chamber (y=12..16): cross water canals at y=12 + 4 dry 3x3 spawn pads at y=13
        b.fill(0, 11, 0, 8, 11, 8, Blocks.COBBLESTONE);
        b.clear(4, 11, 4);
        b.setPass1(4, 11, 4, Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(FenceGateBlock.FACING, Direction.SOUTH)
                .setValue(FenceGateBlock.OPEN, true));
        b.walls(0, 12, 0, 8, 15, 8, Blocks.COBBLESTONE);
        // 4 dry 3x3 spawning quadrants at y=12 (surface top at y=13)
        b.fill(1, 12, 1, 3, 12, 3, Blocks.COBBLESTONE);
        b.fill(5, 12, 1, 7, 12, 3, Blocks.COBBLESTONE);
        b.fill(1, 12, 5, 3, 12, 7, Blocks.COBBLESTONE);
        b.fill(5, 12, 5, 7, 12, 7, Blocks.COBBLESTONE);
        // Cross water canal sources at y=12 pushing mobs straight to center drop chute (4,12,4)
        b.setPass1(4, 12, 1, Blocks.WATER);
        b.setPass1(4, 12, 7, Blocks.WATER);
        b.setPass1(1, 12, 4, Blocks.WATER);
        b.setPass1(7, 12, 4, Blocks.WATER);
        // Open trapdoors above canals trick mob AI into walking off dry pads
        b.setPass1(4, 13, 2, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true));
        b.setPass1(4, 13, 6, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true));
        b.setPass1(2, 13, 4, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true));
        b.setPass1(6, 13, 4, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true));
        // Solid dark roof at y=16 + spawn-proofing torches on top at y=17
        b.fill(0, 16, 0, 8, 16, 8, Blocks.COBBLESTONE);
        b.setPass1(2, 17, 2, Blocks.TORCH);
        b.setPass1(6, 17, 2, Blocks.TORCH);
        b.setPass1(2, 17, 6, Blocks.TORCH);
        b.setPass1(6, 17, 6, Blocks.TORCH);
        b.setPass1(4, 17, 4, Blocks.TORCH);
        return b.build();
    }

    // 20. Iron Golem Farm (9x9x9)
    private static FarmBlueprint buildIronGolemFarm() {
        var b = new FarmBlueprint.Builder("iron_golem_farm", "Iron Golem Farm", FarmBlueprint.Category.ANIMAL,
                "Enclosed 3-Villager + named Zombie pod under a water-flushed lava kill platform.", 0xFFE6EDF5, 9, 9, 9);
        b.entitySummary("3 Villagers + 1 Named Zombie (IronBait)");
        b.fill(0, 0, 0, 8, 0, 8, Blocks.STONE_BRICKS);

        // Villager pod (y=1..3, x=1..4, z=2..6) with 3 Red Beds + 3 Fletching Tables
        b.fill(1, 1, 2, 4, 1, 6, Blocks.STONE_BRICKS);
        b.walls(0, 2, 1, 5, 3, 7, Blocks.GLASS);
        b.fill(0, 4, 1, 5, 4, 7, Blocks.STONE_BRICKS);
        putBed(b, 1, 2, 2, Direction.SOUTH);
        putBed(b, 3, 2, 2, Direction.SOUTH);
        putBed(b, 1, 2, 5, Direction.SOUTH);
        b.set(3, 2, 6, Blocks.FLETCHING_TABLE);
        b.set(4, 2, 6, Blocks.FLETCHING_TABLE);
        b.set(4, 2, 5, Blocks.FLETCHING_TABLE);
        // Line-of-sight iron bars window facing Zombie cage (+X)
        b.setPass1(5, 2, 4, Blocks.IRON_BARS);
        b.setPass1(5, 3, 4, Blocks.IRON_BARS);

        // Zombie cage (x=6..7, y=1..4, z=3..5) roofed against sunlight!
        b.fill(6, 1, 3, 7, 1, 5, Blocks.STONE_BRICKS);
        b.set(7, 2, 3, Blocks.STONE_BRICKS);
        b.set(7, 2, 4, Blocks.STONE_BRICKS);
        b.set(7, 2, 5, Blocks.STONE_BRICKS);
        b.set(6, 2, 3, Blocks.GLASS);
        b.set(6, 2, 5, Blocks.GLASS);
        b.set(7, 3, 3, Blocks.STONE_BRICKS);
        b.set(7, 3, 4, Blocks.STONE_BRICKS);
        b.set(7, 3, 5, Blocks.STONE_BRICKS);
        b.set(6, 3, 3, Blocks.GLASS);
        b.set(6, 3, 5, Blocks.GLASS);
        b.fill(6, 4, 3, 7, 4, 5, Blocks.STONE_BRICKS);

        // Overhead Iron Golem spawn platform (y=5..8)
        b.fill(1, 5, 1, 7, 5, 7, Blocks.COBBLESTONE);
        b.walls(0, 6, 0, 8, 7, 8, Blocks.STONE_BRICKS);
        // Corner water pushing golems to front-right chute (x=7, z=7)
        b.setPass1(1, 6, 1, Blocks.WATER);
        b.setPass1(7, 6, 1, Blocks.WATER);
        b.setPass1(1, 6, 7, Blocks.WATER);
        // Kill chute at (7, y, 7) with open fence gate keeping water off the lava blade!
        b.clear(7, 5, 7);
        b.clear(7, 4, 7);
        b.setPass1(7, 3, 7, Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(FenceGateBlock.FACING, Direction.SOUTH)
                .setValue(FenceGateBlock.OPEN, true));
        b.setPass1(7, 2, 7, Blocks.LAVA);
        b.setPass1(7, 1, 7, hopper(Direction.SOUTH));
        b.set(7, 1, 8, chest(Direction.SOUTH, ChestType.SINGLE));
        b.set(6, 2, 7, Blocks.GLASS);
        b.set(8, 2, 7, Blocks.GLASS);
        b.set(7, 2, 8, Blocks.GLASS);
        b.set(7, 2, 6, Blocks.GLASS);

        // Spawn 3 starter Villagers + 1 persistent named Zombie
        b.spawnEntity(2.5, 2.1, 3.8, EntityTypes.VILLAGER, null, true);
        b.spawnEntity(3.5, 2.1, 4.5, EntityTypes.VILLAGER, null, true);
        b.spawnEntity(2.5, 2.1, 5.2, EntityTypes.VILLAGER, null, true);
        b.spawnEntity(6.5, 2.1, 4.5, EntityTypes.ZOMBIE, "IronBait", true);
        // Survival-fair entity crafting cost
        b.addCost(Items.NAME_TAG, 1);
        b.addCost(Items.ROTTEN_FLESH, 8);
        b.addCost(Items.EMERALD, 6);
        b.addCost(Items.BREAD, 12);
        return b.build();
    }

    // 21. Optimal 8-Layer Cat-Scaring Creeper Gunpowder Farm (11x40x11)
    private static FarmBlueprint buildCreeperGunpowderFarm() {
        var b = new FarmBlueprint.Builder("creeper_gunpowder", "Creeper Gunpowder Farm", FarmBlueprint.Category.ANIMAL,
                "Optimal 8-layer cat-scaring ring: 320 Creeper tiles, trapdoor drops, water funnel & Soul Campfire.", 0xFF4BE356, 11, 40, 11);
        b.entitySummary("8 Sitting Cats (320 pure Creeper tiles + Looting III slit)");

        // y=0: Ground base + hopper bus draining straight into front double chest at (4,0,10)+(5,0,10)
        b.fill(0, 0, 0, 10, 0, 10, Blocks.COBBLESTONE);
        for (int z = 5; z <= 9; z++) {
            b.setPass1(5, 0, z, hopper(Direction.SOUTH));
        }
        putDoubleChestSouth(b, 4, 0, 10);

        // y=1: Silent zero-light-leak Soul Campfire kill chamber + optional Looting III foot-hit slit
        b.set(4, 1, 4, Blocks.COBBLESTONE);
        b.set(5, 1, 4, Blocks.COBBLESTONE);
        b.set(6, 1, 4, Blocks.COBBLESTONE);
        b.set(4, 1, 5, Blocks.COBBLESTONE);
        b.set(6, 1, 5, Blocks.COBBLESTONE);
        b.set(4, 1, 6, Blocks.COBBLESTONE);
        b.set(6, 1, 6, Blocks.COBBLESTONE);
        b.setPass1(5, 1, 5, Blocks.SOUL_CAMPFIRE); // Light 10 -> 0 by y=11 (4 blocks below layer 0!), 2x DPS!
        b.set(5, 1, 6, bottomSlab(Blocks.COBBLESTONE_SLAB)); // 0.5-block Looting III leg slit (no Creeper eye sight!)
        b.setPass1(1, 1, 1, Blocks.TORCH);
        b.setPass1(9, 1, 1, Blocks.TORCH);
        b.setPass1(1, 1, 9, Blocks.TORCH);
        b.setPass1(9, 1, 9, Blocks.TORCH);

        // y=2..9: Enclosed 1x1 drop shaft around (5,y,5)
        for (int y = 2; y <= 9; y++) {
            b.set(4, y, 5, Blocks.COBBLESTONE);
            b.set(6, y, 5, Blocks.COBBLESTONE);
            b.set(5, y, 4, Blocks.COBBLESTONE);
            b.set(5, y, 6, Blocks.COBBLESTONE);
        }

        // y=10..11: Single flat funnel floor at y=11 with 1x1 DRY drop hole at (5,11,5)!
        // 4 corner water sources at y=12 spread exactly Manhattan dist 7 -> STOP DRY right at the lip of (5,12,5)!
        // Zero fence gate, zero water in the shaft, zero Creeper FloatGoal bobbing!
        b.fill(0, 10, 0, 10, 10, 10, Blocks.COBBLESTONE);
        b.clear(5, 10, 5);
        b.walls(0, 11, 0, 10, 37, 10, Blocks.COBBLESTONE);
        b.fill(1, 11, 1, 9, 11, 9, Blocks.COBBLESTONE);
        b.clear(5, 11, 5);

        // y=12: 4 corner water sources covering 100% of 9x9 floor up to (and stopping right before) (5,12,5)!
        b.setPass1(1, 12, 1, Blocks.WATER);
        b.setPass1(9, 12, 1, Blocks.WATER);
        b.setPass1(1, 12, 9, Blocks.WATER);
        b.setPass1(9, 12, 9, Blocks.WATER);

        // 8 optimal stacked spawning layers: floorY = 14, 17, 20, 23, 26, 29, 32, 35
        // Every tile on the 7x7 pad (x=2..8, z=2..8) is <= 4.24 blocks from the central Cat (flee radius = 6.0)!
        for (int layer = 0; layer < 8; layer++) {
            int floorY = 14 + layer * 3;
            int spawnY = floorY + 1;
            int ceilY = floorY + 2;

            // 7x7 solid spawning pad
            b.fill(2, floorY, 2, 8, floorY, 8, Blocks.COBBLESTONE);

            // Open trapdoors flush against ALL 4 pad edges trick fleeing Creepers straight into the moat!
            for (int i = 2; i <= 8; i++) {
                b.setPass1(1, floorY, i, Blocks.OAK_TRAPDOOR.defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.WEST)
                        .setValue(TrapDoorBlock.OPEN, true));
                b.setPass1(9, floorY, i, Blocks.OAK_TRAPDOOR.defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.EAST)
                        .setValue(TrapDoorBlock.OPEN, true));
                b.setPass1(i, floorY, 1, Blocks.OAK_TRAPDOOR.defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.NORTH)
                        .setValue(TrapDoorBlock.OPEN, true));
                b.setPass1(i, floorY, 9, Blocks.OAK_TRAPDOOR.defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.SOUTH)
                        .setValue(TrapDoorBlock.OPEN, true));
            }

            // 8 white carpets spaced every 2 blocks -> mathematically blocks 100% of 2x2 & 3x3 Spider spawns!
            int[][] carpets = {{3, 3}, {5, 3}, {7, 3}, {3, 5}, {7, 5}, {3, 7}, {5, 7}, {7, 7}};
            for (int[] c : carpets) {
                b.setPass1(c[0], spawnY, c[1], Blocks.CARPET.white());
            }

            // Full top-half trapdoor ceiling at ceilY (1.8125 headroom -> ONLY Creepers fit!)
            for (int x = 2; x <= 8; x++) {
                for (int z = 2; z <= 8; z++) {
                    b.setPass1(x, ceilY, z, Blocks.OAK_TRAPDOOR.defaultBlockState()
                            .setValue(TrapDoorBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP)
                            .setValue(TrapDoorBlock.OPEN, false));
                }
            }

            // 1 tame persistent sitting Cat dead-center (5.5, 5.5) drives every Creeper radially outward!
            b.spawnEntity(5.5, spawnY + 0.05, 5.5, EntityTypes.CAT, null, true);
        }

        // y=38: Solid dark roof + y=39 spawn-proofing torches
        b.fill(0, 38, 0, 10, 38, 10, Blocks.COBBLESTONE);
        int[][] roofTorches = {{1, 1}, {5, 1}, {9, 1}, {1, 5}, {5, 5}, {9, 5}, {1, 9}, {5, 9}, {9, 9}};
        for (int[] rt : roofTorches) {
            b.setPass1(rt[0], 39, rt[1], Blocks.TORCH);
        }

        b.addCost(Items.COD, 16);
        b.addCost(Items.STRING, 8);
        return b.build();
    }
}
