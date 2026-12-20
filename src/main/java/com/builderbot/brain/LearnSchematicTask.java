package com.builderbot.brain;

import com.builderbot.BotConfig;
import com.builderbot.Schematics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Learn a machine from a schematic: read the schematic, find where that machine stands in the
 * world (any rotation), then learn it with the schematic as the "perfect" version, so maintain and
 * rebuild put back exactly what the schematic says.
 */
public class LearnSchematicTask extends Task {
    private static final Rotation[] ROTS = Rotation.values();
    private static final double NEEDED = 0.6; // at least 60% of the blocks must match

    private final String name;
    private final Path file;
    @Nullable private final BlockPos fixedAnchor;
    private final Rotation fixedRot;
    private final Mirror fixedMirror;

    private List<List<BuildTask.Placement>> shapes; // the schematic in each rotation, anchored at 0,0,0
    private Block key;
    private List<BlockPos> candidates;
    private int ci;
    private double bestScore;
    private BlockPos bestAnchor;
    private Rotation bestRot = Rotation.NONE;
    private boolean learning;

    public LearnSchematicTask(String name, Path file, @Nullable BlockPos fixedAnchor, Rotation rot, Mirror mirror) {
        this.name = name;
        this.file = file;
        this.fixedAnchor = fixedAnchor;
        this.fixedRot = rot;
        this.fixedMirror = mirror;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (learning) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            return ok ? Status.DONE : fail(b, b.lastFailure);
        }
        if (shapes == null) {
            b.bot.getSchematicMachines().put(name.toLowerCase(), file.toString());
            if (fixedAnchor != null) {
                bestAnchor = fixedAnchor;
                bestRot = fixedRot;
                return startLearning(b, fixedMirror, 1.0);
            }
            try {
                shapes = new ArrayList<>();
                for (Rotation r : ROTS) {
                    List<BuildTask.Placement> s = new ArrayList<>();
                    for (BuildTask.Placement p : Schematics.load(file, BlockPos.ZERO, r, Mirror.NONE)) {
                        if (!p.state().isAir() && !p.state().is(Blocks.STRUCTURE_VOID)) s.add(p);
                    }
                    shapes.add(s);
                }
            } catch (Exception e) {
                return fail(b, "I couldn't read that schematic (" + e.getMessage() + ")");
            }
            if (shapes.get(0).isEmpty()) return fail(b, "that schematic is empty");
            key = pickKey(shapes.get(0));
            candidates = findCandidates(b);
            b.say("I've read " + name + " (" + shapes.get(0).size() + " blocks). Looking for it around here...");
            if (candidates.isEmpty()) return notFound(b);
            return Status.RUNNING;
        }

