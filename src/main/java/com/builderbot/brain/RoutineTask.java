package com.builderbot.brain;

import java.util.ArrayList;
import java.util.Map;

/**
 * The morning routine: check and fix every learned machine (fuelling burners, refilling inputs), top up the
 * keep-stocked list, put away loose stuff, then head home.
 */
public class RoutineTask extends Task {
    private int step;
    private boolean waiting;

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
        }
        switch (step++) {
            case 0 -> {
                b.say("Good morning! Doing my morning rounds.");
                if (!b.bot.getMachines().isEmpty()
                        && b.push(new MaintainTask(new ArrayList<>(b.bot.getMachines().values()), true, true))) waiting = true;
            }
            case 1 -> {
                Map<net.minecraft.world.item.Item, Integer> d = KeepStockTask.deficits(b, b.bot.getKeepStocked());
                if (!d.isEmpty() && b.push(new KeepStockTask(d))) waiting = true;
            }
            case 2 -> {
                java.util.Map<net.minecraft.world.item.Item, Integer> loose = new java.util.LinkedHashMap<>();
                for (int i = 0; i < b.inv().getContainerSize(); i++) {
                    var s = b.inv().getItem(i);
                    if (!s.isEmpty() && !s.isDamageableItem() && !s.isEdible() && !s.is(net.minecraft.world.item.Items.TORCH)) loose.merge(s.getItem(), s.getCount(), Integer::sum);
                }
                if (!loose.isEmpty() && !Storage.containers(b).isEmpty() && b.push(new DepositTask(loose))) waiting = true;
            }
            case 3 -> {
                if (b.bot.hasHome() && b.push(new GoToTask(b.bot.getHome()))) waiting = true;
            }
            default -> {
                b.say("Morning rounds done.");
                return Status.DONE;
            }
        }
        return Status.RUNNING;
    }

    @Override
    public String describe() {
        return "Morning rounds (" + Math.min(step, 4) + "/4)";
    }
}
