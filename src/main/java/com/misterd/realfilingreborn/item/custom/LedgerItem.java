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
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import javax.annotation.Nullable;
import java.util.List;

public class LedgerItem extends Item {
    private static final int MAX_SELECTION_SIZE = 1000;
    private static final int MAX_SELECTION_DIMENSION = 32;

    public LedgerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide()) {
            if (player.isShiftKeyDown()) {
                toggleOperationMode(stack, player);
            } else {
                toggleSelectionMode(stack, player);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.FAIL;
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;

        ItemStack stack = context.getItemInHand();
        Block block = level.getBlockState(pos).getBlock();

        if (block instanceof FilingIndexBlock) {
            if (!level.isClientSide()) selectController(stack, pos, player);
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        if (block instanceof FilingCabinetBlock || block instanceof FluidCabinetBlock) {
            if (!level.isClientSide()) {
                if (getData(stack).selectionMode() == LedgerData.SelectionMode.SINGLE) {
                    handleSingleCabinetAction(level, pos, stack, player);
                } else {
                    handleMultiCabinetAction(level, pos, stack, player);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        return InteractionResult.PASS;
    }

    private LedgerData getData(ItemStack stack) {
        return stack.getOrDefault(RFRDataComponents.LEDGER_DATA.get(), LedgerData.DEFAULT);
    }

    private void setData(ItemStack stack, LedgerData data) {
        stack.set(RFRDataComponents.LEDGER_DATA.get(), data);
    }

    private void toggleOperationMode(ItemStack stack, Player player) {
        LedgerData data = getData(stack);
        LedgerData.OperationMode newMode = data.operationMode() == LedgerData.OperationMode.ADD
                ? LedgerData.OperationMode.REMOVE : LedgerData.OperationMode.ADD;
        setData(stack, data.withOperationMode(newMode));
        player.displayClientMessage(Component.translatable(newMode == LedgerData.OperationMode.ADD
                ? "item.realfilingreborn.ledger.mode.add"
                : "item.realfilingreborn.ledger.mode.remove"), true);
    }

    private void toggleSelectionMode(ItemStack stack, Player player) {
        LedgerData data = getData(stack);
        LedgerData.SelectionMode newMode = data.selectionMode() == LedgerData.SelectionMode.SINGLE
                ? LedgerData.SelectionMode.MULTI : LedgerData.SelectionMode.SINGLE;
        setData(stack, data.withSelectionMode(newMode));
        player.displayClientMessage(Component.translatable(newMode == LedgerData.SelectionMode.SINGLE
                ? "item.realfilingreborn.ledger.selection.single"
                : "item.realfilingreborn.ledger.selection.multi"), true);
    }

    private void selectController(ItemStack stack, BlockPos pos, Player player) {
        setData(stack, getData(stack).withSelectedController(pos).withFirstMultiPos(null));
        player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.controller.selected",
                pos.getX(), pos.getY(), pos.getZ()), true);
    }

    @Nullable
    private FilingIndexBlockEntity getSelectedIndex(Level level, LedgerData data) {
        BlockPos pos = data.selectedController();
        if (pos == null || !level.isLoaded(pos)) return null;
        return level.getBlockEntity(pos) instanceof FilingIndexBlockEntity index ? index : null;
    }

    private static boolean link(Level level, BlockPos cabinetPos, FilingIndexBlockEntity index) {
        if (!level.isLoaded(cabinetPos) || !(level.getBlockEntity(cabinetPos) instanceof LinkableCabinet cabinet)) return false;
        BlockPos oldPos = cabinet.getControllerPos();
        if (oldPos != null && !oldPos.equals(index.getBlockPos())) detach(level, cabinetPos, oldPos);
        cabinet.setControllerPos(index.getBlockPos());
        index.addCabinet(cabinetPos);
        return true;
    }

    private static boolean unlink(Level level, BlockPos cabinetPos) {
        if (!level.isLoaded(cabinetPos) || !(level.getBlockEntity(cabinetPos) instanceof LinkableCabinet cabinet)) return false;
        BlockPos oldPos = cabinet.getControllerPos();
        if (oldPos == null) return false;
        cabinet.clearControllerPos();
        detach(level, cabinetPos, oldPos);
        return true;
    }

    private static void detach(Level level, BlockPos cabinetPos, BlockPos indexPos) {
        if (level.isLoaded(indexPos) && level.getBlockEntity(indexPos) instanceof FilingIndexBlockEntity index) {
            index.removeCabinet(cabinetPos);
        }
    }

    private void handleSingleCabinetAction(Level level, BlockPos cabinetPos, ItemStack stack, Player player) {
        LedgerData data = getData(stack);

        if (data.operationMode() == LedgerData.OperationMode.REMOVE) {
            unlink(level, cabinetPos);
            player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.cabinet.unlinked"), true);
            return;
        }

        FilingIndexBlockEntity index = getSelectedIndex(level, data);
        if (index == null) {
            player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.error.no_controller"), true);
            return;
        }

        if (!index.isInRange(cabinetPos)) {
            player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.cabinet.out_of_range"), true);
            return;
        }

        if (link(level, cabinetPos, index)) {
            player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.cabinet.linked"), true);
        }
    }

    private void handleMultiCabinetAction(Level level, BlockPos cabinetPos, ItemStack stack, Player player) {
        LedgerData data = getData(stack);
        if (data.firstMultiPos() == null) {
            setData(stack, data.withFirstMultiPos(cabinetPos));
            player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.multi.start",
                    cabinetPos.getX(), cabinetPos.getY(), cabinetPos.getZ()), true);
            return;
        }

        BlockPos first = data.firstMultiPos();
        setData(stack, data.withFirstMultiPos(null));

        boolean adding = data.operationMode() == LedgerData.OperationMode.ADD;
        FilingIndexBlockEntity index = getSelectedIndex(level, data);
        if (adding && index == null) {
            player.displayClientMessage(Component.translatable("item.realfilingreborn.ledger.error.no_controller"), true);
            return;
        }

        int minX = Math.min(first.getX(), cabinetPos.getX());
        int minY = Math.min(first.getY(), cabinetPos.getY());
        int minZ = Math.min(first.getZ(), cabinetPos.getZ());
        int maxX = Math.min(Math.max(first.getX(), cabinetPos.getX()), minX + MAX_SELECTION_DIMENSION);
        int maxY = Math.min(Math.max(first.getY(), cabinetPos.getY()), minY + MAX_SELECTION_DIMENSION);
        int maxZ = Math.min(Math.max(first.getZ(), cabinetPos.getZ()), minZ + MAX_SELECTION_DIMENSION);

        int processed = 0;
        for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (processed >= MAX_SELECTION_SIZE) break;
            BlockPos current = pos.immutable();
            if (adding) {
                if (index.isInRange(current) && link(level, current, index)) processed++;
            } else if (unlink(level, current)) {
                processed++;
            }
        }

        player.displayClientMessage(Component.translatable(adding
                ? "item.realfilingreborn.ledger.multi.linked"
                : "item.realfilingreborn.ledger.multi.unlinked", processed), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        LedgerData data = getData(stack);

        tooltip.add(Component.translatable("item.realfilingreborn.ledger.subtitle").withStyle(ChatFormatting.LIGHT_PURPLE));
        tooltip.add(data.operationMode() == LedgerData.OperationMode.ADD
                ? Component.translatable("item.realfilingreborn.ledger.tooltip.operation.add").withStyle(ChatFormatting.GREEN)
                : Component.translatable("item.realfilingreborn.ledger.tooltip.operation.remove").withStyle(ChatFormatting.RED));
        tooltip.add(data.selectionMode() == LedgerData.SelectionMode.SINGLE
                ? Component.translatable("item.realfilingreborn.ledger.tooltip.selection.single").withStyle(ChatFormatting.AQUA)
                : Component.translatable("item.realfilingreborn.ledger.tooltip.selection.multi").withStyle(ChatFormatting.AQUA));

        if (data.selectedController() != null) {
            BlockPos c = data.selectedController();
            tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.controller.selected",
                    c.getX(), c.getY(), c.getZ()).withStyle(ChatFormatting.YELLOW));
        } else {
            tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.controller.none").withStyle(ChatFormatting.GRAY));
        }

        if (data.firstMultiPos() != null) {
            BlockPos m = data.firstMultiPos();
            tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.multi.active",
                    m.getX(), m.getY(), m.getZ()).withStyle(ChatFormatting.WHITE));
        }

        tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.selection").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.operation").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.controller").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.realfilingreborn.ledger.tooltip.usage.cabinet").withStyle(ChatFormatting.GRAY));
    }
}