package com.misterd.realfilingreborn.capability;

import com.misterd.realfilingreborn.blockentity.custom.FilingIndexBlockEntity;
import com.misterd.realfilingreborn.blockentity.custom.FluidCabinetBlockEntity;
import com.misterd.realfilingreborn.util.FluidHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public class FilingIndexFluidHandler implements IFluidHandler {
    private final FilingIndexBlockEntity index;

    public FilingIndexFluidHandler(FilingIndexBlockEntity index) {
        this.index = index;
    }

    @Override
    public int getTanks() {
        return index.getFluidTanks().size();
    }

    @Override
    @NotNull
    public FluidStack getFluidInTank(int tank) {
        List<FilingIndexBlockEntity.TankRef> tanks = index.getFluidTanks();
        return tank < 0 || tank >= tanks.size() ? FluidStack.EMPTY : tanks.get(tank).fluid().copy();
    }

    @Override
    public int getTankCapacity(int tank) {
        List<FilingIndexBlockEntity.TankRef> tanks = index.getFluidTanks();
        return tank < 0 || tank >= tanks.size() ? 0 : tanks.get(tank).capacity();
    }

    @Override
    public boolean isFluidValid(int tank, @NotNull FluidStack stack) {
        List<FilingIndexBlockEntity.TankRef> tanks = index.getFluidTanks();
        if (tank < 0 || tank >= tanks.size() || stack.isEmpty() || !FluidHelper.isValidFluid(stack.getFluid())) return false;
        FluidStack stored = tanks.get(tank).fluid();
        return stored.isEmpty() || FluidHelper.areFluidsCompatible(FluidHelper.getFluidId(stored.getFluid()), FluidHelper.getFluidId(stack.getFluid()));
    }

    @Override
    public int fill(FluidStack resource, FluidAction action) {
        if (resource.isEmpty() || !FluidHelper.isValidFluid(resource.getFluid())) return 0;
        ResourceLocation fluidId = FluidHelper.getStillFluid(FluidHelper.getFluidId(resource.getFluid()));
        int filled = 0;
        for (int pass = 0; pass < 2 && filled < resource.getAmount(); pass++) {
            for (FilingIndexBlockEntity.TankRef tank : index.getFluidTanks()) {
                if (filled >= resource.getAmount()) break;
                if (tank.fluid().isEmpty() != (pass == 1)) continue;
                FluidCabinetBlockEntity cabinet = index.getLinkedCabinet(tank.cabinetPos(), FluidCabinetBlockEntity.class);
                if (cabinet == null) continue;
                filled += FluidCabinetBlockEntity.changeCanister(cabinet.inventory, tank.slot(), fluidId, resource.getAmount() - filled, action.simulate());
            }
        }
        return filled;
    }

    @Override
    @NotNull
    public FluidStack drain(FluidStack resource, FluidAction action) {
        if (resource.isEmpty()) return FluidStack.EMPTY;
        ResourceLocation fluidId = FluidHelper.getStillFluid(FluidHelper.getFluidId(resource.getFluid()));
        if (fluidId == null) return FluidStack.EMPTY;
        int drained = 0;
        for (FilingIndexBlockEntity.TankRef tank : index.getFluidTanks()) {
            if (drained >= resource.getAmount()) break;
            if (tank.fluid().isEmpty()) continue;
            FluidCabinetBlockEntity cabinet = index.getLinkedCabinet(tank.cabinetPos(), FluidCabinetBlockEntity.class);
            if (cabinet == null) continue;
            drained += FluidCabinetBlockEntity.changeCanister(cabinet.inventory, tank.slot(), fluidId, -(resource.getAmount() - drained), action.simulate());
        }
        return drained > 0 ? resource.copyWithAmount(drained) : FluidStack.EMPTY;
    }

    @Override
    @NotNull
    public FluidStack drain(int maxDrain, FluidAction action) {
        if (maxDrain <= 0) return FluidStack.EMPTY;
        for (FilingIndexBlockEntity.TankRef tank : index.getFluidTanks()) {
            if (!tank.fluid().isEmpty()) return drain(tank.fluid().copyWithAmount(maxDrain), action);
        }
        return FluidStack.EMPTY;
    }
}