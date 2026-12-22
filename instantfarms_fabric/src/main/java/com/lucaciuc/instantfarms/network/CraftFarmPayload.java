package com.lucaciuc.instantfarms.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Sent client -> server when the player clicks Craft inside the Farm Crafter Studio. */
public record CraftFarmPayload(String farmId) implements CustomPacketPayload {
    public static final Type<CraftFarmPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("instantfarms", "craft_farm")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, CraftFarmPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64),
            CraftFarmPayload::farmId,
            CraftFarmPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
