package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Where you are in the game and what comes next, from what you, the bot and your chests actually hold (and machines
 * placed nearby): iron, then shield, bucket, diamonds, enchanting, the Nether, brewing, netherite, the End; and the
 * Create path from andesite alloy and a water wheel to brass and automation. Local rules only.
 */
public final class Progression {
    /** One goal: done when {@code done} says so; {@code job} makes the key item (null = advice only). */
    public record Goal(String key, String name, boolean create, Predicate<Have> done, String advice, @Nullable Supplier<Item> makes, int count) {}

    /** Everything on hand: your inventory, the bot's, and the approved chests. */
    public static final class Have {
        final Map<Item, Integer> n = new HashMap<>();
        int pickTier = -1, swordTier = -1;
        final BotBrain b;

        Have(BotBrain b) { this.b = b; }

        public int count(Item it) { return n.getOrDefault(it, 0); }
        public int count(String id) { Item it = item(id); return it == Items.AIR ? 0 : count(it); }
        public boolean any(String... ids) { for (String id : ids) if (count(id) > 0 || placed(id)) return true; return false; }
        public boolean placed(String id) { return b.scan().hasMachine(id); }
    }

    static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
    }

    public static Have have(BotBrain b, ServerPlayer p) {
        Have h = new Have(b);
        List<ItemStack> all = new ArrayList<>(p.getInventory().items);
        all.addAll(p.getInventory().armor);
        all.addAll(p.getInventory().offhand);
        for (int i = 0; i < b.inv().getContainerSize(); i++) all.add(b.inv().getItem(i));
        int seen = 0;
        for (BlockPos c : Storage.containers(b)) {
            if (++seen > 48) break;
            IItemHandler hd = WorldScan.handler(b.level(), c, null);
            if (hd == null) continue;
            for (int s = 0; s < hd.getSlots(); s++) all.add(hd.getStackInSlot(s));
        }
        for (ItemStack s : all) {
            if (s.isEmpty()) continue;
            h.n.merge(s.getItem(), s.getCount(), Integer::sum);
            int t = Facts.tier(s.getItem());
            if (s.canPerformAction(net.minecraftforge.common.ToolActions.PICKAXE_DIG)) h.pickTier = Math.max(h.pickTier, t);
            if (s.getItem() instanceof net.minecraft.world.item.SwordItem) h.swordTier = Math.max(h.swordTier, t);
        }
        return h;
    }

    public static final List<Goal> GOALS = List.of(
            new Goal("shield", "a shield", false, h -> h.count(Items.SHIELD) > 0,
                    "Make a shield (iron + planks): it blocks creeper blasts, arrows and most hits from the front.", () -> Items.SHIELD, 1),
            new Goal("bucket", "a bucket", false, h -> h.count(Items.BUCKET) + h.count(Items.WATER_BUCKET) > 0,
                    "Make a bucket: water stops fall damage and turns lava into obsidian or cobblestone.", () -> Items.BUCKET, 1),
            new Goal("diamonds", "a diamond pickaxe", false, h -> h.pickTier >= 3,
                    "Diamonds next: they're deepest, around Y -59, and need the iron pickaxe. A diamond pickaxe mines obsidian.", () -> Items.DIAMOND_PICKAXE, 1),
            new Goal("enchanting", "an enchanting table", false, h -> h.any("minecraft:enchanting_table"),
                    "Enchanting table (a book, 2 diamonds, 4 obsidian) with 15 bookshelves: better gear for the Nether.", () -> Items.ENCHANTING_TABLE, 1),
            new Goal("portal", "a Nether portal", false, h -> h.placed("minecraft:nether_portal") || h.count(Items.OBSIDIAN) >= 10 && h.count(Items.FLINT_AND_STEEL) > 0,
                    "Nether portal: 10 obsidian in a 4x5 frame and flint and steel. Wear a gold piece so piglins stay calm.", () -> Items.OBSIDIAN, 10),
            new Goal("blaze", "blaze rods", false, h -> h.count(Items.BLAZE_ROD) + h.count(Items.BLAZE_POWDER) > 0,
                    "Find a Nether fortress for blaze rods: they make brewing stands and eyes of ender.", null, 0),
            new Goal("brewing", "a brewing stand", false, h -> h.any("minecraft:brewing_stand"),
                    "Brewing stand: fire resistance and healing potions make the Nether and the End much safer.", () -> Items.BREWING_STAND, 1),
            new Goal("netherite", "netherite gear", false, h -> h.pickTier >= 4 || h.count(Items.NETHERITE_INGOT) > 0,
                    "Netherite: ancient debris around Y 15 in the Nether, 4 scrap + 4 gold per ingot, upgraded at a smithing table.", null, 0),
            new Goal("end", "eyes of ender for the End", false, h -> h.count(Items.ENDER_EYE) >= 12,
                    "The End: 12+ eyes of ender (ender pearl + blaze powder) to find the stronghold and open the portal.", () -> Items.ENDER_EYE, 12),
            // the Create path
            new Goal("c_alloy", "andesite alloy", true, h -> h.count("create:andesite_alloy") >= 8 || h.any("create:shaft", "create:cogwheel"),
                    "Start Create: andesite alloy (andesite + iron nuggets) makes shafts, cogwheels and casings.", () -> item("create:andesite_alloy"), 16),
            new Goal("c_power", "rotational power", true, h -> h.any("create:water_wheel", "create:large_water_wheel", "create:windmill_bearing", "create:steam_engine"),
                    "Power: a water wheel in flowing water (or a windmill) turns shafts. Every machine needs some of its stress capacity.", () -> item("create:water_wheel"), 2),
            new Goal("c_press", "a mechanical press", true, h -> h.any("create:mechanical_press"),
                    "Mechanical press: turns ingots into sheets, which most Create parts need.", () -> item("create:mechanical_press"), 1),
            new Goal("c_mixer", "a mixer and blaze burner", true, h -> h.any("create:mechanical_mixer") && h.any("create:blaze_burner", "create:empty_blaze_burner"),
                    "Mixer over a basin heated by a blaze burner: needed for brass (catch a blaze with an empty blaze burner).", () -> item("create:mechanical_mixer"), 1),
            new Goal("c_brass", "brass", true, h -> h.count("create:brass_ingot") >= 4 || h.any("create:brass_casing"),
                    "Brass: copper + zinc mixed in a heated basin. It unlocks smart chutes, mechanical crafters, arms and trains.", () -> item("create:brass_ingot"), 8),
            new Goal("c_auto", "automation", true, h -> h.any("create:deployer", "create:mechanical_arm", "create:mechanical_crafter"),
                    "Automation: deployers, mechanical arms and crafters turn your machines into factories.", () -> item("create:deployer"), 1),
            new Goal("c_big", "a factory", true, h -> h.any("create:steam_engine") && h.any("create:track_station", "create:mechanical_crafter"),
                    "Go big: steam engines for lots of power, trains to move resources, and full production lines.", () -> item("create:steam_engine"), 1));

    /** The goals not done yet, in order (Create goals only once you have iron tools and Create is installed). */
    public static List<Goal> next(Have h) {
        List<Goal> out = new ArrayList<>();
        boolean createLoaded = net.minecraftforge.fml.ModList.get().isLoaded("create");
        for (Goal g : GOALS) {
            if (g.create() && (!createLoaded || h.pickTier < 2)) continue;
            if (g.makes() != null && g.makes().get() == Items.AIR) continue;
            if (!g.done().test(h)) out.add(g);
        }
        return out;
    }

    /** "Iron age", "Diamond age"... */
    public static String age(Have h) {
        if (h.pickTier >= 4) return "Netherite age";
        if (h.count(Items.ENDER_EYE) >= 12) return "ready for the End";
        if (h.count(Items.BLAZE_ROD) + h.count(Items.BLAZE_POWDER) > 0 || h.placed("minecraft:nether_portal")) return "Nether age";
        if (h.pickTier >= 3) return "Diamond age";
        if (h.pickTier >= 2) return "Iron age";
        if (h.pickTier >= 1) return "Stone age";
        if (h.pickTier >= 0) return "Wood age";
        return "just starting";
    }

    public static String createAge(Have h) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("create")) return "";
        String[] names = {"not started", "andesite", "powered", "pressing", "mixing", "brass", "automation", "factory"};
        String[] keys = {"c_alloy", "c_power", "c_press", "c_mixer", "c_brass", "c_auto", "c_big"};
        int done = 0;
        for (String k : keys) for (Goal g : GOALS) if (g.key().equals(k) && g.done().test(h)) done++;
        return "Create: " + names[Math.min(done, names.length - 1)];
    }

    /** One line: where you are and what's next. */
    public static String summary(BotBrain b, ServerPlayer p) {
        Have h = have(b, p);
        List<Goal> n = next(h);
        String c = createAge(h);
        return "We're in the " + age(h) + (c.isEmpty() ? "" : " (" + c + ")") + "."
                + (n.isEmpty() ? " Nothing left on my list: build something huge!" : " Next: " + String.join(", then ", n.stream().limit(3).map(Goal::name).toList()) + ".");
    }

    private Progression() {}
}
