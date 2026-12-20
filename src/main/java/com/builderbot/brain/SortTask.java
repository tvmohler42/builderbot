package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Sort every chest and barrel around home: walk past each one, then reorganize them all at once
 * (in a single tick, so nothing can get lost halfway), grouped by category, each category starting
 * in its own chest when there's room.
 */
public class SortTask extends Task {
    private List<BlockPos> chests;
    private int tour;

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (chests == null) {
            chests = Storage.containers(b);
            if (chests.isEmpty()) return fail(b, "I don't see any chests or barrels near my home. Stand by your storage and use /bot sethome");
            b.say("Sorting " + chests.size() + " chests...");
        }
        if (tour < chests.size()) { // walk past each chest (looks good, and checks it's reachable)
            int a = b.approach(chests.get(tour), 3.0);
            if (a != BotBrain.MOVING) tour++;
            return Status.RUNNING;
        }

        // 1. take everything out
        List<IItemHandler> handlers = new ArrayList<>();
        List<ItemStack> all = new ArrayList<>();
        for (BlockPos p : chests) {
            IItemHandler h = Storage.handler(b, p);
            if (h == null) continue;
            handlers.add(h);
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.extractItem(i, h.getStackInSlot(i).getCount(), false);
                if (!s.isEmpty()) merge(all, s);
            }
        }
        // 2. order it
        all.sort(Comparator.comparing(Storage::sortKey).thenComparing(s -> -s.getCount()));
        // 3. plan which chest gets what (category breaks if everything still fits, otherwise packed tight)
        List<List<ItemStack>> plan = plan(handlers, all, true);
        if (plan == null) plan = plan(handlers, all, false);
        // 4. put it all back
        Map<String, Integer> chestsPerGroup = new LinkedHashMap<>();
        List<ItemStack> leftovers = new ArrayList<>();
        for (int c = 0; c < handlers.size(); c++) {
            IItemHandler h = handlers.get(c);
            List<ItemStack> items = plan == null ? List.of() : plan.get(c);
            int slot = 0;
            for (ItemStack s : items) {
                ItemStack rest = s;
                while (!rest.isEmpty() && slot < h.getSlots()) rest = h.insertItem(slot++, rest, false);
                if (!rest.isEmpty()) leftovers.add(rest);
            }
            if (!items.isEmpty()) chestsPerGroup.merge(Storage.groupName(items.get(0)), 1, Integer::sum);
        }
        if (plan == null) leftovers.addAll(all);
        for (ItemStack s : leftovers) { // modded containers with filters, etc.
            ItemStack rest = s;
            for (IItemHandler h : handlers) {
                rest = ItemHandlerHelper.insertItemStacked(h, rest, false);
                if (rest.isEmpty()) break;
            }
            if (!rest.isEmpty()) b.add(rest);
        }
        if (chestsPerGroup.isEmpty()) {
            b.say("Stacked everything neatly in " + handlers.size() + " chests (not enough room to give each kind its own chest).");
            return Status.DONE;
        }
        b.say("Sorted " + handlers.size() + " chests: " + chestsPerGroup.entrySet().stream()
                .map(e -> e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + ")" : ""))
                .collect(Collectors.joining(", ")) + ".");
        return Status.DONE;
    }

    private static void merge(List<ItemStack> all, ItemStack s) {
        for (ItemStack e : all) {
            if (s.isEmpty()) return;
            if (e.getCount() < e.getMaxStackSize() && ItemHandlerHelper.canItemStacksStack(e, s)) {
                int n = Math.min(s.getCount(), e.getMaxStackSize() - e.getCount());
                e.grow(n);
                s.shrink(n);
            }
        }
        if (!s.isEmpty()) all.add(s);
    }

    /** One full stack per slot. Returns null if it doesn't fit. */
    private static List<List<ItemStack>> plan(List<IItemHandler> hs, List<ItemStack> all, boolean breaks) {
        List<List<ItemStack>> plan = new ArrayList<>();
        for (int i = 0; i < hs.size(); i++) plan.add(new ArrayList<>());
        int c = 0;
        String group = null;
        for (ItemStack s : all) {
            String g = Storage.groupName(s);
            if (breaks && group != null && !g.equals(group) && !plan.get(c).isEmpty()) c++;
            group = g;
            while (c < hs.size() && plan.get(c).size() >= hs.get(c).getSlots()) c++;
            if (c >= hs.size()) return null;
            plan.get(c).add(s);
        }
        return plan;
    }

    @Override
    public String describe() {
        return "Sort chests" + (chests == null ? "" : " (" + Math.min(tour, chests.size()) + "/" + chests.size() + ")");
    }
}
