package com.treeminer.mixin;

import com.treeminer.PalettedContainerAccess;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(PalettedContainer.class)
public abstract class PalettedContainerMixin<T> implements PalettedContainerAccess<T> {
    @Shadow
    private volatile PalettedContainer.Data<T> data;

    @Override
    public void treeminer$readData(SectionDataRef<T> out) {
        PalettedContainer.Data<T> snapshot = this.data;
        out.palette = snapshot.palette();
        out.storage = snapshot.storage();
    }
}
