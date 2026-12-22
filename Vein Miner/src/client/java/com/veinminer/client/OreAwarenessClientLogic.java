package com.veinminer.client;

import com.veinminer.network.OreAwarenessPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.phys.Vec3;

public class OreAwarenessClientLogic {

    private static BlockPos targetPos = null;
    private static int interpolationTicks = 0;
    private static final int MAX_TICKS = 10;

    private static float startYaw;
    private static float startPitch;

    public static void reset() {
        targetPos = null;
        interpolationTicks = 0;
    }

    private static Direction facingTowards(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        double dx = fromX - toX;
        double dy = fromY - toY;
        double dz = fromZ - toZ;
        double ax = Math.abs(dx);
        double ay = Math.abs(dy);
        double az = Math.abs(dz);
        if (ay >= ax && ay >= az) {
            return dy >= 0 ? Direction.UP : Direction.DOWN;
        }
        if (ax >= az) {
            return dx >= 0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    public static void initialize() {
        ClientPlayNetworking.registerGlobalReceiver(OreAwarenessPayload.TYPE, (payload, context) -> {
            context.client().execute(() -> {
                LocalPlayer player = context.client().player;
                if (player == null || context.client().gui.screen() != null) return;

                targetPos = payload.pos();
                interpolationTicks = MAX_TICKS;
                startYaw = player.getYRot();
                startPitch = player.getXRot();
            });
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (targetPos == null) return;

            if (client.player == null || client.level == null || client.gui.screen() != null) {
                reset();
                return;
            }

            if (client.level.getBlockState(targetPos).isAir()) {
                reset();
                return;
            }

            if (interpolationTicks > 0) {
                Vec3 eyePos = client.player.getEyePosition();
                double targetX = targetPos.getX() + 0.5;
                double targetY = targetPos.getY() + 0.5;
                double targetZ = targetPos.getZ() + 0.5;

                double dX = targetX - eyePos.x;
                double dY = targetY - eyePos.y;
                double dZ = targetZ - eyePos.z;
                double distXZ = Math.sqrt(dX * dX + dZ * dZ);

                float liveTargetYaw = (float) (Math.toDegrees(Math.atan2(dZ, dX)) - 90.0);
                float liveTargetPitch = (float) (-Math.toDegrees(Math.atan2(dY, distXZ)));
                while (liveTargetYaw - startYaw > 180.0F) liveTargetYaw -= 360.0F;
                while (liveTargetYaw - startYaw < -180.0F) liveTargetYaw += 360.0F;

                float progress = 1.0f - ((float) interpolationTicks / MAX_TICKS);
                // Smooth step
                progress = progress * progress * (3 - 2 * progress);

                float currentYaw = startYaw + (liveTargetYaw - startYaw) * progress;
                float currentPitch = startPitch + (liveTargetPitch - startPitch) * progress;

                client.player.setYRot(currentYaw);
                client.player.setXRot(currentPitch);

                // Spawn particles using unsynchronized level random (avoids Math.random() lock)
                var rand = client.level.getRandom();
                for (int i = 0; i < 3; i++) {
                    client.level.addParticle(
                            DustParticleOptions.REDSTONE,
                            targetPos.getX() + rand.nextDouble(),
                            targetPos.getY() + rand.nextDouble(),
                            targetPos.getZ() + rand.nextDouble(),
                            0, 0, 0
                    );
                }

                interpolationTicks--;

                if (interpolationTicks == 0) {
                    client.player.setYRot(liveTargetYaw);
                    client.player.setXRot(liveTargetPitch);

                    if (client.gameMode != null && client.player.isWithinBlockInteractionRange(targetPos, 0.0)) {
                        client.gameMode.startDestroyBlock(targetPos, facingTowards(eyePos.x, eyePos.y, eyePos.z, targetX, targetY, targetZ));
                    }
                    reset();
                }
            }
        });
    }
}