        ServerLevel l = b.level();
        for (int n = 0; n < 15 && ci < candidates.size(); n++, ci++) {
            BlockPos c = candidates.get(ci);
            for (int r = 0; r < ROTS.length; r++) {
                List<BuildTask.Placement> s = shapes.get(r);
                int tried = 0;
                for (BuildTask.Placement p : s) {
                    if (p.state().getBlock() != key) continue;
                    if (++tried > 6) break;
                    BlockPos anchor = c.subtract(p.pos());
                    double score = score(l, s, anchor);
                    if (score > bestScore) { bestScore = score; bestAnchor = anchor; bestRot = ROTS[r]; }
                }
            }
            if (bestScore >= 0.97) { ci = candidates.size(); break; }
        }
        if (ci < candidates.size()) return Status.RUNNING;
        if (bestScore < NEEDED || bestAnchor == null) return notFound(b);
        return startLearning(b, Mirror.NONE, bestScore);
    }

    private Status startLearning(BotBrain b, Mirror mirror, double score) {
        List<BuildTask.Placement> placed;
        try {
            placed = Schematics.load(file, bestAnchor, bestRot, mirror);
        } catch (Exception e) {
            return fail(b, "I couldn't read that schematic (" + e.getMessage() + ")");
        }
        Map<BlockPos, BlockState> blueprint = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        int missing = 0;
        ServerLevel l = b.level();
        for (BuildTask.Placement p : placed) {
            if (p.state().isAir() || p.state().is(Blocks.STRUCTURE_VOID)) continue;
            BlockPos q = p.pos().immutable();
            blueprint.put(q, p.state());
            if (l.getBlockState(q).getBlock() != p.state().getBlock()) missing++;
            minX = Math.min(minX, q.getX()); minY = Math.min(minY, q.getY()); minZ = Math.min(minZ, q.getZ());
            maxX = Math.max(maxX, q.getX()); maxY = Math.max(maxY, q.getY()); maxZ = Math.max(maxZ, q.getZ());
        }
        if (blueprint.isEmpty()) return fail(b, "that schematic is empty");
        BlockPos center = new BlockPos((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2);
        int radius = Math.max(2, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)) / 2 + 1);
        b.say("Found " + name + " at " + center.toShortString() + " (" + Math.round(score * 100) + "% matches the schematic"
                + (missing > 0 ? ", " + missing + " blocks are missing or different" : "") + ").");
        if (!b.push(new LearnTask(name, center, radius, blueprint))) return fail(b, b.lastFailure);
        learning = true;
        return Status.RUNNING;
    }

    private Status notFound(BotBrain b) {
        return fail(b, "I know what " + name + " looks like now, but I couldn't find it near me"
                + (bestScore > 0.2 ? " (the closest thing only matched " + Math.round(bestScore * 100) + "%)" : "")
                + ". Stand next to it and say \"find " + name + "\"");
    }

    /** The rarest block in the schematic is the best clue for finding it (a Create part if possible). */
    private static Block pickKey(List<BuildTask.Placement> s) {
        Map<Block, Integer> counts = new HashMap<>();
        for (BuildTask.Placement p : s) counts.merge(p.state().getBlock(), 1, Integer::sum);
        return counts.entrySet().stream()
                .min(Comparator.<Map.Entry<Block, Integer>>comparingInt(e -> {
                    var id = ForgeRegistries.BLOCKS.getKey(e.getKey());
                    boolean create = id != null && id.getNamespace().equals("create");
                    return e.getValue() * (create ? 1 : 4);
                }))
                .map(Map.Entry::getKey).orElse(s.get(0).state().getBlock());
    }

    private List<BlockPos> findCandidates(BotBrain b) {
        ServerLevel l = b.level();
        BlockPos o = b.bot.blockPosition();
        int r = Math.max(48, BotConfig.SCAN_RADIUS.get()), h = 32;
        List<BlockPos> out = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = -h; y <= h; y++) {
                    m.set(o.getX() + x, o.getY() + y, o.getZ() + z);
                    if (l.isLoaded(m) && l.getBlockState(m).getBlock() == key) out.add(m.immutable());
                }
            }
        }
        out.sort(Comparator.comparingDouble(p -> p.distSqr(o)));
        return out.size() > 400 ? new ArrayList<>(out.subList(0, 400)) : out;
    }

    /** Fraction of (a sample of) the schematic's blocks that match the world at this anchor. */
    private static double score(ServerLevel l, List<BuildTask.Placement> s, BlockPos anchor) {
        int step = Math.max(1, s.size() / 160);
        int checked = 0, matched = 0;
        for (int i = 0; i < s.size(); i += step) {
            BuildTask.Placement p = s.get(i);
            BlockPos q = p.pos().offset(anchor);
            if (!l.isLoaded(q)) return 0;
            checked++;
            if (l.getBlockState(q).getBlock() == p.state().getBlock()) matched++;
            if (checked >= 24 && matched < checked * 0.35) break; // clearly not it
        }
        return checked == 0 ? 0 : (double) matched / checked;
    }

    @Override
    public String describe() {
        return "Learn " + name + " from its schematic";
    }
}
