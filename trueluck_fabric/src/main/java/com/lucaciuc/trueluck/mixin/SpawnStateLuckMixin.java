package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.SpawnStateLuckAccess;
import com.lucaciuc.trueluck.TrueLuckHelper;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NaturalSpawner.SpawnState.class)
public abstract class SpawnStateLuckMixin implements SpawnStateLuckAccess {
    @Shadow
    @Final
    private int spawnableChunkCount;

    @Shadow
    @Final
    private Object2IntOpenHashMap<MobCategory> mobCategoryCounts;

    @Unique
    private int trueluck$monsterCapBonus = 0;

    @Override
    public void trueluck$setMonsterCapBonus(int bonus) {
        this.trueluck$monsterCapBonus = Math.max(0, bonus);
    }

    @Override
    public int trueluck$getMonsterCapBonus() {
        return this.trueluck$monsterCapBonus;
    }

    /**
     * Relaxes biome spawn_costs energy budgets (e.g. Soul Sand Valley Skeleton/Ghast limit)
     * near lucky players.
     */
    @WrapOperation(
            method = "canSpawn",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/biome/MobSpawnSettings$MobSpawnCost;energyBudget()D"
            )
    )
    private double trueluck$relaxSpawnCostBudget(
            MobSpawnSettings.MobSpawnCost cost,
            Operation<Double> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        double base = original.call(cost);
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 128.0);
        if (luck > 0.0f) {
            double clamped = Math.min(luck, 20.0f);
            return base * (1.0 + clamped * 0.25); // Luck X: 0.15 -> 0.525
        }
        return base;
    }

    @WrapOperation(
            method = "canSpawn",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/biome/MobSpawnSettings$MobSpawnCost;charge()D"
            )
    )
    private double trueluck$reduceSpawnCharge(
            MobSpawnSettings.MobSpawnCost cost,
            Operation<Double> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        double base = original.call(cost);
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 128.0);
        if (luck > 0.0f) {
            double clamped = Math.min(luck, 20.0f);
            return base / (1.0 + clamped * 0.15);
        }
        return base;
    }

    /**
     * Grants a modest hostile mob cap boost (e.g. 70 -&gt; 100 at Luck X) so adjacent biomes
     * don't completely starve spawns in your area.
     */
    @Inject(method = "canSpawnForCategoryGlobal", at = @At("HEAD"), cancellable = true)
    private void trueluck$boostMonsterCap(MobCategory category, CallbackInfoReturnable<Boolean> cir) {
        if (category == MobCategory.MONSTER && this.trueluck$monsterCapBonus > 0) {
            int baseCap = category.getMaxInstancesPerChunk() * this.spawnableChunkCount / 289; // 17 * 17 = NaturalSpawner.MAGIC_NUMBER
            int boostedCap = baseCap + this.trueluck$monsterCapBonus;
            cir.setReturnValue(this.mobCategoryCounts.getInt(category) < boostedCap);
        }
    }
}
