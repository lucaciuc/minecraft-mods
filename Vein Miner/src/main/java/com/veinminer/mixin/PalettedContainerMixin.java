package com.veinminer.mixin;

import com.veinminer.PalettedContainerAccess;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(PalettedContainer.class)
public abstract class PalettedContainerMixin<T> implements PalettedContainerAccess<T> {
    @Shadow
    private volatile PalettedContainer.Data<T> data;

    @Override
    public void veinminer$readData(SectionDataRef<T> out) {
        PalettedContainer.Data<T> snapshot = this.data;
        out.palette = snapshot.palette();
        out.storage = snapshot.storage();
    }
}
