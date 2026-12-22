package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Mob.class)
public abstract class MobEquipmentLuckMixin {
    /**
     * Raises armor spawn chance on mobs near lucky players so they carry better lootable gear.
     */
    @WrapOperation(
            method = "populateDefaultEquipmentSlots",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 0
            )
    )
    private float trueluck$boostArmorSpawnChance(RandomSource random, Operation<Float> original) {
        float roll = original.call(random);
        Mob self = (Mob) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 128.0);
        if (luck > 0.0f) {
            return Math.max(0.0f, roll - Math.min(0.45f, luck * 0.04f));
        }
        return roll;
    }

    /**
     * Nudges spawned armor material tier upward (leather -&gt; gold/chain/iron/diamond) near lucky players.
     */
    @WrapOperation(
            method = "populateDefaultEquipmentSlots",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Mob;getEquipmentForSlot(Lnet/minecraft/world/entity/EquipmentSlot;I)Lnet/minecraft/world/item/Item;"
            )
    )
    private Item trueluck$upgradeArmorTier(EquipmentSlot slot, int tier, Operation<Item> original) {
        Mob self = (Mob) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 128.0);
        if (luck > 0.0f && tier < 4) {
            float upgradeChance = Math.min(0.65f, luck * 0.06f);
            if (self.getRandom().nextFloat() < upgradeChance) {
                tier = Math.min(4, tier + 1);
            }
        }
        return original.call(slot, tier);
    }

    /**
     * Boosts chance for spawned mob weapons/armor to be enchanted near lucky players.
     */
    @ModifyVariable(method = "enchantSpawnedEquipment", at = @At("HEAD"), argsOnly = true, index = 4)
    private float trueluck$boostGearEnchantChance(float baseChance, ServerLevelAccessor level, EquipmentSlot slot, RandomSource random, float unused, DifficultyInstance difficulty) {
        Mob self = (Mob) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 128.0);
        if (luck > 0.0f) {
            return Math.min(0.95f, baseChance + luck * 0.05f);
        }
        return baseChance;
    }
}
