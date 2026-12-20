package com.builderbot.brain;

import net.minecraft.core.BlockPos;

/** Walk to a problem block, look right at it, and say what's wrong with it. */
public class ShowProblemTask extends Task {
    private final BlockPos spot;
    private final String text;
    private int looked;

    public ShowProblemTask(BlockPos spot, String text) {
        this.spot = spot.immutable();
        this.text = text;
    }

    @Override
    public Status tick(BotBrain b) {
        if (looked == 0) {
            int a = b.approach(spot, 2.5);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            b.say("Here (" + spot.toShortString() + "): " + text);
        }
        b.bot.getLookControl().setLookAt(spot.getX() + 0.5, spot.getY() + 0.5, spot.getZ() + 0.5);
        if (looked % 20 == 0) b.bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND); // point at it
        return ++looked < 60 ? Status.RUNNING : Status.DONE;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() {
        return "Show you the problem at " + spot.toShortString();
    }
}
