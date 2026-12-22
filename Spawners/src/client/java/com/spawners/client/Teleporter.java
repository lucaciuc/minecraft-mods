package com.spawners.client;

import com.spawners.data.DeathPoint;
import com.spawners.data.SpawnPoint;
import com.spawners.data.SpawnersManager;
import com.spawners.safety.SafeSpotFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/** Teleports the player to a saved spot (spawn point, death location or "Back"). */
public final class Teleporter {
    private Teleporter() {
    }

    /**
     * @param yaw   facing direction to restore, or null to keep the current one
     * @param pitch facing direction to restore, or null to keep the current one
     */
    public static void teleport(Minecraft minecraft, double x, double y, double z, String dimension, Float yaw, Float pitch) {
        var player = minecraft.player;
        if (player == null) return;

        Identifier dimId = dimension != null ? Identifier.tryParse(dimension) : null;
        if (dimId == null) {
            player.sendSystemMessage(Component.literal("§cCannot teleport: invalid dimension \"" + dimension + "\"."));
            return;
        }

        float yRot = (yaw != null && Float.isFinite(yaw)) ? yaw : player.getYRot();
        float xRot = (pitch != null && Float.isFinite(pitch)) ? pitch : player.getXRot();

        SpawnPoint previousPos = new SpawnPoint(
                "Back", "",
                player.getX(), player.getY(), player.getZ(),
                player.level().dimension().identifier().toString(),
                player.getYRot(), player.getXRot()
        );

        if (minecraft.hasSingleplayerServer() && minecraft.getSingleplayerServer() != null) {
            MinecraftServer server = minecraft.getSingleplayerServer();
            server.execute(() -> {
                try {
                    ServerPlayer serverPlayer = server.getPlayerList().getPlayer(player.getUUID());
                    if (serverPlayer == null) return;

                    ResourceKey<Level> dimensionKey = ResourceKey.create(Registries.DIMENSION, dimId);
                    ServerLevel destination = server.getLevel(dimensionKey);
                    if (destination == null) {
                        serverPlayer.sendSystemMessage(Component.literal("§cCannot teleport: dimension \"" + dimId + "\" is not loaded."));
                        return;
                    }

                    SpawnersManager.backPoint = previousPos;
                    // Clear accumulated fall distance so teleporting out of a fall doesn't kill the player on landing
                    serverPlayer.resetFallDistance();
                    Vec3 pos = new Vec3(x, y, z);
                    TeleportTransition transition = new TeleportTransition(
                            destination, pos, Vec3.ZERO, yRot, xRot, TeleportTransition.PLACE_PORTAL_TICKET
                    );
                    serverPlayer.teleport(transition);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
            return;
        }

        // Multiplayer fallback: format with Locale.ROOT fixed-point so small coordinates never emit scientific notation ("5.0E-4").
        SpawnersManager.backPoint = previousPos;
        String cmd = String.format(
                Locale.ROOT,
                "execute in %s run tp @s %.3f %.3f %.3f %.2f %.2f",
                dimId, x, y, z, yRot, xRot
        );
        player.connection.sendCommand(cmd);
    }

    public static void teleport(Minecraft minecraft, SpawnPoint spawn) {
        teleport(minecraft, spawn.getX(), spawn.getY(), spawn.getZ(), spawn.getDimension(), spawn.getYaw(), spawn.getPitch());
    }

    /**
     * Teleports to a recorded death with live safety verification and rescue for unsafe or legacy deaths
     * (e.g. End void, Nether lava, suffocation, changed terrain).
     *
     * @param forceOriginal if true (Shift+Click TP), teleports directly to the raw original death coordinates
     */
    public static void teleportToDeath(Minecraft minecraft, DeathPoint death, boolean forceOriginal) {
        var player = minecraft.player;
        if (player == null || death == null) return;

        if (forceOriginal) {
            teleport(minecraft, death.getOriginalX(), death.getOriginalY(), death.getOriginalZ(),
                    death.getDimension(), null, null);
            return;
        }

        Identifier dimId = Identifier.tryParse(death.getDimension());
        if (dimId == null) {
            player.sendSystemMessage(Component.literal("§cCannot teleport: invalid dimension \"" + death.getDimension() + "\"."));
            return;
        }

        float yRot = player.getYRot();
        float xRot = player.getXRot();
        SpawnPoint previousPos = new SpawnPoint(
                "Back", "",
                player.getX(), player.getY(), player.getZ(),
                player.level().dimension().identifier().toString(),
                yRot, xRot
        );

        double targetX = death.getX();
        double targetY = death.getY();
        double targetZ = death.getZ();
        double origX = death.getOriginalX();
        double origY = death.getOriginalY();
        double origZ = death.getOriginalZ();
        boolean hadCorrection = death.hasSafeCorrection();
        List<BlockPos> breadcrumbs = SafeBreadcrumbTracker.getBreadcrumbs(death.getDimension());

        if (minecraft.hasSingleplayerServer() && minecraft.getSingleplayerServer() != null) {
            MinecraftServer server = minecraft.getSingleplayerServer();
            server.execute(() -> {
                try {
                    ServerPlayer serverPlayer = server.getPlayerList().getPlayer(player.getUUID());
                    if (serverPlayer == null) return;

                    ResourceKey<Level> dimensionKey = ResourceKey.create(Registries.DIMENSION, dimId);
                    ServerLevel destination = server.getLevel(dimensionKey);
                    if (destination == null) {
                        serverPlayer.sendSystemMessage(Component.literal("§cCannot teleport: dimension \"" + dimId + "\" is not loaded."));
                        return;
                    }

                    // Ensure the target chunk is loaded so we can verify real blocks right now.
                    destination.getChunk(((int) Math.floor(targetX)) >> 4, ((int) Math.floor(targetZ)) >> 4);

                    if (SafeSpotFinder.isExactSpotSafe(destination, targetX, targetY, targetZ)) {
                        executeSafeServerTeleport(serverPlayer, destination, previousPos, targetX, targetY, targetZ, yRot, xRot);
                        if (hadCorrection) {
                            serverPlayer.sendSystemMessage(Component.literal(
                                    "§a[Spawners] Teleported to safe landing " + SpawnPoint.coordsLabel(targetX, targetY, targetZ)
                                            + " §7[orig: " + SpawnPoint.coordsRaw(origX, origY, origZ) + "]"
                            ));
                        }
                        return;
                    }

                    // Target is unsafe (legacy void/lava death or terrain changed): search for the nearest safe spot!
                    SafeSpotFinder.SafeResult rescue = SafeSpotFinder.findSafeLanding(
                            destination, origX, origY, origZ, breadcrumbs, true
                    );
                    if (rescue.foundSafe()) {
                        executeSafeServerTeleport(serverPlayer, destination, previousPos,
                                rescue.x(), rescue.y(), rescue.z(), yRot, xRot);
                        String reason = rescue.unsafeReason() != null ? rescue.unsafeReason() : "Unsafe";
                        serverPlayer.sendSystemMessage(Component.literal(
                                "§e[Spawners] Death spot was unsafe (" + reason + ") — teleported to safe landing "
                                        + SpawnPoint.coordsLabel(rescue.x(), rescue.y(), rescue.z())
                                        + " §7[orig: " + SpawnPoint.coordsRaw(origX, origY, origZ) + "]"
                        ));
                        // Persist the upgraded safe landing so legacy entries permanently display [orig: ...]
                        minecraft.execute(() -> {
                            if (SpawnersManager.isWorldLoaded() && SpawnersManager.deaths.contains(death)) {
                                death.applySafeLanding(rescue.x(), rescue.y(), rescue.z(), reason);
                                SpawnersManager.saveDeaths();
                            }
                        });
                    } else {
                        String reason = rescue.unsafeReason() != null ? rescue.unsafeReason() : "Unsafe";
                        serverPlayer.sendSystemMessage(Component.literal(
                                "§c[Spawners] Death spot " + SpawnPoint.coordsLabel(origX, origY, origZ)
                                        + " is unsafe (" + reason + ") and no safe landing was found nearby. "
                                        + "Hold Shift + click TP to force teleport."
                        ));
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
            return;
        }

        // Multiplayer: verify client-side if we're in the same dimension and the target chunk is loaded.
        Level clientLevel = minecraft.level;
        if (clientLevel != null && clientLevel.dimension().identifier().toString().equals(death.getDimension())
                && clientLevel.hasChunk(((int) Math.floor(targetX)) >> 4, ((int) Math.floor(targetZ)) >> 4)) {
            if (!SafeSpotFinder.isExactSpotSafe(clientLevel, targetX, targetY, targetZ)) {
                SafeSpotFinder.SafeResult rescue = SafeSpotFinder.findSafeLanding(
                        clientLevel, origX, origY, origZ, breadcrumbs, false
                );
                if (rescue.foundSafe()) {
                    String reason = rescue.unsafeReason() != null ? rescue.unsafeReason() : "Unsafe";
                    death.applySafeLanding(rescue.x(), rescue.y(), rescue.z(), reason);
                    SpawnersManager.saveDeaths();
                    player.sendSystemMessage(Component.literal(
                            "§e[Spawners] Death spot was unsafe (" + reason + ") — teleporting to safe landing "
                                    + SpawnPoint.coordsLabel(rescue.x(), rescue.y(), rescue.z())
                    ));
                    teleport(minecraft, rescue.x(), rescue.y(), rescue.z(), death.getDimension(), null, null);
                    return;
                } else {
                    String reason = rescue.unsafeReason() != null ? rescue.unsafeReason() : "Unsafe";
                    player.sendSystemMessage(Component.literal(
                            "§c[Spawners] Death spot " + SpawnPoint.coordsLabel(origX, origY, origZ)
                                    + " is unsafe (" + reason + ") and no safe landing is loaded nearby. "
                                    + "Hold Shift + click TP to force teleport."
                    ));
                    return;
                }
            }
        } else if (!hadCorrection && targetY < -64.0) {
            player.sendSystemMessage(Component.literal(
                    "§c[Spawners] Death spot " + SpawnPoint.coordsLabel(origX, origY, origZ)
                            + " is in the Void and has no saved safe landing. Hold Shift + click TP to force teleport."
            ));
            return;
        }

        teleport(minecraft, targetX, targetY, targetZ, death.getDimension(), null, null);
    }

    private static void executeSafeServerTeleport(
            ServerPlayer serverPlayer, ServerLevel destination, SpawnPoint previousPos,
            double x, double y, double z, float yRot, float xRot
    ) {
        SpawnersManager.backPoint = previousPos;
        serverPlayer.resetFallDistance();
        serverPlayer.clearFire();
        Vec3 pos = new Vec3(x, y, z);
        TeleportTransition transition = new TeleportTransition(
                destination, pos, Vec3.ZERO, yRot, xRot, TeleportTransition.PLACE_PORTAL_TICKET
        );
        serverPlayer.teleport(transition);
    }
}
