package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.RedstoneSide;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bamboo, sugar cane, pumpkin/melon and crop farms, each as a compact kit and as a 5-layer Mega kit.
 * A Mega farm is the compact layer repeated upwards. Every layer keeps its own redstone, and one hopper
 * column carries all items down to four linked double chests in the base.
 */
final class PlantFarms {
    static final int MEGA_LAYERS = 5;
    /** Height of the storage room below the first layer of a Mega farm. */
    private static final int BASE = 4;

    private PlantFarms() {
    }

    // ---------------------------------------------------------------- bamboo

    private static final String[] BAMBOO = {
            "SSSSSSSSSS/8*v<<<<<<<<S/SSSSSSSSSS",
            "SSSSSSSSSS/8*SMMMMMMMMS/SSSSSSSSSS",
            "SSSSSSSSSS/8*SbbbbbbbbS/SSSSSSSSSS",
            "SSSS*SSSSS/3*S........S/*........S/S........*/3*S........S/SSSSS*SSSS",
            "SSSSSSSSSS/8*SPPPPPPPPS/SSSSSSSSSS/    S     /2*  SSSSSS  ",
            "          /8* rrrrrrrr /    r     /    s     /  r3R.4r  /  Sx><yS  ",
            "12*          /    GG    "
    };

    static FarmBlueprint bamboo() {
        var b = new FarmBlueprint.Builder("bamboo", "Bamboo Farm", FarmBlueprint.Category.CROP,
                "64 bamboo under 64 pistons. A hopper clock cuts them all every 16 seconds, day and night.", 0xFF84E042, 10, 7, 13);
        Plan p = new Plan();
        p.draw(0, BAMBOO);
        p.frontChest(0, 0, 9);
        p.emit(b);
        b.fillContainer(5, 5, 12, Items.STICK, 40);
        return b.build();
    }

    static FarmBlueprint megaBamboo() {
        var b = new FarmBlueprint.Builder("mega_bamboo", "Mega Bamboo Farm", FarmBlueprint.Category.CROP,
                "5 stacked bamboo floors (320 plants) draining into 4 linked double chests.", 0xFF84E042,
                10, BASE + 7 * MEGA_LAYERS, 13).megaOf("bamboo");
        Plan p = new Plan();
        for (int k = 0; k < MEGA_LAYERS; k++) {
            p.draw(BASE + 7 * k, BAMBOO);
            b.fillContainer(5, BASE + 7 * k + 5, 12, Items.STICK, 40);
        }
        p.column(0, 9, BASE, BASE + 7 * (MEGA_LAYERS - 1));
        storageBase(p, 10, 9, 0);
        p.emit(b);
        return b.build();
    }

    // ------------------------------------------------------------ sugar cane

    private static final String[] CANE = {
            "SSSSSSSSSS/8*v<<<<<<<<S/SSSSSSSSSS",
            "SWSSSSWSSS/SMMMwMMMMW/SMwMMMMwMS/WMMMMwMMMS/SMMwMMMMwS/SwMMMMwMMS/SMMMwMMMMW/SMwMMMMwMS/WMMMMwMMMS/SSSWSSSSWS",
            "GGGGGsGGGG/Gccc.ccccG/Gc.cccc.cG/Gcccc.cccG/ecc.cccc.G/G.cccc.ccu/Gccc.ccccG/Gc.cccc.cG/Gcccc.cccG/GGGGGGaGGG",
            "GGGGGoGGGG/3*G........G/o........G/G........o/3*G........G/GGGGGGoGGG",
            "SSSSSoSSSS/SPPPSPPPPS/SPSPPPPSPS/SPPPPSPPPS/oPPSPPPPSS/SSPPPPSPPo/SPPPSPPPPS/SPSPPPPSPS/SPPPPSPPPS/SSSSSSoSSS",
            "     r    /3* rrrrrrrr /rrrrrrrrr / rrrrrrrrr/3* rrrrrrrr /      r   "
    };

