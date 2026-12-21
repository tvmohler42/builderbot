package com.builderbot.brain;

import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Top up your "keep N of this in storage" list: get whatever is short, then put it in your chests. */
public class KeepStockTask extends Task {
    private final List<Map.Entry<Item, Integer>> todo;
    private final Map<Item, Integer> got = new LinkedHashMap<>();
    private int i;
    private boolean waiting, depositing;

    public KeepStockTask(Map<Item, Integer> deficits) {
        this.todo = new ArrayList<>(deficits.entrySet());
    }

    /** How short each kept item is in your approved storage right now. */
    public static Map<Item, Integer> deficits(BotBrain b, Map<Item, Integer> keep) {
        Map<Item, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<Item, Integer> e : keep.entrySet()) {
            int have = Storage.countInStorage(b, e.getKey());
            if (have < e.getValue()) out.put(e.getKey(), e.getValue() - have);
        }
        return out;
    }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (depositing) return Status.DONE;
        }
        if (i < todo.size()) {
            Map.Entry<Item, Integer> e = todo.get(i++);
            int want = b.count(e.getKey()) + e.getValue();
            got.put(e.getKey(), e.getValue());
            if (b.push(new ObtainTask(e.getKey(), want))) waiting = true;
            return Status.RUNNING;
        }
        Map<Item, Integer> put = new LinkedHashMap<>();
        got.forEach((it, n) -> { int have = b.count(it); if (have > 0) put.put(it, Math.min(have, n)); });
        if (put.isEmpty()) return Status.DONE;
        depositing = true;
        if (b.push(new DepositTask(put))) { waiting = true; return Status.RUNNING; }
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Keep storage stocked (" + Math.min(i, todo.size()) + "/" + todo.size() + ")";
    }
}
