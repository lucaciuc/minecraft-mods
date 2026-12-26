package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.Map;

/** Kelp, cactus, sweet berries, nether wart and cocoa. The layouts were measured on a 26.4 test server. */
final class FieldFarms {
    private static final Map<Character, BlockState> WEST_CHEST = Map.of('C', Plan.chest(Direction.WEST, ChestType.SINGLE));

    private FieldFarms() {
    }

    static FarmBlueprint kelp() {
        var b = new FarmBlueprint.Builder("kelp", "Kelp Farm", FarmBlueprint.Category.CROP,
                "16 kelp plants. Pistons cut them every 48 seconds and push them into a dry hopper channel.", 0xFF2EC4B6, 8, 6, 10);
        Plan p = new Plan(WEST_CHEST).draw(0,
                "SSSSSSSSSS/SddddddddS/C<<<<<<<<S/SddddddddS/SSSSSSSSSS",
                "SSSSSSSSSS/SkkkkkkkkS/GggggggggS/SkkkkkkkkS/SSSSSSSSSS",
                "S11111111S/SwwwwwwwwS/SggggggggS/SwwwwwwwwS/S22222222S",
                "SSSSSSSSSS/SppppppppS/SSSSSSSSSS/SppppppppS/SSSSSSSSSS/    S     /2*  SSSSSS  ",
                " rrrrrrrr /3*    S     / rrrrrrrr /    s     /  r3R.4r  /  Sx><yS  ",
                "/3*    r     ////    GG    ");
        p.turned(Rotation.COUNTERCLOCKWISE_90, 10, 8).emit(b);
        b.fillContainer(7, 4, 4, Items.STICK, 120);
        return b.build();
    }

    static FarmBlueprint cactus() {
        var b = new FarmBlueprint.Builder("cactus", "Cactus Farm", FarmBlueprint.Category.CROP,
                "72 cacti on 2 floors. Glass panes break off new growth, water carries it to the chest.", 0xFF3CC14E, 16, 14, 16);
        String wall = "GGGGGGGGGGGGGGGG", open = "G..............G";
        String[] layer = {
                "8*SSSSSSSSSSSSSSSS/C<<<<<<<<<<<<<<S/7*SSSSSSSSSSSSSSSS",
                "SSSSSSSSSSSSSSSS/SwwwwwwwwwwwwwwS/12*S..............S/SwwwwwwwwwwwwwwS/SSSSSSSSSSSSSSSS",
                cactusGrid(wall, open, "G.G.G.G.G.G.G..G"),
                cactusGrid(wall, open, "G.n.n.n.n.n.n..G"),
                cactusGrid(wall, open, "G.t.t.t.t.t.t..G"),
                wall + "/2*" + open + "/G.F.F.F.F.F.F..G/3*" + open + "/G.F.F.F.F.F.F..G/3*" + open + "/G.F.F.F.F.F.F..G/3*" + open + "/" + wall,
                wall + "/14*" + open + "/" + wall
        };
        Plan p = new Plan(WEST_CHEST).draw(0, layer).draw(7, layer);
        p.set(0, 1, 8, Blocks.GLASS);
        // The upper floor drains along its edge, down the back corner and along the lower edge into the one chest.
        for (int z = 1; z <= 8; z++) p.set(0, 7, z, Plan.hopper(Direction.NORTH));
        p.column(0, 0, 1, 7);
        for (int z = 0; z < 8; z++) p.set(0, 0, z, Plan.hopper(Direction.SOUTH));
        p.turned(Rotation.COUNTERCLOCKWISE_90, 16, 16).emit(b);
        return b.build();
    }

    private static String cactusGrid(String wall, String open, String row) {
        return wall + "/" + open + "/" + (row + "/" + open + "/").repeat(6) + open + "/" + wall;
    }

