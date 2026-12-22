package com.lucaciuc.pocketshulker;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class PocketShulkerPayloads {
    private PocketShulkerPayloads() {}

    public record OpenPocketShulkerPayload(int inventorySlot) implements CustomPacketPayload {
        public static final Type<OpenPocketShulkerPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("pocketshulker", "open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenPocketShulkerPayload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT,
                        OpenPocketShulkerPayload::inventorySlot,
                        OpenPocketShulkerPayload::new
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ToggleAutoRefillPayload() implements CustomPacketPayload {
        public static final Type<ToggleAutoRefillPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("pocketshulker", "toggle_refill"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ToggleAutoRefillPayload> STREAM_CODEC =
                StreamCodec.unit(new ToggleAutoRefillPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
