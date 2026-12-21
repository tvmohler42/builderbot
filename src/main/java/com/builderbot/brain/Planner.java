package com.builderbot.brain;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The bot's recipe knowledge. It reads every recipe in the game (vanilla and every installed
 * mod, including Create's machine recipes) and works out the cheapest way to get an item:
 * take it from a chest, mine it, craft it, smelt it, or run it through a Create machine.
 */
public final class Planner {
    public enum Kind { CRAFT, STONECUT, SMELT, MACHINE, HAND }

    /** One way of making an item. */
    public record Option(Kind kind, String type, List<Ingredient> inputs, ItemStack result, Recipe<?> recipe, List<FluidNeed> fluids) {
        public int yield() { return Math.max(1, result.getCount()); }
    }

    /** A liquid a recipe needs, carried in buckets of {@code bucket} (1000 mB each). */
    public record FluidNeed(Item bucket, int mb) {}

    /** How to obtain an item. */
    public enum How { GATHER, RECIPE, EXPEDITION, NETHER_TRIP, END_TRIP, HUNT, FILL }

    /** A ranked way to obtain an item. {@code option} is only set for RECIPE. */
    public record Choice(@Nullable Option option, double cost, How how) {}

    static final double EXPEDITION_COST = 20, NETHER_COST = 40, END_COST = 50, HUNT_COST = 6;

    public static final double INF = 1e9;
    private static final int MAX_DEPTH = 9;

    private static final Map<String, Kind> KINDS = new HashMap<>();
    static {
        KINDS.put("minecraft:crafting", Kind.CRAFT);
        KINDS.put("minecraft:stonecutting", Kind.STONECUT);
        KINDS.put("minecraft:smelting", Kind.SMELT);
        KINDS.put("create:pressing", Kind.MACHINE);
        KINDS.put("create:compacting", Kind.MACHINE);
        KINDS.put("create:mixing", Kind.MACHINE);
        KINDS.put("create:milling", Kind.MACHINE);
        KINDS.put("create:crushing", Kind.MACHINE);
        KINDS.put("create:cutting", Kind.MACHINE);
        KINDS.put("create:splashing", Kind.MACHINE);
        KINDS.put("create:deploying", Kind.HAND);
        KINDS.put("create:item_application", Kind.HAND);
        KINDS.put("create:sandpaper_polishing", Kind.HAND);
        KINDS.put("create:mechanical_crafting", Kind.HAND);
    }

    private static Map<Item, List<Option>> index;

    public static void invalidate() {
        index = null;
        Ores.invalidate();
    }

    /** What can be made using this item as an ingredient (results, most useful-looking first). */
    public static List<Item> usesOf(ServerLevel level, Item item) {
        if (index == null) buildIndex(level);
        java.util.LinkedHashSet<Item> out = new java.util.LinkedHashSet<>();
        ItemStack probe = new ItemStack(item);
        for (Map.Entry<Item, List<Option>> e : index.entrySet()) {
            if (e.getKey() == item) continue;
            for (Option o : e.getValue()) {
                boolean uses = false;
                for (Ingredient ing : o.inputs()) if (ing.test(probe)) { uses = true; break; }
                if (uses) { out.add(e.getKey()); break; }
            }
        }
        List<Item> list = new ArrayList<>(out);
        // things that need few other ingredients first (e.g. smelting debris before a big recipe that uses it)
        list.sort(java.util.Comparator.comparingInt(it -> index.getOrDefault(it, List.of()).stream().mapToInt(o -> o.inputs().size()).min().orElse(9)));
        return list;
    }

    public static List<Option> options(ServerLevel level, Item item) {
        if (index == null) buildIndex(level);
        return index.getOrDefault(item, List.of());
    }

