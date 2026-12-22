package com.spawners.client;

import com.spawners.data.DeathPoint;
import com.spawners.data.SpawnersManager;
import com.spawners.mixin.DeathScreenAccessor;
import com.spawners.safety.SafeSpotFinder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Optional;

/**
 * Records where the player dies, from two sources:
 * - the death screen opening: immediate, and it carries the death message;
 * - the server's "last death location" changing: catches deaths with doImmediateRespawn on (no death screen).
 *
 * When a death happens in an unsafe spot (End void, lava, suffocation, mid-air, etc.), finds the nearest
 * safe landing spot (combining 3D surroundings scan + passive safe-ground breadcrumbs) and stores the safe
 * location as the main TP target while preserving the original death coordinates in brackets.
 */
public final class DeathTracker {
    private static Optional<GlobalPos> lastSeenDeath = Optional.empty();
    private static boolean primed = false;
    private static boolean sawAlive = false;
    private static int ticksSinceJoin = 0;
    private static Screen lastRecordedDeathScreen = null;

    private DeathTracker() {
    }

    public static void onWorldJoined() {
        lastSeenDeath = Optional.empty();
        primed = false;
        sawAlive = false;
        ticksSinceJoin = 0;
        lastRecordedDeathScreen = null;
    }

    public static void onWorldDisconnected() {
        lastSeenDeath = Optional.empty();
        primed = false;
        sawAlive = false;
        ticksSinceJoin = 0;
        lastRecordedDeathScreen = null;
    }

    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof DeathScreen && client.player != null && SpawnersManager.isWorldLoaded()) {
                // Window resize / fullscreen toggle re-initializes the same DeathScreen instance
                if (screen == lastRecordedDeathScreen) {
                    return;
                }

                var player = client.player;
                String dim = player.level().dimension().identifier().toString();
                double x = player.getX();
                double y = player.getY();
                double z = player.getZ();

                // Joining a world while already dead (disconnected on DeathScreen in an earlier session)
                if (!sawAlive && ticksSinceJoin < 10
                        && !SpawnersManager.deaths.isEmpty()
                        && SpawnersManager.deaths.get(0).isNear(dim, x, y, z, 4.0)) {
                    lastRecordedDeathScreen = screen;
                    return;
                }

                lastRecordedDeathScreen = screen;
                Component cause = ((DeathScreenAccessor) screen).spawners$getCauseOfDeath();
                recordWithSafeLanding(client, player.level(), x, y, z, dim, cause != null ? cause.getString() : null);
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || !SpawnersManager.isWorldLoaded()) return;

            ticksSinceJoin++;
            if (client.player.isAlive() && !client.player.isDeadOrDying()) {
                sawAlive = true;
                lastRecordedDeathScreen = null;
            }

            Optional<GlobalPos> current = client.player.getLastDeathLocation();
            if (!primed) {
                lastSeenDeath = current;
                // Wait 20 ticks (~1s) for multiplayer entity data to finish syncing any old death from prior sessions
                if (ticksSinceJoin >= 20) {
                    primed = true;
                }
                return;
            }

            if (!current.equals(lastSeenDeath)) {
                lastSeenDeath = current;
                current.ifPresent(death -> {
                    String dim = death.dimension().identifier().toString();
                    double x = death.pos().getX() + 0.5;
                    double y = death.pos().getY();
                    double z = death.pos().getZ() + 0.5;
                    Level matchingClientLevel = (client.level != null
                            && client.level.dimension().identifier().toString().equals(dim))
                            ? client.level
                            : null;
                    recordWithSafeLanding(client, matchingClientLevel, x, y, z, dim, null);
                });
            }
        });
    }

    private static void recordWithSafeLanding(
            Minecraft client, Level clientLevelInDim,
            double origX, double origY, double origZ,
            String dim, String cause
    ) {
        List<BlockPos> breadcrumbs = SafeBreadcrumbTracker.getBreadcrumbs(dim);
        SafeSpotFinder.SafeResult result = SafeSpotFinder.findSafeLanding(
                clientLevelInDim, origX, origY, origZ, breadcrumbs, false
        );

        DeathPoint recorded;
        if (!result.alreadySafe() && result.foundSafe()) {
            recorded = SpawnersManager.recordDeath(
                    result.x(), result.y(), result.z(),
                    dim, cause,
                    origX, origY, origZ, result.unsafeReason()
            );
        } else {
            recorded = SpawnersManager.recordDeath(origX, origY, origZ, dim, cause);
        }

        // In singleplayer, if we couldn't verify client-side (e.g. doImmediateRespawn switched dimensions,
        // or an End void death had no loaded island in client range), asynchronously refine on the ServerLevel!
        boolean needsServerRefinement = recorded != null
                && !recorded.hasSafeCorrection()
                && (clientLevelInDim == null || (!result.alreadySafe() && !result.foundSafe()));
        if (needsServerRefinement && client.hasSingleplayerServer() && client.getSingleplayerServer() != null) {
            refineOnIntegratedServer(client, recorded, dim, origX, origY, origZ, breadcrumbs);
        }
    }

    private static void refineOnIntegratedServer(
            Minecraft client, DeathPoint targetDeath,
            String dim, double origX, double origY, double origZ,
            List<BlockPos> breadcrumbs
    ) {
        MinecraftServer server = client.getSingleplayerServer();
        Identifier dimId = Identifier.tryParse(dim);
        if (server == null || dimId == null) return;

        server.execute(() -> {
            try {
                ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimId);
                ServerLevel serverLevel = server.getLevel(key);
                if (serverLevel == null) return;

                SafeSpotFinder.SafeResult serverResult = SafeSpotFinder.findSafeLanding(
                        serverLevel, origX, origY, origZ, breadcrumbs, true
                );
                if (!serverResult.alreadySafe() && serverResult.foundSafe()) {
                    client.execute(() -> {
                        if (SpawnersManager.isWorldLoaded() && SpawnersManager.deaths.contains(targetDeath)) {
                            targetDeath.applySafeLanding(
                                    serverResult.x(), serverResult.y(), serverResult.z(),
                                    serverResult.unsafeReason()
                            );
                            SpawnersManager.saveDeaths();
                        }
                    });
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }
}
