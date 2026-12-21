package com.builderbot.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * When a build calls for something it can't get here (oak in a jungle, red wool with no red dye), use the nearest
 * equivalent it can get: the same kind of wooden block in another wood (keeping the whole build in one wood), or
 * another block of the same family (any wool, any terracotta, any glass...). Shapes and facings are kept.
 */
public final class Substitutes {
    // longest names first so "dark_oak" wins over "oak"
    private static final String[] WOODS = {"dark_oak", "mangrove", "jungle", "spruce", "acacia", "cherry", "birch", "crimson", "warped", "oak"};

    @SuppressWarnings("unchecked")
    private static final List<TagKey<Block>> FAMILIES = List.of(BlockTags.WOOL, BlockTags.WOOL_CARPETS, BlockTags.TERRACOTTA,
            net.minecraftforge.common.Tags.Blocks.GLASS, net.minecraftforge.common.Tags.Blocks.GLASS_PANES, BlockTags.BEDS,
            BlockTags.STONE_BRICKS, BlockTags.PLANKS, BlockTags.WOODEN_SLABS, BlockTags.WOODEN_STAIRS, BlockTags.WOODEN_FENCES,
            BlockTags.FENCE_GATES, BlockTags.WOODEN_DOORS, BlockTags.WOODEN_TRAPDOORS, BlockTags.WOODEN_BUTTONS, BlockTags.WOODEN_PRESSURE_PLATES);

    /** The wood a block is made of ("oak" for oak_stairs), or null. */
    @Nullable
    static String woodOf(Block bl) {
        String path = BuiltInRegistries.BLOCK.getKey(bl).getPath();
        for (String w : WOODS) if (path.startsWith(w + "_") || path.startsWith("stripped_" + w + "_")) return w;
        return null;
    }

    /** The same block in another wood (oak_stairs -> jungle_stairs), or null if there isn't one. */
    @Nullable
    static Block inWood(Block bl, String wood) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(bl);
        String from = woodOf(bl);
        if (from == null) return null;
        ResourceLocation to = new ResourceLocation(id.getNamespace(), id.getPath().replaceFirst(from, wood));
        Block b = BuiltInRegistries.BLOCK.get(to);
        return b == Blocks.AIR ? null : b;
    }

    /** The wood it can most easily get here (trees nearby, wood in storage), other than {@code not}. */
    @Nullable
    static String bestWood(BotBrain b, Set<String> not) {
        String best = null;
        double bestCost = Planner.INF;
        for (String w : WOODS) {
            if (not.contains(w)) continue;
            Item planks = BuiltInRegistries.ITEM.get(new ResourceLocation("minecraft", w + "_planks"));
            double c = Planner.costOf(b, planks);
            if (c < bestCost) { bestCost = c; best = w; }
        }
        return best;
    }

    /** Something to use instead of {@code bl}, or null. */
    @Nullable
    public static Block find(BotBrain b, Block bl, Set<String> badWoods) {
        String wood = woodOf(bl);
        if (wood != null) {
            badWoods.add(wood);
            String w = bestWood(b, badWoods);
            if (w != null) { Block s = inWood(bl, w); if (s != null) return s; }
        }
        for (TagKey<Block> tag : FAMILIES) {
            if (!bl.defaultBlockState().is(tag)) continue;
            Block best = null;
            double bestCost = Planner.INF;
            for (var h : BuiltInRegistries.BLOCK.getTagOrEmpty(tag)) {
                Block c = h.value();
                if (c == bl || c.asItem() == net.minecraft.world.item.Items.AIR || Facts.valuable(c.asItem())) continue;
                double cost = Planner.costOf(b, c.asItem());
                if (cost < bestCost) { bestCost = cost; best = c; }
            }
            if (best != null) return best;
        }
        return null;
    }

    /** {@code to} with the same shape/facing/half... as {@code from} wherever they share a property. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static BlockState copyState(BlockState from, Block to) {
        BlockState s = to.defaultBlockState();
        for (Property p : from.getProperties()) {
            Property tp = to.getStateDefinition().getProperty(p.getName());
            if (tp == null) continue;
            String name = p.getName(from.getValue(p));        // the value's own name, e.g. "north", "top"
            java.util.Optional v = tp.getValue(name);
            if (v.isPresent()) s = s.setValue(tp, (Comparable) v.get());
        }
        return s;
    }

    private Substitutes() {}
}