    private static void buildIndex(ServerLevel level) {
        Map<Item, List<Option>> map = new HashMap<>();
        for (Recipe<?> r : level.getRecipeManager().getRecipes()) {
            ResourceLocation tid = ForgeRegistries.RECIPE_TYPES.getKey(r.getType());
            if (tid == null) continue;
            String type = tid.toString();
            Kind kind = KINDS.get(type);
            if (kind == null) continue;
            if (kind == Kind.CRAFT && r.isSpecial()) continue;

            ItemStack out;
            try {
                out = r.getResultItem(level.registryAccess());
            } catch (Exception e) {
                continue;
            }
            if (out == null || out.isEmpty()) continue;

            List<Ingredient> inputs = new ArrayList<>();
            for (Ingredient i : r.getIngredients()) if (!i.isEmpty()) inputs.add(i);
            List<FluidNeed> fluids = fluidNeeds(r);
            if (fluids == null) continue; // a liquid that doesn't come in buckets
            if (inputs.isEmpty() && fluids.isEmpty()) continue;

            map.computeIfAbsent(out.getItem(), k -> new ArrayList<>())
                    .add(new Option(kind, type, List.copyOf(inputs), out.copy(), r, fluids));
        }
        // logs and wood become stripped logs/wood with an axe (no recipe for that, but Create needs them for casings)
        for (net.minecraft.world.level.block.Block bl : BuiltInRegistries.BLOCK) {
            Item from = bl.asItem();
            if (from == Items.AIR) continue;
            BlockState stripped;
            try {
                stripped = net.minecraft.world.item.AxeItem.getAxeStrippingState(bl.defaultBlockState());
            } catch (Throwable t) {
                continue;
            }
            if (stripped == null) continue;
            Item to = stripped.getBlock().asItem();
            if (to == Items.AIR || to == from) continue;
            map.computeIfAbsent(to, k -> new ArrayList<>())
                    .add(new Option(Kind.HAND, "builderbot:axe_stripping", List.of(Ingredient.of(from)), new ItemStack(to), null, List.of()));
        }
        index = map;
    }

    /** Every input ingredient of every recipe of the given types (e.g. all pressing recipes). */
    public static List<Ingredient> inputsFor(ServerLevel level, Collection<String> types) {
        List<Ingredient> out = new ArrayList<>();
        if (types.isEmpty()) return out;
        for (Recipe<?> r : level.getRecipeManager().getRecipes()) {
            ResourceLocation tid = ForgeRegistries.RECIPE_TYPES.getKey(r.getType());
            if (tid == null || !types.contains(tid.toString())) continue;
            for (Ingredient i : r.getIngredients()) if (!i.isEmpty()) out.add(i);
        }
        return out;
    }

