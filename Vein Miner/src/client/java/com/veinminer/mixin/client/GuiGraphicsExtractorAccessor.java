package com.veinminer.mixin.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes the active {@link GuiRenderState} so the 3D Voxel Pattern Studio can submit
 * arbitrary shaded 2D-projected 3D voxel quads in a single batched GPU draw call.
 */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiGraphicsExtractorAccessor {
    @Accessor("guiRenderState")
    GuiRenderState veinminer$getGuiRenderState();
}
