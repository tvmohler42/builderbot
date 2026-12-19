package com.builderbot.brain;

import com.builderbot.GraveBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** After being knocked out: go back to the grave, take everything, and come home. */
public class RecoverGraveTask extends Task {
    private final BlockPos grave;
    private final ResourceKey<Level> graveDim;
    private int phase = 0; // 0 go to grave, 1 come home
    private ResourceKey<Level> homeDim;
    private int waitTicks;

    public RecoverGraveTask(BlockPos grave, ResourceKey<Level> graveDim) {
        this.grave = grave.immutable();
        this.graveDim = graveDim;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (homeDim == null) {
            homeDim = b.level().dimension();
            waitTicks = 40; // catch its breath first
        }
        if (waitTicks-- > 0) return Status.RUNNING;

        if (phase == 0) {
            if (b.level().dimension() != graveDim) {
                ServerLevel there = b.level().getServer().getLevel(graveDim);
                if (there == null) return fail(b, "I can't reach the dimension my grave is in");
                b.say("My grave is in another dimension. Hopping over to get my stuff.");
                b.bot.changeDimension(there, new HopTeleporter(Vec3.atBottomCenterOf(grave.above())));
                return Status.RUNNING;
            }
            int a = b.approach(grave, 3.0);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            if (a == BotBrain.FAILED) {
                b.bot.teleportTo(grave.getX() + 0.5, grave.getY() + 1, grave.getZ() + 0.5); // it knows the way: just go
                return Status.RUNNING;
            }
            if (b.level().getBlockEntity(grave) instanceof GraveBlockEntity g) {
                int n = 0;
                for (ItemStack s : g.takeAll()) { n += s.getCount(); b.add(s); }
                b.level().removeBlock(grave, false);
                b.say("Got all my stuff back (" + n + " items)!");
            } else {
                b.say("My grave is already gone. Someone must have emptied it.");
            }
            phase = 1;
            return Status.RUNNING;
        }

        if (b.level().dimension() != homeDim) {
            ServerLevel home = b.level().getServer().getLevel(homeDim);
            if (home != null) b.bot.changeDimension(home, new HopTeleporter(Vec3.atBottomCenterOf(b.bot.getHome())));
            return Status.RUNNING;
        }
        b.say("Back home. Tell me again what you'd like me to do.");
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Get my stuff back from my grave at " + grave.toShortString();
    }
}
