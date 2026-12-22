package com.treeminer;

import net.minecraft.util.BitStorage;
import net.minecraft.world.level.chunk.Palette;

/**
 * Zero-allocation read-only access to a {@link net.minecraft.world.level.chunk.PalettedContainer}'s
 * current {@link Palette} and {@link BitStorage} snapshot.
 */
public interface PalettedContainerAccess<T> {
    final class SectionDataRef<T> {
        public Palette<T> palette;
        public BitStorage storage;
    }

    void treeminer$readData(SectionDataRef<T> out);
}
