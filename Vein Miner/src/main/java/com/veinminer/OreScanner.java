package com.veinminer;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds enabled ores around a position by scanning loaded chunk sections directly via
 * {@link FastSectionScanner} and a right-sized O(1) primitive block-ID lookup cache.
 */
public class OreScanner {
    // 0 = unknown, 1 = not ore / disabled, 2 = enabled ore
    private static byte[] ORE_CACHE = new byte[0];
    private static final Predicate<Block> ORE_BLOCK_PREDICATE = OreScanner::isOreBlock;

    private static final class OreCollector implements FastSectionScanner.MatchVisitor {
        int centerX, centerY, centerZ;
        long radiusSqr;
        int chunkBaseX, chunkBaseZ, sectionMinY;
        LongArrayList out;

        @Override
        public void accept(int lx, int ly, int lz, Block block) {
            int wx = this.chunkBaseX + lx;
            int wy = this.sectionMinY + ly;
            int wz = this.chunkBaseZ + lz;
            long dx = wx - this.centerX;
            long dy = wy - this.centerY;
            long dz = wz - this.centerZ;
            if (dx * dx + dy * dy + dz * dz <= this.radiusSqr) {
                this.out.add(BlockPos.asLong(wx, wy, wz));
            }
        }
    }

    private static final ThreadLocal<OreCollector> COLLECTOR = ThreadLocal.withInitial(OreCollector::new);

    public static void invalidateCache() {
        Arrays.fill(ORE_CACHE, (byte) 0);
    }

    static boolean isOre(BlockState state) {
        return isOreBlock(state.getBlock());
    }

    static boolean isOreBlock(Block block) {
        int id = BuiltInRegistries.BLOCK.getId(block);
        if (id < 0) return false;
        if (id >= ORE_CACHE.length) {
            int newSize = Math.max(BuiltInRegistries.BLOCK.size() + 256, id + 256);
            ORE_CACHE = Arrays.copyOf(ORE_CACHE, newSize);
        }
        byte cached = ORE_CACHE[id];
        if (cached != 0) {
            return cached == 2;
        }
        Identifier key = BuiltInRegistries.BLOCK.getKey(block);
        boolean ok = VeinMinerConfig.isOreName(key.getPath())
                && !VeinMinerConfig.get().isDisabledBlock(key.toString());
        ORE_CACHE[id] = (byte) (ok ? 2 : 1);
        return ok;
    }

    /**
     * Zero-allocation scan that appends packed {@code BlockPos.asLong} coordinates of enabled ores
     * within {@code radius} blocks of {@code (centerX, centerY, centerZ)} into {@code outPackedPositions}.
     */
    public static void collectOresInRadius(
            ServerLevel level,
            int centerX,
            int centerY,
            int centerZ,
            int radius,
            LongArrayList outPackedPositions
    ) {
        outPackedPositions.clear();
        long radiusSqr = (long) radius * radius;

        int minX = centerX - radius;
        int maxX = centerX + radius;
        int minY = Math.max(level.getMinY(), centerY - radius);
        int maxY = Math.min(level.getMaxY() - 1, centerY + radius);
        int minZ = centerZ - radius;
        int maxZ = centerZ + radius;
        if (minY > maxY) return;

        int levelMinY = level.getMinY();
        int minSecIdx = Math.max(0, (minY - levelMinY) >> 4);
        int maxSecIdx = Math.min(level.getSectionsCount() - 1, (maxY - levelMinY) >> 4);

        OreCollector collector = COLLECTOR.get();
        collector.centerX = centerX;
        collector.centerY = centerY;
        collector.centerZ = centerZ;
        collector.radiusSqr = radiusSqr;
        collector.out = outPackedPositions;

        try {
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                int chunkBaseX = cx << 4;
                int minLX = Math.max(0, minX - chunkBaseX);
                int maxLX = Math.min(15, maxX - chunkBaseX);
                collector.chunkBaseX = chunkBaseX;

                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;

                    int chunkBaseZ = cz << 4;
                    int minLZ = Math.max(0, minZ - chunkBaseZ);
                    int maxLZ = Math.min(15, maxZ - chunkBaseZ);
                    collector.chunkBaseZ = chunkBaseZ;

                    LevelChunkSection[] sections = chunk.getSections();
                    int endSec = Math.min(maxSecIdx, sections.length - 1);

                    for (int s = minSecIdx; s <= endSec; s++) {
                        LevelChunkSection section = sections[s];
                        if (section == null || section.hasOnlyAir()) continue;

                        int sectionMinY = levelMinY + (s << 4);
                        int loY = Math.max(0, minY - sectionMinY);
                        int hiY = Math.min(15, maxY - sectionMinY);
                        int countY = hiY - loY + 1;
                        int yMask = countY >= 16 ? 0xFFFF : (((1 << countY) - 1) << loY);
                        collector.sectionMinY = sectionMinY;

                        FastSectionScanner.scanSection(
                                section,
                                yMask,
                                minLX, maxLX, minLZ, maxLZ,
                                ORE_BLOCK_PREDICATE,
                                null,
                                collector
                        );
                    }
                }
            }
        } finally {
            collector.out = null;
        }
    }

    public static List<BlockPos> getOresInRadius(ServerLevel level, BlockPos center, int radius) {
        LongArrayList packed = new LongArrayList(32);
        collectOresInRadius(level, center.getX(), center.getY(), center.getZ(), radius, packed);
        List<BlockPos> result = new ArrayList<>(packed.size());
        for (int i = 0; i < packed.size(); i++) {
            result.add(BlockPos.of(packed.getLong(i)));
        }
        return result;
    }
}
