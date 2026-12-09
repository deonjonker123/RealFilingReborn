package com.misterd.realfilingreborn;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    private static final ModConfigSpec.Builder COMMON_BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec COMMON_CONFIG;

    private static ModConfigSpec.IntValue FILING_INDEX_BASE_RANGE;
    private static ModConfigSpec.IntValue IRON_RANGE_UPGRADE;
    private static ModConfigSpec.IntValue DIAMOND_RANGE_UPGRADE;
    private static ModConfigSpec.IntValue NETHERITE_RANGE_UPGRADE;

    static {
        buildCommonConfig();
        COMMON_CONFIG = COMMON_BUILDER.build();
    }

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, COMMON_CONFIG);
    }

    private static void buildCommonConfig() {
        COMMON_BUILDER.comment("Filing Index Ranges - Configure range limits for the Filing Index and upgrades")
                .push("filing_index_ranges");

        FILING_INDEX_BASE_RANGE = COMMON_BUILDER
                .comment("Base Filing Index range (blocks)", "Default range with no upgrades installed")
                .defineInRange("base_range", 8, 4, 32);

        IRON_RANGE_UPGRADE = COMMON_BUILDER
                .comment("Range with Iron Range Upgrade installed (blocks)")
                .defineInRange("iron_range", 16, 8, 64);

        DIAMOND_RANGE_UPGRADE = COMMON_BUILDER
                .comment("Range with Diamond Range Upgrade installed (blocks)")
                .defineInRange("diamond_range", 32, 16, 128);

        NETHERITE_RANGE_UPGRADE = COMMON_BUILDER
                .comment(
                        "Range with Netherite Range Upgrade installed (blocks)",
                        "WARNING: Large ranges can significantly impact server performance!",
                        "A range of 64 covers a 128x128 block area - use with caution on multiplayer servers"
                )
                .defineInRange("netherite_range", 64, 32, 256);

        COMMON_BUILDER.pop();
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