package com.veinminer.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record AutoMinePayload() implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("veinminer", "automine");
    public static final Type<AutoMinePayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, AutoMinePayload> STREAM_CODEC = StreamCodec.unit(new AutoMinePayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
