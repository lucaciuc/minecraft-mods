package com.lucaciuc.instantfarms.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Sent client -> server to confirm building a farm at {@code origin} facing {@code frontFacing}. */
public record PlaceFarmPayload(String farmId, BlockPos origin, Direction frontFacing) implements CustomPacketPayload {
    public static final Type<PlaceFarmPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("instantfarms", "place_farm")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, PlaceFarmPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64),
            PlaceFarmPayload::farmId,
            BlockPos.STREAM_CODEC,
            PlaceFarmPayload::origin,
            Direction.STREAM_CODEC,
            PlaceFarmPayload::frontFacing,
            PlaceFarmPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
