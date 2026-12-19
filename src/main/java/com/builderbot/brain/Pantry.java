package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** Picks the best food to bring you: the most filling thing in storage, or something it can cook. */
public final class Pantry {
    /** Foods it won't bring: bad for you, or too precious to eat casually. */
    private static final Set<Item> NOPE = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH,
            Items.CHICKEN, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW);
    private static final List<Item> COOKABLE = List.of(Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_MUTTON,
            Items.COOKED_CHICKEN, Items.BAKED_POTATO, Items.BREAD, Items.COOKED_COD, Items.COOKED_SALMON, Items.CARROT, Items.APPLE);

    @Nullable
    public static Item pick(BotBrain b) {
        Item best = null;
        double bestScore = 0;
        for (BlockPos p : Storage.containers(b)) {
            IItemHandler h = Storage.handler(b, p);
            if (h == null) continue;
            for (int i = 0; i < h.getSlots(); i++) {
                double s = score(h.getStackInSlot(i));
                if (s > bestScore) { bestScore = s; best = h.getStackInSlot(i).getItem(); }
            }
        }
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            double s = score(b.inv().getItem(i));
            if (s > bestScore) { bestScore = s; best = b.inv().getItem(i).getItem(); }
        }
        if (best != null && !(bestScore < 6 && cookableSoon(b) != null)) return best;
        Item cook = cookableSoon(b);
        return cook != null ? cook : best;
    }

    /** Something better it could cook or make from what's around (raw meat, potatoes, wheat). */
    @Nullable
    private static Item cookableSoon(BotBrain b) {
        boolean was = b.localOnly;
        b.localOnly = true;
        try {
            for (Item it : COOKABLE) {
                List<Planner.Choice> ways = Planner.rank(b, it);
                if (ways.stream().anyMatch(c -> c.how() == Planner.How.RECIPE || c.how() == Planner.How.GATHER)) return it;
            }
            return null;
        } finally {
            b.localOnly = was;
        }
    }

    private static double score(ItemStack s) {
        if (s.isEmpty() || NOPE.contains(s.getItem())) return 0;
        FoodProperties f = s.getItem().getFoodProperties(s, null);
        if (f == null) return 0;
        return f.getNutrition() + f.getNutrition() * f.getSaturationModifier() * 2;
    }

    private Pantry() {}
}
