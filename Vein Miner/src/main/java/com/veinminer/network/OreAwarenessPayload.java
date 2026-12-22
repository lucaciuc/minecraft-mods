package com.veinminer.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record OreAwarenessPayload(BlockPos pos) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<OreAwarenessPayload> TYPE = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("veinminer", "ore_awareness"));

    public static final StreamCodec<FriendlyByteBuf, OreAwarenessPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            OreAwarenessPayload::pos,
            OreAwarenessPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
