package com.misterd.realfilingreborn.gui.custom;

import com.misterd.realfilingreborn.gui.RFRMenuTypes;
import com.misterd.realfilingreborn.item.custom.FilingFolderItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import java.util.Optional;

public class FilingFolderMenu extends AbstractContainerMenu {
    private final ItemStackHandler assignmentInventory;
    private final int folderSlot;
    private final Inventory playerInventory;

    public FilingFolderMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(containerId, playerInventory, extraData.readInt());
    }

    public FilingFolderMenu(int containerId, Inventory playerInventory, int folderSlot) {
        super(RFRMenuTypes.FILING_FOLDER_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.folderSlot = folderSlot;

        this.assignmentInventory = new ItemStackHandler(1) {
            @Override
            protected void onContentsChanged(int slot) {
                updateFolderAssignment();
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                if (FilingFolderItem.hasSignificantNBT(stack)) return false;
                FilingFolderItem.FolderContents contents = FilingFolderItem.contentsOf(getFolder());
                return contents.storedItemId().isEmpty() || contents.storedItemId().get().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            }
        };

        addPlayerInventory(playerInventory);
        addPlayerHotbar(playerInventory);
        addSlot(new SlotItemHandler(assignmentInventory, 0, 80, 43) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return assignmentInventory.isItemValid(0, stack);
            }

            @Override
            public void setChanged() {
                super.setChanged();
                updateFolderAssignment();
            }
        });
    }

    private ItemStack getFolder() {
        return playerInventory.getItem(folderSlot);
    }

    private ItemStack getSingleFolder() {
        ItemStack stack = getFolder();
        if (stack.getCount() <= 1) return stack;

        ItemStack remainder = stack.copyWithCount(stack.getCount() - 1);
        ItemStack single = stack.copyWithCount(1);
        playerInventory.setItem(folderSlot, single);

        Player player = playerInventory.player;
        if (!player.level().isClientSide()) {
            int free = playerInventory.getFreeSlot();
            if (free >= 0) playerInventory.setItem(free, remainder);
            else player.drop(remainder, false);
        }
        return single;
    }

    private void updateFolderAssignment() {
        ItemStack folder = getFolder();
        if (!(folder.getItem() instanceof FilingFolderItem folderItem)) return;

        ItemStack assignedItem = assignmentInventory.getStackInSlot(0);
        if (assignedItem.isEmpty()) return;

        FilingFolderItem.FolderContents contents = FilingFolderItem.contentsOf(folder);
        ResourceLocation placedId = BuiltInRegistries.ITEM.getKey(assignedItem.getItem());
        if (contents.storedItemId().isPresent() && !contents.storedItemId().get().equals(placedId)) return;

        int toAdd = Math.min(assignedItem.getCount(), folderItem.getCapacity() - contents.count());
        if (toAdd <= 0) return;

        ItemStack single = getSingleFolder();
        single.set(FilingFolderItem.FOLDER_CONTENTS.value(),
                new FilingFolderItem.FolderContents(Optional.of(placedId), contents.count() + toAdd));
        assignedItem.shrink(toAdd);
        assignmentInventory.setStackInSlot(0, assignedItem.isEmpty() ? ItemStack.EMPTY : assignedItem);

        playerInventory.setChanged();
        broadcastChanges();
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (clickType == ClickType.SWAP && button == folderSlot) return;
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index == 36) {
            if (!moveItemStackTo(stack, 0, 36, true)) return ItemStack.EMPTY;
        } else {
            if (!assignmentInventory.isItemValid(0, stack)) return ItemStack.EMPTY;
            if (!moveItemStackTo(stack, 36, 37, false)) return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }

        return copy;
    }

    public Component getAssignedItemText() {
        FilingFolderItem.FolderContents contents = FilingFolderItem.contentsOf(getFolder());
        if (contents.storedItemId().isEmpty()) return null;

        Item item = BuiltInRegistries.ITEM.get(contents.storedItemId().get());
        return Component.translatable("gui.realfilingreborn.assigned_item",
                item.getDescription().copy().withStyle(ChatFormatting.DARK_GRAY));
    }

    public Component getCurrentCountText() {
        ItemStack folder = getFolder();
        if (!(folder.getItem() instanceof FilingFolderItem folderItem)) return null;

        FilingFolderItem.FolderContents contents = FilingFolderItem.contentsOf(folder);
        if (contents.storedItemId().isEmpty()) return null;

        return Component.translatable("gui.realfilingreborn.current_item_count",
                String.format("%,d ", contents.count()) + "/" + String.format("%,d", folderItem.getCapacity())).withStyle(ChatFormatting.DARK_GRAY);
    }

    public void extractItems() {
        FilingFolderItem.FolderContents contents = FilingFolderItem.contentsOf(getFolder());
        if (contents.storedItemId().isEmpty() || contents.count() <= 0) return;

        Item item = BuiltInRegistries.ITEM.get(contents.storedItemId().get());
        int extractAmount = Math.min(contents.count(), item.getDefaultMaxStackSize());
        if (extractAmount <= 0) return;

        ItemStack folder = getSingleFolder();
        ItemStack extracted = new ItemStack(item, extractAmount);
        Player player = playerInventory.player;
        if (!player.getInventory().add(extracted)) {
            player.drop(extracted, false);
        }

        folder.set(FilingFolderItem.FOLDER_CONTENTS.value(),
                new FilingFolderItem.FolderContents(contents.storedItemId(), contents.count() - extractAmount));
        playerInventory.setChanged();
        broadcastChanges();
    }

    @Override
    public boolean stillValid(Player player) {
        return getFolder().getItem() instanceof FilingFolderItem;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player.level().isClientSide()) return;
        ItemStack assigned = assignmentInventory.getStackInSlot(0);
        if (!assigned.isEmpty()) player.getInventory().placeItemBackInInventory(assigned);
    }

    private Slot playerSlot(Inventory inventory, int index, int x, int y) {
        if (index != folderSlot) return new Slot(inventory, index, x, y);
        return new Slot(inventory, index, x, y) {
            @Override
            public boolean mayPickup(Player player) {
                return false;
            }

            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        };
    }

    private void addPlayerInventory(Inventory playerInventory) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(playerSlot(playerInventory, col + row * 9 + 9, 8 + col * 18, 70 + row * 18));
            }
        }
    }

    private void addPlayerHotbar(Inventory playerInventory) {
        for (int i = 0; i < 9; i++) {
            addSlot(playerSlot(playerInventory, i, 8 + i * 18, 128));
        }
    }
}