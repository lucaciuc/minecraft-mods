package com.lucaciuc.remotestorage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RemoteStorageSavedData extends SavedData {
    public record SlotItem(int slot, ItemStack stack) {
        public static final Codec<SlotItem> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.INT.fieldOf("slot").forGetter(SlotItem::slot),
                ItemStack.CODEC.fieldOf("item").forGetter(SlotItem::stack)
        ).apply(inst, SlotItem::new));
    }

    public record ContainerKey(String dimension, BlockPos pos) {}

    public record ContainerEntry(String dimension, BlockPos pos, String label, List<SlotItem> items) {
        public static final Codec<ContainerEntry> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Codec.STRING.fieldOf("dim").forGetter(ContainerEntry::dimension),
                BlockPos.CODEC.fieldOf("pos").forGetter(ContainerEntry::pos),
                Codec.STRING.fieldOf("label").forGetter(ContainerEntry::label),
                SlotItem.CODEC.listOf().fieldOf("items").forGetter(ContainerEntry::items)
        ).apply(inst, ContainerEntry::new));

        public ContainerKey key() {
            return new ContainerKey(dimension, pos);
        }
    }

    public static final Codec<RemoteStorageSavedData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            ContainerEntry.CODEC.listOf().optionalFieldOf("containers", List.of())
                    .forGetter(data -> new ArrayList<>(data.containers.values()))
    ).apply(inst, RemoteStorageSavedData::new));

    public static final SavedDataType<RemoteStorageSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("remotestorage", "index"),
            RemoteStorageSavedData::new,
            CODEC,
            DataFixTypes.SAVED_DATA_FORCED_CHUNKS
    );

    private final Map<ContainerKey, ContainerEntry> containers = new LinkedHashMap<>();

    public RemoteStorageSavedData() {}

    public RemoteStorageSavedData(List<ContainerEntry> entries) {
        for (ContainerEntry entry : entries) {
            this.containers.put(entry.key(), entry);
        }
    }

    public static RemoteStorageSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void put(ContainerEntry entry) {
        this.containers.put(entry.key(), entry);
        this.setDirty();
    }

    public boolean remove(String dimension, BlockPos pos) {
        boolean removed = this.containers.remove(new ContainerKey(dimension, pos)) != null;
        if (removed) {
            this.setDirty();
        }
        return removed;
    }

    public ContainerEntry getEntry(String dimension, BlockPos pos) {
        return this.containers.get(new ContainerKey(dimension, pos));
    }

    public Collection<ContainerEntry> allEntries() {
        return new ArrayList<>(this.containers.values());
    }

    public int count() {
        return this.containers.size();
    }
}
