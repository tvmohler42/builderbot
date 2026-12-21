package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** "Have at least N of this item in my inventory" - by any means available. */
public class ObtainTask extends Task {
    public final Item item;
    private final int target;
    public int target() { return target; }

    private int phase = 0; // 0 = check chests, 1 = pick a method, 2 = waiting on that method
    private final Set<BlockPos> chestsTried = new HashSet<>();
    private BlockPos chest;
    private List<Planner.Choice> choices;
    private int choiceIdx;
    private int rounds;

    public ObtainTask(Item item, int target) {
        this.item = item;
        this.target = target;
    }

    @Override
    public Status tick(BotBrain b) {
        int have = b.count(item);
        if (have >= target) return Status.DONE;
        int need = target - have;
        if (b.bot.isCreativeMode()) { // creative: straight from the creative menu
            b.add(new net.minecraft.world.item.ItemStack(item, need));
            b.level().sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, b.bot.getX(), b.bot.getY() + 1.2, b.bot.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
            return Status.DONE;
        }

        if (phase == 0) {
            if (chest == null) {
                Set<BlockPos> skip = new HashSet<>(chestsTried);
                skip.addAll(b.handsOff);
                chest = b.scan().containerWith(item, b.bot.blockPosition(), skip);
                if (chest == null) { phase = 1; return Status.RUNNING; }
            }
            int a = b.approach(chest, 3.0);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            if (a == BotBrain.ARRIVED) b.scan().takeFrom(chest, item, need, b);
            chestsTried.add(chest);
            chest = null;
            return Status.RUNNING;
        }

        if (phase == 2) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            if (tripPending) { // back from a resource trip: plan again with what it brought
                tripPending = false;
                choices = null;
                choiceIdx = 0;
                phase = 1;
                return Status.RUNNING;
            }
            if (b.count(item) >= target) return Status.DONE;
            if (ok) {
                if (++rounds > 4) return fail(b, "kept running short of " + BotBrain.name(item));
                choices = null; // got some but not enough - plan again
            } else {
                choiceIdx++;
            }
            phase = 1;
        }

        // phase 1: choose how to get it
        if (choices == null) {
            choices = new java.util.ArrayList<>(Planner.rank(b, item));
            if (b.localOnly) {
                choices.removeIf(c -> c.how() == Planner.How.EXPEDITION || c.how() == Planner.How.NETHER_TRIP
                        || c.how() == Planner.How.END_TRIP || c.how() == Planner.How.HUNT);
            }
            choiceIdx = 0;
        }
        // nothing around here has the raw material (no trees, no sheep, no sand)? go get it from where it is
        if (choiceIdx >= choices.size() && !tripTried && !b.localOnly && b.mayTeleport() && !b.bot.isCreativeMode() && !b.onTrip()) {
            tripTried = true;
            Item raw = Planner.rootMissing(b, item);
            if (raw != null && FarTripTask.biomesFor(raw) != null) {
                int amount = new net.minecraft.world.item.ItemStack(raw).is(net.minecraft.tags.ItemTags.LOGS) ? 32 : new net.minecraft.world.item.ItemStack(raw).is(net.minecraft.tags.ItemTags.WOOL) ? 6 : 16;
                if (b.push(new FarTripTask(raw, amount))) { tripPending = true; phase = 2; return Status.RUNNING; }
            }
        }
        if (choiceIdx >= choices.size() && allowAi && !aiTried && com.builderbot.ai.AiBrain.enabled() && b.boss() != null) {
            aiTried = true; // the planner is stuck: let the AI brain work out a way
            if (b.push(new AiSolveTask(item, target, Planner.whyNot(b, item)))) { phase = 2; return Status.RUNNING; }
        }
        if (choiceIdx >= choices.size()) {
            String why = choices.isEmpty()
                    ? "I can't get " + BotBrain.name(item) + ": " + Planner.whyNot(b, item) + ". Put some in my inventory or an approved chest and I'll carry on."
                    : b.lastFailure;
            return fail(b, why);
        }

        Planner.Choice c = choices.get(choiceIdx);
        Task child;
        switch (c.how()) {
            case GATHER -> child = new GatherTask(item, target);
            case EXPEDITION -> child = new ExpeditionTask(item, target);
            case NETHER_TRIP -> {
                b.say("I'll have to go to the Nether for " + BotBrain.name(item) + ".");
                child = DimensionTripTask.nether(b, item, target);
            }
            case END_TRIP -> {
                b.say("Heading to the End to hunt endermen for " + BotBrain.name(item) + ".");
                child = DimensionTripTask.endHunt(item, target);
            }
            case HUNT -> child = new HuntTask(item, target, HuntTask.preyFor(item));
            case FILL -> child = new FillBucketTask(item, target);
            default -> {
                Planner.Option o = c.option();
                int batches = (need + o.yield() - 1) / o.yield();
                child = new CraftTask(o, batches, b);
                if (o.kind() == Planner.Kind.MACHINE) {
                    b.say("Using a Create machine (" + o.type().replace("create:", "") + ") to make " + need + " " + BotBrain.name(item));
                }
            }
        }
        if (!b.push(child)) return fail(b, b.lastFailure);
        phase = 2;
        return Status.RUNNING;
    }

    /** A dig-for-it task for an ore item: a local expedition, or a Nether trip if it's a Nether ore. Null if not an ore. */
    @org.jetbrains.annotations.Nullable
    public static Task miningTask(BotBrain b, Item item, int target) {
        Ores.Info info = Ores.info(b.level(), item);
        if (info == null) return null;
        boolean inNether = Ores.isNether(b.level());
        if (info.nether() == inNether) return new ExpeditionTask(item, target);
        if (info.nether()) return DimensionTripTask.nether(b, item, target);
        return null;
    }

    private boolean allowAi = true, aiTried, tripTried, tripPending;

    /** Don't ask the AI brain for help with this one (used for the AI's own shopping list, so it can't loop). */
    public ObtainTask noAi() { this.allowAi = false; return this; }

    @Override
    public String describe() {
        return "Get " + target + " " + BotBrain.name(item);
    }
}
