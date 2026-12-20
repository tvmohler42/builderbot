package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Run one recipe N times: get the ingredients, then craft / smelt / use a Create machine. */
public class CraftTask extends Task {
    private final Planner.Option opt;
    private final int batches;
    private final List<Item> chosen = new ArrayList<>();          // item used for each ingredient slot
    private final Map<Item, Integer> perBatch = new LinkedHashMap<>();

    private int phase = 0; // 0 = gather ingredients, 1 = do the work
    private int done = 0;
    private int timer = 0;
    private Item fuelItem;

    // portable workshop state (no machine nearby, or the recipe needs liquids)
    private Boolean portable;
    private final Map<Item, Integer> fluidBank = new java.util.HashMap<>(); // mB left in opened buckets
    private int cakeLeft;

    // machine state
    private Machines.Station station;
    private int loaded, baseline, expected, idle;

    public CraftTask(Planner.Option opt, int batches, BotBrain b) {
        this.opt = opt;
        this.batches = batches;
        for (Ingredient ing : opt.inputs()) {
            Item it = Planner.pickItem(b, ing);
            chosen.add(it);
            perBatch.merge(it, 1, Integer::sum);
        }
    }

    @Override
    public Status tick(BotBrain b) {
        if (phase == 0) return gather(b);
        return switch (opt.kind()) {
            case CRAFT, STONECUT, HAND -> handCraft(b);
            case SMELT -> smelt(b);
            case MACHINE -> machine(b);
        };
    }

    // ------------------------------------------------------------------ ingredients

    private Status gather(BotBrain b) {
        Boolean ok = takeChildResult();
        if (ok != null && !ok) return fail(b, b.lastFailure);

        int remaining = batches - done;
        for (Map.Entry<Item, Integer> e : perBatch.entrySet()) {
            if (e.getKey() == Items.AIR) return fail(b, "a recipe for " + resultName() + " has an ingredient I can't identify");
            int needTotal = e.getValue() * remaining;
            if (b.count(e.getKey()) < needTotal) {
                if (!b.push(new ObtainTask(e.getKey(), needTotal))) return fail(b, b.lastFailure);
                return Status.RUNNING;
            }
        }

        if (opt.kind() == Planner.Kind.MACHINE && portable == null) {
            portable = !opt.fluids().isEmpty() || Machines.find(b, opt) == null;
            if (portable && Portable.tools(opt) == null) return fail(b, "I can't do " + opt.type().replace("create:", "") + " without a machine");
            if (portable) b.say("No " + opt.type().replace("create:", "") + " machine handy, so I'll use my own to make " + resultName() + ".");
        }
        if (Boolean.TRUE.equals(portable)) {
            for (Item t : Portable.tools(opt)) { // the machines the bot carries
                int need = Portable.toolCount(t);
                if (b.count(t) < need) {
                    if (!b.push(new ObtainTask(t, need))) return fail(b, b.lastFailure);
                    return Status.RUNNING;
                }
            }
            for (Planner.FluidNeed f : opt.fluids()) { // liquids, in buckets
                int needMb = f.mb() * remaining - fluidBank.getOrDefault(f.bucket(), 0);
                int buckets = Math.max(0, (needMb + 999) / 1000);
                if (b.count(f.bucket()) < buckets) {
                    if (!b.push(new ObtainTask(f.bucket(), buckets))) return fail(b, b.lastFailure);
                    return Status.RUNNING;
                }
            }
            if (Portable.heat(opt).equals("SUPERHEATED")) {
                Item cake = Portable.item("create:blaze_cake");
                int cakes = Math.max(0, (remaining - cakeLeft + 7) / 8);
                if (b.count(cake) < cakes) {
                    if (!b.push(new ObtainTask(cake, cakes))) return fail(b, b.lastFailure);
                    return Status.RUNNING;
                }
            }
        }

        int fuelPer = opt.kind() == Planner.Kind.SMELT ? 200
                : Boolean.TRUE.equals(portable) && Portable.heat(opt).equals("HEATED") ? 100 : 0;
        if (fuelPer > 0) {
            burnFuel(b, fuelPer * remaining);
            int needBurn = fuelPer * remaining - b.fuelBank;
            if (needBurn > 0) {
                Set<Item> exclude = new HashSet<>(perBatch.keySet());
                exclude.add(opt.result().getItem());
                fuelItem = Planner.chooseFuel(b, exclude);
                if (fuelItem == null) return fail(b, "I have no fuel to smelt " + resultName() + ". Give me some coal.");
                int units = (needBurn + Planner.burnTime(fuelItem) - 1) / Planner.burnTime(fuelItem);
                if (!b.push(new ObtainTask(fuelItem, b.count(fuelItem) + units))) return fail(b, b.lastFailure);
                return Status.RUNNING;
            }
        }
        phase = 1;
        timer = 0;
        return Status.RUNNING;
    }

