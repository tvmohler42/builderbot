package com.builderbot.test;

import com.builderbot.BuilderBotEntity;
import com.builderbot.BuilderBotMod;
import com.builderbot.brain.AreaJobs;
import com.builderbot.brain.BuildTask;
import com.builderbot.brain.DepositTask;
import com.builderbot.brain.Facts;
import com.builderbot.brain.Knowledge;
import com.builderbot.brain.LightTask;
import com.builderbot.brain.ObtainTask;
import com.builderbot.brain.Planner;
import com.builderbot.brain.Progression;
import com.builderbot.brain.Recipes;
import com.builderbot.brain.Survival;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/**
 * The big in-game test suite, run on a real Minecraft server in CI (./gradlew runGameTestServer). Every test is its
 * own batch (so bots can't wander into each other's tests). Arena: 33x14x33, stone floor at y 0-1, ground level y 2.
 */
@GameTestHolder(BuilderBotMod.MODID)
@PrefixGameTestTemplate(false)
public class BotGameTests {
    private static final int G = 3; // ground level inside the arena (the template sits one block up: floor is rel y 1-2)

    // ================================================================ helpers

    private static BlockPos at(int x, int y, int z) { return new BlockPos(x, G + y, z); }

    private static BuilderBotEntity bot(GameTestHelper h) {
        BuilderBotEntity bot = h.spawn(BuilderBotMod.BOT.get(), at(16, 0, 16));
        bot.setPersistenceRequired();
        return bot;
    }

    private static void give(BuilderBotEntity bot, Item it, int n) { bot.botBrain().add(new ItemStack(it, n)); }

    private static String doing(BuilderBotEntity bot) {
        return bot.botBrain().chain() + "; last trouble: " + bot.botBrain().lastFailure + "; has: " + held(bot);
    }

