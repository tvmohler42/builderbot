package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Looks machines over: works out what a contraption is made of and how it runs (learn),
 * and finds problems (stopped machines, overstressed networks, unfueled blaze burners,
 * backed-up outputs).
 */
public final class MachineDoctor {
    /** Create machine block -> the recipe types it runs. */
    static final Map<String, List<String>> MACHINE_TYPES = Map.of(
            "mechanical_press", List.of("create:pressing", "create:compacting"),
            "mechanical_mixer", List.of("create:mixing"),
            "millstone", List.of("create:milling"),
            "crushing_wheel", List.of("create:crushing"),
            "mechanical_saw", List.of("create:cutting"),
            "deployer", List.of("create:deploying"),
            "encased_fan", List.of("create:splashing", "create:haunting"),
            "mechanical_crafter", List.of("create:mechanical_crafting"));
    static final Set<String> MOVING_PARTS = Set.of("mechanical_drill", "mechanical_harvester", "mechanical_plough",
            "mechanical_pump", "mechanical_arm", "mechanical_bearing", "spout", "item_drain");
    static final Set<String> POWER = Set.of("water_wheel", "large_water_wheel", "windmill_bearing", "steam_engine",
            "creative_motor", "hand_crank", "powered_shaft");
    static final Set<String> MACHINE_HANDLERS = Set.of("create:basin", "create:depot", "create:millstone", "create:crushing_wheel_controller");
    static final List<String> ALL_PROCESSING = List.of("create:pressing", "create:compacting", "create:mixing", "create:milling",
            "create:crushing", "create:cutting", "create:deploying");

    // ------------------------------------------------------------------ learning

