package com.builderbot;

import com.builderbot.brain.BotBrain;
import com.builderbot.brain.BuildTask;
import com.builderbot.brain.FetchTask;
import com.builderbot.brain.CropFarmTask;
import com.builderbot.brain.Pantry;
import com.builderbot.brain.RanchTask;
import com.builderbot.brain.SuitTask;
import com.builderbot.brain.GearTask;
import com.builderbot.brain.TendTask;
import com.builderbot.brain.Blueprints;
import com.builderbot.brain.ImproveTask;
import com.builderbot.brain.UndoTask;
import com.builderbot.brain.CollectTask;
import com.builderbot.brain.LearnTask;
import com.builderbot.brain.LearnedMachine;
import com.builderbot.brain.MaintainTask;
import com.builderbot.brain.SortTask;
import com.builderbot.brain.WorldScan;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import java.util.UUID;
import com.builderbot.brain.GatherTask;
import com.builderbot.brain.GoToTask;
import com.builderbot.brain.ObtainTask;
import com.builderbot.brain.Task;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraftforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/**
 * /bot build <schematic> [rotation]   build a schematic starting where you stand
 * /bot get <item> [count]             get exactly that many any way it can, then bring them to you
 * /bot mine <item> [count]            go on a mining expedition (or a Nether trip) for an ore, then bring it to you
 * /bot craft <item> [count]           make items and keep them in the bot's inventory
 * /bot gather <item> [count]          mine for it
 * /bot come | stop | status | schematics
 */
public final class BotCommands {

    private static final SuggestionProvider<CommandSourceStack> SCHEMATICS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(
                    Schematics.list().stream().map(s -> s.matches("[0-9A-Za-z_.+-]+") ? s : "\"" + s + "\""),
                    builder);

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        CommandBuildContext ctx = event.getBuildContext();