    static FarmBlueprint sugarCane() {
        var b = new FarmBlueprint.Builder("sugar_cane", "Sugar Cane Farm", FarmBlueprint.Category.CROP,
                "52 canes under 52 pistons. Four observer towers fire them as the canes grow.", 0xFF55EE88, 10, 6, 10);
        Plan p = new Plan();
        p.draw(0, CANE);
        p.frontChest(0, 0, 9);
        p.emit(b);
        return b.build();
    }

    static FarmBlueprint megaSugarCane() {
        var b = new FarmBlueprint.Builder("mega_sugar_cane", "Mega Sugar Cane Farm", FarmBlueprint.Category.CROP,
                "5 stacked cane floors (260 canes) draining into 4 linked double chests.", 0xFF55EE88,
                10, BASE + 7 * (MEGA_LAYERS - 1) + 6, 10).megaOf("sugar_cane");
        Plan p = new Plan();
        for (int k = 0; k < MEGA_LAYERS; k++) p.draw(BASE + 7 * k, CANE);
        p.column(0, 9, BASE, BASE + 7 * (MEGA_LAYERS - 1));
        storageBase(p, 10, 9, 0);
        p.emit(b);
        return b.build();
    }

    // -------------------------------------------------------- pumpkin & melon

    /** 9x9 chequerboard, hopper rows running to the front. {@code barrels}: end each row in its own barrel. */
    private static Plan melonLayer(boolean barrels) {
        Plan p = new Plan();
        for (int x = 0; x <= 10; x++) {
            for (int z = 0; z <= 10; z++) {
                boolean rim = x == 0 || z == 0 || x == 10 || z == 10;
                boolean lamp = rim && (x == 0 || x == 5 || x == 10) && (z == 0 || z == 5 || z == 10);
                if (rim) {
                    p.set(x, 0, z, Blocks.SMOOTH_STONE.defaultBlockState());
                    p.set(x, 1, z, Blocks.SMOOTH_STONE.defaultBlockState());
                    p.set(x, 2, z, (lamp ? Blocks.GLOWSTONE : Blocks.GLASS).defaultBlockState());
                    continue;
                }
                boolean mid = x == 5 && z == 5;
                boolean stem = (x + z) % 2 == 1;
                p.set(x, 0, z, Plan.hopper(Direction.SOUTH));
                p.set(x, 4, z, Plan.dust(true, true));
                if (mid) {
                    p.set(x, 1, z, Blocks.WATER.defaultBlockState());
                    p.set(x, 2, z, Blocks.GLOWSTONE.defaultBlockState());
                    p.set(x, 3, z, Blocks.GLOWSTONE.defaultBlockState());
                } else if (stem) {
                    p.set(x, 1, z, Plan.farmland());
                    p.set(x, 2, z, (x % 2 == 0 ? Blocks.MELON_STEM : Blocks.PUMPKIN_STEM).defaultBlockState().setValue(StemBlock.AGE, 7));
                    p.set(x, 3, z, Plan.facing(Blocks.OBSERVER, Direction.DOWN));
                } else {
                    p.set(x, 1, z, Blocks.MUD.defaultBlockState());
                    p.set(x, 2, z, (BlockState) null);
                    p.set(x, 3, z, Plan.facing(Blocks.PISTON, Direction.DOWN));
                }
            }
        }
        for (int x = 1; x <= 9; x++) {
            p.set(x, 0, 10, barrels ? Plan.facing(Blocks.BARREL, Direction.SOUTH) : Plan.hopper(x < 2 ? Direction.EAST : Direction.WEST));
        }
        return p;
    }

    static FarmBlueprint pumpkinMelon() {
        var b = new FarmBlueprint.Builder("pumpkin_melon", "Pumpkin & Melon Farm", FarmBlueprint.Category.CROP,
                "40 stems in a chequerboard with a hopper under every block and 9 front barrels.", 0xFFFF9A2E, 11, 5, 11);
        melonLayer(true).emit(b);
        return b.build();
    }

