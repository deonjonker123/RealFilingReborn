package com.misterd.realfilingreborn.util;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class FluidHelper {
    private static final Map<ResourceLocation, ItemStack> FLUID_BUCKET_CACHE = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, String> FLUID_NAME_CACHE = new ConcurrentHashMap<>();

    public static boolean isValidFluid(@Nullable Fluid fluid) {
        return fluid != null && fluid != Fluids.EMPTY && getFluidId(fluid) != null;
    }

    public static boolean isValidFluid(@Nullable ResourceLocation fluidId) {
        return fluidId != null && isValidFluid(getFluidFromId(fluidId));
    }

    @Nullable
    public static ResourceLocation getFluidId(@Nullable Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY) return null;
        return BuiltInRegistries.FLUID.getKey(fluid);
    }

    public static Fluid getFluidFromId(@Nullable ResourceLocation fluidId) {
        if (fluidId == null) return Fluids.EMPTY;
        return BuiltInRegistries.FLUID.get(fluidId);
    }

    public static ItemStack getBucketForFluid(ResourceLocation fluidId) {
        if (!isValidFluid(fluidId)) return ItemStack.EMPTY;
        return FLUID_BUCKET_CACHE.computeIfAbsent(fluidId, id -> {
            Fluid fluid = getFluidFromId(id);
            if (fluid == Fluids.WATER) return new ItemStack(Items.WATER_BUCKET);
            if (fluid == Fluids.LAVA) return new ItemStack(Items.LAVA_BUCKET);
            Fluid still = getFluidFromId(getStillFluid(id));
            for (Item item : BuiltInRegistries.ITEM) {
                if (item instanceof BucketItem bucket && (bucket.content == fluid || bucket.content == still)) {
                    return new ItemStack(item);
                }
            }
            return ItemStack.EMPTY;
        }).copy();
    }

    public static String getFluidDisplayName(@Nullable ResourceLocation fluidId) {
        if (fluidId == null) return "Unknown Fluid";
        return FLUID_NAME_CACHE.computeIfAbsent(fluidId, id -> {
            Fluid fluid = getFluidFromId(id);
            if (fluid == Fluids.EMPTY) return formatFluidName(id.getPath());
            return fluid.getFluidType().getDescription().getString();
        });
    }

    private static String formatFluidName(String path) {
        String cleaned = path.replace("_", " ").replace("flowing", "").trim();
        if (cleaned.isEmpty()) return path;
        return Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
    }

    public static boolean areFluidsCompatible(@Nullable ResourceLocation fluidId1, @Nullable ResourceLocation fluidId2) {
        if (fluidId1 == null || fluidId2 == null) return false;
        return fluidId1.equals(fluidId2) || Objects.equals(getStillFluid(fluidId1), getStillFluid(fluidId2));
    }

    @Nullable
    public static ResourceLocation getStillFluid(@Nullable ResourceLocation fluidId) {
        if (fluidId == null) return null;
        if (!(getFluidFromId(fluidId) instanceof FlowingFluid flowing)) return fluidId;
        ResourceLocation stillId = getFluidId(flowing.getSource());
        return stillId != null ? stillId : fluidId;
    }
}