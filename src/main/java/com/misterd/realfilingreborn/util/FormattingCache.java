package com.misterd.realfilingreborn.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FormattingCache {
    private static final Map<Integer, String> ITEM_COUNT_CACHE = new ConcurrentHashMap<>();
    private static final int MAX_CACHE_SIZE = 10000;

    public static String getFormattedItemCount(int count) {
        if (ITEM_COUNT_CACHE.size() > MAX_CACHE_SIZE) ITEM_COUNT_CACHE.clear();
        return ITEM_COUNT_CACHE.computeIfAbsent(count, c -> {
            if (c >= 1_000_000) return String.format("%.1fM", c / 1_000_000.0);
            if (c >= 1_000) return String.format("%.1fK", c / 1_000.0);
            return String.valueOf(c);
        });
    }
}