package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Go mining for an ore: dig a staircase down (or up) to the best height, branch-mine
 * (a long tunnel with side tunnels every few blocks), mine every matching ore it can see,
 * plug lava and water, light the way with torches, and walk back out the way it came.
 */
public class ExpeditionTask extends Task {
    private static final int OPEN = 1, WORKING = 0, BLOCKED = -1, NEED_TOOL = 2;
    private static final int BRANCH_EVERY = 4, BRANCH_LEN = 10;
    private static final Item[] FILLERS = {Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.NETHERRACK, Items.BLACKSTONE,
            Items.DIRT, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF, Items.BASALT};

    public final Item item;
    private final int target;

    private Ores.Info ore;
    private int targetY;
    private int startCount;

    private int phase = 0; // 0 pack, 1 travel to depth, 2 branch mine, 3 walk home
    private boolean waiting, waitingRequired;
    private Direction dir;
    private final List<BlockPos> trail = new ArrayList<>();
    private final List<BlockPos> plan = new ArrayList<>();
    private int planIdx, turns, steps;
    private boolean lookForOre = true;
    private BlockPos oreTarget;
    private BlockPos moveTarget;
    private int stepTicks;
    private BlockPos digging;
    private int digProgress, digNeed;
    private String endReason;
    private boolean saidHome;
    private final Set<BlockPos> placed = new HashSet<>(); // our own plugs and torches
    private BlockPos startSpot;
    private BlockPos origin;       // where the bot was before teleporting to a cave
    private boolean teleported;
    private int relocations;
    private final java.util.List<BlockPos> triedCaves = new java.util.ArrayList<>();
    private Direction startDir;
    private int walkTicks;

    public ExpeditionTask(Item item, int target) {
        this.item = item;
        this.target = target;
    }

    /** What to pack before mining for this item. */
    public static List<PrepTask.Need> needs(BotBrain b, Item item) {
        List<PrepTask.Need> n = new ArrayList<>();
        Ores.Info info = Ores.info(b.level(), item);
        if (info != null) {
            BlockState sample = info.blocks().iterator().next().defaultBlockState();
            if (!b.hasCorrectTool(sample)) {
                Item tool = Planner.toolFor(b, sample);
                if (tool != null) n.add(new PrepTask.Need(tool, b.count(tool) + 1, true));
            }
        }
        n.add(new PrepTask.Need(Items.STONE_PICKAXE, 2, false)); // cheap picks for digging through rock
        n.add(new PrepTask.Need(Items.STICK, 8, false));         // to craft more picks underground
        n.add(new PrepTask.Need(Items.TORCH, 16, false));
        return n;
    }