    static FarmBlueprint berries() {
        var b = new FarmBlueprint.Builder("berry_farm", "Sweet Berry Farm", FarmBlueprint.Category.CROP,
                "25 berry bushes and 2 foxes that pick them. A hopper cart below collects the berries.", 0xFFFF5E7E, 7, 6, 7);
        b.entitySummary("2 Foxes + 1 Hopper Minecart");
        Plan p = new Plan();
        for (int x = 0; x <= 6; x++) {
            for (int z = 0; z <= 6; z++) {
                boolean rim = x == 0 || z == 0 || x == 6 || z == 6;
                boolean corner = (x == 0 || x == 6) && (z == 0 || z == 6);
                p.set(x, 0, z, Blocks.SMOOTH_STONE);
                p.set(x, 5, z, corner ? Blocks.GLOWSTONE : Blocks.GLASS);
                if (rim) {
                    p.set(x, 1, z, Blocks.SMOOTH_STONE);
                    p.set(x, 2, z, Blocks.SMOOTH_STONE);
                    p.set(x, 3, z, Blocks.GLASS);
                    p.set(x, 4, z, Blocks.GLASS);
                    continue;
                }
                boolean powered = switch (z) {
                    case 1 -> x == 1;
                    case 2 -> x == 2;
                    case 5 -> x == 3 || x == 5;
                    default -> x == 3;
                };
                if (powered) p.set(x, 0, z, Blocks.REDSTONE_BLOCK);
                p.set(x, 1, z, Plan.rail(powered, Plan.snake(x, z, 5)));
                p.set(x, 2, z, Blocks.GRASS_BLOCK);
                p.set(x, 3, z, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 1));
                p.set(x, 4, z, (BlockState) null);
            }
        }
        for (int x = 3; x <= 4; x++) {
            p.set(x, 0, 1, Plan.hopper(Direction.NORTH));
            p.set(x, 0, 0, Plan.facing(Blocks.BARREL, Direction.NORTH));
        }
        p.turned(Rotation.CLOCKWISE_180, 7, 7).emit(b);
        for (int i = 0; i < 2; i++) {
            // A fox that already holds something harvests without eating. It must not swap the stick for a berry.
            b.spawn(4.5 - i, 3.0, 4.5, EntityTypes.FOX, (level, entity) -> {
                Mob fox = (Mob) entity;
                fox.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
                fox.setCanPickUpLoot(false);
            });
        }
        b.spawnEntity(5.5, 1.07, 5.5, EntityTypes.HOPPER_MINECART, null, false);
        b.addCost(Items.HOPPER_MINECART, 1).addCost(Items.STICK, 2).addCost(Items.EMERALD, 2);
        return b.build();
    }

    static FarmBlueprint netherWart() {
        var b = new FarmBlueprint.Builder("nether_wart", "Nether Wart Farm", FarmBlueprint.Category.CROP,
                "143 nether wart. Water harvests them every 34 minutes, then dispensers replant from the chest.", 0xFFD93B4E, 16, 9, 16);
        Plan p = new Plan(WEST_CHEST).draw(0,
                "16*SSSSSSSSSSSSSSS ",
                "9*SSSSSSSSSSSSSSS /5*SzzzzzzzzzzzzzS /C<<<<<<<<<<<<<S /SSSSSSSSSSSSSSS ",
                "SSSSSSSSSSSSSSS /GSSSSSSSSSSSSSG /6*GzzzzzzzzzzzzzG /G.............G /5*GNNNNNNNNNNNNNG /G.............G /GGGGGGGGGGGGGGG ",
                "SSSSSSSSSSSSSSS /G.............G /6*GNNNNNNNNNNNNNG /G.............G /5*GDDDDDDDDDDDDDG /2*GGGGGGGGGGGGGGG ",
                "SSSSSSSSSSSSSSSS/SKKKKKKKKKKKKKSS/2*SDDDDDDDDDDDDDSS/4*SDDDDDDDDDDDDDS /SSSSSSSSSSSSSSS /5* rrrrrrrrrrrrr  ",
                " rrrrrrrrrrrrrr1/              r./ rrrrrrrrrrrrr R/ rrrrrrrrrrrrr 2/4* rrrrrrrrrrrrr  /       r        ",
                "               S/          GGGGGG/          G     /2*          G    S/          S    G/  GGGGGfGGG     /  SSSSSSSSSSSSSS/2*  S             /GSSSSG          /SSSSSS          ",
                "               r/          iqqqqq/          i     /          i    i/          i    E/          E    i/  qqqqqqqqq    s/  SByByByByByByB/  E             /  s             /r3R.4r          /Sx><yS          ",
                "///////////  GG            ");
        p.emit(b);
        b.fillContainer(3, 7, 11, Items.STICK, 160);
        b.fillContainer(0, 1, 14, Items.NETHER_WART, 48);
        b.replant(Items.NETHER_WART, new BlockPos(0, 1, 14));
        return b.build();
    }

    static FarmBlueprint cocoa() {
        var b = new FarmBlueprint.Builder("cocoa_farm", "Cocoa Bean Farm", FarmBlueprint.Category.CROP,
                "88 cocoa pods. Pistons shake the logs every 8 minutes, then dispensers replant from the chest.", 0xFF9E6235, 16, 7, 14);
        String hoppers = "v<<<<<<<<<<<<<SS", edge = "vSSSSSSSSSSSSSSS";
        String south = "SSSjjjjjjjjjjjSS", logs = "S9.JJJJJJJJJJJ8S", north = "SSSlllllllllllSS";
        String disp = "rS DDDDDDDDDDDSr", full = "rS SSSSSSSSSSSSr";
        Plan p = new Plan().draw(0,
                "SSSSSSSSSSSSSSSS/" + hoppers + "/" + edge + "/2*" + hoppers + "/" + edge + "/2*" + hoppers + "/" + edge + "/2*" + hoppers + "/" + edge + "/" + hoppers + "/CSSSSSSSSSSSSSSS",
                "SSSSSSSSSSSSSSSS/" + (south + "/" + logs + "/" + north + "/").repeat(4) + "GSSSSSSSSSSSSSSS",
                " SSSSSSSSSSSSSS /" + disp + "/" + full + "/2*" + disp + "/" + full + "/2*" + disp + "/" + full + "/2*" + disp + "/" + full + "/" + disp + "/ SSSSSSSSSSSSSS ",
                "/4*   rrrrrrrrrrr  /f  rrrrrrrrrrr f/7*   rrrrrrrrrrr  ",
                "///        f       /        S       /fGGGGGGGGGGGGSSf//   SSSSSSSSSSSSS/2*  S             /GSSSSG          /SSSSSS          ",
                "///        r       /        E       /qqqqqqqqqqqqq00r/               s/  SByByByByByByB/  E             /  s             /r3R.4r          /Sx><yS          ",
                "///////////  GG            ");
        p.emit(b);
        b.fillContainer(3, 5, 11, Items.STICK, 40);
        b.fillContainer(0, 0, 13, Items.COCOA_BEANS, 88);
        b.replant(Items.COCOA_BEANS, new BlockPos(0, 0, 13));
        return b.build();
    }
}
