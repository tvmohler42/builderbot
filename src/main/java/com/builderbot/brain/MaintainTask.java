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
    private boolean supplyOnly;      // "supply": just fuel the burners and top up materials
    private boolean fuelTried;
    private FuelBurnerTask fueling;

    /** Only fuel burners, refill inputs and deployers (no repairs, no emptying). */
    public MaintainTask supplyOnly() { this.supplyOnly = true; return this; }

    private int mi = 0, step = 0;
    private boolean waiting;
    private final List<String> fixed = new ArrayList<>();
    private final List<String> needsYou = new ArrayList<>();
    private final Set<String> restockTried = new HashSet<>();
    private int watchStart = -1, watchBefore, watchTicks;
    private String production;
    private static final int WATCH_TICKS = 400; // 20 seconds
    private static final java.util.Map<String, Long> LAST_ADVICE = new java.util.HashMap<>();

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

        if (fueling != null && !waiting) {
            if (fueling.fed() > 0) fixed.add("fed " + fueling.fed() + " blaze burner(s)");
            fueling = null;
        }
        if (supplyOnly && (step < 3 || step >= 5)) {
            if (step < 3) step = 3;
            else { step = 7; } // jump to the report
        }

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
                            if (have >= (supplyOnly ? 48 : 16)) continue;
                            restockTried.add(key);
                            fixed.add("refilled " + BotBrain.name(it));
                            if (b.push(new RestockTask(e.getKey(), it, 64 - have))) waiting = true;
                            return Status.RUNNING;
                        }
                    }
                }
                step++;
            }
            case 4 -> { // put back items deployers have lost
                if (learned) {
                    for (Map.Entry<BlockPos, Item> e : m.held().entrySet()) {
                        String key = "held:" + e.getKey().asLong();
                        if (restockTried.contains(key)) continue;
                        IItemHandler h = WorldScan.handler(l, e.getKey(), null);
                        if (h == null || h.getSlots() == 0 || !h.getStackInSlot(0).isEmpty()) continue;
                        restockTried.add(key);
                        fixed.add("gave the deployer back its " + BotBrain.name(e.getValue()));
                        if (b.push(new RestockTask(e.getKey(), e.getValue(), 1))) waiting = true;
                        return Status.RUNNING;
                    }
                }
                if (!fuelTried) { // blaze burners running low: lava buckets (or coal/logs) from storage
                    fuelTried = true;
                    List<BlockPos> hungry = FuelBurnerTask.hungry(l, m.blocks().keySet(), supplyOnly);
                    if (!hungry.isEmpty()) {
                        fueling = new FuelBurnerTask(hungry);
                        if (supplyOnly) fueling.topUp();
                        if (b.push(fueling)) { waiting = true; return Status.RUNNING; }
                        fueling = null;
                    }
                }
                step++;
            }
            case 5 -> { // watch it: is it actually making things?
                if (!learned) { step++; return Status.RUNNING; }
                if (m.rate() < 0) { // learned with an older version: no idea what "working" looks like yet
                    production = "I can't tell if it's producing yet. Say \"learn " + m.name() + "\" again and I'll watch it run";
                    step++;
                    return Status.RUNNING;
                }
                java.util.Set<Item> goal = MachineDoctor.goalItems(m.name());
                if (watchStart < 0) {
                    watchStart = 0;
                    watchTicks = 0;
                    watchBefore = goal.isEmpty() ? MachineDoctor.totalItems(l, m.watched()) : goalCount(l, m, goal);
                    int a = b.approach(m.center(), 6.0);
                    return Status.RUNNING;
                }
                if (++watchTicks < WATCH_TICKS) return Status.RUNNING;
                int gained = (goal.isEmpty() ? MachineDoctor.totalItems(l, m.watched()) : goalCount(l, m, goal)) - watchBefore;
                if (!goal.isEmpty() && gained <= 0) {
                    needsYou.add("it's not making " + MachineDoctor.goalName(goal) + " (nothing came out in 20 seconds)");
                    List<String> why = MachineDoctor.diagnose(l, m, b);
                    if (why.isEmpty()) why.add("I can't see anything broken. Check its input supply and where its output goes");
                    needsYou.addAll(why);
                    watchStart = -1;
                    step++;
                    return Status.RUNNING;
                }
                int perMinute = Math.max(0, gained) * 1200 / WATCH_TICKS;
                if (gained > 0) {
                    production = "making about " + perMinute + " items a minute" + (m.rate() > 0 ? " (normal is about " + m.rate() + ")" : "");
                    if (m.rate() > 0 && perMinute * 3 < m.rate()) {
                        needsYou.add("it's running slow: about " + perMinute + "/min instead of " + m.rate() + "/min");
                        needsYou.addAll(MachineDoctor.diagnose(l, m, b));
                    }
                } else if (m.rate() > 0) {
                    needsYou.add("it's not making anything (it made about " + m.rate() + " a minute when I learned it)");
                    List<String> why = MachineDoctor.diagnose(l, m, b);
                    if (why.isEmpty()) why.add("I can't see why. Check its input supply and where its output goes");
                    needsYou.addAll(why);
                } else {
                    production = "not making anything, but it wasn't when I learned it either. Say \"learn " + m.name()
                            + "\" again while it's working so I know what normal looks like";
                }
                watchStart = -1;
                step++;
            }
            case 6 -> { // things only you can fix
                step++;
                for (String p : MachineDoctor.diagnose(l, m, b)) if (!needsYou.contains(p)) needsYou.add(p);
            }
            default -> {
                report(b, m);
                if (learned && !needsYou.isEmpty() && com.builderbot.ai.AiBrain.enabled()) {
                    String key = b.bot.getUUID() + ":" + m.name();
                    long now = l.getGameTime();
                    Long last = LAST_ADVICE.get(key);
                    net.minecraft.server.level.ServerPlayer boss = b.boss();
                    long gap = com.builderbot.ai.AiBrain.everything() ? 6000 : 36000; // 5 minutes with the AI doing everything
                    if (boss != null && (last == null || now - last > gap)) {
                        LAST_ADVICE.put(key, now);
                        com.builderbot.ai.AiBrain.adviseMachine(b.bot, boss, m.name(), new ArrayList<>(needsYou));
                    }
                }
                fixed.clear();
                needsYou.clear();
                restockTried.clear();
                fuelTried = false;
                mi++;
                step = 0;
                watchStart = -1;
            }
        }
        return Status.RUNNING;
    }

    private static int goalCount(ServerLevel l, LearnedMachine m, java.util.Set<Item> goal) {
        int n = 0;
        for (Map<Item, Integer> c : MachineDoctor.contents(l, m.watched()).values()) {
            for (Map.Entry<Item, Integer> e : c.entrySet()) if (goal.contains(e.getKey())) n += e.getValue();
        }
        return n;
    }

    private void report(BotBrain b, LearnedMachine m) {
        String name = learned ? "'" + m.name() + "'" : "Machine check";
        if (fixed.isEmpty() && needsYou.isEmpty()) {
            if (!quiet) b.say(name + ": " + (production != null && production.startsWith("making")
                    ? "running fine, " + production + "." : production != null ? production + "." : "everything's running fine."));
            production = null;
            return;
        }
        if (production != null && production.startsWith("making")) fixed.add("checked it's " + production);
        production = null;
        StringBuilder sb = new StringBuilder(name).append(": ");
        if (!fixed.isEmpty()) sb.append("I ").append(String.join(", ", fixed)).append(". ");
        if (!needsYou.isEmpty()) sb.append("Needs you: ").append(String.join("; ", needsYou)).append(".");
        if (!needsYou.isEmpty() && !b.problemSpots().isEmpty()) sb.append(" I marked the problems with red sparks. Say \"show me\" and I'll take you to each one.");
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