    static FarmBlueprint megaPumpkinMelon() {
        var b = new FarmBlueprint.Builder("mega_pumpkin_melon", "Mega Pumpkin & Melon Farm", FarmBlueprint.Category.CROP,
                "5 stacked chequerboards (200 stems) draining into 4 linked double chests.", 0xFFFF9A2E,
                11, BASE + 6 * (MEGA_LAYERS - 1) + 5, 11).megaOf("pumpkin_melon");
        Plan p = new Plan();
        Plan layer = melonLayer(false);
        for (int k = 0; k < MEGA_LAYERS; k++) p.add(layer, 0, BASE + 6 * k, 0);
        p.column(2, 10, BASE, BASE + 6 * (MEGA_LAYERS - 1));
        storageBase(p, 11, 10, 2);
        p.emit(b);
        return b.build();
    }

    // ----------------------------------------------------------------- crops

    /**
     * 9x9 field with one farmer, and a hopper minecart on a winding track below it. The farmer's inventory
     * is full, so the harvest stays on the field and the cart takes it. Drawn with the outlets at the back,
     * then turned so that they face the player.
     */
    private static Plan cropLayer(Block crop, boolean barrels) {
        Plan p = new Plan();
        CropBlock type = (CropBlock) crop;
        for (int x = 0; x <= 10; x++) {
            for (int z = 0; z <= 10; z++) {
                boolean rim = x == 0 || z == 0 || x == 10 || z == 10;
                boolean mid = x == 5 && z == 5;
                p.set(x, 0, z, Blocks.SMOOTH_STONE.defaultBlockState());
                p.set(x, 6, z, Blocks.GLASS.defaultBlockState());
                if (rim) {
                    p.set(x, 1, z, Blocks.SMOOTH_STONE.defaultBlockState());
                    p.set(x, 2, z, Blocks.SMOOTH_STONE.defaultBlockState());
                    for (int y = 3; y <= 5; y++) p.set(x, y, z, Blocks.GLASS.defaultBlockState());
                    continue;
                }
                p.set(x, 2, z, mid ? Blocks.WATER.defaultBlockState() : Plan.farmland());
                p.set(x, 3, z, mid ? Blocks.COMPOSTER.defaultBlockState() : type.getStateForAge((x * 5 + z * 3) % (type.getMaxAge() + 1)));
                p.set(x, 4, z, mid ? Blocks.GLOWSTONE.defaultBlockState() : null);
                p.set(x, 5, z, (BlockState) null);

                RailShape shape = Plan.snake(x, z, 9);
                boolean powered = switch (z) {
                    case 1 -> x == 1 || x == 5;
                    case 2 -> x == 5;
                    case 9 -> x == 3 || x == 9;
                    default -> x == 3 || x == 7;
                };
                if (powered) {
                    p.set(x, 0, z, Blocks.REDSTONE_BLOCK.defaultBlockState());
                    p.set(x, 1, z, Plan.rail(true, shape));
                } else {
                    p.set(x, 1, z, Plan.rail(false, shape));
                }
            }
        }
        for (int x : new int[]{3, 7, 8}) {
            p.set(x, 0, 1, Plan.hopper(Direction.NORTH));
            // Without barrels, outlet 8 feeds outlet 7 and both 3 and 7 continue straight down.
            p.set(x, 0, 0, barrels ? Plan.facing(Blocks.BARREL, Direction.NORTH) : Plan.hopper(x == 8 ? Direction.WEST : Direction.DOWN));
        }
        return p.turned(Rotation.CLOCKWISE_180, 11, 11);
    }

    private static void cropMobs(FarmBlueprint.Builder b, int y, Item seed) {
        b.spawnFarmer(6.5, y + 3.0, 5.5, seed);
        b.spawnEntity(9.5, y + 1.07, 9.5, EntityTypes.HOPPER_MINECART, null, false);
        b.addCost(Items.HOPPER_MINECART, 1);
        b.addCost(Items.EMERALD, 2);
        b.addCost(Items.BREAD, 4);
    }

