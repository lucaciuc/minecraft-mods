package com.treeminer.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record TreeActivationPayload(boolean active) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<TreeActivationPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("treeminer", "activation_state"));

    public static final StreamCodec<FriendlyByteBuf, TreeActivationPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, TreeActivationPayload::active,
                    TreeActivationPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
