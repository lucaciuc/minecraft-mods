package com.lucaciuc.instantfarms.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Sent server -> client when a player right-clicks the Farm Crafter block. */
public record OpenFarmCrafterPayload() implements CustomPacketPayload {
    public static final OpenFarmCrafterPayload INSTANCE = new OpenFarmCrafterPayload();
    public static final Type<OpenFarmCrafterPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("instantfarms", "open_crafter")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenFarmCrafterPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
