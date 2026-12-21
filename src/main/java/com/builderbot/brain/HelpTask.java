package com.builderbot.brain;

import com.builderbot.BuilderBotEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Help another bot with whatever it's doing: join its build (splitting the blocks), or get half of the
 * item it's after and hand it over. Keeps helping until that bot is idle for a while.
 */
public class HelpTask extends Task {
    private final UUID leadId;
    private final String leadName;
    private int phase;      // 0 = see what it needs, 1 = getting items, 2 = handing them over, 3 = building with it
    private boolean waiting;
    private Item giving;
    private int givingCount, idle, handTicks;
    private String lastJob = "";

    public HelpTask(BuilderBotEntity lead) {
        this.leadId = lead.getUUID();
        this.leadName = lead.getName().getString();
    }

    @Nullable
    private BuilderBotEntity lead(BotBrain b) {
        for (ServerLevel l : b.level().getServer().getAllLevels()) {
            if (l.getEntity(leadId) instanceof BuilderBotEntity bot && bot.isAlive()) return bot;
        }
        return null;
    }

    @Override
    public Status tick(BotBrain b) {
        BuilderBotEntity lead = lead(b);
        if (lead == null) return fail(b, "I can't find " + leadName + " any more");
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (phase == 1) { phase = ok ? 2 : 0; handTicks = 0; } else phase = 0;
        }
        if (phase == 2) { // hand the items to the other bot
            if (lead.level() != b.level()) { b.teleportToPlayerLike(lead); return Status.RUNNING; }
            int a = b.approach(lead.blockPosition(), 3.0);
            if (a == BotBrain.MOVING && ++handTicks < 600) return Status.RUNNING;
            int have = Math.min(b.count(giving), givingCount);
            if (have > 0) {
                b.remove(giving, have);
                lead.botBrain().add(new ItemStack(giving, have));
                b.bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                b.say("Gave " + leadName + " " + have + " " + BotBrain.name(giving) + ".");
            }
            phase = 0;
            return Status.RUNNING;
        }
        // phase 0: what is it doing?
        Task job = lead.botBrain().currentJob();
        if (job == null || job instanceof HelpTask) {
            if (++idle > 100) {
                b.say(leadName + (job == null ? " is finished" : " is busy helping someone else") + ", so I'm done helping.");
                return Status.DONE;
            }
            return Status.RUNNING;
        }
        idle = 0;
        if (!job.describe().equals(lastJob)) {
            lastJob = job.describe();
            b.say("Helping " + leadName + ": " + lastJob + ".");
        }
        if (job instanceof BuildTask bt) { // build it together
            if (!b.push(bt.helperCopy())) return fail(b, b.lastFailure);
            waiting = true;
            phase = 3;
            return Status.RUNNING;
        }
        ObtainTask need = lead.botBrain().currentObtain();
        if (need != null) {
            int missing = need.target() - lead.botBrain().count(need.item);
            if (missing > 1) { // get half of what it still needs
                giving = need.item;
                givingCount = Math.max(1, missing / 2);
                if (!b.push(new ObtainTask(giving, givingCount).noAi())) return fail(b, b.lastFailure);
                waiting = true;
                phase = 1;
                return Status.RUNNING;
            }
        }
        // nothing useful to do right this moment: stay close
        if (b.bot.distanceToSqr(lead) > 8 * 8) b.approach(lead.blockPosition(), 4.0);
        return Status.RUNNING;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() {
        return "Help " + leadName + (lastJob.isEmpty() ? "" : " (" + lastJob + ")");
    }
}
