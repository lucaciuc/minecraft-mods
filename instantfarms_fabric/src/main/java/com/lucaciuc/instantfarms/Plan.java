package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.RedstoneSide;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A farm layout drawn as text, one string per height level. Rows run from back (z = 0) to front and are
 * separated by "/", the character position is x. "8*row" repeats a row. A space means "not part of the farm",
 * a dot means "must be air".
 */
final class Plan {
    private static final Map<Character, BlockState> SIGNS = signs();

    final Map<BlockPos, BlockState> cells = new HashMap<>();
    private final Set<BlockPos> air = new HashSet<>();
    /** Positions the mod itself works on, for example the spots of a stone generator. */
    final List<BlockPos> marks = new ArrayList<>();
    private final Map<Character, BlockState> own;

    Plan() {
        this(Map.of());
    }

    /** {@code own}: signs that mean something else in this farm. */
    Plan(Map<Character, BlockState> own) {
        this.own = own;
    }

    void set(int x, int y, int z, BlockState state) {
        BlockPos pos = new BlockPos(x, y, z);
        if (state == null || state.isAir()) {
            cells.remove(pos);
            air.add(pos);
        } else {
            air.remove(pos);
            cells.put(pos, state);
        }
    }

    void set(int x, int y, int z, Block block) {
        set(x, y, z, block.defaultBlockState());
    }

    void remove(int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        cells.remove(pos);
        air.remove(pos);
    }

    void mark(int x, int y, int z) {
        marks.add(new BlockPos(x, y, z));
    }

    /** Draws one string per level, starting at height {@code y0}. */
    Plan draw(int y0, String... levels) {
        for (int i = 0; i < levels.length; i++) {
            int z = 0;
            for (String entry : levels[i].split("/", -1)) {
                int star = entry.indexOf('*');
                int repeat = 1;
                String row = entry;
                if (star > 0 && entry.substring(0, star).chars().allMatch(Character::isDigit)) {
                    repeat = Integer.parseInt(entry.substring(0, star));
                    row = entry.substring(star + 1);
                }
                for (int r = 0; r < repeat; r++, z++) {
                    for (int x = 0; x < row.length(); x++) {
                        char c = row.charAt(x);
                        if (c == ' ') continue;
                        set(x, y0 + i, z, c == '.' ? null : state(c));
                    }
                }
            }
        }
        return this;
    }

    private BlockState state(char c) {
        BlockState s = own.get(c);
        if (s == null) s = SIGNS.get(c);
        if (s == null) throw new IllegalArgumentException("Unknown layout sign '" + c + "'");
        return s;
    }

    void add(Plan other, int dx, int dy, int dz) {
        other.air.forEach(p -> set(p.getX() + dx, p.getY() + dy, p.getZ() + dz, (BlockState) null));
        other.cells.forEach((p, s) -> set(p.getX() + dx, p.getY() + dy, p.getZ() + dz, s));
        other.marks.forEach(p -> marks.add(p.offset(dx, dy, dz)));
    }

    /** Turns the layout. {@code sx} and {@code sz} are its size before turning. */
    Plan turned(Rotation rot, int sx, int sz) {
        Plan p = new Plan(own);
        air.forEach(q -> p.air.add(turn(q, rot, sx, sz)));
        cells.forEach((q, s) -> p.cells.put(turn(q, rot, sx, sz), s.rotate(rot)));
        marks.forEach(q -> p.marks.add(turn(q, rot, sx, sz)));
        return p;
    }

    private static BlockPos turn(BlockPos q, Rotation rot, int sx, int sz) {
        return switch (rot) {
            case CLOCKWISE_90 -> new BlockPos(sz - 1 - q.getZ(), q.getY(), q.getX());
            case CLOCKWISE_180 -> new BlockPos(sx - 1 - q.getX(), q.getY(), sz - 1 - q.getZ());
            case COUNTERCLOCKWISE_90 -> new BlockPos(q.getZ(), q.getY(), sx - 1 - q.getX());
            default -> q;
        };
    }