        d.register(Commands.literal("bot")
                .then(Commands.literal("build")
                        .then(Commands.argument("schematic", StringArgumentType.string()).suggests(SCHEMATICS)
                                .executes(c -> build(c, 0))
                                .then(Commands.argument("rotation", IntegerArgumentType.integer(0, 270))
                                        .executes(c -> build(c, IntegerArgumentType.getInteger(c, "rotation"))))
                                .then(Commands.literal("at").then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                        .executes(BotCommands::buildAt)))))
                .then(Commands.literal("get")
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .executes(c -> fetch(c, 1, false))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1728))
                                        .executes(c -> fetch(c, IntegerArgumentType.getInteger(c, "count"), false)))))
                .then(Commands.literal("mine")
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .executes(c -> fetch(c, 1, true))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1728))
                                        .executes(c -> fetch(c, IntegerArgumentType.getInteger(c, "count"), true)))))
                .then(Commands.literal("craft")
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .executes(c -> get(c, 1, false))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1728))
                                        .executes(c -> get(c, IntegerArgumentType.getInteger(c, "count"), false)))))
                .then(Commands.literal("gather")
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .executes(c -> get(c, 16, true))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1728))
                                        .executes(c -> get(c, IntegerArgumentType.getInteger(c, "count"), true)))))
                .then(Commands.literal("come").executes(BotCommands::come))
                .then(Commands.literal("mods").executes(c -> withBot(c, (bot, p) -> {
                    var mods = net.minecraftforge.fml.ModList.get().getMods();
                    bot.botBrain().say("I know all " + mods.size() + " mods in this pack (" + net.minecraft.core.registries.BuiltInRegistries.ITEM.size()
                            + " items, " + p.server.getRecipeManager().getRecipes().size() + " recipes), and I can craft and process with any of them. Some: "
                            + mods.stream().map(m -> m.getDisplayName()).filter(n -> !n.equals("Minecraft") && !n.equals("Forge")).limit(12)
                            .collect(java.util.stream.Collectors.joining(", ")) + "...");
                })))
                // ---- notes it remembers
                .then(Commands.literal("remember").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> {
                            bot.getNotes().add(StringArgumentType.getString(c, "text"));
                            while (bot.getNotes().size() > 40) bot.getNotes().remove(0);
                            bot.botBrain().say("Got it, I'll remember that.");
                        }))))
                .then(Commands.literal("notes").executes(c -> withBot(c, (bot, p) -> {
                    var n = bot.getNotes();
                    if (n.isEmpty()) { bot.botBrain().say("You haven't asked me to remember anything. Say \"remember that ...\"."); return; }
                    StringBuilder sb = new StringBuilder("What I remember: ");
                    for (int i = 0; i < n.size(); i++) sb.append(i + 1).append(") ").append(n.get(i)).append("  ");
                    bot.botBrain().say(sb.toString().trim());
                })))
                .then(Commands.literal("unremember").then(Commands.argument("number", IntegerArgumentType.integer(0, 100))
                        .executes(c -> withBot(c, (bot, p) -> {
                            int i = IntegerArgumentType.getInteger(c, "number");
                            if (i == 0) { bot.getNotes().clear(); bot.botBrain().say("Forgot everything you told me."); return; }
                            if (i <= bot.getNotes().size()) bot.botBrain().say("Forgot: " + bot.getNotes().remove(i - 1));
                        }))))
                // ---- safety rules
                .then(Commands.literal("reserve")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getReserved().isEmpty() ? "No safety rules. Say \"never use my last 32 diamonds\"."
                                : "Safety rules: " + bot.getReserved().entrySet().stream().map(e -> e.getValue() < 0 ? "never use " + BotBrain.name(e.getKey())
                                : "keep at least " + e.getValue() + " " + BotBrain.name(e.getKey())).collect(java.util.stream.Collectors.joining("; ")) + ".")))
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .then(Commands.argument("count", IntegerArgumentType.integer(-1, 100000))
                                        .executes(c -> withBot(c, (bot, p) -> {
                                            Item it = ItemArgument.getItem(c, "item").getItem();
                                            int n = IntegerArgumentType.getInteger(c, "count");
                                            if (n == 0) { bot.getReserved().remove(it); bot.botBrain().say("I can use all your " + BotBrain.name(it) + " again."); return; }
                                            bot.getReserved().put(it, n);
                                            bot.botBrain().say(n < 0 ? "I'll never take " + BotBrain.name(it) + " from your chests."
                                                    : "I'll always leave at least " + n + " " + BotBrain.name(it) + " in your chests.");
                                        })))))
                // ---- job queue
                .then(Commands.literal("then").then(Commands.argument("command", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> {
                            String cmd = StringArgumentType.getString(c, "command").replaceFirst("^/?bot ", "");
                            if (bot.botBrain().currentJob() == null && bot.getQueue().isEmpty()) {
                                java.util.UUID prev = REMOTE_TARGET.get();
                                REMOTE_TARGET.set(bot.getUUID());
                                try { p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + cmd); }
                                finally { REMOTE_TARGET.set(prev); }
                                return;
                            }
                            bot.getQueue().add(cmd);
                            bot.botBrain().say("Added to my list (#" + bot.getQueue().size() + "): " + cmd);
                        }))))
                .then(Commands.literal("buildplaced").then(Commands.argument("spec", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> buildPlaced(bot, p, StringArgumentType.getString(c, "spec"))))))
                .then(Commands.literal("queue")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getQueue().isEmpty() ? "My to-do list is empty."
                                : "To do next: " + String.join("; ", bot.getQueue().stream().map(BotCommands::queueText).toList()) + ".")))
                        .then(Commands.literal("clear").executes(c -> withBot(c, (bot, p) -> { bot.getQueue().clear(); bot.botBrain().say("To-do list cleared."); }))))
                // ---- history, stats, personality, recall
                .then(Commands.literal("history").executes(c -> withBot(c, (bot, p) -> {
                    var h = bot.getHistory();
                    if (h.isEmpty()) { bot.botBrain().say("I haven't finished any jobs yet."); return; }
                    for (String line : h.subList(Math.max(0, h.size() - 10), h.size())) p.sendSystemMessage(BotBrain.tagged(bot.getName().getString(), line));
                })))
                .then(Commands.literal("stats").executes(c -> withBot(c, (bot, p) -> {
                    var s = bot.getStats();
                    bot.botBrain().say("Blocks placed: " + s.getOrDefault("blocks_placed", 0L) + ". Blocks mined: " + s.getOrDefault("blocks_mined", 0L)
                            + ". Builds finished: " + s.getOrDefault("builds", 0L) + ". Monsters beaten: " + s.getOrDefault("kills", 0L)
                            + ". Times knocked out: " + s.getOrDefault("knockouts", 0L) + "."
                            + (bot.getBiggestBuild().isEmpty() ? "" : " My biggest build: " + bot.getBiggestBuild() + " (" + s.getOrDefault("biggest_build_blocks", 0L) + " blocks)."));
                })))
                // ---- remove bots: "/bot dismiss", "/bot dismiss Judge Bot", "/bot dismiss role guard", "/bot dismiss all confirm"
                .then(Commands.literal("dismiss")
                        .executes(c -> withBot(c, (bot, p) -> dismissBots(p, java.util.List.of(bot))))
                        .then(Commands.argument("who", StringArgumentType.greedyString())
                                .executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); dismissCommand(p, StringArgumentType.getString(c, "who")); return 1; })))
                // ---- skits: roles, lines, seats, jail
                .then(Commands.literal("role").then(Commands.argument("role", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> roleCommand(bot, p, StringArgumentType.getString(c, "role"))))))
                .then(Commands.literal("line").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> com.builderbot.brain.Roles.speak(bot, StringArgumentType.getString(c, "text"))))))
                .then(Commands.literal("sit").executes(c -> withBot(c, (bot, p) -> {
                    BlockPos seat = com.builderbot.brain.Roles.nearestSeat(bot, 8);
                    if (seat == null) { bot.botBrain().say("There's no free seat within 8 blocks of me."); return; }
                    bot.botBrain().stop();
                    if (!com.builderbot.brain.Roles.sitDown(bot, seat)) { bot.teleportTo(seat.getX() + 0.5, seat.getY() + 0.6, seat.getZ() + 0.5); com.builderbot.brain.Roles.sitDown(bot, seat); }
                })))
                .then(Commands.literal("stand").executes(c -> withBot(c, (bot, p) -> com.builderbot.brain.Roles.stand(bot))))
                .then(Commands.literal("jail").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> jailCommand(c.getSource(), StringArgumentType.getString(c, "what")))))
                .then(Commands.literal("personality")
                        .then(Commands.literal("chatty").executes(c -> withBot(c, (bot, p) -> { bot.setPersonality("chatty"); bot.botBrain().say("Oh, we're going to have so much to talk about."); })))
                        .then(Commands.literal("normal").executes(c -> withBot(c, (bot, p) -> { bot.setPersonality("normal"); bot.botBrain().say("Back to my usual self."); })))
                        .then(Commands.literal("quiet").executes(c -> withBot(c, (bot, p) -> { bot.setPersonality("quiet"); bot.botBrain().say("Understood. Just the facts from now on."); }))))
                .then(Commands.literal("recall").executes(c -> withBot(c, (bot, p) -> {
                    bot.botBrain().stop();
                    if (!bot.hasHome()) { bot.botBrain().say("I don't have a home set, so I'm coming to you instead."); bot.botBrain().teleportToPlayer(p); return; }
                    bot.botBrain().say("Emergency recall: heading home.");
                    bot.heal(bot.getMaxHealth());
                    bot.botBrain().teleportHome();
                })))
                // ---- crews: all your bots on one job
                .then(Commands.literal("crew").then(Commands.argument("command", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> crew(bot, p, StringArgumentType.getString(c, "command"))))))
                // ---- bot shop
                .then(Commands.literal("sell")
                        .then(Commands.literal("stop").executes(c -> withBot(c, (bot, p) -> { bot.getShop().clear(); bot.botBrain().say("Shop closed."); })))
                        .then(Commands.argument("item", ItemArgument.item(ctx)).then(Commands.argument("count", IntegerArgumentType.integer(1, 4096))
                                .then(Commands.literal("for").then(Commands.argument("priceCount", IntegerArgumentType.integer(1, 4096))
                                        .then(Commands.argument("price", ItemArgument.item(ctx)).executes(c -> withBot(c, (bot, p) -> {
                                            if (!bot.isOwner(p)) { bot.botBrain().say("Only my owner can open my shop."); return; }
                                            Item it = ItemArgument.getItem(c, "item").getItem();
                                            Item pr = ItemArgument.getItem(c, "price").getItem();
                                            int n = IntegerArgumentType.getInteger(c, "count"), pc = IntegerArgumentType.getInteger(c, "priceCount");
                                            bot.getShop().removeIf(l -> l.item() == it);
                                            bot.getShop().add(new BuilderBotEntity.Listing(it, n, pr, pc));
                                            bot.botBrain().say("Selling " + n + " " + BotBrain.name(it) + " for " + pc + " " + BotBrain.name(pr)
                                                    + ". I sell from my own inventory (I have " + bot.botBrain().count(it) + "). Other players' bots can say \"buy from "
                                                    + bot.getName().getString() + "\".");
                                        }))))))))
                .then(Commands.literal("shop")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(shopText(bot))))
                        .then(Commands.argument("bot", StringArgumentType.greedyString()).executes(c -> withBot(c, (bot, p) -> {
                            BuilderBotEntity other = findBot(bot, p, StringArgumentType.getString(c, "bot"));
                            bot.botBrain().say(other == null ? "I can't find that bot." : shopText(other));
                        }))))
                .then(Commands.literal("buy").then(Commands.argument("bot", StringArgumentType.word())
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .executes(c -> withBot(c, (bot, p) -> buy(bot, p, StringArgumentType.getString(c, "bot"), ItemArgument.getItem(c, "item").getItem(), 1)))
                                .then(Commands.argument("times", IntegerArgumentType.integer(1, 64))
                                        .executes(c -> withBot(c, (bot, p) -> buy(bot, p, StringArgumentType.getString(c, "bot"), ItemArgument.getItem(c, "item").getItem(),
                                                IntegerArgumentType.getInteger(c, "times"))))))))
                // ---- schematics from the internet, and a self-check
                .then(Commands.literal("download").then(Commands.argument("url", StringArgumentType.string())
                        .executes(c -> withBot(c, (bot, p) -> download(bot, p, StringArgumentType.getString(c, "url"), null)))
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> withBot(c, (bot, p) -> download(bot, p, StringArgumentType.getString(c, "url"), StringArgumentType.getString(c, "name")))))))
                .then(Commands.literal("search").then(Commands.argument("words", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> {
                            String q = StringArgumentType.getString(c, "words");
                            String url = "https://createmod.com/search?q=" + java.net.URLEncoder.encode(q, java.nio.charset.StandardCharsets.UTF_8);
                            p.sendSystemMessage(Component.literal("[" + bot.getName().getString() + "] Click to find \"" + q + "\" schematics on createmod.com, then copy the download link and say /bot download <link>")
                                    .withStyle(s -> s.withColor(net.minecraft.ChatFormatting.AQUA).withUnderlined(true)
                                            .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.OPEN_URL, url))));
                        }))))
                .then(Commands.literal("selftest").executes(c -> withBot(c, (bot, p) -> selftest(bot, p))))
                .then(Commands.literal("scout")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new com.builderbot.brain.ScoutTask(40), p)))
                        .then(Commands.argument("blocks", IntegerArgumentType.integer(64, 3000))
                                .executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new com.builderbot.brain.ScoutTask(IntegerArgumentType.getInteger(c, "blocks") / 16), p)))))
                .then(Commands.literal("places").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getPlaces().isEmpty()
                        ? "I haven't scouted anything yet. Say \"scout\"."
                        : "Places I know: " + bot.getPlaces().entrySet().stream().map(e -> e.getKey() + " (" + com.builderbot.brain.Places.direction(bot.blockPosition(), e.getValue())
                        + ", at " + e.getValue().getX() + " " + e.getValue().getZ() + ")").collect(java.util.stream.Collectors.joining("; ")) + "."))))
                .then(Commands.literal("raid").then(Commands.argument("place", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> {
                            String q = com.builderbot.brain.Places.match(StringArgumentType.getString(c, "place"));
                            if (q == null) { bot.botBrain().say("I don't know that place. Try fortress, bastion, desert temple, jungle temple, pillager outpost, woodland mansion, ocean monument, end city..."); return; }
                            bot.botBrain().start(new com.builderbot.brain.RaidTask(q), p);
                        }))))
                .then(Commands.literal("trade")
                        .executes(c -> withBot(c, (bot, p) -> {
                            var t = com.builderbot.brain.TradeTask.nearbyTrades(bot.botBrain());
                            bot.botBrain().say(t.isEmpty() ? "There are no villagers near me to trade with." : "Trades near me: " + String.join("; ", t) + ".");
                        }))
                        .then(Commands.argument("what", StringArgumentType.greedyString())
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String w = StringArgumentType.getString(c, "what");
                                    int times = 1;
                                    java.util.regex.Matcher mm = java.util.regex.Pattern.compile("^(\\d+)\\s+(.+)$").matcher(w);
                                    if (mm.find()) { times = Integer.parseInt(mm.group(1)); w = mm.group(2); }
                                    bot.botBrain().start(new com.builderbot.brain.TradeTask(w, times), p);
                                }))))
                .then(Commands.literal("preview")
                        .then(Commands.literal("cancel").executes(c -> withBot(c, (bot, p) -> { bot.botBrain().cancelPreview(); bot.botBrain().say("Preview cleared."); })))
                        .then(Commands.literal("rotate").executes(c -> withBot(c, (bot, p) -> {
                            if (LAST_PREVIEW.get(bot.getUUID()) == null) { bot.botBrain().say("Nothing to rotate. Say \"preview <name>\" first."); return; }
                            String[] lp = LAST_PREVIEW.get(bot.getUUID());
                            preview(bot, p, lp[0], (Integer.parseInt(lp[1]) + 90) % 360, true);
                        })))
                        .then(Commands.argument("name", StringArgumentType.string()).suggests(SCHEMATICS)
                                .executes(c -> withBot(c, (bot, p) -> preview(bot, p, StringArgumentType.getString(c, "name"), 0, false)))
                                .then(Commands.argument("rotation", IntegerArgumentType.integer(0, 270))
                                        .executes(c -> withBot(c, (bot, p) -> preview(bot, p, StringArgumentType.getString(c, "name"), IntegerArgumentType.getInteger(c, "rotation"), false))))))
                .then(Commands.literal("no").executes(c -> withBot(c, (bot, p) -> {
                    if (!bot.botBrain().declineProposal()) { bot.botBrain().cancelPreview(); bot.botBrain().say("OK."); }
                })))
                .then(Commands.literal("teach").executes(c -> withBot(c, (bot, p) -> teach(bot, p, "")))
                        .then(Commands.argument("what", StringArgumentType.greedyString())
                                .executes(c -> withBot(c, (bot, p) -> teach(bot, p, StringArgumentType.getString(c, "what"))))))
                .then(Commands.literal("whatis").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> whatIs(bot, p, StringArgumentType.getString(c, "what"))))))
                .then(Commands.literal("recipe").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> recipe(bot, p, StringArgumentType.getString(c, "what"))))))
                .then(Commands.literal("crafting").executes(c -> withBot(c, (bot, p) -> openCrafting(bot, p))))
                .then(Commands.literal("handbook").executes(c -> withBot(c, (bot, p) -> handbook(bot, p, "")))
                        .then(Commands.argument("chapter", StringArgumentType.greedyString())
                                .suggests((c, sb) -> SharedSuggestionProvider.suggest(com.builderbot.brain.Knowledge.chapters().stream().map(String::toLowerCase), sb))
                                .executes(c -> withBot(c, (bot, p) -> handbook(bot, p, StringArgumentType.getString(c, "chapter"))))))
                .then(Commands.literal("tips")
                        .executes(c -> withBot(c, (bot, p) -> teach(bot, p, "")))
                        .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> { com.builderbot.brain.Tips.setEnabled(p, true); bot.botBrain().say("Tips on: I'll share handbook tips when they fit."); })))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> { com.builderbot.brain.Tips.setEnabled(p, false); bot.botBrain().say("Tips off. Ask \"teach me ...\" any time."); }))))
                .then(Commands.literal("enter").executes(c -> withBot(c, (bot, p) -> enter(bot, p))))
                .then(Commands.literal("exit").executes(c -> withBot(c, (bot, p) -> {
                    if (p.getVehicle() == bot) { p.stopRiding(); bot.botBrain().say("Out you go."); }
                    else bot.botBrain().say("You're not inside me.");
                })))
                .then(Commands.literal("pilot")
                        .then(Commands.literal("me").executes(c -> withBot(c, (bot, p) -> pilot(bot, p, true))))
                        .then(Commands.literal("auto").executes(c -> withBot(c, (bot, p) -> pilot(bot, p, false)))))
                .then(Commands.literal("survival")
                        .executes(c -> withBot(c, (bot, p) -> survivalStatus(bot, p)))
                        .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> survivalOn(bot, p, true))))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> survivalOn(bot, p, false)))))
                .then(Commands.literal("pick").then(Commands.argument("n", IntegerArgumentType.integer(1, 9))
                        .executes(c -> withBot(c, (bot, p) -> {
                            if (!bot.survival().choose(bot.botBrain(), p, IntegerArgumentType.getInteger(c, "n")))
                                bot.botBrain().say("Say \"what should I do next\" first, then pick a number.");
                        }))))
                .then(Commands.literal("stage").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(com.builderbot.brain.Progression.summary(bot.botBrain(), p)))))
                .then(Commands.literal("next").executes(c -> withBot(c, (bot, p) -> com.builderbot.brain.Survival.advise(bot.botBrain(), p))))
                .then(Commands.literal("follow").executes(c -> withBot(c, (bot, p) -> stance(bot, p, com.builderbot.brain.Survival.Stance.FOLLOW))))
                .then(Commands.literal("bodyguard").executes(c -> withBot(c, (bot, p) -> stance(bot, p, com.builderbot.brain.Survival.Stance.GUARD))))
                .then(Commands.literal("hold").executes(c -> withBot(c, (bot, p) -> stance(bot, p, com.builderbot.brain.Survival.Stance.HOLD))))
                .then(Commands.literal("unfollow").executes(c -> withBot(c, (bot, p) -> stance(bot, p, com.builderbot.brain.Survival.Stance.NONE))))
                .then(Commands.literal("starter").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "starter"))))
                .then(Commands.literal("feedme").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "food"))))
                .then(Commands.literal("shelter").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "shelter"))))
                .then(Commands.literal("startbase").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "base"))))
                .then(Commands.literal("basehere").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "basehere"))))
                .then(Commands.literal("ironrush").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "iron"))))
                .then(Commands.literal("ironarmor").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "armor"))))
                .then(Commands.literal("bed").executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "bed"))))
                .then(Commands.literal("light")
                        .executes(c -> withBot(c, (bot, p) -> survivalJob(bot, p, "light")))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(4, 64))
                                .executes(c -> withBot(c, (bot, p) -> {
                                    bot.botBrain().start(new com.builderbot.brain.LightTask(p.blockPosition(), IntegerArgumentType.getInteger(c, "radius")), p);
                                }))))
                .then(Commands.literal("confirm").executes(c -> withBot(c, (bot, p) -> {
                    if (bot.botBrain().acceptProposal()) return;
                    if (!bot.botBrain().confirmPreview(p)) bot.botBrain().say("There's no preview to confirm. Say \"preview <name>\" first.");
                })))
                .then(Commands.literal("progress")
                        .executes(c -> progressSpot(c, null))
                        .then(Commands.argument("where", StringArgumentType.word())
                                .suggests((c, sb) -> net.minecraft.commands.SharedSuggestionProvider.suggest(new String[]{"remote", "phone", "bar", "off"}, sb))
                                .executes(c -> progressSpot(c, StringArgumentType.getString(c, "where")))))
                .then(Commands.literal("remote")
                        .executes(c -> remoteCmd(c, "list", null))
                        .then(Commands.literal("all").executes(c -> remoteCmd(c, "all", null)))
                        .then(Commands.literal("one").executes(c -> remoteCmd(c, "one", null))
                                .then(Commands.argument("name", StringArgumentType.greedyString()).executes(c -> remoteCmd(c, "one", StringArgumentType.getString(c, "name")))))
                        .then(Commands.literal("toggle").executes(c -> remoteCmd(c, "toggle", null)))
                        .then(Commands.literal("next").executes(c -> remoteCmd(c, "next", null)))
                        .then(Commands.literal("list").executes(c -> remoteCmd(c, "list", null)))
                        .then(Commands.literal("unlink").then(Commands.argument("name", StringArgumentType.greedyString())
                                .executes(c -> remoteCmd(c, "unlink", StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("leaveit").executes(c -> withBot(c, (bot, p) -> {
                    int n = bot.botBrain().leaveIt();
                    bot.botBrain().say(n == 0 ? "There's nothing I was about to fix." : "OK, I'll leave " + (n == 1 ? "it" : "those " + n + " blocks") + " and updated my plans.");
                })))
                .then(Commands.literal("cards")
                        .executes(c -> withBot(c, (bot, p) -> {
                            String have = bot.getCards().isEmpty() ? "none" : String.join(", ", bot.getCards());
                            bot.botBrain().say("Upgrade cards: " + have + " (" + bot.getCards().size() + "/" + bot.cardSlots() + " slots; more slots come with armor upgrades). "
                                    + "Craft one (paper, redstone, a gold nugget and the card's item) and sneak + right-click me with it.");
                        }))
                        .then(Commands.literal("remove").then(Commands.argument("card", StringArgumentType.word())
                                .suggests((ctx2, sb) -> SharedSuggestionProvider.suggest(UpgradeCardItem.TYPES, sb))
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String card = StringArgumentType.getString(c, "card").toLowerCase();
                                    bot.botBrain().say(bot.removeCard(card, p) ? "Took out the " + card + " card and gave it back to you." : "I don't have a " + card + " card in.");
                                })))))
                .then(Commands.literal("skin")
                        .executes(c -> withBot(c, (bot, p) -> {
                            StringBuilder sb = new StringBuilder("Skins: ");
                            for (int i = 0; i < BuilderBotEntity.SKINS.length; i++) {
                                String s = BuilderBotEntity.SKINS[i];
                                sb.append(s).append(bot.skinUnlocked(s) ? "" : " (armor level " + BuilderBotEntity.SKIN_LEVEL[i] + ")").append(i < BuilderBotEntity.SKINS.length - 1 ? ", " : ". ");
                            }
                            bot.botBrain().say(sb + "I'm wearing " + bot.getSkin() + ". Say \"skin <name>\".");
                        }))
                        .then(Commands.literal("player").then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx2, sb) -> SharedSuggestionProvider.suggest(ctx2.getSource().getOnlinePlayerNames(), sb))
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String who = StringArgumentType.getString(c, "player");
                                    bot.setSkin("player:" + who);
                                    bot.botBrain().say("Now I look like " + who + "! (Their skin loads in a second.)");
                                }))))
                        .then(Commands.literal("file").then(Commands.argument("file", StringArgumentType.word())
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String f = StringArgumentType.getString(c, "file").replaceAll("(?i)\\.png$", "");
                                    bot.setSkin("file:" + f);
                                    bot.botBrain().say("Wearing your skin '" + f + "'. It's read from config/builderbot/skins/" + f
                                            + ".png on each player's computer, so friends need that file too to see it (or use \"skin player <name>\").");
                                }))))
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests((ctx2, sb) -> SharedSuggestionProvider.suggest(BuilderBotEntity.SKINS, sb))
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String s = StringArgumentType.getString(c, "name").toLowerCase();
                                    if (java.util.Arrays.stream(BuilderBotEntity.SKINS).noneMatch(s::equals)) { bot.botBrain().say("I don't have a " + s + " skin."); return; }
                                    if (!bot.skinUnlocked(s)) { bot.botBrain().say("That skin unlocks with a higher armor upgrade. Say \"upgrades\" to see how."); return; }
                                    bot.setSkin(s);
                                    bot.botBrain().say("How do I look?");
                                }))))
                .then(Commands.literal("faster").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> speed(bot, p, StringArgumentType.getString(c, "name"), 2.0)))))
                .then(Commands.literal("slower").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> speed(bot, p, StringArgumentType.getString(c, "name"), 0.5)))))
                .then(Commands.literal("advise").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> advise(bot, p, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("keep")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getKeepStocked().isEmpty()
                                ? "I'm not keeping anything stocked. Say \"keep 64 iron in storage\" (/bot keep <item> <count>)."
                                : "Keeping in storage: " + bot.getKeepStocked().entrySet().stream().map(e -> e.getValue() + " " + BotBrain.name(e.getKey()))
                                .collect(java.util.stream.Collectors.joining(", ")) + ".")))
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .then(Commands.argument("count", IntegerArgumentType.integer(0, 100000))
                                        .executes(c -> withBot(c, (bot, p) -> {
                                            Item it = ItemArgument.getItem(c, "item").getItem();
                                            int n = IntegerArgumentType.getInteger(c, "count");
                                            if (n == 0) { bot.getKeepStocked().remove(it); bot.botBrain().say("I'll stop keeping " + BotBrain.name(it) + " stocked."); return; }
                                            bot.getKeepStocked().put(it, n);
                                            bot.botBrain().say("I'll keep " + n + " " + BotBrain.name(it) + " in your storage and top it up when it runs low (I check every 2 minutes when I'm free).");
                                        })))))
                .then(Commands.literal("routine")
                        .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> {
                            bot.setDailyRoutine(true);
                            bot.botBrain().say("Every morning I'll check and fix your machines, refuel burners, top up the keep-stocked list, put my stuff away and go home.");
                        })))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> { bot.setDailyRoutine(false); bot.botBrain().say("No more morning rounds."); })))
                        .then(Commands.literal("now").executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new com.builderbot.brain.RoutineTask(), p)))))
                .then(Commands.literal("continue")
                        .executes(c -> withBot(c, (bot, p) -> resumeJob(bot, p, null)))
                        .then(Commands.argument("what", StringArgumentType.greedyString())
                                .executes(c -> withBot(c, (bot, p) -> resumeJob(bot, p, StringArgumentType.getString(c, "what"))))))
                .then(Commands.literal("jobs").executes(c -> withBot(c, (bot, p) -> {
                    var jobs = bot.botBrain().pausedJobs();
                    bot.botBrain().say(jobs.isEmpty() ? "No unfinished jobs." : "Unfinished jobs (newest first): " + String.join("; ", jobs)
                            + ". Say \"continue\" and the job's name.");
                })))
                .then(Commands.literal("store")
                        .executes(c -> withBot(c, (bot, p) -> store(bot, p, null, -1)))
                        .then(Commands.literal("all").executes(c -> withBot(c, (bot, p) -> store(bot, p, null, -2))))
                        .then(Commands.argument("item", ItemArgument.item(ctx))
                                .executes(c -> withBot(c, (bot, p) -> store(bot, p, ItemArgument.getItem(c, "item").getItem(), -1)))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 100000))
                                        .executes(c -> withBot(c, (bot, p) -> store(bot, p, ItemArgument.getItem(c, "item").getItem(),
                                                IntegerArgumentType.getInteger(c, "count")))))))
                .then(Commands.literal("inventory")
                        .executes(c -> withBot(c, (bot, p) -> bot.openInventory(p, 0)))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1, BuilderBotEntity.PAGES))
                                .executes(c -> withBot(c, (bot, p) -> bot.openInventory(p, IntegerArgumentType.getInteger(c, "page") - 1)))))
                .then(Commands.literal("mode")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().say("I'm in " + (bot.isCreativeMode() ? "creative" : "survival")
                                + " mode. Say \"creative mode\" or \"survival mode\" to switch.")))
                        .then(Commands.literal("creative").executes(c -> withBot(c, (bot, p) -> {
                            if (!bot.isOwner(p)) { bot.botBrain().say("Only my owner can switch my mode."); return; }
                            if (!BotConfig.ALLOW_CREATIVE.get()) { bot.botBrain().say("Creative mode is turned off on this server."); return; }
                            bot.setCreativeMode(true);
                            bot.botBrain().say("Creative mode on: I'll take whatever I need from the creative menu, no mining or crafting.");
                        })))
                        .then(Commands.literal("survival").executes(c -> withBot(c, (bot, p) -> {
                            if (!bot.isOwner(p)) { bot.botBrain().say("Only my owner can switch my mode."); return; }
                            bot.setCreativeMode(false);
                            bot.botBrain().say("Survival mode: I'll mine, craft and collect everything myself.");
                        }))))
                .then(Commands.literal("upgrades").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.upgradeSummary()
                        + " Sneak + right-click me holding the material, or say \"upgrade armor\" / \"upgrade strength\" and I'll fetch or make it myself."))))
                .then(Commands.literal("upgrade")
                        .then(Commands.literal("armor").executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new com.builderbot.brain.UpgradeTask(true), p))))
                        .then(Commands.literal("strength").executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new com.builderbot.brain.UpgradeTask(false), p)))))
                .then(Commands.literal("takeme").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> takeMe(bot, p, StringArgumentType.getString(c, "what"), true)))))
                .then(Commands.literal("pointme").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> takeMe(bot, p, StringArgumentType.getString(c, "what"), false)))))
                .then(Commands.literal("job").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> areaJob(bot, p, StringArgumentType.getString(c, "what"))))))
                .then(Commands.literal("where").then(Commands.argument("item", ItemArgument.item(ctx))
                        .executes(c -> withBot(c, (bot, p) -> where(bot, p, ItemArgument.getItem(c, "item").getItem())))))
                .then(Commands.literal("show").executes(c -> withBot(c, (bot, p) -> {
                    var e = bot.botBrain().nextProblem();
                    if (e == null) { bot.botBrain().say("I haven't found any problems to show you. Say \"maintain\" or \"check\" first."); return; }
                    bot.botBrain().start(new com.builderbot.brain.ShowProblemTask(e.getKey(), e.getValue()), p);
                })))
                .then(Commands.literal("tp").executes(c -> withBot(c, (bot, p) -> {
                    bot.botBrain().stop();
                    bot.botBrain().say("Teleporting to you!");
                    bot.botBrain().teleportToPlayer(p);
                })))
                .then(Commands.literal("stop").executes(BotCommands::stop))
                .then(Commands.literal("status").executes(BotCommands::status))
                .then(Commands.literal("schematics").executes(BotCommands::listSchematics)));
        ctxRef = ctx;
        registerHomeAndMachines(d);
        // anything else after /bot goes to the AI brain (or a friendly "didn't understand")
        d.register(Commands.literal("bot").then(Commands.argument("anything", StringArgumentType.greedyString())
                .executes(c -> withBot(c, (bot, p) -> understand(bot, p, StringArgumentType.getString(c, "anything"))))));
        // Minecraft locks onto a command word ("get", "protect"...) and errors if the rest isn't exact.
        // So every command also takes plain words after it: "/bot get me food", "/bot protect me", "/bot stop please".
        var botNode = d.getRoot().getChild("bot");
        if (botNode != null) for (var child : new java.util.ArrayList<>(botNode.getChildren())) {
            if (!(child instanceof com.mojang.brigadier.tree.LiteralCommandNode<CommandSourceStack> lit) || lit.getChild("words") != null) continue;
            String word = lit.getLiteral();
            lit.addChild(Commands.argument("words", StringArgumentType.greedyString())
                    .executes(c -> withBot(c, (bot, p) -> understand(bot, p, word + " " + StringArgumentType.getString(c, "words")))).build());
        }
    }

    private static final ThreadLocal<Boolean> IN_FALLBACK = new ThreadLocal<>();

    /**
     * "/bot get me food", "/bot take me to a village", "/bot help me survive": plain sentences are worked out by the
     * bot's own word rules first (the same ones voice uses - fast, free, no AI), and only go to the AI brain if those
     * don't understand them.
     */
    private static void understand(BuilderBotEntity bot, ServerPlayer p, String text) {
        if (Boolean.TRUE.equals(IN_FALLBACK.get())) { com.builderbot.ai.AiBrain.ask(bot, p, text); return; }
        com.builderbot.client.VoiceParser.Result r = null;
        java.util.List<String> names = new java.util.ArrayList<>();
        for (ServerPlayer sp : p.getServer().getPlayerList().getPlayers()) names.add(sp.getGameProfile().getName());
        com.builderbot.client.VoiceParser.SERVER_PLAYERS.set(names);
        com.builderbot.client.VoiceParser.SERVER_ME.set(p.getGameProfile().getName());
        try {
            r = com.builderbot.client.VoiceParser.parse(text, bot.getName().getString());
        } catch (Throwable t) {
            BuilderBotMod.LOG.warn("Builder Bot couldn't parse \"{}\"", text, t);
        } finally {
            com.builderbot.client.VoiceParser.SERVER_PLAYERS.remove();
            com.builderbot.client.VoiceParser.SERVER_ME.remove();
        }
        if (r != null && r.command() != null) {
            java.util.UUID prev = REMOTE_TARGET.get();
            REMOTE_TARGET.set(bot.getUUID());
            IN_FALLBACK.set(true);
            try {
                p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + r.command());
            } finally {
                IN_FALLBACK.remove();
                REMOTE_TARGET.set(prev);
            }
            return;
        }
        if (r != null && r.error() != null && !com.builderbot.ai.AiBrain.enabled()) {
            bot.botBrain().say(r.error() + ". Try /bot help for what I can do.");
            return;
        }
        com.builderbot.ai.AiBrain.ask(bot, p, text);
    }

    /** Set by the phone's network packet so commands go to the linked bot, wherever it is. */
    public static final ThreadLocal<UUID> REMOTE_TARGET = new ThreadLocal<>();
    /** The text of the /bot command being run (so a far, unloaded bot can be woken and given the same command). */
    public static final ThreadLocal<String> PENDING_COMMAND = new ThreadLocal<>();

    private static final SuggestionProvider<CommandSourceStack> FARMS = (ctx, builder) -> {
        BuilderBotEntity bot = quietBot(ctx.getSource());
        return SharedSuggestionProvider.suggest(bot == null ? List.of() : bot.getFarms().keySet(), builder);
    };
    private static final SuggestionProvider<CommandSourceStack> MACHINES = (ctx, builder) -> {
        BuilderBotEntity bot = quietBot(ctx.getSource());
        return SharedSuggestionProvider.suggest(bot == null ? List.of() : bot.getMachines().keySet(), builder);
    };

    private static CommandBuildContext ctxRef;

    private static int giveTo(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        ServerPlayer friend = EntityArgument.getPlayer(c, "player");
        Item item = ItemArgument.getItem(c, "item").getItem();
        return withBot(c, (bot, p) -> {
            bot.botBrain().start(new FetchTask(item, count, false, friend.getUUID()), p);
            bot.botBrain().say("Getting " + count + " " + BotBrain.name(item) + " for " + friend.getName().getString() + ".");
        });
    }

    private static int feedPlayer(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        ServerPlayer friend = EntityArgument.getPlayer(c, "player");
        return withBot(c, (bot, p) -> {
            Item it = Pantry.pick(bot.botBrain());
            if (it == null) { bot.botBrain().say("There's no food in storage and nothing I can cook right now."); return; }
            bot.botBrain().start(new FetchTask(it, count, false, friend.getUUID()), p);
            bot.botBrain().say("Bringing " + count + " " + BotBrain.name(it) + " to " + friend.getName().getString() + ".");
        });
    }

    private static void registerHomeAndMachines(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("bot")
                .then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> {
                            String n = StringArgumentType.getString(c, "name").trim();
                            if (n.length() > 24) n = n.substring(0, 24);
                            bot.setCustomName(Component.literal(n));
                            bot.setCustomNameVisible(true);
                            for (int i = 0; i < p.getInventory().getContainerSize(); i++) { // keep your remote up to date
                                ItemStack s = p.getInventory().getItem(i);
                                if (bot.getUUID().equals(BotRemoteItem.linked(s))) BotRemoteItem.link(s, bot);
                            }
                            bot.botBrain().say("Call me " + n + "! On a call, say my name before what you need. You can also type \"" + n + ", sort my chests\" in chat.");
                        }))))
                .then(Commands.literal("sethome").executes(c -> withBot(c, (bot, p) -> {
                    bot.setHome(p.blockPosition());
                    int before = bot.getChests().size();
                    List<BlockPos> all = approveAround(bot, p.serverLevel(), p.blockPosition(), 24, 10);
                    int added = bot.getChests().size() - before;
                    if (all.isEmpty()) {
                        bot.botBrain().say("Home set here. I didn't see any chests nearby; look at one and say \"use this chest\", or mark a storage area with the remote.");
                        return;
                    }
                    BlockPos mn = all.stream().reduce(BotCommands::min).get(), mx = all.stream().reduce(BotCommands::max).get();
                    com.builderbot.brain.Storage.Zone home = new com.builderbot.brain.Storage.Zone("home", mn.offset(-1, -1, -1), mx.offset(1, 2, 1));
                    bot.getZones().removeIf(z -> z.name().equals("home"));
                    bot.getZones().add(home);
                    bot.botBrain().say("Home set here. I'll use the " + all.size() + " chests around it" + (added > 0 ? " (" + added + " new)" : "")
                            + ", and made a storage area called 'home' around them, so new chests you put there count too.");
                })))
                .then(Commands.literal("hear").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> hear(bot, p, StringArgumentType.getString(c, "text"))))))
                .then(Commands.literal("ask").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> com.builderbot.ai.AiBrain.ask(bot, p, StringArgumentType.getString(c, "text"))))))
                .then(Commands.literal("autopilot")
                        .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> {
                            bot.setAutopilot(true);
                            List<String> on = new java.util.ArrayList<>();
                            if (!bot.getMachines().isEmpty()) { bot.setAutoCareMinutes(10); on.add("check machines every 10 min"); }
                            if (!bot.getRanches().isEmpty() || !bot.getCropFarms().isEmpty()) { bot.setAutoFarmMinutes(15); on.add("tend farms every 15 min"); }
                            if (!bot.getFarms().isEmpty()) { bot.setAutoCollectMinutes(20); on.add("empty farm collectors every 20 min"); }
                            bot.setAutoFood(true); on.add("bring food when you're hungry");
                            UUID o = bot.getOwner() != null ? bot.getOwner() : p.getUUID();
                            if (Protection.get(p.serverLevel()).areas().stream().anyMatch(a -> a.owner().equals(o))) { bot.setGuarding(true); on.add("guard your protected areas"); }
                            on.add("put loose items away and head home when idle");
                            bot.botBrain().say("Autopilot on! I'll " + String.join(", ", on) + ".");
                        })))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> {
                            bot.setAutopilot(false);
                            bot.setAutoCareMinutes(0);
                            bot.setAutoFarmMinutes(0);
                            bot.setAutoCollectMinutes(0);
                            bot.botBrain().say("Autopilot off. I'll only do what you ask (I'll still bring food if you're hungry, and guarding stays as it was).");
                        }))))
                .then(Commands.literal("help").executes(c -> {
                    for (String line : GuideBook.HELP) c.getSource().sendSuccess(() -> BotBrain.tagged("Help", line), false);
                    return 1;
                }).then(Commands.argument("who", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> {
                            String who = StringArgumentType.getString(c, "who").trim();
                            if (who.matches("(?i)(me|us|myself|please|me please|me out)")) {
                                for (String line : GuideBook.HELP) p.sendSystemMessage(BotBrain.tagged("Help", line));
                                bot.botBrain().say("Say what you need in plain words, like \"/bot get me food\" or \"/bot help me survive\". Or \"/bot what should I do next\".");
                                return;
                            }
                            if (who.toLowerCase().startsWith("me ")) { understand(bot, p, "help " + who); return; }
                            assist(bot, p, who);
                        }))))
                .then(Commands.literal("assist").then(Commands.argument("who", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> assist(bot, p, StringArgumentType.getString(c, "who"))))))
                .then(Commands.literal("guide").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    ItemStack book = GuideBook.create();
                    if (!p.getInventory().add(book)) p.drop(book, false);
                    return 1;
                }))
                .then(Commands.literal("trust").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> {
                            ServerPlayer friend = EntityArgument.getPlayer(c, "player");
                            return withBot(c, (bot, p) -> {
                                if (!bot.isOwner(p)) { bot.botBrain().say("Only my owner can choose who I listen to."); return; }
                                bot.getTrusted().put(friend.getUUID(), friend.getName().getString());
                                if (bot.getOwner() != null) Protection.syncTrust(p.getServer(), bot.getOwner(), bot.getTrusted().keySet());
                                bot.botBrain().say("OK, I'll listen to " + friend.getName().getString() + " too.");
                                friend.sendSystemMessage(BotBrain.tagged(bot.getName().getString(), p.getName().getString()
                                        + " says I can take orders from you! Craft a Bot Remote and right-click me with it, or use /bot commands."));
                            });
                        })))
                .then(Commands.literal("untrust").then(Commands.argument("name", StringArgumentType.word())
                        .suggests((ctx, sb) -> {
                            BuilderBotEntity bot = quietBot(ctx.getSource());
                            return SharedSuggestionProvider.suggest(bot == null ? List.of() : bot.getTrusted().values(), sb);
                        })
                        .executes(c -> withBot(c, (bot, p) -> {
                            if (!bot.isOwner(p)) { bot.botBrain().say("Only my owner can choose who I listen to."); return; }
                            String n = StringArgumentType.getString(c, "name");
                            boolean removed = bot.getTrusted().values().removeIf(v -> v.equalsIgnoreCase(n));
                            if (bot.getOwner() != null) Protection.syncTrust(p.getServer(), bot.getOwner(), bot.getTrusted().keySet());
                            bot.botBrain().say(removed ? "I won't take orders from " + n + " anymore." : n + " wasn't on my list.");
                        }))))
                .then(Commands.literal("protect")
                        .executes(c -> withBot(c, (bot, p) -> protect(bot, p, 24)))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(4, 128))
                                .executes(c -> withBot(c, (bot, p) -> protect(bot, p, IntegerArgumentType.getInteger(c, "radius"))))))
                .then(Commands.literal("unprotect").executes(c -> withBot(c, (bot, p) -> {
                    Protection prot = Protection.get(p.serverLevel());
                    Protection.Area a = prot.at(p.blockPosition());
                    if (a == null) { bot.botBrain().say("You're not standing in a protected area."); return; }
                    if (!a.owner().equals(p.getUUID()) && !p.hasPermissions(2)) { bot.botBrain().say("That's not your protected area."); return; }
                    prot.remove(a);
                    bot.botBrain().say("Protection removed from '" + a.name() + "'.");
                })))
                .then(Commands.literal("protections").executes(c -> withBot(c, (bot, p) -> {
                    List<String> mine = new java.util.ArrayList<>();
                    for (ServerLevel l : p.getServer().getAllLevels()) {
                        for (Protection.Area a : Protection.get(l).areas()) {
                            if (a.owner().equals(bot.getOwner())) {
                                mine.add("'" + a.name() + "' (" + a.min().getX() + "," + a.min().getZ() + " to " + a.max().getX() + "," + a.max().getZ() + ")");
                            }
                        }
                    }
                    bot.botBrain().say(mine.isEmpty() ? "No protected areas yet. Stand in your base and say \"protect my base\"."
                            : "Protected: " + String.join("; ", mine) + (bot.isGuarding() ? ". Guard mode is on." : ". Guard mode is off."));
                })))
                .then(Commands.literal("guard")
                        .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> {
                            UUID o = bot.getOwner() != null ? bot.getOwner() : p.getUUID();
                            if (Protection.get(p.serverLevel()).areas().stream().noneMatch(a -> a.owner().equals(o))) protect(bot, p, 24);
                            bot.setGuarding(true);
                            bot.botBrain().say("Guard mode on. When I'm free, I'll push intruders out of your protected areas and fight monsters in them.");
                        })))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> {
                            bot.setGuarding(false);
                            bot.botBrain().say("Guard mode off. Your areas are still protected from building and breaking.");
                        }))))
                .then(Commands.literal("trusted").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getTrusted().isEmpty()
                        ? "I only listen to my owner. Say \"listen to <name> too\" to add someone."
                        : "I also listen to: " + String.join(", ", bot.getTrusted().values()) + "."))))
                .then(Commands.literal("move").then(Commands.argument("from", StringArgumentType.word()).suggests(PLACES)
                        .then(Commands.argument("to", StringArgumentType.word()).suggests(PLACES)
                                .executes(c -> withBot(c, (bot, p) -> move(bot, p, StringArgumentType.getString(c, "from"),
                                        StringArgumentType.getString(c, "to"), null)))
                                .then(Commands.argument("item", ItemArgument.item(ctxRef))
                                        .executes(c -> {
                                            Item it = ItemArgument.getItem(c, "item").getItem();
                                            return withBot(c, (bot, p) -> move(bot, p, StringArgumentType.getString(c, "from"),
                                                    StringArgumentType.getString(c, "to"), it));
                                        })))))
                .then(Commands.literal("fill")
                        .executes(c -> withBot(c, (bot, p) -> fill(bot, p, "this")))
                        .then(Commands.argument("where", StringArgumentType.word()).suggests(PLACES)
                                .executes(c -> withBot(c, (bot, p) -> fill(bot, p, StringArgumentType.getString(c, "where"))))))
                .then(Commands.literal("area")
                        .then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String n = StringArgumentType.getString(c, "name").toLowerCase();
                                    com.builderbot.brain.Storage.Zone z = zoneAt(bot, p);
                                    if (z == null) { bot.botBrain().say("Stand in (or look at) one of my storage areas to name it."); return; }
                                    if (bot.getZones().stream().anyMatch(o -> o != z && o.name().equals(n))) { bot.botBrain().say("There's already an area called " + n + "."); return; }
                                    bot.getZones().set(bot.getZones().indexOf(z), z.renamed(n));
                                    bot.botBrain().say("This area is now called '" + n + "'.");
                                }))))
                        .then(Commands.literal("height").then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(c -> withBot(c, (bot, p) -> resizeZone(bot, p, StringArgumentType.getString(c, "name"),
                                                StringArgumentType.getString(c, "amount"), false))))))
                        .then(Commands.literal("floor").then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(c -> withBot(c, (bot, p) -> resizeZone(bot, p, StringArgumentType.getString(c, "name"),
                                                StringArgumentType.getString(c, "amount"), true))))))
                        .then(Commands.literal("list").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getZones().isEmpty()
                                ? "No storage areas. Hold the remote and sneak + right-click two corners to make one."
                                : "Storage areas: " + bot.getZones().stream().map(z -> "'" + z.name() + "' (" + z.min().toShortString() + " to " + z.max().toShortString() + ")")
                                .collect(java.util.stream.Collectors.joining("; "))))))
                        .then(Commands.literal("remove").executes(c -> withBot(c, (bot, p) -> {
                            boolean removed = bot.getZones().removeIf(z -> z.contains(p.blockPosition()));
                            bot.botBrain().say(removed ? "Removed the storage area you're standing in." : "You're not standing in one of my storage areas.");
                        })))
                        .then(Commands.literal("clear").executes(c -> withBot(c, (bot, p) -> {
                            bot.getZones().clear();
                            bot.botBrain().say("All storage areas removed.");
                        }))))
                .then(Commands.literal("chest")
                        .then(Commands.literal("add").executes(c -> withBot(c, (bot, p) -> {
                            BlockPos pos = lookedAt(p);
                            if (pos == null || WorldScan.handler(p.serverLevel(), pos, null) == null) { bot.botBrain().say("Look at the chest you want me to use."); return; }
                            if (!bot.getChests().contains(pos)) bot.getChests().add(pos.immutable());
                            bot.botBrain().say("OK, I can use that chest (" + bot.getChests().size() + " approved).");
                        })))
                        .then(Commands.literal("remove").executes(c -> withBot(c, (bot, p) -> {
                            BlockPos pos = lookedAt(p);
                            boolean removed = pos != null && (bot.getChests().remove(pos) | bot.getArmory().remove(pos));
                            bot.botBrain().say(removed ? "I won't touch that chest anymore." : "That chest wasn't on my list.");
                        })))
                        .then(Commands.literal("area")
                                .executes(c -> withBot(c, (bot, p) -> chestArea(bot, p, 6)))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 16))
                                        .executes(c -> withBot(c, (bot, p) -> chestArea(bot, p, IntegerArgumentType.getInteger(c, "radius"))))))
                        .then(Commands.literal("list").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getChests().isEmpty()
                                ? "No approved chests. Look at one and say \"use this chest\"."
                                : "Approved chests: " + bot.getChests().stream().map(BlockPos::toShortString).collect(java.util.stream.Collectors.joining("; "))))))
                        .then(Commands.literal("clear").executes(c -> withBot(c, (bot, p) -> {
                            bot.getChests().clear();
                            bot.botBrain().say("Cleared. I won't use any chests until you approve some.");
                        }))))
                .then(Commands.literal("home").executes(c -> withBot(c, (bot, p) ->
                        bot.botBrain().start(new GoToTask(bot.getHome()), p))))
                .then(Commands.literal("sort").executes(c -> withBot(c, (bot, p) ->
                        bot.botBrain().start(new SortTask(), p))))
                .then(Commands.literal("farm")
                        .then(Commands.literal("add").then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> withBot(c, (bot, p) -> farmAdd(bot, p, StringArgumentType.getString(c, "name"))))))
                        .then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.word()).suggests(FARMS)
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String n = StringArgumentType.getString(c, "name").toLowerCase();
                                    bot.botBrain().say(bot.getFarms().remove(n) != null ? "Forgot the " + n + " farm." : "No farm called " + n + ".");
                                }))))
                        .then(Commands.literal("list").executes(c -> withBot(c, (bot, p) -> bot.botBrain().say(bot.getFarms().isEmpty()
                                ? "No farms yet. Look at a farm's collection chest and use /bot farm add <name>"
                                : "Farms: " + bot.getFarms().entrySet().stream().map(e -> e.getKey() + " (" + e.getValue().size() + " containers)")
                                .collect(java.util.stream.Collectors.joining(", ")))))))
                .then(Commands.literal("collect")
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new CollectTask(null), p)))
                        .then(Commands.argument("farm", StringArgumentType.word()).suggests(FARMS)
                                .executes(c -> withBot(c, (bot, p) -> {
                                    String n = StringArgumentType.getString(c, "farm");
                                    bot.botBrain().start(new CollectTask(n.equalsIgnoreCase("all") ? null : n), p);
                                }))))
                .then(Commands.literal("autocollect").then(Commands.argument("minutes", IntegerArgumentType.integer(0, 1440))
                        .executes(c -> withBot(c, (bot, p) -> {
                            int m = IntegerArgumentType.getInteger(c, "minutes");
                            bot.setAutoCollectMinutes(m);
                            bot.botBrain().say(m == 0 ? "Auto-collect off." : "I'll empty the farms every " + m + " minutes when I'm free.");
                        }))))
                .then(Commands.literal("check").executes(c -> withBot(c, (bot, p) ->
                        bot.botBrain().start(MaintainTask.quickCheck(bot.botBrain()), p))))
                .then(Commands.literal("learn").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> withBot(c, (bot, p) -> learn(bot, p, StringArgumentType.getString(c, "name"), 8)))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(2, 24))
                                .executes(c -> withBot(c, (bot, p) -> learn(bot, p, StringArgumentType.getString(c, "name"),
                                        IntegerArgumentType.getInteger(c, "radius")))))))
                .then(Commands.literal("learnschematic").then(Commands.argument("schematic", StringArgumentType.string()).suggests(SCHEMATICS)
                        .executes(c -> withBot(c, (bot, p) -> learnSchematic(bot, p, StringArgumentType.getString(c, "schematic"), null)))
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> withBot(c, (bot, p) -> learnSchematic(bot, p, StringArgumentType.getString(c, "schematic"),
                                        StringArgumentType.getString(c, "name")))))))
                .then(Commands.literal("find").then(Commands.argument("name", StringArgumentType.word())
                        .suggests((ctx, sb) -> SharedSuggestionProvider.suggest(nearestBotNames(ctx.getSource()), sb))
                        .executes(c -> withBot(c, (bot, p) -> findMachine(bot, p, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("machines").executes(c -> withBot(c, (bot, p) -> {
                    if (bot.getMachines().isEmpty()) bot.botBrain().say("I haven't learned any machines yet. Look at one and say \"learn <name>\".");
                    else bot.getMachines().values().forEach(m -> bot.botBrain().say("'" + m.name() + "': " + m.summary()));
                })))
                .then(Commands.literal("forget").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> {
                            String n = StringArgumentType.getString(c, "name").toLowerCase();
                            bot.botBrain().say(bot.getMachines().remove(n) != null ? "Forgot '" + n + "'." : "I don't know a machine called " + n + ".");
                        }))))
                .then(Commands.literal("maintain")
                        .executes(c -> withBot(c, (bot, p) -> maintain(bot, p, null)))
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                                .executes(c -> withBot(c, (bot, p) -> maintain(bot, p, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("supply")
                        .executes(c -> withBot(c, (bot, p) -> supply(bot, p, null)))
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                                .executes(c -> withBot(c, (bot, p) -> supply(bot, p, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("rebuild").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> {
                            LearnedMachine m = bot.getMachines().get(StringArgumentType.getString(c, "name").toLowerCase());
                            if (m == null) { bot.botBrain().say("I don't know that machine. Look at it and say \"learn <name>\" first."); return; }
                            bot.botBrain().start(new BuildTask(m.name(), Blueprints.inPlace(m), bot.botBrain())
                                    .withSource(BotBrain.jobSource("rebuild", m.name(), m.center(), Rotation.NONE, Mirror.NONE)), p);
                            bot.botBrain().say("Rebuilding '" + m.name() + "' exactly as it was.");
                        }))))
                .then(Commands.literal("copy").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> copy(bot, p, StringArgumentType.getString(c, "name"), 0)))
                        .then(Commands.argument("rotation", IntegerArgumentType.integer(0, 270))
                                .executes(c -> withBot(c, (bot, p) -> copy(bot, p, StringArgumentType.getString(c, "name"),
                                        IntegerArgumentType.getInteger(c, "rotation")))))))
                .then(Commands.literal("improve").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new ImproveTask(StringArgumentType.getString(c, "name")), p)))))
                .then(Commands.literal("undo").then(Commands.argument("name", StringArgumentType.word()).suggests(MACHINES)
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new UndoTask(StringArgumentType.getString(c, "name")), p)))))
                .then(Commands.literal("ranch").then(Commands.argument("animal", StringArgumentType.word()).suggests(ANIMALS)
                        .executes(c -> withBot(c, (bot, p) -> ranch(bot, p, StringArgumentType.getString(c, "animal"), 6)))
                        .then(Commands.argument("keep", IntegerArgumentType.integer(2, 40))
                                .executes(c -> withBot(c, (bot, p) -> ranch(bot, p, StringArgumentType.getString(c, "animal"),
                                        IntegerArgumentType.getInteger(c, "keep")))))))
                .then(Commands.literal("cropfarm").then(Commands.argument("crop", StringArgumentType.word()).suggests(CROPS)
                        .executes(c -> withBot(c, (bot, p) -> cropFarm(bot, p, StringArgumentType.getString(c, "crop"))))))
                .then(Commands.literal("tend").executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new TendTask(), p))))
                .then(Commands.literal("autofarm").then(Commands.argument("minutes", IntegerArgumentType.integer(0, 1440))
                        .executes(c -> withBot(c, (bot, p) -> {
                            int m = IntegerArgumentType.getInteger(c, "minutes");
                            bot.setAutoFarmMinutes(m);
                            bot.botBrain().say(m == 0 ? "Auto-farming off." : "I'll tend the animals and crops every " + m + " minutes when I'm free.");
                        }))))
                .then(Commands.literal("fields").executes(c -> withBot(c, (bot, p) -> {
                    if (bot.getRanches().isEmpty() && bot.getCropFarms().isEmpty()) { bot.botBrain().say("No animal or crop farms yet."); return; }
                    bot.getRanches().values().forEach(r -> bot.botBrain().say("Ranch '" + r.name() + "': " + r.animal().getPath() + ", keeping " + r.keep()));
                    bot.getCropFarms().values().forEach(f -> bot.botBrain().say("Field '" + f.name() + "': " + BotBrain.name(f.seed()) + ", " + f.plots().size() + " plots"));
                })))
                .then(Commands.literal("food")
                        .executes(c -> withBot(c, (bot, p) -> food(bot, p, 16)))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                .executes(c -> withBot(c, (bot, p) -> food(bot, p, IntegerArgumentType.getInteger(c, "count"))))))
                .then(Commands.literal("autofood")
                        .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> { bot.setAutoFood(true); bot.botBrain().say("I'll bring you food when you're hungry."); })))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> { bot.setAutoFood(false); bot.botBrain().say("OK, I won't bring food unless you ask."); }))))
                .then(Commands.literal("give").then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("item", ItemArgument.item(ctxRef))
                                .executes(c -> giveTo(c, 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1728))
                                        .executes(c -> giveTo(c, IntegerArgumentType.getInteger(c, "count")))))))
                .then(Commands.literal("feed").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> feedPlayer(c, 16))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                .executes(c -> feedPlayer(c, IntegerArgumentType.getInteger(c, "count"))))))
                .then(Commands.literal("equip").then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("what", StringArgumentType.greedyString())
                                .executes(c -> {
                                    ServerPlayer friend = EntityArgument.getPlayer(c, "player");
                                    String what = StringArgumentType.getString(c, "what");
                                    boolean suit = what.trim().equalsIgnoreCase("suit");
                                    return withBot(c, (bot, p) -> {
                                        bot.botBrain().start(suit ? new SuitTask(friend.getUUID()) : new GearTask(what, friend.getUUID()), p);
                                        bot.botBrain().say("Getting " + (suit ? "a suit of armor" : what) + " for " + friend.getName().getString() + ".");
                                    });
                                }))))
                .then(Commands.literal("gear").then(Commands.argument("what", StringArgumentType.greedyString())
                        .executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new GearTask(StringArgumentType.getString(c, "what")), p)))))
                .then(Commands.literal("suit").executes(c -> withBot(c, (bot, p) -> bot.botBrain().start(new SuitTask(), p)))
                        // mech suit: /bot suit mode, /bot suit mode off (plain /bot suit still brings your armor)
                        .then(Commands.literal("mode").executes(c -> withBot(c, (bot, p) -> enter(bot, p)))
                                .then(Commands.literal("on").executes(c -> withBot(c, (bot, p) -> enter(bot, p))))
                                .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> suitOff(bot, p)))))
                        .then(Commands.literal("off").executes(c -> withBot(c, (bot, p) -> suitOff(bot, p)))))
                .then(Commands.literal("auto").executes(c -> withBot(c, (bot, p) -> pilot(bot, p, false))))
                .then(Commands.literal("manual").executes(c -> withBot(c, (bot, p) -> pilot(bot, p, true))))
                .then(Commands.literal("armory")
                        .then(Commands.literal("add").executes(c -> withBot(c, (bot, p) -> {
                            BlockPos pos = lookedAt(p);
                            if (pos == null || WorldScan.handler(p.serverLevel(), pos, null) == null) { bot.botBrain().say("Look at the chest where you keep armor."); return; }
                            if (!bot.getArmory().contains(pos)) bot.getArmory().add(pos.immutable());
                            bot.botBrain().say("That chest is part of your armory now (" + bot.getArmory().size() + " total).");
                        })))
                        .then(Commands.literal("clear").executes(c -> withBot(c, (bot, p) -> { bot.getArmory().clear(); bot.botBrain().say("Armory cleared. I'll look through all of storage."); }))))
                .then(Commands.literal("autocare").then(Commands.argument("minutes", IntegerArgumentType.integer(0, 1440))
                        .executes(c -> withBot(c, (bot, p) -> {
                            int m = IntegerArgumentType.getInteger(c, "minutes");
                            bot.setAutoCareMinutes(m);
                            bot.botBrain().say(m == 0 ? "Auto-care off." : "I'll check on your machines every " + m + " minutes when I'm free.");
                        })))));
    }

    private interface BotAction { void run(BuilderBotEntity bot, ServerPlayer player); }

    private static int withBot(CommandContext<CommandSourceStack> c, BotAction action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        if (bot.getOwner() == null) bot.setOwner(player.getUUID()); // an ownerless bot belongs to whoever uses it first
        bot.botBrain().setBoss(player.getUUID()); // replies go to whoever is asking
        action.run(bot, player);
        return 1;
    }

    @Nullable
    private static BlockPos lookedAt(ServerPlayer p) {
        HitResult hit = p.pick(8.0D, 0.0F, false);
        return hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK ? bhr.getBlockPos() : null;
    }

    private static void farmAdd(BuilderBotEntity bot, ServerPlayer p, String name) {
        BlockPos pos = lookedAt(p);
        if (pos == null || WorldScan.handler(p.serverLevel(), pos, null) == null) {
            bot.botBrain().say("Look at the farm's collection chest, barrel or hopper while you say that.");
            return;
        }
        List<BlockPos> list = bot.getFarms().computeIfAbsent(name.toLowerCase(), k -> new java.util.ArrayList<>());
        if (!list.contains(pos)) list.add(pos.immutable());
        bot.botBrain().say("Added the container at " + pos.toShortString() + " to the " + name + " farm (" + list.size() + " total).");
    }

    private static void learn(BuilderBotEntity bot, ServerPlayer p, String name, int radius) {
        BlockPos center = lookedAt(p);
        if (center == null) center = p.blockPosition();
        bot.botBrain().start(new LearnTask(name, center, radius), p);
    }

    private static final SuggestionProvider<CommandSourceStack> PLACES = (ctx, sb) -> {
        BuilderBotEntity bot = quietBot(ctx.getSource());
        List<String> names = new java.util.ArrayList<>(List.of("here", "chest", "storage"));
        if (bot != null) bot.getZones().forEach(z -> names.add(z.name()));
        return SharedSuggestionProvider.suggest(names, sb);
    };

    /** The storage area the player is standing in, or looking at. */
    @Nullable
    private static com.builderbot.brain.Storage.Zone zoneAt(BuilderBotEntity bot, ServerPlayer p) {
        BlockPos look = lookedAt(p);
        for (com.builderbot.brain.Storage.Zone z : bot.getZones()) {
            if (z.contains(p.blockPosition()) || (look != null && z.contains(look))) return z;
        }
        return null;
    }

    /**
     * Which chests a word means: an area's name, "here"/"this" (the area you're in, or the chest you're
     * looking at), "chest" (the chest you're looking at), or "storage" (every approved chest).
     */
    private static List<BlockPos> chestsFor(BuilderBotEntity bot, ServerPlayer p, String ref, String[] label) {
        String r = ref.toLowerCase();
        ServerLevel l = p.serverLevel();
        BlockPos look = lookedAt(p);
        boolean lookingAtChest = look != null && WorldScan.handler(l, look, null) != null;
        if (r.equals("chest") || ((r.equals("this") || r.equals("it")) && lookingAtChest)) {
            label[0] = "that chest";
            return lookingAtChest && com.builderbot.brain.Storage.isAllowed(l, look, com.builderbot.brain.Storage.allowed(bot))
                    ? List.of(look.immutable()) : List.of();
        }
        if (r.equals("here") || r.equals("this") || r.equals("these")) {
            com.builderbot.brain.Storage.Zone z = zoneAt(bot, p);
            if (z != null) { label[0] = "'" + z.name() + "'"; return new java.util.ArrayList<>(com.builderbot.brain.Storage.zoneContainers(l, List.of(z))); }
            if (lookingAtChest && com.builderbot.brain.Storage.isAllowed(l, look, com.builderbot.brain.Storage.allowed(bot))) {
                label[0] = "that chest";
                return List.of(look.immutable());
            }
            label[0] = "here";
            return List.of();
        }
        if (r.equals("storage") || r.equals("all")) {
            label[0] = "storage";
            return com.builderbot.brain.Storage.containers(bot.botBrain());
        }
        for (com.builderbot.brain.Storage.Zone z : bot.getZones()) {
            if (z.name().equalsIgnoreCase(r)) {
                label[0] = "'" + z.name() + "'";
                return new java.util.ArrayList<>(com.builderbot.brain.Storage.zoneContainers(l, List.of(z)));
            }
        }
        label[0] = "'" + ref + "'";
        return List.of();
    }

    private static void move(BuilderBotEntity bot, ServerPlayer p, String from, String to, @Nullable Item item) {
        String[] fl = {""}, tl = {""};
        List<BlockPos> src = chestsFor(bot, p, from, fl), dst = chestsFor(bot, p, to, tl);
        if (src.isEmpty()) { bot.botBrain().say("I don't know where " + fl[0] + " is. Name your areas with \"call this area <name>\"."); return; }
        if (dst.isEmpty()) { bot.botBrain().say("I don't know where " + tl[0] + " is. Name your areas with \"call this area <name>\"."); return; }
        bot.botBrain().start(new com.builderbot.brain.MoveTask(src, fl[0], dst, tl[0], item), p);
        bot.botBrain().say("Moving " + (item == null ? "everything" : BotBrain.name(item)) + " from " + fl[0] + " to " + tl[0] + ".");
    }

    private static void fill(BuilderBotEntity bot, ServerPlayer p, String where) {
        String[] label = {""};
        List<BlockPos> targets = chestsFor(bot, p, where, label);
        if (targets.isEmpty()) { bot.botBrain().say("Look at an approved chest (or stand in a storage area) and say \"fill this\"."); return; }
        bot.botBrain().start(new com.builderbot.brain.FillTask(targets, label[0]), p);
    }

    /** Protect the storage area you're in, or a square around you (full height). Owner only. */
    private static void protect(BuilderBotEntity bot, ServerPlayer p, int radius) {
        if (!bot.isOwner(p)) { bot.botBrain().say("Only my owner can set up protection."); return; }
        UUID owner = bot.getOwner() != null ? bot.getOwner() : p.getUUID();
        ServerPlayer ownerPlayer = p.getServer().getPlayerList().getPlayer(owner);
        String ownerName = ownerPlayer != null ? ownerPlayer.getName().getString() : p.getName().getString();
        Protection prot = Protection.get(p.serverLevel());
        com.builderbot.brain.Storage.Zone z = zoneAt(bot, p);
        BlockPos min, max;
        String name;
        if (z != null) {
            min = z.min(); max = z.max(); name = z.name();
        } else {
            BlockPos c = p.blockPosition();
            min = c.offset(-radius, 0, -radius); max = c.offset(radius, 0, radius);
            int n = 1;
            while (true) { final String cand = n == 1 ? "base" : "base" + n; if (prot.areas().stream().noneMatch(a -> a.name().equals(cand) && a.owner().equals(owner))) { name = cand; break; } n++; }
        }
        for (Protection.Area a : prot.areas()) {
            boolean overlap = a.min().getX() <= max.getX() && a.max().getX() >= min.getX() && a.min().getZ() <= max.getZ() && a.max().getZ() >= min.getZ();
            if (overlap && !a.owner().equals(owner)) { bot.botBrain().say("That overlaps " + a.ownerName() + "'s protected area, so I can't protect it."); return; }
        }
        prot.add(new Protection.Area(name, min, max, owner, ownerName, new java.util.HashSet<>(bot.getTrusted().keySet())));
        bot.botBrain().say("Protected '" + name + "' (" + (max.getX() - min.getX() + 1) + "x" + (max.getZ() - min.getZ() + 1)
                + ", bedrock to sky). Only you" + (bot.getTrusted().isEmpty() ? "" : ", " + String.join(", ", bot.getTrusted().values()))
                + " and ops can build, break or open things there. Say \"guard my base\" and I'll push intruders out too.");
    }

    /** Height: "+1"/"-1" moves the top (or the floor), a plain number sets how tall it is. Shown on the action bar. */
    private static void resizeZone(BuilderBotEntity bot, ServerPlayer p, String name, String amount, boolean floor) {
        String n = name.toLowerCase();
        int i = -1;
        for (int k = 0; k < bot.getZones().size(); k++) if (bot.getZones().get(k).name().equals(n)) i = k;
        if (i < 0) { bot.botBrain().say("I don't have an area called " + n + "."); return; }
        com.builderbot.brain.Storage.Zone z = bot.getZones().get(i);
        int minY = z.min().getY(), maxY = z.max().getY();
        int lo = p.serverLevel().getMinBuildHeight(), hi = p.serverLevel().getMaxBuildHeight() - 1;
        try {
            boolean rel = amount.startsWith("+") || amount.startsWith("-");
            int v = Integer.parseInt(amount.startsWith("+") ? amount.substring(1) : amount);
            if (floor) minY = rel ? minY + v : v;
            else if (rel) maxY += v;
            else maxY = minY + Math.max(1, v) - 1;
        } catch (NumberFormatException e) {
            bot.botBrain().say("Say a number of blocks, like 6, +1 or -1.");
            return;
        }
        minY = Math.max(lo, Math.min(minY, maxY));
        maxY = Math.min(hi, Math.max(maxY, minY));
        z = new com.builderbot.brain.Storage.Zone(z.name(), new BlockPos(z.min().getX(), minY, z.min().getZ()), new BlockPos(z.max().getX(), maxY, z.max().getZ()));
        bot.getZones().set(i, z);
        int chests = com.builderbot.brain.Storage.zoneContainers(p.serverLevel(), List.of(z)).size();
        p.displayClientMessage(Component.literal("'" + z.name() + "': " + (z.max().getX() - z.min().getX() + 1) + " long, "
                + (z.max().getZ() - z.min().getZ() + 1) + " wide, " + (maxY - minY + 1) + " tall (Y " + minY + " to " + maxY + "), " + chests + " chests")
                .withStyle(net.minecraft.ChatFormatting.GOLD), true);
    }

    /** Approve every chest, barrel and storage block within a radius of the player (your storage room). */
    private static void chestArea(BuilderBotEntity bot, ServerPlayer p, int r) {
        int before = bot.getChests().size();
        approveAround(bot, p.serverLevel(), p.blockPosition(), r, r);
        int added = bot.getChests().size() - before;
        bot.botBrain().say(added == 0 ? "I didn't find any new chests or barrels within " + r + " blocks of you."
                : "Approved " + added + " chests/barrels around you. I'll only use approved chests.");
    }

    /**
     * Approve storage within r blocks sideways and h up/down. Skips anything in another player's
     * protected area. Returns every storage block found (new or already approved).
     */
    private static List<BlockPos> approveAround(BuilderBotEntity bot, net.minecraft.server.level.ServerLevel l, BlockPos c, int r, int h) {
        List<BlockPos> found = new java.util.ArrayList<>();
        for (int cx = (c.getX() - r) >> 4; cx <= (c.getX() + r) >> 4; cx++) {
            for (int cz = (c.getZ() - r) >> 4; cz <= (c.getZ() + r) >> 4; cz++) {
                if (!l.hasChunk(cx, cz)) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity be : l.getChunk(cx, cz).getBlockEntities().values()) {
                    BlockPos q = be.getBlockPos();
                    if (Math.abs(q.getX() - c.getX()) > r || Math.abs(q.getZ() - c.getZ()) > r || Math.abs(q.getY() - c.getY()) > h) continue;
                    if (!com.builderbot.brain.Storage.isStorageBlock(be) || !Protection.botMayEdit(l, q, bot)) continue;
                    BlockPos im = q.immutable();
                    found.add(im);
                    if (!bot.getChests().contains(im)) bot.getChests().add(im);
                }
            }
        }
        return found;
    }

    private static final List<String> ANIMAL_LIST = List.of("cow", "sheep", "pig", "chicken", "rabbit", "goat");
    private static final SuggestionProvider<CommandSourceStack> ANIMALS = (ctx, b) -> SharedSuggestionProvider.suggest(ANIMAL_LIST, b);
    private static final java.util.Map<String, net.minecraft.world.item.Item> CROP_SEEDS = java.util.Map.of(
            "wheat", net.minecraft.world.item.Items.WHEAT_SEEDS, "carrot", net.minecraft.world.item.Items.CARROT,
            "potato", net.minecraft.world.item.Items.POTATO, "beetroot", net.minecraft.world.item.Items.BEETROOT_SEEDS);
    private static final SuggestionProvider<CommandSourceStack> CROPS = (ctx, b) -> SharedSuggestionProvider.suggest(CROP_SEEDS.keySet(), b);

    private static void ranch(BuilderBotEntity bot, ServerPlayer p, String animal, int keep) {
        String a = animal.toLowerCase().replaceAll("s$", "");
        if (a.equals("shee")) a = "sheep";
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(a.contains(":") ? a : "minecraft:" + a);
        net.minecraft.world.entity.EntityType<?> type = id == null ? null : net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(id);
        if (type == null || type == net.minecraft.world.entity.EntityType.PIG && !a.equals("pig")) {
            bot.botBrain().say("I don't know an animal called " + animal + ". Try cow, sheep, pig, chicken, rabbit or goat.");
            return;
        }
        BlockPos look = lookedAt(p);
        bot.botBrain().start(new RanchTask(a, type, keep, look != null ? look : p.blockPosition().below()), p);
    }

    private static void cropFarm(BuilderBotEntity bot, ServerPlayer p, String crop) {
        String c = crop.toLowerCase().replaceAll("(es|s)$", "");
        net.minecraft.world.item.Item seed = CROP_SEEDS.get(c);
        if (seed == null) { // modded crops: an item whose block is a crop
            net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(crop.contains(":") ? crop : "minecraft:" + crop);
            net.minecraft.world.item.Item it = id == null ? null : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id);
            if (it instanceof net.minecraft.world.item.BlockItem bi && bi.getBlock() instanceof net.minecraft.world.level.block.CropBlock) seed = it;
        }
        if (seed == null) { bot.botBrain().say("I can plant wheat, carrots, potatoes or beetroot (or a modded seed by its id)."); return; }
        BlockPos look = lookedAt(p);
        bot.botBrain().start(new CropFarmTask(c, seed, look != null ? look : p.blockPosition().below()), p);
    }

    private static void food(BuilderBotEntity bot, ServerPlayer p, int count) {
        net.minecraft.world.item.Item it = Pantry.pick(bot.botBrain());
        if (it == null) { bot.botBrain().say("There's no food in storage and nothing I can cook right now. A crop farm or ranch would fix that!"); return; }
        bot.botBrain().start(new FetchTask(it, count, false), p);
        bot.botBrain().say("Bringing you " + count + " " + BotBrain.name(it) + ".");
    }

    /** Build a working duplicate of a learned machine where the player is looking (or standing). */
    private static void copy(BuilderBotEntity bot, ServerPlayer p, String name, int degrees) {
        LearnedMachine m = bot.getMachines().get(name.toLowerCase());
        if (m == null) { bot.botBrain().say("I don't know a machine called " + name + ". Look at it and say \"learn " + name + "\" first."); return; }
        BlockPos look = lookedAt(p);
        BlockPos anchor = look != null ? look.above() : p.blockPosition();
        List<BuildTask.Placement> blocks = Blueprints.copyAt(m, anchor, rotation(degrees));
        BuildTask copyTask = new BuildTask("a copy of " + m.name(), blocks, bot.botBrain())
                .withSource(BotBrain.jobSource("copy", m.name(), anchor, rotation(degrees), Mirror.NONE));
        bot.botBrain().start(copyTask, p);
        bot.botBrain().say(copyTask.materialReport(bot.botBrain()));
        bot.botBrain().say("Building a copy of '" + m.name() + "' here (" + blocks.size() + " blocks). I'll gather and craft what I need.");
    }

    /** Fuel the blaze burners (lava buckets first) and top up the machine's materials. No name = every machine I know, or the machines around me. */
    /** Everywhere the bot knows this item is: its inventory, your chests (anywhere loaded), and the ground. */
    // ------------------------------------------------------------------ the handbook, recipes and the built-in crafting table

    /** "teach me enchanting", "how do I fight a blaze", "tips for the nether". */
    private static void teach(BuilderBotEntity bot, ServerPlayer p, String words) {
        BotBrain b = bot.botBrain();
        String full = words.toLowerCase().replaceAll("\\?$", "").trim();
        String w = full.replaceAll("^(teach me how to |teach me about |teach me |tell me about |how do i |how do you |how to |how can i |tips (for|on|about) |what do you know about |explain )", "")
                .replaceAll("^(me |about |me about |us )+", "").trim();
        if (w.isEmpty()) {
            b.say("My handbook chapters: " + String.join(", ", com.builderbot.brain.Knowledge.chapters())
                    + ". Say \"teach me <chapter>\", ask \"how do I ...\", or \"/bot handbook <chapter>\" for the book.");
            return;
        }
        // "make X" / "craft X": that's a recipe question
        java.util.regex.Matcher mk = java.util.regex.Pattern.compile("^(?:to )?(?:make|craft|build|get) (?:an? |some |the )?(.+)$").matcher(w);
        if (mk.find() && com.builderbot.brain.Knowledge.search(w, 1).isEmpty() && com.builderbot.brain.ItemNames.resolveItem(mk.group(1)) != null) {
            recipe(bot, p, mk.group(1));
            return;
        }
        String chapter = com.builderbot.brain.Knowledge.chapterFor(w);
        if (chapter != null) {
            var pages = com.builderbot.brain.Knowledge.chapter(chapter);
            b.say(chapter + ": " + pages.get(0).title() + ". " + pages.get(0).text());
            b.say("More in " + chapter + ": " + String.join(", ", pages.stream().skip(1).map(com.builderbot.brain.Knowledge.Entry::title).toList())
                    + ". Ask about any of them, or \"/bot handbook " + chapter.toLowerCase() + "\" for the whole chapter as a book.");
            return;
        }
        var hits = com.builderbot.brain.Knowledge.search(full, 2);
        if (hits.isEmpty()) hits = com.builderbot.brain.Knowledge.search(w, 2);
        if (!hits.isEmpty()) {
            var e = hits.get(0);
            b.say(e.title() + ": " + e.text());
            if (hits.size() > 1) b.say("See also: " + hits.get(1).title() + ".");
            return;
        }
        if (com.builderbot.ai.AiBrain.enabled()) { com.builderbot.ai.AiBrain.ask(bot, p, "Explain: " + words); return; }
        b.say("I don't have a page on that. My chapters: " + String.join(", ", com.builderbot.brain.Knowledge.chapters()) + ".");
    }

    /** "what is a blaze rod", "is netherite valuable", "what's a warden": facts from the game itself. */
    private static void whatIs(BuilderBotEntity bot, ServerPlayer p, String words) {
        BotBrain b = bot.botBrain();
        String w = words.toLowerCase().replaceAll("^(an? |the |some )", "").replaceAll("\\?$", "").trim();
        // a mob?
        String single = w.endsWith("s") && w.length() > 3 ? w.substring(0, w.length() - 1) : w;
        for (net.minecraft.world.entity.EntityType<?> type : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE) {
            String path = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath().replace('_', ' ');
            if (!(path.equals(w) || path.equals(single) || type.getDescription().getString().equalsIgnoreCase(w))) continue;
            net.minecraft.world.entity.Entity probe;
            try { probe = type.create(p.serverLevel()); } catch (Throwable t) { probe = null; }
            boolean living = probe instanceof net.minecraft.world.entity.LivingEntity;
            if (probe != null) probe.discard();
            if (!living) continue; // arrows, boats... are items too
            b.say(com.builderbot.brain.Facts.describeMob(p.serverLevel(), type));
            return;
        }
        String id = com.builderbot.brain.ItemNames.resolveItem(w);
        net.minecraft.world.item.Item it = id == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(new net.minecraft.resources.ResourceLocation(id));
        if (it != null && it != net.minecraft.world.item.Items.AIR) { b.say(com.builderbot.brain.Facts.describe(b, it)); return; }
        teach(bot, p, words); // maybe a topic
    }

    /** "how do I make a piston": the recipe(s), the 3x3 layout, and whether it can make it right now. */
    private static void recipe(BuilderBotEntity bot, ServerPlayer p, String words) {
        BotBrain b = bot.botBrain();
        String id = com.builderbot.brain.ItemNames.resolveItem(words.replaceAll("^(an? |some |the )", "").replaceAll("\\?$", "").trim());
        net.minecraft.world.item.Item it = id == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(new net.minecraft.resources.ResourceLocation(id));
        if (it == null || it == net.minecraft.world.item.Items.AIR) { b.say("I don't know an item called \"" + words + "\"."); return; }
        for (String line : com.builderbot.brain.Recipes.explain(b, it)) if (!line.isBlank()) b.tell(p, line);
    }

    /** Its built-in crafting table: a 3x3 crafting screen right at the bot, no table block needed. */
    private static void openCrafting(BuilderBotEntity bot, ServerPlayer p) {
        if (p.distanceToSqr(bot) > 8 * 8) { bot.botBrain().say("Come closer and I'll open my crafting table for you."); return; }
        p.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, pl) -> new net.minecraft.world.inventory.CraftingMenu(id, inv,
                net.minecraft.world.inventory.ContainerLevelAccess.create(p.level(), bot.blockPosition())) {
            @Override
            public boolean stillValid(net.minecraft.world.entity.player.Player who) { return bot.isAlive() && who.distanceToSqr(bot) < 10 * 10; }
        }, Component.literal(bot.getName().getString() + "'s Crafting Table")));
    }

    /** A chapter of the handbook as a written book. */
    private static void handbook(BuilderBotEntity bot, ServerPlayer p, String chapterName) {
        String ch = chapterName.isBlank() ? null : com.builderbot.brain.Knowledge.chapterFor(chapterName);
        if (ch == null) {
            bot.botBrain().say("Which chapter? " + String.join(", ", com.builderbot.brain.Knowledge.chapters()) + ". Like \"/bot handbook combat\".");
            return;
        }
        ItemStack book = GuideBook.handbook(ch, com.builderbot.brain.Knowledge.chapter(ch));
        if (!p.getInventory().add(book)) p.drop(book, false);
        bot.botBrain().say("Here's my " + ch + " handbook.");
    }

    // ------------------------------------------------------------------ mech suit

    private static void enter(BuilderBotEntity bot, ServerPlayer p) {
        BotBrain b = bot.botBrain();
        if (!bot.isOwner(p)) { b.say("Only my owner can get inside me."); return; }
        if (p.getVehicle() == bot) { b.say("You're already inside! Sneak to get out."); return; }
        if (p.level() != bot.level() || p.distanceToSqr(bot) > 8 * 8) {
            if (b.mayFly() && p.level() == bot.level()) { b.start(new com.builderbot.brain.GoToTask(p.blockPosition()), p); b.say("Coming over so you can get in. Say \"let me in\" when I'm next to you."); }
            else b.say("Come stand next to me first.");
            return;
        }
        b.stop();
        if (!p.startRiding(bot, true)) { b.say("You can't get in right now."); return; }
        bot.setPiloted(true);
        b.setBoss(p.getUUID());
        b.say("You're in! WASD to walk, look up and hold forward to fly, sneak to get out. I take the hits for you. "
                + "Say \"autopilot\" (or /bot pilot auto) and I'll drive and do my jobs while you ride along.");
    }

    /** Out of the suit and back to normal: it's a regular bot again, ready for orders. */
    private static void suitOff(BuilderBotEntity bot, ServerPlayer p) {
        BotBrain b = bot.botBrain();
        if (p.getVehicle() == bot) p.stopRiding();
        bot.setPiloted(false);
        b.stop();
        b.say("Suit mode off. I'm back to normal: tell me what you need.");
    }

    private static void pilot(BuilderBotEntity bot, ServerPlayer p, boolean you) {
        BotBrain b = bot.botBrain();
        if (p.getVehicle() != bot) {
            if (!you) { p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot autopilot on"); return; } // the usual autopilot
            b.say("Get inside first: say \"let me in\".");
            return;
        }
        bot.setPiloted(you);
        if (you) { b.stop(); b.say("You're driving."); }
        else {
            b.say("Autopilot on: I'll drive and keep working" + (bot.survival().on ? " on the survival plan" : "")
                    + ". You can look around from in here. Say \"let me drive\" to take over, or sneak to get out.");
        }
    }

    // ------------------------------------------------------------------ survival companion mode

    private static void survivalOn(BuilderBotEntity bot, ServerPlayer p, boolean on) {
        BotBrain b = bot.botBrain();
        if (on && !BotConfig.SURVIVAL_ALLOWED.get()) { b.say("Survival mode is turned off on this server."); return; }
        if (!bot.isOwner(p)) { b.say("Only my owner can switch survival mode."); return; }
        var sv = bot.survival();
        sv.on = on;
        b.setBoss(p.getUUID());
        if (on) {
            if (sv.stance == com.builderbot.brain.Survival.Stance.NONE) sv.stance = com.builderbot.brain.Survival.Stance.FOLLOW;
            b.say("Survival mode on! I'll stay with you, keep you fed and safe, and help you get set up. I'll ask before anything big. "
                    + "Say \"what should I do next\" any time, \"hold position\" or \"guard me\" to change how I follow, and \"stop survival mode\" to end it.");
            com.builderbot.brain.Survival.advise(b, p);
        } else {
            sv.stance = com.builderbot.brain.Survival.Stance.NONE;
            b.say("Survival mode off. Back to normal jobs.");
        }
    }

    private static void survivalStatus(BuilderBotEntity bot, ServerPlayer p) {
        var sv = bot.survival();
        var s = com.builderbot.brain.Survival.assess(bot.botBrain(), p);
        String tier = s.pick() < 0 ? "no pickaxe" : s.pick() == 0 ? "wood" : s.pick() == 1 ? "stone" : s.pick() == 2 ? "iron" : "diamond+";
        bot.botBrain().say("Survival mode: " + (sv.on ? "on" : "off") + ", " + sv.stance.name().toLowerCase() + " (" + BotConfig.SURVIVAL_AUTONOMY.get()
                + " autonomy). You: " + tier + " tools, " + s.armor() + " armor, " + s.foodItems() + " food, hunger " + s.hunger() + "/20, "
                + (s.bed() ? "bed set" : "no bed") + ", " + (s.base() ? "base set" : "no base") + ".");
    }

    private static void stance(BuilderBotEntity bot, ServerPlayer p, com.builderbot.brain.Survival.Stance st) {
        var sv = bot.survival();
        BotBrain b = bot.botBrain();
        sv.stance = st;
        b.setBoss(p.getUUID());
        if (st != com.builderbot.brain.Survival.Stance.NONE) b.stop();
        switch (st) {
            case FOLLOW -> b.say("Following you.");
            case GUARD -> b.say("Bodyguard mode: I'll stick right by you and take out any hostile mob that gets close.");
            case HOLD -> { sv.holdPos = bot.blockPosition(); b.say("Holding this spot. I'll fight anything that comes close. Say \"follow me\" when you want me again."); }
            case NONE -> b.say("OK, I'll stop following.");
        }
    }

    private static void survivalJob(BuilderBotEntity bot, ServerPlayer p, String what) {
        BotBrain b = bot.botBrain();
        b.setBoss(p.getUUID());
        com.builderbot.brain.Task t = switch (what) {
            case "starter" -> com.builderbot.brain.Survival.starterTools(b, p);
            case "food" -> com.builderbot.brain.Survival.feed(b, p);
            case "iron" -> com.builderbot.brain.Survival.ironTools(b, p);
            case "armor" -> com.builderbot.brain.Survival.ironArmor(b, p);
            case "bed" -> new com.builderbot.brain.FetchTask(net.minecraft.world.item.Items.WHITE_BED, 1, false, p.getUUID());
            case "light" -> new com.builderbot.brain.LightTask(bot.hasHome() ? bot.getHome() : p.blockPosition(), BotConfig.SURVIVAL_LIGHT_RADIUS.get());
            default -> null;
        };
        switch (what) {
            case "shelter" -> { com.builderbot.brain.Survival.offerShelter(b, p, true); return; }
            case "base" -> { com.builderbot.brain.Survival.offerBase(b, p); return; }
            case "basehere" -> { com.builderbot.brain.Survival.proposeBaseAt(b, p, p.blockPosition().relative(p.getDirection(), 5), p.getDirection()); return; }
            default -> { }
        }
        if (t == null) return;
        b.start(t, p);
        b.say("On it: " + t.describe() + ".");
    }

    /** "clear out a 40 by 40 area and fill it with stone": plan it, show the outline, wait for "yes". */
    private static void areaJob(BuilderBotEntity bot, ServerPlayer p, String text) {
        BotBrain brain = bot.botBrain();
        brain.setBoss(p.getUUID());
        Object r = com.builderbot.brain.AreaJobs.plan(text, p, brain);
        if (r instanceof String why) { brain.say(why); return; }
        com.builderbot.brain.AreaJobs.Job job = (com.builderbot.brain.AreaJobs.Job) r;
        brain.setPreview(job.name(), job.placements(), null, p.getUUID());
        brain.say(job.summary() + " The outline is showing. Say \"yes\" (or /bot confirm) to start, or \"no\" to cancel.");
    }

    /** "take me to diamonds / a village / my iron farm / the nearest desert / some cows": find it and lead the way. */
    private static void takeMe(BuilderBotEntity bot, ServerPlayer p, String text, boolean lead) {
        BotBrain brain = bot.botBrain();
        brain.setBoss(p.getUUID());
        ServerLevel l = p.serverLevel();
        String q = text.toLowerCase().replaceAll("[^a-z0-9_: ]", " ")
                .replaceAll("\\b(the|a|an|some|nearest|closest|any|me|to|where|is|are|i|can|find|get|my|our|please|place|spot|go)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        if (q.isEmpty()) { brain.say("Where do you want to go?"); return; }
        BlockPos from = p.blockPosition();
        BlockPos target = null;
        String label = null, note = "";

        // 1. home, its zones, its machines
        if (q.matches("(home|base|house|bed)") && bot.hasHome()) { target = bot.getHome(); label = "home"; }
        if (target == null) for (com.builderbot.brain.Storage.Zone z : bot.getZones())
            if (z.name().equalsIgnoreCase(q) || q.contains(z.name().toLowerCase())) {
                target = new BlockPos((z.min().getX() + z.max().getX()) / 2, z.min().getY(), (z.min().getZ() + z.max().getZ()) / 2);
                label = "the " + z.name() + " area";
                break;
            }
        if (target == null) for (com.builderbot.brain.LearnedMachine m : bot.getMachines().values())
            if (q.contains(m.name().toLowerCase())) { target = m.center(); label = "your " + m.name(); break; }

        // 2. structures: villages, temples, strongholds...
        if (target == null) {
            String place = com.builderbot.brain.Places.match(q);
            if (place != null) {
                brain.say("Looking for the nearest " + place + "...");
                target = com.builderbot.brain.Places.locate(l, place, from, 100);
                if (target == null) { brain.say("I couldn't find a " + place + " in this dimension within 1600 blocks."); return; }
                target = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target);
                label = "the nearest " + place;
            }
        }

        // 3. biomes: "a desert", "cherry grove", "mushroom island"
        if (target == null) {
            var biomes = l.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> want = null;
            int best = 0;
            for (var key : biomes.registryKeySet()) {
                String name = key.location().getPath().replace('_', ' ');
                int score = name.equals(q) ? 100 : name.startsWith(q) || q.equals(name.replace("s ", " ")) ? 60
                        : java.util.Arrays.stream(name.split(" ")).allMatch(q::contains) ? 40 : 0;
                if (score > best) { best = score; want = key; }
            }
            if (want != null) {
                var key = want;
                var found = l.findClosestBiome3d(h -> h.is(key), from, 3200, 32, 64);
                if (found == null) { brain.say("No " + key.location().getPath().replace('_', ' ') + " within 3200 blocks."); return; }
                target = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, found.getFirst());
                label = "the nearest " + key.location().getPath().replace('_', ' ');
            }
        }

        // 4. animals and mobs: "cows", "a villager", "sheep"
        if (target == null) {
            String single = q.endsWith("s") && q.length() > 3 ? q.substring(0, q.length() - 1) : q;
            for (net.minecraft.world.entity.EntityType<?> type : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE) {
                String path = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath().replace('_', ' ');
                if (!path.equals(q) && !path.equals(single) && !type.getDescription().getString().equalsIgnoreCase(single)) continue;
                net.minecraft.world.entity.Entity near = null;
                double bd = Double.MAX_VALUE;
                for (net.minecraft.world.entity.Entity e : l.getEntities(type, new net.minecraft.world.phys.AABB(from).inflate(192), e -> e.isAlive())) {
                    double dd = e.distanceToSqr(p);
                    if (dd < bd) { bd = dd; near = e; }
                }
                if (near == null) { brain.say("I can't see any " + q + " within 192 blocks. Try somewhere else, or ask me to find a biome they live in."); return; }
                target = near.blockPosition();
                label = "the nearest " + type.getDescription().getString().toLowerCase();
                break;
            }
        }

        // 5. items: your chests first, then where to dig or chop it
        if (target == null) {
            String id = com.builderbot.brain.ItemNames.resolveItem(q);
            net.minecraft.world.item.Item item = id == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(new net.minecraft.resources.ResourceLocation(id));
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                brain.say("I don't know what \"" + text + "\" is. Try an item (diamonds, iron, logs), a place (village, desert, stronghold), an animal, or one of your areas.");
                return;
            }
            String iname = BotBrain.name(item).toLowerCase();
            int have = brain.count(item);
            if (have > 0) note = " (I'm carrying " + have + " too: say \"give me " + iname + "\".)";
            BlockPos chest = null;
            double bd = Double.MAX_VALUE;
            for (BlockPos c : com.builderbot.brain.Storage.containers(brain)) {
                net.minecraftforge.items.IItemHandler h = com.builderbot.brain.WorldScan.handler(l, c, null);
                if (h == null || com.builderbot.brain.MachineDoctor.countIn(h, item) <= 0) continue;
                double dd = c.distSqr(from);
                if (dd < bd) { bd = dd; chest = c; }
            }
            if (chest != null) { target = chest; label = "your chest with " + iname; }
            if (target == null) {
                brain.rescan();
                BlockPos dig = null;
                bd = Double.MAX_VALUE;
                for (BlockPos g : brain.scan().farSources(item, from, 8)) {
                    if (!brain.safeToDig(g, l.getBlockState(g))) continue;
                    double dd = g.distSqr(from);
                    if (dd < bd) { bd = dd; dig = g; }
                }
                if (dig != null) { target = dig; label = "some " + iname; }
            }
            if (target == null) {
                var ore = com.builderbot.brain.Ores.info(l, item);
                brain.say("I don't know of any " + iname + " nearby" + (have > 0 ? ", but I have " + have + " on me" : "") + ". "
                        + (ore != null ? "It's found underground: say \"mine " + iname + "\" and I'll dig some up."
                        : "Say \"get " + iname + "\" and I'll make or find it."));
                return;
            }
        }

        bot.botBrain().start(new com.builderbot.brain.GuideTask(target, label, p.getUUID(), lead), p);
        brain.say((lead ? "Follow me to " : "Follow the glowing trail to ") + label + ": " + com.builderbot.brain.Places.direction(from, target) + "." + note);
    }

    private static void where(BuilderBotEntity bot, ServerPlayer p, net.minecraft.world.item.Item item) {
        BotBrain brain = bot.botBrain();
        brain.rescan();
        StringBuilder sb = new StringBuilder();
        int mine = brain.count(item);
        if (mine > 0) sb.append("I have ").append(mine).append(". ");
        List<String> chests = new java.util.ArrayList<>();
        int total = 0;
        for (BlockPos c : com.builderbot.brain.Storage.containers(brain)) {
            net.minecraftforge.items.IItemHandler h = com.builderbot.brain.WorldScan.handler(p.serverLevel(), c, null);
            if (h == null) continue;
            int n = com.builderbot.brain.MachineDoctor.countIn(h, item);
            if (n <= 0) continue;
            total += n;
            if (chests.size() < 4) chests.add(n + " at " + c.toShortString());
        }
        if (total > 0) sb.append("Your chests have ").append(total).append(" (").append(String.join(", ", chests)).append("). ");
        List<BlockPos> ground = brain.scan().farSources(item, bot.blockPosition(), 8);
        BlockPos dig = null;
        for (BlockPos g : ground) if (brain.safeToDig(g, p.serverLevel().getBlockState(g))) { dig = g; break; }
        if (dig != null) sb.append("Nearest place to dig some up: ").append(dig.toShortString()).append(". ");
        if (sb.length() == 0) {
            sb.append("I don't know where any ").append(BotBrain.name(item)).append(" is around here")
                    .append(com.builderbot.brain.Ores.info(p.serverLevel(), item) != null ? ", but I can go mining for it." : ".");
        } else {
            sb.append("Say \"get ").append(BotBrain.name(item).toLowerCase()).append("\" and I'll teleport over and grab it.");
        }
        brain.setBoss(p.getUUID());
        brain.say(sb.toString().trim());
    }

    private static final java.util.Set<String> INSTANT = java.util.Set.of("stop", "come", "tp", "status", "home", "show", "upgrades", "help", "guide", "continue", "leaveit", "remote", "progress", "takeme", "pointme", "job", "no", "enter", "exit", "pilot", "auto", "manual", "pick", "teach", "whatis", "recipe", "stage", "crafting", "handbook", "tips", "survival", "next", "follow", "bodyguard", "hold", "unfollow", "confirm", "recall", "stats", "history", "queue", "notes");

    /**
     * Something you said (voice, chat or the phone), with the quick parser's guess: "cmd || what you said".
     * With the AI doing everything, it goes to the AI (instant commands still run right away).
     */
    private static void hear(BuilderBotEntity bot, ServerPlayer p, String raw) {
        int i = raw.indexOf(" || ");
        String cmd = i >= 0 ? raw.substring(0, i).trim() : "";
        String text = i >= 0 ? raw.substring(i + 4).trim() : raw.trim();
        String first = cmd.isEmpty() ? "" : cmd.split(" ")[0];
        if (!cmd.isEmpty()) {
            java.util.UUID prev = REMOTE_TARGET.get();
            REMOTE_TARGET.set(bot.getUUID());
            try {
                p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + cmd);
            } finally {
                REMOTE_TARGET.set(prev);
            }
            return;
        }
        com.builderbot.ai.AiBrain.ask(bot, p, text);
    }

    /**
     * Put things into your approved chests. No item: everything except its tools, weapons, armor, torches and food
     * ("all" puts those away too). It takes them back out by itself whenever it needs them.
     */
    private static void store(BuilderBotEntity bot, ServerPlayer p, @org.jetbrains.annotations.Nullable net.minecraft.world.item.Item item, int count) {
        BotBrain brain = bot.botBrain();
        if (com.builderbot.brain.Storage.containers(brain).isEmpty()) {
            brain.say("I don't have any approved chests to put things in. Say \"set home\" near your chests or mark a storage area with the remote.");
            return;
        }
        java.util.Map<net.minecraft.world.item.Item, Integer> put = new java.util.LinkedHashMap<>();
        net.minecraft.world.SimpleContainer inv = bot.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (item != null) { if (s.is(item)) put.merge(s.getItem(), s.getCount(), Integer::sum); continue; }
            boolean keep = count != -2 && (s.isDamageableItem() || s.is(net.minecraft.world.item.Items.TORCH) || s.isEdible());
            if (!keep) put.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        if (item != null && count > 0) put.computeIfPresent(item, (k, v) -> Math.min(v, count));
        if (put.isEmpty()) { brain.say(item != null ? "I don't have any " + BotBrain.name(item) + "." : "Nothing to put away."); return; }
        int total = put.values().stream().mapToInt(Integer::intValue).sum();
        brain.start(new com.builderbot.brain.DepositTask(put), p);
        brain.say("Putting " + (item != null ? total + " " + BotBrain.name(item) : total + " items") + " in your chests. I'll grab them back whenever I need them.");
    }

    private static void resumeJob(BuilderBotEntity bot, ServerPlayer p, @org.jetbrains.annotations.Nullable String what) {
        String job = bot.botBrain().resume(p.getUUID(), what);
        if (job != null) { bot.botBrain().say("Back to it: " + job + "."); return; }
        var jobs = bot.botBrain().pausedJobs();
        bot.botBrain().say(jobs.isEmpty() ? "There's nothing to get back to. What should I do?"
                : "I'm not sure which one you mean. Unfinished: " + String.join("; ", jobs) + ".");
    }

    /** "help Stan" or "help Hegadergin's bot": find that bot (by its name, or its owner's name) and join its job. */
    private static void assist(BuilderBotEntity bot, ServerPlayer p, String who) {
        String q = who.toLowerCase().replaceAll("'s?\\b", "").replaceAll("\\b(bot|robot|the|with|his|her|their|job|task)\\b", "").trim();
        if (q.isEmpty()) { bot.botBrain().say("Which bot should I help? Say its name, or its owner's name."); return; }
        BuilderBotEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (net.minecraft.server.level.ServerLevel l : p.server.getAllLevels()) {
            for (net.minecraft.world.entity.Entity e : l.getAllEntities()) {
                if (!(e instanceof BuilderBotEntity other) || other == bot || !other.isAlive()) continue;
                String name = other.getName().getString().toLowerCase();
                java.util.UUID owner = other.getOwner();
                String ownerName = "";
                if (owner != null) {
                    ServerPlayer op = p.server.getPlayerList().getPlayer(owner);
                    if (op != null) ownerName = op.getGameProfile().getName().toLowerCase();
                    else ownerName = p.server.getProfileCache().get(owner).map(gp -> gp.getName().toLowerCase()).orElse("");
                }
                if (!(name.equals(q) || name.startsWith(q) || ownerName.equals(q) || ownerName.startsWith(q))) continue;
                double d = other.level() == bot.level() ? other.distanceToSqr(bot) : 1e12;
                if (d < bestD) { bestD = d; best = other; }
            }
        }
        if (best == null) { bot.botBrain().say("I can't find a bot called " + who + " (or one belonging to " + who + ")."); return; }
        if (best.botBrain().currentJob() == null) {
            bot.botBrain().say(best.getName().getString() + " isn't doing anything right now. Give it a job and I'll pitch in.");
            return;
        }
        bot.botBrain().start(new com.builderbot.brain.HelpTask(best), p);
    }

    /** "make my iron farm faster": turn up its speed controllers / creative motors, then check it isn't overstressed. */
    private static void speed(BuilderBotEntity bot, ServerPlayer p, String name, double factor) {
        LearnedMachine m = bot.getMachines().get(name.toLowerCase());
        if (m == null) { bot.botBrain().say("I don't know a machine called " + name + ". Say \"learn this as " + name + "\" first."); return; }
        List<String> done = com.builderbot.brain.MachineSpeed.change(p.serverLevel(), m, factor);
        if (done.isEmpty()) {
            bot.botBrain().say(name + " has no speed controller or creative motor I can turn " + (factor > 1 ? "up" : "down")
                    + ". To make it faster, add a Rotation Speed Controller to its power line, or more power (water wheels, a steam engine). "
                    + "Say \"improve " + name + "\" for ideas.");
            return;
        }
        bot.botBrain().say((factor > 1 ? "Sped up " : "Slowed down ") + name + ": " + String.join("; ", done) + ". I'll check it can handle that.");
        bot.botBrain().start(new MaintainTask(List.of(m), false, true), p);
    }

    /** Factory advisor: find the slow stage and say what to add (the AI brain if it's on, otherwise a diagnosis). */
    private static void advise(BuilderBotEntity bot, ServerPlayer p, String name) {
        LearnedMachine m = bot.getMachines().get(name.toLowerCase());
        if (m == null) { bot.botBrain().say("I don't know a machine called " + name + "."); return; }
        if (com.builderbot.ai.AiBrain.enabled()) {
            com.builderbot.ai.AiBrain.ask(bot, p, "Act as a Create factory efficiency advisor for my machine '" + m.name() + "'. Use inspect_machine "
                    + "(and inspect_area if needed): work out its stages (input, processing, output), find the slowest stage or bottleneck, "
                    + "and give 2-4 specific improvements (what to add or change, and where). Keep it short.");
            return;
        }
        List<String> why = com.builderbot.brain.MachineDoctor.diagnose(p.serverLevel(), m, bot.botBrain());
        bot.botBrain().say(why.isEmpty() ? m.name() + " looks healthy. " + m.summary()
                : "Things slowing " + m.name() + " down: " + String.join("; ", why) + ".");
    }

    private static final java.util.Map<java.util.UUID, String[]> LAST_PREVIEW = new java.util.HashMap<>();

    /** Show a ghost of a schematic, a learned machine or a built-in design where you're looking; "confirm" builds it. */
    private static void preview(BuilderBotEntity bot, ServerPlayer p, String name, int degrees, boolean keepSpot) {
        BotBrain brain = bot.botBrain();
        BlockPos at;
        String[] last = LAST_PREVIEW.get(bot.getUUID());
        if (keepSpot && last != null) at = BlockPos.of(Long.parseLong(last[2]));
        else {
            net.minecraft.world.phys.HitResult hit = p.pick(48, 0, false);
            at = hit instanceof net.minecraft.world.phys.BlockHitResult bh && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                    ? bh.getBlockPos().above() : p.blockPosition().relative(p.getDirection(), 3);
        }
        Rotation rot = rotation(degrees);
        List<BuildTask.Placement> pl;
        net.minecraft.nbt.CompoundTag src = null;
        String label;
        LearnedMachine m = bot.getMachines().get(name.toLowerCase().replace(' ', '_'));
        Path file = m == null ? Schematics.resolve(name, p.getGameProfile().getName()) : null;
        String design = m == null && file == null ? com.builderbot.brain.Designs.match(name) : null;
        try {
            if (m != null) {
                pl = Blueprints.copyAt(m, at, rot);
                src = BotBrain.jobSource("copy", m.name(), at, rot, Mirror.NONE);
                label = "a copy of " + m.name();
            } else if (file != null) {
                pl = Schematics.load(file, at, rot, Mirror.NONE);
                src = BotBrain.jobSource("file", file.toString(), at, rot, Mirror.NONE);
                label = file.getFileName().toString();
            } else if (design != null) {
                net.minecraft.core.Direction face = p.getDirection();
                for (int k = 0; k < degrees / 90; k++) face = face.getClockWise();
                pl = com.builderbot.brain.Designs.build(design, at.relative(face.getCounterClockWise(), 3), face);
                label = design;
            } else {
                brain.say("I don't know a schematic, machine or design called " + name + ".");
                return;
            }
        } catch (Exception e) {
            brain.say("I couldn't read " + name + ": " + e.getMessage());
            return;
        }
        LAST_PREVIEW.put(bot.getUUID(), new String[]{name, String.valueOf(degrees), String.valueOf(at.asLong())});
        brain.setBoss(p.getUUID());
        brain.setPreview(label, pl, src, p.getUUID());
        long solid = pl.stream().filter(x -> !x.state().isAir()).count();
        brain.say("Here's a preview of " + label + " (" + solid + " blocks, turned " + degrees + " degrees): the glowing box and green dots show where it goes. "
                + "Say \"confirm\" to build it, \"rotate\" to turn it, or look somewhere else and preview again.");
    }

    /** Every bot you own: the one you're talking to does the job, the rest help it. */
    // ------------------------------------------------------------------ removing bots

    private static void dismissCommand(ServerPlayer p, String who) {
        who = who.trim();
        String low = who.toLowerCase(java.util.Locale.ROOT);
        java.util.List<BuilderBotEntity> mine = new java.util.ArrayList<>();
        for (net.minecraft.server.level.ServerLevel l : p.server.getAllLevels())
            for (net.minecraft.world.entity.Entity e : l.getAllEntities())
                if (e instanceof BuilderBotEntity b && b.isAlive() && b.isOwner(p)) mine.add(b);
        java.util.List<BuilderBotEntity> pick = new java.util.ArrayList<>();
        if (low.equals("all") || low.startsWith("all confirm") || low.equals("everyone")) {
            if (!low.contains("confirm")) { p.sendSystemMessage(Component.literal("That removes all " + mine.size() + " of your bots. Type /bot dismiss all confirm to do it.")); return; }
            pick.addAll(mine);
        } else if (low.startsWith("role ") || low.startsWith("every ") || low.startsWith("all ")) {
            var role = com.builderbot.brain.Roles.find(low.replaceFirst("^(role|every|all)\\s+", "").replaceAll("s$", "").replace(" bot", ""));
            if (role == null) { p.sendSystemMessage(Component.literal("I don't know that role. " + com.builderbot.brain.Roles.list())); return; }
            for (var b : mine) if (role.key().equals(b.getRole())) pick.add(b);
        } else if (low.startsWith("crew ")) {
            var crew = com.builderbot.brain.Crews.get(p.server).find(p.getUUID(), who.substring(5).trim());
            if (crew == null) { p.sendSystemMessage(Component.literal("You have no crew called " + who.substring(5).trim() + ".")); return; }
            for (var b : mine) if (crew.members.contains(b.getUUID())) pick.add(b);
        } else {
            for (String name : who.split("\\s*,\\s*|\\s+and\\s+")) {
                String n = name.toLowerCase(java.util.Locale.ROOT);
                boolean found = false;
                for (var b : mine) if (b.getName().getString().toLowerCase(java.util.Locale.ROOT).equals(n)) { pick.add(b); found = true; }
                if (!found) for (var b : mine) if (b.getName().getString().toLowerCase(java.util.Locale.ROOT).startsWith(n) && !pick.contains(b)) { pick.add(b); found = true; break; }
                if (!found) p.sendSystemMessage(Component.literal("No bot of yours called \"" + name + "\"."));
            }
        }
        if (pick.isEmpty()) { p.sendSystemMessage(Component.literal("No matching bots of yours.")); return; }
        dismissBots(p, pick);
    }

    /** Remove bots cleanly: drop what they carry, give back their spawn egg, forget them everywhere. */
    private static void dismissBots(ServerPlayer p, java.util.List<BuilderBotEntity> bots) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (BuilderBotEntity b : bots) {
            if (!b.isOwner(p)) continue;
            names.add(b.getName().getString());
            b.botBrain().stop();
            com.builderbot.brain.Roles.stand(b);
            var inv = b.botBrain().inv();
            for (int i = 0; i < inv.getContainerSize(); i++) { var st = inv.removeItemNoUpdate(i); if (!st.isEmpty()) b.spawnAtLocation(st); }
            // the egg it came from (a role egg if it has a role), named like the bot
            var egg = b.getRole().isEmpty() || !BuilderBotMod.ROLE_EGGS.containsKey(b.getRole())
                    ? new net.minecraft.world.item.ItemStack(BuilderBotMod.BOT_ITEM.get())
                    : new net.minecraft.world.item.ItemStack(BuilderBotMod.ROLE_EGGS.get(b.getRole()).get());
            if (b.hasCustomName()) egg.setHoverName(b.getCustomName());
            if (!p.getInventory().add(egg)) p.drop(egg, false);
            var crews = com.builderbot.brain.Crews.get(p.server);
            var crew = crews.crewOf(b.getUUID());
            if (crew != null) crews.remove(crew, b.getUUID());
            RemoteReach.forget(p.server, b.getUUID());
            if (b.level() instanceof net.minecraft.server.level.ServerLevel sl)
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, b.getX(), b.getY() + 0.6, b.getZ(), 20, 0.3, 0.5, 0.3, 0.02);
            b.discard();
        }
        p.sendSystemMessage(Component.literal("[Builder Bot] Dismissed " + names.size() + (names.size() == 1 ? " bot: " : " bots: ") + String.join(", ", names)
                + ". Their items dropped where they stood, and you got their eggs back."));
    }

    // ------------------------------------------------------------------ skits

    private static void roleCommand(BuilderBotEntity bot, ServerPlayer p, String text) {
        text = text.trim();
        String low = text.toLowerCase(java.util.Locale.ROOT);
        var R = com.builderbot.brain.Roles.class;
        if (low.equals("list") || low.equals("roles") || low.equals("help")) { bot.botBrain().say("Roles: " + com.builderbot.brain.Roles.list()); return; }
        if (low.equals("off") || low.equals("none") || low.equals("normal") || low.equals("clear")) {
            com.builderbot.brain.Roles.assign(bot, null, null);
            bot.botBrain().say("Out of character. Back to normal.");
            return;
        }
        if (low.equals("quiet") || low.equals("chatty")) {
            bot.setRoleQuiet(low.equals("quiet"));
            bot.botBrain().say(low.equals("quiet") ? "I'll only say my lines when you give them (/bot line ...)." : "I'll chime in now and then, in character.");
            return;
        }
        if (low.equals("post") || low.equals("here")) { bot.setPost(bot.blockPosition()); bot.botBrain().say("This is my post now."); return; }
        // "plaintiff against Mace Industries", "plaintiff vs Mace Industries", "prosecutor Mace Industries"
        String roleWords = text, target = null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(.+?)\\s+(?:against|vs\\.?|versus|suing|on)\\s+(.+)$").matcher(text);
        if (m.matches()) { roleWords = m.group(1); target = m.group(2); }
        var role = com.builderbot.brain.Roles.find(roleWords);
        if (role == null) { // maybe "<role> <target>" with no "against"
            String[] w = text.split("\\s+", 3);
            if (w.length >= 2 && (role = com.builderbot.brain.Roles.find(w[0] + " " + w[1])) != null) target = w.length > 2 ? w[2] : null;
            else if ((role = com.builderbot.brain.Roles.find(w[0])) != null) target = text.substring(w[0].length()).trim();
        }
        if (role == null) { bot.botBrain().say("I don't know that role. " + com.builderbot.brain.Roles.list()); return; }
        if (target != null && target.isBlank()) target = null;
        com.builderbot.brain.Roles.assign(bot, role, target);
        String t = bot.getRoleTarget();
        bot.botBrain().say("In character: " + role.title + (t.isEmpty() ? "" : " (case: " + t + ")") + ". I'll stay at this spot"
                + (role.seated ? " and sit on the nearest seat" : "") + ". Give me lines with /bot line <text>; /bot role off to stop.");
        if (role == com.builderbot.brain.Roles.Role.PRISONER) {
            var jail = com.builderbot.brain.Jails.get(p.server).existing(bot.getOwner() == null ? p.getUUID() : bot.getOwner());
            if (jail != null && !jail.inside(bot.level(), bot.position())) {
                BlockPos cell = jail.cellFor(bot.getUUID());
                bot.teleportTo(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
                bot.setPost(cell);
            }
        }
    }

    private static int jailCommand(CommandSourceStack src, String what) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        var jails = com.builderbot.brain.Jails.get(p.server);
        String[] w = what.trim().split("\\s+", 2);
        String verb = w[0].toLowerCase(java.util.Locale.ROOT), arg = w.length > 1 ? w[1].trim() : "";
        java.util.function.Consumer<String> tell = m -> p.sendSystemMessage(Component.literal("§6[Jail]§r " + m));
        // anyone locked up can always walk away from the skit
        if ((verb.equals("release") || verb.equals("free") || verb.equals("leave")) && (arg.equalsIgnoreCase("me") || arg.isEmpty() && !jails.holding(p.getUUID()).isEmpty())) {
            var held = jails.holding(p.getUUID());
            if (held.isEmpty()) { tell.accept("You're not in anyone's jail."); return 1; }
            if (!jails.canSelfRelease(p.getUUID())) {
                tell.accept("You can't let yourself out. Serve your time, or wait for the person who locked you up to release you.");
                return 1;
            }
            for (var j : held) jails.finishRelease(p.server, j, p.getUUID(), true);
            tell.accept("You're out of the skit. Nobody will chase you now.");
            return 1;
        }
        if (!jails.holding(p.getUUID()).isEmpty()) {
            tell.accept("You're a prisoner. You can't lock anyone up or run a jail from inside a cell.");
            return 1;
        }
        if (verb.equals("strict")) {
            if (!p.hasPermissions(2)) { tell.accept("Only an op can change the strict jail rule. It's " + (jails.strict ? "on" : "off") + " right now."); return 1; }
            String a = arg.toLowerCase(java.util.Locale.ROOT);
            if (a.equals("on") || a.equals("off")) { jails.strict = a.equals("on"); jails.changed(); }
            tell.accept(jails.strict
                    ? "Strict jail is ON for this server: prisoners can't use /bot jail release me. They get out when their time's up or when the person who jailed them releases them."
                    : "Strict jail is OFF: prisoners can leave the skit any time with /bot jail release me.");
            return 1;
        }
        var jail = jails.of(p.getUUID());
        switch (verb) {
            case "pos1", "corner1", "start" -> { jail.a = p.blockPosition(); jail.dim = p.level().dimension(); jails.changed(); tell.accept("First corner set at " + jail.a.toShortString() + ". Now stand at the opposite corner (up high) and type /bot jail pos2."); }
            case "pos2", "corner2", "end" -> {
                if (jail.a == null) { tell.accept("Set the first corner first: /bot jail pos1"); return 1; }
                jail.b = p.blockPosition();
                jails.changed();
                var x = jail.box();
                tell.accept("Jail set: " + (int) x.getXsize() + " x " + (int) x.getYsize() + " x " + (int) x.getZsize() + " blocks. Mark cells: stand in each cell and type /bot jail cell.");
            }
            case "here" -> {
                int r = 10;
                try { if (!arg.isEmpty()) r = Math.max(3, Math.min(64, Integer.parseInt(arg))); } catch (NumberFormatException ignored) {}
                jail.a = p.blockPosition().offset(-r, -3, -r); jail.b = p.blockPosition().offset(r, 8, r); jail.dim = p.level().dimension();
                jails.changed();
                tell.accept("Jail set to " + (2 * r + 1) + " x " + (2 * r + 1) + " blocks around you. Mark cells with /bot jail cell.");
            }
            case "cell" -> {
                if (!jail.ready()) { tell.accept("Set the jail first: /bot jail pos1 and pos2 (or /bot jail here 10)."); return 1; }
                if (!jail.inside(p.level(), p.position())) { tell.accept("Stand inside the jail to mark a cell."); return 1; }
                jail.cells.add(p.blockPosition());
                jails.changed();
                tell.accept("Cell " + jail.cells.size() + " marked.");
            }
            case "prisoner", "lock", "arrest", "add", "jail", "force" -> {
                boolean force = verb.equals("force");
                if (force && !p.hasPermissions(2)) { tell.accept("Only an op can use /bot jail force. Use /bot jail prisoner <name> instead."); return 1; }
                if (!jail.ready()) { tell.accept("Set the jail first: /bot jail pos1 and pos2 (or /bot jail here 10)."); return 1; }
                // "/bot jail prisoner Steve 10m" -> name + time (the rest)
                String[] na = arg.split("\\s+", 2);
                String who = na[0];
                long time = na.length > 1 ? com.builderbot.brain.Jails.parseTime(na[1]) : 0;
                if (na.length > 1 && time == 0) { tell.accept("I didn't understand the time \"" + na[1] + "\". Try 30s, 10m, 1h or 1h30m."); return 1; }
                ServerPlayer target = p.server.getPlayerList().getPlayerByName(who);
                if (target != null) {
                    if (target == p) { tell.accept("You can't jail yourself."); return 1; }
                    var took = jails.lockUp(jail, target, time);
                    if (force) { jail.forced.add(target.getUUID()); jails.changed(); }
                    boolean noExit = force || jails.strict;
                    String len = time > 0 ? " for " + com.builderbot.brain.Jails.timeLeft(time) : " until released";
                    target.sendSystemMessage(Component.literal("§6[Jail]§r " + p.getGameProfile().getName() + " locked you up" + len + ". You're in survival until you're out, and the guards will bring you back if you escape." + (noExit ? " You can't let yourself out: you're in until your time's up or " + p.getGameProfile().getName() + " releases you." : " Want out of the skit for real? Type /bot jail release me")));
                    if (!took.isEmpty()) target.sendSystemMessage(Component.literal("§6[Jail]§r Everything you had went into the evidence locker: " + com.builderbot.brain.Jails.summary(took) + ". You get it all back on release."));
                    tell.accept(target.getGameProfile().getName() + " is locked up in cell " + (jail.cellOf.getOrDefault(target.getUUID(), 0) + 1) + len + "."
                            + " They're in survival until released." + (force ? " They can't let themselves out; only you can release them." : ""));
                    return 1;
                }
                BuilderBotEntity b = findBot(null, p, who);
                if (b != null && b.isOwner(p)) {
                    com.builderbot.brain.Roles.assign(b, com.builderbot.brain.Roles.Role.PRISONER, null);
                    BlockPos cell = jail.cellFor(b.getUUID());
                    b.teleportTo(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
                    b.setPost(cell);
                    tell.accept(b.getName().getString() + " is locked up.");
                    return 1;
                }
                tell.accept("No online player or bot of yours called \"" + who + "\".");
            }
            case "release", "free" -> {
                ServerPlayer target = p.server.getPlayerList().getPlayerByName(arg);
                java.util.UUID id = target != null ? target.getUUID() : jail.prisoners.entrySet().stream().filter(e -> e.getValue().equalsIgnoreCase(arg)).map(java.util.Map.Entry::getKey).findFirst().orElse(null);
                if (id != null && jail.prisoners.containsKey(id)) {
                    var online = p.server.getPlayerList().getPlayer(id);
                    if (online == null) { tell.accept(arg + " is offline. They'll be let out when they log in."); jail.releaseAt.put(id, 1L); jails.changed(); return 1; }
                    jails.startRelease(p.server, jail, id, false);
                    tell.accept(jail.escorts.containsKey(id) ? "A guard is on the way to let " + arg + " out." : arg + " is free to go (things and game mode restored).");
                    return 1;
                }
                BuilderBotEntity b = findBot(null, p, arg);
                if (b != null && "prisoner".equals(b.getRole())) { com.builderbot.brain.Roles.assign(b, null, null); tell.accept(b.getName().getString() + " is free to go."); return 1; }
                tell.accept(arg + " isn't a prisoner here.");
            }
            case "zone", "area" -> {
                // "/bot jail zone yard pos1", "... pos2", "... remove"
                if (!jail.ready()) { tell.accept("Set the jail first."); return 1; }
                String[] z = arg.toLowerCase(java.util.Locale.ROOT).split("\\s+");
                if (z.length < 2) { tell.accept("Usage: /bot jail zone <yard|cafeteria|solitary|name> pos1 / pos2 / remove"); return 1; }
                String name = z[0].equals("cafe") || z[0].equals("canteen") || z[0].equals("mess") ? "cafeteria" : z[0].equals("solitary_confinement") || z[0].equals("hole") ? "solitary" : z[0];
                BlockPos[] ab = jail.zones.computeIfAbsent(name, k -> new BlockPos[2]);
                switch (z[1]) {
                    case "pos1", "corner1", "1" -> { ab[0] = p.blockPosition(); tell.accept(name + ": first corner set. Now the opposite corner: /bot jail zone " + name + " pos2"); }
                    case "pos2", "corner2", "2" -> {
                        ab[1] = p.blockPosition();
                        var box = jail.zone(name);
                        tell.accept(box == null ? name + ": second corner set; now set pos1." : name + " area set (" + (int) box.getXsize() + " x " + (int) box.getZsize() + ").");
                    }
                    case "remove", "delete", "clear" -> { jail.zones.remove(name); tell.accept(name + " area removed."); }
                    default -> tell.accept("Usage: /bot jail zone " + name + " pos1 / pos2 / remove");
                }
                jails.changed();
            }
            case "zones", "areas" -> tell.accept(jail.zones.isEmpty() ? "No areas yet. Try: /bot jail zone yard pos1 (and pos2), same for cafeteria and solitary."
                    : "Areas: " + String.join(", ", jail.zones.keySet().stream().map(n -> n + (jail.zone(n) == null ? " (unfinished)" : "")).toList()) + ".");
            case "mode", "time", "lockdown", "yard", "dinner", "lunch", "chow", "breakfast", "recess" -> {
                if (!jail.ready()) { tell.accept("Set the jail first."); return 1; }
                String m = (verb.equals("mode") || verb.equals("time") ? arg : verb).toLowerCase(java.util.Locale.ROOT).replace(" time", "").trim();
                m = switch (m) {
                    case "lockdown", "lock", "cells", "night", "bed", "lights out" -> "lockdown";
                    case "yard", "recess", "outside", "exercise" -> "yard";
                    case "dinner", "lunch", "chow", "breakfast", "food", "meal", "cafeteria" -> "dinner";
                    case "free", "open" -> "free";
                    default -> "";
                };
                if (m.isEmpty()) { tell.accept("Modes: lockdown, yard, dinner, free. For example: /bot jail mode dinner"); return 1; }
                if (jail.schedule) { jail.schedule = false; tell.accept("Automatic schedule turned off (you took over)."); }
                jails.setMode(p.server, jail, m);
                tell.accept("Jail is now in " + m + " mode." + (m.equals("dinner") && jail.zone("cafeteria") == null ? " Tip: mark the cafeteria area so guards know where dinner is: /bot jail zone cafeteria pos1/pos2." : "")
                        + (m.equals("yard") && jail.zone("yard") == null ? " Tip: mark the yard: /bot jail zone yard pos1/pos2." : ""));
            }
            case "schedule", "clock", "routine" -> {
                boolean on = !arg.equalsIgnoreCase("off");
                jail.schedule = on;
                jails.changed();
                tell.accept(on ? "Automatic prison day ON: yard in the morning, lunch at noon, yard in the afternoon, dinner at dusk, lockdown at night (follows the Minecraft clock)."
                        : "Automatic schedule OFF. Use /bot jail mode <lockdown|yard|dinner|free>.");
            }
            case "solitary", "hole" -> {
                if (!jail.ready()) { tell.accept("Set the jail first."); return 1; }
                String[] na = arg.split("\\s+", 2);
                if (na[0].equalsIgnoreCase("release") || na[0].equalsIgnoreCase("end") || na[0].equalsIgnoreCase("out")) {
                    String who = na.length > 1 ? na[1] : "";
                    ServerPlayer t = p.server.getPlayerList().getPlayerByName(who);
                    if (t == null || !jail.solitary.containsKey(t.getUUID())) { tell.accept(who + " isn't in solitary."); return 1; }
                    jails.endSolitary(jail, t.getUUID(), t);
                    tell.accept(who + " is out of solitary.");
                    return 1;
                }
                ServerPlayer t = p.server.getPlayerList().getPlayerByName(na[0]);
                if (t == null || !jail.prisoners.containsKey(t.getUUID())) { tell.accept("Only prisoners can go to solitary. Lock them up first: /bot jail prisoner " + na[0]); return 1; }
                long time = na.length > 1 ? com.builderbot.brain.Jails.parseTime(na[1]) : 0;
                jails.toSolitary(jail, t, time);
                String len = time > 0 ? " for " + com.builderbot.brain.Jails.timeLeft(time) : " until you let them out (/bot jail solitary release " + t.getGameProfile().getName() + ")";
                t.sendSystemMessage(Component.literal("§6[Jail]§r You've been sent to solitary confinement" + (time > 0 ? " for " + com.builderbot.brain.Jails.timeLeft(time) : "") + "."));
                tell.accept(t.getGameProfile().getName() + " is in solitary" + len + "." + (jail.zone("solitary") == null ? " (No solitary area marked, so they're kept in their cell. Mark one: /bot jail zone solitary pos1/pos2.)" : ""));
            }
            case "exit", "door", "gate" -> {
                if (!jail.ready()) { tell.accept("Set the jail first."); return 1; }
                jail.exit = p.blockPosition();
                jails.changed();
                tell.accept("Exit set: released prisoners are walked out here when there's no cell door to open.");
            }
            case "info", "list", "status" -> {
                if (!jail.ready()) { tell.accept("No jail yet. Stand at one corner and type /bot jail pos1, then the opposite corner /bot jail pos2."); return 1; }
                StringBuilder sb = new StringBuilder("Jail " + (int) jail.box().getXsize() + "x" + (int) jail.box().getZsize() + ", " + jail.cells.size() + " cells, mode: " + jail.mode
                        + (jail.schedule ? " (automatic schedule)" : "") + ", areas: " + (jail.zones.isEmpty() ? "none" : String.join(", ", jail.zones.keySet())) + ". Prisoners: ");
                if (jail.prisoners.isEmpty()) sb.append("none");
                else {
                    java.util.List<String> ps = new java.util.ArrayList<>();
                    long now = System.currentTimeMillis();
                    jail.prisoners.forEach((id, n) -> {
                        Long until = jail.releaseAt.get(id);
                        ps.add(n + (jail.inSolitary(id) ? " [SOLITARY]" : "") + (until != null && until > 1 ? " (" + com.builderbot.brain.Jails.timeLeft(until - now) + " left)" : " (until released)"));
                    });
                    sb.append(String.join(", ", ps));
                }
                int guards = 0, patrols = 0, cooks = 0;
                for (net.minecraft.server.level.ServerLevel l : p.server.getAllLevels())
                    for (net.minecraft.world.entity.Entity e : l.getAllEntities())
                        if (e instanceof BuilderBotEntity b && b.isOwner(p)) {
                            if (b.getRole().equals("guard") || b.getRole().equals("warden")) guards++;
                            if (b.getRole().equals("patrol")) patrols++;
                            if (b.getRole().equals("cook")) cooks++;
                        }
                sb.append(". Staff: ").append(guards).append(" cell guards, ").append(patrols).append(" perimeter guards, ").append(cooks).append(" cooks.");
                tell.accept(sb.toString());
            }
            case "clear", "delete", "remove" -> {
                for (var id : new java.util.ArrayList<>(jail.prisoners.keySet())) if (p.server.getPlayerList().getPlayer(id) != null) jails.finishRelease(p.server, jail, id, true);
                if (!jail.prisoners.isEmpty()) { tell.accept("Some prisoners are offline; their things are left in the locker until you remove the jail when they're on."); return 1; }
                jails.clear(p.getUUID()); tell.accept("Jail removed. All prisoners are free.");
            }
            default -> tell.accept("Jail commands: pos1, pos2 (or here <radius>), cell, exit, zone <yard|cafeteria|solitary> pos1/pos2, mode <lockdown|yard|dinner|free>, schedule on/off, prisoner <name> [time], solitary <name> [time], release <name>, info, clear. Prisoners can always type /bot jail release me.");
        }
        return 1;
    }

    private static void crew(BuilderBotEntity lead, ServerPlayer p, String cmd) {
        cmd = cmd.replaceFirst("^/?bot ", "").trim();
        String[] w = cmd.split("\\s+");
        UUID owner = lead.getOwner() != null ? lead.getOwner() : p.getUUID();
        com.builderbot.brain.Crews crews = com.builderbot.brain.Crews.get(p.server);
        String first = w[0].toLowerCase();

        // ---- managing named crews
        if (first.equals("create") || first.equals("new") || first.equals("make")) {
            if (w.length < 2) { lead.botBrain().say("Give the crew a name: /bot crew create Construction"); return; }
            String name = w[1];
            if (java.util.Set.of("create", "new", "make", "list", "all", "build", "stop", "status").contains(name.toLowerCase())) { lead.botBrain().say("Pick another name for the crew."); return; }
            var c = crews.create(owner, name);
            if (c.members.isEmpty()) crews.add(c, lead);
            lead.botBrain().say("Crew " + c.name + " is ready, with me as leader. Add bots: /bot crew " + c.name + " add <bot name> (or \"add all\").");
            return;
        }
        if (first.equals("list") || first.equals("crews")) {
            var mine = crews.of(owner);
            if (mine.isEmpty()) { lead.botBrain().say("You have no named crews yet. Make one: /bot crew create Construction"); return; }
            lead.botBrain().say("Your crews: " + mine.stream().map(c -> c.name + " (" + c.members.size() + " bots, leader "
                    + (c.leader == null ? "none" : c.names.getOrDefault(c.leader, "?")) + ")").collect(java.util.stream.Collectors.joining("; ")) + ".");
            return;
        }
        var crew = crews.find(owner, first);
        if (crew != null) { namedCrew(lead, p, crews, crew, w.length > 1 ? cmd.substring(cmd.indexOf(' ') + 1).trim() : "status"); return; }

        // ---- no crew name: all your bots on one job (as before)
        java.util.UUID prev = REMOTE_TARGET.get();
        REMOTE_TARGET.set(lead.getUUID());
        try { p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + cmd); }
        finally { REMOTE_TARGET.set(prev); }
        boolean everyone = java.util.Set.of("stop", "come", "tp", "recall", "continue").contains(first);
        int n = 0;
        for (net.minecraft.server.level.ServerLevel l : p.server.getAllLevels()) {
            for (net.minecraft.world.entity.Entity e : l.getAllEntities()) {
                if (!(e instanceof BuilderBotEntity other) || other == lead || !other.isOwner(p) || !other.isAlive()) continue;
                n++;
                if (everyone) {
                    REMOTE_TARGET.set(other.getUUID());
                    try { p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + cmd); }
                    finally { REMOTE_TARGET.set(prev); }
                } else {
                    other.botBrain().start(new com.builderbot.brain.HelpTask(lead), p);
                }
            }
        }
        if (n > 0 && !everyone) lead.botBrain().say("Crew of " + (n + 1) + " on it: I'm leading, the others are helping me.");
    }

    /** "/bot crew Construction <add|remove|leader|disband|status|any bot command>". */
    private static void namedCrew(BuilderBotEntity me, ServerPlayer p, com.builderbot.brain.Crews crews, com.builderbot.brain.Crews.Crew crew, String cmd) {
        String[] w = cmd.split("\\s+");
        String verb = w[0].toLowerCase();
        String rest = w.length > 1 ? cmd.substring(cmd.indexOf(' ') + 1).trim() : "";
        switch (verb) {
            case "add", "join", "hire" -> {
                java.util.List<BuilderBotEntity> add = new java.util.ArrayList<>();
                if (rest.isEmpty() || rest.equalsIgnoreCase("this") || rest.equalsIgnoreCase("me")) add.add(me);
                else if (rest.equalsIgnoreCase("all") || rest.equalsIgnoreCase("everyone")) {
                    for (net.minecraft.server.level.ServerLevel l : p.server.getAllLevels())
                        for (net.minecraft.world.entity.Entity e : l.getAllEntities())
                            if (e instanceof BuilderBotEntity b && b.isAlive() && b.isOwner(p)) add.add(b);
                } else {
                    for (String who : rest.split("\\s*,\\s*|\\s+and\\s+")) {
                        BuilderBotEntity b = findBot(me, p, who);
                        if (b == null) { me.botBrain().say("I can't find a bot called \"" + who + "\"."); continue; }
                        if (!b.isOwner(p)) { me.botBrain().say(b.getName().getString() + " isn't yours."); continue; }
                        add.add(b);
                    }
                }
                for (BuilderBotEntity b : add) crews.add(crew, b);
                if (!add.isEmpty()) me.botBrain().say("Crew " + crew.name + " now has " + crew.members.size() + " bots: " + memberNames(crew) + ".");
            }
            case "remove", "fire", "kick" -> {
                BuilderBotEntity b = rest.isEmpty() ? me : findBot(me, p, rest);
                if (b == null) { me.botBrain().say("I can't find a bot called \"" + rest + "\"."); return; }
                if (crews.remove(crew, b.getUUID())) {
                    if (b.botBrain().currentJob() instanceof com.builderbot.brain.HelpTask) b.botBrain().stop();
                    me.botBrain().say(b.getName().getString() + " left crew " + crew.name + ".");
                } else me.botBrain().say(b.getName().getString() + " isn't in crew " + crew.name + ".");
            }
            case "leader", "foreman", "lead" -> {
                BuilderBotEntity b = rest.isEmpty() ? me : findBot(me, p, rest);
                if (b == null) { me.botBrain().say("I can't find a bot called \"" + rest + "\"."); return; }
                crews.setLeader(crew, b);
                me.botBrain().say(b.getName().getString() + " now leads crew " + crew.name + ".");
            }
            case "disband", "delete" -> {
                for (BuilderBotEntity b : com.builderbot.brain.Crews.loaded(p.server, crew))
                    if (b.botBrain().currentJob() instanceof com.builderbot.brain.HelpTask) b.botBrain().stop();
                crews.disband(crew.owner, crew.name);
                me.botBrain().say("Crew " + crew.name + " is disbanded. The bots are still yours.");
            }
            case "status", "report", "info" -> {
                StringBuilder sb = new StringBuilder("Crew " + crew.name + " (" + crew.members.size() + " bots):");
                for (java.util.UUID u : crew.members) {
                    BuilderBotEntity b = com.builderbot.brain.Crews.bot(p.server, u);
                    String nm = crew.names.getOrDefault(u, "?") + (u.equals(crew.leader) ? " (leader)" : "");
                    if (b == null) { sb.append("\n- ").append(nm).append(": not loaded (far away or knocked out)"); continue; }
                    crew.names.put(u, b.getName().getString());
                    var brain = b.botBrain();
                    var job = brain.currentJob();
                    sb.append("\n- ").append(nm).append(": ").append(job == null ? "idle" : job.describe());
                    String why = brain.blocker();
                    if (!why.isEmpty()) sb.append(", right now: ").append(why);
                    sb.append(" [").append(String.format("%.0f", b.getHealth())).append(" hp").append(b.energyText()).append("]");
                }
                crews.touch();
                p.sendSystemMessage(Component.literal(sb.toString()));
            }
            default -> {
                var bots = com.builderbot.brain.Crews.loaded(p.server, crew);
                if (bots.isEmpty()) { me.botBrain().say("Nobody in crew " + crew.name + " is loaded right now."); return; }
                BuilderBotEntity lead = bots.get(0);
                boolean everyone = java.util.Set.of("stop", "come", "tp", "recall", "home", "follow", "unfollow", "hold").contains(verb);
                java.util.UUID prev = REMOTE_TARGET.get();
                try {
                    REMOTE_TARGET.set(lead.getUUID());
                    p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + cmd);
                    for (BuilderBotEntity o : bots) {
                        if (o == lead) continue;
                        if (everyone) {
                            REMOTE_TARGET.set(o.getUUID());
                            p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + cmd);
                        } else {
                            o.botBrain().start(new com.builderbot.brain.HelpTask(lead), p);
                        }
                    }
                } finally { REMOTE_TARGET.set(prev); }
                if (!everyone && bots.size() > 1) lead.botBrain().say("Crew " + crew.name + " (" + bots.size() + " bots) on it: I'm leading, the others are helping me.");
            }
        }
    }

    private static String memberNames(com.builderbot.brain.Crews.Crew c) {
        return c.members.stream().map(u -> c.names.getOrDefault(u, "?") + (u.equals(c.leader) ? " (leader)" : "")).collect(java.util.stream.Collectors.joining(", "));
    }

    private static String shopText(BuilderBotEntity bot) {
        if (bot.getShop().isEmpty()) return bot.getName().getString() + " isn't selling anything.";
        return bot.getName().getString() + " sells: " + bot.getShop().stream().map(l -> l.count() + " " + BotBrain.name(l.item()) + " for " + l.priceCount() + " "
                + BotBrain.name(l.price()) + " (" + bot.botBrain().count(l.item()) / Math.max(1, l.count()) + " left)").collect(java.util.stream.Collectors.joining("; ")) + ".";
    }

    @org.jetbrains.annotations.Nullable
    private static BuilderBotEntity findBot(BuilderBotEntity me, ServerPlayer p, String who) {
        String q = who.toLowerCase().replaceAll("'s?\\b", "").replaceAll("\\b(bot|robot|the|from)\\b", "").trim();
        for (net.minecraft.server.level.ServerLevel l : p.server.getAllLevels()) {
            for (net.minecraft.world.entity.Entity e : l.getAllEntities()) {
                if (!(e instanceof BuilderBotEntity o) || o == me) continue;
                String n = o.getName().getString().toLowerCase();
                java.util.UUID ow = o.getOwner();
                String on = ow == null ? "" : p.server.getProfileCache().get(ow).map(gp -> gp.getName().toLowerCase()).orElse("");
                if (n.startsWith(q) || on.startsWith(q)) return o;
            }
        }
        return null;
    }

    private static void buy(BuilderBotEntity bot, ServerPlayer p, String who, Item item, int times) {
        BuilderBotEntity seller = findBot(bot, p, who);
        if (seller == null) { bot.botBrain().say("I can't find a bot called " + who + "."); return; }
        BuilderBotEntity.Listing li = seller.getShop().stream().filter(l -> l.item() == item).findFirst().orElse(null);
        if (li == null) { bot.botBrain().say(shopText(seller)); return; }
        bot.botBrain().start(new com.builderbot.brain.BuyTask(seller, li, times), p);
    }

    /** Download a .nbt schematic from a link into the schematics folder (checked so only real schematics are kept). */
    private static void download(BuilderBotEntity bot, ServerPlayer p, String url, @org.jetbrains.annotations.Nullable String name) {
        if (!url.startsWith("https://")) { bot.botBrain().say("I only download from https:// links."); return; }
        String file = (name != null ? name : url.replaceAll("[?#].*$", "").replaceAll("^.*/", "")).replaceAll("(?i)\\.nbt$", "").replaceAll("[^A-Za-z0-9_\\-]", "_");
        if (file.isBlank()) file = "download";
        String finalFile = file;
        bot.botBrain().say("Downloading " + finalFile + ".nbt...");
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            String msg;
            try {
                var http = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.NORMAL).connectTimeout(java.time.Duration.ofSeconds(15)).build();
                var res = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).timeout(java.time.Duration.ofSeconds(60)).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                byte[] data = res.body();
                if (res.statusCode() != 200) msg = "the site said " + res.statusCode() + ". Use the schematic's direct download link.";
                else if (data.length > 8_000_000) msg = "that file is too big (over 8 MB).";
                else {
                    net.minecraft.nbt.CompoundTag t = net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(data));
                    if (!t.contains("blocks") || !t.contains("palette")) msg = "that isn't a schematic (.nbt) file.";
                    else {
                        java.nio.file.Files.createDirectories(Schematics.root());
                        java.nio.file.Files.write(Schematics.root().resolve(finalFile + ".nbt"), data);
                        msg = null;
                    }
                }
            } catch (Exception e) {
                msg = "the download didn't work (" + e.getMessage() + "). Make sure it's the direct link to the .nbt file.";
            }
            String m = msg;
            p.server.execute(() -> bot.botBrain().say(m == null ? "Got it! Saved as " + finalFile + ". Say \"preview " + finalFile + "\" or \"build " + finalFile + "\"."
                    : "I couldn't download it: " + m));
        });
    }

    /** Quick check of the things that most often go wrong, with what to fix. */
    private static void selftest(BuilderBotEntity bot, ServerPlayer p) {
        BotBrain b = bot.botBrain();
        List<String> ok = new java.util.ArrayList<>(), bad = new java.util.ArrayList<>();
        (bot.hasHome() ? ok : bad).add(bot.hasHome() ? "home is set" : "no home set (say \"set home\" in your base)");
        int chests = com.builderbot.brain.Storage.containers(b).size();
        (chests > 0 ? ok : bad).add(chests > 0 ? chests + " approved chests" : "no approved chests (say \"set home\" near your chests, or mark an area with the remote)");
        boolean plan = !com.builderbot.brain.Planner.rank(b, net.minecraft.world.item.Items.STICK).isEmpty();
        (plan ? ok : bad).add(plan ? "recipe planner works" : "the recipe planner can't even plan sticks (no trees or planks nearby?)");
        int schem = Schematics.list().size();
        ok.add(schem + " schematics in the folder");
        ok.add(bot.getMachines().size() + " learned machines");
        (com.builderbot.ai.AiBrain.enabled() ? ok : bad).add(com.builderbot.ai.AiBrain.enabled() ? "AI brain is on" : "AI brain is off (set the [ai] part of the config)");
        ok.add("armor " + bot.getArmorLevel() + "/5, strength " + bot.getStrengthLevel() + "/5");
        ok.add((bot.isCreativeMode() ? "creative" : "survival") + " mode");
        b.say("Self-test. OK: " + String.join(", ", ok) + "." + (bad.isEmpty() ? " Everything looks good!" : " Needs attention: " + String.join("; ", bad) + "."));
    }

    private static void supply(BuilderBotEntity bot, ServerPlayer p, @org.jetbrains.annotations.Nullable String name) {
        List<LearnedMachine> list;
        if (name != null) {
            LearnedMachine m = bot.getMachines().get(name.toLowerCase());
            if (m == null) { bot.botBrain().say("I don't know a machine called " + name + ". Hand me its schematic or say \"learn " + name + "\" first."); return; }
            list = List.of(m);
        } else if (!bot.getMachines().isEmpty()) {
            list = new java.util.ArrayList<>(bot.getMachines().values());
        } else {
            list = List.of(com.builderbot.brain.MachineDoctor.learn(bot.botBrain(), "your machines", p.blockPosition(), BotConfig.SCAN_RADIUS.get()));
        }
        bot.botBrain().say("Supplying " + (name != null ? name : "your machines") + ": fuelling blaze burners (lava buckets first) and topping up materials.");
        bot.botBrain().start(new MaintainTask(list, false, !bot.getMachines().isEmpty()).supplyOnly(), p);
    }

    private static void maintain(BuilderBotEntity bot, ServerPlayer p, @Nullable String name) {
        List<LearnedMachine> list = new java.util.ArrayList<>();
        if (name == null) list.addAll(bot.getMachines().values());
        else if (bot.getMachines().containsKey(name.toLowerCase())) list.add(bot.getMachines().get(name.toLowerCase()));
        if (list.isEmpty()) {
            bot.botBrain().say(name == null ? "I haven't learned any machines yet. Look at one and say \"learn <name>\"."
                    : "I don't know a machine called " + name + ".");
            return;
        }
        bot.botBrain().start(new MaintainTask(list, false, true), p);
    }

    // ------------------------------------------------------------------ commands

    private static int build(CommandContext<CommandSourceStack> c, int degrees) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        String name = StringArgumentType.getString(c, "schematic");
        Path file = Schematics.resolve(name, player.getGameProfile().getName());
        LearnedMachine learnedM = bot.getMachines().get(name.toLowerCase().trim().replace(' ', '_'));
        if (learnedM == null) learnedM = bot.getMachines().get(name.toLowerCase().replaceAll("(?i)\\s*(machine|farm|setup)$", "").trim());
        if (learnedM != null) { // a machine it learned: build a copy (with all its settings) where you're looking
            bot.botBrain().setBoss(player.getUUID());
            copy(bot, player, learnedM.name(), degrees);
            return 1;
        }
        String design = file == null ? com.builderbot.brain.Designs.match(name) : null;
        if (design != null) { // one it knows by heart: build it in front of you
            net.minecraft.world.phys.HitResult hit = player.pick(24, 0, false);
            BlockPos at = hit instanceof net.minecraft.world.phys.BlockHitResult bh && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                    ? bh.getBlockPos().above() : player.blockPosition().relative(player.getDirection(), 3);
            net.minecraft.core.Direction face = player.getDirection();
            BlockPos origin = at.relative(face.getCounterClockWise(), 3);
            List<BuildTask.Placement> pl = com.builderbot.brain.Designs.build(design, origin, face);
            BotBrain brain = bot.botBrain();
            BuildTask bt = new BuildTask(design, pl, brain);
            brain.start(bt, player);
            brain.say("Building " + com.builderbot.brain.Designs.NAMES.get(design) + " where you're looking. " + bt.materialReport(brain));
            return 1;
        }
        if (file == null) {
            bot.botBrain().setBoss(player.getUUID());
            String[] words = name.toLowerCase().split("[^a-z0-9]+");
            List<String> close = Schematics.list().stream().filter(s -> {
                String n = s.toLowerCase();
                for (String w : words) if (w.length() >= 3 && n.contains(w)) return true;
                return false;
            }).limit(5).toList();
            bot.botBrain().say("I don't have a schematic for " + name + "." + (close.isEmpty() ? "" : " Did you mean: " + String.join(", ", close) + "?")
                    + " I can build anything from a schematic and I'll gather all the materials myself. Download one (createmod.com has lots of Create designs),"
                    + " put the .nbt file in the schematics folder, and ask me again.");
            return 0;
        }
        return startBuild(bot, player, file, player.blockPosition(), rotation(degrees), Mirror.NONE) ? 1 : 0;
    }

    /** /bot build <schematic> at <x y z>: the schematic's corner goes exactly on that block, unrotated (for multi-piece builds). */
    private static int buildAt(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        String name = StringArgumentType.getString(c, "schematic");
        BlockPos at = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(c, "pos");
        Path file = Schematics.resolve(name, player.getGameProfile().getName());
        if (file == null) {
            player.sendSystemMessage(Component.literal("[Builder Bot] I can't find a schematic called " + name + "."));
            return 0;
        }
        bot.botBrain().setBoss(player.getUUID());
        return startBuild(bot, player, file, at, Rotation.NONE, Mirror.NONE) ? 1 : 0;
    }

    /** Right-clicking the bot with a positioned Create schematic. */
    public static void buildFromCreateSchematic(BuilderBotEntity bot, ServerPlayer player, ItemStack schematic) {
        CompoundTag tag = schematic.getTag();
        if (tag == null || !tag.getBoolean("Deployed")) {
            player.sendSystemMessage(Component.literal("[" + bot.getName().getString() + "] Show me where to build it first: right-click the ground with the schematic, "
                    + "move/rotate it how you like, then right-click me with it. (Sneak + right-click me with it to learn an existing machine instead.)"));
            return;
        }
        String file = tag.getString("File");
        String owner = tag.getString("Owner");
        BlockPos anchor = NbtUtils.readBlockPos(tag.getCompound("Anchor"));
        Rotation rot = Rotation.NONE;
        Mirror mir = Mirror.NONE;
        try { rot = Rotation.valueOf(tag.getString("Rotation")); } catch (Exception ignored) { }
        try { mir = Mirror.valueOf(tag.getString("Mirror")); } catch (Exception ignored) { }
        Path path = Schematics.resolve(file, owner.isEmpty() ? null : owner);
        if (path == null) {
            player.sendSystemMessage(Component.literal("[Builder Bot] I can't find the file " + file + " in the schematics folder."));
            return;
        }
        bot.botBrain().setBoss(player.getUUID());
        // already busy (or other schematics waiting): this one goes on the list and starts when the last one is done
        if (bot.botBrain().currentJob() != null || !bot.getQueue().isEmpty()) {
            String entry = "buildplaced " + String.join("|", file, owner, String.valueOf(anchor.getX()), String.valueOf(anchor.getY()),
                    String.valueOf(anchor.getZ()), rot.name(), mir.name());
            bot.getQueue().add(entry);
            int waiting = (int) bot.getQueue().stream().filter(q -> q.startsWith("buildplaced ")).count();
            com.builderbot.brain.Task cur = bot.botBrain().currentJob();
            String now = cur == null ? null : cur.describe();
            bot.botBrain().say("Got it: " + machineName(file) + " at " + anchor.toShortString() + " is #" + bot.getQueue().size() + " on my list"
                    + (now != null ? ", I'll start it after " + now : "") + ". (" + waiting + " schematic" + (waiting == 1 ? "" : "s")
                    + " waiting. Say \"queue\" to see them, \"queue clear\" to cancel.)");
            return;
        }
        if (startBuild(bot, player, path, anchor, rot, mir)) {
            bot.botBrain().say("Building it right where you placed it. I'll get the materials as I go, piece by piece."
                    + " Hand me more placed schematics any time and I'll build them one after another.");
        }
    }

    /** A placed schematic waiting on the to-do list: "file|owner|x|y|z|rotation|mirror". */
    private static void buildPlaced(BuilderBotEntity bot, ServerPlayer player, String spec) {
        String[] f = spec.split("\\|");
        if (f.length < 7) { bot.botBrain().say("That list entry is broken, skipping it."); return; }
        Path path = Schematics.resolve(f[0], f[1].isEmpty() ? null : f[1]);
        if (path == null) { bot.botBrain().say("I can't find the file " + f[0] + " any more, skipping it."); return; }
        BlockPos anchor;
        Rotation rot = Rotation.NONE;
        Mirror mir = Mirror.NONE;
        try {
            anchor = new BlockPos(Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]));
        } catch (NumberFormatException e) { bot.botBrain().say("That list entry is broken, skipping it."); return; }
        try { rot = Rotation.valueOf(f[5]); } catch (Exception ignored) { }
        try { mir = Mirror.valueOf(f[6]); } catch (Exception ignored) { }
        if (startBuild(bot, player, path, anchor, rot, mir)) {
            int left = (int) bot.getQueue().stream().filter(q -> q.startsWith("buildplaced ")).count();
            bot.botBrain().say("Starting " + machineName(f[0]) + " at " + anchor.toShortString() + "."
                    + (left > 0 ? " " + left + " more schematic" + (left == 1 ? "" : "s") + " after this." : " That's the last one on my list."));
        }
    }

    /** Learn the machine a Create schematic item shows, and find it in the world. */
    public static void learnFromCreateSchematic(BuilderBotEntity bot, ServerPlayer player, ItemStack schematic) {
        CompoundTag tag = schematic.getTag();
        String file = tag == null ? "" : tag.getString("File");
        String owner = tag == null ? "" : tag.getString("Owner");
        Path path = file.isEmpty() ? null : Schematics.resolve(file, owner.isEmpty() ? null : owner);
        if (path == null) {
            player.sendSystemMessage(Component.literal("[Builder Bot] I can't find the file " + file + " in the schematics folder."));
            return;
        }
        BlockPos anchor = null;
        Rotation rot = Rotation.NONE;
        Mirror mir = Mirror.NONE;
        if (tag.getBoolean("Deployed")) { // you placed it over the machine: use exactly that spot
            anchor = NbtUtils.readBlockPos(tag.getCompound("Anchor"));
            try { rot = Rotation.valueOf(tag.getString("Rotation")); } catch (Exception ignored) { }
            try { mir = Mirror.valueOf(tag.getString("Mirror")); } catch (Exception ignored) { }
        }
        String name = machineName(file);
        bot.botBrain().start(new com.builderbot.brain.LearnSchematicTask(name, path, anchor, rot, mir), player);
    }

    static String machineName(String file) {
        String n = Path.of(file).getFileName().toString().replaceAll("(?i)\\.nbt$", "").toLowerCase().replaceAll("[^a-z0-9]+", "_");
        n = n.replaceAll("^_+|_+$", "");
        return n.isEmpty() ? "machine" : n;
    }

    private static void learnSchematic(BuilderBotEntity bot, ServerPlayer p, String file, @org.jetbrains.annotations.Nullable String name) {
        Path path = Schematics.resolve(file, p.getGameProfile().getName());
        if (path == null) { bot.botBrain().say("I can't find a schematic called " + file + ". Say \"schematics\" to see the list."); return; }
        String n = name != null ? name.toLowerCase() : machineName(path.getFileName().toString());
        bot.botBrain().start(new com.builderbot.brain.LearnSchematicTask(n, path, null, Rotation.NONE, Mirror.NONE), p);
    }

    private static void findMachine(BuilderBotEntity bot, ServerPlayer p, String name) {
        String n = name.toLowerCase();
        String f = bot.getSchematicMachines().get(n);
        if (f == null) {
            bot.botBrain().say("I don't have a schematic for " + n + ". Hand me its schematic, or say \"learnschematic <file> " + n + "\".");
            return;
        }
        Path path = Path.of(f);
        if (!java.nio.file.Files.isRegularFile(path)) { bot.botBrain().say("The schematic file for " + n + " is gone."); return; }
        bot.botBrain().start(new com.builderbot.brain.LearnSchematicTask(n, path, null, Rotation.NONE, Mirror.NONE), p);
    }

    private static java.util.List<String> nearestBotNames(CommandSourceStack src) {
        try {
            ServerPlayer p = src.getPlayerOrException();
            BuilderBotEntity bot = nearestBot(src, p);
            return bot == null ? java.util.List.of() : new java.util.ArrayList<>(bot.getSchematicMachines().keySet());
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    private static boolean startBuild(BuilderBotEntity bot, ServerPlayer player, Path file, BlockPos anchor, Rotation rot, Mirror mir) {
        List<BuildTask.Placement> placements;
        try {
            placements = Schematics.load(file, anchor, rot, mir);
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("[Builder Bot] Couldn't read that schematic: " + e.getMessage()));
            return false;
        }
        if (placements.isEmpty()) {
            player.sendSystemMessage(Component.literal("[Builder Bot] That schematic is empty."));
            return false;
        }
        BotBrain brain = bot.botBrain();
        String name = file.getFileName().toString();
        BuildTask bt = new BuildTask(name, placements, brain).withSource(BotBrain.jobSource("file", file.toString(), anchor, rot, mir));
        try { bt.withDecor(Schematics.loadEntities(file, anchor, rot, mir), rot, mir); } catch (Exception ignored) {}
        brain.start(bt, player);
        BlockPos min = placements.stream().map(BuildTask.Placement::pos).reduce(BotCommands::min).orElse(anchor);
        BlockPos max = placements.stream().map(BuildTask.Placement::pos).reduce(BotCommands::max).orElse(anchor);
        brain.setBuildArea(min, max);
        long solid = placements.stream().filter(p -> !p.state().isAir()).count();
        brain.say("Building " + name + ": " + solid + " blocks from " + min.toShortString() + " to " + max.toShortString() + ". " + bt.materialReport(brain));
        return true;
    }

    private static int get(CommandContext<CommandSourceStack> c, int count, boolean mineOnly) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        Item item = ItemArgument.getItem(c, "item").getItem();
        BotBrain brain = bot.botBrain();
        int target = brain.count(item) + count;
        Task t = mineOnly ? new GatherTask(item, target) : new ObtainTask(item, target);
        brain.start(t, player);
        brain.say((mineOnly ? "Mining for " : "Getting ") + count + " " + BotBrain.name(item) + ".");
        return 1;
    }

    /** Get an exact amount and bring it to the player. {@code mineOnly} = go on a mining expedition for it. */
    private static int fetch(CommandContext<CommandSourceStack> c, int count, boolean mineOnly) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        Item item = ItemArgument.getItem(c, "item").getItem();
        BotBrain brain = bot.botBrain();
        brain.start(new FetchTask(item, count, mineOnly), player);
        brain.say("On it: " + count + " " + BotBrain.name(item) + " coming up. (/bot status to follow along)");
        return 1;
    }

    private static int come(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        boolean far = player.level() != bot.level() || player.distanceToSqr(bot) > 48 * 48;
        if (far) { // too far to walk: you called, so it pops straight over (any distance, any dimension)
            bot.botBrain().stop();
            bot.botBrain().setBoss(player.getUUID());
            bot.botBrain().say("You're far away, so I'm teleporting to you!" + (bot.botBrain().hasPausedJob()
                    ? " Say \"continue\" when you want me to get back to " + bot.botBrain().pausedJob().toLowerCase() + "." : ""));
            bot.botBrain().teleportToPlayer(player);
            return 1;
        }
        bot.botBrain().start(new GoToTask(player.blockPosition()), player);
        if (bot.botBrain().hasPausedJob()) bot.botBrain().say("Coming! Say \"continue\" when you want me to get back to " + bot.botBrain().pausedJob().toLowerCase() + ".");
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        bot.botBrain().stop();
        bot.botBrain().setBoss(player.getUUID());
        bot.botBrain().say(bot.botBrain().hasPausedJob() ? "Stopped. Say \"continue\" and I'll pick up where I left off (" + bot.botBrain().pausedJob() + ")." : "Stopped.");
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        BuilderBotEntity bot = nearestBot(c.getSource(), player);
        if (bot == null) return 0;
        String s = bot.botBrain().status();
        c.getSource().sendSuccess(() -> BotBrain.tagged(bot.getName().getString(), s), false);
        return 1;
    }

    private static int listSchematics(CommandContext<CommandSourceStack> c) {
        List<String> l = Schematics.list();
        String msg = l.isEmpty()
                ? "No schematics yet. Save some with Create's Schematic and Quill (they go to " + Schematics.root() + ")"
                : "Schematics: " + String.join(", ", l);
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return l.size();
    }

    /** Where job progress shows: on the remote (default), the phone only, the old bar at the top of the screen, or nowhere. */
    private static int progressSpot(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, @Nullable String where) {
        ServerPlayer p = c.getSource().getPlayer();
        if (p == null) return 0;
        if (where != null) {
            String w = where.toLowerCase();
            if (w.equals("screen") || w.equals("top") || w.equals("on")) w = "bar";
            if (w.equals("hud") || w.equals("corner")) w = "remote";
            if (!java.util.Set.of("remote", "phone", "bar", "off").contains(w)) {
                c.getSource().sendFailure(Component.literal("Use remote, phone, bar or off."));
                return 0;
            }
            p.getPersistentData().putString("builderbotProgress", w);
        }
        String now = com.builderbot.brain.BotBrain.progressSpot(p);
        String msg = switch (now) {
            case "remote" -> "Progress shows on your remote's screen, and in a small corner box only while you hold the remote.";
            case "phone" -> "Progress shows only on your remote's screen (open it to check).";
            case "bar" -> "Progress shows as a bar at the top of your screen while the bot works.";
            default -> "Progress is hidden. Ask \"status\" any time.";
        };
        c.getSource().sendSuccess(() -> Component.literal("[Builder Bot] " + msg + " Change it: /bot progress remote | phone | bar | off"), false);
        return 1;
    }

    /** A to-do list entry, readable. */
    static String queueText(String q) {
        if (!q.startsWith("buildplaced ")) return q;
        String[] f = q.substring(12).split("\\|");
        return f.length < 5 ? "build a schematic" : "build " + machineName(f[0]) + " at " + f[2] + ", " + f[3] + ", " + f[4];
    }

    /** Group remotes: control all linked bots at once, or one at a time. */
    private static int remoteCmd(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, String what, @Nullable String name) {
        ServerPlayer p = c.getSource().getPlayer();
        if (p == null) return 0;
        ItemStack remote = BotRemoteItem.findRemote(p, REMOTE_TARGET.get());
        if (remote.isEmpty()) { c.getSource().sendFailure(Component.literal("Hold your bot remote first.")); return 0; }
        java.util.LinkedHashMap<UUID, String> bots = BotRemoteItem.bots(remote);
        if (bots.isEmpty()) { c.getSource().sendFailure(Component.literal("This remote isn't linked yet: right-click your bots with it.")); return 0; }
        UUID pick = null;
        if (name != null) {
            String n = name.trim().toLowerCase();
            for (var e : bots.entrySet()) if (e.getValue().toLowerCase().equals(n)) pick = e.getKey();
            if (pick == null) for (var e : bots.entrySet()) if (e.getValue().toLowerCase().startsWith(n)) { pick = e.getKey(); break; }
            if (pick == null) { c.getSource().sendFailure(Component.literal("No bot called " + name + " on this remote. Linked: " + String.join(", ", bots.values()))); return 0; }
        }
        switch (what) {
            case "all" -> BotRemoteItem.setAll(remote, true);
            case "toggle" -> BotRemoteItem.setAll(remote, !BotRemoteItem.isAll(remote));
            case "one" -> { BotRemoteItem.setAll(remote, false); if (pick != null) BotRemoteItem.setActive(remote, pick); }
            case "next" -> {
                java.util.List<UUID> ids = new java.util.ArrayList<>(bots.keySet());
                int i = BotRemoteItem.isAll(remote) ? -1 : ids.indexOf(BotRemoteItem.linked(remote));
                BotRemoteItem.setAll(remote, false);
                BotRemoteItem.setActive(remote, ids.get((i + 1) % ids.size()));
            }
            case "unlink" -> { BotRemoteItem.unlink(remote, pick); c.getSource().sendSuccess(() -> Component.literal("[Remote] Unlinked " + name + "."), false); }
            default -> {}
        }
        String msg = "[Remote] Linked: " + String.join(", ", BotRemoteItem.bots(remote).values()) + ". Controlling: " + BotRemoteItem.modeText(remote) + ".";
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    // ------------------------------------------------------------------ helpers

    /** The bot a command is for: the one the phone is linked to (sent by the phone, or a remote in hand), else the nearest. */
    @Nullable
    private static BuilderBotEntity nearestBot(CommandSourceStack src, ServerPlayer player) {
        UUID linked = REMOTE_TARGET.get();
        boolean explicit = linked != null;
        if (linked == null) linked = BotRemoteItem.linked(player.getMainHandItem());
        if (linked == null) linked = BotRemoteItem.linked(player.getOffhandItem());
        if (linked == null) { // a remote anywhere in your inventory counts, not just in your hand
            for (int i = 0; i < player.getInventory().getContainerSize() && linked == null; i++) {
                net.minecraft.world.item.ItemStack s = player.getInventory().getItem(i);
                if (s.getItem() instanceof BotRemoteItem) linked = BotRemoteItem.linked(s);
            }
            if (linked != null) {
                BuilderBotEntity near = quietNearest(player); // a bot right next to you still wins over a pocketed remote
                if (near != null && player.distanceToSqr(near) < 16 * 16) return near;
            }
        }
        if (linked != null) {
            for (ServerLevel l : player.getServer().getAllLevels()) {
                if (l.getEntity(linked) instanceof BuilderBotEntity b && b.isAlive()) {
                    if (b.canControl(player)) return b;
                    src.sendFailure(Component.literal("That bot belongs to someone else."));
                    return null;
                }
            }
            // not loaded: wake it up wherever it is, and run this command when it appears
            if (!explicit && RemoteReach.wake(player, linked, PENDING_COMMAND.get() == null ? "come" : PENDING_COMMAND.get())) return null;
            src.sendFailure(Component.literal("I can't find your linked bot. It may have been picked up, or it hasn't been loaded since 9.9 (go near it once)."));
            return null;
        }
        BuilderBotEntity bot = quietNearest(player);
        if (bot == null) { // nothing nearby: your nearest loaded bot anywhere
            for (ServerLevel l : player.getServer().getAllLevels())
                for (net.minecraft.world.entity.Entity e : l.getAllEntities())
                    if (e instanceof BuilderBotEntity b && b.isAlive() && b.isOwner(player)
                            && (bot == null || (b.level() == player.level() && (bot.level() != player.level() || player.distanceToSqr(b) < player.distanceToSqr(bot))))) bot = b;
        }
        if (bot == null) {
            var mine = RemoteReach.ownedBy(player.server, player.getUUID());
            if (!mine.isEmpty() && RemoteReach.wake(player, mine.get(0), PENDING_COMMAND.get() == null ? "come" : PENDING_COMMAND.get())) return null;
            src.sendFailure(Component.literal("You don't have a Builder Bot yet. Craft one and place it."));
        }
        return bot;
    }

    @Nullable
    private static BuilderBotEntity quietBot(CommandSourceStack src) {
        return src.getEntity() instanceof ServerPlayer p ? quietNearest(p) : null;
    }

    /** Nearest bot this player is allowed to control (other players' bots are ignored). */
    @Nullable
    private static BuilderBotEntity quietNearest(ServerPlayer player) {
        return player.serverLevel()
                .getEntitiesOfClass(BuilderBotEntity.class, player.getBoundingBox().inflate(64), b -> b.canControl(player))
                .stream().min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
    }

    private static Rotation rotation(int degrees) {
        return switch (degrees) {
            case 90 -> Rotation.CLOCKWISE_90;
            case 180 -> Rotation.CLOCKWISE_180;
            case 270 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    private static BlockPos min(BlockPos a, BlockPos b) {
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
    }

    private static BlockPos max(BlockPos a, BlockPos b) {
        return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    private BotCommands() {}
}
