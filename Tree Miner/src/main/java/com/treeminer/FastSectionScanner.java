package com.treeminer;

import com.treeminer.PalettedContainerAccess.SectionDataRef;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * High-speed read-only chunk-section engine for Tree Miner:
 * <ul>
 *   <li>Borrow-free 4..16-bit SWAR scanner for Phase 3 foreign-log detection (64 blocks per branch).</li>
 *   <li>{@link SectionTrunkLookup}: 8-slot direct-mapped section cache with same-section interior hoisting
 *       for trunk BFS (with optional bridge block support such as Pale Oak {@code creaking_heart}).</li>
 *   <li>{@link SectionCanopyLookup}: 8-slot per-palette-entry classifier resolving natural leaves,
 *       persistent leaves, azalea leaves, foreign logs, and Nether shroomlights ONCE per chunk section
 *       instead of calling {@code getBlockState} + {@code hasProperty(PERSISTENT)} per neighbor.</li>
 * </ul>
 */
public final class FastSectionScanner {
    private static final int SECTION_VOLUME = 4096;

    // Precomputed borrow-free SWAR lane bitmasks for bit widths 4..16
    private static final long[] SWAR_LOW_BITS = new long[17];
    private static final long[] SWAR_HIGH_BITS = new long[17];
    private static final long[] SWAR_NON_HIGH_BITS = new long[17];
    private static final byte[][] SWAR_BIT_TO_LANE = new byte[17][64];
    // Exact Barrett multipliers for floor(idx / d) = (idx * DIV_MAGIC_MUL[d]) >>> 18 for idx in [0..4095], d in [1..64]
    private static final int[] DIV_MAGIC_MUL = new int[65];

    static {
        for (int bits = 4; bits <= 16; bits++) {
            int valuesPerLong = 64 / bits;
            long low = 0L;
            long high = 0L;
            long nonHigh = 0L;
            long laneNonHigh = (1L << (bits - 1)) - 1L;
            for (int lane = 0; lane < valuesPerLong; lane++) {
                int shift = lane * bits;
                int highBit = shift + bits - 1;
                low |= (1L << shift);
                high |= (1L << highBit);
                nonHigh |= (laneNonHigh << shift);
                SWAR_BIT_TO_LANE[bits][highBit] = (byte) lane;
            }
            SWAR_LOW_BITS[bits] = low;
            SWAR_HIGH_BITS[bits] = high;
            SWAR_NON_HIGH_BITS[bits] = nonHigh;
        }
        for (int d = 1; d <= 64; d++) {
            DIV_MAGIC_MUL[d] = ((d & (d - 1)) == 0) ? ((1 << 18) / d) : ((1 << 18) / d + 1);
        }
    }

    private static final ThreadLocal<SectionDataRef<BlockState>> DATA_REF =
            ThreadLocal.withInitial(SectionDataRef::new);
    private static final ThreadLocal<boolean[]> PALETTE_BOOL_TABLE =
            ThreadLocal.withInitial(() -> new boolean[256]);

    private FastSectionScanner() {
    }

    @FunctionalInterface
    public interface PosVisitor {
        void accept(int localX, int localY, int localZ);
    }

    @SuppressWarnings("unchecked")
    private static void readSectionData(PalettedContainer<BlockState> container, SectionDataRef<BlockState> ref) {
        ((PalettedContainerAccess<BlockState>) (Object) container).treeminer$readData(ref);
    }

