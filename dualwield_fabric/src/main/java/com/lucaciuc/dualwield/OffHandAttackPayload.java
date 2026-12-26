package com.lucaciuc.dualwield;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Sent when the player swings the off hand weapon, with the entity it is aimed at or {@link #NO_ENTITY}. */
public record OffHandAttackPayload(int entityId) implements CustomPacketPayload {
    public static final int NO_ENTITY = -1;
    public static final Type<OffHandAttackPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("dualwield", "off_hand_attack"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OffHandAttackPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, OffHandAttackPayload::entityId, OffHandAttackPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
