package com.misterd.realfilingreborn.blockentity.custom;

import com.misterd.realfilingreborn.Config;
import com.misterd.realfilingreborn.block.custom.FilingIndexBlock;
import com.misterd.realfilingreborn.blockentity.RFRBlockEntities;
import com.misterd.realfilingreborn.capability.FilingIndexFluidHandler;
import com.misterd.realfilingreborn.capability.FilingIndexItemHandler;
import com.misterd.realfilingreborn.gui.custom.FilingIndexMenu;
import com.misterd.realfilingreborn.item.custom.DiamondRangeUpgradeItem;
import com.misterd.realfilingreborn.item.custom.FilingFolderItem;
import com.misterd.realfilingreborn.item.custom.IronRangeUpgradeItem;
import com.misterd.realfilingreborn.item.custom.NetheriteRangeUpgradeItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class FilingIndexBlockEntity extends BlockEntity implements MenuProvider {
    public record FolderRef(BlockPos cabinetPos, int slot, int count, int capacity) {}

    private final Map<Identifier, List<FolderRef>> itemIndex = new LinkedHashMap<>();
    private final List<Map.Entry<Identifier, FolderRef>> indexEntries = new ArrayList<>();
    private boolean itemIndexDirty = true;

    private final Set<BlockPos> pendingFlush = new LinkedHashSet<>();
    private boolean flushScheduled = false;

    private final Set<BlockPos> linkedCabinets = new LinkedHashSet<>();

    private final Map<Direction, FilingIndexItemHandler> handlers = new EnumMap<>(Direction.class);
    private final Map<Direction, FilingIndexFluidHandler> fluidHandlers = new EnumMap<>(Direction.class);

    private long lastDepositTime = -100;
    @Nullable
    private UUID lastDepositPlayer = null;

    public final ItemStacksResourceHandler inventory = new ItemStacksResourceHandler(1) {
        @Override
        public long getCapacityAsLong(int slot, ItemResource resource) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot, ItemStack previous) {
            setChanged();
            scheduleFlush();
        }
    };

    public FilingIndexBlockEntity(BlockPos pos, BlockState state) {
        super(RFRBlockEntities.FILING_INDEX_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            var server = serverLevel.getServer();
            server.schedule(new TickTask(server.getTickCount() + 1, () -> {
                if (!isRemoved()) scheduleFlush();
            }));
        }
    }

    public void scheduleFlush(BlockPos cabinetPos) {
        pendingFlush.add(cabinetPos);
        scheduleTick();
    }

    public void scheduleFlush() {
        itemIndexDirty = true;
        scheduleTick();
    }

    private void scheduleTick() {
        if (flushScheduled || level == null || level.isClientSide()) return;
        flushScheduled = true;
        level.scheduleTick(getBlockPos(), getBlockState().getBlock(), 1);
    }

    public void performScheduledUpdate() {
        flushScheduled = false;
        if (level == null) return;

        List<BlockPos> flushed = new ArrayList<>(pendingFlush);
        pendingFlush.clear();

        if (itemIndexDirty) {
            rebuildItemIndex();
        } else if (!flushed.isEmpty()) {
            flushed.forEach(this::patchCabinetInIndex);
            rebuildIndexEntries();
        }

        handlers.values().forEach(FilingIndexItemHandler::refreshSnapshot);
        fluidHandlers.values().forEach(FilingIndexFluidHandler::refreshSnapshot);

        for (BlockPos pos : flushed) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FilingCabinetBlockEntity) {
                BlockState cabinetState = level.getBlockState(pos);
                level.sendBlockUpdated(pos, cabinetState, cabinetState, 2);
            }
        }

        updateConnectedState();
        level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
    }

    private void rebuildItemIndex() {
        if (level == null) return;
        itemIndex.clear();
        boolean server = !level.isClientSide();

        Iterator<BlockPos> it = linkedCabinets.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            if (!level.isLoaded(pos)) continue;
            if (!(level.getBlockEntity(pos) instanceof LinkableCabinet cabinet) || !owns(cabinet)) {
                if (server) {
                    it.remove();
                    setChanged();
                }
                continue;
            }
            if (cabinet instanceof FilingCabinetBlockEntity filing && isInRange(pos)) {
                readCabinetIntoIndex(filing, pos);
            }
        }

        itemIndexDirty = false;
        rebuildIndexEntries();
    }

    private void patchCabinetInIndex(BlockPos cabinetPos) {
        itemIndex.values().forEach(refs -> refs.removeIf(r -> r.cabinetPos().equals(cabinetPos)));
        itemIndex.values().removeIf(List::isEmpty);

        if (!linkedCabinets.contains(cabinetPos) || !level.isLoaded(cabinetPos)) return;
        if (!(level.getBlockEntity(cabinetPos) instanceof LinkableCabinet cabinet) || !owns(cabinet)) {
            linkedCabinets.remove(cabinetPos);
            setChanged();
            return;
        }
        if (cabinet instanceof FilingCabinetBlockEntity filing && isInRange(cabinetPos)) {
            readCabinetIntoIndex(filing, cabinetPos);
        }
    }

    private void readCabinetIntoIndex(FilingCabinetBlockEntity cabinet, BlockPos pos) {
        for (int i = 0; i < cabinet.getSlotCount(); i++) {
            readFolderIntoIndex(cabinet.getStack(i), pos, i);
        }
    }

    private void readFolderIntoIndex(ItemStack folder, BlockPos pos, int slot) {
        if (!(folder.getItem() instanceof FilingFolderItem ff)) return;
        FilingFolderItem.FolderContents contents = folder.get(FilingFolderItem.FOLDER_CONTENTS.value());
        if (contents == null || contents.storedItemId().isEmpty()) return;
        itemIndex.computeIfAbsent(contents.storedItemId().get(), k -> new ArrayList<>())
                .add(new FolderRef(pos, slot, contents.count(), ff.getCapacity()));
    }

    private void rebuildIndexEntries() {
        indexEntries.clear();
        for (Map.Entry<Identifier, List<FolderRef>> e : itemIndex.entrySet()) {
            long totalCount = e.getValue().stream().mapToLong(FolderRef::count).sum();
            long totalCapacity = e.getValue().stream().mapToLong(FolderRef::capacity).sum();
            FolderRef first = e.getValue().get(0);
            FolderRef synthetic = new FolderRef(first.cabinetPos(), first.slot(),
                    (int) Math.min(totalCount, Integer.MAX_VALUE), (int) Math.min(totalCapacity, Integer.MAX_VALUE));
            indexEntries.add(Map.entry(e.getKey(), synthetic));
        }
    }

    public List<Map.Entry<Identifier, FolderRef>> getIndexEntries() {
        if (itemIndexDirty) rebuildItemIndex();
        return indexEntries;
    }

    public List<FolderRef> getFolderRefs(Identifier id) {
        if (itemIndexDirty) rebuildItemIndex();
        return itemIndex.getOrDefault(id, List.of());
    }

    public boolean owns(LinkableCabinet cabinet) {
        return getBlockPos().equals(cabinet.getControllerPos());
    }

    public boolean isLinked(BlockPos pos) {
        return linkedCabinets.contains(pos);
    }

    public boolean isInRange(BlockPos pos) {
        long range = getRange();
        return getBlockPos().distSqr(pos) <= range * range;
    }

    public int getRange() {
        Item upgrade = inventory.getResource(0).getItem();
        if (upgrade instanceof NetheriteRangeUpgradeItem) return Config.getNetheriteRangeUpgrade();
        if (upgrade instanceof DiamondRangeUpgradeItem) return Config.getDiamondRangeUpgrade();
        if (upgrade instanceof IronRangeUpgradeItem) return Config.getIronRangeUpgrade();
        return Config.getFilingIndexBaseRange();
    }

    public ItemStack getUpgradeStack() {
        ItemResource res = inventory.getResource(0);
        if (res.isEmpty()) return ItemStack.EMPTY;
        return res.toStack(inventory.getAmountAsInt(0));
    }

    public void addCabinet(BlockPos pos) {
        if (linkedCabinets.add(pos)) {
            setChanged();
            scheduleFlush(pos);
        }
    }

    public void removeCabinet(BlockPos pos) {
        if (linkedCabinets.remove(pos)) {
            setChanged();
            scheduleFlush(pos);
        }
    }

    public Set<BlockPos> getLinkedCabinets() {
        return new LinkedHashSet<>(linkedCabinets);
    }

    public int getLinkedCabinetCount() {
        return linkedCabinets.size();
    }

    @Nullable
    public ResourceHandler<ItemResource> getCapabilityHandler(@Nullable Direction side) {
        return handlers.computeIfAbsent(side != null ? side : Direction.UP, s -> new FilingIndexItemHandler(this));
    }

    @Nullable
    public ResourceHandler<FluidResource> getFluidCapabilityHandler(@Nullable Direction side) {
        return fluidHandlers.computeIfAbsent(side != null ? side : Direction.UP, s -> new FilingIndexFluidHandler(this));
    }

    private void updateConnectedState() {
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof FilingIndexBlock)) return;
        boolean connected = !linkedCabinets.isEmpty();
        if (connected != state.getValue(FilingIndexBlock.CONNECTED)) {
            level.setBlock(getBlockPos(), state.setValue(FilingIndexBlock.CONNECTED, connected), 3);
        }
    }

    public boolean registerDepositClick(Player player, long gameTime) {
        boolean doubleClick = player.getUUID().equals(lastDepositPlayer) && gameTime - lastDepositTime < 10;
        lastDepositTime = doubleClick ? -100 : gameTime;
        lastDepositPlayer = player.getUUID();
        return doubleClick;
    }

    public void clearAllLinkedCabinets() {
        if (level == null) return;
        for (BlockPos pos : linkedCabinets) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof LinkableCabinet cabinet && owns(cabinet)) {
                cabinet.clearControllerPos();
            }
        }
        linkedCabinets.clear();
        itemIndex.clear();
        indexEntries.clear();
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        clearAllLinkedCabinets();
        drops();
    }

    public void drops() {
        SimpleContainer inv = new SimpleContainer(inventory.size());
        for (int i = 0; i < inventory.size(); i++) {
            ItemResource res = inventory.getResource(i);
            if (!res.isEmpty()) {
                inv.setItem(i, res.toStack(inventory.getAmountAsInt(i)));
            }
        }
        Containers.dropContents(level, worldPosition, inv);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        inventory.serialize(output);
        output.putInt("linkedCabinetCount", linkedCabinets.size());
        int i = 0;
        for (BlockPos pos : linkedCabinets) {
            output.putLong("linkedCabinet_" + i++, pos.asLong());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        inventory.deserialize(input);
        linkedCabinets.clear();
        int count = input.getIntOr("linkedCabinetCount", 0);
        for (int i = 0; i < count; i++) {
            input.getLong("linkedCabinet_" + i).ifPresent(l -> linkedCabinets.add(BlockPos.of(l)));
        }
        itemIndexDirty = true;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("blockentity.realfilingreborn.filing_index_name");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new FilingIndexMenu(id, inv, this);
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