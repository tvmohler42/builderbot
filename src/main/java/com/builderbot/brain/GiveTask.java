package com.builderbot.brain;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Walk over and hand you something it already has (exact stacks, enchantments kept). */
public class GiveTask extends Task {
    private final Item item;
    private final int count;
    private final UUID to;

    public GiveTask(Item item, int count, UUID to) {
        this.item = item;
        this.count = count;
        this.to = to;
    }

    @Override
    public Status tick(BotBrain b) {
        ServerPlayer p = b.recipient(to);
        if (p == null || p.level() != b.level()) return fail(b, "you're not around");
        int a = b.approach(p.blockPosition(), 2.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { b.say("I can't reach you. I have " + BotBrain.name(item) + " for you, come grab it."); return Status.DONE; }
        int left = count, given = 0;
        for (int i = 0; i < b.inv().getContainerSize() && left > 0; i++) {
            ItemStack s = b.inv().getItem(i);
            if (!s.is(item)) continue;
            ItemStack out = s.split(Math.min(left, s.getCount()));
            left -= out.getCount();
            given += out.getCount();
            if (!p.getInventory().add(out) && !out.isEmpty()) p.drop(out, false);
        }
        b.inv().setChanged();
        b.tell(p, given > 0 ? "Here: " + given + " " + BotBrain.name(item) + "." : "Oops, I don't have any " + BotBrain.name(item) + " after all.");
        return Status.DONE;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() { return "bringing you " + BotBrain.name(item); }
}
