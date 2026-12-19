package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keep machines running: rebuild missing parts, empty full outputs and clogged machines into
 * storage, refill input chests, and report anything that needs you (power, stress, fuel).
 */
public class MaintainTask extends Task {
    private final List<LearnedMachine> machines;
    private final boolean quiet;     // auto-care: only speak up when something happened
    private final boolean learned;   // false for a quick "check" of unlearned machines

    private int mi = 0, step = 0;
    private boolean waiting;
    private final List<String> fixed = new ArrayList<>();
    private final List<String> needsYou = new ArrayList<>();
    private final Set<String> restockTried = new HashSet<>();

    public MaintainTask(List<LearnedMachine> machines, boolean quiet, boolean learned) {
        this.machines = machines;
        this.quiet = quiet;
        this.learned = learned;
    }

    /** A one-off check of every Create machine around the bot (nothing learned needed). */
    public static MaintainTask quickCheck(BotBrain b) {
        LearnedMachine area = MachineDoctor.learn(b, "your machines", b.bot.blockPosition(), BotConfig.SCAN_RADIUS.get());
        return new MaintainTask(List.of(area), false, false);
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        b.localOnly = true; // upkeep never sends the bot on expeditions or portal trips
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) needsYou.add(b.lastFailure);
        }
        if (mi >= machines.size()) return Status.DONE;
        LearnedMachine m = machines.get(mi);
        ServerLevel l = b.level();

        switch (step) {
            case 0 -> { // rebuild anything that went missing
                step++;
                if (!learned) return Status.RUNNING;
                List<BuildTask.Placement> missing = new ArrayList<>();
                int turned = 0;
                for (Map.Entry<BlockPos, BlockState> e : m.blocks().entrySet()) {
                    BlockState cur = l.getBlockState(e.getKey());
                    BlockState want = e.getValue();
                    if (cur.isAir() || (cur.canBeReplaced() && !cur.is(want.getBlock()))) {
                        missing.add(new BuildTask.Placement(e.getKey(), want, m.data().get(e.getKey())));
                    } else if (cur.getBlock() == want.getBlock() && !sameOrientation(cur, want)) {
                        l.setBlock(e.getKey(), want, 3); // someone turned it: turn it back
                        turned++;
                    }
                }
                if (turned > 0) fixed.add("turned " + turned + " part(s) back the right way");
                if (!missing.isEmpty()) {
                    fixed.add("rebuilt " + missing.size() + " missing block(s)");
                    if (b.push(new BuildTask("repairs on " + m.name(), missing, b))) waiting = true;
                }
            }
            case 1 -> { // empty output chests that are getting full
                step++;
                List<BlockPos> full = new ArrayList<>();
                for (BlockPos p : m.outputs()) {
                    IItemHandler h = WorldScan.handler(l, p, null);
                    if (h != null && MachineDoctor.fullness(h) >= 0.75F) full.add(p);
                }
                if (!full.isEmpty()) {
                    fixed.add("emptied " + full.size() + " full output chest(s)");
                    if (b.push(CollectTask.fromContainers(full, "Empty outputs of " + m.name(), null))) waiting = true;
                }
            }
            case 2 -> { // clear machines whose products are piling up (only machines you taught me)
                step++;
                if (!learned) {
                    if (!MachineDoctor.clogged(l, m.blocks().keySet()).isEmpty()) needsYou.add("some machines are backed up (teach me a machine and I'll keep it clear)");
                    return Status.RUNNING;
                }
                List<BlockPos> clogged = MachineDoctor.clogged(l, m.blocks().keySet());
                if (!clogged.isEmpty()) {
                    fixed.add("unclogged " + clogged.size() + " machine(s)");
                    if (b.push(CollectTask.fromContainers(clogged, "Unclog " + m.name(), MachineDoctor.allInputs(l)))) waiting = true;
                }
            }
            case 3 -> { // refill inputs (one container/item at a time, then come back here)
                if (learned) {
                    for (Map.Entry<BlockPos, Set<Item>> e : m.inputs().entrySet()) {
                        IItemHandler h = WorldScan.handler(l, e.getKey(), null);
                        if (h == null) continue;
                        for (Item it : e.getValue()) {
                            String key = e.getKey().asLong() + ":" + it;
                            if (restockTried.contains(key)) continue;
                            int have = MachineDoctor.countIn(h, it);
                            if (have >= 16) continue;
                            restockTried.add(key);
                            fixed.add("refilled " + BotBrain.name(it));
                            if (b.push(new RestockTask(e.getKey(), it, 64 - have))) waiting = true;
                            return Status.RUNNING;
                        }
                    }
                }
                step++;
            }
            case 4 -> { // things only you can fix
                step++;
                needsYou.addAll(MachineDoctor.problems(l, m.blocks().keySet()));
            }
            default -> {
                report(b, m);
                fixed.clear();
                needsYou.clear();
                restockTried.clear();
                mi++;
                step = 0;
            }
        }
        return Status.RUNNING;
    }

    private void report(BotBrain b, LearnedMachine m) {
        String name = learned ? "'" + m.name() + "'" : "Machine check";
        if (fixed.isEmpty() && needsYou.isEmpty()) {
            if (!quiet) b.say(name + ": everything's running fine.");
            return;
        }
        StringBuilder sb = new StringBuilder(name).append(": ");
        if (!fixed.isEmpty()) sb.append("I ").append(String.join(", ", fixed)).append(". ");
        if (!needsYou.isEmpty()) sb.append("Needs you: ").append(String.join("; ", needsYou)).append(".");
        b.say(sb.toString().trim());
    }

    private static final Set<String> ORIENTATION = Set.of("facing", "axis", "rotation", "half", "hinge", "face",
            "attach_face", "axis_along_first", "horizontal_facing");

    /** Same direction/rotation? (Ignores properties that change while running, like powered or lit.) */
    private static boolean sameOrientation(BlockState a, BlockState b) {
        for (net.minecraft.world.level.block.state.properties.Property<?> p : a.getProperties()) {
            if (!ORIENTATION.contains(p.getName()) || !b.hasProperty(p)) continue;
            if (!a.getValue(p).equals(b.getValue(p))) return false;
        }
        return true;
    }

    @Override
    public void onRemoved(BotBrain b) {
        b.localOnly = false;
    }

    @Override
    public String describe() {
        return mi < machines.size() ? "Look after " + (learned ? "'" + machines.get(mi).name() + "'" : "machines") : "Look after machines";
    }
}
