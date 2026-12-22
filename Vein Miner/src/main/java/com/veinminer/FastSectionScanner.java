package com.veinminer;

import com.veinminer.PalettedContainerAccess.SectionDataRef;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.world.level.Level;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * High-speed read-only scanner for {@link LevelChunkSection}s using lazy palette-ID bitmasks,
 * raw {@link SimpleBitStorage#getRaw()} word unpacking, 4x-unrolled single &amp; multi-ID borrow-free
 * SWAR lane filtering, uniform-word fast-skipping, and an 8-slot direct-mapped section cache for BFS
 * (with zero-overhead block-group linking).
 */
public final class FastSectionScanner {
    private static final int SECTION_VOLUME = 4096;

    // Precomputed borrow-free SWAR lane bitmasks for bit widths 4..16 (active lanes only; unused top padding bits stay 0).
    private static final long[] SWAR_LOW_BITS = new long[17];
    private static final long[] SWAR_HIGH_BITS = new long[17];
    private static final long[] SWAR_NON_HIGH_BITS = new long[17];
    // Maps (bits, highBitPos) -> lane index in O(1) without integer division.
    private static final byte[][] SWAR_BIT_TO_LANE = new byte[17][64];
    // Exact Barrett multipliers for floor(idx / d) = (idx * DIV_MAGIC_MUL[d]) >>> 18 for all idx in [0..4095], d in [1..64].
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
    private static final ThreadLocal<Block[]> PALETTE_MATCH_TABLE =
            ThreadLocal.withInitial(() -> new Block[256]);
    private static final ThreadLocal<Int2ObjectOpenHashMap<Block>> GLOBAL_STATE_MAP =
            ThreadLocal.withInitial(() -> new Int2ObjectOpenHashMap<>(32));
    private static final ThreadLocal<Set<Block>> LAST_GLOBAL_TARGETS = new ThreadLocal<>();
    private static final ThreadLocal<int[]> LAST_GLOBAL_META = ThreadLocal.withInitial(() -> new int[2]); // [targetSize, singleStateId]
    private static final ThreadLocal<Block> LAST_GLOBAL_SINGLE_BLOCK = new ThreadLocal<>();

    private FastSectionScanner() {
    }

    @FunctionalInterface
    public interface MatchVisitor {
        void accept(int localX, int localY, int localZ, Block block);
    }

    @SuppressWarnings("unchecked")
    private static void readSectionData(PalettedContainer<BlockState> container, SectionDataRef<BlockState> ref) {
        ((PalettedContainerAccess<BlockState>) (Object) container).veinminer$readData(ref);
    }

    /**
     * Scans all blocks in {@code section} matching {@code blockMatcher} within the given local bounds and
     * 16-bit {@code yMask} (bit {@code ly} = local Y {@code 0..15}).
     */
    public static void scanSection(
            LevelChunkSection section,
            int yMask,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            Predicate<Block> blockMatcher,
            Set<Block> knownTargetBlocks,
            MatchVisitor visitor
    ) {
        if (section == null || section.hasOnlyAir() || yMask == 0) {
            return;
        }

        SectionDataRef<BlockState> ref = DATA_REF.get();
        readSectionData(section.getStates(), ref);
        Palette<BlockState> palette = ref.palette;
        BitStorage storage = ref.storage;

        boolean fullXZ = (minLX == 0 && maxLX == 15 && minLZ == 0 && maxLZ == 15);
        int minLY = Integer.numberOfTrailingZeros(yMask);
        int maxLY = 31 - Integer.numberOfLeadingZeros(yMask);

        // Single-value section (ZeroBitStorage) — O(1) palette test
        if (storage instanceof ZeroBitStorage) {
            BlockState onlyState = palette.valueFor(0);
            if (onlyState == null) return;
            Block block = onlyState.getBlock();
            if (!blockMatcher.test(block)) return;

            for (int ly = minLY; ly <= maxLY; ly++) {
                if ((yMask & (1 << ly)) == 0) continue;
                for (int lz = minLZ; lz <= maxLZ; lz++) {
                    for (int lx = minLX; lx <= maxLX; lx++) {
                        visitor.accept(lx, ly, lz, block);
                    }
                }
            }
            return;
        }

        if (!(storage instanceof SimpleBitStorage)) {
            scanFallback(section, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, blockMatcher, visitor);
            return;
        }

        long[] raw = storage.getRaw();
        int bits = storage.getBits();
        if (bits < 1 || bits > 16 || raw.length == 0) {
            scanFallback(section, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, blockMatcher, visitor);
            return;
        }

        // GlobalPalette path (~28k states): avoid walking the entire global registry
        if (palette instanceof GlobalPalette) {
            if (knownTargetBlocks == null || knownTargetBlocks.isEmpty()) {
                scanFallback(section, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, blockMatcher, visitor);
                return;
            }
            scanGlobalPaletteRaw(raw, bits, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, knownTargetBlocks, visitor);
            return;
        }

        // Standard local palette path (SingleValue / Linear / HashMap / LithiumHashPalette: <= 256 entries).
        // Lazy matchTable initialization: ~95% of sections have matchCount==0 and ~4% have matchCount==1,
        // so we skip all matchTable memory writes on ~99% of sections!
        int paletteSize = palette.getSize();
        int matchCount = 0;
        int id0 = -1, id1 = -1, id2 = -1, id3 = -1;
        Block b0 = null, b1 = null, b2 = null, b3 = null;
        int maxMatchId = -1;
        long lowMatchMask = 0L;
        Block[] matchTable = null;

        for (int id = 0; id < paletteSize; id++) {
            BlockState state = palette.valueFor(id);
            if (state != null) {
                Block b = state.getBlock();
                if (blockMatcher.test(b)) {
                    switch (matchCount) {
                        case 0 -> { id0 = id; b0 = b; }
                        case 1 -> { id1 = id; b1 = b; }
                        case 2 -> { id2 = id; b2 = b; }
                        case 3 -> { id3 = id; b3 = b; }
                        case 4 -> {
                            matchTable = ensureMatchTable(paletteSize);
                            Arrays.fill(matchTable, 0, paletteSize, null);
                            matchTable[id0] = b0;
                            matchTable[id1] = b1;
                            matchTable[id2] = b2;
                            matchTable[id3] = b3;
                            matchTable[id] = b;
                        }
                        default -> matchTable[id] = b;
                    }
                    matchCount++;
                    maxMatchId = id;
                    if (id < 64) {
                        lowMatchMask |= (1L << id);
                    }
                }
            }
        }

        if (matchCount == 0) {
            return;
        }

        // Fast Path 1: Single matching palette ID with 4x-unrolled exact borrow-free SWAR (4..16-bit)
        if (matchCount == 1 && bits >= 4 && id0 < (1 << bits)) {
            scanSingleIdSwar(raw, bits, id0, b0, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            return;
        }

        // Populate only the 2..4 matched slots for multi-SWAR or fallback paths
        if (matchTable == null) {
            matchTable = ensureMatchTable(paletteSize);
            if (matchCount <= 4 && bits >= 4 && maxMatchId < (1 << bits)) {
                matchTable[id0] = b0;
                matchTable[id1] = b1;
                if (matchCount >= 3) matchTable[id2] = b2;
                if (matchCount == 4) matchTable[id3] = b3;
            } else {
                Arrays.fill(matchTable, 0, paletteSize, null);
                matchTable[id0] = b0;
                if (matchCount >= 2) matchTable[id1] = b1;
                if (matchCount >= 3) matchTable[id2] = b2;
                if (matchCount >= 4) matchTable[id3] = b3;
            }
        }

        // Fast Path 2: 2..4 matching palette IDs with multi-ID borrow-free SWAR
        if (matchCount <= 4 && bits >= 4 && maxMatchId < (1 << bits)) {
            if (bits == 4) {
                scanMultiSwar4Bit(raw, matchCount, id0, id1, id2, id3, matchTable, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            } else {
                scanMultiSwarGeneral(raw, bits, matchCount, id0, id1, id2, id3, matchTable, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            }
            return;
        }

        // Fast Path 3: 4-bit aligned row scan with 3-cycle uniform-word fast-skip
        if (bits == 4) {
            scanMulti4Bit(raw, lowMatchMask, matchTable, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            return;
        }

        // Fast Path 4: General multi-match SimpleBitStorage raw unpack with uniform-word fast-skip
        scanMultiGeneral(raw, bits, paletteSize, lowMatchMask, matchTable, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
    }

    private static Block[] ensureMatchTable(int paletteSize) {
        Block[] table = PALETTE_MATCH_TABLE.get();
        if (table.length < paletteSize) {
            table = new Block[paletteSize];
            PALETTE_MATCH_TABLE.set(table);
        }
        return table;
    }

    private static void emit4BitRowFullX(long matchBits, int rowIdx, Block targetBlock, MatchVisitor visitor) {
        int ly = rowIdx >>> 4;
        int lz = rowIdx & 15;
        while (matchBits != 0L) {
            int lx = Long.numberOfTrailingZeros(matchBits) >>> 2;
            matchBits &= (matchBits - 1L);
            visitor.accept(lx, ly, lz, targetBlock);
        }
    }

    private static void scanSingleIdSwar(
            long[] raw,
            int bits,
            int targetId,
            Block targetBlock,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            MatchVisitor visitor
    ) {
        int valuesPerLong = 64 / bits;
        long lowBits = SWAR_LOW_BITS[bits];
        long highBits = SWAR_HIGH_BITS[bits];
        long nonHighBits = SWAR_NON_HIGH_BITS[bits];
        long broadcast = lowBits * (long) targetId;

        if (bits == 4) {
            int countY = maxLY - minLY + 1;
            boolean contiguousY = (countY == 16) || (yMask == (((1 << countY) - 1) << minLY));
            if (fullXZ && contiguousY) {
                // 4x-unrolled contiguous 4-bit SWAR: evaluates 64 blocks (4 full X-rows) per single branch!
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
                    if (m0 != 0L) emit4BitRowFullX(m0, r, targetBlock, visitor);
                    if (m1 != 0L) emit4BitRowFullX(m1, r + 1, targetBlock, visitor);
                    if (m2 != 0L) emit4BitRowFullX(m2, r + 2, targetBlock, visitor);
                    if (m3 != 0L) emit4BitRowFullX(m3, r + 3, targetBlock, visitor);
                }
                return;
            }
            for (int ly = minLY; ly <= maxLY; ly++) {
                if ((yMask & (1 << ly)) == 0) continue;
                int rowBase = ly << 4;
                for (int lz = minLZ; lz <= maxLZ; lz++) {
                    long xor = raw[rowBase | lz] ^ broadcast;
                    long matchBits = ~(((xor & nonHighBits) + nonHighBits) | xor) & highBits;
                    while (matchBits != 0L) {
                        int lx = Long.numberOfTrailingZeros(matchBits) >>> 2;
                        matchBits &= (matchBits - 1L);
                        if (fullXZ || (lx >= minLX && lx <= maxLX)) {
                            visitor.accept(lx, ly, lz, targetBlock);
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

        // 4x-unrolled general SWAR (5..16-bit sections — common in Overworld caves with 17..64 block states!)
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
            if (m0 != 0L) emitGeneralSingleWord(m0, wordIdx, valuesPerLong, bitToLane, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, targetBlock, visitor);
            if (m1 != 0L) emitGeneralSingleWord(m1, wordIdx + 1, valuesPerLong, bitToLane, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, targetBlock, visitor);
            if (m2 != 0L) emitGeneralSingleWord(m2, wordIdx + 2, valuesPerLong, bitToLane, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, targetBlock, visitor);
            if (m3 != 0L) emitGeneralSingleWord(m3, wordIdx + 3, valuesPerLong, bitToLane, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, targetBlock, visitor);
        }
        for (; wordIdx <= endWord; wordIdx++) {
            long xor = raw[wordIdx] ^ broadcast;
            long matchBits = ~(((xor & nonHighBits) + nonHighBits) | xor) & highBits;
            if (matchBits != 0L) {
                emitGeneralSingleWord(matchBits, wordIdx, valuesPerLong, bitToLane, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, targetBlock, visitor);
            }
        }
    }

    private static void emitGeneralSingleWord(
            long matchBits,
            int wordIdx,
            int valuesPerLong,
            byte[] bitToLane,
            int yMask,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            Block targetBlock,
            MatchVisitor visitor
    ) {
        int baseIdx = wordIdx * valuesPerLong;
        while (matchBits != 0L) {
            int tz = Long.numberOfTrailingZeros(matchBits);
            matchBits &= (matchBits - 1L);
            int idx = baseIdx + bitToLane[tz];
            if (idx >= SECTION_VOLUME) break;
            int ly = idx >>> 8;
            if ((yMask & (1 << ly)) != 0) {
                int lz = (idx >>> 4) & 15;
                int lx = idx & 15;
                if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                    visitor.accept(lx, ly, lz, targetBlock);
                }
            }
        }
    }

    private static void emit4BitMultiRowFullX(long w, long matchBits, int rowIdx, Block[] matchTable, MatchVisitor visitor) {
        int ly = rowIdx >>> 4;
        int lz = rowIdx & 15;
        while (matchBits != 0L) {
            int bitPos = Long.numberOfTrailingZeros(matchBits);
            matchBits &= (matchBits - 1L);
            int lx = bitPos >>> 2;
            int id = (int) ((w >>> (bitPos - 3)) & 0xFL);
            visitor.accept(lx, ly, lz, matchTable[id]);
        }
    }

    private static void scanMultiSwar4Bit(
            long[] raw,
            int matchCount,
            int id0,
            int id1,
            int id2,
            int id3,
            Block[] matchTable,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            MatchVisitor visitor
    ) {
        long lowBits = SWAR_LOW_BITS[4];
        long highBits = SWAR_HIGH_BITS[4];
        long nonHighBits = SWAR_NON_HIGH_BITS[4];
        long b0 = lowBits * (long) id0;
        long b1 = lowBits * (long) id1;
        int countY = maxLY - minLY + 1;
        boolean contiguousY = (countY == 16) || (yMask == (((1 << countY) - 1) << minLY));

        if (matchCount == 2) {
            if (fullXZ && contiguousY) {
                // 4x-unrolled 2-ID 4-bit SWAR (e.g. Stone + Deepslate Diamond Ore): 64 blocks per single branch!
                int startRow = minLY << 4;
                int endRow = (maxLY << 4) | 15;
                for (int r = startRow; r <= endRow; r += 4) {
                    long w0 = raw[r];
                    long w1 = raw[r + 1];
                    long w2 = raw[r + 2];
                    long w3 = raw[r + 3];
                    long a0 = w0 ^ b0, c0 = w0 ^ b1;
                    long a1 = w1 ^ b0, c1 = w1 ^ b1;
                    long a2 = w2 ^ b0, c2 = w2 ^ b1;
                    long a3 = w3 ^ b0, c3 = w3 ^ b1;
                    long m0 = (~(((a0 & nonHighBits) + nonHighBits) | a0) | ~(((c0 & nonHighBits) + nonHighBits) | c0)) & highBits;
                    long m1 = (~(((a1 & nonHighBits) + nonHighBits) | a1) | ~(((c1 & nonHighBits) + nonHighBits) | c1)) & highBits;
                    long m2 = (~(((a2 & nonHighBits) + nonHighBits) | a2) | ~(((c2 & nonHighBits) + nonHighBits) | c2)) & highBits;
                    long m3 = (~(((a3 & nonHighBits) + nonHighBits) | a3) | ~(((c3 & nonHighBits) + nonHighBits) | c3)) & highBits;
                    if ((m0 | m1 | m2 | m3) == 0L) continue;
                    if (m0 != 0L) emit4BitMultiRowFullX(w0, m0, r, matchTable, visitor);
                    if (m1 != 0L) emit4BitMultiRowFullX(w1, m1, r + 1, matchTable, visitor);
                    if (m2 != 0L) emit4BitMultiRowFullX(w2, m2, r + 2, matchTable, visitor);
                    if (m3 != 0L) emit4BitMultiRowFullX(w3, m3, r + 3, matchTable, visitor);
                }
                return;
            }
            for (int ly = minLY; ly <= maxLY; ly++) {
                if ((yMask & (1 << ly)) == 0) continue;
                int rowBase = ly << 4;
                for (int lz = minLZ; lz <= maxLZ; lz++) {
                    long w = raw[rowBase | lz];
                    long x0 = w ^ b0;
                    long x1 = w ^ b1;
                    long matchBits = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                            | ~(((x1 & nonHighBits) + nonHighBits) | x1)) & highBits;
                    while (matchBits != 0L) {
                        int bitPos = Long.numberOfTrailingZeros(matchBits);
                        matchBits &= (matchBits - 1L);
                        int lx = bitPos >>> 2;
                        if (fullXZ || (lx >= minLX && lx <= maxLX)) {
                            int id = (int) ((w >>> (bitPos - 3)) & 0xFL);
                            visitor.accept(lx, ly, lz, matchTable[id]);
                        }
                    }
                }
            }
            return;
        }

        // Branchless 3-ID / 4-ID 4-bit SWAR (duplicate b0 into b3 when matchCount==3 to eliminate all inner branches)
        long b2 = lowBits * (long) id2;
        long b3 = matchCount == 4 ? lowBits * (long) id3 : b0;
        if (fullXZ && contiguousY) {
            int startRow = minLY << 4;
            int endRow = (maxLY << 4) | 15;
            for (int r = startRow; r <= endRow; r += 2) {
                long w0 = raw[r];
                long w1 = raw[r + 1];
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
                if (m0 != 0L) emit4BitMultiRowFullX(w0, m0, r, matchTable, visitor);
                if (m1 != 0L) emit4BitMultiRowFullX(w1, m1, r + 1, matchTable, visitor);
            }
            return;
        }
        for (int ly = minLY; ly <= maxLY; ly++) {
            if ((yMask & (1 << ly)) == 0) continue;
            int rowBase = ly << 4;
            for (int lz = minLZ; lz <= maxLZ; lz++) {
                long w = raw[rowBase | lz];
                long x0 = w ^ b0;
                long x1 = w ^ b1;
                long x2 = w ^ b2;
                long x3 = w ^ b3;
                long matchBits = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                        | ~(((x1 & nonHighBits) + nonHighBits) | x1)
                        | ~(((x2 & nonHighBits) + nonHighBits) | x2)
                        | ~(((x3 & nonHighBits) + nonHighBits) | x3)) & highBits;
                while (matchBits != 0L) {
                    int bitPos = Long.numberOfTrailingZeros(matchBits);
                    matchBits &= (matchBits - 1L);
                    int lx = bitPos >>> 2;
                    if (fullXZ || (lx >= minLX && lx <= maxLX)) {
                        int id = (int) ((w >>> (bitPos - 3)) & 0xFL);
                        visitor.accept(lx, ly, lz, matchTable[id]);
                    }
                }
            }
        }
    }

    private static void emitGeneralMultiWord(
            long w,
            long matchBits,
            int wordIdx,
            int valuesPerLong,
            byte[] bitToLane,
            int shiftBias,
            long entryMask,
            Block[] matchTable,
            int yMask,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            MatchVisitor visitor
    ) {
        int baseIdx = wordIdx * valuesPerLong;
        while (matchBits != 0L) {
            int bitPos = Long.numberOfTrailingZeros(matchBits);
            matchBits &= (matchBits - 1L);
            int idx = baseIdx + bitToLane[bitPos];
            if (idx >= SECTION_VOLUME) break;
            int ly = idx >>> 8;
            if ((yMask & (1 << ly)) != 0) {
                int lz = (idx >>> 4) & 15;
                int lx = idx & 15;
                if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                    int id = (int) ((w >>> (bitPos - shiftBias)) & entryMask);
                    visitor.accept(lx, ly, lz, matchTable[id]);
                }
            }
        }
    }

    private static void scanMultiSwarGeneral(
            long[] raw,
            int bits,
            int matchCount,
            int id0,
            int id1,
            int id2,
            int id3,
            Block[] matchTable,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            MatchVisitor visitor
    ) {
        int valuesPerLong = 64 / bits;
        long lowBits = SWAR_LOW_BITS[bits];
        long highBits = SWAR_HIGH_BITS[bits];
        long nonHighBits = SWAR_NON_HIGH_BITS[bits];
        long entryMask = (1L << bits) - 1L;
        int shiftBias = bits - 1;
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
                long w0 = raw[wordIdx];
                long w1 = raw[wordIdx + 1];
                long w2 = raw[wordIdx + 2];
                long w3 = raw[wordIdx + 3];
                long a0 = w0 ^ b0, c0 = w0 ^ b1;
                long a1 = w1 ^ b0, c1 = w1 ^ b1;
                long a2 = w2 ^ b0, c2 = w2 ^ b1;
                long a3 = w3 ^ b0, c3 = w3 ^ b1;
                long m0 = (~(((a0 & nonHighBits) + nonHighBits) | a0) | ~(((c0 & nonHighBits) + nonHighBits) | c0)) & highBits;
                long m1 = (~(((a1 & nonHighBits) + nonHighBits) | a1) | ~(((c1 & nonHighBits) + nonHighBits) | c1)) & highBits;
                long m2 = (~(((a2 & nonHighBits) + nonHighBits) | a2) | ~(((c2 & nonHighBits) + nonHighBits) | c2)) & highBits;
                long m3 = (~(((a3 & nonHighBits) + nonHighBits) | a3) | ~(((c3 & nonHighBits) + nonHighBits) | c3)) & highBits;
                if ((m0 | m1 | m2 | m3) == 0L) continue;
                if (m0 != 0L) emitGeneralMultiWord(w0, m0, wordIdx, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
                if (m1 != 0L) emitGeneralMultiWord(w1, m1, wordIdx + 1, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
                if (m2 != 0L) emitGeneralMultiWord(w2, m2, wordIdx + 2, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
                if (m3 != 0L) emitGeneralMultiWord(w3, m3, wordIdx + 3, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            }
            for (; wordIdx <= endWord; wordIdx++) {
                long w = raw[wordIdx];
                long x0 = w ^ b0;
                long x1 = w ^ b1;
                long matchBits = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                        | ~(((x1 & nonHighBits) + nonHighBits) | x1)) & highBits;
                if (matchBits != 0L) {
                    emitGeneralMultiWord(w, matchBits, wordIdx, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
                }
            }
            return;
        }

        // Branchless 3-ID / 4-ID general SWAR (2x-unrolled, zero matchCount branches in hot loop)
        long b2 = lowBits * (long) id2;
        long b3 = matchCount == 4 ? lowBits * (long) id3 : b0;
        int unrollLimit = endWord - 1;
        for (; wordIdx <= unrollLimit; wordIdx += 2) {
            long w0 = raw[wordIdx];
            long w1 = raw[wordIdx + 1];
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
            if (m0 != 0L) emitGeneralMultiWord(w0, m0, wordIdx, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            if (m1 != 0L) emitGeneralMultiWord(w1, m1, wordIdx + 1, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
        }
        for (; wordIdx <= endWord; wordIdx++) {
            long w = raw[wordIdx];
            long x0 = w ^ b0;
            long x1 = w ^ b1;
            long x2 = w ^ b2;
            long x3 = w ^ b3;
            long matchBits = (~(((x0 & nonHighBits) + nonHighBits) | x0)
                    | ~(((x1 & nonHighBits) + nonHighBits) | x1)
                    | ~(((x2 & nonHighBits) + nonHighBits) | x2)
                    | ~(((x3 & nonHighBits) + nonHighBits) | x3)) & highBits;
            if (matchBits != 0L) {
                emitGeneralMultiWord(w, matchBits, wordIdx, valuesPerLong, bitToLane, shiftBias, entryMask, matchTable, yMask, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            }
        }
    }

    private static void scanMulti4Bit(
            long[] raw,
            long matchMask,
            Block[] matchTable,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            MatchVisitor visitor
    ) {
        for (int ly = minLY; ly <= maxLY; ly++) {
            if ((yMask & (1 << ly)) == 0) continue;
            int rowBase = ly << 4;
            for (int lz = minLZ; lz <= maxLZ; lz++) {
                long w = raw[rowBase | lz];
                if (((w ^ (w >>> 4)) & 0x0FFF_FFFF_FFFF_FFFFL) == 0L) {
                    int id = (int) (w & 0xFL);
                    if ((matchMask & (1L << id)) != 0L) {
                        Block b = matchTable[id];
                        int xStart = fullXZ ? 0 : minLX;
                        int xEnd = fullXZ ? 15 : maxLX;
                        for (int lx = xStart; lx <= xEnd; lx++) {
                            visitor.accept(lx, ly, lz, b);
                        }
                    }
                    continue;
                }
                if (fullXZ) {
                    for (int lx = 0; lx < 16; lx++) {
                        int id = (int) (w & 0xFL);
                        if ((matchMask & (1L << id)) != 0L) {
                            visitor.accept(lx, ly, lz, matchTable[id]);
                        }
                        w >>>= 4;
                    }
                } else {
                    w >>>= (minLX << 2);
                    for (int lx = minLX; lx <= maxLX; lx++) {
                        int id = (int) (w & 0xFL);
                        if ((matchMask & (1L << id)) != 0L) {
                            visitor.accept(lx, ly, lz, matchTable[id]);
                        }
                        w >>>= 4;
                    }
                }
            }
        }
    }

    private static void scanMultiGeneral(
            long[] raw,
            int bits,
            int paletteSize,
            long lowMatchMask,
            Block[] matchTable,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            MatchVisitor visitor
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
                Block matched = fitsInLongMask
                        ? (((lowMatchMask & (1L << id)) != 0L) ? matchTable[id] : null)
                        : (id < paletteSize ? matchTable[id] : null);
                if (matched == null) continue;
                for (int lane = 0; lane < laneLimit; lane++) {
                    int idx = baseIdx + lane;
                    int ly = idx >>> 8;
                    if ((yMask & (1 << ly)) != 0) {
                        int lz = (idx >>> 4) & 15;
                        int lx = idx & 15;
                        if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                            visitor.accept(lx, ly, lz, matched);
                        }
                    }
                }
                continue;
            }

            for (int lane = 0; lane < laneLimit; lane++) {
                int id = (int) (w & entryMask);
                Block matched = null;
                if (fitsInLongMask) {
                    if ((lowMatchMask & (1L << id)) != 0L) {
                        matched = matchTable[id];
                    }
                } else if (id < paletteSize) {
                    matched = matchTable[id];
                }
                if (matched != null) {
                    int idx = baseIdx + lane;
                    int ly = idx >>> 8;
                    if ((yMask & (1 << ly)) != 0) {
                        int lz = (idx >>> 4) & 15;
                        int lx = idx & 15;
                        if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                            visitor.accept(lx, ly, lz, matched);
                        }
                    }
                }
                w >>>= bits;
            }
        }
    }

    private static void scanGlobalPaletteRaw(
            long[] raw,
            int bits,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            boolean fullXZ,
            Set<Block> knownTargetBlocks,
            MatchVisitor visitor
    ) {
        Int2ObjectOpenHashMap<Block> stateIdToBlock = GLOBAL_STATE_MAP.get();
        int[] meta = LAST_GLOBAL_META.get();
        int singleStateId;
        Block singleBlock;
        if (LAST_GLOBAL_TARGETS.get() == knownTargetBlocks && meta[0] == knownTargetBlocks.size()) {
            singleStateId = meta[1];
            singleBlock = LAST_GLOBAL_SINGLE_BLOCK.get();
        } else {
            stateIdToBlock.clear();
            singleStateId = -1;
            singleBlock = null;
            for (Block block : knownTargetBlocks) {
                List<BlockState> states = block.getStateDefinition().getPossibleStates();
                for (int i = 0; i < states.size(); i++) {
                    int stateId = Block.getId(states.get(i));
                    stateIdToBlock.put(stateId, block);
                    singleStateId = stateId;
                    singleBlock = block;
                }
            }
            LAST_GLOBAL_TARGETS.set(knownTargetBlocks);
            meta[0] = knownTargetBlocks.size();
            meta[1] = singleStateId;
            LAST_GLOBAL_SINGLE_BLOCK.set(singleBlock);
        }
        if (stateIdToBlock.isEmpty()) return;

        if (stateIdToBlock.size() == 1 && bits >= 4 && singleStateId >= 0 && singleStateId < (1 << bits)) {
            scanSingleIdSwar(raw, bits, singleStateId, singleBlock, yMask, minLY, maxLY, minLX, maxLX, minLZ, maxLZ, fullXZ, visitor);
            return;
        }

        int valuesPerLong = 64 / bits;
        long entryMask = (1L << bits) - 1L;
        int activeSameBits = (valuesPerLong - 1) * bits;
        long sameMask = (1L << activeSameBits) - 1L;
        int minIdx = minLY << 8;
        int maxIdx = ((maxLY + 1) << 8) - 1;
        int startWord = minIdx / valuesPerLong;
        int endWord = Math.min(raw.length - 1, maxIdx / valuesPerLong);

        for (int wordIdx = startWord; wordIdx <= endWord; wordIdx++) {
            int baseIdx = wordIdx * valuesPerLong;
            int laneLimit = Math.min(valuesPerLong, SECTION_VOLUME - baseIdx);
            long w = raw[wordIdx];

            if (laneLimit == valuesPerLong && ((w ^ (w >>> bits)) & sameMask) == 0L) {
                int id = (int) (w & entryMask);
                Block matched = stateIdToBlock.get(id);
                if (matched == null) continue;
                for (int lane = 0; lane < laneLimit; lane++) {
                    int idx = baseIdx + lane;
                    int ly = idx >>> 8;
                    if ((yMask & (1 << ly)) != 0) {
                        int lz = (idx >>> 4) & 15;
                        int lx = idx & 15;
                        if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                            visitor.accept(lx, ly, lz, matched);
                        }
                    }
                }
                continue;
            }

            for (int lane = 0; lane < laneLimit; lane++) {
                int id = (int) (w & entryMask);
                Block matched = stateIdToBlock.get(id);
                if (matched != null) {
                    int idx = baseIdx + lane;
                    int ly = idx >>> 8;
                    if ((yMask & (1 << ly)) != 0) {
                        int lz = (idx >>> 4) & 15;
                        int lx = idx & 15;
                        if (fullXZ || (lx >= minLX && lx <= maxLX && lz >= minLZ && lz <= maxLZ)) {
                            visitor.accept(lx, ly, lz, matched);
                        }
                    }
                }
                w >>>= bits;
            }
        }
    }

    private static void scanFallback(
            LevelChunkSection section,
            int yMask,
            int minLY,
            int maxLY,
            int minLX,
            int maxLX,
            int minLZ,
            int maxLZ,
            Predicate<Block> blockMatcher,
            MatchVisitor visitor
    ) {
        for (int ly = minLY; ly <= maxLY; ly++) {
            if ((yMask & (1 << ly)) == 0) continue;
            for (int lz = minLZ; lz <= maxLZ; lz++) {
                for (int lx = minLX; lx <= maxLX; lx++) {
                    Block b = section.getBlockState(lx, ly, lz).getBlock();
                    if (blockMatcher.test(b)) {
                        visitor.accept(lx, ly, lz, b);
                    }
                }
            }
        }
    }

    /**
     * Reusable 8-slot direct-mapped section-cached target block/group matcher for BFS loops.
     * Supports both single blocks and linked block groups (e.g. Stone + Deepslate ore pairs)
     * with ZERO extra hot-loop cost (resolved once per chunk section into the 64-bit palette mask).
     */
    public static final class SectionTargetLookup {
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

            public boolean isAllTarget() {
                return this.allTarget;
            }

            /** Direct section-local target check (0 chunk/section math, 0 key packing, 0 epoch checks). */
            public boolean isLocalTarget(SectionTargetLookup owner, int lx, int ly, int lz) {
                if (!this.hasTarget) return false;
                if (this.allTarget) return true;
                if (this.useFallback) {
                    return owner.matchesState(this.section.getBlockState(lx, ly, lz));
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

                if (this.globalTargetIds != null) {
                    return this.globalTargetIds.contains(id);
                }
                if (this.wideTargetTable != null) {
                    return id < this.wideTargetTable.length && this.wideTargetTable[id];
                }
                return (this.lowTargetMask & (1L << id)) != 0L;
            }
        }

        private final CachedSection[] slots = new CachedSection[8];
        private final SectionDataRef<BlockState> dataRef = new SectionDataRef<>();

        private Level level;
        private Block targetBlock;
        private int targetGroupId;
        private int cropMaturityFilter; // 0 = ignore, 1 = mature only, 2 = immature only
        private IntOpenHashSet sharedGlobalTargetIds;
        private int minSectionY;
        private int maxSectionIndex;
        private int epoch = 0;

        public SectionTargetLookup() {
            for (int i = 0; i < slots.length; i++) {
                slots[i] = new CachedSection();
            }
        }

        private static long packSectionKey(int cx, int secIdx, int cz) {
            return (((long) cx & 0x3FFFFFFL) << 38)
                    | (((long) cz & 0x3FFFFFFL) << 12)
                    | (secIdx & 0xFFFL);
        }

        public void begin(Level level, Block targetBlock) {
            begin(level, targetBlock, VeinMiningLogic.getBlockGroupId(targetBlock), 0);
        }

        public void begin(Level level, Block targetBlock, int targetGroupId) {
            begin(level, targetBlock, targetGroupId, 0);
        }

        public void begin(Level level, Block targetBlock, int targetGroupId, int cropMaturityFilter) {
            this.level = level;
            this.targetBlock = targetBlock;
            this.targetGroupId = targetGroupId;
            this.cropMaturityFilter = cropMaturityFilter;
            this.sharedGlobalTargetIds = null;
            this.minSectionY = level.getMinSectionY();
            this.maxSectionIndex = level.getSectionsCount();
            this.epoch++;
            if (this.epoch == 0) {
                for (int i = 0; i < slots.length; i++) {
                    slots[i].epoch = 0;
                }
                this.epoch = 1;
            }
        }

        public void end() {
            int activeEpoch = this.epoch;
            for (int i = 0; i < slots.length; i++) {
                if (slots[i].epoch == activeEpoch) {
                    slots[i].clearRefs();
                }
            }
            this.level = null;
            this.targetBlock = null;
            this.targetGroupId = 0;
            this.cropMaturityFilter = 0;
            this.sharedGlobalTargetIds = null;
            this.dataRef.palette = null;
            this.dataRef.storage = null;
        }

        private boolean matchesState(BlockState state) {
            if (state == null) return false;
            Block b = state.getBlock();
            if (b != this.targetBlock && (this.targetGroupId <= 0 || VeinMiningLogic.getBlockGroupId(b) != this.targetGroupId)) {
                return false;
            }
            if (this.cropMaturityFilter != 0) {
                return VeinMiningLogic.matchesCropMaturity(state, this.cropMaturityFilter);
            }
            return true;
        }

        /** Resolves and caches the section slot containing {@code (x, y, z)}, or {@code null} if outside world Y bounds. */
        public CachedSection resolveSlot(int x, int y, int z) {
            int secIdx = (y >> 4) - this.minSectionY;
            if (secIdx < 0 || secIdx >= this.maxSectionIndex) {
                return null;
            }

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
            if (slot == null) {
                return false;
            }
            return slot.isLocalTarget(this, x & 15, y & 15, z & 15);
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
            if (chunk == null) {
                return;
            }
            LevelChunkSection[] sections = chunk.getSections();
            if (secIdx >= sections.length) {
                return;
            }
            LevelChunkSection section = sections[secIdx];
            slot.section = section;
            if (section == null || section.hasOnlyAir()) {
                return;
            }

            readSectionData(section.getStates(), this.dataRef);
            Palette<BlockState> palette = this.dataRef.palette;
            BitStorage storage = this.dataRef.storage;

            if (storage instanceof ZeroBitStorage) {
                BlockState only = palette.valueFor(0);
                if (only != null && matchesState(only)) {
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
                    Block[] groupBlocks = this.targetGroupId > 0
                            ? VeinMiningLogic.getGroupBlocks(this.targetGroupId)
                            : null;
                    if (groupBlocks != null && groupBlocks.length > 0) {
                        for (Block gb : groupBlocks) {
                            List<BlockState> states = gb.getStateDefinition().getPossibleStates();
                            for (int i = 0; i < states.size(); i++) {
                                BlockState st = states.get(i);
                                if (this.cropMaturityFilter == 0 || VeinMiningLogic.matchesCropMaturity(st, this.cropMaturityFilter)) {
                                    ids.add(Block.getId(st));
                                }
                            }
                        }
                    } else {
                        List<BlockState> states = this.targetBlock.getStateDefinition().getPossibleStates();
                        for (int i = 0; i < states.size(); i++) {
                            BlockState st = states.get(i);
                            if (this.cropMaturityFilter == 0 || VeinMiningLogic.matchesCropMaturity(st, this.cropMaturityFilter)) {
                                ids.add(Block.getId(st));
                            }
                        }
                    }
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
                    if (state != null && matchesState(state)) {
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
                    if (state != null && matchesState(state)) {
                        table[id] = true;
                        any = true;
                    }
                }
                slot.wideTargetTable = table;
                slot.hasTarget = any;
            }
        }
    }
}
