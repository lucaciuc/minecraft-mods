package com.lucaciuc.raidcall;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Raid Call 1.0.0 by lucaciuc (zero mixins).
 * <p>
 * Commands/triggers:
 * <ul>
 *   <li>{@code /raidcall} — summons every living entity in the active raid (including riders/mounts
 *       kept intact and Evoker-owned Vexes) into a safe ring around you.</li>
 *   <li>{@code Sneak + Right-Click} with any Goat Horn during a raid — same instant summon.</li>
 * </ul>
 */
public final class RaidCallMod implements ModInitializer {
    private static final int MAX_RAID_SEARCH_DIST = 512;
    private static final int GLOW_DURATION_TICKS = 200; // 10 seconds

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("raidcall")
                        .executes(ctx -> {
                            if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                                return callRaidToPlayer(sp);
                            }
                            ctx.getSource().sendFailure(Component.literal("Only players can run /raidcall."));
                            return 0;
                        })));

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!player.isShiftKeyDown()) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
            if (!stack.is(Items.GOAT_HORN)) {
                return InteractionResult.PASS;
            }
            if (level.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp) {
                Raid raid = findActiveRaid(sp.level(), sp.blockPosition());
                if (raid != null) {
                    callRaidToPlayer(sp);
                    return InteractionResult.SUCCESS;
                }
            }
            return InteractionResult.PASS;
        });
    }

    private static Raid findActiveRaid(ServerLevel level, BlockPos pos) {
        Raid raid = level.getRaidAt(pos);
        if (raid != null && raid.isActive()) {
            return raid;
        }
        return level.getRaids().getNearbyRaid(pos, MAX_RAID_SEARCH_DIST * MAX_RAID_SEARCH_DIST);
    }

    private static int callRaidToPlayer(ServerPlayer player) {
        ServerLevel level = player.level();
        BlockPos playerPos = player.blockPosition();
        Raid raid = findActiveRaid(level, playerPos);

        if (raid == null) {
            player.sendOverlayMessage(Component.literal("No active raid found within " + MAX_RAID_SEARCH_DIST + " blocks.")
                    .withStyle(ChatFormatting.YELLOW));
            return 0;
        }

        Set<Raider> raiders = raid.getAllRaiders();
        Set<UUID> raiderUuids = new HashSet<>();
        List<Mob> summonedMobs = new ArrayList<>();
        Set<Entity> rootsToMove = new LinkedHashSet<>();

        for (Raider raider : raiders) {
            if (raider == null || !raider.isAlive() || raider.isRemoved()) continue;
            raiderUuids.add(raider.getUUID());
            summonedMobs.add(raider);
            Entity root = raider.getRootVehicle();
            rootsToMove.add(root);
        }

        // Also pull in any living Vexes summoned by this raid's Evokers
        if (!raiderUuids.isEmpty()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Vex vex && vex.isAlive() && !vex.isRemoved()) {
                    LivingEntity owner = vex.getOwner();
                    if (owner != null && raiderUuids.contains(owner.getUUID())) {
                        summonedMobs.add(vex);
                        rootsToMove.add(vex.getRootVehicle());
                    }
                }
            }
        }

        if (rootsToMove.isEmpty()) {
            String msg = raid.isBetweenWaves()
                    ? "Raid wave is still preparing — wait for the horn and try again!"
                    : "No living raid entities found right now.";
            player.sendOverlayMessage(Component.literal(msg).withStyle(ChatFormatting.YELLOW));
            return 0;
        }

        boolean aggroPlayer = !player.isCreative() && !player.isSpectator();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        int total = rootsToMove.size();
        int idx = 0;
        Map<String, Integer> typeCounts = new LinkedHashMap<>();

        for (Entity root : rootsToMove) {
            double angle = (Math.PI * 2.0 * idx) / Math.max(1, total);
            double radius = total <= 6 ? 5.0 : Math.min(8.5, 4.5 + total * 0.25);
            double passengerH = 0.0;
            for (Entity p : root.getPassengers()) {
                passengerH = Math.max(passengerH, p.getBbHeight());
            }
            int heightNeeded = Math.max(2, Math.min(4, (int) Math.ceil(root.getBbHeight() + passengerH)));
            double[] dest;
            if (root instanceof Vex) {
                dest = new double[]{px + Math.cos(angle) * radius, py + 2.0, pz + Math.sin(angle) * radius};
            } else {
                dest = findSafeSpot(level, px, py, pz, angle, radius, heightNeeded);
            }

            float yawToPlayer = (float) (Math.toDegrees(Math.atan2(pz - dest[2], px - dest[0])) - 90.0);
            root.setDeltaMovement(0.0, 0.0, 0.0);
            root.teleportTo(level, dest[0], dest[1], dest[2], Set.of(), yawToPlayer, 0.0F, false);
            level.sendParticles(ParticleTypes.CLOUD, dest[0], dest[1] + 0.8, dest[2], 6, 0.3, 0.4, 0.3, 0.02);
            idx++;
        }

        for (Mob mob : summonedMobs) {
            mob.getNavigation().stop();
            mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, GLOW_DURATION_TICKS, 0, false, false, false));
            if (aggroPlayer) {
                mob.setTarget(player);
            }
            String name = mob.getType().getDescription().getString();
            typeCounts.merge(name, 1, Integer::sum);
        }

        level.playSound(null, playerPos, SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.9F, 1.15F);

        StringBuilder summary = new StringBuilder();
        int shown = 0;
        for (Map.Entry<String, Integer> e : typeCounts.entrySet()) {
            if (shown++ > 0) summary.append(", ");
            summary.append(e.getValue()).append(' ').append(e.getKey());
        }
        String text = "Called " + summonedMobs.size() + " raid "
                + (summonedMobs.size() == 1 ? "entity" : "entities") + " (" + summary + ")!";
        player.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.GOLD));
        return summonedMobs.size();
    }

    private static double[] findSafeSpot(ServerLevel level, double px, double py, double pz,
                                         double baseAngle, double baseRadius, int heightNeeded) {
        double[] radii = {baseRadius, Math.max(3.0, baseRadius - 1.8), 2.5};
        double[] angleOffsets = {0.0, 0.35, -0.35, 0.7, -0.7};

        int baseY = (int) Math.floor(py);
        int minY = level.getMinY() + 1;
        int maxY = level.getMaxY() - heightNeeded - 1;

        for (double r : radii) {
            for (double aOff : angleOffsets) {
                int bx = (int) Math.floor(px + Math.cos(baseAngle + aOff) * r);
                int bz = (int) Math.floor(pz + Math.sin(baseAngle + aOff) * r);
                for (int dy = 0; dy <= 6; dy++) {
                    int[] ys = (dy == 0) ? new int[]{baseY} : new int[]{baseY + dy, baseY - dy};
                    for (int y : ys) {
                        if (y < minY || y > maxY) continue;
                        if (isSafeStandingPos(level, bx, y, bz, heightNeeded)) {
                            return new double[]{bx + 0.5, y, bz + 0.5};
                        }
                    }
                }
            }
        }
        return new double[]{px + Math.cos(baseAngle) * 3.0, py, pz + Math.sin(baseAngle) * 3.0};
    }

    private static boolean isSafeStandingPos(ServerLevel level, int x, int y, int z, int heightNeeded) {
        BlockPos floorPos = new BlockPos(x, y - 1, z);
        BlockState floor = level.getBlockState(floorPos);
        if (floor.isAir() || floor.is(Blocks.LAVA) || floor.is(Blocks.FIRE) || floor.is(Blocks.MAGMA_BLOCK)) {
            return false;
        }
        if (floor.getCollisionShape(level, floorPos).isEmpty()) {
            return false;
        }
        for (int h = 0; h < heightNeeded; h++) {
            BlockPos bodyPos = new BlockPos(x, y + h, z);
            BlockState body = level.getBlockState(bodyPos);
            if (!body.getCollisionShape(level, bodyPos).isEmpty() || body.is(Blocks.LAVA) || body.is(Blocks.FIRE)) {
                return false;
            }
        }
        return true;
    }
}
