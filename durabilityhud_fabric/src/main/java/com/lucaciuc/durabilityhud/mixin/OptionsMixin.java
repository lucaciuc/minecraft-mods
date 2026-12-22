package com.lucaciuc.durabilityhud.mixin;

import com.lucaciuc.durabilityhud.DurabilityHudModClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;

@Mixin(Options.class)
public abstract class OptionsMixin {
    @Mutable
    @Final
    @Shadow
    public KeyMapping[] keyMappings;

    @Inject(method = "load", at = @At("HEAD"))
    private void durabilityhud$registerKeyMappings(CallbackInfo ci) {
        KeyMapping editorKey = DurabilityHudModClient.getOpenEditorKey();
        for (KeyMapping existing : this.keyMappings) {
            if (existing == editorKey || existing.getName().equals(editorKey.getName())) {
                return;
            }
        }
        KeyMapping[] expanded = Arrays.copyOf(this.keyMappings, this.keyMappings.length + 1);
        expanded[this.keyMappings.length] = editorKey;
        this.keyMappings = expanded;
    }
}