    private boolean hasInputs(BotBrain b, int n) {
        for (Map.Entry<Item, Integer> e : perBatch.entrySet()) {
            if (b.count(e.getKey()) < e.getValue() * n) return false;
        }
        return true;
    }

    private void consumeInputs(BotBrain b) {
        for (Item it : chosen) {
            ItemStack proto = new ItemStack(it);
            b.remove(it, 1);
            if (proto.hasCraftingRemainingItem()) b.add(proto.getCraftingRemainingItem()); // e.g. empty buckets
        }
    }

    // ------------------------------------------------------------------ by hand

    private Status handCraft(BotBrain b) {
        if (opt.type().equals("create:mechanical_crafting")) {
            BlockPos crafter = b.scan().nearestMachine("create:mechanical_crafter", b.bot.blockPosition());
            if (crafter == null || !Machines.mayUse(b, crafter)) { // none handy: use its own crafters
                Item own = Portable.item("create:mechanical_crafter");
                int n = Math.min(25, opt.inputs().size());
                if (own == Items.AIR) return fail(b, "I need Mechanical Crafters to make " + resultName());
                if (b.count(own) < n) {
                    if (!b.push(new ObtainTask(own, n))) return fail(b, b.lastFailure);
                    phase = 0;
                    return Status.RUNNING;
                }
                crafter = null;
            }
            int a = crafter == null ? BotBrain.ARRIVED : b.approach(crafter, 4.0);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            if (a == BotBrain.FAILED) return fail(b, "I can't reach the Mechanical Crafters");
        }
        if (++timer < BotConfig.CRAFT_TICKS.get()) return Status.RUNNING;
        timer = 0;
        if (!hasInputs(b, 1)) { phase = 0; return Status.RUNNING; }
        consumeInputs(b);
        b.add(opt.result().copy());
        b.bot.swing(InteractionHand.MAIN_HAND);
        if (done == 0 || done % 8 == 0) {
            b.level().playSound(null, b.bot.blockPosition(), SoundEvents.VILLAGER_WORK_TOOLSMITH, SoundSource.NEUTRAL, 0.5F, 1.2F);
        }
        return ++done >= batches ? Status.DONE : Status.RUNNING;
    }

    // ------------------------------------------------------------------ built-in furnace

    /** Feed fuel into the built-in furnace until it holds at least {@code targetBank} burn ticks. */
    private void burnFuel(BotBrain b, int targetBank) {
        Set<Item> allowed = new HashSet<>(Set.of(Items.COAL, Items.CHARCOAL, Items.COAL_BLOCK));
        if (fuelItem != null) allowed.add(fuelItem);
        allowed.removeAll(perBatch.keySet()); // never burn the thing we're smelting
        for (Item f : allowed) {
            int bt = Planner.burnTime(f);
            while (bt > 0 && b.fuelBank < targetBank && b.count(f) > 0) {
                b.remove(f, 1);
                b.fuelBank += bt;
            }
        }
    }

    private Status smelt(BotBrain b) {
        if (++timer < BotConfig.SMELT_TICKS.get()) return Status.RUNNING;
        timer = 0;
        if (b.fuelBank < 200) {
            burnFuel(b, 200);
            if (b.fuelBank < 200) { phase = 0; return Status.RUNNING; }
        }
        if (!hasInputs(b, 1)) { phase = 0; return Status.RUNNING; }
        consumeInputs(b);
        b.fuelBank -= 200;
        b.add(opt.result().copy());
        if (done % 4 == 0) {
            b.level().playSound(null, b.bot.blockPosition(), SoundEvents.FURNACE_FIRE_CRACKLE, SoundSource.NEUTRAL, 0.6F, 1.0F);
        }
        return ++done >= batches ? Status.DONE : Status.RUNNING;
    }

    // ------------------------------------------------------------------ Create machines

