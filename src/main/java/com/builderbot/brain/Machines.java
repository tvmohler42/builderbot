package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Talks to Create machines without needing Create's code at compile time: it finds the
 * machine blocks by name, feeds them through Forge's item-handler system (the same way a
 * funnel or hopper would), and collects what comes out.
 *
 * Supported setups (standard Create builds):
 *   pressing   - Mechanical Press with a Depot 2 blocks below it
 *   compacting - Mechanical Press with a Basin 2 blocks below it
 *   mixing     - Mechanical Mixer with a Basin 2 blocks below it (+ Blaze Burner under the basin if heat is needed)
 *   milling    - Millstone
 *   crushing   - Crushing Wheels (fed through the controller between them)
 *   cutting    - Mechanical Saw facing up
 */
public final class Machines {

    /** {@code machine} is the powered block, {@code insert} is where items go in. */
    public record Station(BlockPos machine, BlockPos insert) {}

    @Nullable
    public static Station find(BotBrain b, Planner.Option o) {
        WorldScan s = b.scan();
        ServerLevel l = b.level();
        List<Station> found = new ArrayList<>();
        switch (o.type()) {
            case "create:pressing" -> {
                for (BlockPos p : s.machines("create:mechanical_press")) {
                    BlockPos in = p.below(2);
                    if (WorldScan.isBlock(l, in, "create:depot")) found.add(new Station(p, in));
                }
            }
            case "create:compacting" -> {
                for (BlockPos p : s.machines("create:mechanical_press")) {
                    BlockPos in = p.below(2);
                    if (WorldScan.isBlock(l, in, "create:basin") && heatOk(l, o, in)) found.add(new Station(p, in));
                }
            }
            case "create:mixing" -> {
                for (BlockPos p : s.machines("create:mechanical_mixer")) {
                    BlockPos in = p.below(2);
                    if (WorldScan.isBlock(l, in, "create:basin") && heatOk(l, o, in)) found.add(new Station(p, in));
                }
            }
            case "create:milling" -> s.machines("create:millstone").forEach(p -> found.add(new Station(p, p)));
            case "create:crushing" -> s.machines("create:crushing_wheel_controller").forEach(p -> found.add(new Station(p, p)));
            case "create:cutting" -> s.machines("create:mechanical_saw").forEach(p -> found.add(new Station(p, p)));
            default -> { }
        }
        BlockPos from = b.bot.blockPosition();
        return found.stream()
                .filter(st -> mayUse(b, st.machine()))
                .filter(st -> WorldScan.handler(l, st.insert(), Direction.UP) != null)
                .min(Comparator.comparingDouble(st -> st.machine().distSqr(from)))
                .orElse(null);
    }

    /** Only machines near the bot's home, or part of a machine you taught it: never other players' machines. */
    static boolean mayUse(BotBrain b, BlockPos machine) {
        if (b.level().dimension() == b.bot.getHomeDim() && machine.distSqr(b.bot.getHome()) <= 24 * 24) return true;
        for (LearnedMachine m : b.bot.getMachines().values()) if (m.blocks().containsKey(machine)) return true;
        return false;
    }

    /** Recipes that need heat only work with a Blaze Burner under the basin. */
    private static boolean heatOk(ServerLevel l, Planner.Option o, BlockPos basin) {
        Object heat = call(o.recipe(), "getRequiredHeat");
        if (heat == null || heat.toString().equals("NONE")) return true;
        return WorldScan.isBlock(l, basin.below(), "create:blaze_burner");
    }

    /** True if the machine is turning (or if we can't tell). */
    public static boolean isSpinning(ServerLevel l, BlockPos pos) {
        BlockEntity be = l.getBlockEntity(pos);
        if (be == null) return false;
        Object speed = call(be, "getSpeed");
        return !(speed instanceof Float f) || f != 0.0F;
    }

    @Nullable
    static Object call(Object target, String method) {
        try {
            Method m = target.getClass().getMethod(method);
            return m.invoke(target);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean matchesAny(List<Ingredient> ings, ItemStack s) {
        for (Ingredient i : ings) if (i.test(s)) return true;
        return false;
    }

    /** Pull finished products (anything that isn't an input) out of the machine. */
    public static void collectOutputs(IItemHandler h, List<Ingredient> inputs, BotBrain b) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (s.isEmpty() || matchesAny(inputs, s)) continue;
            b.add(h.extractItem(i, s.getCount(), false));
        }
    }

    /** Take back unprocessed inputs so nothing gets lost. */
    public static void recoverInputs(IItemHandler h, List<Ingredient> inputs, BotBrain b) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (s.isEmpty() || !matchesAny(inputs, s)) continue;
            b.add(h.extractItem(i, s.getCount(), false));
        }
    }

    public static boolean hasInputs(IItemHandler h, List<Ingredient> inputs) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (!s.isEmpty() && matchesAny(inputs, s)) return true;
        }
        return false;
    }

    private Machines() {}
}
