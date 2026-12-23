package com.builderbot;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The in-game "Builder Bot Guide" book: everything the bot can do, in 26 short chapters. */
public final class GuideBook {

    private static final String[] PAGES = {
            "§6§lBuilder Bot\n§6§lGuide§r\n\n§8Everything your robot helper can do.§r\n\nSay things to it, or type §o/bot <command>§r.\n\n§8Turn the page for the contents →",
            "§6§lContents§r\n1 Getting started\n2 Talking to it\n3 The remote\n4 Survival mode\n5 Bodyguard\n6 Getting things\n7 Finding things\n8 Storage\n9 Inventory",
            "§6§lContents (2)§r\n10 Farms & food\n11 Building\n12 Area jobs\n13 Machines\n14 Repairs\n15 Trips & mining\n16 Jobs & lists\n17 Upgrades\n18 Cards",
            "§6§lContents (3)§r\n19 Teamwork, crews, battery\n20 Bot shop\n21 Voice calls\n22 AI brain\n23 Looks & skins\n24 Knock-outs\n25 Settings\n26 Problems?",
            "§6§l1 Getting started§r\n§lCraft the bot:§r\n glass on top,\n iron blocks around\n a redstone block,\n a crafting table\n bottom middle.\n\nPlace it with the item. It's yours: only you (and friends you allow) can boss it.",
            "§6§lThe remote§r\n§lCraft:§r glass pane,\nredstone, iron ingot\n(top to bottom).\n\nRight-click the bot with it to link.\nRight-click the air to open its phone.",
            "§6§lFirst 3 things§r\n1. §o\"your name is Sparky\"§r\n\n2. Stand at your base:\n§o\"set home\"§r\n(it also starts using the chests near you)\n\n3. Read on, or say\n§o\"what should I do next\"§r",
            "§6§l2 Talking to it§r\n§l•§r The phone (remote)\n§l•§r Voice call: press §lB§r\n§l•§r Chat:\n  §oSparky, sort chests§r\n§l•§r Commands:\n  §o/bot sort§r\n\nPlain sentences work.",
            "§6§lYes and no§r\nFor big things it asks first:\n§o\"Want me to build a shelter? (yes / no)\"§r\n\nSay §o\"yes\"§r or §o\"no\"§r.\nNo = it won't ask about that again for a while.",
            "§6§lFriends§r\n§o\"listen to Steve too\"§r\nlets a friend give orders.\n§o\"stop listening to Steve\"§r\n\nIt never takes from other players' chests, only ones you allow.",
            "§6§l3 The remote§r\n§lMark storage:§r sneak + right-click two corners.\n§lHeight:§r sneak + scroll.\n\nThe phone shows its jobs, a §lProgress§r panel and buttons for common orders.",
            "§6§lMany bots§r\nRight-click more bots with the same remote to link them.\n§lSneak§r + right-click to unlink.\n\nThe mode button switches:\n§lAll bots§r (everyone obeys) or §lOnly one§r.\n§lNext bot§r cycles.",
            "§6§lProgress spot§r\nProgress shows on the phone, and in a corner box while you hold the remote.\n\n§o/bot progress phone§r\n§o/bot progress bar§r\n§o/bot progress off§r",
            "§6§l4 Survival mode§r\nNew world, nothing but the bot?\n\n§o\"help me survive\"§r\n\nIt follows you, keeps you fed and safe, and helps you get set up, one step at a time.",
            "§6§lHow it decides§r\nIt checks your tools, armor, food, hunger, health, bed, base, the time and if you're out in the open.\n\nThen it does the most useful thing. Things you have, it skips.",
            "§6§lSurvival: words§r\n§o\"get me started\"§r\n  stone tools\n§o\"I'm hungry\"§r\n§o\"build a shelter\"§r\n§o\"make me a bed\"§r\n§o\"iron run\"§r\n§o\"iron armor\"§r\n§o\"light up the base\"§r",
            "§6§lYour base§r\n§o\"find a base\"§r: it picks a flat dry spot and shows a ghost house.\n\n§o\"base here\"§r: in front of you.\n\nSay yes: it builds it, with chest, table, furnace, torches.",
            "§6§lNight & dying§r\nAt dusk, out in the open? It offers to lead you home or build a hut.\n\nIf you die, it walks to the spot and brings your things back. It never opens graves: it guards yours.",
            "§6§lNext step?§r\n§o\"what should I do next\"§r\n\nThe top 3 things to do, why, and what it can do for you.\n\n§o\"stop survival mode\"§r\nends it.",
            "§6§l5 Bodyguard§r\n§o\"follow me\"§r\n§o\"guard me\"§r\n  stays close, clears\n  hostiles near you\n§o\"hold position\"§r\n  guards this spot\n§o\"stop following\"§r",
            "§6§lIt protects you§r\nIf a mob attacks you (or a creeper sneaks up), it drops what it's doing, deals with it, then goes back to its job.\n\nIt hits back when hurt too.",
            "§6§l6 Getting things§r\n§o\"get me 10 diamonds\"§r\n§o\"mine 20 iron\"§r\n§o\"make 32 andesite alloy\"§r\n§o\"get Steve 5 torches\"§r\n\nIt checks chests, then crafts, smelts, mines or hunts for it.",
            "§6§lAny mod's recipes§r\nIt knows every recipe in the pack, Create included, and makes the parts it needs first.\n\nCan't make it? It asks the AI brain (if set up).\n\n§o/bot mods§r lists mods.",
            "§6§lGear§r\n§o\"suit me up\"§r\n  best armor\n§o\"bring my diamond sword\"§r\n\nArmor chests:\n§o/bot armory add§r\n\nHand it an item: it gives it back and says what you can make.",
            "§6§lRecipes§r\nIt knows every recipe in the pack.\n§o\"how do I make a piston\"§r\nshows it, with the 3x3 layout.\n§o/bot crafting§r\nopens its built-in crafting table.",
            "§6§lIts handbook§r\n§o\"how do I play\"§r basics\n§o\"teach me enchanting\"§r\n§o\"how do I fight a blaze\"§r\n§o/bot handbook nether§r\n  a chapter as a book\nIt gives tips when they fit. §o\"tips off\"§r",
            "§6§lWhat is it?§r\n§o\"what is a blaze rod\"§r\n§o\"is netherite valuable\"§r\n§o\"what's a hoglin\"§r\nFacts from the game itself, modded things too.\n§o\"what stage are we\"§r\nwhere we are, what's next.",
            "§6§l7 Finding things§r\n§o\"take me to diamonds\"§r\n§o\"take me to a village\"§r\n§o\"where can I find a desert\"§r\n§o\"help me find cows\"§r\n§o\"take me home\"§r",
            "§6§lHow it guides§r\nIt walks ahead and waits for you. A glowing trail points the way, and a light column marks the spot.\n\n§o\"point me to ...\"§r\n= trail only.",
            "§6§lWhere is it?§r\n§o/bot where <item>§r\nWhat it has, what's in your chests, where to dig.\n\n§o/bot places§r\nstructures it can find.\n§o/bot scout§r maps the area.",
            "§6§l8 Storage§r\n§o\"sort my chests\"§r\n§o\"use this chest\"§r\n§o\"call this area ores\"§r\n§o\"move the iron from mine to vault\"§r\n§o\"fill this chest\"§r",
            "§6§lStorage rules§r\n§o/bot reserve <item> <n>§r\n  always leave n\n§o/bot keep <item> <n>§r\n  keep n stocked\n\nFarm collectors:\n§o/bot farm add iron§r\n§o\"collect my iron farm\"§r",
            "§6§l9 Its inventory§r\nIt carries 12 chests' worth (324 slots).\n\n§o/bot inventory§r\nopens it, page by page.\n\n§o/bot store cobblestone§r\n§o/bot store all§r\nputs things in chests.",
            "§6§l10 Farms & food§r\nLook at a flat spot:\n§o\"make a cow farm\"§r\n§o\"make a wheat farm\"§r\n\n§o\"tend the farms\"§r\nbreeds, harvests, replants, stores.",
            "§6§lFood§r\nIt brings food when you're hungry.\n\nHunting: it never takes the last two animals of a kind, babies, or penned or named animals.",
            "§6§l11 Building§r\nPlace a Create schematic, then right-click the bot with it.\n\nIt builds right there, piece by piece, getting materials as it goes.",
            "§6§lSeveral builds§r\nStill building? Place and hand it more schematics: they go on its list and it does them one after another.\n\n§o/bot queue§r shows the list.",
            "§6§lBuilt-in designs§r\n§o\"build me a house\"§r\n§o\"build a storage room\"§r\n§o\"build a super smelter\"§r\n§o\"build a tree farm\"§r\n\nBuilt where you look. §o/bot build <file>§r from your schematics.",
            "§6§lPreview first§r\n§o/bot preview house§r\nshows a ghost.\n§o/bot preview rotate§r\n§o\"yes\"§r builds it.\n\n§o/bot download <link>§r\n§o/bot search <words>§r\nget schematics online.",
            "§6§lCreative mode§r\nOwner only:\n§o/bot mode creative§r\nit takes blocks from the creative menu (if the server allows).\n§o/bot mode survival§r\nit gathers everything.",
            "§6§l12 Area jobs§r\n§o\"clear out a 40 by 40 area and fill it with stone\"§r\n§o\"flatten 30 by 30\"§r\n§o\"dig a 10 by 10 hole 5 deep\"§r",
            "§6§lMore area jobs§r\n§o\"fill a 5x5x3 with dirt\"§r\n§o\"cobblestone wall around a 20 by 20\"§r\n\nAdd §o\"in front of me\"§r. It shows the outline and waits for yes. Chests and machines are left alone.",
            "§6§l13 Machines§r\nLook at a machine:\n§o\"learn this machine as alloy\"§r\n\nOr hand it the machine's schematic: it finds the machine and learns it.\n§o/bot find alloy§r",
            "§6§lMachine care§r\n§o\"maintain\"§r\n  fix, fuel, refill\n§o/bot check§r\n§o/bot show§r\n  red sparks point to it: a lever, a cold burner, no shears...",
            "§6§lMachine tools§r\n§o\"rebuild alloy\"§r\n§o\"copy alloy\"§r\n§o\"improve alloy\"§r\n§o\"undo alloy\"§r\n§o/bot faster alloy§r\n§o/bot advise alloy§r\n§o/bot supply§r feeds blaze burners lava",
            "§6§l14 Repairs§r\nSomeone breaks a block of a learned machine, or a creeper blows it up? It tells you and puts it back after 10 seconds.\n\nOn purpose? Say\n§o\"leave it\"§r.",
            "§6§lAnywhere§r\nIt keeps its own area loaded, so it works and fixes things even when you're far away.\n\nIt keeps your base safe: it never mines near your home.",
            "§6§lFlying§r\nIt has a little jetpack. Far jobs, catching up with you, a fight across a river: it flies over and lands, instead of teleporting.\n\n§8Server setting: allowFlight§r",
            "§6§lMech suit§r\n§o/bot suit mode§r\nnext to it: you're inside! WASD walk, look up + forward to fly.\nIt takes the hits for you.\n§o/bot suit mode off§r\nout, back to normal.",
            "§6§lAutopilot inside§r\n§o/bot auto§r\nit drives and does its jobs (or the survival plan) while you ride along and look around.\n§o/bot manual§r\nyou drive again.",
            "§6§l15 Trips & mining§r\nIt mines in real caves away from your base, and goes to another cave if one is blocked.\n\nNeeds something from the Nether or End? It goes there.",
            "§6§lAdventures§r\n§o/bot raid fortress§r\n§o/bot trade mending§r\n§o/bot scout 200§r\n§o\"come here\"§r\n§o\"go home\"§r\n§o/bot tp§r (if allowed)",
            "§6§l16 Jobs & lists§r\n§o\"stop\"§r\n§o\"continue\"§r the job you stopped\n§o\"continue building\"§r\n§o/bot jobs§r paused jobs\n§o\"status\"§r\n§o\"... then ...\"§r queue",
            "§6§lMemory§r\n§o/bot remember iron farm is east§r\n§o/bot notes§r\n§o/bot history§r\n§o/bot stats§r\n§o/bot routine on§r\nmorning chores daily.\n§o\"autopilot on\"§r\nlooks after it all.",
            "§6§l17 Upgrades§r\nSneak + right-click it with materials to upgrade.\n\n§o/bot upgrade armor§r\n  more health & defense\n§o/bot upgrade strength§r\n  hits harder\n§o/bot upgrades§r costs",
            "§6§l18 Upgrade cards§r\nCraft: gold nugget on top, paper + core + paper, redstone below.\n\nSneak + right-click the bot to install. Slots: 1 + armor level (max 6).\n§o/bot cards§r",
            "§6§lCards (1)§r\n§lMagnet§r iron: pulls items\n§lDeposit§r hopper: empties into chests\n§lSmelter§r furnace: smelts & cooks\n§lCompactor§r piston: packs into blocks",
            "§6§lCards (2)§r\n§lVoid§r pearl: deletes junk\n§lFeeder§r bread: feeds you\n§lSorter§r comparator: tidy inventory\n§lComposter§r composter: makes bone meal",
            "§6§lCards (3)§r\n§lRestock§r chest: refills your hotbar\n§lSpeed§r sugar: 30% faster\n§lBuilder§r bricks: builds 2x faster\n\n§o/bot cards remove <card>§r",
            "§6§l19 Teamwork§r\n§o/bot assist Hegadergin§r\nhelps another bot's job (shared builds go faster).\n\n§o/bot crew <command>§r\nall your bots on one job.",
            "§6§lNamed crews§r\n§o/bot crew create Builders§r\n§o/bot crew Builders add Sparky§r\n(or §oadd all§r)\n§o/bot crew Builders leader Sparky§r\n\nCrews are yours alone.",
            "§6§lCrew jobs§r\n§o/bot crew Builders build MTFull 0§r\nthe leader builds, the rest help.\n§o/bot crew Builders status§r\none line per bot.\n§ostop, come, continue§r work too.",
            "§6§lLost workers§r\nIf a crew bot is knocked out or wanders off, the others take over its blocks within 20 seconds.\n\nCrews are saved: after a restart say §o/bot crew Builders continue§r.",
            "§6§lBattery§r\nWorking uses power. At 20% a bot goes to a §lCharging Dock§r, fills up, then goes back to its job.\n\nIdle bots use nothing.\n§o/bot status§r shows it.",
            "§6§lCharging Dock§r\nCraft: copper, redstone, copper / iron, furnace, iron / 3 cobblestone.\n\nPower it with a cable (Forge Energy) or right-click it with coal, redstone, blaze rods or lava.",
            "§6§lNo dock?§r\nHand the bot coal or redstone (right-click it).\nIt also burns coal it's carrying when it runs low.\n\nServer owners can turn batteries off: energy, enabled = false.",
            "§6§lSkits & roles§r\n§o/bot role judge§r\n§o/bot role plaintiff against Mace Industries§r\n§o/bot role list§r all roles\n§o/bot role off§r\n\nDesk roles sit on the nearest Create seat.",
            "§6§lRole bots§r\nEggs for every role: Judge Bot, Guard Bot, Cook Bot...\n\nCraft a Builder Bot + a prop (judge: wooden axe, guard: iron sword).\n\nRename the egg to name the bot.",
            "§6§lLines§r\n§o/bot line Order in the court!§r\neveryone within 32 blocks hears it.\n\n§o/bot role quiet§r only your lines\n§o/bot sit§r / §o/bot stand§r\n§o/bot name Tylor Jr§r",
            "§6§lJail§r\n§o/bot jail pos1§r one corner\n§o/bot jail pos2§r other corner\n§o/bot jail cell§r in each cell\n§o/bot jail prisoner Steve§r\n§o/bot jail info§r",
            "§6§lSentences§r\n§o/bot jail prisoner Steve 10m§r\n(30s, 1h, 1h30m...)\nA countdown shows; when time's up a guard opens the cell.\n\nPrisoners go to survival; back to normal after.\n§o/bot jail exit§r",
            "§6§lJail areas§r\nMark each area like the jail:\n§o/bot jail zone yard pos1§r\n§o/bot jail zone yard pos2§r\nSame for §ocafeteria§r and §osolitary§r.\n§o/bot jail zones§r lists them.",
            "§6§lPrison day§r\n§o/bot jail mode yard§r\n§odinner, lockdown, free§r\nGuards announce it and open or shut the cells. 1 minute to move.\n§o/bot jail schedule on§r\nfollows the clock.",
            "§6§lSolitary§r\n§o/bot jail solitary Steve 5m§r\nThey stay in the solitary area, even at dinner.\n§o/bot jail solitary release Steve§r",
            "§6§lNo way out§r\nOps only:\n§o/bot jail force Steve 10m§r\nSteve can't use §o/bot jail release me§r.\n§o/bot jail strict on§r\nNobody can.\nOnly the jailer can release. Prisoners stay in survival and can't jail anyone.",
            "§6§lJail staff§r\n§o/bot role guard§r\nflies after escapees.\n§o/bot role patrol§r\nlaps outside.\n§o/bot role cook§r\nfeeds prisoners.\n\nPrisoners are stripped; guards search cells.",
            "§6§lCall from anywhere§r\nKeep the remote anywhere in your inventory and say §o/bot come§r.\n\nYour bot comes from any distance, even another dimension or unloaded chunks.",
            "§6§l20 Bot shop§r\nSell to friends:\n§o/bot sell diamond 1 for 8 emerald§r\n§o/bot shop Sparky§r\n§o/bot buy Sparky diamond§r\n\nTheir bot pays, yours delivers.",
            "§6§l21 Voice calls§r\nPress §lB§r to start a call, press again to hang up.\n\nThe speech model downloads by itself the first time (offline after that).\n\nOn a call, just talk.",
            "§6§lMic tips§r\nSet your mic as the Windows default.\n\nSpeak a whole sentence, then pause.\n\nIt shows what it heard in chat, so you can see mistakes.",
            "§6§l22 AI brain§r\nOptional, for hard questions and anything it doesn't know.\n\nconfig/\nbuilderbot-common.toml\n§laiProvider§r = auto\n§laiApiKey§r = your key\n§laiModel§r",
            "§6§lAI choices§r\n§lOpenRouter§r key (sk-or-): many models.\n§lAnthropic§r key (sk-ant-).\n§lNo key:§r local Ollama on your PC, free.\n\nSurvival choices never use the AI.",
            "§6§l23 Looks & skins§r\n§o/bot skin iron§r\nclassic, copper, iron, gold, diamond, netherite (unlocked by armor level).\n\n§o/bot skin player:Name§r\nlooks like a player.",
            "§6§l24 Knock-outs§r\nIf it's knocked out, it leaves a §lBot Grave§r with its things, wakes up at home and goes back for them.\n\nYou can right-click the grave too.",
            "§6§l25 Settings§r\n§o/bot personality quiet§r\n  chatty / normal / quiet\n§o/bot progress ...§r\n\nServer owners:\nconfig/\nbuilderbot-common.toml\n(teleport, survival, AI, chunks...)",
            "§6§lSurvival settings§r\n§lautonomy§r ask, balanced or full\n§lcombat§r passive, defend or aggressive\n§lallowTeleport§r\n§lallowGathering§r\n§lallowBuilding§r\n§ldeathRecovery§r",
            "§6§l26 Problems?§r\n§lSame version everywhere!§r The jar must match on your PC, the server and friends' PCs.\n\n§o/bot selftest§r\nchecks it works.\n§o/bot help§r quick list.",
            "§6§lStuck?§r\n§o\"stop\"§r then §o\"come here\"§r\n§o\"status\"§r what it's doing\nAsk it why (AI)\n\nLost this book?\n§o/bot guide§r\n\n§8Have fun!",
    };

