package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraftforge.items.IItemHandler;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Carry specific items from the bot into home storage, next to matching items where possible. */
public class DepositTask extends Task {
    private final Map<Item, Integer> left;
    private Item current;
    private BlockPos chest;
    private final Set<BlockPos> fullFor = new HashSet<>();

    private final java.util.List<BlockPos> dests; // null = home storage

    public DepositTask(Map<Item, Integer> amounts) {
        this(amounts, null);
    }

    /** Put the items into these specific containers (e.g. a named area). */
    public DepositTask(Map<Item, Integer> amounts, @org.jetbrains.annotations.Nullable java.util.List<BlockPos> dests) {
        this.left = new LinkedHashMap<>(amounts);
        this.dests = dests;
    }

    @Override
    public Status tick(BotBrain b) {
        Item next = null;
        for (Map.Entry<Item, Integer> e : left.entrySet()) {
            if (e.getValue() > 0 && b.count(e.getKey()) > 0) { next = e.getKey(); break; }
        }
        if (next == null) return Status.DONE;
        if (next != current) { current = next; fullFor.clear(); chest = null; }

        if (chest == null) {
            chest = dests == null ? Storage.chestFor(b, next, fullFor) : Storage.chestFor(b, next, fullFor, dests);
            if (chest == null) return fail(b, (dests == null ? "my storage chests are full" : "those chests are full")
                    + " (no room for " + BotBrain.name(next) + ")");
        }
        int a = b.approach(chest, 3.0);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { fullFor.add(chest); chest = null; return Status.RUNNING; }

        IItemHandler h = Storage.handler(b, chest);
        int moved = h == null ? 0 : Storage.insertFromBot(b, h, next, Math.min(left.get(next), b.count(next)));
        left.merge(next, -moved, Integer::sum);
        if (moved == 0 || left.get(next) > 0) fullFor.add(chest);
        chest = null;
        return Status.RUNNING;
    }

    @Override
    public String describe() {
        return "Put items away in storage";
    }
}
