package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Fill chests up with more of whatever they already hold: partial stacks get topped up and empty
 * slots are shared between the items in that chest. Takes from your other chests first, then crafts
 * or mines the rest (at most {@link #MAKE_CAP} per item per run, so it never goes on a huge dig by surprise).
 */
public class FillTask extends Task {
    static final int MAKE_CAP = 256;

    private record Need(BlockPos chest, Item item, int amount) {}

    private final List<BlockPos> targets;
    private final String label;
    private List<Need> needs;
    private int idx;
    private boolean waiting, delivering;
    private int tripsForThis;
    private final Map<Item, Integer> added = new LinkedHashMap<>();
    private final List<String> shortOf = new ArrayList<>();

    public FillTask(List<BlockPos> targets, String label) {
        this.targets = new ArrayList<>(targets);
        this.label = label;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (needs == null) {
            if (targets.isEmpty()) return fail(b, "I don't see an approved chest there to fill");
            b.handsOff.addAll(targets); // never take from the chests it's filling
            needs = plan(b);
            if (needs.isEmpty()) return fail(b, "those chests are either full already or empty (I fill them with more of what's already inside)");
            b.say("Filling " + label + ": " + needs.stream().collect(Collectors.groupingBy(Need::item, LinkedHashMap::new,
                    Collectors.summingInt(Need::amount))).entrySet().stream().limit(5)
                    .map(e -> e.getValue() + " " + BotBrain.name(e.getKey())).collect(Collectors.joining(", ")) + "...");
        }

        if (waiting) {
            if (takeChildResult() == null) return Status.RUNNING;
            waiting = false;
            Need n = needs.get(idx);
            if (b.count(n.item()) == 0) { shortOf.add(BotBrain.name(n.item())); idx++; return Status.RUNNING; }
            delivering = true;
        }
        if (delivering) return deliver(b, needs.get(idx));

        if (idx >= needs.size()) return finish(b);
        Need n = needs.get(idx);
        IItemHandler h = WorldScan.handler(b.level(), n.chest(), null);
        if (h == null) { idx++; return Status.RUNNING; }

        int carry = Math.min(n.amount(), 18 * new ItemStack(n.item()).getMaxStackSize()); // what fits in its pockets
        if (b.count(n.item()) < carry) {
            int ask = Math.min(carry, b.count(n.item()) + MAKE_CAP);
            if (b.push(new ObtainTask(n.item(), ask))) { waiting = true; return Status.RUNNING; }
        }
        delivering = true;
        return Status.RUNNING;
    }

    private Status deliver(BotBrain b, Need n) {
        int a = b.approach(n.chest(), 3.0);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        IItemHandler h = WorldScan.handler(b.level(), n.chest(), null);
        if (a == BotBrain.ARRIVED && h != null) {
            int moved = Storage.insertFromBot(b, h, n.item(), Math.min(n.amount(), b.count(n.item())));
            added.merge(n.item(), moved, Integer::sum);
            int left = n.amount() - moved;
            delivering = false;
            if (left > 0 && moved > 0 && ++tripsForThis < 4) { // another trip
                needs.set(idx, new Need(n.chest(), n.item(), left));
                return Status.RUNNING;
            }
            if (left > 0) shortOf.add(BotBrain.name(n.item()));
        }
        delivering = false;
        tripsForThis = 0;
        idx++;
        return Status.RUNNING;
    }

    /** For each chest: how much more of each item it should get. */
    private List<Need> plan(BotBrain b) {
        List<Need> out = new ArrayList<>();
        for (BlockPos c : targets) {
            IItemHandler h = WorldScan.handler(b.level(), c, null);
            if (h == null) continue;
            Map<Item, Integer> have = new LinkedHashMap<>();
            Map<Item, Integer> slots = new LinkedHashMap<>();
            int empty = 0;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (s.isEmpty()) { empty++; continue; }
                if (s.hasTag() && s.isDamageableItem()) continue; // tools and enchanted gear aren't "more of the same"
                have.merge(s.getItem(), s.getCount(), Integer::sum);
                slots.merge(s.getItem(), 1, Integer::sum);
            }
            if (have.isEmpty()) continue;
            int share = empty / have.size(), extra = empty % have.size();
            for (Map.Entry<Item, Integer> e : have.entrySet()) {
                int max = new ItemStack(e.getKey()).getMaxStackSize();
                int mySlots = slots.get(e.getKey()) + share + (extra-- > 0 ? 1 : 0);
                int want = mySlots * max - e.getValue();
                if (want > 0) out.add(new Need(c, e.getKey(), want));
            }
        }
        return out;
    }

    private Status finish(BotBrain b) {
        String done = added.isEmpty() ? "I couldn't add anything" : "Added " + added.entrySet().stream().filter(e -> e.getValue() > 0)
                .map(e -> e.getValue() + " " + BotBrain.name(e.getKey())).collect(Collectors.joining(", "));
        b.say(done + " to " + label + "." + (shortOf.isEmpty() ? "" : " Ran short of: " + String.join(", ", shortOf)
                + " (I make at most " + MAKE_CAP + " of each per trip, so say \"fill\" again for more)."));
        return Status.DONE;
    }

    @Override
    public void onRemoved(BotBrain b) {
        b.handsOff.removeAll(targets);
    }

    @Override
    public String describe() {
        return "Fill " + label;
    }
}
