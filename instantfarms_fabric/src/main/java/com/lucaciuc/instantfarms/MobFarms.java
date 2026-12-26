package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Animal, iron and monster farms. The layouts were measured on a 26.4 test server. */
final class MobFarms {
    private MobFarms() {
    }

    static FarmBlueprint wool() {
        var b = new FarmBlueprint.Builder("wool_farm", "Auto Wool Farm", FarmBlueprint.Category.ANIMAL,
                "8 sheep, sheared whenever they eat their grass. Add spare shears to the dispensers now and then.", 0xFFF2F6FA, 7, 7, 10);
        b.entitySummary("8 Sheep + 8 Hopper Minecarts");
        String[] even = {" v   v ", "ggg ggg", "..TST..", "ggg ggg", "GGT TGG", "ggg ggg", " T   T "};
        String[] odd = {" v   v ", "g-S S-g", ".gASEg.", "g.DrF.g", "G.G G.G", "gGg gGg", "       "};
        String[] levels = new String[7];
        for (int y = 0; y < 7; y++) {
            StringBuilder s = new StringBuilder();
            for (int z = 0; z <= 8; z++) s.append(y == 0 && z == 0 ? "" : z % 2 == 0 ? even[y] : odd[y]).append('/');
            levels[y] = s.append(y == 0 ? " C   C " : "").toString();
        }
        new Plan(Map.of(
                'g', Blocks.GRASS_BLOCK.defaultBlockState(),
                '-', Plan.rail(false, RailShape.EAST_WEST),
                'A', Plan.facing(Blocks.OBSERVER, Direction.WEST),
                'E', Plan.facing(Blocks.OBSERVER, Direction.EAST),
                'D', Plan.facing(Blocks.DISPENSER, Direction.WEST),
                'F', Plan.facing(Blocks.DISPENSER, Direction.EAST),
                'T', Blocks.TORCH.defaultBlockState()
        )).draw(0, levels).emit(b);
        for (int z = 1; z <= 7; z += 2) {
            for (int x = 1; x <= 5; x += 4) {
                b.spawnEntity(x + 0.5, 1.07, z + 0.5, EntityTypes.HOPPER_MINECART, null, false);
                b.spawnEntity(x + 0.5, 3.0, z + 0.5, EntityTypes.SHEEP, null, true);
            }
            b.fillContainer(2, 3, z, Items.SHEARS, 1);
            b.fillContainer(4, 3, z, Items.SHEARS, 1);
        }
        b.addCost(Items.HOPPER_MINECART, 8).addCost(Items.WHEAT, 16);
        return b.build();
    }