    public static LearnedMachine learn(BotBrain b, String name, BlockPos center, int r) {
        ServerLevel l = b.level();
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        Map<BlockPos, CompoundTag> data = new LinkedHashMap<>();
        List<BlockPos> containers = new ArrayList<>();
        Map<String, Integer> machineCounts = new LinkedHashMap<>();
        Set<String> types = new LinkedHashSet<>();
        Set<String> power = new LinkedHashSet<>();
        Float rpm = null;

        Map<BlockPos, Item> held = new LinkedHashMap<>();
        List<BlockPos> watched = new ArrayList<>();
        int extent = 0;
        for (BlockPos p : machineArea(l, center, r)) {
            BlockState st = l.getBlockState(p);
            extent = Math.max(extent, Math.max(Math.abs(p.getX() - center.getX()), Math.max(Math.abs(p.getY() - center.getY()), Math.abs(p.getZ() - center.getZ()))));
            blocks.put(p, st);
            CompoundTag d = Blueprints.capture(l, p);
            if (d != null) data.put(p, d);
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
            if (id == null) continue;
            String path = id.getPath();
            if (id.getNamespace().equals("create")) {
                if (MACHINE_TYPES.containsKey(path)) {
                    types.addAll(MACHINE_TYPES.get(path));
                    machineCounts.merge(st.getBlock().getName().getString(), 1, Integer::sum);
                    if (rpm == null && l.getBlockEntity(p) != null && Machines.call(l.getBlockEntity(p), "getSpeed") instanceof Float f) rpm = Math.abs(f);
                }
                if (POWER.contains(path)) power.add(st.getBlock().getName().getString());
                if (path.equals("deployer")) { // remember what each deployer holds, so it can be put back
                    IItemHandler h = WorldScan.handler(l, p, null);
                    if (h != null && h.getSlots() > 0 && !h.getStackInSlot(0).isEmpty()) held.put(p, h.getStackInSlot(0).getItem());
                }
            }
            if (st.hasBlockEntity() && isContainer(l.getBlockEntity(p), id)) { containers.add(p); watched.add(p); }
        }

        List<Ingredient> ins = Planner.inputsFor(l, types);
        Set<Item> outs = Planner.resultsFor(l, types);
        Map<BlockPos, Set<Item>> inputs = new LinkedHashMap<>();
        List<BlockPos> outputs = new ArrayList<>();
        List<BlockPos> unknown = new ArrayList<>();
        java.util.Set<BlockPos> allowed = Storage.allowed(b.bot);
        int notApproved = 0;
        for (BlockPos c : containers) {
            if (!Storage.isAllowed(l, c, allowed)) { notApproved++; continue; } // never someone else's chest
            IItemHandler h = WorldScan.handler(l, c, null);
            if (h == null) continue;
            Set<Item> inItems = new LinkedHashSet<>();
            boolean isOut = false;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (s.isEmpty()) continue;
                if (!types.isEmpty() && Machines.matchesAny(ins, s)) inItems.add(s.getItem());
                else if (outs.contains(s.getItem()) || types.isEmpty()) isOut = true;
            }
            if (!inItems.isEmpty()) inputs.put(c, inItems);
            else if (isOut) outputs.add(c);
            else unknown.add(c);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(machineCounts.isEmpty() ? "No Create processing machines" : machineCounts.entrySet().stream()
                .map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", ")));
        if (!types.isEmpty()) sb.append(" (").append(types.stream().map(t -> t.replace("create:", "")).collect(Collectors.joining(", "))).append(")");
        if (!power.isEmpty()) sb.append(", powered by ").append(String.join(" + ", power));
        if (rpm != null) sb.append(" at ").append(Math.round(rpm)).append(" RPM");
        sb.append(". ");
        if (!inputs.isEmpty()) {
            sb.append("Inputs: ").append(inputs.entrySet().stream().map(e -> "chest at " + e.getKey().toShortString() + " ("
                    + e.getValue().stream().map(BotBrain::name).collect(Collectors.joining(", ")) + ")").collect(Collectors.joining("; "))).append(". ");
        }
        if (!outputs.isEmpty()) sb.append("Outputs: ").append(outputs.size()).append(" container(s). ");
        if (!unknown.isEmpty()) sb.append(unknown.size()).append(" empty container(s) I couldn't place yet. ");
        if (notApproved > 0) sb.append("I can see ").append(notApproved).append(" chest(s) in it but you haven't approved them, so I'll only watch them, not refill or empty them (stand in the middle and say \"use the chests around me\"). ");
        sb.append("Remembering ").append(blocks.size()).append(" blocks");
        if (!data.isEmpty()) sb.append(" and the settings of ").append(data.size());
        sb.append(".");
        int minY = blocks.keySet().stream().mapToInt(BlockPos::getY).min().orElse(center.getY());
        return new LearnedMachine(name, center.immutable(), Math.max(r, extent + 1), minY, blocks, data, inputs, outputs,
                sb.toString(), -1, watched, held);
    }

    /**
     * The whole machine: every built block connected to where you pointed (up to 48 blocks away), plus anything
     * built within {@code r} of it, so parts that don't touch (separate shafts, a chest across a gap) still count.
     */
    private static Set<BlockPos> machineArea(ServerLevel l, BlockPos center, int r) {
        Set<BlockPos> area = new LinkedHashSet<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-2, -2, -2), center.offset(2, 2, 2))) {
            if (partOfMachine(l, q, l.getBlockState(q)) && area.add(q.immutable())) queue.add(q.immutable());
        }
        while (!queue.isEmpty() && area.size() < 8000) {
            BlockPos p = queue.poll();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos n = p.relative(d);
                if (area.contains(n) || n.distManhattan(center) > 96 || Math.abs(n.getX() - center.getX()) > 48
                        || Math.abs(n.getY() - center.getY()) > 48 || Math.abs(n.getZ() - center.getZ()) > 48) continue;
                if (partOfMachine(l, n, l.getBlockState(n))) { area.add(n); queue.add(n); }
            }
        }
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r))) {
            if (!area.contains(q) && partOfMachine(l, q, l.getBlockState(q))) area.add(q.immutable());
        }
        return area;
    }

    /** How many items are in each of these containers right now. */
    public static int totalItems(ServerLevel l, java.util.Collection<BlockPos> containers) {
        int n = 0;
        for (BlockPos p : containers) {
            IItemHandler h = WorldScan.handler(l, p, null);
            if (h == null) continue;
            for (int i = 0; i < h.getSlots(); i++) n += h.getStackInSlot(i).getCount();
        }
        return n;
    }

    public static Map<BlockPos, Map<Item, Integer>> contents(ServerLevel l, java.util.Collection<BlockPos> containers) {
        Map<BlockPos, Map<Item, Integer>> out = new LinkedHashMap<>();
        for (BlockPos p : containers) {
            IItemHandler h = WorldScan.handler(l, p, null);
            if (h == null) continue;
            Map<Item, Integer> m = new LinkedHashMap<>();
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty()) m.merge(s.getItem(), s.getCount(), Integer::sum);
            }
            out.put(p, m);
        }
        return out;
    }

    /**
     * Why a machine might not be producing: full outputs, empty deployers, missing water/fire/lava,
     * plus the spinning/stress/fuel problems.
     */
    /** Problems found during a diagnosis, by the block they're about, so the bot can mark them in the world. */
    private static Map<BlockPos, String> spots;

    private static void spot(BlockPos p, String text) {
        if (spots != null && p != null) spots.putIfAbsent(p.immutable(), text);
    }

    /** Diagnose and mark every problem spot in the world for the bot's owner (red sparks; "show me" walks there). */
    public static List<String> diagnose(ServerLevel l, LearnedMachine m, BotBrain markFor) {
        spots = new LinkedHashMap<>();
        try {
            List<String> why = diagnose(l, m);
            if (markFor != null && !spots.isEmpty()) markFor.markProblems(spots);
            return why;
        } finally {
            spots = null;
        }
    }

    public static List<String> diagnose(ServerLevel l, LearnedMachine m) {
        List<String> why = new ArrayList<>();
        for (BlockPos p : m.watched()) {
            IItemHandler h = WorldScan.handler(l, p, null);
            if (h != null && h.getSlots() > 0 && fullness(h) >= 0.99F) {
                why.add("the chest at " + p.toShortString() + " is completely full");
                spot(p, "This chest is completely full, so the machine has nowhere to put things.");
            }
        }
        m.held().forEach((p, it) -> {
            IItemHandler h = WorldScan.handler(l, p, null);
            if (h != null && h.getSlots() > 0 && h.getStackInSlot(0).isEmpty()) {
                why.add("the deployer at " + p.toShortString() + " lost its " + BotBrain.name(it));
                spot(p, "This deployer needs its " + BotBrain.name(it) + " back.");
            }
        });
        m.blocks().forEach((p, st) -> {
            if (isCatalyst(st) && !l.getBlockState(p).is(st.getBlock())) {
                why.add("the " + st.getBlock().getName().getString().toLowerCase() + " at " + p.toShortString() + " is gone (fans need it to process)");
                spot(p, "There should be " + st.getBlock().getName().getString().toLowerCase() + " here for the fans.");
            }
        });
        // blaze burners: no blaze, or out of fuel
        m.blocks().forEach((p, st) -> {
            BlockState now = l.getBlockState(p);
            if (!FuelBurnerTask.isBurner(now)) return;
            String heat = "";
            for (net.minecraft.world.level.block.state.properties.Property<?> prop : now.getProperties()) {
                if (prop.getName().equals("blaze")) heat = now.getValue(prop).toString().toLowerCase();
            }
            String wantHeat = property(st, "blaze");
            if (heat.equals("none")) {
                why.add("the blaze burner at " + p.toShortString() + " has no blaze in it");
                spot(p, "This blaze burner is empty: it needs a blaze caught with an empty blaze burner.");
            } else if (heat.equals("smouldering")) {
                why.add("the blaze burner at " + p.toShortString() + " is out of fuel (say \"supply\" and I'll feed it lava buckets)");
                spot(p, "This blaze burner is out of fuel. Say \"supply\" and I'll feed it lava buckets.");
            } else if ("seething".equalsIgnoreCase(wantHeat) && !heat.equals("seething")) {
                why.add("the blaze burner at " + p.toShortString() + " isn't hot enough: it needs to be superheated (feed it a blaze cake)");
                spot(p, "This blaze burner isn't hot enough. It needs a blaze cake to get superheated.");
            }
        });
        // levers, clutches and gearshifts set differently from the schematic / when I learned it
        Set<Item> goal = goalItems(m.name());
        m.blocks().forEach((p, want) -> {
            BlockState now = l.getBlockState(p);
            if (now.getBlock() != want.getBlock()) return;
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(want.getBlock());
            String path = id == null ? "" : id.getPath();
            String wp = property(want, "powered"), np = property(now, "powered");
            if (wp == null || np == null || wp.equals(np)) return;
            if (want.getBlock() instanceof net.minecraft.world.level.block.LeverBlock) {
                why.add("the lever at " + p.toShortString() + " needs to be flipped " + ("true".equals(wp) ? "on" : "off"));
                spot(p, "Flip this lever " + ("true".equals(wp) ? "on" : "off") + ".");
            } else if (path.equals("clutch") || path.equals("gearshift")) {
                String what = path.equals("clutch") ? ("true".equals(np) ? "is disengaged (it's getting redstone power), so nothing past it turns"
                        : "is engaged but was disengaged before") : "is turning things the other way than before";
                why.add("the " + path + " at " + p.toShortString() + " " + what);
                spot(p, "This " + path + " " + what + ". Check the lever or redstone next to it.");
            }
        });
        // deployers with nothing in their hand
        boolean wool = goal.stream().anyMatch(it -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it).getPath().contains("wool"));
        for (BlockPos p : m.blocks().keySet()) {
            if (m.held().containsKey(p) || !WorldScan.isBlock(l, p, "create:deployer")) continue;
            IItemHandler h = WorldScan.handler(l, p, null);
            if (h == null || h.getSlots() == 0 || !h.getStackInSlot(0).isEmpty()) continue;
            String need = wool ? "shears" : "an item to use";
            why.add("the deployer at " + p.toShortString() + " is empty: it needs " + need);
            spot(p, "This deployer is empty. Give it " + need + ".");
        }
        // parts that are missing or different from the schematic / how it was when I learned it
        Map<String, Integer> wrong = new LinkedHashMap<>();
        Map<String, BlockPos> example = new LinkedHashMap<>();
        int total = 0;
        for (Map.Entry<BlockPos, BlockState> e : m.blocks().entrySet()) {
            if (e.getValue().isAir() || isCatalyst(e.getValue())) continue;
            total++;
            if (l.getBlockState(e.getKey()).getBlock() == e.getValue().getBlock()) continue;
            String n = e.getValue().getBlock().getName().getString().toLowerCase();
            wrong.merge(n, 1, Integer::sum);
            example.putIfAbsent(n, e.getKey());
            if (wrong.get(n) <= 3) spot(e.getKey(), "A " + n + " should be here (it's in the schematic).");
        }
        int bad = wrong.values().stream().mapToInt(Integer::intValue).sum();
        if (bad > 0 && bad <= Math.max(3, total * 3 / 10)) {
            why.add(bad + " part(s) are missing or wrong compared to the schematic: " + wrong.entrySet().stream()
                    .sorted((a, c) -> c.getValue() - a.getValue()).limit(4)
                    .map(e -> e.getValue() + " " + e.getKey() + " (e.g. at " + example.get(e.getKey()).toShortString() + ")")
                    .collect(java.util.stream.Collectors.joining(", ")) + ". Say \"rebuild " + m.name() + "\" to put them back");
        } else if (bad > total * 3 / 10 && total > 0) {
            why.add("it looks very different from its schematic (" + bad + " of " + total + " parts don't match). Is it the right schematic, or did it get moved?");
        }
        why.addAll(problems(l, m.blocks().keySet()));
        return why;
    }

    private static final Map<String, String> GOAL_ALIASES = Map.of("cobble", "cobblestone", "xp", "experience_nugget",
            "exp", "experience_nugget", "experience", "experience_nugget", "andesite", "andesite_alloy", "brick", "brick");
    private static final Set<String> GOAL_SKIP = Set.of("farm", "farms", "machine", "machines", "generator", "gen", "auto", "automatic",
            "factory", "the", "my", "small", "big", "mini", "compact", "simple", "basic", "advanced", "setup", "build", "schematic",
            "create", "design", "maker", "station", "plant", "fully", "afk", "mk", "new", "old", "final", "test", "copy", "infinite", "line");

    /**
     * What a machine is for, from its name: "iron_farm" makes iron (nuggets, ingots, raw or crushed
     * iron), "cobble_gen" makes cobblestone, "wool farm" makes wool. Empty if the name doesn't say.
     */
    public static Set<Item> goalItems(String name) {
        Set<Item> out = new LinkedHashSet<>();
        for (String w : name.toLowerCase().split("[^a-z]+")) {
            if (w.length() < 2 || GOAL_SKIP.contains(w)) continue;
            String s = GOAL_ALIASES.getOrDefault(w, w.length() > 4 && w.endsWith("s") ? w.substring(0, w.length() - 1) : w);
            for (net.minecraft.resources.ResourceLocation id : net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet()) {
                String p = id.getPath();
                if (p.equals(s) || p.equals(s + "_ingot") || p.equals(s + "_nugget") || p.equals("raw_" + s) || p.equals("crushed_raw_" + s)
                        || p.equals("crushed_" + s) || p.equals("white_" + s) || p.equals(s + "_dust")) {
                    out.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id));
                }
            }
        }
        return out;
    }

    public static String goalName(Set<Item> goal) {
        return goal.stream().limit(3).map(BotBrain::name).collect(java.util.stream.Collectors.joining(" / "));
    }

    /** Water, lava and fire that fans use to wash, smelt and haunt items. */
    public static boolean isCatalyst(BlockState st) {
        return st.is(net.minecraft.world.level.block.Blocks.WATER) || st.is(net.minecraft.world.level.block.Blocks.LAVA)
                || st.is(net.minecraft.world.level.block.Blocks.FIRE) || st.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE);
    }

    /**
     * What counts as part of a machine: anything built, including logs used in the build (not trees),
     * and water sources (water wheels need them). Natural terrain, air and plants don't count.
     */
    private static boolean partOfMachine(ServerLevel l, BlockPos p, BlockState st) {
        if (st.isAir()) return false;
        if (st.is(net.minecraft.world.level.block.Blocks.WATER) || st.is(net.minecraft.world.level.block.Blocks.LAVA)) {
            return st.getFluidState().isSource();
        }
        if (st.is(net.minecraft.world.level.block.Blocks.FIRE) || st.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)) return true;
        if (!st.getFluidState().isEmpty() && st.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return false;
        if (st.canBeReplaced()) return false;
        if (st.is(net.minecraft.tags.BlockTags.LOGS)) return !nearLeaves(l, p);
        return !WorldScan.isNatural(st);
    }

    private static boolean nearLeaves(ServerLevel l, BlockPos p) {
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -1, -2), p.offset(2, 3, 2))) {
            BlockState s = l.getBlockState(q);
            if (s.is(net.minecraft.tags.BlockTags.LEAVES) && WorldScan.isNatural(s)) return true;
        }
        return false;
    }

    private static boolean isContainer(@Nullable BlockEntity be, ResourceLocation id) {
        if (be == null || !be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).isPresent()) return false;
        if (!id.getNamespace().equals("create")) return true;   // chests, barrels, hoppers, modded storage
        return id.getPath().equals("item_vault");
    }

    // ------------------------------------------------------------------ checking

    /** Create handlers (basins, depots, millstones, crushers) whose finished products are piling up. */
    public static List<BlockPos> clogged(ServerLevel l, Collection<BlockPos> area) {
        List<Ingredient> ins = Planner.inputsFor(l, ALL_PROCESSING);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : area) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(l.getBlockState(p).getBlock());
            if (id == null || !MACHINE_HANDLERS.contains(id.toString())) continue;
            IItemHandler h = WorldScan.handler(l, p, null);
            if (h == null) continue;
            int piled = 0;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty() && !Machines.matchesAny(ins, s)) piled += s.getCount();
            }
            if (piled >= 32) out.add(p);
        }
        return out;
    }

    public static List<Ingredient> allInputs(ServerLevel l) {
        return Planner.inputsFor(l, ALL_PROCESSING);
    }

    /** Things the bot can't fix itself: stopped machines, overstressed networks, cold blaze burners. */
    public static List<String> problems(ServerLevel l, Collection<BlockPos> area) {
        Map<Object, BlockPos> stressed = new LinkedHashMap<>();
        Map<String, List<BlockPos>> stopped = new LinkedHashMap<>();
        List<BlockPos> cold = new ArrayList<>();
        for (BlockPos p : area) {
            BlockState st = l.getBlockState(p);
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
            if (id == null || !id.getNamespace().equals("create")) continue;
            String path = id.getPath();
            if (path.equals("blaze_burner")) {
                String heat = property(st, "blaze");
                if (heat != null && heat.equalsIgnoreCase("smouldering") && WorldScan.isBlock(l, p.above(), "create:basin")) cold.add(p);
                continue;
            }
            BlockEntity be = l.getBlockEntity(p);
            if (be == null) continue;
            if (Boolean.TRUE.equals(Machines.call(be, "isOverStressed"))) {
                Object net = field(be, "network");
                stressed.putIfAbsent(net != null ? net : p, p);
                continue;
            }
            if (MACHINE_TYPES.containsKey(path) || MOVING_PARTS.contains(path)) {
                if (Machines.call(be, "getSpeed") instanceof Float f && f == 0.0F) {
                    stopped.computeIfAbsent(st.getBlock().getName().getString(), k -> new ArrayList<>()).add(p);
                }
            }
        }
        List<String> out = new ArrayList<>();
        if (!stressed.isEmpty()) {
            out.add(stressed.size() + " overstressed network(s), near " + stressed.values().stream().limit(3)
                    .map(BlockPos::toShortString).collect(Collectors.joining(", ")) + ". Add more power or slow it down");
        }
        stopped.forEach((name, list) -> {
            out.add(list.size() + " " + name + " not spinning (at " + list.get(0).toShortString() + ")");
            spot(list.get(0), "This " + name.toLowerCase() + " isn't spinning. Follow the shaft back to find where the rotation stops.");
        });
        stressed.values().stream().limit(3).forEach(p -> spot(p, "This part is overstressed: add more power (another motor or water wheel) or slow it down."));
        if (!cold.isEmpty()) {
            out.add(cold.size() + " Blaze Burner(s) out of fuel (at " + cold.get(0).toShortString() + ")");
            cold.forEach(p -> spot(p, "This blaze burner is out of fuel. Say \"supply\" and I'll feed it lava buckets."));
        }
        return out;
    }

    @Nullable
    private static String property(BlockState st, String name) {
        for (Property<?> prop : st.getProperties()) {
            if (prop.getName().equals(name)) return String.valueOf(st.getValue(prop));
        }
        return null;
    }

    @Nullable
    private static Object field(Object target, String name) {
        try {
            return target.getClass().getField(name).get(target);
        } catch (Exception e) {
            return null;
        }
    }

    /** How full a container is, 0..1 (by slots used). */
    public static float fullness(IItemHandler h) {
        if (h.getSlots() == 0) return 0;
        int used = 0;
        for (int i = 0; i < h.getSlots(); i++) if (!h.getStackInSlot(i).isEmpty()) used++;
        return used / (float) h.getSlots();
    }

    public static int countIn(IItemHandler h, Item item) {
        int n = 0;
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private MachineDoctor() {}
}
