package com.lucaciuc.remotestorage;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public final class RemoteStoragePayloads {
    private RemoteStoragePayloads() {}

    public record RemoteItemView(
            boolean isEnder,
            String dimension,
            BlockPos pos,
            String sourceLabel,
            int containerSlot,
            int shulkerSlot,
            ItemStack stack
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, RemoteItemView> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public RemoteItemView decode(RegistryFriendlyByteBuf buf) {
                boolean isEnder = buf.readBoolean();
                String dim = buf.readUtf();
                BlockPos pos = buf.readBlockPos();
                String label = buf.readUtf();
                int cSlot = buf.readVarInt();
                int sSlot = buf.readVarInt();
                ItemStack stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                return new RemoteItemView(isEnder, dim, pos, label, cSlot, sSlot, stack);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, RemoteItemView val) {
                buf.writeBoolean(val.isEnder());
                buf.writeUtf(val.dimension());
                buf.writeBlockPos(val.pos());
                buf.writeUtf(val.sourceLabel());
                buf.writeVarInt(val.containerSlot());
                buf.writeVarInt(val.shulkerSlot());
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, val.stack());
            }
        };
    }

    public record ContainerSummary(
            boolean isEnder,
            String dimension,
            BlockPos pos,
            String label
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ContainerSummary> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public ContainerSummary decode(RegistryFriendlyByteBuf buf) {
                return new ContainerSummary(buf.readBoolean(), buf.readUtf(), buf.readBlockPos(), buf.readUtf());
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, ContainerSummary val) {
                buf.writeBoolean(val.isEnder());
                buf.writeUtf(val.dimension());
                buf.writeBlockPos(val.pos());
                buf.writeUtf(val.label());
            }
        };
    }

    public record SyncStoragePayload(
            int totalContainers,
            String statusMessage,
            List<ContainerSummary> containers,
            List<RemoteItemView> items
    ) implements CustomPacketPayload {
        public static final Type<SyncStoragePayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("remotestorage", "sync"));

        public static final StreamCodec<RegistryFriendlyByteBuf, SyncStoragePayload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, SyncStoragePayload::totalContainers,
                        ByteBufCodecs.STRING_UTF8, SyncStoragePayload::statusMessage,
                        ContainerSummary.STREAM_CODEC.apply(ByteBufCodecs.list()), SyncStoragePayload::containers,
                        RemoteItemView.STREAM_CODEC.apply(ByteBufCodecs.list()), SyncStoragePayload::items,
                        SyncStoragePayload::new
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record RequestSyncPayload(boolean scanNearby) implements CustomPacketPayload {
        public static final Type<RequestSyncPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("remotestorage", "request_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestSyncPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.BOOL, RequestSyncPayload::scanNearby, RequestSyncPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TakeItemPayload(
            boolean isEnder,
            String dimension,
            BlockPos pos,
            int containerSlot,
            int shulkerSlot,
            int amount
    ) implements CustomPacketPayload {
        public static final Type<TakeItemPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("remotestorage", "take"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TakeItemPayload> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public TakeItemPayload decode(RegistryFriendlyByteBuf buf) {
                return new TakeItemPayload(
                        buf.readBoolean(),
                        buf.readUtf(),
                        buf.readBlockPos(),
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readVarInt()
                );
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, TakeItemPayload val) {
                buf.writeBoolean(val.isEnder());
                buf.writeUtf(val.dimension());
                buf.writeBlockPos(val.pos());
                buf.writeVarInt(val.containerSlot());
                buf.writeVarInt(val.shulkerSlot());
                buf.writeVarInt(val.amount());
            }
        };

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record DepositItemPayload(
            int playerInvSlot,
            int amount,
            boolean quickStackAll,
            boolean smartMatch,
            boolean targetEnder,
            String targetDim,
            BlockPos targetPos
    ) implements CustomPacketPayload {
        public static final Type<DepositItemPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("remotestorage", "deposit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DepositItemPayload> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public DepositItemPayload decode(RegistryFriendlyByteBuf buf) {
                return new DepositItemPayload(
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readBoolean(),
                        buf.readBoolean(),
                        buf.readBoolean(),
                        buf.readUtf(),
                        buf.readBlockPos()
                );
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, DepositItemPayload val) {
                buf.writeVarInt(val.playerInvSlot());
                buf.writeVarInt(val.amount());
                buf.writeBoolean(val.quickStackAll());
                buf.writeBoolean(val.smartMatch());
                buf.writeBoolean(val.targetEnder());
                buf.writeUtf(val.targetDim());
                buf.writeBlockPos(val.targetPos());
            }
        };

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
