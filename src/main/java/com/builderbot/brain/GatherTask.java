package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Mine natural blocks (trees, stone, sand, ores...) until the bot has enough of an item. */
public class GatherTask extends Task {
    private final Item item;
    private final int target;

    private BlockPos current;
    private int progress;
    private int needTicks = -1;
    private boolean rescanned;
    private boolean waitingForTool;
    private final java.util.Set<BlockPos> farTried = new java.util.HashSet<>();

    public GatherTask(Item item, int target) {
        this.item = item;
        this.target = target;
    }

    @Override
    public Status tick(BotBrain b) {
        if (b.count(item) >= target) return Status.DONE;

        if (waitingForTool) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waitingForTool = false;
            if (!ok) return fail(b, "I tried to get a tool for " + BotBrain.name(item) + " but couldn't: " + b.lastFailure);
        }

        if (current == null) {
            current = b.scan().nextSource(item, b.bot.blockPosition());
            for (int tries = 0; current != null && tries < 200
                    && !b.safeToDig(current, b.level().getBlockState(current)); tries++) {
                b.scan().removeSource(current); // part of a base: leave it alone
                current = b.scan().nextSource(item, b.bot.blockPosition());
            }
            if (current == null && rescanned) { // nothing close: anywhere in the loaded world (it teleports there)
                for (BlockPos p : b.scan().farSources(item, b.bot.blockPosition(), 8)) {
                    if (farTried.contains(p)) continue;
                    BlockState fs = b.level().getBlockState(p);
                    if (WorldScan.drops(b.level(), fs, p).contains(item) && b.safeToDig(p, fs)) { current = p; break; }
                    farTried.add(p);
                }
            }
            if (current == null) {
                if (!rescanned) {
                    rescanned = true;
                    b.rescan();
                    return Status.RUNNING;
                }
                return fail(b, "there's no more " + BotBrain.name(item) + " I can mine nearby (I never dig near your base)");
            }
            progress = 0;
            needTicks = -1;
        }

        BlockState st = b.level().getBlockState(current);
        if (st.isAir() || !WorldScan.drops(b.level(), st, current).contains(item) || !b.safeToDig(current, st)) {
            clearCurrent(b);
            return Status.RUNNING;
        }

        if (st.requiresCorrectToolForDrops() && !b.hasCorrectTool(st)) {
            Item tool = Planner.toolFor(b, st);
            if (tool == null) {
                b.scan().removeSource(current);
                clearCurrent(b);
                return Status.RUNNING;
            }
            b.say("That needs a " + BotBrain.name(tool) + ", so I'm getting one first (from your chests, or I'll make it).");
            if (!b.push(new ObtainTask(tool, b.count(tool) + 1))) return fail(b, b.lastFailure);
            waitingForTool = true;
            return Status.RUNNING;
        }

        int a = b.approach(current, 4.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) {
            farTried.add(current);
            b.scan().removeSource(current);
            clearCurrent(b);
            return Status.RUNNING;
        }

        ItemStack tool = b.bestTool(st);
        if (needTicks < 0) {
            needTicks = b.mineTicks(st, current, tool);
            if (needTicks < 0) { b.scan().removeSource(current); clearCurrent(b); return Status.RUNNING; }
        }
        if (!tool.isEmpty()) b.showInHand(tool);
        if (progress % 5 == 0) b.bot.swing(InteractionHand.MAIN_HAND);
        b.level().destroyBlockProgress(b.bot.getId(), current, Math.min(9, progress * 10 / Math.max(1, needTicks)));
        if (++progress >= needTicks) {
            b.breakBlock(current, tool);
            b.scan().removeSource(current);
            current = null;
        }
        return Status.RUNNING;
    }

    private void clearCurrent(BotBrain b) {
        if (current != null) b.level().destroyBlockProgress(b.bot.getId(), current, -1);
        current = null;
    }

    @Override
    public void onRemoved(BotBrain b) {
        clearCurrent(b);
    }

    @Override
    public String describe() {
        return "Mine for " + BotBrain.name(item) + " (" + target + ")";
    }
}