    /** Every result item of every recipe of the given types. */
    public static Set<Item> resultsFor(ServerLevel level, Collection<String> types) {
        Set<Item> out = new HashSet<>();
        if (types.isEmpty()) return out;
        for (Recipe<?> r : level.getRecipeManager().getRecipes()) {
            ResourceLocation tid = ForgeRegistries.RECIPE_TYPES.getKey(r.getType());
            if (tid == null || !types.contains(tid.toString())) continue;
            try {
                ItemStack s = r.getResultItem(level.registryAccess());
                if (s != null && !s.isEmpty()) out.add(s.getItem());
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** The liquids a recipe needs (carried in buckets), empty if none, null if one has no bucket. */
    @Nullable
    private static List<FluidNeed> fluidNeeds(Recipe<?> r) {
        Object v;
        try {
            v = r.getClass().getMethod("getFluidIngredients").invoke(r);
        } catch (Exception e) {
            return List.of();
        }
        if (!(v instanceof Collection<?> c) || c.isEmpty()) return List.of();
        List<FluidNeed> out = new ArrayList<>();
        for (Object fi : c) {
            int amount = 1000;
            Object a = Machines.call(fi, "getRequiredAmount");
            if (a instanceof Integer n) amount = n;
            Item bucket = null;
            Object stacks = Machines.call(fi, "getMatchingFluidStacks");
            if (stacks instanceof Collection<?> ss) {
                for (Object s : ss) {
                    if (s instanceof net.minecraftforge.fluids.FluidStack fs) {
                        Item bi = fs.getFluid().getBucket();
                        if (bi != null && bi != Items.AIR) { bucket = bi; break; }
                    }
                }
            }
            if (bucket == null) return null;
            out.add(new FluidNeed(bucket, amount));
        }
        return out;
    }

    private static boolean needsFluid(Recipe<?> r) {
        try {
            Method m = r.getClass().getMethod("getFluidIngredients");
            Object v = m.invoke(r);
            return v instanceof Collection<?> c && !c.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ cost model

    /** All workable ways to obtain an item, cheapest first. */
    public static List<Choice> rank(BotBrain b, Item item) {
        Ctx ctx = new Ctx(b);
        Set<Item> visiting = new HashSet<>(b.itemsBeingObtained());
        visiting.add(item);
        List<Choice> out = new ArrayList<>();
        if (b.scan().hasSource(item)) out.add(new Choice(null, 2.0, How.GATHER));
        else if (b.scan().hasFarSource(item, b.bot.blockPosition())) out.add(new Choice(null, 3.0, How.GATHER));
        if (FillBucketTask.canFill(b, item)) out.add(new Choice(null, 3.0, How.FILL));
        for (Option o : options(b.level(), item)) {
            double c = ctx.optionCost(o, 1, visiting);
            if (c < INF) out.add(new Choice(o, c, How.RECIPE));
        }
        for (How h : specialWays(b, item)) {
            double c = switch (h) {
                case EXPEDITION -> EXPEDITION_COST;
                case NETHER_TRIP -> NETHER_COST;
                case END_TRIP -> END_COST;
                default -> HUNT_COST;
            };
            out.add(new Choice(null, c, h));
        }
        out.sort(Comparator.comparingDouble(Choice::cost));
        return out;
    }

    /** Why an item can't be had: follows the first ingredient it can't get, a few levels down. */
    /** Rough effort to get one of these here (0 = have it), or INF if there's no way right now. */
    public static double costOf(BotBrain b, Item item) {
        Ctx ctx = new Ctx(b);
        if (ctx.stock(item) > 0) return 0;
        return ctx.cost(item, 1, new HashSet<>(b.itemsBeingObtained()));
    }

    public static String whyNot(BotBrain b, Item item) {
        Ctx ctx = new Ctx(b);
        StringBuilder sb = new StringBuilder();
        Item cur = item;
        Set<Item> seen = new HashSet<>(b.itemsBeingObtained());
        for (int depth = 0; depth < 5; depth++) {
            seen.add(cur);
            List<Option> os = options(b.level(), cur);
            if (os.isEmpty()) {
                sb.append(depth == 0 ? "" : ", and ").append(missingReason(b, cur));
                break;
            }
            // explain with the normal recipe: the one with the fewest missing parts, never "recolor an existing one"
            Option best = null;
            List<Item> bestMissing = null;
            int bestScore = Integer.MAX_VALUE;
            String outPath = BuiltInRegistries.ITEM.getKey(cur).getPath();
            String suffix = outPath.contains("_") ? outPath.substring(outPath.lastIndexOf('_')) : outPath;
            for (Option o : os) {
                List<Item> missing = new ArrayList<>();
                boolean recolor = false;
                for (Ingredient ing : o.inputs()) {
                    ItemStack[] c = ing.getItems();
                    if (c.length == 0) continue;
                    String ip = BuiltInRegistries.ITEM.getKey(c[0].getItem()).getPath();
                    if (ip.endsWith(suffix) && !ip.equals(outPath)) recolor = true; // bed + dye -> bed
                    double bestC = INF;
                    for (ItemStack x : c) bestC = Math.min(bestC, ctx.cost(x.getItem(), 1, new HashSet<>(seen)));
                    if (bestC >= INF && !missing.contains(c[0].getItem())) missing.add(c[0].getItem());
                }
                int score = missing.size() * 10 + (recolor ? 100 : 0);
                if (score < bestScore) { bestScore = score; best = o; bestMissing = missing; }
            }
            if (best == null || bestMissing.isEmpty()) break;
            if (depth == 0) {
                java.util.Map<String, Integer> parts = new java.util.LinkedHashMap<>();
                for (Ingredient ing : best.inputs()) {
                    ItemStack[] c = ing.getItems();
                    if (c.length > 0) parts.merge(BotBrain.name(c[0].getItem()) + (c.length > 1 ? " (any kind)" : ""), 1, Integer::sum);
                }
                sb.append(BotBrain.name(cur)).append(" is made from ")
                        .append(String.join(" + ", parts.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList()))
                        .append(". I'm missing ").append(String.join(" and ", bestMissing.stream().map(BotBrain::name).toList()));
            } else {
                sb.append(", which needs ").append(String.join(" and ", bestMissing.stream().map(BotBrain::name).toList()));
            }
            Item next = bestMissing.get(0);
            if (seen.contains(next)) break;
            cur = next;
        }
        return sb.toString();
    }

    /** The raw material at the bottom of what's missing (White Bed -> planks -> Oak Log), or null. */
    @Nullable
    public static Item rootMissing(BotBrain b, Item item) {
        Ctx ctx = new Ctx(b);
        Item cur = item;
        Set<Item> seen = new HashSet<>(b.itemsBeingObtained());
        for (int depth = 0; depth < 6; depth++) {
            seen.add(cur);
            List<Option> os = options(b.level(), cur);
            if (os.isEmpty()) return cur;
            Item next = null;
            int bestMissing = Integer.MAX_VALUE;
            String outPath = BuiltInRegistries.ITEM.getKey(cur).getPath();
            String suffix = outPath.contains("_") ? outPath.substring(outPath.lastIndexOf('_')) : outPath;
            for (Option o : os) {
                List<Item> missing = new ArrayList<>();
                boolean recolor = false;
                for (Ingredient ing : o.inputs()) {
                    ItemStack[] c = ing.getItems();
                    if (c.length == 0) continue;
                    String ip = BuiltInRegistries.ITEM.getKey(c[0].getItem()).getPath();
                    if (ip.endsWith(suffix) && !ip.equals(outPath)) recolor = true;
                    double bestC = INF;
                    Item pick = c[0].getItem();
                    for (ItemStack x : c) { double cc = ctx.cost(x.getItem(), 1, new HashSet<>(seen)); if (cc < bestC) bestC = cc; }
                    // for "any planks"/"any log", head for plain oak (the most common tree)
                    for (ItemStack x : c) if (BuiltInRegistries.ITEM.getKey(x.getItem()).getPath().startsWith("oak_")) { pick = x.getItem(); break; }
                    if (bestC >= INF) missing.add(pick);
                }
                int score = missing.size() * 10 + (recolor ? 100 : 0);
                if (!missing.isEmpty() && score < bestMissing) { bestMissing = score; next = missing.get(0); }
            }
            if (next == null || seen.contains(next)) return cur;
            cur = next;
        }
        return cur;
    }

    /** Why a raw material can't be had here, in plain words. */
    private static String missingReason(BotBrain b, Item it) {
        String n = BotBrain.name(it);
        ItemStack s = new ItemStack(it);
        if (s.is(net.minecraft.tags.ItemTags.LOGS)) return "there are no " + n + " trees within about 100 blocks of me";
        if (s.is(net.minecraft.tags.ItemTags.WOOL)) return "there are no sheep around (I need at least 3 so I can leave 2) and no wool in your chests";
        net.minecraft.world.entity.EntityType<?> prey = HuntTask.preyFor(it);
        if (prey != null) return "there are no " + prey.getDescription().getString().toLowerCase() + "s around (I leave at least 2 of each) and none in your chests";
        if (Ores.info(b.level(), it) != null) return "there's no " + n + " I can reach from here";
        return "nothing makes " + n + " and I can't find any to mine or in your chests";
    }

    /** Ways to get an item that aren't recipes or nearby mining: expeditions, portal trips, hunting. */
    static List<How> specialWays(BotBrain b, Item item) {
        List<How> ways = new ArrayList<>();
        ServerLevel level = b.level();
        boolean inNether = Ores.isNether(level);
        boolean inOverworld = level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
        Ores.Info ore = Ores.info(level, item);
        if (ore != null) {
            if (ore.nether() == inNether && (inNether || inOverworld)) ways.add(How.EXPEDITION);
            else if (ore.nether() && inOverworld && b.scan().hasMachine(DimensionTripTask.NETHER_PORTAL)) ways.add(How.NETHER_TRIP);
        }
        net.minecraft.world.entity.EntityType<?> prey = HuntTask.preyFor(item);
        if (prey != null) {
            if (HuntTask.nearby(b, prey)) ways.add(How.HUNT);
            if (prey == net.minecraft.world.entity.EntityType.ENDERMAN && inOverworld
                    && b.scan().hasMachine(DimensionTripTask.END_PORTAL)) ways.add(How.END_TRIP);
        }
        return ways;
    }

    /** Picks which item to use for an ingredient (e.g. which kind of planks). */
    public static Item pickItem(BotBrain b, Ingredient ing) {
        ItemStack[] cands = ing.getItems();
        if (cands.length == 0) return Items.AIR;
        Ctx ctx = new Ctx(b);
        Set<Item> visiting = b.itemsBeingObtained();
        Item best = cands[0].getItem();
        double bestCost = INF * 2;
        boolean anyLog = false;
        for (ItemStack c : cands) {
            String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(c.getItem()).getPath();
            if (path.endsWith("_log") || path.endsWith("_stem")) anyLog = true;
        }
        for (ItemStack c : cands) {
            Item it = c.getItem();
            int have = ctx.stock(it);
            double cost = have > 0 ? -have : ctx.cost(it, 1, new HashSet<>(visiting));
            // planks from "any log": use plain logs from trees, not bark blocks or stripped logs (those are made from logs)
            String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it).getPath();
            if (have <= 0 && anyLog && (path.endsWith("_wood") || path.endsWith("_hyphae") || path.startsWith("stripped_"))) cost += 1000;
            if (cands.length > 1 && Facts.valuable(it)) cost = Math.max(cost, 0) + 5000; // save the good stuff if anything else works
            if (cost < bestCost) { bestCost = cost; best = it; }
        }
        return best;
    }

    /** The cheapest tool the bot could get that can harvest this block, or null. */
    @Nullable
    public static Item toolFor(BotBrain b, BlockState st) {
        Item[] ladder = {Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE,
                Items.WOODEN_AXE, Items.STONE_AXE, Items.WOODEN_SHOVEL, Items.STONE_SHOVEL, Items.IRON_AXE, Items.IRON_SHOVEL};
        Ctx ctx = new Ctx(b);
        Item best = null;
        double bestCost = INF;
        for (Item t : ladder) {
            if (!new ItemStack(t).isCorrectToolForDrops(st)) continue;
            double c = ctx.cost(t, 1, new HashSet<>(b.itemsBeingObtained()));
            if (c < bestCost) { bestCost = c; best = t; }
        }
        return best;
    }

    /** The cheapest fuel to get for the built-in furnace, or null. */
    @Nullable
    public static Item chooseFuel(BotBrain b, Set<Item> exclude) {
        List<Item> cands = new ArrayList<>(List.of(Items.COAL, Items.CHARCOAL));
        for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(ItemTags.PLANKS)) cands.add(h.value());
        for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(ItemTags.LOGS_THAT_BURN)) cands.add(h.value());
        Ctx ctx = new Ctx(b);
        Item best = null;
        double bestCost = INF;
        for (Item f : cands) {
            if (exclude.contains(f) || burnTime(f) <= 0) continue;
            double c = ctx.cost(f, 1, new HashSet<>(b.itemsBeingObtained())) / (burnTime(f) / 200.0);
            if (c < bestCost) { bestCost = c; best = f; }
        }
        return best;
    }

    public static int burnTime(Item item) {
        return ForgeHooks.getBurnTime(new ItemStack(item), RecipeType.SMELTING);
    }

    /** Is the right machine for this recipe nearby? */
    static boolean stationAvailable(BotBrain b, Option o) {
        if (o.kind() == Kind.MACHINE) return Machines.find(b, o) != null;
        if (o.type().equals("create:mechanical_crafting")) {
            return b.scan().machines("create:mechanical_crafter").stream().anyMatch(p -> Machines.mayUse(b, p));
        }
        return true;
    }

    private static final class Ctx {
        final BotBrain b;
        final Map<Item, Integer> storage;
        final Map<Item, Double> memo = new HashMap<>();

        Ctx(BotBrain b) {
            this.b = b;
            this.storage = b.scan().storageTotals();
        }

        int stock(Item it) {
            return b.count(it) + storage.getOrDefault(it, 0);
        }

        /** Set when an answer was cut short (loop or depth limit), so it isn't remembered as the final word. */
        boolean cut;
        int work;

        double cost(Item item, int depth, Set<Item> visiting) {
            if (item == Items.AIR) return INF;
            if (visiting.contains(item)) { cut = true; return INF; }
            if (stock(item) > 0) return 0;
            if (depth > MAX_DEPTH) { cut = true; return INF; }
            Double m = memo.get(item);
            if (m != null) return m;
            if (++work > 40000) { cut = true; return INF; } // enormous recipe trees: give up rather than freeze the game
            boolean outerCut = cut;
            cut = false;

            // out in the open is easy; sealed in rock means digging to it (so e.g. charcoal from a tree beats buried coal)
            double best = b.scan().hasOpenSource(item) ? 2.0 : b.scan().hasSource(item) ? 9.0
                    : b.scan().hasFarSource(item, b.bot.blockPosition()) ? 10.0 : INF;
            if (FillBucketTask.fluidOf(item) != null && FillBucketTask.canFill(b, item)) {
                visiting.add(item);
                best = Math.min(best, 2.0 + cost(Items.BUCKET, depth + 1, visiting));
                visiting.remove(item);
            }
            for (How h : specialWays(b, item)) {
                best = Math.min(best, switch (h) {
                    case EXPEDITION -> EXPEDITION_COST;
                    case NETHER_TRIP -> NETHER_COST;
                    case END_TRIP -> END_COST;
                    default -> HUNT_COST;
                });
            }
            visiting.add(item);
            for (Option o : options(b.level(), item)) best = Math.min(best, optionCost(o, depth, visiting));
            visiting.remove(item);
            // only remember answers that didn't depend on where we came from (or that found a way anyway)
            if (!cut || best < INF) memo.put(item, best);
            cut = outerCut || cut;
            return best;
        }

        double optionCost(Option o, int depth, Set<Item> visiting) {
            double sum = switch (o.kind()) {
                case CRAFT, STONECUT -> 1.0;
                case HAND -> 1.5;
                case MACHINE -> 3.0;
                case SMELT -> 4.0;
            };
            boolean portable = o.kind() == Kind.MACHINE && (!o.fluids().isEmpty() || !stationAvailable(b, o));
            if (portable) { // no machine around (or liquids involved): the bot uses its own
                List<Item> tools = Portable.tools(o);
                if (tools == null) return INF;
                for (Item t : tools) {
                    if (stock(t) >= Portable.toolCount(t)) continue;
                    double tc = cost(t, depth + 1, visiting);
                    if (tc >= INF) return INF;
                    sum += tc * 0.25 * Portable.toolCount(t); // made once, used for every batch after
                }
                String heat = Portable.heat(o);
                if (heat.equals("SUPERHEATED")) {
                    double cc = cost(Portable.item("create:blaze_cake"), depth + 1, visiting);
                    if (cc >= INF) return INF;
                    sum += cc / 8;
                } else if (heat.equals("HEATED")) {
                    sum += 0.5; // a bit of coal
                }
            } else if (o.type().equals("create:mechanical_crafting") && !stationAvailable(b, o)) {
                Item crafter = Portable.item("create:mechanical_crafter"); // its own crafters, one per slot
                int n = Math.min(25, o.inputs().size());
                if (crafter == Items.AIR) return INF;
                if (stock(crafter) < n) {
                    double tc = cost(crafter, depth + 1, visiting);
                    if (tc >= INF) return INF;
                    sum += tc * 0.25 * (n - stock(crafter));
                }
            } else if (!stationAvailable(b, o)) {
                return INF;
            }
            for (FluidNeed f : o.fluids()) {
                double fc = cost(f.bucket(), depth + 1, visiting);
                if (fc >= INF) return INF;
                sum += fc * f.mb() / 1000.0;
            }
            for (Ingredient ing : o.inputs()) {
                double best = INF;
                for (ItemStack c : ing.getItems()) best = Math.min(best, cost(c.getItem(), depth + 1, visiting));
                if (best >= INF) return INF;
                sum += best;
            }
            return sum / o.yield();
        }
    }

    private Planner() {}
}