    void column(int x, int z, int fromY, int toY) {
        for (int y = fromY; y <= toY; y++) set(x, y, z, hopper(Direction.DOWN));
    }

    /** Double chest facing the front, at x and x + 1. */
    void doubleChest(int x, int y, int z) {
        set(x, y, z, chest(Direction.SOUTH, ChestType.RIGHT));
        set(x + 1, y, z, chest(Direction.SOUTH, ChestType.LEFT));
    }

    /** Double chest in the front wall, with glass above it so that the lid can open. */
    void frontChest(int x, int y, int z) {
        doubleChest(x, y, z);
        set(x, y + 1, z, Blocks.GLASS);
        set(x + 1, y + 1, z, Blocks.GLASS);
    }

    private static int order(BlockState s) {
        if (s.getBlock() instanceof LiquidBlock) return 1;
        boolean late = !s.getFluidState().isEmpty() || s.getPistonPushReaction() == PushReaction.POPPED
                || s.getBlock() instanceof BaseRailBlock || s.getBlock() instanceof ObserverBlock;
        return late ? 2 : 0;
    }

    /** Hands everything to the builder in a safe order: solid blocks, fluids, then what hangs on something. */
    void emit(FarmBlueprint.Builder b) {
        List<BlockPos> sorted = new ArrayList<>(cells.keySet());
        sorted.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX));
        for (int turn = 0; turn < 3; turn++) {
            for (BlockPos pos : sorted) {
                BlockState s = cells.get(pos);
                if (order(s) != turn) continue;
                int pass = s.getBlock() instanceof BaseRailBlock ? FarmBlueprint.PASS_EXACT : turn == 0 ? 0 : 1;
                b.setPass(pos.getX(), pos.getY(), pos.getZ(), s, pass);
            }
        }
        b.mustBeAir(air);
    }

    // ---------------------------------------------------------------- states

    static BlockState hopper(Direction d) {
        return Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, d);
    }

    static BlockState facing(Block block, Direction d) {
        return block.defaultBlockState().setValue(BlockStateProperties.FACING, d);
    }

    static BlockState horizontal(Block block, Direction d) {
        return block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d);
    }

    static BlockState chest(Direction d, ChestType type) {
        return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, d).setValue(ChestBlock.TYPE, type);
    }

    static BlockState repeater(Direction input, int delay) {
        return horizontal(Blocks.REPEATER, input).setValue(RepeaterBlock.DELAY, delay);
    }

    static BlockState rail(boolean powered, RailShape shape) {
        return powered
                ? Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE, shape).setValue(PoweredRailBlock.POWERED, true)
                : Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, shape);
    }

    static BlockState farmland() {
        return Blocks.FARMLAND.defaultBlockState().setValue(BlockStateProperties.MOISTURE, 7);
    }

    /** Redstone dust as a cross. The placer then gives it its real connections; the default dot would power nothing beside it. */
    static BlockState dust(boolean northSouth, boolean eastWest) {
        RedstoneSide ns = northSouth ? RedstoneSide.SIDE : RedstoneSide.NONE;
        RedstoneSide ew = eastWest ? RedstoneSide.SIDE : RedstoneSide.NONE;
        return Blocks.REDSTONE_WIRE.defaultBlockState()
                .setValue(BlockStateProperties.NORTH_REDSTONE, ns).setValue(BlockStateProperties.SOUTH_REDSTONE, ns)
                .setValue(BlockStateProperties.EAST_REDSTONE, ew).setValue(BlockStateProperties.WEST_REDSTONE, ew);
    }

    /** Winding track for a hopper minecart below an n x n field, as measured in the farm tests. */
    static RailShape snake(int x, int z, int n) {
        boolean odd = z % 2 == 1;
        if (odd && x == n && z < n) return RailShape.SOUTH_WEST;
        if (!odd && x == n) return RailShape.NORTH_WEST;
        if (!odd && x == 1) return RailShape.SOUTH_EAST;
        if (odd && x == 1 && z > 1) return RailShape.NORTH_EAST;
        return RailShape.EAST_WEST;
    }

    private static Map<Character, BlockState> signs() {
        Map<Character, BlockState> k = new HashMap<>();
        k.put('S', Blocks.SMOOTH_STONE.defaultBlockState());
        k.put('G', Blocks.GLASS.defaultBlockState());
        k.put('*', Blocks.GLOWSTONE.defaultBlockState());
        k.put('M', Blocks.MUD.defaultBlockState());
        k.put('d', Blocks.DIRT.defaultBlockState());
        k.put('n', Blocks.SAND.defaultBlockState());
        k.put('z', Blocks.SOUL_SAND.defaultBlockState());
        k.put('J', Blocks.JUNGLE_LOG.defaultBlockState());
        k.put('w', Blocks.WATER.defaultBlockState());
        k.put('L', Blocks.LAVA.defaultBlockState());
        k.put('W', Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true).setValue(BlockStateProperties.WATERLOGGED, true));
        k.put('b', Blocks.BAMBOO.defaultBlockState());
        k.put('c', Blocks.SUGAR_CANE.defaultBlockState());
        k.put('k', Blocks.KELP.defaultBlockState());
        k.put('t', Blocks.CACTUS.defaultBlockState());
        k.put('N', Blocks.NETHER_WART.defaultBlockState());
        k.put('j', horizontal(Blocks.COCOA, Direction.SOUTH));
        k.put('l', horizontal(Blocks.COCOA, Direction.NORTH));
        k.put('C', chest(Direction.SOUTH, ChestType.SINGLE));
        k.put('r', dust(true, true));
        k.put('q', dust(false, true));
        k.put('i', dust(true, false));
        k.put('R', Blocks.REDSTONE_BLOCK.defaultBlockState());
        k.put('<', hopper(Direction.WEST));
        k.put('>', hopper(Direction.EAST));
        k.put('^', hopper(Direction.NORTH));
        k.put('v', hopper(Direction.SOUTH));
        k.put('H', hopper(Direction.DOWN));
        k.put('P', facing(Blocks.PISTON, Direction.DOWN));
        k.put('1', facing(Blocks.PISTON, Direction.SOUTH));
        k.put('2', facing(Blocks.PISTON, Direction.NORTH));
        k.put('9', facing(Blocks.PISTON, Direction.EAST));
        k.put('8', facing(Blocks.PISTON, Direction.WEST));
        k.put('3', facing(Blocks.STICKY_PISTON, Direction.EAST));
        k.put('4', facing(Blocks.STICKY_PISTON, Direction.WEST));
        k.put('o', facing(Blocks.OBSERVER, Direction.DOWN));
        k.put('f', facing(Blocks.OBSERVER, Direction.UP));
        k.put('s', facing(Blocks.OBSERVER, Direction.SOUTH));
        k.put('a', facing(Blocks.OBSERVER, Direction.NORTH));
        k.put('e', facing(Blocks.OBSERVER, Direction.EAST));
        k.put('u', facing(Blocks.OBSERVER, Direction.WEST));
        k.put('x', horizontal(Blocks.COMPARATOR, Direction.EAST));
        k.put('y', horizontal(Blocks.COMPARATOR, Direction.WEST));
        k.put('E', repeater(Direction.SOUTH, 4));
        k.put('A', repeater(Direction.SOUTH, 1));
        k.put('0', repeater(Direction.EAST, 4));
        k.put('B', Blocks.COPPER_BULB.waxed().unaffected().defaultBlockState());
        k.put('D', facing(Blocks.DISPENSER, Direction.DOWN));
        k.put('p', Blocks.DECORATED_POT.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        k.put('K', horizontal(Blocks.OAK_TRAPDOOR, Direction.SOUTH).setValue(BlockStateProperties.WATERLOGGED, true));
        k.put('g', horizontal(Blocks.OAK_FENCE_GATE, Direction.NORTH));
        k.put('F', Blocks.GLASS_PANE.defaultBlockState());
        return k;
    }
}
