package com.misterd.realfilingreborn.blockentity.custom;

import com.misterd.realfilingreborn.block.custom.FluidCabinetBlock;
import com.misterd.realfilingreborn.blockentity.RFRBlockEntities;
import com.misterd.realfilingreborn.gui.custom.FluidCabinetMenu;
import com.misterd.realfilingreborn.item.custom.FluidCanisterItem;
import com.misterd.realfilingreborn.util.FluidHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nullable;
import java.util.Optional;

public class FluidCabinetBlockEntity extends BlockEntity implements MenuProvider, LinkableCabinet {
    @Nullable
    private BlockPos controllerPos = null;

    public final ItemStackHandler inventory = new ItemStackHandler(4) {
        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
            if (level == null || level.isClientSide()) return;
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 2);
            FilingIndexBlockEntity index = loadedController();
            if (index != null) index.scheduleFlush(getBlockPos());
        }
    };

    private final IItemHandler itemHandler = new FluidCabinetItemHandler();
    private final IFluidHandler fluidHandler = new FluidCabinetFluidHandler(this);

    public FluidCabinetBlockEntity(BlockPos pos, BlockState blockState) {
        super(RFRBlockEntities.FLUID_CABINET_BE.get(), pos, blockState);
    }

    public static int changeCanister(ItemStackHandler inventory, int slot, @Nullable ResourceLocation fluidId, int delta, boolean simulate) {
        if (slot < 0 || slot >= inventory.getSlots() || delta == 0) return 0;
        ItemStack canisterStack = inventory.getStackInSlot(slot);
        if (!(canisterStack.getItem() instanceof FluidCanisterItem canister)) return 0;
        FluidCanisterItem.CanisterContents contents = FluidCanisterItem.contentsOf(canisterStack);
        Optional<ResourceLocation> stored = contents.storedFluidId();
        if (fluidId != null && stored.isPresent() && !FluidHelper.areFluidsCompatible(stored.get(), fluidId)) return 0;
        int amount;
        Optional<ResourceLocation> newId;
        if (delta > 0) {
            if (fluidId == null) return 0;
            amount = Math.min(delta, canister.getCapacity() - contents.amount());
            newId = stored.isPresent() ? stored : Optional.of(fluidId);
        } else {
            if (stored.isEmpty()) return 0;
            amount = Math.min(-delta, contents.amount());
            newId = stored;
        }
        if (amount <= 0) return 0;
        if (!simulate) {
            ItemStack updated = canisterStack.copyWithCount(1);
            updated.set(FluidCanisterItem.CANISTER_CONTENTS.value(),
                    new FluidCanisterItem.CanisterContents(newId, contents.amount() + (delta > 0 ? amount : -amount)));
            inventory.setStackInSlot(slot, updated);
        }
        return amount;
    }

    @Nullable
    public IItemHandler getCapabilityHandler(@Nullable Direction side) {
        if (side != null && getBlockState().getValue(FluidCabinetBlock.FACING) == side) return null;
        return itemHandler;
    }

    @Nullable
    public IFluidHandler getFluidCapabilityHandler(@Nullable Direction side) {
        if (side != null && getBlockState().getValue(FluidCabinetBlock.FACING) == side) return null;
        return fluidHandler;
    }

    public void drops() {
        SimpleContainer inv = new SimpleContainer(inventory.getSlots());
        for (int i = 0; i < inventory.getSlots(); i++) {
            inv.setItem(i, inventory.getStackInSlot(i));
        }
        Containers.dropContents(level, worldPosition, inv);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel && controllerPos != null) {
            MinecraftServer server = serverLevel.getServer();
            server.tell(new TickTask(server.getTickCount() + 1, this::validateController));
        }
    }

    private void validateController() {
        if (isRemoved() || level == null || controllerPos == null || !level.isLoaded(controllerPos)) return;
        FilingIndexBlockEntity index = loadedController();
        if (index != null && index.isLinked(worldPosition)) {
            index.scheduleFlush(worldPosition);
        } else {
            clearControllerPos();
        }
    }

    @Nullable
    private FilingIndexBlockEntity loadedController() {
        if (level == null || controllerPos == null || !level.isLoaded(controllerPos)) return null;
        return level.getBlockEntity(controllerPos) instanceof FilingIndexBlockEntity index ? index : null;
    }

    @Override
    public void setControllerPos(BlockPos pos) {
        controllerPos = pos.immutable();
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    public void clearControllerPos() {
        controllerPos = null;
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    @Nullable
    @Override
    public BlockPos getControllerPos() {
        return controllerPos;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("inventory", inventory.serializeNBT(registries));
        if (controllerPos != null) {
            tag.putLong("controllerPos", controllerPos.asLong());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inventory.deserializeNBT(registries, tag.getCompound("inventory"));
        controllerPos = tag.contains("controllerPos") ? BlockPos.of(tag.getLong("controllerPos")) : null;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("blockentity.realfilingreborn.fluid_cabinet_name");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new FluidCabinetMenu(id, playerInventory, this);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    private static class FluidCabinetFluidHandler implements IFluidHandler {
        private final FluidCabinetBlockEntity cabinet;

        FluidCabinetFluidHandler(FluidCabinetBlockEntity cabinet) {
            this.cabinet = cabinet;
        }

        private boolean validTank(int tank) {
            return tank >= 0 && tank < cabinet.inventory.getSlots();
        }

        @Override
        public int getTanks() {
            return cabinet.inventory.getSlots();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return validTank(tank) ? FluidCanisterItem.fluidOf(cabinet.inventory.getStackInSlot(tank)) : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            if (!validTank(tank)) return 0;
            return cabinet.inventory.getStackInSlot(tank).getItem() instanceof FluidCanisterItem canister ? canister.getCapacity() : 0;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            if (!validTank(tank) || stack.isEmpty() || !FluidHelper.isValidFluid(stack.getFluid())) return false;
            ItemStack canisterStack = cabinet.inventory.getStackInSlot(tank);
            if (!(canisterStack.getItem() instanceof FluidCanisterItem)) return false;
            Optional<ResourceLocation> stored = FluidCanisterItem.contentsOf(canisterStack).storedFluidId();
            return stored.isEmpty() || FluidHelper.areFluidsCompatible(stored.get(), FluidHelper.getFluidId(stack.getFluid()));
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (resource.isEmpty() || !FluidHelper.isValidFluid(resource.getFluid())) return 0;
            ResourceLocation fluidId = FluidHelper.getStillFluid(FluidHelper.getFluidId(resource.getFluid()));
            int filled = 0;
            for (int pass = 0; pass < 2 && filled < resource.getAmount(); pass++) {
                for (int i = 0; i < cabinet.inventory.getSlots() && filled < resource.getAmount(); i++) {
                    boolean hasFluid = FluidCanisterItem.contentsOf(cabinet.inventory.getStackInSlot(i)).storedFluidId().isPresent();
                    if (hasFluid == (pass == 1)) continue;
                    filled += changeCanister(cabinet.inventory, i, fluidId, resource.getAmount() - filled, action.simulate());
                }
            }
            return filled;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.isEmpty()) return FluidStack.EMPTY;
            ResourceLocation fluidId = FluidHelper.getStillFluid(FluidHelper.getFluidId(resource.getFluid()));
            if (fluidId == null) return FluidStack.EMPTY;
            int drained = 0;
            for (int i = 0; i < cabinet.inventory.getSlots() && drained < resource.getAmount(); i++) {
                drained += changeCanister(cabinet.inventory, i, fluidId, -(resource.getAmount() - drained), action.simulate());
            }
            return drained > 0 ? resource.copyWithAmount(drained) : FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            if (maxDrain <= 0) return FluidStack.EMPTY;
            for (int i = 0; i < cabinet.inventory.getSlots(); i++) {
                FluidStack fluid = FluidCanisterItem.fluidOf(cabinet.inventory.getStackInSlot(i));
                if (!fluid.isEmpty()) return drain(fluid.copyWithAmount(maxDrain), action);
            }
            return FluidStack.EMPTY;
        }
    }

    private static class FluidCabinetItemHandler implements IItemHandler {
        @Override
        public int getSlots() {
            return 0;
        }

        @Override
        @NotNull
        public ItemStack getStackInSlot(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        @NotNull
        public ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            return stack;
        }

        @Override
        @NotNull
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 0;
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return false;
        }
    }
}