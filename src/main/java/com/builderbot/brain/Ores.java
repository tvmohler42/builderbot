package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.common.Tags;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which ore blocks drop which items (vanilla and modded, from the forge:ores tag),
 * which dimension they're in, and the best height to dig for them.
 */
public final class Ores {
    public record Info(Set<Block> blocks, boolean nether, int bestY) {}

    private static final Map<String, Integer> BEST_Y = new HashMap<>();
    static {
        BEST_Y.put("minecraft:diamond", -58);
        BEST_Y.put("minecraft:redstone", -58);
        BEST_Y.put("minecraft:raw_gold", -16);
        BEST_Y.put("minecraft:lapis_lazuli", 0);
        BEST_Y.put("minecraft:raw_iron", 16);
        BEST_Y.put("minecraft:raw_copper", 48);
        BEST_Y.put("minecraft:coal", 48);
        BEST_Y.put("minecraft:emerald", 100);
        BEST_Y.put("minecraft:andesite", 40);
        BEST_Y.put("minecraft:diorite", 40);
        BEST_Y.put("minecraft:granite", 40);
        BEST_Y.put("minecraft:tuff", -20);
        BEST_Y.put("minecraft:calcite", 40);
        BEST_Y.put("minecraft:cobbled_deepslate", -10);
        BEST_Y.put("create:raw_zinc", 40);
        BEST_Y.put("minecraft:ancient_debris", 15);
        BEST_Y.put("minecraft:quartz", 30);
        BEST_Y.put("minecraft:gold_nugget", 30);
    }

    private static Map<Item, Info> byItem;

    public static void invalidate() { byItem = null; }

    @Nullable
    public static Info info(ServerLevel level, Item item) {
        if (byItem == null) build(level);
        return byItem.get(item);
    }

    private static void build(ServerLevel level) {
        Map<Item, Set<Block>> overworld = new HashMap<>();
        Map<Item, Set<Block>> nether = new HashMap<>();
        for (Holder<Block> h : BuiltInRegistries.BLOCK.getTagOrEmpty(Tags.Blocks.ORES)) {
            Block bl = h.value();
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(bl);
            boolean isNether = id.getPath().contains("nether") || id.getPath().equals("ancient_debris");
            for (Item it : WorldScan.drops(level, bl.defaultBlockState(), BlockPos.ZERO)) {
                (isNether ? nether : overworld).computeIfAbsent(it, k -> new HashSet<>()).add(bl);
            }
        }
        // common underground stone: dig for it like an ore (andesite for Create's andesite alloy, etc.)
        for (Block bl : new Block[]{net.minecraft.world.level.block.Blocks.ANDESITE, net.minecraft.world.level.block.Blocks.DIORITE,
                net.minecraft.world.level.block.Blocks.GRANITE, net.minecraft.world.level.block.Blocks.TUFF,
                net.minecraft.world.level.block.Blocks.CALCITE, net.minecraft.world.level.block.Blocks.DEEPSLATE}) {
            for (Item it : WorldScan.drops(level, bl.defaultBlockState(), BlockPos.ZERO)) overworld.computeIfAbsent(it, k -> new HashSet<>()).add(bl);
        }
        Map<Item, Info> m = new HashMap<>();
        nether.forEach((it, bl) -> m.put(it, new Info(bl, true, y(it, 30))));
        overworld.forEach((it, bl) -> m.put(it, new Info(bl, false, y(it, 16)))); // overworld wins if both
        byItem = m;
    }

    private static int y(Item it, int fallback) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(it);
        return BEST_Y.getOrDefault(id.toString(), fallback);
    }

    public static boolean isNether(ServerLevel level) {
        return level.dimension() == Level.NETHER;
    }

    private Ores() {}
}
