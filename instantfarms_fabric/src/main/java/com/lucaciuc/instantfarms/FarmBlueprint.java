package com.lucaciuc.instantfarms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable data-driven blueprint for one instant farm by lucaciuc.
 * <p>
 * Automatically computes an exact 1:1 survival Bill of Materials directly from every placed block,
 * container fill, and starter-entity equivalent—zero drift between UI cost and built structure.
 * Local coordinates satisfy {@code 0 <= x < sizeX}, {@code 0 <= y < sizeY}, {@code 0 <= z < sizeZ},
 * with local {@code +Z} ({@link Direction#SOUTH}) being the front side facing the player.
 */
public final class FarmBlueprint {
    public enum Category {
        CROP("Crop", 0xFF45E89B),
        RESOURCE("Res", 0xFF38E4FF),
        ANIMAL("Mob", 0xFFFFCC33),
        UTILITY("Util", 0xFF7B9CFF);

        public final String shortLabel;
        public final int color;

        Category(String shortLabel, int color) {
            this.shortLabel = shortLabel;
            this.color = color;
        }
    }

    public record BlockEntry(int x, int y, int z, BlockState state, int pass) {
    }

    /** {@code slot}: put it exactly there, or -1 for the first free slot. */
    public record ContainerFill(int x, int y, int z, Item item, int count, int slot) {
    }

    /** Extra steps for a mob after it was created, for example filling its inventory. */
    @FunctionalInterface
    public interface EntitySetup {
        void apply(ServerLevel level, Entity entity);
    }

    /** Which monsters the mod spawns in this farm. */
    public enum Spawns {
        MONSTERS, CREEPER, SKELETON
    }

    public record EntitySpawn(double x, double y, double z, EntityType<?> type, String customName, boolean persistent, EntitySetup setup) {
    }

    /** Placed last and exactly as saved, without the block adjusting itself (rails would change their shape). */
    public static final int PASS_EXACT = 2;

    public final String id;
    public final String displayName;
    public final Category category;
    public final String subtitle;
    public final String entitySummary;
    public final int accentColor;
    public final int sizeX;
    public final int sizeY;
    public final int sizeZ;
    public final List<BlockEntry> blocks;
    public final List<ContainerFill> fills;
    public final List<EntitySpawn> entities;
    public final Map<Item, Integer> bom;
    public final int totalBlockCount;
    /** The solid blocks of the layout, without plants, fluids and attachments. */
    public final List<BlockEntry> solid;
    /** Id of the compact farm this Mega farm is made of, or null. */
    public final String megaOf;
    /** Inner spots that must stay empty, or the farm cannot work. */
    public final List<BlockPos> air;
    public final Spawns spawns;
    public final List<BlockPos> spawnSpots;
    public final List<BlockPos> mineSpots;
    /** Barrel with the wheat for the cows. */
    public final BlockPos feeder;
    public final Item replantItem;
    /** Chest that the replanting dispensers take from. */
    public final BlockPos replantStore;
    /** Lowest level at which a full block beside an iron farm lets golems spawn outside it, or -1. */
    public final int golemGround;

    private FarmBlueprint(
            String id,
            String displayName,
            Category category,
            String subtitle,
            String entitySummary,
            int accentColor,
            int sizeX,
            int sizeY,
            int sizeZ,
            List<BlockEntry> blocks,
            List<ContainerFill> fills,
            List<EntitySpawn> entities,
            Map<Item, Integer> bom,
            Builder extra
    ) {
        this.id = id;
        this.displayName = displayName;
        this.category = category;
        this.subtitle = subtitle;
        this.entitySummary = entitySummary;
        this.accentColor = accentColor;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.blocks = List.copyOf(blocks);
        this.fills = List.copyOf(fills);
        this.entities = List.copyOf(entities);
        this.bom = Collections.unmodifiableMap(new LinkedHashMap<>(bom));
        this.totalBlockCount = blocks.size();
        this.solid = this.blocks.stream().filter(e -> e.pass() == 0).toList();
        this.megaOf = extra.megaOf;
        this.air = List.copyOf(extra.air);
        this.spawns = extra.spawns;
        this.spawnSpots = List.copyOf(extra.spawnSpots);
        this.mineSpots = List.copyOf(extra.mineSpots);
        this.feeder = extra.feeder;
        this.replantItem = extra.replantItem;
        this.replantStore = extra.replantStore;
        this.golemGround = extra.golemGround;
    }

    /** What the Farm Crafter asks for: every single block for a compact farm, five compact kits for a Mega farm. */
    public Map<Item, Integer> cost() {
        if (megaOf == null) return bom;
        Map<Item, Integer> cost = new LinkedHashMap<>();
        cost.put(InstantFarmsBlocks.getKitItem(megaOf), PlantFarms.MEGA_LAYERS);
        cost.put(Items.CHEST, 2);
        cost.put(Items.HOPPER, 2);
        return cost;
    }

    /** Maps local front (+Z / SOUTH) to {@code frontFacing} using exact Minecraft Rotation math. */
    public static Rotation rotationForFront(Direction frontFacing) {
        if (frontFacing == null) return Rotation.NONE;
        return switch (frontFacing) {
            case WEST -> Rotation.CLOCKWISE_90;
            case NORTH -> Rotation.CLOCKWISE_180;
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    public BlockPos transformPos(BlockPos origin, int lx, int ly, int lz, Direction frontFacing) {
        return switch (frontFacing) {
            case WEST -> origin.offset((sizeZ - 1) - lz, ly, lx);
            case NORTH -> origin.offset((sizeX - 1) - lx, ly, (sizeZ - 1) - lz);
            case EAST -> origin.offset(lz, ly, (sizeX - 1) - lx);
            default -> origin.offset(lx, ly, lz);
        };
    }

    public double[] transformEntityPos(BlockPos origin, double lx, double ly, double lz, Direction frontFacing) {
        return switch (frontFacing) {
            case WEST -> new double[]{origin.getX() + (sizeZ - lz), origin.getY() + ly, origin.getZ() + lx};
            case NORTH -> new double[]{origin.getX() + (sizeX - lx), origin.getY() + ly, origin.getZ() + (sizeZ - lz)};
            case EAST -> new double[]{origin.getX() + lz, origin.getY() + ly, origin.getZ() + (sizeX - lx)};
            default -> new double[]{origin.getX() + lx, origin.getY() + ly, origin.getZ() + lz};
        };
    }

    public int rotatedSizeX(Direction frontFacing) {
        return (frontFacing == Direction.EAST || frontFacing == Direction.WEST) ? sizeZ : sizeX;
    }

    public int rotatedSizeZ(Direction frontFacing) {
        return (frontFacing == Direction.EAST || frontFacing == Direction.WEST) ? sizeX : sizeZ;
    }

    public static BlockState rotateState(BlockState state, Direction frontFacing) {
        Rotation rot = rotationForFront(frontFacing);
        return rot == Rotation.NONE ? state : state.rotate(rot);
    }

    public static Item canonicalItemFor(BlockState state) {
        if (state == null || state.isAir()) return Items.AIR;
        Block b = state.getBlock();
        // Skip duplicate halves of multi-block items
        if (b instanceof BedBlock && state.hasProperty(BlockStateProperties.BED_PART)
                && state.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD) {
            return Items.AIR;
        }
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return Items.AIR;
        }
        if (b == Blocks.WATER) return Items.WATER_BUCKET;
        if (b == Blocks.LAVA) return Items.LAVA_BUCKET;
        if (b == Blocks.FARMLAND) return Items.DIRT;
        if (b == Blocks.WALL_TORCH || b == Blocks.TORCH) return Items.TORCH;
        if (b == Blocks.REDSTONE_WALL_TORCH || b == Blocks.REDSTONE_TORCH) return Items.REDSTONE_TORCH;
        if (b == Blocks.REDSTONE_WIRE) return Items.REDSTONE;
        if (b == Blocks.WHEAT) return Items.WHEAT_SEEDS;
        if (b == Blocks.PUMPKIN_STEM) return Items.PUMPKIN_SEEDS;
        if (b == Blocks.MELON_STEM) return Items.MELON_SEEDS;
        if (b == Blocks.KELP || b == Blocks.KELP_PLANT) return Items.KELP;
        if (b == Blocks.SWEET_BERRY_BUSH) return Items.SWEET_BERRIES;
        if (b == Blocks.CAVE_VINES || b == Blocks.CAVE_VINES_PLANT) return Items.GLOW_BERRIES;
        if (b == Blocks.COCOA) return Items.COCOA_BEANS;
        if (b == Blocks.NETHER_WART) return Items.NETHER_WART;
        if (b == Blocks.SUGAR_CANE) return Items.SUGAR_CANE;
        if (b == Blocks.BAMBOO) return Items.BAMBOO;
        if (b == Blocks.POINTED_DRIPSTONE) return Items.POINTED_DRIPSTONE;
        if (b == Blocks.LAVA_CAULDRON || b == Blocks.WATER_CAULDRON || b == Blocks.CAULDRON) return Items.CAULDRON;
        if (b == Blocks.GRASS_BLOCK) return Items.GRASS_BLOCK;
        if (b == Blocks.DIRT_PATH) return Items.DIRT;
        Item asItem = b.asItem();
        return asItem == Items.AIR ? Items.AIR : asItem;
    }

    public static final class Builder {
        private final String id;
        private final String displayName;
        private final Category category;
        private final String subtitle;
        private String entitySummary = "";
        private String megaOf;
        private final List<BlockPos> air = new ArrayList<>();
        private Spawns spawns;
        private List<BlockPos> spawnSpots = List.of();
        private List<BlockPos> mineSpots = List.of();
        private BlockPos feeder;
        private Item replantItem;
        private BlockPos replantStore;
        private int golemGround = -1;
        private final int accentColor;
        private final int sizeX;
        private final int sizeY;
        private final int sizeZ;

        private final Map<Long, BlockEntry> blockMap = new LinkedHashMap<>();
        private final List<ContainerFill> fills = new ArrayList<>();
        private final List<EntitySpawn> entities = new ArrayList<>();
        private final Map<Item, Integer> extraCosts = new LinkedHashMap<>();

        public Builder(String id, String displayName, Category category, String subtitle, int accentColor, int sizeX, int sizeY, int sizeZ) {
            this.id = id;
            this.displayName = displayName;
            this.category = category;
            this.subtitle = subtitle;
            this.accentColor = accentColor;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
        }

        private static long pack(int x, int y, int z) {
            return (((long) (x & 0xFF)) << 16) | (((long) (y & 0xFF)) << 8) | (long) (z & 0xFF);
        }

        public Builder mustBeAir(Collection<BlockPos> spots) {
            for (BlockPos p : spots) {
                if (p.getX() >= 0 && p.getX() < sizeX && p.getY() >= 0 && p.getY() < sizeY && p.getZ() >= 0 && p.getZ() < sizeZ) air.add(p);
            }
            return this;
        }

        public Builder spawner(Spawns kind, List<BlockPos> spots) {
            this.spawns = kind;
            this.spawnSpots = spots;
            return this;
        }

        public Builder mining(List<BlockPos> spots) {
            this.mineSpots = spots;
            return this;
        }

        public Builder feeder(BlockPos barrel) {
            this.feeder = barrel;
            return this;
        }

        public Builder replant(Item item, BlockPos chest) {
            this.replantItem = item;
            this.replantStore = chest;
            return this;
        }

        public Builder golemGround(int level) {
            this.golemGround = level;
            return this;
        }

        public Builder megaOf(String compactId) {
            this.megaOf = compactId;
            return this;
        }

        public Builder entitySummary(String summary) {
            this.entitySummary = summary;
            return this;
        }

        public Builder set(int x, int y, int z, BlockState state) {
            return setPass(x, y, z, state, 0);
        }

        public Builder set(int x, int y, int z, Block block) {
            return setPass(x, y, z, block.defaultBlockState(), 0);
        }

        public Builder setPass1(int x, int y, int z, BlockState state) {
            return setPass(x, y, z, state, 1);
        }

        public Builder setPass1(int x, int y, int z, Block block) {
            return setPass(x, y, z, block.defaultBlockState(), 1);
        }

        public Builder clear(int x, int y, int z) {
            blockMap.remove(pack(x, y, z));
            return this;
        }

        public Builder setPass(int x, int y, int z, BlockState state, int pass) {
            if (x < 0 || x >= sizeX || y < 0 || y >= sizeY || z < 0 || z >= sizeZ) {
                throw new IllegalArgumentException(id + ": out of bounds (" + x + "," + y + "," + z + ")");
            }
            if (state == null || state.isAir()) {
                blockMap.remove(pack(x, y, z));
            } else {
                blockMap.put(pack(x, y, z), new BlockEntry(x, y, z, state, pass));
            }
            return this;
        }

        public Builder fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state, int pass) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        setPass(x, y, z, state, pass);
                    }
                }
            }
            return this;
        }

        public Builder fill(int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
            return fill(x0, y0, z0, x1, y1, z1, block.defaultBlockState(), 0);
        }

        public Builder clearBox(int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        blockMap.remove(pack(x, y, z));
                    }
                }
            }
            return this;
        }

        public Builder walls(int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
            BlockState s = block.defaultBlockState();
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        if (x == x0 || x == x1 || z == z0 || z == z1) {
                            setPass(x, y, z, s, 0);
                        }
                    }
                }
            }
            return this;
        }

        public Builder fillContainer(int x, int y, int z, Item item, int count) {
            if (item != null && item != Items.AIR && count > 0) {
                fills.add(new ContainerFill(x, y, z, item, count, -1));
            }
            return this;
        }

        public Builder fillSlot(int x, int y, int z, int slot, Item item, int count) {
            fills.add(new ContainerFill(x, y, z, item, count, slot));
            return this;
        }

        public Builder spawnEntity(double x, double y, double z, EntityType<?> type, String customName, boolean persistent) {
            entities.add(new EntitySpawn(x, y, z, type, customName, persistent, null));
            return this;
        }

        public Builder spawnFarmer(double x, double y, double z, Item seed) {
            // Seeds in one slot, junk in the rest: he can replant but not pick up the harvest, so the cart gets it.
            spawn(x, y, z, EntityTypes.VILLAGER, (level, entity) -> {
                SimpleContainer bag = ((Villager) entity).getInventory();
                bag.setItem(0, new ItemStack(seed, 64));
                for (int i = 1; i < bag.getContainerSize(); i++) bag.setItem(i, new ItemStack(Items.STICK));
            });
            addCost(seed, 64);
            return addCost(Items.STICK, 7);
        }

        public Builder spawn(double x, double y, double z, EntityType<?> type, EntitySetup setup) {
            entities.add(new EntitySpawn(x, y, z, type, null, true, setup));
            return this;
        }

        public Builder addCost(Item item, int count) {
            if (item != null && item != Items.AIR && count > 0) {
                extraCosts.merge(item, count, Integer::sum);
            }
            return this;
        }

        public FarmBlueprint build() {
            List<BlockEntry> entries = new ArrayList<>(blockMap.values());
            Map<Item, Integer> bom = new LinkedHashMap<>();
            int waterCount = 0;

            for (BlockEntry e : entries) {
                Item item = canonicalItemFor(e.state);
                if (item == Items.AIR) continue;
                if (item == Items.WATER_BUCKET) {
                    waterCount++;
                    continue;
                }
                bom.merge(item, 1, Integer::sum);
            }
            // Exact survival fairness: 2+ water blocks can be made infinitely from 2 Water Buckets.
            if (waterCount > 0) {
                bom.merge(Items.WATER_BUCKET, Math.min(2, waterCount), Integer::sum);
            }
            for (ContainerFill f : fills) {
                bom.merge(f.item, f.count, Integer::sum);
            }
            for (Map.Entry<Item, Integer> ex : extraCosts.entrySet()) {
                bom.merge(ex.getKey(), ex.getValue(), Integer::sum);
            }

            return new FarmBlueprint(id, displayName, category, subtitle, entitySummary, accentColor,
                    sizeX, sizeY, sizeZ, entries, fills, entities, bom, this);
        }
    }
}
