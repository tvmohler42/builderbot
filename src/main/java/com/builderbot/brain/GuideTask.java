package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * Leads a player somewhere: the bot walks a little ahead of them towards the spot, a glowing trail points the
 * way from where they stand, a light column marks the spot once it's close, and every so often it calls out
 * the direction and distance. Done when they get there.
 */
public class GuideTask extends Task {
    private static final DustParticleOptions TRAIL = new DustParticleOptions(new Vector3f(0.35F, 0.85F, 1.0F), 1.3F);
    private static final int MAX_TICKS = 20 * 60 * 20; // 20 minutes

    private final BlockPos target;
    private final String label;
    private final UUID player;
    private final boolean lead;
    private int ticks, nextCall, waitTalk;
    private double lastDist = -1;

    public GuideTask(BlockPos target, String label, UUID player, boolean lead) {
        this.target = target.immutable();
        this.label = label;
        this.player = player;
        this.lead = lead;
    }

    @Override
    public Status tick(BotBrain b) {
        ServerPlayer p = b.level().getServer().getPlayerList().getPlayer(player);
        if (p == null) return fail(b, "you left");
        if (p.level() != b.level()) { b.say("You're in another dimension now, so I stopped guiding you to " + label + "."); return Status.DONE; }
        ticks++;
        if (ticks > MAX_TICKS) { b.say("I'll stop guiding now. " + label + " is " + Places.direction(p.blockPosition(), target) + " from you."); return Status.DONE; }

        Vec3 eye = p.position().add(0, 1.0, 0);
        Vec3 spot = Vec3.atCenterOf(target);
        double dist = Math.sqrt(p.blockPosition().distSqr(target));
        if (dist < 4.5) {
            b.say("Here it is: " + label + "!");
            for (int i = 0; i < 30; i++)
                b.level().sendParticles(p, ParticleTypes.HAPPY_VILLAGER, true, spot.x + (b.bot.getRandom().nextDouble() - .5) * 2,
                        spot.y + b.bot.getRandom().nextDouble() * 2, spot.z + (b.bot.getRandom().nextDouble() - .5) * 2, 1, 0, 0, 0, 0);
            return Status.DONE;
        }

        // glowing trail from the player towards the spot (only they see it)
        if (ticks % 8 == 0) {
            Vec3 dir = spot.subtract(eye).normalize();
            for (double d = 1.5; d < Math.min(14, dist); d += 1.0) {
                Vec3 q = eye.add(dir.scale(d));
                b.level().sendParticles(p, TRAIL, true, q.x, q.y, q.z, 1, 0, 0, 0, 0);
            }
            // a light column on the spot once it's in sight range
            if (dist < 128) for (int y = 0; y < 24; y += 2)
                b.level().sendParticles(p, ParticleTypes.END_ROD, true, spot.x, spot.y + y, spot.z, 1, 0, 0, 0, 0);
        }

        // call out the way now and then (more often when close)
        if (ticks >= nextCall) {
            int dy = target.getY() - p.blockPosition().getY();
            String up = dy > 6 ? ", " + dy + " blocks up" : dy < -6 ? ", " + (-dy) + " blocks down" : "";
            b.say(label + ": " + Places.direction(p.blockPosition(), target) + up + ".");
            nextCall = ticks + (dist > 200 ? 600 : dist > 60 ? 400 : 240);
        }

        if (!lead) return Status.RUNNING;

        // the bot walks a few blocks ahead of the player, waiting if they fall behind
        double botToPlayer = b.bot.distanceTo(p);
        if (botToPlayer > 40 && b.mayTeleport()) {
            b.teleportToPlayer(p);
            return Status.RUNNING;
        }
        if (botToPlayer > 24 && b.mayFly()) {
            b.flyTowards(p.position().add(0, 1, 0), 6);
            return Status.RUNNING;
        }
        if (botToPlayer > 14) {
            b.bot.getNavigation().stop();
            b.bot.getLookControl().setLookAt(p);
            if (++waitTalk == 200) b.say("This way! Follow me.");
            return Status.RUNNING;
        }
        waitTalk = 0;
        if (ticks % 20 == 0) {
            Vec3 flat = new Vec3(spot.x - p.getX(), 0, spot.z - p.getZ());
            double ahead = Math.min(7, flat.length());
            Vec3 goal = flat.lengthSqr() < 1 ? spot : p.position().add(flat.normalize().scale(ahead));
            if (dist < 10) goal = spot;
            b.bot.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.15);
        }
        if (lastDist >= 0 && ticks % 200 == 0 && dist > lastDist + 20)
            b.say("Wrong way! " + label + " is " + Places.direction(p.blockPosition(), target) + ".");
        if (ticks % 200 == 0) lastDist = dist;
        return Status.RUNNING;
    }

    @Override
    public void onRemoved(BotBrain b) { b.bot.getNavigation().stop(); }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() { return "guiding you to " + label; }
}