    private Status machine(BotBrain b) {
        if (Boolean.TRUE.equals(portable)) return portableRun(b);
        if (station == null) {
            station = Machines.find(b, opt);
            if (station == null) return fail(b, "there's no working Create machine nearby for " + opt.type().replace("create:", ""));
        }
        int a = b.approach(station.insert(), 3.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) return fail(b, "I can't reach the machine at " + station.machine().toShortString());

        if (!Machines.isSpinning(b.level(), station.machine())) {
            return fail(b, "the machine at " + station.machine().toShortString() + " isn't spinning. Give it rotational power.");
        }
        IItemHandler h = WorldScan.handler(b.level(), station.insert(), Direction.UP);
        if (h == null) { b.scan().forget(station.machine()); return fail(b, "the machine at " + station.machine().toShortString() + " is gone"); }

        Item result = opt.result().getItem();

        if (loaded == 0) {
            int n = Math.min(16, batches - done);
            if (!hasInputs(b, n)) { phase = 0; return Status.RUNNING; }
            baseline = b.count(result);
            for (int i = 0; i < n; i++) {
                boolean full = false;
                for (Item it : chosen) {
                    if (b.remove(it, 1) == 0) { full = true; break; }
                    ItemStack left = ItemHandlerHelper.insertItemStacked(h, new ItemStack(it), false);
                    if (!left.isEmpty()) { b.add(left); full = true; break; }
                }
                if (full) break;
                loaded++;
            }
            if (loaded == 0) {
                Machines.recoverInputs(h, opt.inputs(), b);
                idle += 20;
                if (idle > BotConfig.MACHINE_TIMEOUT.get()) return fail(b, "the machine at " + station.machine().toShortString() + " won't take my items");
                return Status.RUNNING;
            }
            expected = loaded * opt.yield();
            idle = 0;
            b.showInHand(new ItemStack(chosen.get(0)));
            b.bot.swing(InteractionHand.MAIN_HAND);
            return Status.RUNNING;
        }

        if (b.bot.tickCount % 5 != 0) return Status.RUNNING;
        int before = b.count(result);
        Machines.collectOutputs(h, opt.inputs(), b);
        b.pickUpItems(new AABB(station.insert()).inflate(3), opt.inputs()); // crushers & saws drop their output
        int now = b.count(result);
        idle = now > before ? 0 : idle + 5;

        boolean finished = now - baseline >= expected
                || (!Machines.hasInputs(h, opt.inputs()) && idle > 100); // chance-based outputs
        if (finished) {
            Machines.recoverInputs(h, opt.inputs(), b);
            done += loaded;
            loaded = 0;
            return done >= batches ? Status.DONE : Status.RUNNING;
        }
        if (idle > BotConfig.MACHINE_TIMEOUT.get()) {
            Machines.recoverInputs(h, opt.inputs(), b);
            loaded = 0;
            return fail(b, "the machine at " + station.machine().toShortString()
                    + " didn't make anything. Check it has power (and heat, for heated mixing).");
        }
        return Status.RUNNING;
    }

    /** The bot's own machines: one batch every 1.5 seconds, using up buckets, fuel and blaze cakes as it goes. */
    private Status portableRun(BotBrain b) {
        if (++timer < 30) return Status.RUNNING;
        timer = 0;
        if (!hasInputs(b, 1)) { phase = 0; return Status.RUNNING; }
        for (Planner.FluidNeed f : opt.fluids()) {
            int bank = fluidBank.getOrDefault(f.bucket(), 0);
            while (bank < f.mb()) {
                if (b.count(f.bucket()) == 0) { fluidBank.put(f.bucket(), bank); phase = 0; return Status.RUNNING; }
                b.remove(f.bucket(), 1);
                b.add(new ItemStack(Items.BUCKET));
                bank += 1000;
            }
            fluidBank.put(f.bucket(), bank);
        }
        String heat = Portable.heat(opt);
        if (heat.equals("HEATED")) {
            if (b.fuelBank < 100) burnFuel(b, 100);
            if (b.fuelBank < 100) { phase = 0; return Status.RUNNING; }
        } else if (heat.equals("SUPERHEATED") && cakeLeft == 0) {
            Item cake = Portable.item("create:blaze_cake");
            if (b.count(cake) == 0) { phase = 0; return Status.RUNNING; }
            b.remove(cake, 1);
            cakeLeft = 8;
        }
        // everything's here: use it up
        for (Planner.FluidNeed f : opt.fluids()) fluidBank.merge(f.bucket(), -f.mb(), Integer::sum);
        if (heat.equals("HEATED")) b.fuelBank -= 100;
        if (heat.equals("SUPERHEATED")) cakeLeft--;
        consumeInputs(b);
        for (ItemStack out : Portable.roll(opt)) b.add(out);
        b.bot.swing(InteractionHand.MAIN_HAND);
        if (done % 4 == 0) {
            b.level().playSound(null, b.bot.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.3F, 1.6F);
        }
        return ++done >= batches ? Status.DONE : Status.RUNNING;
    }

    private String resultName() {
        return opt.result().getHoverName().getString();
    }

    @Override
    public String describe() {
        String how = switch (opt.kind()) {
            case CRAFT -> "Craft";
            case STONECUT -> "Stonecut";
            case SMELT -> "Smelt";
            case MACHINE -> "Create " + opt.type().replace("create:", "");
            case HAND -> "Assemble";
        };
        return how + " " + resultName() + " (" + done + "/" + batches + ")";
    }
}
