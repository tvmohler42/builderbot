package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Empty farm collection chests/hoppers into home storage, as many trips as it takes. */
public class CollectTask extends Task {
    private final String only; // farm name, or null for all farms
    private String label;
    private List<Ingredient> leave; // items to leave behind (e.g. a machine's unprocessed inputs)

    private List<BlockPos> sources;
    private int idx, trips;
    private boolean depositing;
    private final Map<Item, Integer> load = new LinkedHashMap<>();
    private final Map<Item, Integer> total = new LinkedHashMap<>();

    public CollectTask(@Nullable String only) {
        this.only = only;
    }

    /** Empty specific containers (machine outputs) into storage, optionally leaving some items behind. */
    public static CollectTask fromContainers(List<BlockPos> containers, String label, @Nullable List<Ingredient> leave) {
        CollectTask t = new CollectTask(null);
        t.sources = new ArrayList<>(containers);
        t.label = label;
        t.leave = leave;
        return t;
    }

    @Override
    public boolean announcesOwnResult() { return label == null; }

    @Override
    public Status tick(BotBrain b) {
        if (sources == null) {
            sources = new ArrayList<>();
            b.bot.getFarms().forEach((name, list) -> {
                if (only == null || name.equalsIgnoreCase(only)) sources.addAll(list);
            });
            if (sources.isEmpty()) {
                return fail(b, only == null
                        ? "you haven't set up any farms. Look at a farm's collection chest and use /bot farm add <name>"
                        : "I don't know a farm called '" + only + "' (/bot farm list)");
            }
        }

        if (depositing) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            depositing = false;
            load.clear();
            if (!ok) return fail(b, b.lastFailure + ". Collected so far: " + summary());
            if (++trips > 30) return finish(b);
        }

        if (idx >= sources.size()) {
            if (!load.isEmpty()) return deposit(b);
            return finish(b);
        }

        BlockPos src = sources.get(idx);
        IItemHandler h = WorldScan.handler(b.level(), src, null);
        if (h == null || !Storage.hasItems(h)) { idx++; return Status.RUNNING; }

        int a = b.approach(src, 3.0);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { idx++; return Status.RUNNING; }

        boolean full = false;
        for (int i = 0; i < h.getSlots() && !full; i++) {
            ItemStack sim = h.extractItem(i, 64, true);
            if (sim.isEmpty()) continue;
            if (leave != null && Machines.matchesAny(leave, sim)) continue;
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

    private Status deposit(BotBrain b) {
        if (!b.push(new DepositTask(load))) return fail(b, b.lastFailure);
        depositing = true;
        return Status.RUNNING;
    }

    private Status finish(BotBrain b) {
        if (label == null) {
            b.say(total.isEmpty() ? "The farms were empty. Nothing to collect." : "Collected " + summary() + " and put it all in storage.");
        }
        return Status.DONE;
    }

    public String collectedSummary() { return summary(); }

    private String summary() {
        if (total.isEmpty()) return "nothing";
        return total.entrySet().stream().limit(6)
                .map(e -> e.getValue() + " " + BotBrain.name(e.getKey()))
                .collect(Collectors.joining(", ")) + (total.size() > 6 ? " and more" : "");
    }

    @Override
    public String describe() {
        if (label != null) return label;
        return "Collect from " + (only == null ? "all farms" : only + " farm");
    }
}
