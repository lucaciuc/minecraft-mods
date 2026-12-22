package com.veinminer.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Lightweight per-player shape preference packet sent ONLY when the player cycles or picks a mining shape.
 * Allows multiplayer players to independently pick Shapeless, 3x3, Tunnels, Stairs, or Custom Patterns.
 */
public record SelectShapePayload(String shapeId, int tunnelDepth) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("veinminer", "select_shape");
    public static final Type<SelectShapePayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, SelectShapePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            SelectShapePayload::shapeId,
            ByteBufCodecs.VAR_INT,
            SelectShapePayload::tunnelDepth,
            SelectShapePayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
