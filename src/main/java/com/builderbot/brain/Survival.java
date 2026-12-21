package com.builderbot.brain;

import com.builderbot.BotConfig;
import com.builderbot.BuilderBotEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BedItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.ToolActions;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Survival Companion Mode: a behaviour profile on top of the normal bot. It looks at your situation (tools, armor,
 * food, hunger, health, bed, base, time of day, whether you're out in the open, what's in storage) with plain local
 * rules - no AI calls - and picks the most useful next step, using the bot's normal jobs (gathering, crafting,
 * building, hunting, mining, combat). Big or permanent things are asked first; you stay in charge.
 */
public final class Survival {
    public enum Stance { NONE, FOLLOW, GUARD, HOLD }

    public boolean on;
    public Stance stance = Stance.NONE;
    @Nullable public BlockPos holdPos;
    /** Things you said no to, and until when (game time) it won't ask again. */
    private final Map<String, Long> declined = new HashMap<>();
    private long lastPlan, lastCreateTip;
    private long nightWarnedDay = -1;

    // ------------------------------------------------------------------ saving

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("On", on);
        t.putString("Stance", stance.name());
        if (holdPos != null) t.put("Hold", NbtUtils.writeBlockPos(holdPos));
        return t;
    }

    public void load(CompoundTag t) {
        on = t.getBoolean("On");
        try { stance = Stance.valueOf(t.getString("Stance")); } catch (Exception e) { stance = Stance.NONE; }
        holdPos = t.contains("Hold") ? NbtUtils.readBlockPos(t.getCompound("Hold")) : null;
    }

    public void declined(String key, long now, int minutes) { declined.put(key, now + minutes * 1200L); }

    private boolean asked(String key, long now) { Long until = declined.get(key); return until != null && now < until; }

    // ------------------------------------------------------------------ the situation

    /** Everything the plan and the advisor look at, worked out locally. */
    public record Situation(int pick, int axe, int sword, int armor, boolean ironArmorFull, int foodItems, int hunger, float health,
                            boolean bed, boolean base, boolean craftingTable, boolean dusk, boolean night, boolean exposed,
                            double homeDist, boolean createStarted, int ironAround, int coalAround) {}

    public static Situation assess(BotBrain b, ServerPlayer p) {
        BuilderBotEntity bot = b.bot;
        int pick = -1, axe = -1, sword = -1, food = 0;
        boolean bed = p.getRespawnPosition() != null, table = false, create = !bot.getMachines().isEmpty();
        for (ItemStack s : allOf(p)) {
            if (s.isEmpty()) continue;
            int lvl = s.getItem() instanceof TieredItem t ? t.getTier().getLevel() : 0;
            if (s.canPerformAction(ToolActions.PICKAXE_DIG)) pick = Math.max(pick, lvl);
            if (s.canPerformAction(ToolActions.AXE_DIG)) axe = Math.max(axe, lvl);
            if (s.canPerformAction(ToolActions.SWORD_SWEEP) || s.getItem() instanceof net.minecraft.world.item.SwordItem) sword = Math.max(sword, lvl);
            if (goodFood(s)) food += s.getCount();
            if (s.getItem() instanceof BedItem) bed = true;
            if (s.is(Items.CRAFTING_TABLE)) table = true;
            if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace().equals("create")) create = true;
        }
        boolean ironFull = true;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
            if (!atLeastIron(p.getItemBySlot(slot), slot)) ironFull = false;
        ServerLevel l = p.serverLevel();
        long time = l.getDayTime() % 24000L;
        boolean dusk = time >= 11000 && time < 13000, night = time >= 13000 && time < 23200;
        BlockPos at = p.blockPosition();
        double homeDist = bot.hasHome() && bot.getHomeDim() == l.dimension() ? Math.sqrt(bot.getHome().distSqr(at)) : -1;
        boolean exposed = l.dimension() == net.minecraft.world.level.Level.OVERWORLD && l.canSeeSky(at)
                && l.getBrightness(LightLayer.BLOCK, at) < 8 && !(homeDist >= 0 && homeDist < 16);
        int iron = b.count(Items.IRON_INGOT) + Storage.countInStorage(b, Items.IRON_INGOT) + count(p, Items.IRON_INGOT);
        int coal = b.count(Items.COAL) + b.count(Items.CHARCOAL) + Storage.countInStorage(b, Items.COAL) + count(p, Items.COAL);
        return new Situation(pick, axe, sword, p.getArmorValue(), ironFull, food, p.getFoodData().getFoodLevel(), p.getHealth(),
                bed, hasBase(bot), table, dusk, night, exposed, homeDist, create, iron, coal);
    }

    // ------------------------------------------------------------------ steps

    /** One thing worth doing: how urgent, what to say, and the job that does it. */
    public record Step(String key, int urgency, String advice, String say, @Nullable Supplier<Task> job, boolean ask, int retryMinutes) {}

    /** Every useful next step right now, most urgent first. The advisor reads these out; the plan does the first one. */
    public static List<Step> steps(BotBrain b, ServerPlayer p, Situation s) {
        List<Step> out = new ArrayList<>();
        String auto = BotConfig.SURVIVAL_AUTONOMY.get();
        boolean gather = BotConfig.SURVIVAL_GATHER.get(), build = BotConfig.SURVIVAL_BUILD.get();
        boolean full = auto.equals("full"), ask = auto.equals("ask");
        java.util.UUID pid = p.getUUID();

        if (s.health() <= 6 && s.foodItems() == 0)
            out.add(new Step("food", 100, "You're badly hurt and have nothing to eat: food first, then get somewhere safe.",
                    "get you food", () -> feed(b, p), false, 2));
        else if (s.hunger() <= BotConfig.SURVIVAL_HUNGER.get() && s.foodItems() < 4)
            out.add(new Step("food", 90, "You're getting hungry (" + s.hunger() + "/20) and have " + s.foodItems() + " food on you.",
                    "get you food", () -> feed(b, p), false, 3));

        if ((s.dusk() || s.night()) && s.exposed()) {
            if (s.base() && s.homeDist() >= 0 && s.homeDist() < 250)
                out.add(new Step("home", 85, (s.night() ? "It's night" : "Night is coming") + " and you're out in the open: home is "
                        + Places.direction(p.blockPosition(), b.bot.getHome()) + ".", "lead you home",
                        () -> new GuideTask(b.bot.getHome(), "home", pid, true), true, 5));
            else if (build)
                out.add(new Step("shelter", 85, (s.night() ? "It's night" : "Night is coming") + " and you have no shelter nearby.",
                        "build a quick shelter around you", null, !full, 5));
        }

        if (s.pick() < 1 || s.axe() < 1 || s.sword() < 1) {
            String miss = joinMissing(s.pick() < 1 ? "pickaxe" : null, s.axe() < 1 ? "axe" : null, s.sword() < 1 ? "sword" : null);
            boolean wood = b.mayTeleport() || !noWood(b, p), stone = wood && !noStone(b, p); // it can fetch wood from far away now
            if (!wood)
                out.add(new Step("tools", 70, "You need tools, but I can't find any trees within about 100 blocks. "
                        + "Give me some logs and cobblestone, or move somewhere with trees, and I'll make them.", "", null, false, 10));
            else if (!stone)
                out.add(new Step("tools", 70, "You need tools. There are trees but no stone in reach, so I can only make wooden ones until we find stone.",
                        "make you wooden tools", gather ? () -> woodTools(b, p) : null, ask, 5));
            else
                out.add(new Step("tools", 70, "You need stone tools: " + miss + ".", "make you stone tools (" + miss + ")",
                        gather ? () -> starterTools(b, p) : null, ask, 5));
        }
        if (!s.base() && build && !s.night())
            out.add(new Step("base", 60, "You don't have a base yet: a small house with a chest, crafting table, furnace and torches.",
                    "find a good spot for your starter base", null, true, 15));
        if (!s.bed() && !b.mayTeleport() && noWood(b, p))
            out.add(new Step("bed", 50, "You have no bed, and a bed needs 3 wool and 3 planks: there are no trees near here for planks.", "", null, false, 15));
        else if (!s.bed())
            out.add(new Step("bed", 50, "You have no bed or spawn point: if you die you'll respawn far away.",
                    "make you a bed (it needs 3 wool, so it may hunt sheep)",
                    gather ? () -> new FetchTask(Items.WHITE_BED, 1, false, pid).noAi() : null, !full, 15));
        if (s.pick() >= 1 && s.pick() < 2 && !s.night())
            out.add(new Step("iron", 45, "Iron is next: an iron pickaxe and sword (it'll find a safe cave, mine iron and coal and smelt it).",
                    "go on an iron run for your iron pickaxe and sword", gather ? () -> ironTools(b, p) : null, !full, 15));
        if (s.pick() >= 2 && !s.ironArmorFull() && !s.night())
            out.add(new Step("armor", 40, "Iron armor would make you much safer (you're at " + s.armor() + " armor points).",
                    "make you iron armor", gather ? () -> ironArmor(b, p) : null, !full, 15));
        if (s.base() && build) {
            int dark = LightTask.darkSpots(b, b.bot.getHome(), BotConfig.SURVIVAL_LIGHT_RADIUS.get()).size();
            int torches = Math.min(BotConfig.SURVIVAL_MAX_TORCHES.get(), (dark + 199) / 200 + (dark > 0 ? 1 : 0));
            if (dark >= 3)
                out.add(new Step("light", 35, "About " + torches + " torches would stop mobs spawning on the open ground around your base.",
                        "light up the base (about " + torches + " torches)", () -> new LightTask(b.bot.getHome(), BotConfig.SURVIVAL_LIGHT_RADIUS.get()), !full, 20));
        }
        // the long game: diamonds, enchanting, the Nether... and the Create path (from what's actually on hand)
        if (s.pick() >= 2 && !s.night()) {
            Progression.Have h = Progression.have(b, p);
            boolean vanilla = false, create = false;
            for (Progression.Goal g : Progression.next(h)) {
                if (g.create() ? create : vanilla) continue;
                if (g.create()) create = true; else vanilla = true;
                Supplier<Task> job = gather && g.makes() != null ? () -> new FetchTask(g.makes().get(), g.count(), false, pid).noAi() : null;
                out.add(new Step("goal_" + g.key(), g.create() ? 28 : 30, g.advice(),
                        g.makes() == null ? "" : "make " + (g.count() > 1 ? g.count() + " " : "") + BotBrain.name(g.makes().get()).toLowerCase(), job, !full, 20));
                if (vanilla && create) break;
            }
        }
        out.sort((x, y) -> y.urgency() - x.urgency());
        return out;
    }

    private List<Step> lastAdvice = List.of();
    private long lastAdviceTime;

    /** "1", "2", "3": do that suggestion from the last "what should I do next". */
    public boolean choose(BotBrain b, ServerPlayer p, int n) {
        if (lastAdvice.isEmpty() || b.level().getGameTime() - lastAdviceTime > 6000 || n < 1 || n > lastAdvice.size()) return false;
        Step x = lastAdvice.get(n - 1);
        switch (x.key()) {
            case "shelter" -> offerShelter(b, p, false);
            case "base" -> offerBase(b, p);
            default -> {
                if (x.job() == null) { b.say(x.advice()); return true; }
                run(b, p, x);
            }
        }
        return true;
    }

    /** "What should I do next?" - the top three, with how the bot can help. */
    public static void advise(BotBrain b, ServerPlayer p) {
        Situation s = assess(b, p);
        List<Step> st = steps(b, p, s);
        Survival sv = b.bot.survival();
        sv.lastAdvice = new ArrayList<>(st.subList(0, Math.min(3, st.size())));
        sv.lastAdviceTime = b.level().getGameTime();
        if (st.isEmpty()) {
            b.say("You're in good shape: tools, armor, food, a bed and a base. Time to build something big - try a Create machine or a farm.");
            return;
        }
        StringBuilder sb = new StringBuilder("Here's what I'd do next:");
        int n = 0;
        for (Step x : st) {
            if (n++ >= 3) break;
            sb.append("\n").append(n).append(". ").append(x.advice());
            if (!x.say().isEmpty()) sb.append(" (I can ").append(x.say()).append(")");
        }
        sb.append("\nSay 1, 2 or 3 and I'll do that one.");
        if (!b.bot.survival().on) sb.append(" Or say \"help me survive\" and I'll take care of these with you.");
        b.say(sb.toString());
    }

    // ------------------------------------------------------------------ the plan

    /** Called when idle with survival mode on: do (or offer) the most useful thing. Local rules only. */
    public void plan(BotBrain b, ServerPlayer p) {
        long now = b.level().getGameTime();
        if (now - lastPlan < 200 || b.hasProposal()) return;
        lastPlan = now;
        if (p.level() != b.level() || p.isCreative() || p.isSpectator()) return;
        Situation s = assess(b, p);
        // stay put while holding or guarding unless it's food or shelter
        boolean nearOnly = stance == Stance.HOLD || stance == Stance.GUARD;
        for (Step x : steps(b, p, s)) {
            if (asked(x.key(), now)) continue;
            if (nearOnly && !(x.key().equals("food") || x.key().equals("shelter") || x.key().equals("home"))) continue;
            if (x.key().equals("create")) {
                if (now - lastCreateTip > 72000) { lastCreateTip = now; b.say(x.advice()); }
                continue;
            }
            if (x.key().equals("shelter")) { offerShelter(b, p, x.ask()); return; }
            if (x.key().equals("base")) { offerBase(b, p); return; }
            if (x.job() == null) continue;
            if (x.ask()) {
                b.propose(x.key(), x.advice() + " Want me to " + x.say() + "?", () -> run(b, p, x));
                declined(x.key(), now, x.retryMinutes()); // don't nag: ask again later even if ignored
            } else {
                declined(x.key(), now, x.retryMinutes());
                run(b, p, x);
            }
            return;
        }
        // nothing to do: a once-a-night heads-up
        long day = b.level().getDayTime() / 24000L;
        if (s.dusk() && nightWarnedDay != day) { nightWarnedDay = day; b.say("Sun's going down. I'll stay close."); }
    }

    private static void run(BotBrain b, ServerPlayer p, Step x) {
        Task t = x.job().get();
        if (t == null) { b.say("I couldn't find a way to do that right now."); return; }
        b.start(t, p.getUUID());
        b.say("OK, I'll " + x.say() + ".");
    }

    // ------------------------------------------------------------------ jobs

    /** Food: from its own pockets, then storage or something to cook, then a hunt (never the last two of a kind). */
    @Nullable
    public static Task feed(BotBrain b, ServerPlayer p) {
        ItemStack best = ItemStack.EMPTY;
        int bestN = 0;
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (!goodFood(s)) continue;
            int n = s.getItem().getFoodProperties(s, null).getNutrition();
            if (n > bestN) { bestN = n; best = s; }
        }
        if (!best.isEmpty()) return new GiveTask(best.getItem(), Math.min(best.getCount(), 8), p.getUUID());
        Item stored = Pantry.pick(b);
        if (stored != null) return new FetchTask(stored, 8, false, p.getUUID()).noAi();
        if (!BotConfig.SURVIVAL_GATHER.get()) return null;
        Object[][] animals = {{EntityType.COW, Items.COOKED_BEEF}, {EntityType.PIG, Items.COOKED_PORKCHOP},
                {EntityType.SHEEP, Items.COOKED_MUTTON}, {EntityType.CHICKEN, Items.COOKED_CHICKEN}};
        for (Object[] a : animals) {
            @SuppressWarnings("unchecked") EntityType<? extends Animal> type = (EntityType<? extends Animal>) a[0];
            int n = b.level().getEntities(type, new AABB(b.bot.blockPosition()).inflate(48), e -> e.isAlive() && !e.isBaby()).size();
            if (n >= 3) return new FetchTask((Item) a[1], Math.min(4, n - 2), false, p.getUUID()).noAi();
        }
        if (b.scan().farSources(Items.SWEET_BERRIES, b.bot.blockPosition(), 4).size() > 0)
            return new FetchTask(Items.SWEET_BERRIES, 12, false, p.getUUID()).noAi();
        if (b.mayTeleport()) return new FetchTask(Items.COOKED_BEEF, 6, false, p.getUUID()).noAi(); // no animals here: a trip to where they are
        b.say("I can't find food around here: no spare animals (I leave at least two of each) and nothing in storage.");
        return null;
    }

    /** Get Me Started: its own stone pickaxe, then stone tools and a crafting table for you (only what you're missing). */
    public static Task starterTools(BotBrain b, ServerPlayer p) {
        java.util.UUID pid = p.getUUID();
        List<Supplier<Task>> steps = new ArrayList<>();
        steps.add(() -> b.count(Items.STONE_PICKAXE) + b.count(Items.IRON_PICKAXE) + b.count(Items.DIAMOND_PICKAXE) > 0 ? null : new ObtainTask(Items.STONE_PICKAXE, 1).noAi());
        steps.add(() -> assess(b, p).pick() >= 1 ? null : new FetchTask(Items.STONE_PICKAXE, 1, false, pid).noAi());
        steps.add(() -> assess(b, p).axe() >= 1 ? null : new FetchTask(Items.STONE_AXE, 1, false, pid).noAi());
        steps.add(() -> assess(b, p).sword() >= 1 ? null : new FetchTask(Items.STONE_SWORD, 1, false, pid).noAi());
        steps.add(() -> b.bot.hasHome() || assess(b, p).craftingTable() ? null : new FetchTask(Items.CRAFTING_TABLE, 1, false, pid).noAi());
        return new SequenceTask("getting you started (stone tools)", steps);
    }

    public static Task woodTools(BotBrain b, ServerPlayer p) {
        java.util.UUID pid = p.getUUID();
        List<Supplier<Task>> steps = new ArrayList<>();
        steps.add(() -> assess(b, p).pick() >= 0 ? null : new FetchTask(Items.WOODEN_PICKAXE, 1, false, pid).noAi());
        steps.add(() -> assess(b, p).axe() >= 0 ? null : new FetchTask(Items.WOODEN_AXE, 1, false, pid).noAi());
        steps.add(() -> assess(b, p).sword() >= 0 ? null : new FetchTask(Items.WOODEN_SWORD, 1, false, pid).noAi());
        return new SequenceTask("making you wooden tools", steps);
    }

    public static Task ironTools(BotBrain b, ServerPlayer p) {
        java.util.UUID pid = p.getUUID();
        List<Supplier<Task>> steps = new ArrayList<>();
        steps.add(() -> assess(b, p).pick() >= 2 ? null : new FetchTask(Items.IRON_PICKAXE, 1, false, pid).noAi());
        steps.add(() -> assess(b, p).sword() >= 2 ? null : new FetchTask(Items.IRON_SWORD, 1, false, pid).noAi());
        return new SequenceTask("iron run (pickaxe and sword)", steps);
    }

    public static Task ironArmor(BotBrain b, ServerPlayer p) {
        java.util.UUID pid = p.getUUID();
        List<Supplier<Task>> steps = new ArrayList<>();
        Object[][] pieces = {{EquipmentSlot.CHEST, Items.IRON_CHESTPLATE}, {EquipmentSlot.HEAD, Items.IRON_HELMET},
                {EquipmentSlot.LEGS, Items.IRON_LEGGINGS}, {EquipmentSlot.FEET, Items.IRON_BOOTS}};
        for (Object[] pc : pieces) {
            EquipmentSlot slot = (EquipmentSlot) pc[0];
            Item it = (Item) pc[1];
            steps.add(() -> atLeastIron(p.getItemBySlot(slot), slot) || count(p, it) > 0 ? null : new FetchTask(it, 1, false, pid).noAi());
        }
        return new SequenceTask("making you iron armor", steps);
    }

    /** A small hut around you for the night: 3x3 inside, a torch, walls of whatever it has most of. Asked first. */
    public static void offerShelter(BotBrain b, ServerPlayer p, boolean ask) {
        BlockPos c = p.blockPosition();
        BlockState wall = Blocks.DIRT.defaultBlockState();
        int best = 0;
        for (Item it : new Item[]{Items.COBBLESTONE, Items.OAK_PLANKS, Items.SPRUCE_PLANKS, Items.BIRCH_PLANKS, Items.DIRT}) {
            int n = b.count(it);
            if (n > best && it instanceof net.minecraft.world.item.BlockItem bi) { best = n; wall = bi.getBlock().defaultBlockState(); }
        }
        List<BuildTask.Placement> pl = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            boolean edge = Math.abs(dx) == 2 || Math.abs(dz) == 2;
            for (int y = 0; y <= 3; y++) {
                BlockPos q = c.offset(dx, y, dz);
                if (y == 3) pl.add(new BuildTask.Placement(q, wall, null));
                else if (edge) pl.add(new BuildTask.Placement(q, wall, null));
                else if (y < 2 && !(dx == 0 && dz == 0)) pl.add(new BuildTask.Placement(q, Blocks.AIR.defaultBlockState(), null));
            }
            if (!edge && Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && b.level().getBlockState(c.offset(dx, -1, dz)).canBeReplaced())
                pl.add(new BuildTask.Placement(c.offset(dx, -1, dz), wall, null));
        }
        pl.add(new BuildTask.Placement(c.offset(-1, 0, -1), Blocks.TORCH.defaultBlockState(), null));
        String what = wall.getBlock().getName().getString().toLowerCase();
        if (!ask) {
            b.start(new BuildTask("night shelter", pl, b), p.getUUID());
            b.say("Night's coming: building a quick " + what + " shelter around you. Stay put!");
            return;
        }
        b.setPreview("night shelter", pl, null, p.getUUID());
        b.propose("shelter", "Night's coming and you're out in the open. Want a quick " + what + " shelter right here? (the outline is showing)",
                () -> b.confirmPreview(p));
        b.bot.survival().declined("shelter", b.level().getGameTime(), 5);
    }

    /** Starter base: find a flat dry spot near you and show the house there. Always asks; "base here" picks your spot instead. */
    public static void offerBase(BotBrain b, ServerPlayer p) {
        BlockPos spot = flatSpot(b.level(), p.blockPosition(), b);
        b.bot.survival().declined("base", b.level().getGameTime(), 15);
        if (spot == null) {
            b.say("I couldn't find a flat dry spot for a base nearby. Stand where you want it and say \"base here\".");
            return;
        }
        proposeBaseAt(b, p, spot, directionTo(p.blockPosition(), spot));
    }

    public static void proposeBaseAt(BotBrain b, ServerPlayer p, BlockPos center, Direction facing) {
        BlockPos origin = center.relative(facing.getOpposite(), 3).relative(facing.getCounterClockWise(), 3);
        List<BuildTask.Placement> pl = Designs.build("house", origin, facing);
        b.setPreview("starter base", pl, null, p.getUUID());
        b.propose("base", "How about your starter base here: " + Places.direction(p.blockPosition(), center)
                + " (a 7x7 house with a door, chest, crafting table, furnace and torches)? The outline is showing. "
                + "Say yes, or stand somewhere else and say \"base here\".", () -> {
            if (b.confirmPreview(p)) {
                b.bot.setHome(center);
                BlockPos mn = pl.stream().map(BuildTask.Placement::pos).reduce((a, c) -> new BlockPos(Math.min(a.getX(), c.getX()), Math.min(a.getY(), c.getY()), Math.min(a.getZ(), c.getZ()))).orElse(center);
                BlockPos mx = pl.stream().map(BuildTask.Placement::pos).reduce((a, c) -> new BlockPos(Math.max(a.getX(), c.getX()), Math.max(a.getY(), c.getY()), Math.max(a.getZ(), c.getZ()))).orElse(center);
                b.bot.getZones().removeIf(z -> z.name().equals("home"));
                b.bot.getZones().add(Storage.Zone.of("home", mn, mx));
                b.say("This is home now. The chest in the house is mine to use for storage.");
            }
        });
    }

    @Nullable
    static BlockPos flatSpot(ServerLevel l, BlockPos from, BotBrain b) {
        BlockPos best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int r = 6; r <= 32; r += 2)
            for (int a = 0; a < 24; a++) {
                double ang = a * Math.PI / 12;
                int cx = from.getX() + (int) Math.round(Math.cos(ang) * r), cz = from.getZ() + (int) Math.round(Math.sin(ang) * r);
                if (!l.hasChunk(cx >> 4, cz >> 4)) continue;
                int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                boolean ok = true;
                for (int dx = -4; dx <= 4 && ok; dx++) for (int dz = -4; dz <= 4 && ok; dz++) {
                    int x = cx + dx, z = cz + dz, y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockPos ground = new BlockPos(x, y - 1, z);
                    BlockState g = l.getBlockState(ground);
                    if (!l.getFluidState(ground).isEmpty() || !l.getFluidState(ground.above()).isEmpty() || !WorldScan.isNaturalTerrain(g)
                            || !com.builderbot.Protection.botMayEdit(l, ground, b.bot)) ok = false;
                    lo = Math.min(lo, y); hi = Math.max(hi, y);
                }
                if (!ok || hi - lo > 2) continue;
                int score = (hi - lo) * 20 + r;
                if (score < bestScore) { bestScore = score; best = new BlockPos(cx, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz), cz); }
            }
        return best;
    }

    static Direction directionTo(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        return Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
    }

    // ------------------------------------------------------------------ helpers

    /** A real base: you set a home area or showed it chests (where the bot was first placed doesn't count). */
    public static boolean hasBase(BuilderBotEntity bot) {
        return bot.getZones().stream().anyMatch(z -> z.name().equals("home")) || !bot.getChests().isEmpty();
    }

    /** No trees within reach and no wood anywhere it can use (a flat world, a desert...). */
    static boolean noWood(BotBrain b, ServerPlayer p) {
        // any wood from any mod: logs or planks on hand, in the bot, or in storage
        for (ItemStack s : allOf(p)) if (s.is(net.minecraft.tags.ItemTags.LOGS) || s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(Items.STICK)) return false;
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.is(net.minecraft.tags.ItemTags.LOGS) || s.is(net.minecraft.tags.ItemTags.PLANKS)) return false;
        }
        for (Item it : new Item[]{Items.OAK_LOG, Items.SPRUCE_LOG, Items.BIRCH_LOG, Items.JUNGLE_LOG, Items.OAK_PLANKS, Items.SPRUCE_PLANKS})
            if (Storage.countInStorage(b, it) > 0) return false;
        return !b.scan().anyTreeNearby(b.bot.blockPosition(), 8);
    }

    /** No stone within reach and none on hand (cobblestone, or deepslate/blackstone that work the same). */
    static boolean noStone(BotBrain b, ServerPlayer p) {
        for (Item it : new Item[]{Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.BLACKSTONE})
            if (b.count(it) > 0 || count(p, it) > 0 || Storage.countInStorage(b, it) > 0) return false;
        for (Item it : new Item[]{Items.COBBLESTONE, Items.STONE, Items.COBBLED_DEEPSLATE})
            if (!b.scan().farSources(it, b.bot.blockPosition(), 6).isEmpty()) return false;
        return true;
    }

    static boolean goodFood(ItemStack s) {
        if (s.isEmpty() || !s.isEdible()) return false;
        if (s.is(Items.ROTTEN_FLESH) || s.is(Items.SPIDER_EYE) || s.is(Items.POISONOUS_POTATO) || s.is(Items.PUFFERFISH)
                || s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE) || s.is(Items.CHORUS_FRUIT)) return false;
        FoodProperties f = s.getItem().getFoodProperties(s, null);
        return f != null && f.getNutrition() >= 2;
    }

    static boolean atLeastIron(ItemStack s, EquipmentSlot slot) {
        if (!(s.getItem() instanceof ArmorItem a)) return false;
        int iron = switch (slot) { case HEAD, FEET -> 2; case CHEST -> 6; default -> 5; };
        return a.getDefense() >= iron;
    }

    static int count(ServerPlayer p, Item it) {
        int n = 0;
        for (ItemStack s : allOf(p)) if (s.is(it)) n += s.getCount();
        return n;
    }

    private static List<ItemStack> allOf(ServerPlayer p) {
        List<ItemStack> l = new ArrayList<>(p.getInventory().items);
        l.addAll(p.getInventory().offhand);
        return l;
    }

    private static String joinMissing(String... parts) {
        List<String> l = new ArrayList<>();
        for (String s : parts) if (s != null) l.add(s);
        return String.join(", ", l);
    }
}
