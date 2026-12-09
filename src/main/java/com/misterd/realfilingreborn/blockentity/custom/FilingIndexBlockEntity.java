package com.misterd.realfilingreborn.blockentity.custom;

import com.misterd.realfilingreborn.Config;
import com.misterd.realfilingreborn.block.custom.FilingIndexBlock;
import com.misterd.realfilingreborn.blockentity.RFRBlockEntities;
import com.misterd.realfilingreborn.capability.FilingIndexFluidHandler;
import com.misterd.realfilingreborn.capability.FilingIndexItemHandler;
import com.misterd.realfilingreborn.gui.custom.FilingIndexMenu;
import com.misterd.realfilingreborn.item.custom.DiamondRangeUpgradeItem;
import com.misterd.realfilingreborn.item.custom.FilingFolderItem;
import com.misterd.realfilingreborn.item.custom.FluidCanisterItem;
import com.misterd.realfilingreborn.item.custom.IronRangeUpgradeItem;
import com.misterd.realfilingreborn.item.custom.NetheriteRangeUpgradeItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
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

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class FilingIndexBlockEntity extends BlockEntity implements MenuProvider {
    public record FolderRef(BlockPos cabinetPos, int slot, int count, int capacity) {}

    public record TankRef(BlockPos cabinetPos, int slot, FluidStack fluid, int capacity) {}

    private final LinkedHashMap<ResourceLocation, List<FolderRef>> itemIndex = new LinkedHashMap<>();
    private final List<Map.Entry<ResourceLocation, FolderRef>> indexEntries = new ArrayList<>();
    private final List<TankRef> fluidTanks = new ArrayList<>();
    private final Set<BlockPos> linkedCabinets = new LinkedHashSet<>();
    private final Set<BlockPos> pendingFlush = new LinkedHashSet<>();
    private final FilingIndexItemHandler itemHandler = new FilingIndexItemHandler(this);
    private final FilingIndexFluidHandler fluidHandler = new FilingIndexFluidHandler(this);
    private boolean itemIndexDirty = true;
    private boolean tickScheduled = false;
    private long lastDepositTime = -100L;
    @Nullable
    private UUID lastDepositPlayer;

    public final ItemStackHandler inventory = new ItemStackHandler(1) {
        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
            itemIndexDirty = true;
            scheduleTick();
            syncToClient();
        }
    };

    public FilingIndexBlockEntity(BlockPos pos, BlockState blockState) {
        super(RFRBlockEntities.FILING_INDEX_BE.get(), pos, blockState);
    }

    public boolean registerDepositClick(Player player, long gameTime) {
        boolean doubleClick = player.getUUID().equals(lastDepositPlayer) && gameTime - lastDepositTime < 10;
        lastDepositTime = doubleClick ? -100L : gameTime;
        lastDepositPlayer = player.getUUID();
        return doubleClick;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            MinecraftServer server = serverLevel.getServer();
            server.tell(new TickTask(server.getTickCount() + 1, () -> {
                if (isRemoved()) return;
                itemIndexDirty = true;
                scheduleTick();
            }));
        }
    }

    public void scheduleFlush(BlockPos cabinetPos) {
        if (level == null || level.isClientSide()) return;
        pendingFlush.add(cabinetPos.immutable());
        scheduleTick();
    }

    private void scheduleTick() {
        if (tickScheduled || level == null || level.isClientSide()) return;
        tickScheduled = true;
        level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
    }

    public void performScheduledUpdate() {
        tickScheduled = false;
        if (level == null || level.isClientSide()) return;
        if (itemIndexDirty) {
            pendingFlush.clear();
            rebuild();
        } else if (!pendingFlush.isEmpty()) {
            for (BlockPos pos : pendingFlush) {
                patchCabinet(pos);
            }
            pendingFlush.clear();
            rebuildIndexEntries();
            rebuildFluidTanks();
        }
        updateConnectedState();
    }

    private void ensureIndex() {
        if (itemIndexDirty && level != null && !level.isClientSide()) rebuild();
    }

    private void rebuild() {
        itemIndex.clear();
        boolean pruned = false;
        for (BlockPos pos : List.copyOf(linkedCabinets)) {
            if (!level.isLoaded(pos)) continue;
            if (!(level.getBlockEntity(pos) instanceof LinkableCabinet cabinet) || !worldPosition.equals(cabinet.getControllerPos())) {
                linkedCabinets.remove(pos);
                pruned = true;
            } else if (cabinet instanceof FilingCabinetBlockEntity filing && isInRange(pos)) {
                readCabinet(filing, pos);
            }
        }
        itemIndexDirty = false;
        rebuildIndexEntries();
        rebuildFluidTanks();
        if (pruned) {
            setChanged();
            syncToClient();
        }
    }

    private void patchCabinet(BlockPos pos) {
        for (List<FolderRef> refs : itemIndex.values()) {
            refs.removeIf(ref -> ref.cabinetPos().equals(pos));
        }
        itemIndex.values().removeIf(List::isEmpty);
        FilingCabinetBlockEntity cabinet = getLinkedCabinet(pos, FilingCabinetBlockEntity.class);
        if (cabinet != null) readCabinet(cabinet, pos);
    }

    private void readCabinet(FilingCabinetBlockEntity cabinet, BlockPos pos) {
        for (int i = 0; i < cabinet.inventory.getSlots(); i++) {
            ItemStack folder = cabinet.inventory.getStackInSlot(i);
            if (!(folder.getItem() instanceof FilingFolderItem folderItem)) continue;
            FilingFolderItem.FolderContents contents = FilingFolderItem.contentsOf(folder);
            if (contents.storedItemId().isEmpty()) continue;
            itemIndex.computeIfAbsent(contents.storedItemId().get(), k -> new ArrayList<>())
                    .add(new FolderRef(pos, i, contents.count(), folderItem.getCapacity()));
        }
    }

    private void rebuildIndexEntries() {
        indexEntries.clear();
        for (Map.Entry<ResourceLocation, List<FolderRef>> entry : itemIndex.entrySet()) {
            List<FolderRef> refs = entry.getValue();
            long count = 0;
            long capacity = 0;
            for (FolderRef ref : refs) {
                count += ref.count();
                capacity += ref.capacity();
            }
            FolderRef total = new FolderRef(refs.get(0).cabinetPos(), refs.get(0).slot(),
                    (int) Math.min(count, Integer.MAX_VALUE), (int) Math.min(capacity, Integer.MAX_VALUE));
            indexEntries.add(Map.entry(entry.getKey(), total));
        }
    }

    private void rebuildFluidTanks() {
        fluidTanks.clear();
        for (BlockPos pos : linkedCabinets) {
            FluidCabinetBlockEntity cabinet = getLinkedCabinet(pos, FluidCabinetBlockEntity.class);
            if (cabinet == null) continue;
            for (int slot = 0; slot < cabinet.inventory.getSlots(); slot++) {
                ItemStack stack = cabinet.inventory.getStackInSlot(slot);
                if (!(stack.getItem() instanceof FluidCanisterItem canister)) continue;
                fluidTanks.add(new TankRef(pos, slot, FluidCanisterItem.fluidOf(stack), canister.getCapacity()));
            }
        }
    }

    @Nullable
    public <T extends BlockEntity> T getLinkedCabinet(BlockPos pos, Class<T> type) {
        if (level == null || !linkedCabinets.contains(pos) || !isInRange(pos) || !level.isLoaded(pos)) return null;
        BlockEntity be = level.getBlockEntity(pos);
        if (!type.isInstance(be) || !(be instanceof LinkableCabinet cabinet) || !worldPosition.equals(cabinet.getControllerPos())) return null;
        return type.cast(be);
    }

    public List<Map.Entry<ResourceLocation, FolderRef>> getIndexEntries() {
        ensureIndex();
        return indexEntries;
    }

    public List<FolderRef> getFolderRefs(ResourceLocation itemId) {
        ensureIndex();
        return itemIndex.getOrDefault(itemId, List.of());
    }

    public List<TankRef> getFluidTanks() {
        ensureIndex();
        return fluidTanks;
    }

    public boolean isInRange(BlockPos pos) {
        int range = getRange();
        return worldPosition.distSqr(pos) <= (double) range * range;
    }

    public int getRange() {
        ItemStack upgrade = inventory.getStackInSlot(0);
        if (upgrade.getItem() instanceof NetheriteRangeUpgradeItem) return Config.getNetheriteRangeUpgrade();
        if (upgrade.getItem() instanceof DiamondRangeUpgradeItem) return Config.getDiamondRangeUpgrade();
        if (upgrade.getItem() instanceof IronRangeUpgradeItem) return Config.getIronRangeUpgrade();
        return Config.getFilingIndexBaseRange();
    }

    public boolean isLinked(BlockPos pos) {
        return linkedCabinets.contains(pos);
    }

    public void addCabinet(BlockPos pos) {
        if (!linkedCabinets.add(pos.immutable())) return;
        setChanged();
        syncToClient();
        scheduleFlush(pos);
    }

    public void removeCabinet(BlockPos pos) {
        if (!linkedCabinets.remove(pos)) return;
        setChanged();
        syncToClient();
        scheduleFlush(pos);
    }

    public void clearAllLinkedCabinets() {
        if (level != null && !level.isClientSide()) {
            for (BlockPos pos : linkedCabinets) {
                if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof LinkableCabinet cabinet
                        && worldPosition.equals(cabinet.getControllerPos())) {
                    cabinet.clearControllerPos();
                }
            }
        }
        linkedCabinets.clear();
        itemIndex.clear();
        indexEntries.clear();
        fluidTanks.clear();
        pendingFlush.clear();
        setChanged();
    }

    public Set<BlockPos> getLinkedCabinets() {
        return Collections.unmodifiableSet(linkedCabinets);
    }

    public int getLinkedCabinetCount() {
        return linkedCabinets.size();
    }

    @Nullable
    public IItemHandler getCapabilityHandler(@Nullable Direction side) {
        return itemHandler;
    }

    @Nullable
    public IFluidHandler getFluidCapabilityHandler(@Nullable Direction side) {
        return fluidHandler;
    }

    private void updateConnectedState() {
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof FilingIndexBlock)) return;
        boolean connected = !linkedCabinets.isEmpty();
        if (state.getValue(FilingIndexBlock.CONNECTED) != connected) {
            level.setBlock(worldPosition, state.setValue(FilingIndexBlock.CONNECTED, connected), 3);
        }
    }

    private void syncToClient() {
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
        }
    }

    public void drops() {
        SimpleContainer inv = new SimpleContainer(inventory.getSlots());
        for (int i = 0; i < inventory.getSlots(); i++) {
            inv.setItem(i, inventory.getStackInSlot(i));
        }
        Containers.dropContents(level, worldPosition, inv);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("inventory", inventory.serializeNBT(registries));
        ListTag cabinetList = new ListTag();
        for (BlockPos pos : linkedCabinets) {
            cabinetList.add(LongTag.valueOf(pos.asLong()));
        }
        tag.put("linkedCabinets", cabinetList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inventory.deserializeNBT(registries, tag.getCompound("inventory"));
        linkedCabinets.clear();
        ListTag cabinetList = tag.getList("linkedCabinets", Tag.TAG_LONG);
        for (int i = 0; i < cabinetList.size(); i++) {
            linkedCabinets.add(BlockPos.of(((LongTag) cabinetList.get(i)).getAsLong()));
        }
        itemIndexDirty = true;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("blockentity.realfilingreborn.filing_index_name");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new FilingIndexMenu(id, playerInventory, this);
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
}