    private static String held(BuilderBotEntity bot) {
        var inv = bot.botBrain().inv();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty()) sb.append(inv.getItem(i).getCount()).append(' ').append(inv.getItem(i).getItem()).append(", ");
        return sb.toString();
    }

    private static void want(GameTestHelper h, BuilderBotEntity bot, Item it, int n) {
        bot.botBrain().start(new ObtainTask(it, n), (UUID) null);
        h.succeedWhen(() -> {
            int have = bot.botBrain().count(it);
            if (have < n) h.fail("has " + have + "/" + n + " " + it + "; doing: " + doing(bot));
        });
    }

    private static void tree(GameTestHelper h, int x, int z) {
        for (int y = 0; y < 5; y++) h.setBlock(at(x, y, z), Blocks.OAK_LOG);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int y = 3; y <= 5; y++) {
            if (dx == 0 && dz == 0 && y < 5) continue;
            if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
            h.setBlock(at(x + dx, y, z + dz), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false));
        }
    }

    private static List<Mob> animals(GameTestHelper h, EntityType<? extends Mob> type, int n, int x, int z) {
        List<Mob> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            Mob m = h.spawn(type, at(x + (i % 3), 0, z + (i / 3)));
            m.setNoAi(true);
            m.setPersistenceRequired();
            out.add(m);
        }
        return out;
    }

    /** An ore pocket: ore blocks set into a stone wall, one face exposed. */
    private static void oreWall(GameTestHelper h, Block ore, int n, int x, int z) {
        for (int i = 0; i < 6; i++) for (int y = 0; y < 3; y++) h.setBlock(at(x + i, y, z), Blocks.STONE);
        for (int i = 0; i < n; i++) h.setBlock(at(x + i, 1, z), ore);
    }

    private static ServerPlayer player(GameTestHelper h) {
        // Minecraft's mock player crashes on a headless test server (no network channel), so use a Forge fake player
        ServerPlayer p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "tester" + (int) (Math.random() * 10000)));
        p.getInventory().clearContent();
        p.getFoodData().setFoodLevel(20);
        p.setHealth(20);
        net.minecraft.world.phys.Vec3 v = h.absoluteVec(net.minecraft.world.phys.Vec3.atBottomCenterOf(at(14, 0, 16)));
        p.moveTo(v.x, v.y, v.z, 0, 0);
        return p;
    }

    private static void check(GameTestHelper h, boolean ok, String what) {
        if (!ok) h.fail(what);
    }

    // ================================================================ crafting from what it has

    @GameTest(template = "arena", batch = "bed_materials", timeoutTicks = 600)
    public static void bedFromMaterials(GameTestHelper h) {
        var b = bot(h); give(b, Items.WHITE_WOOL, 3); give(b, Items.OAK_PLANKS, 3); want(h, b, Items.WHITE_BED, 1);
    }

    @GameTest(template = "arena", batch = "iron_pick_ingots", timeoutTicks = 600)
    public static void ironPickaxeFromIngots(GameTestHelper h) {
        var b = bot(h); give(b, Items.IRON_INGOT, 3); give(b, Items.OAK_PLANKS, 2); want(h, b, Items.IRON_PICKAXE, 1);
    }

    @GameTest(template = "arena", batch = "iron_pick_raw", timeoutTicks = 2400)
    public static void ironPickaxeFromRawIron(GameTestHelper h) {
        var b = bot(h); give(b, Items.RAW_IRON, 3); give(b, Items.COAL, 4); give(b, Items.OAK_PLANKS, 4); give(b, Items.COBBLESTONE, 16);
        want(h, b, Items.IRON_PICKAXE, 1);
    }

    @GameTest(template = "arena", batch = "furnace", timeoutTicks = 600)
    public static void furnaceFromCobblestone(GameTestHelper h) {
        var b = bot(h); give(b, Items.COBBLESTONE, 8); want(h, b, Items.FURNACE, 1);
    }

    @GameTest(template = "arena", batch = "shield", timeoutTicks = 600)
    public static void shield(GameTestHelper h) {
        var b = bot(h); give(b, Items.IRON_INGOT, 1); give(b, Items.OAK_PLANKS, 6); want(h, b, Items.SHIELD, 1);
    }

    @GameTest(template = "arena", batch = "bucket", timeoutTicks = 600)
    public static void bucket(GameTestHelper h) {
        var b = bot(h); give(b, Items.IRON_INGOT, 3); want(h, b, Items.BUCKET, 1);
    }

    @GameTest(template = "arena", batch = "chestplate", timeoutTicks = 600)
    public static void ironChestplate(GameTestHelper h) {
        var b = bot(h); give(b, Items.IRON_INGOT, 8); want(h, b, Items.IRON_CHESTPLATE, 1);
    }

    @GameTest(template = "arena", batch = "bread", timeoutTicks = 600)
    public static void breadFromWheat(GameTestHelper h) {
        var b = bot(h); give(b, Items.WHEAT, 3); want(h, b, Items.BREAD, 1);
    }

    @GameTest(template = "arena", batch = "torches", timeoutTicks = 600)
    public static void torchesFromCoalAndSticks(GameTestHelper h) {
        var b = bot(h); give(b, Items.COAL, 1); give(b, Items.STICK, 1); want(h, b, Items.TORCH, 4);
    }

    @GameTest(template = "arena", batch = "enchanting", timeoutTicks = 600)
    public static void enchantingTable(GameTestHelper h) {
        var b = bot(h); give(b, Items.BOOK, 1); give(b, Items.DIAMOND, 2); give(b, Items.OBSIDIAN, 4); want(h, b, Items.ENCHANTING_TABLE, 1);
    }

    // ================================================================ gathering from the world

    @GameTest(template = "arena", batch = "bed_tree_sheep", timeoutTicks = 4800)
    public static void bedFromTreeAndSheep(GameTestHelper h) {
        var b = bot(h); tree(h, 5, 5); tree(h, 27, 5); animals(h, EntityType.SHEEP, 6, 5, 25); want(h, b, Items.WHITE_BED, 1);
    }

    @GameTest(template = "arena", batch = "stone_pick_nothing", timeoutTicks = 4800)
    public static void stonePickaxeFromNothing(GameTestHelper h) {
        var b = bot(h); tree(h, 5, 5); tree(h, 27, 27); want(h, b, Items.STONE_PICKAXE, 1);
    }

    @GameTest(template = "arena", batch = "crafting_table", timeoutTicks = 2400)
    public static void craftingTableFromTree(GameTestHelper h) {
        var b = bot(h); tree(h, 6, 6); want(h, b, Items.CRAFTING_TABLE, 1);
    }

    @GameTest(template = "arena", batch = "chest", timeoutTicks = 2400)
    public static void chestFromTree(GameTestHelper h) {
        var b = bot(h); tree(h, 6, 6); want(h, b, Items.CHEST, 1);
    }

    @GameTest(template = "arena", batch = "charcoal_torches", timeoutTicks = 4800)
    public static void torchesFromTreeAndStone(GameTestHelper h) {
        var b = bot(h); tree(h, 6, 6); tree(h, 26, 6); give(b, Items.COBBLESTONE, 8); want(h, b, Items.TORCH, 4);
    }

    @GameTest(template = "arena", batch = "food_cows", timeoutTicks = 3000)
    public static void cookedBeefFromCows(GameTestHelper h) {
        var b = bot(h); give(b, Items.COAL, 4); give(b, Items.COBBLESTONE, 16); animals(h, EntityType.COW, 6, 5, 25); want(h, b, Items.COOKED_BEEF, 1);
    }

    @GameTest(template = "arena", batch = "food_chickens", timeoutTicks = 3000)
    public static void cookedChickenFromChickens(GameTestHelper h) {
        var b = bot(h); give(b, Items.COAL, 4); give(b, Items.COBBLESTONE, 16); animals(h, EntityType.CHICKEN, 6, 5, 25); want(h, b, Items.COOKED_CHICKEN, 1);
    }

    @GameTest(template = "arena", batch = "keeps_two", timeoutTicks = 800)
    public static void leavesTheLastTwoAnimals(GameTestHelper h) {
        var b = bot(h);
        var cows = animals(h, EntityType.COW, 2, 5, 25);
        b.botBrain().start(new ObtainTask(Items.BEEF, 1), (UUID) null);
        h.runAfterDelay(500, () -> {
            long alive = cows.stream().filter(Mob::isAlive).count();
            check(h, alive == 2, "it killed one of the last two cows (" + alive + " left)");
            h.succeed();
        });
    }

    // ================================================================ mining and tool tiers

    @GameTest(template = "arena", batch = "mine_iron", timeoutTicks = 2400)
    public static void minesIronOreWithStonePickaxe(GameTestHelper h) {
        var b = bot(h); give(b, Items.STONE_PICKAXE, 1); oreWall(h, Blocks.IRON_ORE, 3, 10, 6); want(h, b, Items.RAW_IRON, 3);
    }

    @GameTest(template = "arena", batch = "mine_coal", timeoutTicks = 2400)
    public static void minesCoal(GameTestHelper h) {
        var b = bot(h); give(b, Items.WOODEN_PICKAXE, 1); oreWall(h, Blocks.COAL_ORE, 3, 10, 6); want(h, b, Items.COAL, 3);
    }

    /** Only a stone pickaxe, diamonds in reach: it has to make an iron pickaxe first (iron ore + coal are there). */
    @GameTest(template = "arena", batch = "tier_diamond", timeoutTicks = 6000)
    public static void makesIronPickaxeBeforeDiamonds(GameTestHelper h) {
        var b = bot(h);
        give(b, Items.STONE_PICKAXE, 1); give(b, Items.OAK_PLANKS, 8); give(b, Items.COBBLESTONE, 16); give(b, Items.COAL, 4);
        oreWall(h, Blocks.IRON_ORE, 3, 10, 6);
        oreWall(h, Blocks.DIAMOND_ORE, 2, 10, 26);
        want(h, b, Items.DIAMOND, 2);
    }

    // ================================================================ storage

    @GameTest(template = "arena", batch = "uses_chest", timeoutTicks = 1200)
    public static void craftsFromApprovedChest(GameTestHelper h) {
        var b = bot(h);
        BlockPos rel = at(20, 0, 16);
        h.setBlock(rel, Blocks.CHEST);
        ChestBlockEntity chest = (ChestBlockEntity) h.getBlockEntity(rel);
        chest.setItem(0, new ItemStack(Items.WHITE_WOOL, 3));
        chest.setItem(1, new ItemStack(Items.OAK_PLANKS, 3));
        b.getChests().add(h.absolutePos(rel));
        want(h, b, Items.WHITE_BED, 1);
    }

    @GameTest(template = "arena", batch = "deposit", timeoutTicks = 1200)
    public static void depositsIntoChest(GameTestHelper h) {
        var b = bot(h);
        BlockPos rel = at(20, 0, 16);
        h.setBlock(rel, Blocks.CHEST);
        b.getChests().add(h.absolutePos(rel));
        give(b, Items.COBBLESTONE, 40);
        b.botBrain().start(new DepositTask(new java.util.HashMap<>(java.util.Map.of(Items.COBBLESTONE, 40))), (UUID) null);
        h.succeedWhen(() -> {
            ChestBlockEntity c = (ChestBlockEntity) h.getBlockEntity(rel);
            int n = 0;
            for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(Items.COBBLESTONE)) n += c.getItem(i).getCount();
            check(h, n >= 40, "chest has " + n + "/40 cobblestone; doing: " + doing(b));
        });
    }

    // ================================================================ building and area jobs

    @GameTest(template = "arena", batch = "area_clear_floor", timeoutTicks = 2400)
    public static void clearsAndFloorsAnArea(GameTestHelper h) {
        var b = bot(h);
        ServerPlayer p = player(h);
        for (int x = 12; x <= 16; x++) for (int z = 14; z <= 18; z++) h.setBlock(at(x, 0, z), Blocks.DIRT);
        give(b, Items.COBBLESTONE, 64);
        give(b, Items.STONE_PICKAXE, 1);
        give(b, Items.STONE_SHOVEL, 1);
        Object plan = AreaJobs.plan("clear out a 5 by 5 area and fill it with cobblestone", p, b.botBrain());
        if (!(plan instanceof AreaJobs.Job job)) { h.fail("couldn't plan the area job: " + plan); return; }
        b.botBrain().start(new BuildTask(job.name(), job.placements(), b.botBrain()), (UUID) null);
        h.succeedWhen(() -> {
            for (BuildTask.Placement pl : job.placements())
                if (h.getLevel().getBlockState(pl.pos()).getBlock() != pl.state().getBlock()
                        && !(pl.state().isAir() && h.getLevel().getBlockState(pl.pos()).canBeReplaced())) // water flowing in is fine
                    h.fail("block at " + pl.pos() + " is " + h.getLevel().getBlockState(pl.pos()).getBlock() + ", wanted " + pl.state().getBlock() + "; doing: " + doing(b));
        });
    }

    @GameTest(template = "arena", batch = "swap_wood", timeoutTicks = 1200)
    public static void swapsWoodItCantGet(GameTestHelper h) {
        var b = bot(h);
        give(b, Items.BIRCH_PLANKS, 9);
        List<BuildTask.Placement> pl = new java.util.ArrayList<>();
        for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) pl.add(new BuildTask.Placement(h.absolutePos(at(10 + x, 0, 10 + z)), Blocks.CRIMSON_PLANKS.defaultBlockState(), null));
        b.botBrain().start(new BuildTask("swap test", pl, b.botBrain()), (UUID) null);
        b.botBrain().localOnly = true; // no trips to a far dark forest: it has to make do with what it has
        h.succeedWhen(() -> {
            for (BuildTask.Placement x : pl) {
                Block got = h.getLevel().getBlockState(x.pos()).getBlock();
                if (got != Blocks.BIRCH_PLANKS) h.fail("expected birch planks swapped in at " + x.pos() + ", found " + got + "; doing: " + doing(b));
            }
        });
    }

    @GameTest(template = "arena", batch = "shelter", timeoutTicks = 2400)
    public static void buildsANightShelter(GameTestHelper h) {
        var b = bot(h);
        ServerPlayer p = player(h);
        give(b, Items.DIRT, 64); give(b, Items.TORCH, 2);
        Survival.offerShelter(b.botBrain(), p, false);
        BlockPos c = p.blockPosition();
        h.succeedWhen(() -> {
            int walls = 0;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                if ((Math.abs(dx) == 2 || Math.abs(dz) == 2) && h.getLevel().getBlockState(c.offset(dx, 1, dz)).is(Blocks.DIRT)) walls++;
            check(h, walls >= 16 && h.getLevel().getBlockState(c.offset(0, 3, 0)).is(Blocks.DIRT), "shelter has " + walls + "/16 wall blocks; doing: " + doing(b));
        });
    }

    @GameTest(template = "arena", batch = "lights", timeoutTicks = 2400)
    public static void lightsUpDarkGround(GameTestHelper h) {
        var b = bot(h);
        give(b, Items.TORCH, 16);
        BlockPos center = h.absolutePos(at(16, 0, 16));
        b.botBrain().start(new LightTask(center, 8), (UUID) null);
        h.succeedWhen(() -> {
            int dark = LightTask.darkSpots(b.botBrain(), center, 8).size();
            int torches = 16 - b.botBrain().count(Items.TORCH);
            check(h, dark == 0, dark + " dark spots left after placing " + torches + " torches; doing: " + doing(b));
            check(h, torches <= 6, "used " + torches + " torches for a 17x17 area (too many)");
        });
    }

    // ================================================================ danger

    @GameTest(template = "arena", batch = "lava", timeoutTicks = 600)
    public static void getsOutOfLava(GameTestHelper h) {
        for (int x = 14; x <= 18; x++) for (int z = 14; z <= 18; z++) { h.setBlock(at(x, -1, z), Blocks.LAVA); }
        BuilderBotEntity b = h.spawn(BuilderBotMod.BOT.get(), at(16, -1, 16));
        h.succeedWhen(() -> check(h, !b.isInLava() && b.isAlive(), "still in lava (health " + b.getHealth() + ")"));
    }

    @GameTest(template = "arena", batch = "water", timeoutTicks = 1200)
    public static void getsOutOfDeepWater(GameTestHelper h) {
        for (int x = 11; x <= 21; x++) for (int z = 11; z <= 21; z++) for (int y = -1; y <= 1; y++) h.setBlock(at(x, y, z), Blocks.WATER);
        BuilderBotEntity b = h.spawn(BuilderBotMod.BOT.get(), at(16, 1, 16));
        h.succeedWhen(() -> check(h, !b.isInWater(), "still in the water at " + b.blockPosition()));
    }

    @GameTest(template = "arena", batch = "zombie", timeoutTicks = 1200)
    public static void beatsAZombie(GameTestHelper h) {
        var b = bot(h);
        var z = h.spawn(EntityType.ZOMBIE, at(20, 0, 16));
        z.setTarget(b);
        z.setPersistenceRequired();
        h.succeedWhen(() -> check(h, !z.isAlive() && b.isAlive(), "zombie still alive (" + z.getHealth() + " hp), bot " + b.getHealth() + " hp"));
    }

    // ================================================================ decisions and knowledge (instant checks)

    @GameTest(template = "arena", batch = "decide_new_player", timeoutTicks = 100)
    public static void newPlayerNeedsToolsAndFood(GameTestHelper h) {
        var b = bot(h);
        ServerPlayer p = player(h);
        p.getFoodData().setFoodLevel(5);
        var s = Survival.assess(b.botBrain(), p);
        var keys = Survival.steps(b.botBrain(), p, s).stream().map(Survival.Step::key).toList();
        check(h, keys.contains("tools"), "a new player should be told to get tools: " + keys);
        check(h, !keys.isEmpty() && keys.get(0).equals("food"), "a hungry player with no food should come first: " + keys);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "decide_iron_player", timeoutTicks = 100)
    public static void ironPlayerDoesntGetWoodTools(GameTestHelper h) {
        var b = bot(h);
        ServerPlayer p = player(h);
        p.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        p.getInventory().add(new ItemStack(Items.IRON_AXE));
        p.getInventory().add(new ItemStack(Items.IRON_SWORD));
        p.getInventory().add(new ItemStack(Items.COOKED_BEEF, 16));
        var s = Survival.assess(b.botBrain(), p);
        var keys = Survival.steps(b.botBrain(), p, s).stream().map(Survival.Step::key).toList();
        check(h, !keys.contains("tools"), "it still wants to make tools for someone with iron tools: " + keys);
        check(h, s.pick() == 2, "should see an iron pickaxe (tier 2), saw " + s.pick());
        var next = Progression.next(Progression.have(b.botBrain(), p)).stream().map(Progression.Goal::key).toList();
        check(h, next.contains("shield") && next.contains("diamonds"), "progression after iron should include shield and diamonds: " + next);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "knowledge", timeoutTicks = 100)
    public static void knowsTheBasics(GameTestHelper h) {
        var b = bot(h);
        check(h, Facts.valuable(Items.DIAMOND) && Facts.valuable(Items.NETHERITE_INGOT), "diamonds/netherite should be valuable");
        check(h, !Facts.valuable(Items.COBBLESTONE) && Facts.renewable(Items.OAK_LOG), "cobblestone isn't valuable; logs are renewable");
        check(h, Facts.tier(Items.IRON_PICKAXE) == 2 && Facts.tier(Items.STONE_PICKAXE) == 1, "tool tiers wrong");
        String why = Planner.whyNot(b.botBrain(), Items.WHITE_BED);
        if (why.isEmpty()) why = Recipes.explain(b.botBrain(), Items.WHITE_BED).get(0); // leftovers nearby: it can already make one
        String how = Recipes.explain(b.botBrain(), Items.WHITE_BED).get(0);
        check(h, how.contains("Wool") && how.contains("Planks") && !how.contains("Dye"), "\"how to make a bed\" should start with wool + planks: " + how);
        check(h, why.contains("Wool") && why.contains("Planks") && !why.contains("Dye"), "bed explanation should be wool + planks: " + why);
        check(h, !Recipes.explain(b.botBrain(), Items.PISTON).isEmpty(), "no recipe explanation for a piston");
        check(h, !Knowledge.search("how do i survive the night", 1).isEmpty(), "handbook didn't answer the night question");
        give(b, Items.DIAMOND, 3); give(b, Items.STICK, 2);
        check(h, Planner.costOf(b.botBrain(), Items.DIAMOND_PICKAXE) < Planner.INF, "with 3 diamonds and sticks it doesn't see how to make a diamond pickaxe");
        h.succeed();
    }

    @GameTest(template = "arena", batch = "danger_sense", timeoutTicks = 100)
    public static void sizesUpMobs(GameTestHelper h) {
        bot(h);
        var zombie = h.spawn(EntityType.ZOMBIE, at(4, 0, 4));
        var cow = h.spawn(EntityType.COW, at(28, 0, 4));
        var warden = h.spawn(EntityType.WARDEN, at(4, 0, 28));
        warden.setNoAi(true); zombie.setNoAi(true); cow.setNoAi(true);
        check(h, Facts.temper(zombie) == Facts.Temper.HOSTILE && Facts.temper(cow) == Facts.Temper.PASSIVE, "tempers wrong");
        check(h, Facts.danger(warden) > Facts.danger(zombie) * 10, "the warden should be far more dangerous than a zombie: "
                + Facts.danger(warden) + " vs " + Facts.danger(zombie));
        h.succeed();
    }

    @GameTest(template = "arena", batch = "save_valuables", timeoutTicks = 100)
    public static void neverSpendsDiamondsWhenSomethingCheaperWorks(GameTestHelper h) {
        var b = bot(h);
        give(b, Items.OAK_PLANKS, 3);
        give(b, Items.DIAMOND_BLOCK, 3);
        Item pick = Planner.pickItem(b.botBrain(), net.minecraft.world.item.crafting.Ingredient.of(Items.DIAMOND_BLOCK, Items.OAK_PLANKS));
        check(h, pick == Items.OAK_PLANKS, "chose " + pick + " over plain planks");
        h.succeed();
    }

    @GameTest(template = "arena", batch = "feed_plan", timeoutTicks = 100)
    public static void plansFoodWhenHungry(GameTestHelper h) {
        var b = bot(h);
        ServerPlayer p = player(h);
        give(b, Items.COOKED_BEEF, 5);
        var t = Survival.feed(b.botBrain(), p);
        check(h, t != null && t.describe().toLowerCase().contains("steak"), "with steak in its pockets it should bring steak, planned: " + (t == null ? "nothing" : t.describe()));
        h.succeed();
    }

    // ================================================================ crews (9.9)

    private static List<BuildTask.Placement> slab(GameTestHelper h, int x0, int z0, int w, int l, int hgt) {
        List<BuildTask.Placement> pl = new java.util.ArrayList<>();
        for (int y = 0; y < hgt; y++) for (int x = 0; x < w; x++) for (int z = 0; z < l; z++)
            pl.add(new BuildTask.Placement(h.absolutePos(at(x0 + x, y, z0 + z)), Blocks.COBBLESTONE.defaultBlockState(), null));
        return pl;
    }

    private static int missing(GameTestHelper h, List<BuildTask.Placement> pl) {
        int n = 0;
        for (BuildTask.Placement x : pl) if (!h.getLevel().getBlockState(x.pos()).is(Blocks.COBBLESTONE)) n++;
        return n;
    }

    @GameTest(template = "arena", batch = "crew_split", timeoutTicks = 2400)
    public static void crewSplitsABuild(GameTestHelper h) {
        var lead = bot(h);
        var helper = h.spawn(BuilderBotMod.BOT.get(), at(18, 0, 18));
        give(lead, Items.COBBLESTONE, 128); give(helper, Items.COBBLESTONE, 128);
        var pl = slab(h, 6, 6, 8, 8, 2); // 128 blocks
        java.util.Map<String, Integer> before = new java.util.TreeMap<>();
        for (var x : pl) before.merge(h.getLevel().getBlockState(x.pos()).getBlock().toString() + "@y" + (x.pos().getY() - h.absolutePos(at(0, 0, 0)).getY()), 1, Integer::sum);
        if (before.keySet().stream().anyMatch(k -> !k.contains("air"))) { h.fail("build spots weren't empty at the start: " + before); return; }
        lead.botBrain().start(new BuildTask("crew test", pl, lead.botBrain()), (UUID) null);
        helper.botBrain().start(new com.builderbot.brain.HelpTask(lead), (UUID) null);
        h.succeedWhen(() -> {
            int left = missing(h, pl);
            check(h, left == 0, left + " blocks left; lead stats " + lead.getStats() + " helper stats " + helper.getStats() + "; lead: " + doing(lead) + " | helper: " + doing(helper));
            int used = (128 - lead.botBrain().count(Items.COBBLESTONE)) + (128 - helper.botBrain().count(Items.COBBLESTONE));
            check(h, used <= 128 + 4, "the crew used " + used + " cobblestone for 128 blocks; placed: lead " + lead.getStats().get("blocks_placed")
                    + ", helper " + helper.getStats().get("blocks_placed") + "; lead has " + held(lead) + " helper has " + held(helper) + "; lead stats " + lead.getStats() + " helper stats " + helper.getStats() + " lead history " + lead.getHistory()
                    + "; items on the ground: " + h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(at(0, -2, 0))).inflate(40)).stream().mapToInt(e -> e.getItem().getCount()).sum());
            check(h, helper.botBrain().count(Items.COBBLESTONE) < 128, "the helper never placed anything");
        });
    }

    @GameTest(template = "arena", batch = "crew_takeover", timeoutTicks = 3000)
    public static void crewTakesOverALostWorker(GameTestHelper h) {
        var lead = bot(h);
        var helper = h.spawn(BuilderBotMod.BOT.get(), at(18, 0, 18));
        give(lead, Items.COBBLESTONE, 192); give(helper, Items.COBBLESTONE, 192);
        var pl = slab(h, 6, 6, 8, 8, 3); // 192 blocks
        lead.botBrain().start(new BuildTask("takeover test", pl, lead.botBrain()), (UUID) null);
        helper.botBrain().start(new com.builderbot.brain.HelpTask(lead), (UUID) null);
        h.runAfterDelay(120, helper::discard); // a worker lost halfway
        h.succeedWhen(() -> {
            int left = missing(h, pl);
            check(h, left == 0, left + " blocks left after losing a worker; lead placed " + lead.getStats().get("blocks_placed") + "; lead: " + doing(lead)
                    + "; items on the ground: " + h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(at(0, -2, 0))).inflate(40)).stream().mapToInt(e -> e.getItem().getCount()).sum());
        });
    }

    @GameTest(template = "arena", batch = "crew_saved", timeoutTicks = 100)
    public static void crewsSurviveARestart(GameTestHelper h) {
        var a = bot(h);
        var b = h.spawn(BuilderBotMod.BOT.get(), at(18, 0, 18));
        UUID owner = UUID.randomUUID();
        var crews = com.builderbot.brain.Crews.get(h.getLevel().getServer());
        var c = crews.create(owner, "Construction");
        crews.add(c, a); crews.add(c, b); crews.setLeader(c, b);
        var tag = crews.save(new net.minecraft.nbt.CompoundTag());
        var c2 = com.builderbot.brain.Crews.load(tag).find(owner, "construction");
        check(h, c2 != null, "crew not saved");
        check(h, c2.members.size() == 2 && c2.members.contains(a.getUUID()) && b.getUUID().equals(c2.leader), "members or leader lost: " + c2.members + " leader " + c2.leader);
        check(h, crews.find(UUID.randomUUID(), "Construction") == null, "another player can see this player's crew");
        crews.disband(owner, "Construction");
        h.succeed();
    }

    // ================================================================ charging (9.9)

    @GameTest(template = "arena", batch = "battery_old", timeoutTicks = 100)
    public static void oldBotsStartFullyCharged(GameTestHelper h) {
        var b = bot(h);
        var tag = new net.minecraft.nbt.CompoundTag();
        b.saveWithoutId(tag);
        tag.remove("Energy"); // a bot saved before batteries existed
        var old = h.spawn(BuilderBotMod.BOT.get(), at(18, 0, 18));
        old.load(tag);
        check(h, old.energyPercent() == 100, "an old bot loaded at " + old.energyPercent() + "%");
        b.setEnergy(1234);
        var tag2 = new net.minecraft.nbt.CompoundTag();
        b.saveWithoutId(tag2);
        check(h, tag2.getInt("Energy") == 1234, "battery level not saved");
        h.succeed();
    }

    @GameTest(template = "arena", batch = "battery_dock", timeoutTicks = 3000)
    public static void chargesAtTheDockThenFinishesTheJob(GameTestHelper h) {
        var b = bot(h);
        BlockPos dockRel = at(26, 0, 26);
        h.setBlock(dockRel, BuilderBotMod.DOCK.get());
        ((com.builderbot.ChargingDockBlockEntity) h.getBlockEntity(dockRel)).addFuel(200_000);
        b.setEnergy(b.energyMax() / 10); // 10%
        give(b, Items.COBBLESTONE, 32);
        var pl = slab(h, 6, 6, 4, 4, 2);
        b.botBrain().start(new BuildTask("battery test", pl, b.botBrain()), (UUID) null);
        boolean[] charged = {false};
        h.onEachTick(() -> { if (b.energyPercent() >= 90) charged[0] = true; });
        h.succeedWhen(() -> {
            check(h, charged[0], "never charged (battery " + b.energyPercent() + "%); doing: " + doing(b));
            int left = missing(h, pl);
            check(h, left == 0, "charged but didn't go back to the job: " + left + " blocks left; doing: " + doing(b));
        });
    }

    @GameTest(template = "arena", batch = "battery_coal", timeoutTicks = 400)
    public static void burnsItsOwnCoalWithNoDock(GameTestHelper h) {
        var b = bot(h);
        b.setEnergy(b.energyMax() / 20); // 5%
        give(b, Items.COAL, 16); give(b, Items.COBBLESTONE, 16);
        var pl = slab(h, 6, 6, 2, 2, 1);
        b.botBrain().start(new BuildTask("coal test", pl, b.botBrain()), (UUID) null);
        h.succeedWhen(() -> check(h, b.energyPercent() > 40 || b.botBrain().currentJob() instanceof com.builderbot.brain.ChargeTask,
                "battery still " + b.energyPercent() + "% with coal in its pockets; doing: " + doing(b)));
    }

    @GameTest(template = "arena", batch = "battery_work", timeoutTicks = 1200)
    public static void workUsesPower(GameTestHelper h) {
        var b = bot(h);
        give(b, Items.COBBLESTONE, 32);
        int before = b.getEnergy();
        var pl = slab(h, 6, 6, 4, 4, 2);
        b.botBrain().start(new BuildTask("power test", pl, b.botBrain()), (UUID) null);
        h.succeedWhen(() -> {
            check(h, missing(h, pl) == 0, "not built yet; doing: " + doing(b));
            check(h, b.getEnergy() < before, "building used no power");
            check(h, b.energyPercent() > 50, "a 32-block build used too much power: " + b.energyPercent() + "% left");
        });
    }

    // ================================================================ remote from any distance (9.9)

    @GameTest(template = "arena", batch = "remote_far", timeoutTicks = 400)
    public static void remoteInYourPocketCallsAFarBot(GameTestHelper h) {
        var b = bot(h);
        ServerPlayer p = player(h);
        b.setOwner(p.getUUID());
        ItemStack remote = new ItemStack(BuilderBotMod.REMOTE.get());
        remote.getOrCreateTag().putUUID("Bot", b.getUUID());
        remote.getOrCreateTag().putString("BotName", b.getName().getString());
        p.getInventory().setItem(9, remote); // in the backpack, not in hand
        var far = b.position().add(70, 0, 0);
        p.moveTo(far.x, far.y, far.z, 0, 0);
        h.getLevel().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4), "bot come");
        h.succeedWhen(() -> check(h, b.distanceToSqr(p) < 10 * 10, "bot is still " + (int) Math.sqrt(b.distanceToSqr(p)) + " blocks away"));
    }

    // ================================================================ skits: roles and jail (9.10)

    @GameTest(template = "arena", batch = "role_basics", timeoutTicks = 200)
    public static void rolesStickAndSave(GameTestHelper h) {
        var b = bot(h);
        var r = com.builderbot.brain.Roles.find("plaintiff");
        check(h, r != null && com.builderbot.brain.Roles.find("perimeter guard") == com.builderbot.brain.Roles.Role.PATROL
                && com.builderbot.brain.Roles.find("jury") == com.builderbot.brain.Roles.Role.JUROR, "role names not understood");
        b.setCustomName(net.minecraft.network.chat.Component.literal("Tylor Jr"));
        com.builderbot.brain.Roles.assign(b, r, "Mace Industries");
        com.builderbot.brain.Roles.speak(b, "I'm suing {target}!");
        var tag = new net.minecraft.nbt.CompoundTag();
        b.saveWithoutId(tag);
        var copy = h.spawn(BuilderBotMod.BOT.get(), at(18, 0, 18));
        copy.load(tag);
        check(h, "plaintiff".equals(copy.getRole()) && "Mace Industries".equals(copy.getRoleTarget()), "role not saved: " + copy.getRole() + " / " + copy.getRoleTarget());
        h.succeedWhen(() -> check(h, b.getMainHandItem().is(Items.PAPER), "plaintiff should hold the lawsuit papers, holds " + b.getMainHandItem()));
    }

    private static com.builderbot.brain.Jails.Jail jail(GameTestHelper h, UUID owner) {
        var j = com.builderbot.brain.Jails.get(h.getLevel().getServer()).of(owner);
        j.dim = h.getLevel().dimension();
        j.a = h.absolutePos(at(4, 0, 4)); j.b = h.absolutePos(at(12, 4, 12));
        j.cells.clear(); j.cells.add(h.absolutePos(at(8, 0, 8)));
        return j;
    }

    @GameTest(template = "arena", batch = "jail_escape", timeoutTicks = 1200)
    public static void guardsCatchEscapees(GameTestHelper h) {
        UUID owner = UUID.randomUUID();
        var j = jail(h, owner);
        var guard = h.spawn(BuilderBotMod.BOT.get(), at(10, 0, 10));
        guard.setOwner(owner);
        com.builderbot.brain.Roles.assign(guard, com.builderbot.brain.Roles.Role.GUARD, null);
        var con = h.spawn(BuilderBotMod.BOT.get(), at(8, 0, 8));
        con.setOwner(owner);
        com.builderbot.brain.Roles.assign(con, com.builderbot.brain.Roles.Role.PRISONER, null);
        con.setPost(h.absolutePos(at(8, 0, 8)));
        for (int x = 18; x <= 30; x++) for (int y = 0; y < 4; y++) h.setBlock(at(x, y, 22), Blocks.STONE_BRICKS); // a wall to get over
        con.teleportTo(h.absoluteVec(net.minecraft.world.phys.Vec3.atBottomCenterOf(at(26, 0, 26))).x, h.absolutePos(at(26, 0, 26)).getY(), h.absoluteVec(net.minecraft.world.phys.Vec3.atBottomCenterOf(at(26, 0, 26))).z); // escaped!
        h.succeedWhen(() -> {
            check(h, j.inside(h.getLevel(), con.position()), "prisoner still out at " + con.blockPosition() + "; guard at " + guard.blockPosition());
            com.builderbot.brain.Jails.get(h.getLevel().getServer()).clear(owner);
        });
    }

    @GameTest(template = "arena", batch = "jail_patrol", timeoutTicks = 1200)
    public static void perimeterGuardsWalkLaps(GameTestHelper h) {
        UUID owner = UUID.randomUUID();
        jail(h, owner);
        var p = h.spawn(BuilderBotMod.BOT.get(), at(2, 0, 2));
        p.setOwner(owner);
        com.builderbot.brain.Roles.assign(p, com.builderbot.brain.Roles.Role.PATROL, null);
        java.util.Set<String> corners = new java.util.HashSet<>();
        var A = h.absolutePos(at(4, 0, 4)); var B = h.absolutePos(at(12, 0, 12));
        h.onEachTick(() -> {
            boolean w = p.getX() < A.getX(), e = p.getX() > B.getX() + 1, n = p.getZ() < A.getZ(), s2 = p.getZ() > B.getZ() + 1;
            if ((w || e) && (n || s2)) corners.add((w ? "W" : "E") + (n ? "N" : "S"));
        });
        h.succeedWhen(() -> {
            check(h, corners.size() >= 3, "patrol only reached corners " + corners + " (at " + p.blockPosition() + ")");
            com.builderbot.brain.Jails.get(h.getLevel().getServer()).clear(owner);
        });
    }

    @GameTest(template = "arena", batch = "role_egg", timeoutTicks = 100)
    public static void roleEggsHatchInCharacter(GameTestHelper h) {
        ServerPlayer p = player(h);
        ItemStack egg = new ItemStack(BuilderBotMod.ROLE_EGGS.get("judge").get());
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, egg);
        BlockPos floor = h.absolutePos(at(20, -1, 20));
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(floor), net.minecraft.core.Direction.UP, floor, false);
        egg.useOn(new net.minecraft.world.item.context.UseOnContext(p, net.minecraft.world.InteractionHand.MAIN_HAND, hit));
        h.succeedWhen(() -> {
            var bots = h.getLevel().getEntitiesOfClass(com.builderbot.BuilderBotEntity.class, new net.minecraft.world.phys.AABB(floor).inflate(3));
            check(h, !bots.isEmpty(), "no bot hatched");
            var b = bots.get(0);
            check(h, "judge".equals(b.getRole()) && b.getName().getString().equals("Judge Bot") && b.getPost() != null,
                    "hatched bot: role=" + b.getRole() + " name=" + b.getName().getString() + " post=" + b.getPost());
        });
    }

    @GameTest(template = "arena", batch = "jail_strip", timeoutTicks = 100)
    public static void prisonersAreStrippedAndGetItBack(GameTestHelper h) {
        UUID owner = UUID.randomUUID();
        var j = jail(h, owner);
        var jails = com.builderbot.brain.Jails.get(h.getLevel().getServer());
        ServerPlayer p = player(h);
        p.getInventory().add(new ItemStack(Items.DIAMOND_PICKAXE));
        p.getInventory().add(new ItemStack(Items.COBBLESTONE, 64));
        p.getInventory().armor.set(2, new ItemStack(Items.ELYTRA));
        var took = jails.strip(j, p);
        boolean empty = p.getInventory().isEmpty();
        check(h, empty && took.size() == 3, "inventory not empty after lock-up; took " + took.size());
        p.getInventory().add(new ItemStack(Items.BREAD, 3));
        p.getInventory().add(new ItemStack(Items.ENDER_PEARL, 2));
        jails.search(j, p);
        check(h, p.getInventory().countItem(Items.BREAD) == 3 && p.getInventory().countItem(Items.ENDER_PEARL) == 0, "cell search should keep food and take the pearls");
        jails.giveBack(j, p.getUUID(), p);
        check(h, p.getInventory().countItem(Items.DIAMOND_PICKAXE) == 1 && p.getInventory().countItem(Items.ENDER_PEARL) == 2 && p.getInventory().countItem(Items.COBBLESTONE) == 64,
                "items not all returned on release");
        jails.clear(owner);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "dismiss", timeoutTicks = 100)
    public static void dismissRemovesBotsAndGivesEggsBack(GameTestHelper h) {
        ServerPlayer p = player(h);
        var judge = bot(h);
        judge.setOwner(p.getUUID());
        com.builderbot.brain.Roles.assign(judge, com.builderbot.brain.Roles.Role.JUDGE, null);
        judge.setCustomName(net.minecraft.network.chat.Component.literal("Judge Judy"));
        var g1 = h.spawn(BuilderBotMod.BOT.get(), at(18, 0, 18)); g1.setOwner(p.getUUID()); com.builderbot.brain.Roles.assign(g1, com.builderbot.brain.Roles.Role.GUARD, null);
        var g2 = h.spawn(BuilderBotMod.BOT.get(), at(20, 0, 18)); g2.setOwner(p.getUUID()); com.builderbot.brain.Roles.assign(g2, com.builderbot.brain.Roles.Role.GUARD, null);
        var cmds = h.getLevel().getServer().getCommands();
        cmds.performPrefixedCommand(p.createCommandSourceStack().withPermission(4), "bot dismiss role guards");
        cmds.performPrefixedCommand(p.createCommandSourceStack().withPermission(4), "bot dismiss Judge Judy");
        h.succeedWhen(() -> {
            check(h, judge.isRemoved() && g1.isRemoved() && g2.isRemoved(), "bots still here: judge " + !judge.isRemoved() + ", guards " + !g1.isRemoved() + "/" + !g2.isRemoved());
            check(h, p.getInventory().countItem(BuilderBotMod.ROLE_EGGS.get("guard").get()) == 2 && p.getInventory().countItem(BuilderBotMod.ROLE_EGGS.get("judge").get()) == 1,
                    "eggs not given back");
        });
    }

    @GameTest(template = "arena", batch = "jail_sentence", timeoutTicks = 100)
    public static void sentencesSurvivalAndRestore(GameTestHelper h) {
        check(h, com.builderbot.brain.Jails.parseTime("10m") == 600_000 && com.builderbot.brain.Jails.parseTime("1h30m") == 5_400_000
                && com.builderbot.brain.Jails.parseTime("30s") == 30_000 && com.builderbot.brain.Jails.parseTime("2 minutes") == 120_000, "time parsing wrong");
        UUID owner = UUID.randomUUID();
        var j = jail(h, owner);
        var jails = com.builderbot.brain.Jails.get(h.getLevel().getServer());
        ServerPlayer p = player(h);
        p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        p.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        jails.lockUp(j, p, 600_000);
        check(h, p.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL, "prisoner not put in survival");
        check(h, p.getInventory().isEmpty(), "prisoner still has items");
        // (the test's fake player ignores teleports, so the cell move is covered by the guard test with a prisoner bot)
        check(h, j.releaseAt.get(p.getUUID()) > System.currentTimeMillis() + 500_000, "sentence length not stored");
        jails.finishRelease(h.getLevel().getServer(), j, p.getUUID(), false, p);
        check(h, p.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.CREATIVE, "game mode not restored");
        check(h, p.getInventory().countItem(Items.DIAMOND) == 5 && !j.prisoners.containsKey(p.getUUID()), "items not returned or still a prisoner");
        jails.clear(owner);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "jail_areas", timeoutTicks = 200)
    public static void jailAreasAndModes(GameTestHelper h) {
        UUID owner = UUID.randomUUID();
        var j = jail(h, owner);                                   // jail box 4..12, cell at 8,8
        j.a = h.absolutePos(at(2, 0, 2)); j.b = h.absolutePos(at(30, 5, 30));
        j.zones.put("cafeteria", new BlockPos[]{h.absolutePos(at(20, 0, 4)), h.absolutePos(at(26, 0, 10))});
        j.zones.put("yard", new BlockPos[]{h.absolutePos(at(4, 0, 20)), h.absolutePos(at(14, 0, 28))});
        j.zones.put("solitary", new BlockPos[]{h.absolutePos(at(26, 0, 26)), h.absolutePos(at(28, 0, 28))});
        UUID con = UUID.randomUUID();
        j.prisoners.put(con, "Con");
        var L = h.getLevel();
        java.util.function.Function<BlockPos, net.minecraft.world.phys.Vec3> v = r -> h.absoluteVec(net.minecraft.world.phys.Vec3.atBottomCenterOf(r));
        long late = Long.MAX_VALUE / 2;
        j.mode = "lockdown"; j.graceUntil = 0;
        check(h, j.allowed(con, L, v.apply(at(8, 0, 8)), late), "lockdown: own cell should be fine");
        check(h, !j.allowed(con, L, v.apply(at(23, 0, 7)), late), "lockdown: cafeteria should be out of bounds");
        j.mode = "dinner";
        check(h, j.allowed(con, L, v.apply(at(23, 0, 7)), late), "dinner: cafeteria should be fine");
        check(h, !j.allowed(con, L, v.apply(at(9, 0, 24)), late), "dinner: yard should be out of bounds");
        check(h, j.placeFor(con).equals(j.spotIn("cafeteria")), "dinner: stragglers go to the cafeteria");
        j.mode = "yard";
        check(h, j.allowed(con, L, v.apply(at(9, 0, 24)), late), "yard time: yard should be fine");
        j.graceUntil = late + 10;
        check(h, j.allowed(con, L, v.apply(at(23, 0, 7)), late), "during the minute after a change, anywhere inside is fine");
        j.graceUntil = 0;
        j.solitary.put(con, System.currentTimeMillis() + 60_000);
        check(h, !j.allowed(con, L, v.apply(at(9, 0, 24)), late) && j.allowed(con, L, v.apply(at(27, 0, 27)), late), "solitary: only the solitary area");
        check(h, !j.allowed(con, L, v.apply(at(40, 0, 40)), late), "outside the walls is escaping");
        check(h, com.builderbot.brain.Jails.scheduledMode(2000).equals("yard") && com.builderbot.brain.Jails.scheduledMode(11500).equals("dinner")
                && com.builderbot.brain.Jails.scheduledMode(18000).equals("lockdown"), "schedule wrong");
        com.builderbot.brain.Jails.get(L.getServer()).clear(owner);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "jail_doors", timeoutTicks = 300)
    public static void cellDoorsOpenForYardAndShutAtLockdown(GameTestHelper h) {
        UUID owner = UUID.randomUUID();
        var j = jail(h, owner);
        BlockPos d = at(8, 0, 10);
        h.setBlock(d.below(), Blocks.STONE);
        h.setBlock(d, Blocks.IRON_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
        h.setBlock(d.above(), Blocks.IRON_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        var jails = com.builderbot.brain.Jails.get(h.getLevel().getServer());
        jails.setMode(h.getLevel().getServer(), j, "yard");
        check(h, h.getBlockState(d).getValue(net.minecraft.world.level.block.DoorBlock.OPEN), "cell door didn't open for yard time");
        jails.setMode(h.getLevel().getServer(), j, "lockdown");
        j.graceUntil = 0; // skip the minute
        h.succeedWhen(() -> {
            check(h, !h.getBlockState(d).getValue(net.minecraft.world.level.block.DoorBlock.OPEN), "cell door didn't shut at lockdown");
            jails.clear(owner);
        });
    }

    @GameTest(template = "arena", batch = "settings_on_existing", timeoutTicks = 400)
    public static void buildAppliesSettingsToBlocksAlreadyThere(GameTestHelper h) {
        var b = bot(h);
        BlockPos rel = at(10, 0, 10);
        h.setBlock(rel, Blocks.OAK_SIGN);                                     // already built, but blank
        var nbt = new net.minecraft.nbt.CompoundTag();
        var front = new net.minecraft.nbt.CompoundTag();
        var msgs = new net.minecraft.nbt.ListTag();
        for (String l : new String[]{"\"SET UP\"", "\"\"", "\"\"", "\"\""}) msgs.add(net.minecraft.nbt.StringTag.valueOf(l));
        front.put("messages", msgs);
        nbt.put("front_text", front);
        var pl = List.of(new BuildTask.Placement(h.absolutePos(rel), Blocks.OAK_SIGN.defaultBlockState(), nbt));
        b.botBrain().start(new BuildTask("settings test", pl, b.botBrain()), (UUID) null);
        h.succeedWhen(() -> {
            var be = (net.minecraft.world.level.block.entity.SignBlockEntity) h.getBlockEntity(rel);
            String line = be.getFrontText().getMessage(0, false).getString();
            check(h, line.equals("SET UP"), "sign text not applied, reads \"" + line + "\"");
        });
    }

    /** The strict jail rule (ops only) is saved with the world and comes back after a reload. */
    @GameTest(template = "arena", batch = "strict_jail", timeoutTicks = 40)
    public static void strictJailRuleIsSaved(net.minecraft.gametest.framework.GameTestHelper h) {
        var jails = new com.builderbot.brain.Jails();
        if (jails.strict) { h.fail("strict jail should start off"); return; }
        jails.strict = true;
        var tag = jails.save(new net.minecraft.nbt.CompoundTag());
        var back = com.builderbot.brain.Jails.load(tag);
        if (!back.strict) { h.fail("strict jail rule was lost on save/load"); return; }
        back.strict = false;
        if (com.builderbot.brain.Jails.load(back.save(new net.minecraft.nbt.CompoundTag())).strict) { h.fail("turning strict off didn't stick"); return; }
        // a prisoner an op forced in can't let themselves out, and that survives a reload; others still can
        var jailer = java.util.UUID.randomUUID(); var forcedOne = java.util.UUID.randomUUID(); var normalOne = java.util.UUID.randomUUID();
        var j = back.of(jailer);
        j.prisoners.put(forcedOne, "Forced"); j.prisoners.put(normalOne, "Normal"); j.forced.add(forcedOne);
        var again = com.builderbot.brain.Jails.load(back.save(new net.minecraft.nbt.CompoundTag()));
        if (again.canSelfRelease(forcedOne)) { h.fail("a forced prisoner could let themselves out"); return; }
        if (!again.canSelfRelease(normalOne)) { h.fail("a normal prisoner couldn't leave while strict jail is off"); return; }
        again.strict = true;
        if (again.canSelfRelease(normalOne)) { h.fail("strict jail didn't stop a normal prisoner"); return; }
        h.succeed();
    }

    /** Schematic decorations go up empty: an item frame hangs on its wall, an armor stand stands, and nothing is handed out. */
    @GameTest(template = "arena", batch = "decor", timeoutTicks = 60)
    public static void schematicDecorGoesUpEmpty(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos wall = h.absolutePos(new BlockPos(5, 4, 5));
        level.setBlockAndUpdate(wall, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var frameTag = new net.minecraft.nbt.CompoundTag();
        frameTag.putString("id", "minecraft:item_frame"); frameTag.putByte("Facing", (byte) 3);
        frameTag.putInt("TileX", 0); frameTag.putInt("TileY", 0); frameTag.putInt("TileZ", 0);
        var item = new net.minecraft.nbt.CompoundTag(); item.putString("id", "minecraft:diamond"); item.putByte("Count", (byte) 1);
        frameTag.put("Item", item);
        var standTag = new net.minecraft.nbt.CompoundTag(); standTag.putString("id", "minecraft:armor_stand");
        var spawns = new java.util.ArrayList<com.builderbot.Schematics.EntitySpawn>();
        // the loader strips items the same way; mimic what loadEntities hands over
        frameTag.remove("Item");
        spawns.add(new com.builderbot.Schematics.EntitySpawn(new net.minecraft.world.phys.Vec3(wall.getX() + 0.5, wall.getY() + 0.5, wall.getZ() + 1.03125), frameTag));
        BlockPos standAt = h.absolutePos(new BlockPos(8, 3, 8));
        spawns.add(new com.builderbot.Schematics.EntitySpawn(new net.minecraft.world.phys.Vec3(standAt.getX() + 0.5, standAt.getY(), standAt.getZ() + 0.5), standTag));
        int n = com.builderbot.Schematics.spawnEntities(level, spawns, net.minecraft.world.level.block.Rotation.NONE, net.minecraft.world.level.block.Mirror.NONE);
        if (n != 2) { h.fail("expected 2 decorations, got " + n); return; }
        var frames = level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ItemFrame.class, new net.minecraft.world.phys.AABB(wall).inflate(2));
        if (frames.size() != 1 || !frames.get(0).getItem().isEmpty()) { h.fail("item frame missing or not empty"); return; }
        if (level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class, new net.minecraft.world.phys.AABB(standAt).inflate(2)).size() != 1) { h.fail("armor stand missing"); return; }
        // placing again doesn't stack duplicates
        int again = com.builderbot.Schematics.spawnEntities(level, spawns, net.minecraft.world.level.block.Rotation.NONE, net.minecraft.world.level.block.Mirror.NONE);
        if (again != 0) { h.fail("decorations were duplicated"); return; }
        h.succeed();
    }

    /** Mansion vault: the bookshelf door stays shut until the item in the frame is turned to its 8th position, then shuts again. */
    @GameTest(template = "vaultdoor", batch = "vaultdoor", timeoutTicks = 200)
    public static void vaultDoorOpensOnlyOnTheEighthTurn(GameTestHelper h) {
        BlockPos frameAt = h.absolutePos(new BlockPos(11, 4, 8));   // template y + 1
        BlockPos doorLow = new BlockPos(8, 3, 6), doorHigh = new BlockPos(8, 4, 6);
        var level = h.getLevel();
        var frame = new net.minecraft.world.entity.decoration.ItemFrame(level, frameAt, net.minecraft.core.Direction.SOUTH);
        frame.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK), false);
        level.addFreshEntity(frame);
        h.startSequence()
            .thenIdle(20)
            .thenExecute(() -> {
                if (!h.getBlockState(doorLow).is(net.minecraft.world.level.block.Blocks.BOOKSHELF) || !h.getBlockState(doorHigh).is(net.minecraft.world.level.block.Blocks.BOOKSHELF))
                    h.fail("door should start shut (lower=" + h.getBlockState(doorLow) + ")");
                frame.setRotation(6);
            })
            .thenIdle(20)
            .thenExecute(() -> {
                if (!h.getBlockState(doorLow).is(net.minecraft.world.level.block.Blocks.BOOKSHELF)) h.fail("door opened on the 7th turn");
                frame.setRotation(7);
            })
            .thenIdle(20)
            .thenExecute(() -> {
                if (!h.getBlockState(doorLow).isAir() || !h.getBlockState(doorHigh).isAir())
                    h.fail("door didn't open on the 8th turn (lower=" + h.getBlockState(doorLow) + ", upper=" + h.getBlockState(doorHigh) + ")");
                frame.setRotation(0);
            })
            .thenIdle(20)
            .thenExecute(() -> {
                if (!h.getBlockState(doorLow).is(net.minecraft.world.level.block.Blocks.BOOKSHELF) || !h.getBlockState(doorHigh).is(net.minecraft.world.level.block.Blocks.BOOKSHELF))
                    h.fail("door didn't shut again (lower=" + h.getBlockState(doorLow) + ")");
            })
            .thenSucceed();
    }

    /** Mansion nightclub: the torch-and-repeater clock under the dance floor keeps every lamp flashing. */
    @GameTest(template = "lampclock", batch = "lampclock", timeoutTicks = 260)
    public static void danceFloorLampFlashes(GameTestHelper h) {
        BlockPos[] lamps = { new BlockPos(3, 6, 6), new BlockPos(4, 6, 6), new BlockPos(5, 6, 6) };
        BlockPos torch = new BlockPos(2, 4, 9);
        var st0 = h.getBlockState(torch);
        h.setBlock(torch, net.minecraft.world.level.block.Blocks.AIR);       // like a bot placing it: the update starts the clock
        h.setBlock(torch, st0);
        int[][] seen = new int[lamps.length][2];
        for (int t = 30; t < 240; t++) {
            h.runAtTickTime(t, () -> {
                for (int i = 0; i < lamps.length; i++)
                    seen[i][h.getBlockState(lamps[i]).getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT) ? 0 : 1]++;
            });
        }
        h.runAtTickTime(245, () -> {
            for (int i = 0; i < lamps.length; i++)
                if (seen[i][0] < 10 || seen[i][1] < 10)
                    h.fail("lamp " + i + " didn't flash (ticks lit=" + seen[i][0] + ", dark=" + seen[i][1] + ")");
            h.succeed();
        });
    }

    /** Mansion drawbridge: rises only when the outside frame is turned at least as far as the hidden reference frame. */
    @GameTest(template = "drawbridge", batch = "drawbridge", timeoutTicks = 200)
    public static void drawbridgeOpensOnlyWithTheSecretTurn(GameTestHelper h) {
        var level = h.getLevel();
        var outer = new net.minecraft.world.entity.decoration.ItemFrame(level, h.absolutePos(new BlockPos(10, 7, 4)), net.minecraft.core.Direction.EAST);
        outer.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK), false);
        level.addFreshEntity(outer);
        var ref = new net.minecraft.world.entity.decoration.ItemFrame(level, h.absolutePos(new BlockPos(8, 7, 1)), net.minecraft.core.Direction.NORTH);
        ref.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK), false);
        level.addFreshEntity(ref);
        ref.setRotation(7);
        BlockPos[] up = new BlockPos[14], down = new BlockPos[14];
        int i = 0;
        for (int x = 8; x <= 14; x++) for (int z = 6; z <= 7; z++) { up[i] = new BlockPos(x, 5, z); down[i++] = new BlockPos(x, 4, z); }
        java.util.function.Supplier<Integer> raised = () -> { int n = 0; for (BlockPos p : up) if (!h.getBlockState(p).isAir()) n++; return n; };
        h.startSequence()
            .thenIdle(10)
            .thenExecute(() -> { if (raised.get() != 0) h.fail("bridge up before any turn"); outer.setRotation(6); })
            .thenIdle(20)
            .thenExecute(() -> { if (raised.get() != 0) h.fail("bridge rose on the 7th position"); outer.setRotation(7); })
            .thenIdle(30)
            .thenExecute(() -> { int n = raised.get(); if (n != 14) h.fail("bridge didn't rise on the 8th position (" + n + "/14 up)"); outer.setRotation(0); })
            .thenIdle(30)
            .thenExecute(() -> {
                int n = raised.get(); if (n != 0) h.fail("bridge didn't drop again (" + n + " still up)");
                for (BlockPos p : down) if (h.getBlockState(p).isAir()) h.fail("a bridge block got left behind at " + p);
            })
            .thenSucceed();
    }
}
