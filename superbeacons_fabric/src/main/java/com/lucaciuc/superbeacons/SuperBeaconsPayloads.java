package com.lucaciuc.superbeacons;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class SuperBeaconsPayloads {
    private SuperBeaconsPayloads() {}

    public record SyncSuperBeaconPayload(
            int levels,
            int range,
            int maxLevel,
            int activeMask,
            int chosenLevel,
            long effectOverrides
    ) implements CustomPacketPayload {
        public static final Type<SyncSuperBeaconPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("superbeacons", "sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncSuperBeaconPayload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, SyncSuperBeaconPayload::levels,
                        ByteBufCodecs.VAR_INT, SyncSuperBeaconPayload::range,
                        ByteBufCodecs.VAR_INT, SyncSuperBeaconPayload::maxLevel,
                        ByteBufCodecs.VAR_INT, SyncSuperBeaconPayload::activeMask,
                        ByteBufCodecs.VAR_INT, SyncSuperBeaconPayload::chosenLevel,
                        ByteBufCodecs.VAR_LONG, SyncSuperBeaconPayload::effectOverrides,
                        SyncSuperBeaconPayload::new
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ApplySuperBeaconPayload(
            int containerId,
            int desiredMask,
            int desiredLevel,
            long effectOverrides
    ) implements CustomPacketPayload {
        public static final Type<ApplySuperBeaconPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("superbeacons", "apply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApplySuperBeaconPayload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, ApplySuperBeaconPayload::containerId,
                        ByteBufCodecs.VAR_INT, ApplySuperBeaconPayload::desiredMask,
                        ByteBufCodecs.VAR_INT, ApplySuperBeaconPayload::desiredLevel,
                        ByteBufCodecs.VAR_LONG, ApplySuperBeaconPayload::effectOverrides,
                        ApplySuperBeaconPayload::new
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
