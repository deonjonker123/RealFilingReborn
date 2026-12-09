package com.misterd.realfilingreborn.capability;

import com.misterd.realfilingreborn.blockentity.custom.FilingCabinetBlockEntity;
import com.misterd.realfilingreborn.blockentity.custom.FilingIndexBlockEntity;
import com.misterd.realfilingreborn.item.custom.FilingFolderItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

public class FilingIndexItemHandler implements IItemHandler {
    private final FilingIndexBlockEntity index;

    public FilingIndexItemHandler(FilingIndexBlockEntity index) {
        this.index = index;
    }

    @Override
    public int getSlots() {
        return Math.max(index.getIndexEntries().size(), 1);
    }

    @Override
    @NotNull
    public ItemStack getStackInSlot(int slot) {
        List<Map.Entry<ResourceLocation, FilingIndexBlockEntity.FolderRef>> entries = index.getIndexEntries();
        if (slot < 0 || slot >= entries.size()) return ItemStack.EMPTY;
        int count = entries.get(slot).getValue().count();
        return count > 0 ? new ItemStack(BuiltInRegistries.ITEM.get(entries.get(slot).getKey()), count) : ItemStack.EMPTY;
    }

    @Override
    @NotNull
    public ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || FilingFolderItem.hasSignificantNBT(stack)) return stack;
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        int remaining = stack.getCount();
        for (FilingIndexBlockEntity.FolderRef ref : index.getFolderRefs(itemId)) {
            if (remaining <= 0) break;
            FilingCabinetBlockEntity cabinet = index.getLinkedCabinet(ref.cabinetPos(), FilingCabinetBlockEntity.class);
            if (cabinet != null) remaining -= FilingCabinetBlockEntity.changeFolder(cabinet.inventory, ref.slot(), itemId, remaining, simulate);
        }
        return remaining == stack.getCount() ? stack : stack.copyWithCount(remaining);
    }

    @Override
    @NotNull
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) return ItemStack.EMPTY;
        List<Map.Entry<ResourceLocation, FilingIndexBlockEntity.FolderRef>> entries = index.getIndexEntries();
        if (slot < 0 || slot >= entries.size()) return ItemStack.EMPTY;
        ResourceLocation itemId = entries.get(slot).getKey();
        Item item = BuiltInRegistries.ITEM.get(itemId);
        int wanted = Math.min(amount, item.getDefaultMaxStackSize());
        int extracted = 0;
        for (FilingIndexBlockEntity.FolderRef ref : index.getFolderRefs(itemId)) {
            if (extracted >= wanted) break;
            FilingCabinetBlockEntity cabinet = index.getLinkedCabinet(ref.cabinetPos(), FilingCabinetBlockEntity.class);
            if (cabinet != null) extracted += FilingCabinetBlockEntity.changeFolder(cabinet.inventory, ref.slot(), itemId, -(wanted - extracted), simulate);
        }
        return extracted > 0 ? new ItemStack(item, extracted) : ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot) {
        List<Map.Entry<ResourceLocation, FilingIndexBlockEntity.FolderRef>> entries = index.getIndexEntries();
        if (slot < 0 || slot >= entries.size()) return 0;
        return entries.get(slot).getValue().capacity();
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack) {
        return !stack.isEmpty() && !FilingFolderItem.hasSignificantNBT(stack);
    }
}