package com.misterd.realfilingreborn.capability;

import com.misterd.realfilingreborn.blockentity.custom.FilingCabinetBlockEntity;
import com.misterd.realfilingreborn.blockentity.custom.FilingIndexBlockEntity;
import com.misterd.realfilingreborn.item.custom.FilingFolderItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.List;
import java.util.Map;

public class FilingIndexItemHandler implements ResourceHandler<ItemResource> {
    private final FilingIndexBlockEntity indexEntity;
    private List<Map.Entry<Identifier, FilingIndexBlockEntity.FolderRef>> snapshot = List.of();

    public FilingIndexItemHandler(FilingIndexBlockEntity indexEntity) {
        this.indexEntity = indexEntity;
        refreshSnapshot();
    }

    public void refreshSnapshot() {
        snapshot = List.copyOf(indexEntity.getIndexEntries());
    }

    @Override
    public int size() {
        return Math.max(snapshot.size(), 1);
    }

    @Override
    public ItemResource getResource(int slot) {
        if (slot < 0 || slot >= snapshot.size()) return ItemResource.EMPTY;
        if (snapshot.get(slot).getValue().count() <= 0) return ItemResource.EMPTY;
        return ItemResource.of(BuiltInRegistries.ITEM.getValue(snapshot.get(slot).getKey()));
    }

    @Override
    public long getAmountAsLong(int slot) {
        if (slot < 0 || slot >= snapshot.size()) return 0;
        return snapshot.get(slot).getValue().count();
    }

    @Override
    public long getCapacityAsLong(int slot, ItemResource resource) {
        if (slot < 0 || slot >= snapshot.size()) return 0;
        return snapshot.get(slot).getValue().capacity();
    }

    @Override
    public boolean isValid(int slot, ItemResource resource) {
        return !resource.isEmpty() && !FilingFolderItem.hasSignificantNBT(resource.toStack());
    }

    @Override
    public int insert(int slot, ItemResource resource, int amount, TransactionContext tx) {
        if (resource.isEmpty() || amount <= 0 || FilingFolderItem.hasSignificantNBT(resource.toStack())) return 0;
        Identifier itemId = BuiltInRegistries.ITEM.getKey(resource.getItem());
        int moved = 0;
        for (FilingIndexBlockEntity.FolderRef ref : indexEntity.getFolderRefs(itemId)) {
            if (moved >= amount) break;
            moved += changeFolder(ref, itemId, amount - moved, tx);
        }
        return moved;
    }

    @Override
    public int extract(int slot, ItemResource resource, int amount, TransactionContext tx) {
        if (amount <= 0 || slot < 0 || slot >= snapshot.size()) return 0;
        Identifier expectedId = snapshot.get(slot).getKey();
        if (!resource.isEmpty() && !expectedId.equals(BuiltInRegistries.ITEM.getKey(resource.getItem()))) return 0;
        int moved = 0;
        for (FilingIndexBlockEntity.FolderRef ref : indexEntity.getFolderRefs(expectedId)) {
            if (moved >= amount) break;
            moved += changeFolder(ref, expectedId, -(amount - moved), tx);
        }
        return moved;
    }

    private int changeFolder(FilingIndexBlockEntity.FolderRef ref, Identifier itemId, int delta, TransactionContext tx) {
        Level level = indexEntity.getLevel();
        if (level == null) return 0;
        if (!level.isLoaded(ref.cabinetPos())) {
            indexEntity.scheduleFlush(ref.cabinetPos());
            return 0;
        }
        if (!(level.getBlockEntity(ref.cabinetPos()) instanceof FilingCabinetBlockEntity cabinet)) return 0;
        if (!indexEntity.owns(cabinet) || ref.slot() >= cabinet.getSlotCount()) return 0;
        return FilingCabinetBlockEntity.changeFolder(cabinet.inventory, ref.slot(), cabinet.getStack(ref.slot()), itemId, delta, tx);
    }
}