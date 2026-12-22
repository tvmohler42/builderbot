package com.builderbot;

import com.builderbot.brain.Jails;
import com.builderbot.brain.Roles;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.UUID;

/** Runs jail sentences: countdown for prisoners, release when time's up, closing cell doors again. */
@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID)
public final class JailEvents {
    private JailEvents() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null || s.getTickCount() % 20 != 0) return;
        try {
            Roles.closeDoors(s);
            Jails jails = Jails.get(s);
            long now = System.currentTimeMillis(), game = s.overworld().getGameTime();
            for (Jails.Jail j : jails.all()) {
                for (UUID id : new ArrayList<>(j.prisoners.keySet())) {
                    var p = s.getPlayerList().getPlayer(id);
                    if (p == null) continue;
                    Long until = j.releaseAt.get(id);
                    if (j.escorts.containsKey(id)) {
                        p.displayClientMessage(Component.literal("§6Sentence served: a guard is coming to let you out."), true);
                        if (game - j.escorts.get(id) > 1200) jails.finishRelease(s, j, id, true); // no guard made it in a minute
                    } else if (until != null && until > 0) {
                        if (now >= until) jails.startRelease(s, j, id, false);
                        else p.displayClientMessage(Component.literal("§6Jail: " + Jails.timeLeft(until - now) + " left"), true);
                    }
                }
            }
        } catch (Exception ex) {
            BuilderBotMod.LOG.warn("Builder Bot jail tick failed", ex);
        }
    }
}
