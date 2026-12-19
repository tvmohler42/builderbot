package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/** Take over the farmland you're looking at, or make a new 9x9 plot around a water source, then plant it. */
public class CropFarmTask extends Task {
    private final String name;
    private final Item seed;
    private final BlockPos center;

    private int phase = 0;
    private boolean waiting;
    private final List<BlockPos> plots = new ArrayList<>();
    private int idx;
    private boolean built;

    public CropFarmTask(String name, Item seed, BlockPos center) {
        this.name = name;
        this.seed = seed;
        this.center = center.immutable();
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            if (takeChildResult() == null) return Status.RUNNING;
            waiting = false;
        }
        ServerLevel l = b.level();
        switch (phase) {
            case 0 -> { // existing farmland? use it. Otherwise lay out a new plot.
                for (BlockPos p : BlockPos.betweenClosed(center.offset(-5, -2, -5), center.offset(5, 2, 5))) {
                    if (l.getBlockState(p).is(Blocks.FARMLAND)) plots.add(p.immutable());
                }
                if (plots.size() >= 4) {
                    b.say("I'll take over this farmland (" + plots.size() + " plots).");
                    phase = 2;
                    return Status.RUNNING;
                }
                plots.clear();
                BlockPos g = RanchTask.groundAt(l, center);
                for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
                    BlockPos p = g.offset(dx, 0, dz);
                    if (dx == 0 && dz == 0) continue;
                    BlockState st = l.getBlockState(p), up = l.getBlockState(p.above());
                    if (st.is(BlockTags.DIRT) && (up.isAir() || up.canBeReplaced())) plots.add(p);
                }
                if (plots.isEmpty()) return fail(b, "there's no dirt or grass here to farm on");
                BlockState mid = l.getBlockState(g);
                if (mid.is(BlockTags.DIRT) || mid.isAir()) l.setBlock(g, Blocks.WATER.defaultBlockState(), 3); // water in the middle
                built = true;
                b.say("Making a crop field (" + plots.size() + " plots)...");
                phase = 1;
            }
            case 1 -> { // till the ground
                if (idx >= plots.size()) { idx = 0; phase = 2; return Status.RUNNING; }
                BlockPos p = plots.get(idx);
                int a = b.approach(p, 4.5);
                if (a == BotBrain.MOVING) return Status.RUNNING;
                BlockState up = l.getBlockState(p.above());
                if (!up.isAir() && up.canBeReplaced()) l.removeBlock(p.above(), false);
                if (l.getBlockState(p).is(BlockTags.DIRT)) {
                    l.setBlock(p, Blocks.FARMLAND.defaultBlockState(), 3);
                    b.bot.swing(InteractionHand.MAIN_HAND);
                }
                idx++;
            }
            case 2 -> { // make sure there are seeds
                phase = 3;
                idx = 0;
                int missing = plots.size() - b.count(seed);
                if (missing > 0) {
                    b.localOnly = true;
                    if (b.push(new ObtainTask(seed, plots.size()))) waiting = true; // fine if it only finds some
                }
            }
            case 3 -> { // plant
                b.localOnly = false;
                if (idx >= plots.size()) { phase = 4; return Status.RUNNING; }
                BlockPos p = plots.get(idx);
                if (l.getBlockState(p.above()).isAir() && l.getBlockState(p).is(Blocks.FARMLAND) && b.count(seed) > 0
                        && seed instanceof BlockItem bi) {
                    int a = b.approach(p, 4.5);
                    if (a == BotBrain.MOVING) return Status.RUNNING;
                    l.setBlock(p.above(), bi.getBlock().defaultBlockState(), 3);
                    b.remove(seed, 1);
                    b.bot.swing(InteractionHand.MAIN_HAND);
                }
                idx++;
            }
            default -> {
                b.bot.getCropFarms().put(name.toLowerCase(), new Fields.CropFarm(name, seed, new ArrayList<>(plots)));
                long planted = plots.stream().filter(p -> !l.getBlockState(p.above()).isAir()).count();
                b.say("The " + name + " field is " + (built ? "ready" : "mine to look after") + ": " + planted + " of " + plots.size()
                        + " plots planted with " + BotBrain.name(seed) + ". I'll harvest and replant when you say \"tend the farms\"."
                        + (planted < plots.size() ? " Give me more " + BotBrain.name(seed) + " to fill the rest." : ""));
                return Status.DONE;
            }
        }
        return Status.RUNNING;
    }

    @Override
    public void onRemoved(BotBrain b) {
        b.localOnly = false;
    }

    @Override
    public String describe() {
        return "Set up the " + name + " field";
    }
}
