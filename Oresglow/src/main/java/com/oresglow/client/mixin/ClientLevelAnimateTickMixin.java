package com.oresglow.client.mixin;

import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Spawns delicate, ore-colored crystal glimmer sparkles off exposed ore faces in caves.
 * Piggybacks on vanilla ClientLevel.doAnimateTick (zero extra scanning, zero FPS impact).
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelAnimateTickMixin {
    @Inject(method = "doAnimateTick", at = @At("TAIL"))
    private void oresglow$spawnCrystalGlimmer(
            int centerX,
            int centerY,
            int centerZ,
            int radius,
            RandomSource random,
            Block markerBlock,
            BlockPos.MutableBlockPos cursor,
            CallbackInfo ci
    ) {
        if (!OresglowState.enabled || !OresglowState.sparkles) {
            return;
        }
        ClientLevel self = (ClientLevel) (Object) this;
        BlockState state = self.getBlockState(cursor);
        if (!OresglowCache.isGlowing(state)) {
            return;
        }

        OresglowState.OreCategory cat = OresglowCache.getCategory(state);
        // Coal sparkles very rarely; precious gems (Diamond, Emerald, Debris, Amethyst) twinkle a touch more often.
        int rarity = (cat == OresglowState.OreCategory.COAL) ? 10
                : (cat == OresglowState.OreCategory.DIAMOND
                || cat == OresglowState.OreCategory.EMERALD
                || cat == OresglowState.OreCategory.ANCIENT_DEBRIS
                || cat == OresglowState.OreCategory.AMETHYST) ? 2 : 4;
        if (random.nextInt(rarity) != 0) {
            return;
        }

        // Only emit from an exposed air/water face so particles never waste cycles inside solid stone
        Direction face = Direction.getRandom(random);
        BlockState neighbor = self.getBlockState(cursor.relative(face));
        if (neighbor.isSolidRender()) {
            return;
        }

        double px = cursor.getX() + 0.5 + (face.getStepX() != 0 ? face.getStepX() * 0.54 : (random.nextDouble() - 0.5) * 0.85);
        double py = cursor.getY() + 0.5 + (face.getStepY() != 0 ? face.getStepY() * 0.54 : (random.nextDouble() - 0.5) * 0.85);
        double pz = cursor.getZ() + 0.5 + (face.getStepZ() != 0 ? face.getStepZ() * 0.54 : (random.nextDouble() - 0.5) * 0.85);

        int color = OresglowCache.pickSparkleColor(state, random);
        float scale = 0.36f + random.nextFloat() * 0.16f;
        self.addParticle(new DustParticleOptions(color, scale), px, py, pz, 0.0, 0.008, 0.0);
    }
}