    static FarmBlueprint crops() {
        var b = new FarmBlueprint.Builder("wheat_farm", "Wheat & Crop Farm", FarmBlueprint.Category.CROP,
                "One farmer villager harvests and replants a 9x9 wheat field. A hopper cart below collects it.", 0xFF7BE85A, 11, 7, 11);
        b.entitySummary("1 Farmer + 1 Hopper Minecart");
        cropLayer(Blocks.WHEAT, true).emit(b);
        cropMobs(b, 0, Items.WHEAT_SEEDS);
        return b.build();
    }

    static FarmBlueprint megaCrops() {
        var b = new FarmBlueprint.Builder("mega_wheat_farm", "Mega Crop Farm", FarmBlueprint.Category.CROP,
                "5 stacked farmer fields: 2 carrot, 1 potato, 1 wheat, 1 beetroot, into 4 linked double chests.", 0xFF7BE85A,
                11, BASE + 7 * MEGA_LAYERS, 11).megaOf("wheat_farm");
        b.entitySummary("5 Farmers + 5 Hopper Minecarts");
        Block[] crops = {Blocks.CARROTS, Blocks.POTATOES, Blocks.WHEAT, Blocks.BEETROOTS, Blocks.CARROTS};
        Item[] seeds = {Items.CARROT, Items.POTATO, Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.CARROT};
        Plan p = new Plan();
        for (int k = 0; k < MEGA_LAYERS; k++) {
            p.add(cropLayer(crops[k], false), 0, BASE + 7 * k, 0);
            cropMobs(b, BASE + 7 * k, seeds[k]);
        }
        int top = BASE + 7 * (MEGA_LAYERS - 1);
        for (int y = BASE + 1; y <= top; y++) {
            if ((y - BASE) % 7 == 0) continue; // the outlets themselves are already hoppers
            p.set(3, y, 10, Plan.hopper(Direction.DOWN));
            p.set(7, y, 10, Plan.hopper(Direction.DOWN));
        }
        storageBase(p, 11, 10, 2);
        for (int x = 4; x <= 7; x++) p.set(x, 3, 10, Plan.hopper(Direction.WEST)); // second column joins the first chest
        p.emit(b);
        return b.build();
    }

    // ---------------------------------------------------------- Mega storage

    /**
     * Lit room of 4 blocks below the first layer. Its front holds four double chests as stairs going down to
     * the right, joined by hoppers, so the lowest chest fills first. Items enter the top chest at {@code ax}.
     */
    private static void storageBase(Plan p, int width, int front, int ax) {
        BlockState stone = Blocks.SMOOTH_STONE.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        for (int x = 0; x < width; x++) {
            for (int z = 0; z <= front; z++) {
                p.set(x, 0, z, stone);
                for (int y = 1; y < BASE; y++) {
                    if (x == 0 || x == width - 1 || z == 0) p.set(x, y, z, stone);
                    else if (z == front - 1) p.set(x, y, z, glass);
                }
            }
        }
        p.set(2, 1, 3, Blocks.GLOWSTONE.defaultBlockState());
        p.set(width - 3, 1, front - 3, Blocks.GLOWSTONE.defaultBlockState());
        for (int x = 0; x < width; x++) {
            int step = Math.max(0, Math.min(3, (x - ax) / 2));
            boolean beside = x < ax || x > ax + 7;
            int solidUpTo = beside ? BASE : BASE - 1 - step;
            for (int y = 0; y < BASE; y++) {
                if (y < solidUpTo) p.set(x, y, front, stone);
                else p.remove(x, y, front);
            }
        }
        for (int step = 0; step < 4; step++) {
            p.doubleChest(ax + step * 2, BASE - 1 - step, front);
            if (step < 3) p.set(ax + step * 2 + 1, BASE - 2 - step, front, Plan.hopper(Direction.EAST));
        }
        // The block above the top chest must not be solid, or the chest stays shut.
        for (int x = ax; x <= ax + 1; x++) {
            BlockState above = p.cells.get(new BlockPos(x, BASE, front));
            if (above != null && above.is(Blocks.SMOOTH_STONE)) p.set(x, BASE, front, glass);
        }
    }
}
