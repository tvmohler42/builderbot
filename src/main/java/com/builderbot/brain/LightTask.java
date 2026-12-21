package com.builderbot.brain;

import com.builderbot.BotConfig;
import com.builderbot.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Lights up an area: finds the open ground where hostile mobs can spawn (block light 0, solid top, room for a mob),
 * then picks as few torch spots as it can so every one of them gets light, makes the torches and places them.
 */
public class LightTask extends Task {
    private static final int REACH = 11; // a torch keeps block light above 0 this many steps away (with a margin)

    private final BlockPos center;
    private final int radius;
    private List<BlockPos> torches;
    private int phase;
    private boolean waitingTorches;

    public LightTask(BlockPos center, int radius) {
        this.center = center.immutable();
        this.radius = radius;
    }

    /** Ground spots around {@code c} where hostile mobs could spawn right now. */
    public static List<BlockPos> darkSpots(BotBrain b, BlockPos c, int r) {
        ServerLevel l = b.level();
        List<BlockPos> out = new ArrayList<>();
        for (int x = c.getX() - r; x <= c.getX() + r; x++)
            for (int z = c.getZ() - r; z <= c.getZ() + r; z++) {
                if (!l.hasChunk(x >> 4, z >> 4)) continue;
                int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (Math.abs(y - c.getY()) > 12) continue;
                BlockPos at = new BlockPos(x, y, z);
                if (spawnable(l, at)) out.add(at);
            }
        return out;
    }

    static boolean spawnable(ServerLevel l, BlockPos at) {
        BlockState below = l.getBlockState(at.below());
        if (!below.isFaceSturdy(l, at.below(), Direction.UP) || !l.getFluidState(at.below()).isEmpty()) return false;
        if (below.is(Blocks.BEDROCK) || below.is(Blocks.GLASS) || below.getBlock() instanceof net.minecraft.world.level.block.SlabBlock) return false;
        if (!l.getBlockState(at).isAir() || !l.getBlockState(at.above()).isAir()) return false;
        return l.getBrightness(LightLayer.BLOCK, at) == 0;
    }

    /** Fewest torch spots that cover every dark spot (greedy set cover). */
    static List<BlockPos> plan(List<BlockPos> dark, int max) {
        List<BlockPos> left = new ArrayList<>(dark), picks = new ArrayList<>();
        while (!left.isEmpty() && picks.size() < max) {
            BlockPos best = null;
            int bestN = -1;
            for (BlockPos cand : left) {
                int n = 0;
                for (BlockPos q : left) if (cand.distManhattan(q) <= REACH) n++;
                if (n > bestN) { bestN = n; best = cand; }
            }
            picks.add(best);
            BlockPos chosen = best;
            left.removeIf(q -> q.distManhattan(chosen) <= REACH);
        }
        return picks;
    }

    @Override
    public Status tick(BotBrain b) {
        if (phase == 0) {
            List<BlockPos> dark = darkSpots(b, center, radius);
            dark.removeIf(q -> !Protection.botMayEdit(b.level(), q, b.bot));
            torches = plan(dark, BotConfig.SURVIVAL_MAX_TORCHES.get());
            if (torches.isEmpty()) { b.say("It's already well lit around here."); return Status.DONE; }
            phase = 1;
            int need = torches.size() - b.count(Items.TORCH);
            if (need > 0) {
                b.say("I'll place " + torches.size() + " torches to cover " + dark.size() + " dark spots. Making torches first.");
                if (!b.push(new ObtainTask(Items.TORCH, torches.size()))) return fail(b, b.lastFailure);
                waitingTorches = true;
                return Status.RUNNING;
            }
        }
        if (phase == 1) {
            if (waitingTorches) {
                if (takeChildResult() == null) return Status.RUNNING;
                waitingTorches = false;
            }
            int have = b.count(Items.TORCH);
            if (have == 0) return fail(b, "I couldn't make any torches (" + b.lastFailure + ")");
            List<BuildTask.Placement> pl = new ArrayList<>();
            for (int i = 0; i < Math.min(have, torches.size()); i++)
                pl.add(new BuildTask.Placement(torches.get(i), Blocks.TORCH.defaultBlockState(), null));
            phase = 2;
            if (!b.push(new BuildTask("torches", pl, b))) return fail(b, b.lastFailure);
            return Status.RUNNING;
        }
        Boolean ok = takeChildResult();
        if (ok == null) return Status.RUNNING;
        b.say(ok ? "All lit up: mobs can't spawn on the open ground around here now." : "I placed what I could (" + b.lastFailure + ").");
        return Status.DONE;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() { return "lighting up the area"; }
}
