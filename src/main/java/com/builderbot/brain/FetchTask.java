package com.builderbot.brain;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Get an exact amount of something, then bring it back and hand it to the player. */
public class FetchTask extends Task {
    private final Item item;
    private final int count;
    private final boolean mineOnly;

    private int phase = 0;
    private int deliver;
    private boolean partial;
    private String why = "";

    private final java.util.UUID recipient; // null = whoever gave the order

    public FetchTask(Item item, int count, boolean mineOnly) {
        this(item, count, mineOnly, null);
    }

    public FetchTask(Item item, int count, boolean mineOnly, @org.jetbrains.annotations.Nullable java.util.UUID recipient) {
        this.item = item;
        this.count = count;
        this.mineOnly = mineOnly;
        this.recipient = recipient;
    }

    private boolean allowAi = true;

    /** Plain local planning only (survival jobs): never hand a stuck step to the AI brain. */
    public FetchTask noAi() { allowAi = false; return this; }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (phase == 0) {
            int target = b.count(item) + count;
            Task t = mineOnly ? ObtainTask.miningTask(b, item, target) : allowAi ? new ObtainTask(item, target) : new ObtainTask(item, target).noAi();
            if (t == null) return fail(b, BotBrain.name(item) + " isn't an ore I can dig for from here. Try /bot get instead");
            if (!b.push(t)) return fail(b, b.lastFailure);
            phase = 1;
            return Status.RUNNING;
        }
        if (phase == 1) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            deliver = Math.min(count, b.count(item));
            if (deliver == 0) return fail(b, b.lastFailure);
            partial = !ok || deliver < count;
            why = b.lastFailure;
            phase = 2;
        }

        ServerPlayer p = b.recipient(recipient);
        if (p == null || p.level() != b.level()) {
            b.say("I've got " + deliver + " " + BotBrain.name(item) + " for you in my inventory. Come grab them!");
            return Status.DONE;
        }
        int a = b.approach(p.blockPosition(), 2.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) {
            b.say("I can't get to you, but I've got " + deliver + " " + BotBrain.name(item) + " in my inventory.");
            return Status.DONE;
        }
        int left = b.remove(item, deliver);
        int max = new ItemStack(item).getMaxStackSize();
        while (left > 0) {
            int n = Math.min(left, max);
            ItemStack s = new ItemStack(item, n);
            if (!p.getInventory().add(s) && !s.isEmpty()) p.drop(s, false);
            left -= n;
        }
        b.tell(p, partial
                ? "Here's " + deliver + " " + BotBrain.name(item) + ". That's all I could get (" + why + ")."
                : "Here you go: " + deliver + " " + BotBrain.name(item) + "!");
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Fetch " + count + " " + BotBrain.name(item) + (recipient == null ? " for you" : " for a friend");
    }
}
