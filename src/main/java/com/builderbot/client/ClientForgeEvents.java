package com.builderbot.client;

import com.builderbot.BuilderBotMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;

@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientForgeEvents {
    /** First words that mean a message is already a raw /bot command. */
    private static final Set<String> RAW = Set.of("farm", "autocollect", "autocare", "learn", "forget", "maintain", "machines",
            "collect", "sort", "build", "copy", "rebuild", "improve", "undo", "ranch", "cropfarm", "tend", "autofarm", "fields", "food", "autofood", "suit", "armory", "gear", "chest", "area", "give", "feed", "equip", "trust", "untrust", "trusted", "move", "fill", "help", "guide", "protect", "unprotect", "protections", "guard", "ask", "autopilot", "get", "mine", "craft", "gather", "come", "tp", "mods", "supply", "show", "where", "upgrade", "upgrades", "hear", "mode", "store", "inventory", "continue", "jobs", "assist", "keep", "routine", "remember", "notes", "reserve", "then", "queue", "history", "stats", "recall", "personality", "faster", "slower", "advise", "preview", "confirm", "skin", "scout", "places", "raid", "trade", "crew", "sell", "shop", "buy", "download", "search", "selftest", "cards", "leaveit", "remote", "progress", "stop", "status", "sethome", "home", "check", "name");

    /** Holding the remote: sneak + scroll changes the height of the area you just made (Ctrl too = move its floor). */
    /** A player inside a bot is hidden: everyone sees the bot (the suit) instead. */
    @SubscribeEvent
    public static void hidePilot(net.minecraftforge.client.event.RenderPlayerEvent.Pre event) {
        if (event.getEntity().getVehicle() instanceof com.builderbot.BuilderBotEntity) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScroll(net.minecraftforge.client.event.InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.player.isShiftKeyDown()) return;
        net.minecraft.world.item.ItemStack held = mc.player.getMainHandItem();
        if (!held.is(BuilderBotMod.REMOTE.get())) return;
        String zone = com.builderbot.BotRemoteItem.lastZone(held);
        if (zone == null || event.getScrollDelta() == 0) return;
        event.setCanceled(true); // don't switch hotbar slots
        int d = event.getScrollDelta() > 0 ? 1 : -1;
        boolean floor = net.minecraft.client.gui.screens.Screen.hasControlDown();
        ClientAccess.send("area " + (floor ? "floor " : "height ") + zone + " " + (d > 0 ? "+1" : "-1"),
                com.builderbot.BotRemoteItem.linked(held));
    }

    /** Bot messages go on the phone's screen, and are read out loud during a call. */
    @SubscribeEvent
    public static void onChatReceived(ClientChatReceivedEvent event) {
        Component msg = event.getMessage();
        if (!"builderbot".equals(msg.getStyle().getInsertion())) return;
        String s = msg.getString();
        RemoteScreen.log(s);
        if (VoiceCall.isActive()) {
            int i = s.indexOf("] ");
            VoiceCall.speak(i >= 0 ? s.substring(i + 2) : s);
        }
    }

    /** Typing "Sparky, sort my chests" in normal chat talks to your bot instead of the server. */
    @SubscribeEvent
    public static void onChatSent(ClientChatEvent event) {
        ClientBots.Linked bot = ClientBots.linked();
        if (bot == null || !bot.named()) return;
        String msg = event.getMessage();
        String name = bot.name().toLowerCase();
        String lower = msg.toLowerCase();
        if (!lower.startsWith(name)) return;
        if (lower.length() > name.length() && ",:! ".indexOf(lower.charAt(name.length())) < 0) return;
        event.setCanceled(true);

        String rest = msg.substring(name.length()).replaceFirst("^[,:! ]+", "").trim();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.displayClientMessage(Component.literal("You \u2192 " + bot.name() + ": " + rest), false);
        if (rest.isEmpty()) {
            mc.player.displayClientMessage(Component.literal("[" + bot.name() + "] Yes?"), false);
            return;
        }
        VoiceParser.Result r = VoiceParser.parse(rest);
        if (r.hangUp()) VoiceCall.stop();
        else if (RAW.contains(rest.split(" ")[0].toLowerCase()) && r.command() == null) ClientAccess.send(rest, bot.id());
        else ClientAccess.send("hear " + (r.command() == null ? "" : r.command()) + " || " + rest, bot.id()); // AI first (or the quick rules)
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        while (ClientSetup.CALL_KEY.consumeClick()) {
            if (VoiceCall.isActive()) {
                VoiceCall.stop();
            } else {
                ClientBots.Linked bot = ClientBots.linked();
                VoiceCall.start(bot == null ? null : bot.id());
            }
        }
    }

    /** "On call" indicator, plus what it last heard you say. */
    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay() != VanillaGuiOverlay.HOTBAR.type()) return;
        ClientProgress.renderCorner(event.getGuiGraphics());
        if (!VoiceCall.isActive()) return;
        Minecraft mc = Minecraft.getInstance();
        GuiGraphics g = event.getGuiGraphics();
        ClientBots.Linked bot = ClientBots.linked();
        String name = bot == null ? ClientBots.DEFAULT_NAME : bot.name();
        g.drawString(mc.font, "\u260E On call with " + name + " (B to hang up)", 6, 6, 0xFFF2A33A);
        String heard = VoiceCall.lastHeard();
        if (!heard.isEmpty()) g.drawString(mc.font, "\"" + heard + "\"", 6, 18, 0xFFBBBBBB);
    }

    private ClientForgeEvents() {}
}
