package com.builderbot;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The in-game "Builder Bot Guide" book: how to set the bot up and what to tell it. */
public final class GuideBook {

    private static final String[] PAGES = {
            "§6§lBuilder Bot Guide§r\n\nYour robot helper!\n\nRight-click with the §lRemote§r to open its phone and give orders.\n\nOr press §lB§r to call it and just talk.\n\n§8Turn the page →",
            "§lStep 1: Chests§r\n\nIt only uses chests you allow.\n\nHold the Remote and §lsneak + right-click§r two corners of your storage room.\n\nOr look at a chest and say §o\"use this chest\"§r.",
            "§lStep 2: Name it§r\n\nSay §o\"your name is Sparky\"§r.\n\nThen in chat type:\n§oSparky, sort my chests§r\n\nOn a call, say its name first.\n\n§lStep 3: Home§r\nStand at your base and say §o\"set home\"§r.",
            "§lGet things§r\n\n§o\"get me 10 diamonds\"\n\"mine 20 iron\"\n\"make 32 andesite alloy\"\n\"get Steve 5 torches\"§r\n\nIt checks chests, crafts, mines, even goes to the Nether or End!",
            "§lFood & armor§r\n\n§o\"I'm hungry\"\n\"suit me up\"\n\"bring my diamond sword\"§r\n\nIt brings food on its own when you're hungry.\n\nMark armor chests:\n§o/bot armory add§r",
            "§lFarms§r\n\nLook at a flat spot:\n§o\"make a cow farm\"\n\"make a wheat farm\"§r\n\nThen:\n§o\"tend the farms\"§r\nIt breeds, harvests, replants and stores everything.",
            "§lStorage§r\n\n§o\"sort my chests\"\n\"call this area ores\"\n\"move the iron from mine to vault\"\n\"fill this chest\"§r\n\nFarm collectors:\n§o/bot farm add iron§r\nthen §o\"collect my iron farm\"§r",
            "§lMachines (Create)§r\n\nLook at a machine:\n§o\"learn this machine as alloy\"§r\n\nThen:\n§o\"maintain\"\n\"rebuild alloy\"\n\"copy alloy\"\n\"improve alloy\"\n\"undo alloy\"§r",
            "§lMachines from schematics§r\n\nHand me a Create schematic of a machine (sneak + right-click me with it).\n\nI read it, find that machine near me and learn it, then keep it exactly like the schematic.\n\nLost it? §o\"find alloy\"§r",
            "§lBuilding§r\n\nPlace a Create schematic, then right-click the bot with it.\n\nOr: §o\"build house\"§r\n(from your schematics folder)\n\n§o\"come here\"\n\"go home\"\n\"status\"\n\"stop\"§r",
            "§lSharing§r\n\nOnly you can boss it.\n\n§o\"listen to Steve too\"§r lets a friend use it.\n§o\"stop listening to Steve\"§r\n\nIt never touches other players' chests.",
            "§lVoice calls§r\n\nOne-time setup: download §lvosk-model-small-en-us§r from alphacephei.com/vosk/models\n\nUnzip into\n§oconfig/builderbot/§r\nrename it §ovosk-model§r",
            "§lAI brain§r\n\nPut an Anthropic API key in\n§oconfig/builderbot-common.toml§r\n(aiApiKey) and it understands anything:\n§o\"why isn't iron working?\"§r\n\n§lAutopilot§r\n§o\"autopilot on\"§r and it looks after everything.",
            "§lIf it gets hurt§r\n\nIt leaves a §lBot Grave§r with its stuff, wakes up at home and goes back for it.\n\nYou can right-click the grave too.\n\n§lMore help§r\n§o/bot help§r\nlists everything.",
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

    /** Short help for chat (/bot help and the phone's Help button). */
    public static final String[] HELP = {
            "Talk to me on the phone, by voice (B), in chat (\"Name, ...\") or with /bot:",
            "• Get things: \"get me 10 diamonds\", \"mine 20 iron\", \"make 32 alloy\", \"get Steve 5 torches\"",
            "• You: \"I'm hungry\", \"suit me up\", \"bring my diamond sword\"",
            "• Chests: sneak + right-click 2 corners with the remote, or \"use this chest\"; \"sort my chests\", \"fill this chest\", \"move iron from mine to vault\", \"call this area ores\"",
            "• Farms: \"make a cow farm\", \"make a wheat farm\", \"tend the farms\", /bot farm add <name> then \"collect my <name> farm\"",
            "• Machines: \"learn this machine as alloy\", \"maintain\", \"rebuild/copy/improve/undo alloy\", \"check my machines\"",
            "• Schematic machines: sneak + right-click me with a schematic, or /bot learnschematic <file> [name], then /bot find <name>",
            "• Building: right-click me with a placed Create schematic, or \"build house\"",
            "• Ask anything (AI brain, needs an API key in the config): \"why isn't my iron machine working?\"",
            "• \"autopilot on\": machines, farms, food, guarding and tidying on its own",
            "• Basics: \"come here\", \"go home\", \"set home\", \"status\", \"stop\", \"your name is Sparky\", \"listen to Steve too\"",
            "Lost the guide book? /bot guide",
    };

    private GuideBook() {}
}
