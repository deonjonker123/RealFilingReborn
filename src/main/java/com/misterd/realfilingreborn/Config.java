package com.misterd.realfilingreborn;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    private static final ModConfigSpec.IntValue FILING_INDEX_BASE_RANGE;
    private static final ModConfigSpec.IntValue IRON_RANGE_UPGRADE;
    private static final ModConfigSpec.IntValue DIAMOND_RANGE_UPGRADE;
    private static final ModConfigSpec.IntValue NETHERITE_RANGE_UPGRADE;
    private static final ModConfigSpec COMMON_CONFIG;

    static {
        BUILDER.comment("Filing Index Ranges - Configure range limits for the Filing Index and upgrades")
                .push("filing_index_ranges");

        FILING_INDEX_BASE_RANGE = BUILDER
                .comment("Base Filing Index range (blocks)", "Default range with no upgrades installed")
                .defineInRange("base_range", 8, 4, 32);

        IRON_RANGE_UPGRADE = BUILDER
                .comment("Range with Iron Range Upgrade installed (blocks)")
                .defineInRange("iron_range", 16, 8, 64);

        DIAMOND_RANGE_UPGRADE = BUILDER
                .comment("Range with Diamond Range Upgrade installed (blocks)")
                .defineInRange("diamond_range", 32, 16, 128);

        NETHERITE_RANGE_UPGRADE = BUILDER
                .comment(
                        "Range with Netherite Range Upgrade installed (blocks)",
                        "WARNING: Large ranges can significantly impact server performance!",
                        "The range is a radius: 64 reaches 64 blocks in every direction from the index"
                )
                .defineInRange("netherite_range", 64, 32, 256);

        BUILDER.pop();
        COMMON_CONFIG = BUILDER.build();
    }

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, COMMON_CONFIG);
    }

    public static int getFilingIndexBaseRange() {
        return FILING_INDEX_BASE_RANGE.get();
    }

    public static int getIronRangeUpgrade() {
        return IRON_RANGE_UPGRADE.get();
    }

    public static int getDiamondRangeUpgrade() {
        return DIAMOND_RANGE_UPGRADE.get();
    }

    public static int getNetheriteRangeUpgrade() {
        return NETHERITE_RANGE_UPGRADE.get();
    }
}