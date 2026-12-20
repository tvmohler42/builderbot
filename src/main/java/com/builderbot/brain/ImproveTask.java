package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Look a learned machine over and make it run better. Only additions that don't change your design
 * are done automatically; bigger changes are suggested. A backup is kept, so "undo" puts it back.
 */
public class ImproveTask extends Task {
    private final String name;
    private LearnedMachine before;
    private int phase = 0;
    private boolean waiting;
    private final List<BuildTask.Placement> additions = new ArrayList<>();
    private final List<BlockPos> newOutputs = new ArrayList<>();
    private final List<BlockPos> coldBurners = new ArrayList<>();
    private final List<String> done = new ArrayList<>();
    private final List<String> ideas = new ArrayList<>();

    public ImproveTask(String name) {
        this.name = name.toLowerCase();
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) ideas.add("I couldn't finish one change: " + b.lastFailure);
        }
        ServerLevel l = b.level();
        switch (phase) {
            case 0 -> {
                before = b.bot.getMachines().get(name);
                if (before == null) return fail(b, "I don't know a machine called " + name + ". Look at it and say \"learn " + name + "\" first");
                b.localOnly = true;
                int a = b.approach(before.center(), 4.0);
                if (a == BotBrain.MOVING) return Status.RUNNING;
                analyze(b, l);
                if (additions.isEmpty() && coldBurners.isEmpty()) {
                    report(b);
                    return Status.DONE;
                }
                b.bot.getPreviousMachines().put(name, before); // backup for "undo"
                phase = 1;
            }
            case 1 -> {
                phase = 2;
                if (!additions.isEmpty() && b.push(new BuildTask("upgrades for " + before.name(), additions, b))) waiting = true;
            }
            case 2 -> {
                phase = 3;
                if (!coldBurners.isEmpty() && b.count(Items.COAL) + b.count(Items.CHARCOAL) < coldBurners.size() * 4) {
                    if (b.push(new ObtainTask(Items.COAL, coldBurners.size() * 4))) waiting = true;
                }
            }
            case 3 -> {
                int fed = 0;
                for (BlockPos p : coldBurners) if (feed(b, l, p)) fed++;
                if (fed > 0) done.add("fed " + fed + " blaze burner(s)");
                else if (!coldBurners.isEmpty()) ideas.add("feed the blaze burner(s) at " + coldBurners.get(0).toShortString() + " (I couldn't)");
                // remember the improved machine, so upkeep keeps it this way
                LearnedMachine after = MachineDoctor.learn(b, before.name(), before.center(), before.radius());
                List<BlockPos> outs = new ArrayList<>(after.outputs());
                for (BlockPos o : newOutputs) if (!outs.contains(o)) outs.add(o);
                after = new LearnedMachine(after.name(), after.center(), after.radius(), after.minY(), after.blocks(), after.data(),
                        after.inputs(), outs, after.summary(), before.rate(), after.watched(), after.held());
                b.bot.getMachines().put(name, after);
                Blueprints.exportSchematic(after);
                report(b);
                return Status.DONE;
            }
            default -> { return Status.DONE; }
        }
        return Status.RUNNING;
    }

    private void analyze(BotBrain b, ServerLevel l) {
        Set<BlockPos> area = before.blocks().keySet();
        Set<BlockPos> taken = new LinkedHashSet<>(area);

        // 1. clogged millstones / crushers with nothing collecting underneath: add a hopper + chest
        for (BlockPos p : MachineDoctor.clogged(l, area)) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(l.getBlockState(p).getBlock());
            if (id == null) continue;
            String path = id.getPath();
            if (path.equals("millstone") || path.equals("crushing_wheel_controller")) {
                BlockPos hopper = p.below(), chest = p.below(2);
                if (free(l, hopper) && free(l, chest) && !taken.contains(hopper) && !taken.contains(chest)) {
                    additions.add(new BuildTask.Placement(hopper, Blocks.HOPPER.defaultBlockState()));
                    additions.add(new BuildTask.Placement(chest, Blocks.CHEST.defaultBlockState()));
                    newOutputs.add(chest);
                    if (!b.bot.getChests().contains(chest)) b.bot.getChests().add(chest.immutable());
                    taken.add(hopper);
                    taken.add(chest);
                    done.add("added a hopper and chest to catch the " + (path.equals("millstone") ? "millstone" : "crusher") + "'s output");
                } else {
                    ideas.add("the machine at " + p.toShortString() + " keeps backing up. Give its output somewhere to go");
                }
            } else if (path.equals("basin")) {
                ideas.add("the basin at " + p.toShortString() + " backs up. A funnel or chute on its side would carry the output away");
            } else if (path.equals("depot")) {
                ideas.add("the depot at " + p.toShortString() + " fills up. A Mechanical Arm or belt could take finished items off it");
            }
        }

        // 2. dark spots where mobs could spawn inside the machine: torches
        int r = before.radius();
        List<BlockPos> torches = new ArrayList<>();
        BlockPos c = before.center();
        for (BlockPos q : BlockPos.betweenClosed(c.offset(-r, -r, -r), c.offset(r, r, r))) {
            if (torches.size() >= 24) break;
            if (taken.contains(q) || !l.getBlockState(q).isAir() || !l.getBlockState(q.above()).isAir()) continue;
            BlockPos below = q.below();
            if (!taken.contains(below) && !WorldScan.isNatural(l.getBlockState(below))) continue; // only floors in/around the machine
            if (!Block.canSupportCenter(l, below, Direction.UP)) continue;
            if (l.getBrightness(LightLayer.BLOCK, q) > 0) continue;
            boolean nearOther = false;
            for (BlockPos t : torches) if (t.distManhattan(q) < 6) { nearOther = true; break; }
            if (nearOther) continue;
            torches.add(q.immutable());
        }
        for (BlockPos t : torches) {
            additions.add(new BuildTask.Placement(t, Blocks.TORCH.defaultBlockState()));
            taken.add(t);
        }
        if (!torches.isEmpty()) done.add("lit " + torches.size() + " dark spot(s) so mobs can't spawn in it");

        // 3. blaze burners gone cold
        for (BlockPos p : area) {
            BlockState st = l.getBlockState(p);
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
            if (id != null && id.toString().equals("create:blaze_burner")
                    && MachineDoctor.problems(l, List.of(p)).stream().anyMatch(s -> s.contains("Blaze"))) {
                coldBurners.add(p);
            }
        }

        // 4. power: is it overstressed, or could it run faster?
        for (BlockPos p : area) {
            BlockEntity be = l.getBlockEntity(p);
            if (be == null) continue;
            Object net = Machines.call(be, "getOrCreateNetwork");
            if (net == null) continue;
            Object stress = Machines.call(net, "calculateStress");
            Object cap = Machines.call(net, "calculateCapacity");
            Object speed = Machines.call(be, "getSpeed");
            if (!(stress instanceof Float s) || !(cap instanceof Float k)) continue;
            if (s > k) {
                ideas.add("it needs " + Math.round(s) + " stress units but only has " + Math.round(k)
                        + ". Add about " + Math.round(s - k) + " SU of power (more water wheels or a steam engine) or slow it down");
            } else if (speed instanceof Float f && Math.abs(f) > 0 && Math.abs(f) < 64 && k - s >= s) {
                ideas.add("it's spinning at " + Math.round(Math.abs(f)) + " RPM and has spare power. Doubling the speed with a large-to-small cog step would make it about twice as fast");
            }
            break; // one network report is enough
        }

        // 5. inputs empty right now
        for (var e : before.inputs().entrySet()) {
            IItemHandler h = WorldScan.handler(l, e.getKey(), null);
            if (h != null && !Storage.hasItems(h)) {
                ideas.add("the input chest at " + e.getKey().toShortString() + " is empty. Turn on /bot autocare so I keep it filled");
                break;
            }
        }
    }

    private static boolean free(ServerLevel l, BlockPos p) {
        BlockState st = l.getBlockState(p);
        return st.isAir() || st.canBeReplaced();
    }

    /** Feed a blaze burner coal (through Create's own fuel method, if this version has it). */
    private static boolean feed(BotBrain b, ServerLevel l, BlockPos p) {
        BlockEntity be = l.getBlockEntity(p);
        if (be == null) return false;
        for (var fuel : List.of(Items.COAL, Items.CHARCOAL)) {
            if (b.count(fuel) == 0) continue;
            try {
                Method m = findMethod(be.getClass(), "tryUpdateFuel", ItemStack.class, boolean.class, boolean.class);
                if (m == null) return false;
                m.setAccessible(true);
                if (Boolean.TRUE.equals(m.invoke(be, new ItemStack(fuel), false, false))) {
                    b.remove(fuel, 1);
                    return true;
                }
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    private static Method findMethod(Class<?> c, String name, Class<?>... args) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                return k.getDeclaredMethod(name, args);
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private void report(BotBrain b) {
        String n = "'" + (before != null ? before.name() : name) + "'";
        if (done.isEmpty() && ideas.isEmpty()) {
            b.say(n + " already looks well built. I couldn't find anything to improve.");
            return;
        }
        if (!done.isEmpty()) b.say(n + ": I " + String.join(", ", done) + ". (Say \"undo " + name + "\" to put it back.)");
        if (!ideas.isEmpty()) b.say("Ideas for " + n + " that change your design, so I left them to you: " + String.join("; ", ideas) + ".");
    }

    @Override
    public void onRemoved(BotBrain b) {
        b.localOnly = false;
    }

    @Override
    public String describe() {
        return "Improve '" + name + "'";
    }
}
