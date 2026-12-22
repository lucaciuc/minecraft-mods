package com.veinminer.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Lightweight client-to-server sync of the player's optional custom VeinMiner activation key state.
 * Only sent on key-edge transitions and join (zero per-tick network overhead).
 */
public record VeinActivationPayload(boolean customKeyBound, boolean customKeyDown) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("veinminer", "activation_state");
    public static final Type<VeinActivationPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, VeinActivationPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            VeinActivationPayload::customKeyBound,
            ByteBufCodecs.BOOL,
            VeinActivationPayload::customKeyDown,
            VeinActivationPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
