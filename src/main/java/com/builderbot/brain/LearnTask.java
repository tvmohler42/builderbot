package com.builderbot.brain;

import net.minecraft.core.BlockPos;

import java.util.List;

/** Walk over to a machine, look it over from a few sides, then remember how it works. */
public class LearnTask extends Task {
    private final String name;
    private final BlockPos center;
    private final int radius;
    private List<BlockPos> viewpoints;
    private int idx;

    public LearnTask(String name, BlockPos center, int radius) {
        this.name = name;
        this.center = center.immutable();
        this.radius = radius;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (viewpoints == null) {
            int r = Math.max(2, radius - 1);
            viewpoints = List.of(center, center.offset(r, 0, 0), center.offset(0, 0, r), center.offset(-r, 0, 0), center.offset(0, 0, -r));
            b.say("Let me take a look at that machine...");
        }
        if (idx < viewpoints.size()) {
            int a = b.approach(viewpoints.get(idx), idx == 0 ? 4.0 : 3.0);
            if (a != BotBrain.MOVING) idx++;
            return Status.RUNNING;
        }
        LearnedMachine m = MachineDoctor.learn(b, name, center, radius);
        b.bot.getMachines().put(name.toLowerCase(), m);
        b.say("Got it! '" + name + "': " + m.summary());
        java.nio.file.Path file = Blueprints.exportSchematic(m);
        if (file != null) b.say("I also saved it as the schematic " + file.getFileName() + ". Say \"copy " + name + "\" and I'll build another one wherever you look.");
        b.say("I'll keep it running. Say \"maintain\" any time, or set /bot autocare <minutes>.");
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Learn machine '" + name + "'";
    }
}