    /**
     * Scans all blocks in {@code section} matching {@code blockMatcher} within the given local box.
     * Used by Phase 3 foreign-log detection over {@code ourLeafBBox +- 6}.
     */
    public static void scanSection(
            LevelChunkSection section,
            int minLX,
            int maxLX,
            int minLY,
            int maxLY,
            int minLZ,
            int maxLZ,
            Predicate<Block> blockMatcher,
            PosVisitor visitor
    ) {
        if (section == null || section.hasOnlyAir() || minLY > maxLY || minLX > maxLX || minLZ > maxLZ) {
            return;
        }

        SectionDataRef<BlockState> ref = DATA_REF.get();
        readSectionData(section.getStates(), ref);
        Palette<BlockState> palette = ref.palette;
        BitStorage storage = ref.storage;

        boolean fullXZ = (minLX == 0 && maxLX == 15 && minLZ == 0 && maxLZ == 15);

        if (storage instanceof ZeroBitStorage) {
            BlockState onlyState = palette.valueFor(0);
            if (onlyState == null || !blockMatcher.test(onlyState.getBlock())) return;
            for (int ly = minLY; ly <= maxLY; ly++) {
                for (int lz = minLZ; lz <= maxLZ; lz++) {
                    for (int lx = minLX; lx <= maxLX; lx++) {
                        visitor.accept(lx, ly, lz);
                    }
                }
            }
            return;
        }

        if (!(storage instanceof SimpleBitStorage) || palette instanceof GlobalPalette) {
            scanFallback(section, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, blockMatcher, visitor);
            return;
        }

        long[] raw = storage.getRaw();
        int bits = storage.getBits();
        if (bits < 1 || bits > 16 || raw.length == 0) {
            scanFallback(section, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, blockMatcher, visitor);
            return;
        }

        int paletteSize = palette.getSize();
        int matchCount = 0;
        int id0 = -1, id1 = -1, id2 = -1, id3 = -1;
        int maxMatchId = -1;
        long lowMatchMask = 0L;
        boolean[] matchTable = null;

        for (int id = 0; id < paletteSize; id++) {
            BlockState state = palette.valueFor(id);
            if (state != null && blockMatcher.test(state.getBlock())) {
                switch (matchCount) {
                    case 0 -> id0 = id;
                    case 1 -> id1 = id;
                    case 2 -> id2 = id;
                    case 3 -> id3 = id;
                    case 4 -> {
                        matchTable = ensureBoolTable(paletteSize);
                        Arrays.fill(matchTable, 0, paletteSize, false);
                        matchTable[id0] = true;
                        matchTable[id1] = true;
                        matchTable[id2] = true;
                        matchTable[id3] = true;
                        matchTable[id] = true;
                    }
                    default -> matchTable[id] = true;
                }
                matchCount++;
                maxMatchId = id;
                if (id < 64) {
                    lowMatchMask |= (1L << id);
                }
            }
        }

        if (matchCount == 0) {
            return;
        }

        // Fast Path 1: Single matching palette ID with 4x-unrolled exact SWAR
        if (matchCount == 1 && bits >= 4 && id0 < (1 << bits)) {
            scanSingleIdSwar(raw, bits, id0, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            return;
        }

        // Fast Path 2: 2..4 matching palette IDs (common for multi-axis logs in one section) with multi-ID SWAR
        if (matchCount <= 4 && bits >= 4 && maxMatchId < (1 << bits)) {
            if (bits == 4) {
                scanMultiSwar4Bit(raw, matchCount, id0, id1, id2, id3, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            } else {
                scanMultiSwarGeneral(raw, bits, matchCount, id0, id1, id2, id3, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            }
            return;
        }

        if (matchTable == null) {
            matchTable = ensureBoolTable(paletteSize);
            Arrays.fill(matchTable, 0, paletteSize, false);
            matchTable[id0] = true;
            if (matchCount >= 2) matchTable[id1] = true;
            if (matchCount >= 3) matchTable[id2] = true;
            if (matchCount >= 4) matchTable[id3] = true;
        }

        if (bits == 4) {
            scanMulti4Bit(raw, lowMatchMask, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            return;
        }
        scanMultiGeneral(raw, bits, paletteSize, lowMatchMask, matchTable, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
    }

    private static boolean[] ensureBoolTable(int paletteSize) {
        boolean[] table = PALETTE_BOOL_TABLE.get();
        if (table.length < paletteSize) {
            table = new boolean[paletteSize];
            PALETTE_BOOL_TABLE.set(table);
        }
        return table;
    }

    private static void emit4BitRowFullX(long matchBits, int rowIdx, PosVisitor visitor) {
        int ly = rowIdx >>> 4;
        int lz = rowIdx & 15;
        while (matchBits != 0L) {
            int lx = Long.numberOfTrailingZeros(matchBits) >>> 2;
            matchBits &= (matchBits - 1L);
            visitor.accept(lx, ly, lz);
        }
    }

    private static void scanSingleIdSwar(
            long[] raw, int bits, int targetId,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ, boolean fullXZ,
            PosVisitor visitor
    ) {
        int valuesPerLong = 64 / bits;
        long lowBits = SWAR_LOW_BITS[bits];
        long highBits = SWAR_HIGH_BITS[bits];
        long nonHighBits = SWAR_NON_HIGH_BITS[bits];
        long broadcast = lowBits * (long) targetId;

        if (bits == 4) {
            if (fullXZ) {
                int startRow = minLY << 4;
                int endRow = (maxLY << 4) | 15;
                for (int r = startRow; r <= endRow; r += 4) {
                    long x0 = raw[r] ^ broadcast;
                    long x1 = raw[r + 1] ^ broadcast;
                    long x2 = raw[r + 2] ^ broadcast;
                    long x3 = raw[r + 3] ^ broadcast;
                    long m0 = ~(((x0 & nonHighBits) + nonHighBits) | x0) & highBits;
                    long m1 = ~(((x1 & nonHighBits) + nonHighBits) | x1) & highBits;
                    long m2 = ~(((x2 & nonHighBits) + nonHighBits) | x2) & highBits;
                    long m3 = ~(((x3 & nonHighBits) + nonHighBits) | x3) & highBits;
                    if ((m0 | m1 | m2 | m3) == 0L) continue;
                    if (m0 != 0L) emit4BitRowFullX(m0, r, visitor);
                    if (m1 != 0L) emit4BitRowFullX(m1, r + 1, visitor);
                    if (m2 != 0L) emit4BitRowFullX(m2, r + 2, visitor);
                    if (m3 != 0L) emit4BitRowFullX(m3, r + 3, visitor);
                }
                return;
            }
            for (int ly = minLY; ly <= maxLY; ly++) {
                int rowBase = ly << 4;
                for (int lz = minLZ; lz <= maxLZ; lz++) {
                    long xor = raw[rowBase | lz] ^ broadcast;
                    long matchBits = ~(((xor & nonHighBits) + nonHighBits) | xor) & highBits;
                    while (matchBits != 0L) {
                        int lx = Long.numberOfTrailingZeros(matchBits) >>> 2;
                        matchBits &= (matchBits - 1L);
                        if (lx >= minLX && lx <= maxLX) {
                            visitor.accept(lx, ly, lz);
                        }
                    }
                }
            }
            return;
        }

        int minIdx = minLY << 8;
        int maxIdx = ((maxLY + 1) << 8) - 1;
        int startWord = minIdx / valuesPerLong;
        int endWord = Math.min(raw.length - 1, maxIdx / valuesPerLong);
        byte[] bitToLane = SWAR_BIT_TO_LANE[bits];

        int wordIdx = startWord;
        int unrollLimit = endWord - 3;
        for (; wordIdx <= unrollLimit; wordIdx += 4) {
            long x0 = raw[wordIdx] ^ broadcast;
            long x1 = raw[wordIdx + 1] ^ broadcast;
            long x2 = raw[wordIdx + 2] ^ broadcast;
            long x3 = raw[wordIdx + 3] ^ broadcast;
            long m0 = ~(((x0 & nonHighBits) + nonHighBits) | x0) & highBits;
            long m1 = ~(((x1 & nonHighBits) + nonHighBits) | x1) & highBits;
            long m2 = ~(((x2 & nonHighBits) + nonHighBits) | x2) & highBits;
            long m3 = ~(((x3 & nonHighBits) + nonHighBits) | x3) & highBits;
            if ((m0 | m1 | m2 | m3) == 0L) continue;
            if (m0 != 0L) emitGeneralWord(m0, wordIdx, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            if (m1 != 0L) emitGeneralWord(m1, wordIdx + 1, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            if (m2 != 0L) emitGeneralWord(m2, wordIdx + 2, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            if (m3 != 0L) emitGeneralWord(m3, wordIdx + 3, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
        }
        for (; wordIdx <= endWord; wordIdx++) {
            long xor = raw[wordIdx] ^ broadcast;
            long matchBits = ~(((xor & nonHighBits) + nonHighBits) | xor) & highBits;
            if (matchBits != 0L) {
                emitGeneralWord(matchBits, wordIdx, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            }
        }
    }

    private static void emitGeneralWord(
            long matchBits, int wordIdx, int valuesPerLong, byte[] bitToLane,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ, boolean fullXZ,
            PosVisitor visitor
    ) {
        int baseIdx = wordIdx * valuesPerLong;
        while (matchBits != 0L) {
            int tz = Long.numberOfTrailingZeros(matchBits);
            matchBits &= (matchBits - 1L);
            int idx = baseIdx + bitToLane[tz];
            if (idx >= SECTION_VOLUME) break;
            int ly = idx >>> 8;
            if (ly >= minLY && ly <= maxLY) {
                int lz = (idx >>> 4) & 15;
                int lx = idx & 15;
                if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                    visitor.accept(lx, ly, lz);
                }
            }
        }
    }

    private static void scanMultiSwar4Bit(
            long[] raw, int matchCount, int id0, int id1, int id2, int id3,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ, boolean fullXZ,
            PosVisitor visitor
    ) {
        long lowBits = SWAR_LOW_BITS[4];
        long highBits = SWAR_HIGH_BITS[4];
        long nonHighBits = SWAR_NON_HIGH_BITS[4];
        long b0 = lowBits * (long) id0;
        long b1 = lowBits * (long) id1;

        if (matchCount == 2) {
            if (fullXZ) {
                int startRow = minLY << 4;
                int endRow = (maxLY << 4) | 15;
                for (int r = startRow; r <= endRow; r += 4) {
                    long w0 = raw[r], w1 = raw[r + 1], w2 = raw[r + 2], w3 = raw[r + 3];
                    long a0 = w0 ^ b0, c0 = w0 ^ b1;
                    long a1 = w1 ^ b0, c1 = w1 ^ b1;
                    long a2 = w2 ^ b0, c2 = w2 ^ b1;
                    long a3 = w3 ^ b0, c3 = w3 ^ b1;
                    long m0 = (~(((a0 & nonHighBits) + nonHighBits) | a0) | ~(((c0 & nonHighBits) + nonHighBits) | c0)) & highBits;
                    long m1 = (~(((a1 & nonHighBits) + nonHighBits) | a1) | ~(((c1 & nonHighBits) + nonHighBits) | c1)) & highBits;
                    long m2 = (~(((a2 & nonHighBits) + nonHighBits) | a2) | ~(((c2 & nonHighBits) + nonHighBits) | c2)) & highBits;
                    long m3 = (~(((a3 & nonHighBits) + nonHighBits) | a3) | ~(((c3 & nonHighBits) + nonHighBits) | c3)) & highBits;
                    if ((m0 | m1 | m2 | m3) == 0L) continue;
                    if (m0 != 0L) emit4BitRowFullX(m0, r, visitor);
                    if (m1 != 0L) emit4BitRowFullX(m1, r + 1, visitor);
                    if (m2 != 0L) emit4BitRowFullX(m2, r + 2, visitor);
                    if (m3 != 0L) emit4BitRowFullX(m3, r + 3, visitor);
                }
                return;
            }
            for (int ly = minLY; ly <= maxLY; ly++) {
                int rowBase = ly << 4;
                for (int lz = minLZ; lz <= maxLZ; lz++) {
                    long w = raw[rowBase | lz];
                    long x0 = w ^ b0, x1 = w ^ b1;
                    long matchBits = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                            | ~(((x1 & nonHighBits) + nonHighBits) | x1)) & highBits;
                    while (matchBits != 0L) {
                        int lx = Long.numberOfTrailingZeros(matchBits) >>> 2;
                        matchBits &= (matchBits - 1L);
                        if (lx >= minLX && lx <= maxLX) {
                            visitor.accept(lx, ly, lz);
                        }
                    }
                }
            }
            return;
        }

        long b2 = lowBits * (long) id2;
        long b3 = matchCount == 4 ? lowBits * (long) id3 : b0;
        if (fullXZ) {
            int startRow = minLY << 4;
            int endRow = (maxLY << 4) | 15;
            for (int r = startRow; r <= endRow; r += 2) {
                long w0 = raw[r], w1 = raw[r + 1];
                long x00 = w0 ^ b0, x01 = w0 ^ b1, x02 = w0 ^ b2, x03 = w0 ^ b3;
                long x10 = w1 ^ b0, x11 = w1 ^ b1, x12 = w1 ^ b2, x13 = w1 ^ b3;
                long m0 = (~(((x00 & nonHighBits) + nonHighBits) | x00)
                        | ~(((x01 & nonHighBits) + nonHighBits) | x01)
                        | ~(((x02 & nonHighBits) + nonHighBits) | x02)
                        | ~(((x03 & nonHighBits) + nonHighBits) | x03)) & highBits;
                long m1 = (~(((x10 & nonHighBits) + nonHighBits) | x10)
                        | ~(((x11 & nonHighBits) + nonHighBits) | x11)
                        | ~(((x12 & nonHighBits) + nonHighBits) | x12)
                        | ~(((x13 & nonHighBits) + nonHighBits) | x13)) & highBits;
                if ((m0 | m1) == 0L) continue;
                if (m0 != 0L) emit4BitRowFullX(m0, r, visitor);
                if (m1 != 0L) emit4BitRowFullX(m1, r + 1, visitor);
            }
            return;
        }
        for (int ly = minLY; ly <= maxLY; ly++) {
            int rowBase = ly << 4;
            for (int lz = minLZ; lz <= maxLZ; lz++) {
                long w = raw[rowBase | lz];
                long x0 = w ^ b0, x1 = w ^ b1, x2 = w ^ b2, x3 = w ^ b3;
                long matchBits = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                        | ~(((x1 & nonHighBits) + nonHighBits) | x1)
                        | ~(((x2 & nonHighBits) + nonHighBits) | x2)
                        | ~(((x3 & nonHighBits) + nonHighBits) | x3)) & highBits;
                while (matchBits != 0L) {
                    int lx = Long.numberOfTrailingZeros(matchBits) >>> 2;
                    matchBits &= (matchBits - 1L);
                    if (lx >= minLX && lx <= maxLX) {
                        visitor.accept(lx, ly, lz);
                    }
                }
            }
        }
    }

    private static void scanMultiSwarGeneral(
            long[] raw, int bits, int matchCount, int id0, int id1, int id2, int id3,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ, boolean fullXZ,
            PosVisitor visitor
    ) {
        int valuesPerLong = 64 / bits;
        long lowBits = SWAR_LOW_BITS[bits];
        long highBits = SWAR_HIGH_BITS[bits];
        long nonHighBits = SWAR_NON_HIGH_BITS[bits];
        long b0 = lowBits * (long) id0;
        long b1 = lowBits * (long) id1;

        int minIdx = minLY << 8;
        int maxIdx = ((maxLY + 1) << 8) - 1;
        int startWord = minIdx / valuesPerLong;
        int endWord = Math.min(raw.length - 1, maxIdx / valuesPerLong);
        byte[] bitToLane = SWAR_BIT_TO_LANE[bits];

        int wordIdx = startWord;
        if (matchCount == 2) {
            int unrollLimit = endWord - 3;
            for (; wordIdx <= unrollLimit; wordIdx += 4) {
                long w0 = raw[wordIdx], w1 = raw[wordIdx + 1], w2 = raw[wordIdx + 2], w3 = raw[wordIdx + 3];
                long a0 = w0 ^ b0, c0 = w0 ^ b1;
                long a1 = w1 ^ b0, c1 = w1 ^ b1;
                long a2 = w2 ^ b0, c2 = w2 ^ b1;
                long a3 = w3 ^ b0, c3 = w3 ^ b1;
                long m0 = (~(((a0 & nonHighBits) + nonHighBits) | a0) | ~(((c0 & nonHighBits) + nonHighBits) | c0)) & highBits;
                long m1 = (~(((a1 & nonHighBits) + nonHighBits) | a1) | ~(((c1 & nonHighBits) + nonHighBits) | c1)) & highBits;
                long m2 = (~(((a2 & nonHighBits) + nonHighBits) | a2) | ~(((c2 & nonHighBits) + nonHighBits) | c2)) & highBits;
                long m3 = (~(((a3 & nonHighBits) + nonHighBits) | a3) | ~(((c3 & nonHighBits) + nonHighBits) | c3)) & highBits;
                if ((m0 | m1 | m2 | m3) == 0L) continue;
                if (m0 != 0L) emitGeneralWord(m0, wordIdx, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
                if (m1 != 0L) emitGeneralWord(m1, wordIdx + 1, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
                if (m2 != 0L) emitGeneralWord(m2, wordIdx + 2, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
                if (m3 != 0L) emitGeneralWord(m3, wordIdx + 3, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            }
            for (; wordIdx <= endWord; wordIdx++) {
                long w = raw[wordIdx];
                long x0 = w ^ b0, x1 = w ^ b1;
                long m = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                        | ~(((x1 & nonHighBits) + nonHighBits) | x1)) & highBits;
                if (m != 0L) emitGeneralWord(m, wordIdx, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            }
            return;
        }

        long b2 = lowBits * (long) id2;
        long b3 = matchCount == 4 ? lowBits * (long) id3 : b0;
        int unrollLimit = endWord - 1;
        for (; wordIdx <= unrollLimit; wordIdx += 2) {
            long w0 = raw[wordIdx], w1 = raw[wordIdx + 1];
            long x00 = w0 ^ b0, x01 = w0 ^ b1, x02 = w0 ^ b2, x03 = w0 ^ b3;
            long x10 = w1 ^ b0, x11 = w1 ^ b1, x12 = w1 ^ b2, x13 = w1 ^ b3;
            long m0 = (~(((x00 & nonHighBits) + nonHighBits) | x00)
                    | ~(((x01 & nonHighBits) + nonHighBits) | x01)
                    | ~(((x02 & nonHighBits) + nonHighBits) | x02)
                    | ~(((x03 & nonHighBits) + nonHighBits) | x03)) & highBits;
            long m1 = (~(((x10 & nonHighBits) + nonHighBits) | x10)
                    | ~(((x11 & nonHighBits) + nonHighBits) | x11)
                    | ~(((x12 & nonHighBits) + nonHighBits) | x12)
                    | ~(((x13 & nonHighBits) + nonHighBits) | x13)) & highBits;
            if ((m0 | m1) == 0L) continue;
            if (m0 != 0L) emitGeneralWord(m0, wordIdx, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
            if (m1 != 0L) emitGeneralWord(m1, wordIdx + 1, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
        }
        for (; wordIdx <= endWord; wordIdx++) {
            long w = raw[wordIdx];
            long x0 = w ^ b0, x1 = w ^ b1, x2 = w ^ b2, x3 = w ^ b3;
            long m = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                    | ~(((x1 & nonHighBits) + nonHighBits) | x1)
                    | ~(((x2 & nonHighBits) + nonHighBits) | x2)
                    | ~(((x3 & nonHighBits) + nonHighBits) | x3)) & highBits;
            if (m != 0L) emitGeneralWord(m, wordIdx, valuesPerLong, bitToLane, minLX, maxLX, minLY, maxLY, minLZ, maxLZ, fullXZ, visitor);
        }
    }

    private static void scanMulti4Bit(
            long[] raw, long matchMask,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ, boolean fullXZ,
            PosVisitor visitor
    ) {
        for (int ly = minLY; ly <= maxLY; ly++) {
            int rowBase = ly << 4;
            for (int lz = minLZ; lz <= maxLZ; lz++) {
                long w = raw[rowBase | lz];
                if (((w ^ (w >>> 4)) & 0x0FFF_FFFF_FFFF_FFFFL) == 0L) {
                    int id = (int) (w & 0xFL);
                    if ((matchMask & (1L << id)) != 0L) {
                        int xStart = fullXZ ? 0 : minLX;
                        int xEnd = fullXZ ? 15 : maxLX;
                        for (int lx = xStart; lx <= xEnd; lx++) {
                            visitor.accept(lx, ly, lz);
                        }
                    }
                    continue;
                }
                if (fullXZ) {
                    for (int lx = 0; lx < 16; lx++) {
                        if ((matchMask & (1L << (w & 0xFL))) != 0L) visitor.accept(lx, ly, lz);
                        w >>>= 4;
                    }
                } else {
                    w >>>= (minLX << 2);
                    for (int lx = minLX; lx <= maxLX; lx++) {
                        if ((matchMask & (1L << (w & 0xFL))) != 0L) visitor.accept(lx, ly, lz);
                        w >>>= 4;
                    }
                }
            }
        }
    }

    private static void scanMultiGeneral(
            long[] raw, int bits, int paletteSize, long lowMatchMask, boolean[] matchTable,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ, boolean fullXZ,
            PosVisitor visitor
    ) {
        int valuesPerLong = 64 / bits;
        long entryMask = (1L << bits) - 1L;
        int activeSameBits = (valuesPerLong - 1) * bits;
        long sameMask = (1L << activeSameBits) - 1L;
        int minIdx = minLY << 8;
        int maxIdx = ((maxLY + 1) << 8) - 1;
        int startWord = minIdx / valuesPerLong;
        int endWord = Math.min(raw.length - 1, maxIdx / valuesPerLong);
        boolean fitsInLongMask = paletteSize <= 64;

        for (int wordIdx = startWord; wordIdx <= endWord; wordIdx++) {
            int baseIdx = wordIdx * valuesPerLong;
            int laneLimit = Math.min(valuesPerLong, SECTION_VOLUME - baseIdx);
            long w = raw[wordIdx];

            if (laneLimit == valuesPerLong && ((w ^ (w >>> bits)) & sameMask) == 0L) {
                int id = (int) (w & entryMask);
                boolean matched = fitsInLongMask
                        ? ((lowMatchMask & (1L << id)) != 0L)
                        : (id < paletteSize && matchTable[id]);
                if (!matched) continue;
                for (int lane = 0; lane < laneLimit; lane++) {
                    int idx = baseIdx + lane;
                    int ly = idx >>> 8;
                    if (ly >= minLY && ly <= maxLY) {
                        int lz = (idx >>> 4) & 15;
                        int lx = idx & 15;
                        if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                            visitor.accept(lx, ly, lz);
                        }
                    }
                }
                continue;
            }

            for (int lane = 0; lane < laneLimit; lane++) {
                int id = (int) (w & entryMask);
                boolean matched = fitsInLongMask
                        ? ((lowMatchMask & (1L << id)) != 0L)
                        : (id < paletteSize && matchTable[id]);
                if (matched) {
                    int idx = baseIdx + lane;
                    int ly = idx >>> 8;
                    if (ly >= minLY && ly <= maxLY) {
                        int lz = (idx >>> 4) & 15;
                        int lx = idx & 15;
                        if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                            visitor.accept(lx, ly, lz);
                        }
                    }
                }
                w >>>= bits;
            }
        }
    }

    private static void scanFallback(
            LevelChunkSection section,
            int minLX, int maxLX, int minLY, int maxLY, int minLZ, int maxLZ,
            Predicate<Block> blockMatcher,
            PosVisitor visitor
    ) {
        for (int ly = minLY; ly <= maxLY; ly++) {
            for (int lz = minLZ; lz <= maxLZ; lz++) {
                for (int lx = minLX; lx <= maxLX; lx++) {
                    if (blockMatcher.test(section.getBlockState(lx, ly, lz).getBlock())) {
                        visitor.accept(lx, ly, lz);
                    }
                }
            }
        }
    }

    private static long packSectionKey(int cx, int secIdx, int cz) {
        return (((long) cx & 0x3FFFFFFL) << 38)
                | (((long) cz & 0x3FFFFFFL) << 12)
                | (secIdx & 0xFFFL);
    }

    /**
     * Reusable 8-slot direct-mapped section cache for Phase 1 trunk BFS (matches {@code targetBlock}
     * and an optional secondary bridge block such as {@code minecraft:creaking_heart} for Pale Oak).
     */
    public static final class SectionTrunkLookup {
        public static final class CachedSection {
            int epoch;
            long sectionKey;
            LevelChunkSection section;
            boolean hasTarget;
            boolean allTarget;
            boolean useFallback;
            long[] raw;
            int bits;
            int valuesPerLong;
            int divMagicMul;
            long entryMask;
            long lowTargetMask;
            boolean[] wideTargetTable;
            IntOpenHashSet globalTargetIds;

            void clearRefs() {
                this.section = null;
                this.raw = null;
                this.wideTargetTable = null;
                this.globalTargetIds = null;
            }

            public boolean hasTarget() {
                return this.hasTarget;
            }

            public boolean isLocalTarget(SectionTrunkLookup owner, int lx, int ly, int lz) {
                if (!this.hasTarget) return false;
                if (this.allTarget) return true;
                if (this.useFallback) {
                    return owner.matchesBlock(this.section.getBlockState(lx, ly, lz).getBlock());
                }
                int idx = (ly << 8) | (lz << 4) | lx;
                int id;
                int b = this.bits;
                if (b == 4) {
                    id = (int) ((this.raw[idx >>> 4] >>> ((idx & 15) << 2)) & 0xFL);
                } else if (b == 8) {
                    id = (int) ((this.raw[idx >>> 3] >>> ((idx & 7) << 3)) & 0xFFL);
                } else {
                    int wordIdx = (idx * this.divMagicMul) >>> 18;
                    int bitOff = (idx - wordIdx * this.valuesPerLong) * b;
                    id = (int) ((this.raw[wordIdx] >>> bitOff) & this.entryMask);
                }
                if (this.globalTargetIds != null) return this.globalTargetIds.contains(id);
                if (this.wideTargetTable != null) return id < this.wideTargetTable.length && this.wideTargetTable[id];
                return (this.lowTargetMask & (1L << id)) != 0L;
            }
        }

        private final CachedSection[] slots = new CachedSection[8];
        private final SectionDataRef<BlockState> dataRef = new SectionDataRef<>();
        private Level level;
        private Block targetBlock;
        private Block bridgeBlock;
        private IntOpenHashSet sharedGlobalTargetIds;
        private int minSectionY;
        private int maxSectionIndex;
        private int epoch = 0;

        public SectionTrunkLookup() {
            for (int i = 0; i < slots.length; i++) {
                slots[i] = new CachedSection();
            }
        }

        public void begin(Level level, Block targetBlock, Block bridgeBlock) {
            this.level = level;
            this.targetBlock = targetBlock;
            this.bridgeBlock = bridgeBlock;
            this.sharedGlobalTargetIds = null;
            this.minSectionY = level.getMinSectionY();
            this.maxSectionIndex = level.getSectionsCount();
            this.epoch++;
            if (this.epoch == 0) {
                for (CachedSection slot : slots) slot.epoch = 0;
                this.epoch = 1;
            }
        }

        public void end() {
            int activeEpoch = this.epoch;
            for (CachedSection slot : slots) {
                if (slot.epoch == activeEpoch) slot.clearRefs();
            }
            this.level = null;
            this.targetBlock = null;
            this.bridgeBlock = null;
            this.sharedGlobalTargetIds = null;
            this.dataRef.palette = null;
            this.dataRef.storage = null;
        }

        private boolean matchesBlock(Block b) {
            return b == this.targetBlock || (this.bridgeBlock != null && b == this.bridgeBlock);
        }

        public CachedSection resolveSlot(int x, int y, int z) {
            int secIdx = (y >> 4) - this.minSectionY;
            if (secIdx < 0 || secIdx >= this.maxSectionIndex) return null;
            int cx = x >> 4;
            int cz = z >> 4;
            int slotIdx = (cx & 1) | ((cz & 1) << 1) | ((secIdx & 1) << 2);
            long key = packSectionKey(cx, secIdx, cz);
            CachedSection slot = this.slots[slotIdx];
            if (slot.epoch != this.epoch || slot.sectionKey != key) {
                populateSlot(slot, cx, secIdx, cz, key);
            }
            return slot;
        }

        public boolean isTarget(int x, int y, int z) {
            CachedSection slot = resolveSlot(x, y, z);
            return slot != null && slot.isLocalTarget(this, x & 15, y & 15, z & 15);
        }

        private void populateSlot(CachedSection slot, int cx, int secIdx, int cz, long key) {
            slot.epoch = this.epoch;
            slot.sectionKey = key;
            slot.section = null;
            slot.hasTarget = false;
            slot.allTarget = false;
            slot.useFallback = false;
            slot.raw = null;
            slot.lowTargetMask = 0L;
            slot.wideTargetTable = null;
            slot.globalTargetIds = null;

            LevelChunk chunk = this.level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) return;
            LevelChunkSection[] sections = chunk.getSections();
            if (secIdx >= sections.length) return;
            LevelChunkSection section = sections[secIdx];
            slot.section = section;
            if (section == null || section.hasOnlyAir()) return;

            readSectionData(section.getStates(), this.dataRef);
            Palette<BlockState> palette = this.dataRef.palette;
            BitStorage storage = this.dataRef.storage;

            if (storage instanceof ZeroBitStorage) {
                BlockState only = palette.valueFor(0);
                if (only != null && matchesBlock(only.getBlock())) {
                    slot.hasTarget = true;
                    slot.allTarget = true;
                }
                return;
            }
            if (!(storage instanceof SimpleBitStorage)) {
                slot.hasTarget = true;
                slot.useFallback = true;
                return;
            }
            long[] rawArr = storage.getRaw();
            int b = storage.getBits();
            if (b < 1 || b > 16 || rawArr.length == 0) {
                slot.hasTarget = true;
                slot.useFallback = true;
                return;
            }
            slot.raw = rawArr;
            slot.bits = b;
            int vpl = 64 / b;
            slot.valuesPerLong = vpl;
            slot.divMagicMul = DIV_MAGIC_MUL[vpl];
            slot.entryMask = (1L << b) - 1L;

            if (palette instanceof GlobalPalette) {
                if (this.sharedGlobalTargetIds == null) {
                    IntOpenHashSet ids = new IntOpenHashSet(8);
                    addBlockStateIds(ids, this.targetBlock);
                    if (this.bridgeBlock != null) addBlockStateIds(ids, this.bridgeBlock);
                    this.sharedGlobalTargetIds = ids;
                }
                if (!this.sharedGlobalTargetIds.isEmpty()) {
                    slot.globalTargetIds = this.sharedGlobalTargetIds;
                    slot.hasTarget = true;
                }
                return;
            }

            int pSize = palette.getSize();
            if (pSize <= 64) {
                long mask = 0L;
                for (int id = 0; id < pSize; id++) {
                    BlockState state = palette.valueFor(id);
                    if (state != null && matchesBlock(state.getBlock())) {
                        mask |= (1L << id);
                    }
                }
                slot.lowTargetMask = mask;
                slot.hasTarget = (mask != 0L);
            } else {
                boolean[] table = new boolean[pSize];
                boolean any = false;
                for (int id = 0; id < pSize; id++) {
                    BlockState state = palette.valueFor(id);
                    if (state != null && matchesBlock(state.getBlock())) {
                        table[id] = true;
                        any = true;
                    }
                }
                slot.wideTargetTable = table;
                slot.hasTarget = any;
            }
        }

        private static void addBlockStateIds(IntOpenHashSet ids, Block block) {
            List<BlockState> states = block.getStateDefinition().getPossibleStates();
            for (int i = 0; i < states.size(); i++) {
                ids.add(Block.getId(states.get(i)));
            }
        }
    }

    /**
     * Reusable 8-slot per-palette-entry canopy classifier for Phase 4 &amp; Phase 5 leaf BFS.
     * Resolves {@code isLeafOfSpecies}, {@code LeavesBlock.PERSISTENT}, {@code isAzaleaLeaf},
     * {@code isShroomlight}, and {@code isLog} ONCE per chunk section palette entry!
     */
    public static final class SectionCanopyLookup {
        public static final byte CLASS_NONE = 0;
        public static final byte CLASS_NATURAL_LEAF = 1;
        public static final byte CLASS_PERSISTENT_LEAF = 2;
        public static final byte CLASS_LOG = 3;
        public static final byte CLASS_SHROOMLIGHT = 4;
        public static final byte CLASS_AZALEA_NATURAL_LEAF = 5;

        public static boolean isWalkableLeaf(byte cls) {
            return cls == CLASS_NATURAL_LEAF || cls == CLASS_PERSISTENT_LEAF || cls == CLASS_AZALEA_NATURAL_LEAF;
        }

        public static boolean isNaturalLeaf(byte cls) {
            return cls == CLASS_NATURAL_LEAF || cls == CLASS_AZALEA_NATURAL_LEAF;
        }

        public static final class CachedSection {
            int epoch;
            long sectionKey;
            LevelChunkSection section;
            boolean hasInteresting;
            boolean uniform;
            byte uniformClass;
            boolean useFallback;
            long[] raw;
            int bits;
            int valuesPerLong;
            int divMagicMul;
            long entryMask;
            byte[] paletteClass = new byte[64];
            int paletteSize;

            void clearRefs() {
                this.section = null;
                this.raw = null;
            }

            public boolean hasInteresting() {
                return this.hasInteresting;
            }

            public byte classifyLocal(SectionCanopyLookup owner, int lx, int ly, int lz) {
                if (!this.hasInteresting) return CLASS_NONE;
                if (this.uniform) return this.uniformClass;
                if (this.useFallback) {
                    return owner.classifyState(this.section.getBlockState(lx, ly, lz));
                }
                int idx = (ly << 8) | (lz << 4) | lx;
                int id;
                int b = this.bits;
                if (b == 4) {
                    id = (int) ((this.raw[idx >>> 4] >>> ((idx & 15) << 2)) & 0xFL);
                } else if (b == 8) {
                    id = (int) ((this.raw[idx >>> 3] >>> ((idx & 7) << 3)) & 0xFFL);
                } else {
                    int wordIdx = (idx * this.divMagicMul) >>> 18;
                    int bitOff = (idx - wordIdx * this.valuesPerLong) * b;
                    id = (int) ((this.raw[wordIdx] >>> bitOff) & this.entryMask);
                }
                return id < this.paletteSize ? this.paletteClass[id] : CLASS_NONE;
            }
        }

        private final CachedSection[] slots = new CachedSection[8];
        private final SectionDataRef<BlockState> dataRef = new SectionDataRef<>();
        private Level level;
        private int speciesId;
        private boolean includeShroomlight;
        private boolean trackAzalea;
        private int minSectionY;
        private int maxSectionIndex;
        private int epoch = 0;

        public SectionCanopyLookup() {
            for (int i = 0; i < slots.length; i++) {
                slots[i] = new CachedSection();
            }
        }

        public void begin(Level level, int speciesId) {
            this.level = level;
            this.speciesId = speciesId;
            this.includeShroomlight = TreeSpeciesCache.isNetherFungusSpecies(speciesId);
            this.trackAzalea = (speciesId == TreeSpeciesCache.SPECIES_OAK);
            this.minSectionY = level.getMinSectionY();
            this.maxSectionIndex = level.getSectionsCount();
            this.epoch++;
            if (this.epoch == 0) {
                for (CachedSection slot : slots) slot.epoch = 0;
                this.epoch = 1;
            }
        }

        public void end() {
            int activeEpoch = this.epoch;
            for (CachedSection slot : slots) {
                if (slot.epoch == activeEpoch) slot.clearRefs();
            }
            this.level = null;
            this.dataRef.palette = null;
            this.dataRef.storage = null;
        }

        byte classifyState(BlockState state) {
            if (state == null || state.isAir()) return CLASS_NONE;
            Block block = state.getBlock();
            int meta = TreeSpeciesCache.getBlockMeta(block);
            if (TreeSpeciesCache.isHugeMushroomSpecies(this.speciesId)) {
                if (TreeSpeciesCache.matchesLeafForSpecies(block, this.speciesId)) {
                    return CLASS_NATURAL_LEAF;
                }
                if ((meta & TreeSpeciesCache.FLAG_MUSHROOM_STEM) != 0) {
                    return CLASS_LOG;
                }
                return CLASS_NONE;
            }
            if ((meta & TreeSpeciesCache.FLAG_LEAF) != 0) {
                if (TreeSpeciesCache.matchesLeafForSpecies(block, this.speciesId)) {
                    if (TreeSpeciesCache.isPersistentLeaf(state)) {
                        return CLASS_PERSISTENT_LEAF;
                    }
                    if (this.trackAzalea && (meta & TreeSpeciesCache.FLAG_AZALEA_LEAF) != 0) {
                        return CLASS_AZALEA_NATURAL_LEAF;
                    }
                    return CLASS_NATURAL_LEAF;
                }
                return CLASS_NONE;
            }
            if ((meta & TreeSpeciesCache.FLAG_LOG) != 0) {
                return CLASS_LOG;
            }
            if (this.includeShroomlight && (meta & TreeSpeciesCache.FLAG_SHROOMLIGHT) != 0) {
                return CLASS_SHROOMLIGHT;
            }
            return CLASS_NONE;
        }

        public CachedSection resolveSlot(int x, int y, int z) {
            int secIdx = (y >> 4) - this.minSectionY;
            if (secIdx < 0 || secIdx >= this.maxSectionIndex) return null;
            int cx = x >> 4;
            int cz = z >> 4;
            int slotIdx = (cx & 1) | ((cz & 1) << 1) | ((secIdx & 1) << 2);
            long key = packSectionKey(cx, secIdx, cz);
            CachedSection slot = this.slots[slotIdx];
            if (slot.epoch != this.epoch || slot.sectionKey != key) {
                populateSlot(slot, cx, secIdx, cz, key);
            }
            return slot;
        }

        public byte classify(int x, int y, int z) {
            CachedSection slot = resolveSlot(x, y, z);
            return slot != null ? slot.classifyLocal(this, x & 15, y & 15, z & 15) : CLASS_NONE;
        }

        private void populateSlot(CachedSection slot, int cx, int secIdx, int cz, long key) {
            slot.epoch = this.epoch;
            slot.sectionKey = key;
            slot.section = null;
            slot.hasInteresting = false;
            slot.uniform = false;
            slot.uniformClass = CLASS_NONE;
            slot.useFallback = false;
            slot.raw = null;
            slot.paletteSize = 0;

            LevelChunk chunk = this.level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) return;
            LevelChunkSection[] sections = chunk.getSections();
            if (secIdx >= sections.length) return;
            LevelChunkSection section = sections[secIdx];
            slot.section = section;
            if (section == null || section.hasOnlyAir()) return;

            readSectionData(section.getStates(), this.dataRef);
            Palette<BlockState> palette = this.dataRef.palette;
            BitStorage storage = this.dataRef.storage;

            if (storage instanceof ZeroBitStorage) {
                byte cls = classifyState(palette.valueFor(0));
                if (cls != CLASS_NONE) {
                    slot.hasInteresting = true;
                    slot.uniform = true;
                    slot.uniformClass = cls;
                }
                return;
            }
            if (!(storage instanceof SimpleBitStorage) || palette instanceof GlobalPalette) {
                slot.hasInteresting = true;
                slot.useFallback = true;
                return;
            }
            long[] rawArr = storage.getRaw();
            int b = storage.getBits();
            if (b < 1 || b > 16 || rawArr.length == 0) {
                slot.hasInteresting = true;
                slot.useFallback = true;
                return;
            }

            int pSize = palette.getSize();
            if (slot.paletteClass.length < pSize) {
                slot.paletteClass = new byte[pSize];
            }
            boolean any = false;
            for (int id = 0; id < pSize; id++) {
                byte cls = classifyState(palette.valueFor(id));
                slot.paletteClass[id] = cls;
                if (cls != CLASS_NONE) any = true;
            }
            if (!any) return;

            slot.hasInteresting = true;
            slot.paletteSize = pSize;
            slot.raw = rawArr;
            slot.bits = b;
            int vpl = 64 / b;
            slot.valuesPerLong = vpl;
            slot.divMagicMul = DIV_MAGIC_MUL[vpl];
            slot.entryMask = (1L << b) - 1L;
        }
    }
}