    @Override
    public Status tick(BotBrain b) {
        if (ore == null) {
            ore = Ores.info(b.level(), item);
            if (ore == null) return fail(b, BotBrain.name(item) + " isn't an ore I know how to dig for");
            if (ore.nether() != Ores.isNether(b.level())) {
                return fail(b, BotBrain.name(item) + " is found in the " + (ore.nether() ? "Nether" : "Overworld") + ", not here");
            }
            startCount = b.count(item);
            ServerLevel l = b.level();
            targetY = Math.max(l.getMinBuildHeight() + 6, Math.min(ore.bestY(), Ores.isNether(l) ? 118 : l.getMaxBuildHeight() - 10));
            if (!b.push(new PrepTask(needs(b, item)))) return fail(b, b.lastFailure);
            waiting = true;
            waitingRequired = true;
            return Status.RUNNING;
        }

        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok && waitingRequired) {
                if (phase == 0) return fail(b, b.lastFailure);
                endReason = "I ran out of pickaxes and couldn't make a new one (" + b.lastFailure + ")";
                phase = 3;
            }
        }

        if (phase == 0 && startSpot == null && walkTicks == 0) {
            ServerPlayer p0 = b.boss();
            dir = p0 != null && p0.level() == b.level() ? p0.getDirection() : b.bot.getDirection();
            BlockPos cave = BotConfig.ALLOW_TELEPORT.get() ? findCave(b) : null;
            if (cave != null) { // the smart way: pop into a real cave far from your base
                origin = b.bot.blockPosition();
                teleported = true;
                b.bot.getNavigation().stop();
                b.bot.teleportTo(cave.getX() + 0.5, cave.getY(), cave.getZ() + 0.5);
                b.say("Found a cave at " + cave.toShortString() + ", away from your base. Teleporting there to mine.");
                walkTicks = 1;
            } else if (needsNewStart(b)) {
                startSpot = findStart(b);
                if (startSpot == null) {
                    return fail(b, "I couldn't find a safe spot to start digging away from your base. Take me somewhere open and try again");
                }
                b.say("Walking away from your base before I start digging.");
            }
            walkTicks = 1;
        }
        if (phase == 0 && startSpot != null) {
            int a = b.approach(startSpot, 1.5);
            if (a == BotBrain.MOVING && ++walkTicks < 2400) return Status.RUNNING;
            if (a == BotBrain.FAILED || walkTicks >= 2400) {
                return fail(b, "I couldn't walk to a safe spot to start digging");
            }
            dir = startDir;
            startSpot = null;
        }
        if (phase == 0) {
            Direction keepDir = dir;
            trail.clear();
            trail.add(b.bot.blockPosition());
            dir = keepDir;
            b.bot.getNavigation().stop();
            b.say("Off to find " + (target - startCount) + " " + BotBrain.name(item) + ". Digging to Y=" + targetY + ".");
            phase = 1;
            return Status.RUNNING;
        }

        if (phase != 3 && b.count(item) >= target) {
            phase = 3;
        }

        // finish any step in progress
        if (moveTarget != null) {
            if (!stepTo(b, moveTarget)) return Status.RUNNING;
            if (phase != 3) arrive(b, moveTarget);
            moveTarget = null;
            lookForOre = true;
            return Status.RUNNING;
        }

        if (phase == 3) return goHome(b);

        // grab any target ore in sight first
        if (oreTarget == null && lookForOre) {
            oreTarget = visibleOre(b);
            lookForOre = false;
        }
        if (oreTarget != null) {
            int r = dig(b, oreTarget, Set.of());
            if (r == OPEN || r == BLOCKED) {
                oreTarget = null;
                lookForOre = true; // the vein might continue
            }
            return Status.RUNNING;
        }

        return phase == 1 ? travel(b) : tunnel(b);
    }

    // ------------------------------------------------------------------ travel to depth

    private Status travel(BotBrain b) {
        BlockPos here = last();
        int dy = Integer.compare(targetY, here.getY());
        if (dy == 0) {
            phase = 2;
            makePlan(here);
            b.rescan();
            b.say("Reached Y=" + targetY + ". Branch mining now.");
            return Status.RUNNING;
        }
        BlockPos next = here.relative(dir).offset(0, dy, 0);
        List<BlockPos> cells = dy < 0
                ? List.of(next.above(2), next.above(), next)
                : List.of(here.above(2), next.above(), next);
        clearAndMove(b, here, next, cells);
        return Status.RUNNING;
    }

    // ------------------------------------------------------------------ branch mining

    private void makePlan(BlockPos from) {
        plan.clear();
        planIdx = 0;
        Direction left = dir.getCounterClockWise(), right = dir.getClockWise();
        int max = BotConfig.EXPEDITION_TUNNEL.get();
        for (int i = 1; i <= max; i++) {
            BlockPos m = from.relative(dir, i);
            plan.add(m);
            if (i % BRANCH_EVERY == 0) {
                for (int j = 1; j <= BRANCH_LEN; j++) plan.add(m.relative(left, j));
                for (int j = BRANCH_LEN - 1; j >= 0; j--) plan.add(m.relative(left, j));
                for (int j = 1; j <= BRANCH_LEN; j++) plan.add(m.relative(right, j));
                for (int j = BRANCH_LEN - 1; j >= 0; j--) plan.add(m.relative(right, j));
            }
        }
    }

    private Status tunnel(BotBrain b) {
        if (planIdx >= plan.size()) {
            endReason = "I dug " + steps + " blocks of tunnel and found " + (b.count(item) - startCount)
                    + " of the " + (target - startCount) + " " + BotBrain.name(item) + " you wanted";
            phase = 3;
            return Status.RUNNING;
        }
        BlockPos here = last();
        BlockPos next = plan.get(planIdx);
        if (next.equals(here)) { planIdx++; return Status.RUNNING; }
        if (next.distManhattan(here) != 1) { makePlan(here); return Status.RUNNING; }
        if (clearAndMove(b, here, next, List.of(next.above(), next))) planIdx++;
        return Status.RUNNING;
    }

    /** Dig out the cells, make sure there's a floor, then start stepping. Returns true once moving. */
    private boolean clearAndMove(BotBrain b, BlockPos here, BlockPos next, List<BlockPos> cells) {
        Set<BlockPos> keep = new HashSet<>(cells);
        keep.add(here);
        keep.add(here.above());
        for (BlockPos c : cells) {
            int r = dig(b, c, keep);
            if (r == OPEN) continue;
            if (r == BLOCKED) blocked(b, here);
            return false;
        }
        ServerLevel l = b.level();
        BlockPos floor = next.below();
        if (l.getBlockState(floor).getCollisionShape(l, floor).isEmpty()) placeFiller(b, floor); // bridge gaps and lava
        moveTarget = next;
        stepTicks = 0;
        return true;
    }

    private void blocked(BotBrain b, BlockPos here) {
        digging = null;
        if (turns >= 4 && relocations < 3 && BotConfig.ALLOW_TELEPORT.get() && phase != 3) { // try a different cave instead of giving up
            BlockPos here = b.bot.blockPosition();
            triedCaves.add(here);
            BlockPos cave = findCave(b);
            if (cave != null && triedCaves.stream().noneMatch(t -> t.closerThan(cave, 24))) {
                relocations++;
                turns = 0;
                if (origin == null) { origin = here; teleported = true; }
                b.bot.getNavigation().stop();
                b.bot.teleportTo(cave.getX() + 0.5, cave.getY(), cave.getZ() + 0.5);
                trail.clear();
                trail.add(b.bot.blockPosition());
                b.say("Blocked in here, so I'm trying another cave at " + cave.toShortString() + ".");
                return;
            }
        }
        if (++turns > 4) {
            endReason = "I'm boxed in by blocks I'm not allowed to dig (unbreakable rock, a structure, or something player-built, which I never dig through)";
            phase = 3;
            return;
        }
        dir = dir.getClockWise();
        if (phase == 2) makePlan(here);
    }

    // ------------------------------------------------------------------ going home

    private Status goHome(BotBrain b) {
        if (!saidHome) {
            saidHome = true;
            int got = b.count(item) - startCount;
            b.say(endReason == null ? "Found all " + got + " " + BotBrain.name(item) + "! Heading back."
                    : endReason + ". Heading back.");
        }
        if (trail.size() <= 1) {
            if (teleported && origin != null) { // back where we started, instead of walking out of the cave
                teleported = false;
                b.bot.teleportTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
            }
            if (b.count(item) >= target || endReason == null) return Status.DONE;
            return fail(b, endReason);
        }
        if (teleported && origin != null) { // no need to climb back up the tunnel: teleport home
            teleported = false;
            trail.subList(1, trail.size()).clear();
            b.bot.teleportTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
            return Status.RUNNING;
        }
        BlockPos here = trail.get(trail.size() - 1);
        BlockPos prev = trail.get(trail.size() - 2);
        Set<BlockPos> keep = Set.of(here, here.above(), prev, prev.above());
        for (BlockPos c : List.of(prev.above(), prev)) {
            int r = dig(b, c, keep);
            if (r == WORKING || r == NEED_TOOL) return Status.RUNNING;
            // BLOCKED: just hop through
        }
        trail.remove(trail.size() - 1);
        moveTarget = prev;
        stepTicks = 0;
        return Status.RUNNING;
    }

    // ------------------------------------------------------------------ helpers

    private BlockPos last() { return trail.get(trail.size() - 1); }

    private void arrive(BotBrain b, BlockPos p) {
        BlockPos from = last();
        if (trail.size() >= 2 && trail.get(trail.size() - 2).equals(p)) trail.remove(trail.size() - 1);
        else if (!from.equals(p)) trail.add(p);
        steps++;
        if (steps % 10 == 0 && !from.equals(p)) placeTorch(b, from);
    }

    private boolean stepTo(BotBrain b, BlockPos p) {
        double x = p.getX() + 0.5, y = p.getY(), z = p.getZ() + 0.5;
        Vec3 pos = b.bot.position();
        double dx = pos.x - x, dz = pos.z - z;
        if (dx * dx + dz * dz < 0.09 && Math.abs(pos.y - y) < 0.6) { stepTicks = 0; return true; }
        b.bot.getMoveControl().setWantedPosition(x, y, z, 1.0);
        if (++stepTicks > 30) { // squeeze through: it's only one block
            b.bot.teleportTo(x, y, z);
            b.bot.setDeltaMovement(Vec3.ZERO);
            stepTicks = 0;
        }
        return false;
    }

    private int dig(BotBrain b, BlockPos p, Set<BlockPos> keep) {
        ServerLevel l = b.level();
        BlockState st = l.getBlockState(p);
        boolean noCollision = st.getCollisionShape(l, p).isEmpty();
        if (noCollision && st.getFluidState().isEmpty()) {
            if (p.equals(digging)) digging = null;
            return OPEN;
        }
        if (noCollision) { placeFiller(b, p); return WORKING; } // water/lava in the way: plug it, then dig the plug
        if (st.getDestroySpeed(l, p) < 0 || !com.builderbot.Protection.botMayEdit(l, p, b.bot)) return BLOCKED;
        if (!b.safeToDig(p, st, placed, phase == 2 ? 1 : 2)) return BLOCKED; // never someone's build

        if (st.requiresCorrectToolForDrops() && !b.hasCorrectTool(st)) {
            if (phase == 3) return BLOCKED; // on the way home: just squeeze past
            Item tool = Planner.toolFor(b, st);
            if (tool == null || !b.push(new ObtainTask(tool, b.count(tool) + 1))) return BLOCKED;
            waiting = true;
            waitingRequired = true;
            return NEED_TOOL;
        }

        ItemStack tool = digTool(b, st);
        if (!p.equals(digging)) {
            digging = p.immutable();
            digProgress = 0;
            digNeed = Math.max(1, (int) (b.mineTicks(st, p, tool) / BotConfig.EXPEDITION_DIG_SPEED.get()));
        }
        if (!tool.isEmpty()) b.showInHand(tool);
        if (digProgress % 4 == 0) b.bot.swing(InteractionHand.MAIN_HAND);
        b.bot.getLookControl().setLookAt(Vec3.atCenterOf(p));
        l.destroyBlockProgress(b.bot.getId(), p, Math.min(9, digProgress * 10 / digNeed));
        if (++digProgress >= digNeed) {
            b.breakBlock(p, tool);
            digging = null;
            seal(b, p, keep);
        }
        return WORKING; // re-check next tick (gravel and sand can fall in)
    }

    /** Cheapest suitable tool, so the good pickaxe is saved for the ore. */
    private ItemStack digTool(BotBrain b, BlockState st) {
        ItemStack best = ItemStack.EMPTY;
        int bestDur = Integer.MAX_VALUE;
        boolean needs = st.requiresCorrectToolForDrops();
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.isEmpty()) continue;
            boolean good = needs ? s.isCorrectToolForDrops(st) : s.getDestroySpeed(st) > 1.0F;
            if (!good) continue;
            int dur = s.isDamageableItem() ? s.getMaxDamage() : Integer.MAX_VALUE - 1;
            if (dur < bestDur) { bestDur = dur; best = s; }
        }
        return best;
    }

    // ------------------------------------------------------------------ safe starting spot

    /**
     * Look for a real cave (open, dry, underground, well away from any base) near the depth this ore
     * likes, preferring one with ore showing in its walls. Only searches loaded chunks.
     */
    private BlockPos findCave(BotBrain b) {
        ServerLevel l = b.level();
        if (l.dimensionType().hasCeiling()) return null;
        BlockPos o = b.bot.blockPosition();
        if (b.bot.hasHome() && l.dimension() == b.bot.getHomeDim() && b.bot.getHome().closerThan(o, 160)) o = b.bot.getHome();
        int min = BotConfig.BASE_SAFE_RADIUS.get() + 16;
        int low = Math.max(l.getMinBuildHeight() + 5, targetY - 12);
        BlockPos best = null;
        int bestScore = Integer.MIN_VALUE, hits = 0;
        for (int d = min; d <= min + 192 && hits < 60; d += 12) {
            for (int a = 0; a < 16 && hits < 60; a++) {
                double ang = a * Math.PI / 8;
                int x = o.getX() + (int) Math.round(Math.cos(ang) * d), z = o.getZ() + (int) Math.round(Math.sin(ang) * d);
                if (!l.hasChunk(x >> 4, z >> 4)) continue;
                int surface = l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z);
                for (int y = Math.min(surface - 12, targetY + 48); y >= low; y -= 2) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!caveSpot(b, l, p)) continue;
                    BlockPos pp = p;
                    if (triedCaves.stream().anyMatch(t -> t.closerThan(pp, 24))) break; // already tried around here
                    hits++;
                    int score = oreScore(l, p) - Math.abs(y - targetY) / 3 - d / 24;
                    if (score > bestScore) { bestScore = score; best = p; }
                    break; // one spot per column is enough
                }
            }
        }
        return best;
    }

    private boolean caveSpot(BotBrain b, ServerLevel l, BlockPos p) {
        if (!l.getBlockState(p).isAir() || !l.getBlockState(p.above()).isAir()) return false;
        BlockState floor = l.getBlockState(p.below());
        if (!WorldScan.isNaturalTerrain(floor) || floor.getCollisionShape(l, p.below()).isEmpty()) return false;
        if (l.canSeeSky(p)) return false;
        int air = 0;
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -2, -2), p.offset(2, 2, 2))) {
            BlockState s = l.getBlockState(q);
            if (!s.getFluidState().isEmpty()) return false; // no water or lava right here
            if (s.isAir()) air++;
        }
        if (air < 30) return false; // a real cave, not a tiny pocket
        return !b.nearBase(p, true, placed, 2);
    }

    private int oreScore(ServerLevel l, BlockPos p) {
        int score = 0;
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-5, -4, -5), p.offset(5, 4, 5))) {
            BlockState s = l.getBlockState(q);
            if (ore != null && ore.blocks().contains(s.getBlock())) score += 12;
            else if (s.is(net.minecraftforge.common.Tags.Blocks.ORES)) score += 2;
        }
        return score;
    }

    /** Is the bot standing in or near a base, where digging down would wreck things? */
    private boolean needsNewStart(BotBrain b) {
        ServerLevel l = b.level();
        if (l.dimensionType().hasCeiling()) return false; // Nether: already underground
        BlockPos at = b.bot.blockPosition();
        if (b.nearBase(at.below(), true, placed, 3)) return true;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-6, -3, -6), at.offset(6, 3, 6))) {
            if (l.isLoaded(q) && WorldScan.looksBuilt(l.getBlockState(q))) return true;
        }
        BlockPos ground = at.below();
        return !WorldScan.isNaturalTerrain(l.getBlockState(ground));
    }

    /** Find open, natural ground well away from any base, heading the way you were facing. */
    private BlockPos findStart(BotBrain b) {
        ServerLevel l = b.level();
        BlockPos o = b.bot.blockPosition();
        if (b.bot.hasHome() && l.dimension() == b.bot.getHomeDim() && b.bot.getHome().closerThan(o, 128)) o = b.bot.getHome();
        int min = BotConfig.BASE_SAFE_RADIUS.get() + 8;
        Direction[] dirs = {dir, dir.getClockWise(), dir.getCounterClockWise(), dir.getOpposite()};
        for (int d = min; d <= min + 96; d += 8) {
            for (Direction dd : dirs) {
                BlockPos c = o.relative(dd, d);
                if (!l.isLoaded(c)) continue;
                BlockPos top = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c);
                if (clearGround(b, top, 5)) {
                    startDir = dd;
                    return top;
                }
            }
        }
        return null;
    }

    private boolean clearGround(BotBrain b, BlockPos top, int r) {
        ServerLevel l = b.level();
        for (int x = -r; x <= r; x += 2) {
            for (int z = -r; z <= r; z += 2) {
                BlockPos t = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, top.offset(x, 0, z));
                BlockPos g = t.below();
                BlockState gs = l.getBlockState(g);
                if (!gs.getFluidState().isEmpty() || Math.abs(t.getY() - top.getY()) > 4) return false;
                if (!b.safeToDig(g, gs, placed, 2)) return false;
            }
        }
        return true;
    }

    /** Block off any lava or water next to a freshly opened space. */
    private void seal(BotBrain b, BlockPos p, Set<BlockPos> keep) {
        for (Direction d : Direction.values()) {
            BlockPos n = p.relative(d);
            if (keep.contains(n)) continue;
            if (!b.level().getFluidState(n).isEmpty()) placeFiller(b, n);
        }
    }

    private void placeFiller(BotBrain b, BlockPos p) {
        ServerLevel l = b.level();
        BlockState cur = l.getBlockState(p);
        if (!cur.isAir() && !cur.canBeReplaced() && cur.getFluidState().isEmpty()) return;
        BlockState fill = Blocks.COBBLESTONE.defaultBlockState(); // emergency plug if it has nothing
        for (Item f : FILLERS) {
            if (b.count(f) > 0) {
                b.remove(f, 1);
                fill = Block.byItem(f).defaultBlockState();
                break;
            }
        }
        l.setBlock(p, fill, 3);
        placed.add(p.immutable());
    }

    private void placeTorch(BotBrain b, BlockPos at) {
        ServerLevel l = b.level();
        if (b.count(Items.TORCH) == 0 || !l.getBlockState(at).isAir()) return;
        if (!Block.canSupportCenter(l, at.below(), Direction.UP)) return;
        l.setBlock(at, Blocks.TORCH.defaultBlockState(), 3);
        placed.add(at.immutable());
        b.remove(Items.TORCH, 1);
    }

    private BlockPos visibleOre(BotBrain b) {
        ServerLevel l = b.level();
        BlockPos c = b.bot.blockPosition();
        Vec3 eye = b.bot.getEyePosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -4; dx <= 4; dx++) for (int dy = -3; dy <= 5; dy++) for (int dz = -4; dz <= 4; dz++) {
            BlockPos p = c.offset(dx, dy, dz);
            if (!ore.blocks().contains(l.getBlockState(p).getBlock())) continue;
            double d = Vec3.atCenterOf(p).distanceToSqr(eye);
            if (d > 20.25 || !exposed(l, p)) continue;
            if (d < bestD) { bestD = d; best = p; }
        }
        return best;
    }

    private static boolean exposed(ServerLevel l, BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockPos n = p.relative(d);
            if (l.getBlockState(n).getCollisionShape(l, n).isEmpty()) return true;
        }
        return false;
    }

    @Override
    public void onRemoved(BotBrain b) {
        if (digging != null) b.level().destroyBlockProgress(b.bot.getId(), digging, -1);
    }

    @Override
    public String describe() {
        String where = switch (phase) {
            case 0 -> "packing";
            case 1 -> "digging down";
            case 2 -> "branch mining";
            default -> "heading back";
        };
        return "Mining expedition for " + (target - startCount) + " " + BotBrain.name(item) + " (" + where + ")";
    }
}
