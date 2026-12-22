package com.lucaciuc.superbeacons.mixin;

import com.lucaciuc.superbeacons.SuperBeaconAccess;
import com.lucaciuc.superbeacons.SuperBeaconLogic;
import com.lucaciuc.superbeacons.SuperBeaconsPayloads;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(BeaconBlockEntity.class)
public abstract class BeaconBlockEntityMixin extends BlockEntity implements SuperBeaconAccess {
    @Shadow
    private int levels;

    @Shadow
    private Holder<MobEffect> primaryPower;

    @Shadow
    private Holder<MobEffect> secondaryPower;

    @Unique
    private int sbEffectMask = 0;

    @Unique
    private int sbChosenLevel = 5; // Global level, automatically clamped to sbMaxLevel

    @Unique
    private long sbEffectOverrides = 0L; // 3 bits per effect: 0 = follow Global, 1..5 = override level

    @Unique
    private int sbRange = 0;

    @Unique
    private int sbMaxLevel = 1;

    public BeaconBlockEntityMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Unique
    private void superbeacons$recomputePyramid(Level level, BlockPos pos) {
        SuperBeaconLogic.PyramidStats stats = SuperBeaconLogic.evaluatePyramid(level, pos, this.levels);
        this.sbRange = stats.range();
        this.sbMaxLevel = stats.maxLevel();
        if (this.sbEffectMask == 0 && (this.primaryPower != null || this.secondaryPower != null)) {
            this.sbEffectMask = SuperBeaconLogic.maskFromVanilla(this.primaryPower, this.secondaryPower);
        }
    }

    @Inject(method = "applyEffects", at = @At("HEAD"), cancellable = true)
    private static void superbeacons$applyMultiEffects(
            Level level,
            BlockPos pos,
            int levels,
            Holder<MobEffect> primary,
            Holder<MobEffect> secondary,
            CallbackInfo ci
    ) {
        if (level.isClientSide() || levels <= 0) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof BeaconBlockEntity beacon)) {
            return;
        }
        BeaconBlockEntityMixin mixin = (BeaconBlockEntityMixin) (Object) beacon;
        mixin.superbeacons$recomputePyramid(level, pos);

        int mask = mixin.sbEffectMask;
        if (mask == 0) {
            mask = SuperBeaconLogic.maskFromVanilla(primary, secondary);
        }
        if (mask == 0) {
            ci.cancel();
            return;
        }

        int range = Math.max(64, mixin.sbRange);
        int maxLevel = Math.max(1, mixin.sbMaxLevel);
        int globalLevel = Math.clamp(mixin.sbChosenLevel, 1, maxLevel);
        long overrides = mixin.sbEffectOverrides;
        // 320 ticks (16 seconds) prevents Night Vision 10-second flicker between 4-second Beacon pulses
        int durationTicks = 320;

        AABB box = new AABB(pos).inflate(range).expandTowards(0.0, level.getHeight(), 0.0);
        List<Player> players = level.getEntitiesOfClass(Player.class, box);

        for (Player player : players) {
            for (SuperBeaconLogic.EffectOption opt : SuperBeaconLogic.EFFECTS) {
                if ((mask & (1 << opt.index())) == 0) {
                    continue;
                }
                int effLevel = SuperBeaconLogic.getEffectiveLevel(opt, globalLevel, overrides, maxLevel);
                int amp = opt.scalable() ? (effLevel - 1) : 0;
                int dur = opt.instantPulse() ? 1 : durationTicks;
                player.addEffect(new MobEffectInstance(opt.effect(), dur, amp, true, true));
            }
        }
        ci.cancel();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private static void superbeacons$refreshStats(Level level, BlockPos pos, BlockState state, BeaconBlockEntity beacon, CallbackInfo ci) {
        if (!level.isClientSide() && level.getGameTime() % 80L == 0L) {
            BeaconBlockEntityMixin mixin = (BeaconBlockEntityMixin) (Object) beacon;
            mixin.superbeacons$recomputePyramid(level, pos);
            if (mixin.levels > 0 && !beacon.getBeamSections().isEmpty() && mixin.primaryPower == null && mixin.sbEffectMask != 0) {
                Holder<MobEffect> first = SuperBeaconLogic.firstEffectFromMask(mixin.sbEffectMask);
                if (first != null) {
                    mixin.primaryPower = first;
                }
            }
        }
    }

    @Inject(method = "createMenu", at = @At("RETURN"))
    private void superbeacons$syncOnOpen(int syncId, Inventory inv, Player player, CallbackInfoReturnable<AbstractContainerMenu> cir) {
        if (cir.getReturnValue() != null && player instanceof ServerPlayer serverPlayer && this.level != null) {
            superbeacons$recomputePyramid(this.level, this.worldPosition);
            superbeacons$syncToPlayer(serverPlayer);
        }
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void superbeacons$saveData(ValueOutput output, CallbackInfo ci) {
        output.putInt("superbeacons_mask", this.sbEffectMask);
        output.putInt("superbeacons_level", this.sbChosenLevel);
        output.putLong("superbeacons_overrides", this.sbEffectOverrides);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void superbeacons$loadData(ValueInput input, CallbackInfo ci) {
        this.sbEffectMask = input.getIntOr("superbeacons_mask", 0);
        this.sbChosenLevel = input.getIntOr("superbeacons_level", 5);
        this.sbEffectOverrides = input.getLongOr("superbeacons_overrides", 0L);
    }

    @Override
    public int superbeacons$getEffectMask() {
        return this.sbEffectMask;
    }

    @Override
    public int superbeacons$getChosenLevel() {
        return this.sbChosenLevel;
    }

    @Override
    public long superbeacons$getEffectOverrides() {
        return this.sbEffectOverrides;
    }

    @Override
    public int superbeacons$getRange() {
        return this.sbRange;
    }

    @Override
    public int superbeacons$getMaxLevel() {
        return this.sbMaxLevel;
    }

    @Override
    public int superbeacons$getLevels() {
        return this.levels;
    }

    @Override
    public void superbeacons$setConfiguration(int effectMask, int chosenLevel, long effectOverrides) {
        int maxLvl = Math.max(1, this.sbMaxLevel);
        this.sbEffectMask = effectMask & SuperBeaconLogic.ALL_EFFECTS_MASK;
        this.sbChosenLevel = Math.clamp(chosenLevel, 1, maxLvl);
        this.sbEffectOverrides = SuperBeaconLogic.sanitizeOverrides(effectOverrides, this.sbEffectMask, maxLvl);
        this.primaryPower = SuperBeaconLogic.firstEffectFromMask(this.sbEffectMask);
        this.secondaryPower = null;
        this.setChanged();
    }

    @Override
    public void superbeacons$syncToPlayer(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, SuperBeaconsPayloads.SyncSuperBeaconPayload.TYPE)) {
            int maxLvl = Math.max(1, this.sbMaxLevel);
            ServerPlayNetworking.send(player, new SuperBeaconsPayloads.SyncSuperBeaconPayload(
                    this.levels,
                    this.sbRange,
                    maxLvl,
                    this.sbEffectMask,
                    Math.clamp(this.sbChosenLevel, 1, maxLvl),
                    SuperBeaconLogic.sanitizeOverrides(this.sbEffectOverrides, this.sbEffectMask, maxLvl)
            ));
        }
    }
}
