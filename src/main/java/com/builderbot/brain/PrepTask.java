package com.builderbot.brain;

import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/** Pack for a trip: get each listed item (tools, sticks, torches...) before setting off. */
public class PrepTask extends Task {
    /** {@code skipIf} lets an entry be skipped (e.g. "already have some sword"). */
    public record Need(Item item, int amount, boolean required, @Nullable Predicate<BotBrain> skipIf) {
        public Need(Item item, int amount, boolean required) { this(item, amount, required, null); }
    }

    private final List<Need> needs;
    private int idx = 0;
    private boolean waiting;

    public PrepTask(List<Need> needs) {
        this.needs = needs;
    }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            Need n = needs.get(idx - 1);
            if (!ok && n.required()) return fail(b, "I couldn't get a " + BotBrain.name(n.item()) + " for the trip: " + b.lastFailure);
        }
        while (idx < needs.size()) {
            Need n = needs.get(idx++);
            if (n.skipIf() != null && n.skipIf().test(b)) continue;
            if (b.count(n.item()) >= n.amount()) continue;
            if (!b.push(new ObtainTask(n.item(), n.amount()))) {
                if (n.required()) return fail(b, b.lastFailure);
                continue;
            }
            waiting = true;
            return Status.RUNNING;
        }
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Pack for the trip (" + Math.min(idx, needs.size()) + "/" + needs.size() + ")";
    }
}
