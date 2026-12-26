package com.lucaciuc.rarehorsebreeding.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.rarehorsebreeding.client.BabyModelRenderer;
import net.minecraft.client.model.animal.camel.BabyCamelModel;
import net.minecraft.client.model.animal.camel.CamelModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.CamelHuskRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.CamelRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.animal.camel.Camel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CamelHuskRenderer.class)
public abstract class CamelHuskRendererMixin extends MobRenderer<Camel, CamelRenderState, CamelModel> implements BabyModelRenderer {
    @Unique
    private static final Identifier rarehorsebreeding$BABY = Identifier.fromNamespaceAndPath("rarehorsebreeding", "textures/entity/camel_husk_baby.png");

    @Unique
    private CamelModel rarehorsebreeding$adultModel;
    @Unique
    private CamelModel rarehorsebreeding$babyModel;

    protected CamelHuskRendererMixin(EntityRendererProvider.Context context, CamelModel model, float shadow) {
        super(context, model, shadow);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void rarehorsebreeding$bakeBaby(EntityRendererProvider.Context context, CallbackInfo ci) {
        this.rarehorsebreeding$adultModel = this.model;
        this.rarehorsebreeding$babyModel = new BabyCamelModel(context.bakeLayer(ModelLayers.CAMEL_BABY));
    }

    @Override
    public void rarehorsebreeding$useModelFor(boolean baby) {
        this.model = baby ? this.rarehorsebreeding$babyModel : this.rarehorsebreeding$adultModel;
    }

    @ModifyReturnValue(
            method = "getTextureLocation(Lnet/minecraft/client/renderer/entity/state/CamelRenderState;)Lnet/minecraft/resources/Identifier;",
            at = @At("RETURN")
    )
    private Identifier rarehorsebreeding$babyTexture(Identifier adult, CamelRenderState state) {
        return state.isBaby ? rarehorsebreeding$BABY : adult;
    }
}