    static FarmBlueprint honey() {
        var b = new FarmBlueprint.Builder("honey_farm", "Honeycomb Farm", FarmBlueprint.Category.ANIMAL,
                "4 hives sheared as soon as they are full. If shears ran out: refill them, then press the button.", 0xFFFFC933, 6, 4, 9);
        b.entitySummary("12 Bees");
        Plan p = new Plan(Map.of(
                'g', Blocks.GRASS_BLOCK.defaultBlockState(),
                'O', Plan.facing(Blocks.OBSERVER, Direction.SOUTH),
                'B', Plan.horizontal(Blocks.BEEHIVE, Direction.SOUTH),
                'E', Plan.horizontal(Blocks.REPEATER, Direction.NORTH),
                'p', Blocks.POPPY.defaultBlockState(),
                'C', Plan.chest(Direction.EAST, ChestType.SINGLE)
        )).draw(0,
                "2*SSSSSS/S>>>>C/S^^^^S/4*SggggS/SSSSSS",
                " SSSS / OOOO /GBBBBG/G....G/4*GppppG/GGGGGG",
                " rrrr / EEEE /GDDDDG/5*G....G/GGGGGG",
                "//7*GGGGGG");
        p.set(0, 1, 0, Plan.horizontal(Blocks.STONE_BUTTON, Direction.WEST).setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL));
        p.emit(b);
        for (int i = 0; i < 12; i++) b.spawnEntity(1.5 + i % 4, 1.4, 4.5 + i / 4, EntityTypes.BEE, null, true);
        for (int x = 1; x <= 4; x++) b.fillContainer(x, 2, 2, Items.SHEARS, 1);
        b.addCost(Items.HONEYCOMB, 12);
        return b.build();
    }

    static FarmBlueprint chicken() {
        var b = new FarmBlueprint.Builder("chicken_cooker", "Auto Chicken Farm", FarmBlueprint.Category.ANIMAL,
                "24 hens lay, a dispenser hatches the eggs, and grown chickens cook themselves under a lava cauldron.", 0xFFFF9060, 6, 6, 5);
        b.entitySummary("24 Hens");
        new Plan(Map.of(
                'O', Plan.horizontal(Blocks.COMPARATOR, Direction.EAST),
                'E', Plan.horizontal(Blocks.REPEATER, Direction.EAST),
                'D', Plan.facing(Blocks.DISPENSER, Direction.SOUTH),
                '_', Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
                'U', Blocks.LAVA_CAULDRON.defaultBlockState()
        )).draw(0,
                "3*SSSSSS/SSSSCS/SSSS.S",
                "3*SSSSSS/SSSSHS/SSSSSS",
                "SSSSSS/.rrrSS/.rEODS/SSSS_S/SSSSSS",
                "/....rS/....HS/SSSSUS/SSSSSS",
                "/   GSG/   G.G/   GGG",
                "/3*   GGG").emit(b);
        for (int i = 0; i < 24; i++) b.spawnEntity(4.5, 4.0, 2.5, EntityTypes.CHICKEN, null, true);
        b.addCost(Items.LAVA_BUCKET, 1).addCost(Items.EGG, 24);
        return b.build();
    }

    static FarmBlueprint cow() {
        var b = new FarmBlueprint.Builder("cow_pen", "Cow Cooker Farm", FarmBlueprint.Category.ANIMAL,
                "20 cows breed by themselves with wheat from the front barrel. Calves are cooked once they are grown.", 0xFFC48B58, 5, 3, 5);
        b.entitySummary("20 Cows + 64 Wheat");
        new Plan(Map.of(
                'U', Blocks.LAVA_CAULDRON.defaultBlockState(),
                'q', Blocks.CARPET.white().defaultBlockState(),
                'B', Plan.facing(Blocks.BARREL, Direction.SOUTH)
        )).draw(0,
                "SSSSS/SSvSS/S>v<S/SSvSS/SSCSS",
                "SSSSS/SSqSS/SqqqS/SSqSS/SBGSS",
                "/  U  / U.U /  U  ").emit(b);
        // Never two on exactly the same spot: cows closer than 0.01 blocks do not push each other apart.
        for (int i = 0; i < 20; i++) b.spawnEntity(2.46 + 0.02 * (i % 5), 1.07, 2.46 + 0.02 * (i / 5), EntityTypes.COW, null, true);
        b.fillContainer(1, 1, 4, Items.WHEAT, 64);
        b.feeder(new BlockPos(1, 1, 4));
        b.addCost(Items.LAVA_BUCKET, 4).addCost(Items.WHEAT, 40).addCost(Items.LEATHER, 10);
        return b.build();
    }

    /** Tall version: the kill room lies 12 blocks deeper, so golems leave the villagers' range sooner. */
    static FarmBlueprint iron() {
        final int d = 12;
        var b = new FarmBlueprint.Builder("iron_golem_farm", "Iron Golem Farm", FarmBlueprint.Category.ANIMAL,
                "A piston shows a zombie to 3 villagers and hides it again. Their golems fall into the lava shaft.", 0xFFE6EDF5, 9, 15 + d, 14);
        b.entitySummary("3 Villagers + 1 Zombie (IronBait)");
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        Plan p = new Plan(Map.ofEntries(
                Map.entry('W', Blocks.COBBLESTONE_WALL.defaultBlockState()),
                Map.entry('_', slab),
                Map.entry('t', slab.setValue(SlabBlock.TYPE, SlabType.TOP)),
                Map.entry('P', Plan.facing(Blocks.STICKY_PISTON, Direction.UP)),
                Map.entry('T', Blocks.REDSTONE_TORCH.defaultBlockState()),
                Map.entry('a', Plan.repeater(Direction.WEST, 4)),
                Map.entry('b', Plan.repeater(Direction.EAST, 4)),
                Map.entry('g', Blocks.WARPED_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.OPEN, true)),
                Map.entry('c', Blocks.STONECUTTER.defaultBlockState()),
                Map.entry('m', Blocks.MUD.defaultBlockState())
        )).draw(0,
                "//////// SSSSSSS/3* S>>v<<S/ SSSvSSS/    C",
                "//////// SSSSSSS/3* S.....S/ SSSSSSS",
                "//////// GSSSSSG/3* G.ggg.G/ GSSSSSG"); // glass: golems could spawn on a full block here
        String[] shaft = new String[10 + d];
        Arrays.fill(shaft, "////////  SSSSS/3*  W...W/  WWWWW");
        p.draw(3, shaft);
        p.set(4, 3, 10, Blocks.LAVA);
        p.draw(3 + d,
                "//////  SS/  SSSSSS",
                "//////  raSSSS/  rrbrrr",
                "/////    P/    Taar",
                "////    S/   ScS/   SSS",
                "//    S/    S/    S/ SSS.SSS/   SSS",
                "/    S/   S.S/   S.S/SSSSmSSSS/S..m.m..S/SSSSSSSSS",
                "/    S/   S.S/   S.S/SSSS.SSSS/S.......S/SSSSSSSSS",
                "/    S/   S.S/   S.S/SSSStSSSS/S..t.t..S/SSSSSSSSS",
                "/3*   SSS/3*__SSSSS__",
                "9*  SSSSS",
                "  WWWWW/  WwwwW/10*  W...W/  WWWWW",
                "  WWWWW/11*  W...W/  WWWWW");
        bed(p, 2, 8 + d, 5, Direction.WEST);
        bed(p, 6, 8 + d, 5, Direction.EAST);
        bed(p, 4, 8 + d, 3, Direction.NORTH);
        p.emit(b);
        for (double[] at : new double[][]{{2.0, 5.5}, {7.0, 5.5}, {4.5, 3.0}}) {
            // Told that they have just slept, so golems can come on the first day already.
            b.spawn(at[0], 8.6 + d, at[1], EntityTypes.VILLAGER, (level, entity) ->
                    ((Villager) entity).getBrain().setMemory(MemoryModuleType.LAST_SLEPT, level.getGameTime()));
        }
        b.spawnEntity(4.5, 6.6 + d, 5.5, EntityTypes.ZOMBIE, "IronBait", true);
        b.golemGround(1 + d);
        b.addCost(Items.EMERALD, 6).addCost(Items.BREAD, 12).addCost(Items.ROTTEN_FLESH, 8).addCost(Items.NAME_TAG, 1);
        return b.build();
    }

    private static void bed(Plan p, int x, int y, int z, Direction head) {
        BlockState bed = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, head);
        p.set(x, y, z, bed.setValue(BedBlock.PART, BedPart.FOOT));
        p.set(x + head.getStepX(), y, z + head.getStepZ(), bed.setValue(BedBlock.PART, BedPart.HEAD));
    }

    private static final Map<Character, BlockState> TOWER = Map.of(
            'S', Blocks.COBBLESTONE.defaultBlockState(),
            'G', Plan.hopper(Direction.EAST),
            'C', Plan.hopper(Direction.SOUTH),
            'H', Plan.hopper(Direction.WEST),
            'r', StoneFarms.soulCampfire(),
            'R', trapdoor(Direction.SOUTH, true),
            'A', trapdoor(Direction.EAST, true),
            'B', trapdoor(Direction.WEST, true),
            'D', trapdoor(Direction.NORTH, true),
            'F', trapdoor(Direction.NORTH, false));

    private static BlockState trapdoor(Direction d, boolean open) {
        return Plan.horizontal(Blocks.OAK_TRAPDOOR, d).setValue(TrapDoorBlock.HALF, Half.TOP).setValue(TrapDoorBlock.OPEN, open);
    }

    static FarmBlueprint mobGrinder() {
        var b = new FarmBlueprint.Builder("mob_grinder", "Mob Grinder Farm", FarmBlueprint.Category.ANIMAL,
                "Mobs fall 24 blocks onto soul campfires: rotten flesh, bones, arrows, gunpowder and string.", 0xFF9F70FF, 5, 28, 6);
        b.entitySummary("Mobs appear by themselves");
        String[] shaft = new String[25];
        Arrays.fill(shaft, "SSSSS/3*S...S/SSSSS");
        Plan p = new Plan(TOWER).draw(0, "SSSSS/3*SGCHS/SSCSS", "SSSSS/3*SrrrS/SSSSS").draw(2, shaft).draw(27, "5*SSSSS");
        p.doubleChest(2, 0, 5);
        p.emit(b);
        b.spawner(FarmBlueprint.Spawns.MONSTERS, List.of(new BlockPos(2, 25, 2)));
        return b.build();
    }

    static FarmBlueprint creeper() {
        var b = new FarmBlueprint.Builder("creeper_gunpowder", "Creeper Gunpowder Farm", FarmBlueprint.Category.ANIMAL,
                "Creepers run from two cats per floor, fall through the hole and burn on soul campfires.", 0xFF4BE356, 9, 17, 9);
        b.entitySummary("4 sitting Cats, Creepers appear by themselves");
        String[] shaft = new String[8];
        Arrays.fill(shaft, "//  SSSSS/3*  S...S/  SSSSS");
        String floor = "3*SSSSSSSSS/SSSRRRSSS/SSSA.BSSS/SSSDDDSSS/3*SSSSSSSSS";
        String room = "SSSSSSSSS/S......SS/S.E.E.E.S/S.......S/S.E...E.S/S.......S/S.E.E.E.S/SS......S/SSSSSSSSS";
        String ceiling = "SSSSSSSSS/SFFFFFFSS/SFFFFFFFS/3*SFF...FFS/SFFFFFFFS/SSFFFFFFS/SSSSSSSSS";
        Map<Character, BlockState> signs = new java.util.HashMap<>(TOWER);
        signs.put('E', Blocks.CARPET.white().defaultBlockState());
        Plan p = new Plan(signs)
                .draw(0, "//  SSSSS/3*  SGCHS/  SSCSS", "//  SSSSS/3*  SrrrS/  SSSSS").draw(2, shaft)
                .draw(10, floor, room, ceiling, floor, room, ceiling, "9*SSSSSSSSS");
        p.doubleChest(4, 0, 7);
        p.emit(b);
        List<BlockPos> spots = new ArrayList<>();
        String[] rows = room.split("/");
        for (int y = 11; y <= 14; y += 3) {
            for (int z = 1; z <= 7; z++) {
                for (int x = 1; x <= 7; x++) {
                    boolean hole = x >= 3 && x <= 5 && z >= 3 && z <= 5;
                    boolean cat = x == z && (x == 1 || x == 7);
                    if (rows[z].charAt(x) == '.' && !hole && !cat) spots.add(new BlockPos(x, y, z));
                }
            }
            b.spawnEntity(1.5, y, 1.5, EntityTypes.CAT, null, true);
            b.spawnEntity(7.5, y, 7.5, EntityTypes.CAT, null, true);
        }
        b.spawner(FarmBlueprint.Spawns.CREEPER, spots);
        b.addCost(Items.COD, 16);
        return b.build();
    }
}
