package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.List;
import java.util.Map;

/** Stone generators, smelter, lava and bone meal. The layouts were measured on a 26.4 test server. */
final class StoneFarms {
    private StoneFarms() {
    }

    /**
     * Five spots in a row. Rule for every change here: no water, not even inside a stair, may touch the side or
     * top of a lava source, or the lava turns to obsidian. So the water stays one level below the lava.
     */
    private static Plan cobbleRow() {
        Plan p = new Plan(Map.of(
                'W', Plan.horizontal(Blocks.STONE_STAIRS, Direction.NORTH).setValue(BlockStateProperties.WATERLOGGED, true),
                'i', Blocks.WARPED_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.NORTH)
        )).draw(0,
                "SSSSSSS/S^^^^^./SSSSSSS",
                "SWWWWWS/S.....i/SSSSSSS",
                "SSSSSSS/SLLLLLS/SSSSSSS",
                "3*SSSSSSS");
        for (int x = 1; x <= 5; x++) {
            p.set(x, 0, 0, Plan.chest(Direction.NORTH, x == 5 ? ChestType.SINGLE : x % 2 == 1 ? ChestType.LEFT : ChestType.RIGHT));
            p.mark(x, 1, 1);
        }
        return p;
    }

    static FarmBlueprint cobblestone() {
        var b = new FarmBlueprint.Builder("cobblestone_gen", "Cobblestone Generator", FarmBlueprint.Category.RESOURCE,
                "5 stone spots in a row that refill in 1.5 seconds. Mine from the front, chests are on the side.", 0xFF9EA8B4, 3, 4, 7);
        Plan p = cobbleRow().turned(Rotation.CLOCKWISE_90, 7, 3);
        p.emit(b);
        b.mining(p.marks);
        return b.build();
    }

    static FarmBlueprint stoneBasalt() {
        var b = new FarmBlueprint.Builder("stone_basalt_gen", "Basalt & Cobble Generator", FarmBlueprint.Category.RESOURCE,
                "One row of 5 stone spots and one row of 5 basalt spots, side by side. Mine from the front.", 0xFF6B778C, 8, 4, 7);
        b.entitySummary("5 Hopper Minecarts inside the soul soil");
        Plan basalt = new Plan(Map.of(
                's', Blocks.SOUL_SOIL.defaultBlockState(),
                'B', Blocks.BLUE_ICE.defaultBlockState(),
                'C', Plan.chest(Direction.WEST, ChestType.LEFT),
                'c', Plan.chest(Direction.WEST, ChestType.RIGHT)
        )).draw(0,
                "SSSSSSS/cSSSSSS/C<<<<<S/2*SSSSSSS",
                "SSSSSSS/GSSSSSS/Gsssss./2*SSSSSSS",
                "SSSSSSS/SLLLLLS/S....../2*SSSSSSS",
                "SSSSSSS/SSSSSSS/SBBBBB./2*SSSSSSS");
        for (int x = 1; x <= 5; x++) basalt.mark(x, 2, 2);
        Plan both = new Plan();
        both.add(cobbleRow(), 0, 0, 0);
        both.add(basalt, 0, 0, 3);
        Plan p = both.turned(Rotation.CLOCKWISE_90, 7, 8);
        p.emit(b);
        b.mining(p.marks);
        // Inside the soul soil block, standing on the hopper: only there they catch the drops before the lava returns.
        for (int x = 1; x <= 5; x++) b.spawnEntity(2.5, 1.0, x + 0.5, EntityTypes.HOPPER_MINECART, null, false);
        b.addCost(Items.HOPPER_MINECART, 5);
        return b.build();
    }

    static FarmBlueprint superSmelter() {
        var b = new FarmBlueprint.Builder("super_smelter", "Super Smelter", FarmBlueprint.Category.UTILITY,
                "8 furnaces share one item chest on top. Put fuel in BOTH side chests, results are on the left.", 0xFF8C9EB5, 6, 5, 6);
        b.entitySummary("6 parked Hopper Minecarts");
        Plan p = new Plan(Map.of(
                'F', Plan.horizontal(Blocks.FURNACE, Direction.NORTH),
                'f', Plan.horizontal(Blocks.FURNACE, Direction.SOUTH),
                'c', Plan.chest(Direction.WEST, ChestType.RIGHT),
                'C', Plan.chest(Direction.WEST, ChestType.LEFT),
                'd', Plan.chest(Direction.NORTH, ChestType.LEFT),
                'D', Plan.chest(Direction.NORTH, ChestType.RIGHT)
        )).draw(0,
                "/ SSSS /c<<<< /C<<<< / SSSS ",
                "/ vvvv / FFFF / ffff / ^^^^ ",
                " GGGG /G....G/GHHHHG/GHHHHG/G....G/ GGGG ",
                "/ GdDG /G....G/G....G/ G  G ",
                "//.GGGG./.G  G.");
        p.doubleChest(2, 3, 4);
        p.doubleChest(2, 4, 3);
        p.emit(b);
        for (double x : new double[]{2.25, 3.75}) {
            b.spawnEntity(x, 3.0, 3.1, EntityTypes.HOPPER_MINECART, null, false);
            b.spawnEntity(x, 2.0, 1.5, EntityTypes.HOPPER_MINECART, null, false);
            b.spawnEntity(x, 2.0, 4.5, EntityTypes.HOPPER_MINECART, null, false);
        }
        b.addCost(Items.HOPPER_MINECART, 6);
        return b.build();
    }

    static FarmBlueprint dripstoneLava() {
        var b = new FarmBlueprint.Builder("dripstone_lava", "Lava Dripstone Farm", FarmBlueprint.Category.RESOURCE,
                "12 cauldrons that refill with lava, about 37 buckets per hour if you keep emptying them.", 0xFFFF6A1A, 8, 5, 4);
        Plan p = new Plan(Map.of(
                'u', Blocks.CAULDRON.defaultBlockState(),
                'V', Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN)
        )).draw(0,
                "S......S/2*SuuuuuuS/S......S",
                "S......S/2*SVVVVVVS/S......S",
                "4*SSSSSSSS",
                "SSSSSSSS/2*SLLLLLLS/SSSSSSSS",
                "4*SSSSSSSS");
        p.emit(b);
        return b.build();
    }

    /** Skeletons fall onto soul campfires. A filter passes only bones on to a crafter that makes bone meal. */
    static FarmBlueprint boneMeal() {
        var b = new FarmBlueprint.Builder("moss_bonemeal", "Bone Meal Farm", FarmBlueprint.Category.RESOURCE,
                "Skeletons fall down a tower, their bones are crafted into bone meal. Arrows go to the side chest.", 0xFFE8E4D0, 9, 31, 6);
        b.entitySummary("Skeletons appear by themselves");
        String[] tube = new String[25];
        java.util.Arrays.fill(tube, "RRRRR/3*R...R/RRRRR");
        Plan p = new Plan(Map.ofEntries(
                Map.entry('S', Plan.chest(Direction.NORTH, ChestType.RIGHT)),
                Map.entry('s', Plan.chest(Direction.NORTH, ChestType.LEFT)),
                Map.entry('G', Plan.hopper(Direction.EAST)),
                Map.entry('C', Plan.hopper(Direction.SOUTH)),
                Map.entry('L', Plan.hopper(Direction.NORTH)),
                Map.entry('r', Plan.hopper(Direction.WEST)),
                Map.entry('H', Blocks.CRAFTER.defaultBlockState().setValue(BlockStateProperties.ORIENTATION, FrontAndTop.NORTH_UP)),
                Map.entry('w', Plan.horizontal(Blocks.COMPARATOR, Direction.EAST)),
                Map.entry('D', Plan.horizontal(Blocks.COMPARATOR, Direction.NORTH)),
                Map.entry('R', Blocks.SMOOTH_STONE.defaultBlockState()),
                Map.entry('A', Plan.dust(true, true)),
                Map.entry('B', Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, Direction.EAST)),
                Map.entry('E', Plan.chest(Direction.EAST, ChestType.SINGLE)),
                Map.entry('F', Blocks.SOUL_CAMPFIRE.defaultBlockState()),
                Map.entry('g', Blocks.GLASS.defaultBlockState())
        )).draw(0,
                "6*RRRRRRRRR",
                "    sS.GC/     HwLr/     LR../     RA../     RA../     RB..",
                "RRRRg..../RRRRR..../RRRRRC.../RRRRRD.../RRRRRAR../     A...",
                "RRRRR..../RCCCR..../RGGGGGE../RLLLR..../RRRRR....",
                "RRRRR/3*RFFFR/RRRRR").draw(5, tube).draw(30, "5*RRRRR");
        p.turned(Rotation.CLOCKWISE_180, 9, 6).emit(b);
        // The filter: 18 bones and four blocked slots. The hopper below only opens for the 19th bone.
        b.fillSlot(3, 2, 3, 0, Items.BONE, 18);
        for (int slot = 1; slot <= 4; slot++) b.fillSlot(3, 2, 3, slot, Items.STICK, 1);
        b.fillSlot(1, 1, 4, 0, Items.STICK, 1);
        b.spawner(FarmBlueprint.Spawns.SKELETON, List.of(new BlockPos(6, 28, 3)));
        return b.build();
    }

    static BlockState soulCampfire() {
        return Blocks.SOUL_CAMPFIRE.defaultBlockState();
    }
}
