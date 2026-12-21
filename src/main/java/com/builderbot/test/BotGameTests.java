package com.builderbot.test;

import com.builderbot.BuilderBotEntity;
import com.builderbot.BuilderBotMod;
import com.builderbot.brain.ObtainTask;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Real in-game tests, run on an actual Minecraft server in CI (./gradlew runGameTestServer):
 * the bot has to really craft, chop, hunt, smelt and mine to pass.
 */
@GameTestHolder(BuilderBotMod.MODID)
@PrefixGameTestTemplate(false)
public class BotGameTests {

    private static BuilderBotEntity bot(GameTestHelper h) {
        BuilderBotEntity bot = h.spawn(BuilderBotMod.BOT.get(), new BlockPos(8, 1, 8));
        bot.setPersistenceRequired();
        return bot;
    }

    private static void give(BuilderBotEntity bot, Item it, int n) {
        bot.botBrain().add(new ItemStack(it, n));
    }

    private static void want(GameTestHelper h, BuilderBotEntity bot, Item it, int n) {
        bot.botBrain().start(new ObtainTask(it, n), (java.util.UUID) null);
        h.succeedWhen(() -> {
            int have = bot.botBrain().count(it);
            if (have < n) h.fail("has " + have + "/" + n + " " + it + "; doing: " + (bot.botBrain().currentJob() == null ? "nothing" : bot.botBrain().currentJob().describe()) + "; last trouble: " + bot.botBrain().lastFailure);
        });
    }

    /** A plain oak tree with leaves, so it counts as a real tree. */
    private static void tree(GameTestHelper h, int x, int z) {
        for (int y = 1; y <= 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.OAK_LOG);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int y = 4; y <= 6; y++) {
            if (dx == 0 && dz == 0 && y < 6) continue;
            if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
            h.setBlock(new BlockPos(x + dx, y, z + dz), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, false));
        }
    }

    private static void animals(GameTestHelper h, EntityType<? extends Mob> type, int n, int x, int z) {
        for (int i = 0; i < n; i++) {
            Mob m = h.spawn(type, new BlockPos(x + (i % 3), 1, z + (i / 3)));
            m.setNoAi(true); // stay put for the test
            m.setPersistenceRequired();
        }
    }

    // ---------------------------------------------------------------- the tests

    /** 3 wool + 3 planks in its pockets -> a bed. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void bedFromMaterials(GameTestHelper h) {
        BuilderBotEntity bot = bot(h);
        give(bot, Items.WHITE_WOOL, 3);
        give(bot, Items.OAK_PLANKS, 3);
        want(h, bot, Items.WHITE_BED, 1);
    }

    /** 3 iron + planks -> an iron pickaxe (makes the sticks itself). */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void ironPickaxeFromIngots(GameTestHelper h) {
        BuilderBotEntity bot = bot(h);
        give(bot, Items.IRON_INGOT, 3);
        give(bot, Items.OAK_PLANKS, 2);
        want(h, bot, Items.IRON_PICKAXE, 1);
    }

    /** Raw iron + coal + planks + cobblestone -> smelts the iron, makes an iron pickaxe. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void ironPickaxeFromRawIron(GameTestHelper h) {
        BuilderBotEntity bot = bot(h);
        give(bot, Items.RAW_IRON, 3);
        give(bot, Items.COAL, 4);
        give(bot, Items.OAK_PLANKS, 4);
        give(bot, Items.COBBLESTONE, 16);
        want(h, bot, Items.IRON_PICKAXE, 1);
    }

    /** Nothing but a tree and some sheep around -> chops, hunts, crafts a bed. */
    @GameTest(template = "empty", timeoutTicks = 3600)
    public static void bedFromTreeAndSheep(GameTestHelper h) {
        BuilderBotEntity bot = bot(h);
        tree(h, 3, 3);
        tree(h, 13, 3);
        animals(h, EntityType.SHEEP, 6, 3, 11);
        want(h, bot, Items.WHITE_BED, 1);
    }

    /** Nothing but a tree on stone ground -> wooden pickaxe, stone, stone pickaxe. */
    @GameTest(template = "empty", timeoutTicks = 3600)
    public static void stonePickaxeFromNothing(GameTestHelper h) {
        BuilderBotEntity bot = bot(h);
        tree(h, 3, 3);
        tree(h, 13, 13);
        want(h, bot, Items.STONE_PICKAXE, 1);
    }

    /** Cows nearby, coal and cobblestone on hand -> cooked beef. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void foodFromCows(GameTestHelper h) {
        BuilderBotEntity bot = bot(h);
        give(bot, Items.COAL, 4);
        give(bot, Items.COBBLESTONE, 16);
        animals(h, EntityType.COW, 6, 3, 11);
        want(h, bot, Items.COOKED_BEEF, 1);
    }
}
