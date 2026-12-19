package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Carry items from one set of chests to another (e.g. "move the iron from mine to vault"), as many trips as it takes. */
public class MoveTask extends Task {
    private final List<BlockPos> from, to;
    private final String fromName, toName;
    @Nullable private final Item only;

    private int idx, trips;
    private boolean depositing;
    private final Map<Item, Integer> load = new LinkedHashMap<>();
    private final Map<Item, Integer> total = new LinkedHashMap<>();

    public MoveTask(List<BlockPos> from, String fromName, List<BlockPos> to, String toName, @Nullable Item only) {
        this.from = new ArrayList<>(from);
        this.to = new ArrayList<>(to);
        this.fromName = fromName;
        this.toName = toName;
        this.only = only;
        this.from.removeAll(to); // never shuffle a chest into itself
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (depositing) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            depositing = false;
            load.clear();
            if (!ok) return fail(b, b.lastFailure + ". Moved so far: " + summary());
            if (++trips > 40) return finish(b);
        }
        if (from.isEmpty()) return fail(b, "there are no chests to take from in " + fromName);
        if (to.isEmpty()) return fail(b, "there are no chests to put things in at " + toName);

        if (idx >= from.size()) return load.isEmpty() ? finish(b) : deposit(b);
        BlockPos src = from.get(idx);
        IItemHandler h = WorldScan.handler(b.level(), src, null);
        if (h == null || !hasWanted(h)) { idx++; return Status.RUNNING; }

        int a = b.approach(src, 3.0);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { idx++; return Status.RUNNING; }

        boolean full = false;
        for (int i = 0; i < h.getSlots() && !full; i++) {
            ItemStack sim = h.extractItem(i, 64, true);
            if (sim.isEmpty() || (only != null && !sim.is(only))) continue;
            ItemStack left = b.inv().addItem(sim.copy());
            int taken = sim.getCount() - left.getCount();
            if (taken > 0) {
                h.extractItem(i, taken, false);
                load.merge(sim.getItem(), taken, Integer::sum);
                total.merge(sim.getItem(), taken, Integer::sum);
            }
            if (!left.isEmpty()) full = true;
        }
        if (full) return deposit(b);
        idx++;
        return Status.RUNNING;
    }

    private boolean hasWanted(IItemHandler h) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (!s.isEmpty() && (only == null || s.is(only))) return true;
        }
        return false;
    }

    private Status deposit(BotBrain b) {
        if (!b.push(new DepositTask(load, to))) return fail(b, b.lastFailure);
        depositing = true;
        return Status.RUNNING;
    }

    private Status finish(BotBrain b) {
        b.say(total.isEmpty() ? "There was nothing" + (only != null ? " like that" : "") + " to move in " + fromName + "."
                : "Moved " + summary() + " from " + fromName + " to " + toName + ".");
        return Status.DONE;
    }

    private String summary() {
        if (total.isEmpty()) return "nothing";
        return total.entrySet().stream().limit(6).map(e -> e.getValue() + " " + BotBrain.name(e.getKey()))
                .collect(Collectors.joining(", ")) + (total.size() > 6 ? " and more" : "");
    }

    @Override
    public String describe() {
        return "Move " + (only == null ? "everything" : BotBrain.name(only)) + " from " + fromName + " to " + toName;
    }
}
