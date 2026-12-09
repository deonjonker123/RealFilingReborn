package com.misterd.realfilingreborn.item.custom;

import com.misterd.realfilingreborn.block.custom.FilingCabinetBlock;
import com.misterd.realfilingreborn.block.custom.FilingIndexBlock;
import com.misterd.realfilingreborn.block.custom.FluidCabinetBlock;
import com.misterd.realfilingreborn.blockentity.custom.FilingIndexBlockEntity;
import com.misterd.realfilingreborn.blockentity.custom.LinkableCabinet;
import com.misterd.realfilingreborn.component.RFRDataComponents;
import com.misterd.realfilingreborn.component.custom.LedgerData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import javax.annotation.Nullable;
import java.util.function.Consumer;

public class LedgerItem extends Item {
    private static final int MAX_SELECTION_SIZE = 1000;
    private static final int MAX_SELECTION_DIMENSION = 32;

    public LedgerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide()) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.isShiftKeyDown()) toggleOperationMode(stack, player);
            else toggleSelectionMode(stack, player);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown()) return InteractionResult.PASS;

        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Block block = level.getBlockState(pos).getBlock();
        boolean isIndex = block instanceof FilingIndexBlock;
        boolean isCabinet = block instanceof FilingCabinetBlock || block instanceof FluidCabinetBlock;
        if (!isIndex && !isCabinet) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;

        ItemStack stack = context.getItemInHand();
        if (isIndex) {
            selectController(stack, pos, player);
        } else if (getData(stack).selectionMode() == LedgerData.SelectionMode.SINGLE) {
            handleSingleCabinetAction(level, pos, stack, player);
        } else {
            handleMultiCabinetAction(level, pos, stack, player);
        }
        return InteractionResult.SUCCESS;
    }

    private LedgerData getData(ItemStack stack) {
        return stack.getOrDefault(RFRDataComponents.LEDGER_DATA.get(), LedgerData.DEFAULT);
    }

    private void setData(ItemStack stack, LedgerData data) {
        stack.set(RFRDataComponents.LEDGER_DATA.get(), data);
    }

    @Nullable
    private FilingIndexBlockEntity loadedIndex(Level level, @Nullable BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) return null;
        return level.getBlockEntity(pos) instanceof FilingIndexBlockEntity index ? index : null;
    }

    private void link(Level level, LinkableCabinet cabinet, BlockPos cabinetPos, FilingIndexBlockEntity index) {
        BlockPos old = cabinet.getControllerPos();
        if (old != null && !old.equals(index.getBlockPos())) {
            FilingIndexBlockEntity oldIndex = loadedIndex(level, old);
            if (oldIndex != null) oldIndex.removeCabinet(cabinetPos);
        }
        cabinet.setControllerPos(index.getBlockPos());
        index.addCabinet(cabinetPos);
    }

    private void unlink(Level level, LinkableCabinet cabinet, BlockPos cabinetPos) {
        FilingIndexBlockEntity oldIndex = loadedIndex(level, cabinet.getControllerPos());
        cabinet.clearControllerPos();
        if (oldIndex != null) oldIndex.removeCabinet(cabinetPos);
    }

    private void toggleOperationMode(ItemStack stack, Player player) {
        LedgerData data = getData(stack);
        LedgerData.OperationMode newMode = data.operationMode() == LedgerData.OperationMode.ADD
                ? LedgerData.OperationMode.REMOVE
                : LedgerData.OperationMode.ADD;
        setData(stack, data.withOperationMode(newMode));
        player.sendOverlayMessage(Component.translatable(
                newMode == LedgerData.OperationMode.ADD
                        ? "item.realfilingreborn.ledger.mode.add"
                        : "item.realfilingreborn.ledger.mode.remove"
        ));
    }

    private void toggleSelectionMode(ItemStack stack, Player player) {
        LedgerData data = getData(stack);
        LedgerData.SelectionMode newMode = data.selectionMode() == LedgerData.SelectionMode.SINGLE
                ? LedgerData.SelectionMode.MULTI
                : LedgerData.SelectionMode.SINGLE;
        setData(stack, data.withSelectionMode(newMode));
        player.sendOverlayMessage(Component.translatable(
                newMode == LedgerData.SelectionMode.SINGLE
                        ? "item.realfilingreborn.ledger.selection.single"
                        : "item.realfilingreborn.ledger.selection.multi"
        ));
    }

    private void selectController(ItemStack stack, BlockPos pos, Player player) {
        setData(stack, getData(stack).withSelectedController(pos).withFirstMultiPos(null));
        player.sendOverlayMessage(Component.translatable(
                "item.realfilingreborn.ledger.controller.selected",
                pos.getX(), pos.getY(), pos.getZ()
        ));
    }

    private void handleSingleCabinetAction(Level level, BlockPos cabinetPos, ItemStack stack, Player player) {
        if (!(level.getBlockEntity(cabinetPos) instanceof LinkableCabinet cabinet)) return;
        LedgerData data = getData(stack);

        if (data.operationMode() == LedgerData.OperationMode.REMOVE) {
            unlink(level, cabinet, cabinetPos);
            player.sendOverlayMessage(Component.translatable("item.realfilingreborn.ledger.cabinet.unlinked"));
            return;
        }

        FilingIndexBlockEntity index = loadedIndex(level, data.selectedController());
        if (index == null) {
            player.sendOverlayMessage(Component.translatable("item.realfilingreborn.ledger.error.no_controller"));
            return;
        }
        if (!index.isInRange(cabinetPos)) {
            player.sendOverlayMessage(Component.translatable("item.realfilingreborn.ledger.cabinet.out_of_range"));
            return;
        }
        link(level, cabinet, cabinetPos, index);
        player.sendOverlayMessage(Component.translatable("item.realfilingreborn.ledger.cabinet.linked"));
    }

    private void handleMultiCabinetAction(Level level, BlockPos pos, ItemStack stack, Player player) {
        LedgerData data = getData(stack);
        if (data.firstMultiPos() == null) {
            setData(stack, data.withFirstMultiPos(pos));
            player.sendOverlayMessage(Component.translatable(
                    "item.realfilingreborn.ledger.multi.start",
                    pos.getX(), pos.getY(), pos.getZ()
            ));
            return;
        }
        processMultiSelection(level, data.firstMultiPos(), pos, data, player);
        setData(stack, data.withFirstMultiPos(null));
    }

    private void processMultiSelection(Level level, BlockPos pos1, BlockPos pos2, LedgerData data, Player player) {
        boolean adding = data.operationMode() == LedgerData.OperationMode.ADD;
        FilingIndexBlockEntity index = loadedIndex(level, data.selectedController());
        if (adding && index == null) {
            player.sendOverlayMessage(Component.translatable("item.realfilingreborn.ledger.error.no_controller"));
            return;
        }

        int minX = Math.min(pos1.getX(), pos2.getX());
        int maxX = Math.min(Math.max(pos1.getX(), pos2.getX()), minX + MAX_SELECTION_DIMENSION);
        int minY = Math.min(pos1.getY(), pos2.getY());
        int maxY = Math.min(Math.max(pos1.getY(), pos2.getY()), minY + MAX_SELECTION_DIMENSION);
        int minZ = Math.min(pos1.getZ(), pos2.getZ());
        int maxZ = Math.min(Math.max(pos1.getZ(), pos2.getZ()), minZ + MAX_SELECTION_DIMENSION);

        int processed = 0;
        for (BlockPos cursor : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (processed >= MAX_SELECTION_SIZE) break;
            if (!level.isLoaded(cursor)) continue;
            if (!(level.getBlockEntity(cursor) instanceof LinkableCabinet cabinet)) continue;
            BlockPos current = cursor.immutable();
            if (adding) {
                if (!index.isInRange(current)) continue;
                link(level, cabinet, current, index);
            } else {
                unlink(level, cabinet, current);
            }
            processed++;
        }

        player.sendOverlayMessage(Component.translatable(
                adding ? "item.realfilingreborn.ledger.multi.linked" : "item.realfilingreborn.ledger.multi.unlinked",
                processed
        ));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> adder, TooltipFlag flag) {
        LedgerData data = getData(stack);

        adder.accept(Component.translatable("item.realfilingreborn.ledger.subtitle")
                .withStyle(ChatFormatting.LIGHT_PURPLE));

        adder.accept(data.operationMode() == LedgerData.OperationMode.ADD
                ? Component.translatable("item.realfilingreborn.ledger.tooltip.operation.add").withStyle(ChatFormatting.GREEN)
                : Component.translatable("item.realfilingreborn.ledger.tooltip.operation.remove").withStyle(ChatFormatting.RED));

        adder.accept(data.selectionMode() == LedgerData.SelectionMode.SINGLE
                ? Component.translatable("item.realfilingreborn.ledger.tooltip.selection.single").withStyle(ChatFormatting.AQUA)
                : Component.translatable("item.realfilingreborn.ledger.tooltip.selection.multi").withStyle(ChatFormatting.AQUA));

        if (data.selectedController() != null) {
            BlockPos c = data.selectedController();
            adder.accept(Component.translatable(
                    "item.realfilingreborn.ledger.tooltip.controller.selected",
                    c.getX(), c.getY(), c.getZ()
            ).withStyle(ChatFormatting.YELLOW));
        } else {
            adder.accept(Component.translatable("item.realfilingreborn.ledger.tooltip.controller.none").withStyle(ChatFormatting.GRAY));
        }

        if (data.firstMultiPos() != null) {
            BlockPos m = data.firstMultiPos();
            adder.accept(Component.translatable(
                    "item.realfilingreborn.ledger.tooltip.multi.active",
                    m.getX(), m.getY(), m.getZ()
            ).withStyle(ChatFormatting.GREEN));
        }

        adder.accept(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.selection")
                .withStyle(ChatFormatting.GOLD));
        adder.accept(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.operation")
                .withStyle(ChatFormatting.GREEN));
        adder.accept(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.controller")
                .withStyle(ChatFormatting.GRAY));
        adder.accept(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.cabinet")
                .withStyle(ChatFormatting.GRAY));
    }
}