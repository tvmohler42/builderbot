package com.builderbot.brain;

import net.minecraft.core.BlockPos;

/** Walk to a spot (used by /bot come). */
public class GoToTask extends Task {
    private final BlockPos target;

    public GoToTask(BlockPos target) {
        this.target = target;
    }

    @Override
    public Status tick(BotBrain b) {
        int a = b.approach(target, 2.5);
        if (a == BotBrain.ARRIVED) return Status.DONE;
        if (a == BotBrain.FAILED) return fail(b, "I can't find a way to you");
        return Status.RUNNING;
    }

    @Override
    public String describe() {
        return "Walk to " + target.toShortString();
    }
}
