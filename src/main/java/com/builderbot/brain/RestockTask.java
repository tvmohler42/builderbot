package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraftforge.items.IItemHandler;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Top up a machine's input chest from home storage (crafting more if storage is out). */
public class RestockTask extends Task {
    private final BlockPos target;
    private final Item item;
    private final int amount;

    private int phase = 0; // 0 = get items, 1 = deliver
    private BlockPos source;
    private final Set<BlockPos> tried = new HashSet<>();
    private boolean triedMaking, waiting;

    public RestockTask(BlockPos target, Item item, int amount) {
        this.target = target;
        this.item = item;
        this.amount = amount;
    }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            if (takeChildResult() == null) return Status.RUNNING;
            waiting = false;
        }
        if (phase == 0) {
            if (b.count(item) >= amount) { phase = 1; return Status.RUNNING; }
            if (source == null) {
                List<BlockPos> chests = Storage.containers(b);
                for (BlockPos p : chests) {
                    if (tried.contains(p) || p.equals(target)) continue;
                    IItemHandler h = Storage.handler(b, p);
                    if (h != null && Storage.contains(h, item)) { source = p; break; }
                }
            }
            if (source != null) {
                int a = b.approach(source, 3.0);
                if (a == BotBrain.MOVING) return Status.RUNNING;
                if (a == BotBrain.ARRIVED) b.scan().takeFrom(source, item, amount - b.count(item), b);
                tried.add(source);
                source = null;
                return Status.RUNNING;
            }
            if (!triedMaking) { // storage is out: try making some (no long trips during upkeep)
                triedMaking = true;
                if (b.push(new ObtainTask(item, amount))) { waiting = true; return Status.RUNNING; }
            }
            if (b.count(item) == 0) return fail(b, "I'm out of " + BotBrain.name(item) + " to refill the machine");
            phase = 1;
        }

        int a = b.approach(target, 3.0);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) return fail(b, "I can't reach the input chest at " + target.toShortString());
        IItemHandler h = WorldScan.handler(b.level(), target, null);
        if (h == null) return fail(b, "the input chest at " + target.toShortString() + " is gone");
        Storage.insertFromBot(b, h, item, Math.min(amount, b.count(item)));
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Refill " + BotBrain.name(item) + " at " + target.toShortString();
    }
}
