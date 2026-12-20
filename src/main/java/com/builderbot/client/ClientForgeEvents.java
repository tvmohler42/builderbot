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
            "collect", "sort", "build", "copy", "rebuild", "improve", "undo", "ranch", "cropfarm", "tend", "autofarm", "fields", "food", "autofood", "suit", "armory", "gear", "chest", "area", "give", "feed", "equip", "trust", "untrust", "trusted", "move", "fill", "help", "guide", "protect", "unprotect", "protections", "guard", "get", "mine", "craft", "gather", "come", "stop", "status", "sethome", "home", "check", "name");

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
        else if (r.command() != null) ClientAccess.send(r.command(), bot.id());
        else if (RAW.contains(rest.split(" ")[0].toLowerCase())) ClientAccess.send(rest, bot.id());
        else mc.player.displayClientMessage(Component.literal("[" + bot.name() + "] "
                + (r.error() != null ? r.error() : "Sorry, I didn't understand that.")), false);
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
        if (!VoiceCall.isActive() || event.getOverlay() != VanillaGuiOverlay.HOTBAR.type()) return;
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