    public static ItemStack create() {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        CompoundTag tag = book.getOrCreateTag();
        tag.putString("title", "Builder Bot Guide");
        tag.putString("author", "Builder Bot");
        tag.putBoolean("resolved", true);
        ListTag pages = new ListTag();
        for (String p : PAGES) pages.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(p))));
        tag.put("pages", pages);
        return book;
    }

    /** One handbook chapter as a written book: a page per topic (long topics run over several pages). */
    public static ItemStack handbook(String chapter, java.util.List<com.builderbot.brain.Knowledge.Entry> pages) {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        CompoundTag tag = book.getOrCreateTag();
        tag.putString("title", "Handbook: " + chapter);
        tag.putString("author", "Builder Bot");
        tag.putBoolean("resolved", true);
        ListTag list = new ListTag();
        list.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("§6§lBuilder Bot's\n§6§l" + chapter + " Handbook§r\n\n"
                + String.join("\n", pages.stream().map(e -> "• " + e.title()).toList())))));
        for (var e : pages) {
            String text = e.text().replace("\n", "\n\n");
            String head = "§6§l" + e.title() + "§r\n";
            int limit = 210;
            boolean first = true;
            while (!text.isEmpty()) {
                int cut = Math.min(text.length(), first ? limit - e.title().length() : limit);
                if (cut < text.length()) { int sp = text.lastIndexOf(' ', cut); if (sp > cut / 2) cut = sp; }
                String part = text.substring(0, cut).trim();
                text = text.substring(cut).trim();
                list.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal((first ? head : "") + part))));
                first = false;
            }
        }
        tag.put("pages", list);
        return book;
    }

    /** Short help for chat (/bot help and the phone's Help button). */
    public static final String[] HELP = {
            "Talk to me: the phone, a voice call (B), chat (\"Name, ...\") or /bot. Lost the guide book? /bot guide",
            "• Survival: \"help me survive\", \"what should I do next\", \"get me started\", \"I'm hungry\", \"build a shelter\", \"find a base\", \"iron run\", \"light up the base\"",
            "• Bodyguard: \"follow me\", \"guard me\", \"hold position\", \"stop following\"",
            "• Get things: \"get me 10 diamonds\", \"mine 20 iron\", \"make 32 alloy\", \"get Steve 5 torches\", \"suit me up\"",
            "• Find things: \"take me to diamonds / a village / a desert / cows / home\", \"point me to ...\", /bot where <item>",
            "• Chests: sneak + right-click 2 corners with the remote, \"use this chest\", \"sort my chests\", \"fill this chest\", \"store all\", /bot inventory",
            "• Building: right-click me with a placed schematic (hand me more to queue them), \"build me a house\", \"preview <name>\", \"confirm\"",
            "• Area jobs: \"clear out a 40 by 40 area and fill it with stone\", \"flatten 30 by 30\", \"dig a 10 by 10 hole 5 deep\"",
            "• Machines: \"learn this machine as alloy\", \"maintain\", \"show me the problem\", \"rebuild/copy/improve/undo alloy\", \"leave it\"",
            "• Farms: \"make a cow farm\", \"make a wheat farm\", \"tend the farms\"",
            "• Jobs: \"stop\", \"continue\", \"jobs\", \"queue\", \"status\", \"... then ...\", \"autopilot on\"",
            "• Remove bots: /bot dismiss (the one you're controlling), /bot dismiss <name>, /bot dismiss role guard, /bot dismiss crew Builders, /bot dismiss all confirm. You get their eggs back.",
            "• Skits: /bot role judge|lawyer|plaintiff against <name>|guard|patrol|cook|prisoner..., /bot line <text>, /bot sit, /bot jail pos1/pos2/cell/prisoner <name>",
            "• Crews: /bot crew create Builders, /bot crew Builders add all, /bot crew Builders build <schematic>, /bot crew Builders status",
            "• Battery: bots charge at a Charging Dock (or hand them coal); /bot status shows the battery. Your remote reaches bots at any distance.",
            "• Extras: upgrade cards (/bot cards), /bot upgrade armor|strength, \"help <player>\", /bot sell / shop / buy, skins",
    };

    private GuideBook() {}
}
