package com.tradepredictor;

import com.tradepredictor.model.TargetBook;
import com.tradepredictor.network.RequestPredictionPayload;
import com.tradepredictor.network.TradePredictionPayload;
import com.tradepredictor.prediction.LibrarianPredictorEngine;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TradePredictorMod implements ModInitializer {
    public static final String MOD_ID = "tradepredictor";

    private static final class PlayerTrackerState {
        int maxSearchRolls = 2000;
        int previewCount = 15;
        List<TargetBook> targets = List.of(new TargetBook("minecraft:mending", 1, 64, true));
        long lastSeedLo = 0L;
        long lastSeedHi = 0L;
        boolean hasSent = false;
        String lastNearbySig = "";
        float lastLuck = 0.0f;
        boolean forceDirty = true;
    }

    private static final Map<UUID, PlayerTrackerState> PLAYER_STATES = new ConcurrentHashMap<>();
    private static int tickCounter = 0;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(TradePredictionPayload.TYPE, TradePredictionPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RequestPredictionPayload.TYPE, RequestPredictionPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(RequestPredictionPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> {
                PlayerTrackerState st = PLAYER_STATES.computeIfAbsent(player.getUUID(), id -> new PlayerTrackerState());
                st.maxSearchRolls = payload.maxSearchRolls();
                st.previewCount = payload.previewCount();
                st.targets = payload.targets();
                st.forceDirty = true;
                syncPlayerIfNeeded(context.server(), player, st);
            });
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            PlayerTrackerState st = PLAYER_STATES.computeIfAbsent(player.getUUID(), id -> new PlayerTrackerState());
            st.forceDirty = true;
            server.execute(() -> syncPlayerIfNeeded(server, player, st));
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                PLAYER_STATES.remove(handler.getPlayer().getUUID()));

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PLAYER_STATES.clear();
            LibrarianPredictorEngine.clearCache(server);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if ((tickCounter++ & 1) != 0) {
                return; // Check every 2 ticks (10x/sec) for instant feel with zero overhead
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PlayerTrackerState st = PLAYER_STATES.get(player.getUUID());
                if (st != null) {
                    syncPlayerIfNeeded(server, player, st);
                }
            }
        });
    }

    private static void syncPlayerIfNeeded(MinecraftServer server, ServerPlayer player, PlayerTrackerState st) {
        if (!ServerPlayNetworking.canSend(player, TradePredictionPayload.TYPE)) {
            return;
        }
        LibrarianPredictorEngine.RngState rng = LibrarianPredictorEngine.readLiveLibrarianSequenceState(server);
        LibrarianPredictorEngine.NearbyNoviceInfo nearby = LibrarianPredictorEngine.inspectNearbyNoviceVillager(player);
        String nearbySig = nearby.signature();
        float currentLuck = Math.max(0.0f, player.getLuck());

        boolean changed = st.forceDirty
                || !st.hasSent
                || rng.seedLo() != st.lastSeedLo
                || rng.seedHi() != st.lastSeedHi
                || Float.compare(currentLuck, st.lastLuck) != 0
                || !nearbySig.equals(st.lastNearbySig);

        if (!changed) {
            return;
        }

        TradePredictionPayload payload = LibrarianPredictorEngine.computePrediction(
                server, player, st.maxSearchRolls, st.previewCount, st.targets
        );
        st.lastSeedLo = payload.seedLo();
        st.lastSeedHi = payload.seedHi();
        st.lastNearbySig = nearbySig;
        st.lastLuck = currentLuck;
        st.hasSent = true;
        st.forceDirty = false;

        ServerPlayNetworking.send(player, payload);
    }
}
