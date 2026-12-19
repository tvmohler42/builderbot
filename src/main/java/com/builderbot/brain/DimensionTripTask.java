package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Supplier;

/**
 * Pack, walk through a portal near the bot, do a job in the other dimension, come back.
 * Nether: uses a lit Nether portal within scan range, returns through the portal it arrived at.
 * End: uses an open End portal within scan range, warps home when done (the exit portal
 * only exists after the dragon is dead).
 */
public class DimensionTripTask extends Task {
    public static final String NETHER_PORTAL = "minecraft:nether_portal";
    public static final String END_PORTAL = "minecraft:end_portal";

    private final ResourceKey<Level> dest;
    private final Supplier<Task> job;
    private final List<PrepTask.Need> pack;
    private final String label;

    private ResourceKey<Level> origin;
    private BlockPos arrival;
    private int phase = 0; // 0 pack, 1 go through portal, 2 do the job, 3 come home
    private boolean jobOk;
    private String jobReason = "";
    private int insideTicks;

    public DimensionTripTask(ResourceKey<Level> dest, Supplier<Task> job, List<PrepTask.Need> pack, String label) {
        this.dest = dest;
        this.job = job;
        this.pack = pack;
        this.label = label;
    }

    public static DimensionTripTask nether(BotBrain b, net.minecraft.world.item.Item item, int target) {
        return new DimensionTripTask(Level.NETHER, () -> new ExpeditionTask(item, target), ExpeditionTask.needs(b, item), "Nether");
    }

    public static DimensionTripTask endHunt(net.minecraft.world.item.Item item, int target) {
        return new DimensionTripTask(Level.END,
                () -> new HuntTask(item, target, net.minecraft.world.entity.EntityType.ENDERMAN), HuntTask.needs(), "End");
    }

    @Override
    public Status tick(BotBrain b) {
        switch (phase) {
            case 0 -> {
                origin = b.level().dimension();
                if (!b.push(new PrepTask(pack))) return fail(b, b.lastFailure);
                phase = 1;
                return Status.RUNNING;
            }
            case 1 -> {
                Boolean ok = takeChildResult();
                if (ok != null && !ok) return fail(b, b.lastFailure);
                if (b.level().dimension() == dest) {
                    arrival = b.bot.blockPosition();
                    b.rescan();
                    b.say("I'm in the " + label + "!");
                    if (!b.push(job.get())) return fail(b, b.lastFailure);
                    phase = 2;
                    return Status.RUNNING;
                }
                String portalId = dest == Level.NETHER ? NETHER_PORTAL : END_PORTAL;
                BlockPos portal = b.scan().nearestMachine(portalId, b.bot.blockPosition());
                if (portal == null) {
                    return fail(b, dest == Level.NETHER
                            ? "I need a lit Nether portal near me (within the scan range) to go to the Nether"
                            : "I need an open End portal near me (within the scan range) to go to the End");
                }
                return walkInto(b, portal, dest);
            }
            case 2 -> {
                Boolean ok = takeChildResult();
                if (ok == null) return Status.RUNNING;
                jobOk = ok;
                jobReason = b.lastFailure;
                phase = 3;
                return Status.RUNNING;
            }
            default -> {
                if (b.level().dimension() == origin) {
                    b.rescan();
                    b.say("Back from the " + label + ".");
                    return jobOk ? Status.DONE : fail(b, jobReason);
                }
                if (dest == Level.END) {
                    b.say("Warping home from the End.");
                    ServerLevel back = b.level().getServer().getLevel(origin);
                    if (back != null) {
                        net.minecraft.world.phys.Vec3 to = origin == b.bot.getHomeDim()
                                ? net.minecraft.world.phys.Vec3.atBottomCenterOf(b.bot.getHome())
                                : net.minecraft.world.phys.Vec3.atBottomCenterOf(back.getSharedSpawnPos());
                        b.bot.changeDimension(back, new HopTeleporter(to));
                    }
                    return Status.RUNNING;
                }
                BlockPos portal = isPortal(b.level().getBlockState(arrival)) ? arrival
                        : b.scan().nearestMachine(NETHER_PORTAL, b.bot.blockPosition());
                if (portal == null) {
                    b.rescan();
                    portal = b.scan().nearestMachine(NETHER_PORTAL, b.bot.blockPosition());
                }
                if (portal == null) return fail(b, "the portal I came through is gone. I'm stuck in the " + label);
                return walkInto(b, portal, origin);
            }
        }
    }

    private Status walkInto(BotBrain b, BlockPos portal, ResourceKey<Level> to) {
        ServerLevel l = b.level();
        while (isPortal(l.getBlockState(portal.below()))) portal = portal.below();
        if (isPortal(l.getBlockState(b.bot.blockPosition()))) {
            if (++insideTicks >= 3) {
                insideTicks = 0;
                travel(b, to);
            }
            return Status.RUNNING;
        }
        insideTicks = 0;
        int a = b.approach(portal, 1.0);
        if (a == BotBrain.ARRIVED) {
            b.bot.getMoveControl().setWantedPosition(portal.getX() + 0.5, portal.getY(), portal.getZ() + 0.5, 1.0);
        } else if (a == BotBrain.FAILED) {
            return fail(b, "I can't reach the portal at " + portal.toShortString());
        }
        return Status.RUNNING;
    }

    private static boolean isPortal(BlockState st) {
        return st.is(Blocks.NETHER_PORTAL) || st.is(Blocks.END_PORTAL);
    }

    private static void travel(BotBrain b, ResourceKey<Level> to) {
        ServerLevel target = b.level().getServer().getLevel(to);
        if (target != null) b.bot.changeDimension(target); // the brain moves to the new entity in restoreFrom
    }

    @Override
    public String describe() {
        String what = switch (phase) {
            case 0 -> "packing";
            case 1 -> "heading to the portal";
            case 2 -> "working";
            default -> "coming home";
        };
        return "Trip to the " + label + " (" + what + ")";
    }
}
