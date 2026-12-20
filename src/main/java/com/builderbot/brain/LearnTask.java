package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Learn a machine: walk around it, work out what it's made of (following every connected part),
 * then watch it run for 30 seconds to see what it makes and how fast. That's what "running fine"
 * means for it from then on.
 */
public class LearnTask extends Task {
    private static final int WATCH_TICKS = 600; // 30 seconds

    private final String name;
    private final BlockPos center;
    private final int radius;
    private List<BlockPos> viewpoints;
    private int idx;

    private LearnedMachine learned;
    private Map<BlockPos, Map<Item, Integer>> before;
    private int watchTicks;

    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> blueprint; // from a schematic, or null

    public LearnTask(String name, BlockPos center, int radius) {
        this(name, center, radius, null);
    }

    /** Learn with a schematic as the perfect version: rebuilds and repairs follow the schematic. */
    public LearnTask(String name, BlockPos center, int radius, Map<BlockPos, net.minecraft.world.level.block.state.BlockState> blueprint) {
        this.name = name;
        this.center = center.immutable();
        this.radius = radius;
        this.blueprint = blueprint;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (viewpoints == null) {
            int r = Math.max(2, radius - 1);
            viewpoints = List.of(center, center.offset(r, 0, 0), center.offset(0, 0, r), center.offset(-r, 0, 0), center.offset(0, 0, -r));
            b.say("Let me take a look at that machine...");
        }
        if (idx < viewpoints.size()) {
            int a = b.approach(viewpoints.get(idx), idx == 0 ? 4.0 : 3.0);
            if (a != BotBrain.MOVING) idx++;
            return Status.RUNNING;
        }

        if (learned == null) { // look it over, then start watching
            learned = MachineDoctor.learn(b, name, center, radius);
            if (blueprint != null) {
                Map<BlockPos, net.minecraft.nbt.CompoundTag> data = new LinkedHashMap<>();
                learned.data().forEach((p, d) -> { if (blueprint.containsKey(p)) data.put(p, d); });
                int minY = blueprint.keySet().stream().mapToInt(BlockPos::getY).min().orElse(center.getY());
                learned = new LearnedMachine(name, learned.center(), Math.max(learned.radius(), radius), minY,
                        new LinkedHashMap<>(blueprint), data, learned.inputs(), learned.outputs(),
                        learned.summary() + " I'll keep it exactly like its schematic.", learned.rate(), learned.watched(), learned.held());
            }
            before = MachineDoctor.contents(b.level(), learned.watched());
            b.say("It has " + learned.blocks().size() + " parts. Now I'll watch it run for 30 seconds to see what it makes...");
            return Status.RUNNING;
        }
        if (++watchTicks < WATCH_TICKS) {
            if (watchTicks % 100 == 0) b.bot.getLookControl().setLookAt(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5);
            return Status.RUNNING;
        }

        // what came out (containers that gained items) and what went in (containers that lost items)
        Map<BlockPos, Map<Item, Integer>> after = MachineDoctor.contents(b.level(), learned.watched());
        Map<Item, Integer> made = new LinkedHashMap<>(), used = new LinkedHashMap<>();
        after.forEach((p, now) -> {
            Map<Item, Integer> was = before.getOrDefault(p, Map.of());
            now.forEach((it, n) -> { int d = n - was.getOrDefault(it, 0); if (d > 0) made.merge(it, d, Integer::sum); });
            was.forEach((it, n) -> { int d = n - now.getOrDefault(it, 0); if (d > 0) used.merge(it, d, Integer::sum); });
        });
        int total = made.values().stream().mapToInt(Integer::intValue).sum();
        int perMinute = total * 1200 / WATCH_TICKS; // may be replaced by the rate of what it's for

        java.util.Set<Item> goal = MachineDoctor.goalItems(name);
        String watch;
        if (!goal.isEmpty()) { // the name says what it's for: judge it on that
            int goalMade = made.entrySet().stream().filter(e -> goal.contains(e.getKey())).mapToInt(Map.Entry::getValue).sum();
            int goalPerMin = goalMade * 1200 / WATCH_TICKS;
            if (goalMade > 0) {
                watch = "It's a " + MachineDoctor.goalName(goal) + " machine, and it works: it made " + goalMade + " "
                        + MachineDoctor.goalName(goal) + " while I watched (about " + goalPerMin + " a minute)."
                        + (total > goalMade ? " It also made " + list(made) + "." : "");
                perMinute = goalPerMin;
            } else {
                List<String> why = MachineDoctor.diagnose(b.level(), learned, b);
                watch = "It's supposed to make " + MachineDoctor.goalName(goal) + ", but in 30 seconds it made none"
                        + (total > 0 ? " (it made " + list(made) + " instead)" : "") + ". "
                        + (why.isEmpty() ? "I couldn't see anything broken: maybe it sends the " + MachineDoctor.goalName(goal)
                        + " somewhere outside the machine, it's waiting on input, or it's just slow."
                        : "Here's why: " + String.join("; ", why) + ".");
                perMinute = 0;
            }
        } else if (total > 0) {
            watch = "While I watched, it made " + list(made) + " (about " + perMinute + " items a minute)"
                    + (used.isEmpty() ? "" : " and used " + list(used)) + ". That's what I'll expect from now on.";
        } else {
            List<String> why = MachineDoctor.diagnose(b.level(), learned, b);
            watch = "In 30 seconds it didn't make anything I could see"
                    + (why.isEmpty() ? " (maybe it sends its output somewhere outside the machine, or it's waiting on input)."
                    : ". Here's what looks wrong: " + String.join("; ", why) + ".");
        }

        if (!b.problemSpots().isEmpty() && (perMinute == 0 || total == 0)) watch += " I marked the problems with red sparks. Say \"show me\" and I'll walk you to each one.";
        learned = learned.withWatch(perMinute, learned.summary() + " " + watch);
        b.bot.getMachines().put(name.toLowerCase(), learned);
        b.say("Got it! '" + name + "': " + learned.summary());
        java.nio.file.Path file = Blueprints.exportSchematic(learned);
        if (file != null) b.say("I saved it as the schematic " + file.getFileName() + ". Say \"copy " + name + "\" to build another one.");
        net.minecraft.server.level.ServerPlayer boss = b.boss();
        if (boss != null) com.builderbot.ai.AiBrain.explainMachine(b.bot, boss, name);
        b.say("Say \"maintain\" and I'll check it's still making things and fix what I can. /bot autocare <minutes> does it automatically.");
        return Status.DONE;
    }

    private static String list(Map<Item, Integer> m) {
        return m.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(4)
                .map(e -> e.getValue() + " " + BotBrain.name(e.getKey())).collect(Collectors.joining(", "))
                + (m.size() > 4 ? " and more" : "");
    }

    @Override
    public String describe() {
        return learned == null ? "Learn machine '" + name + "'" : "Watch '" + name + "' run (" + (watchTicks / 20) + "/30s)";
    }
}
