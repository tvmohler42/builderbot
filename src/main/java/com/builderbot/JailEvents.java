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
            for (Jails.Jail j : new ArrayList<>(jails.all())) {
                if (!j.ready()) continue;
                var lvl = s.getLevel(j.dim);
                if (lvl == null) continue;
                // the prison day
                if (j.schedule) {
                    String want = Jails.scheduledMode(lvl.getDayTime());
                    if (!want.equals(j.mode)) jails.setMode(s, j, want);
                }
                if (j.closePending && lvl.getGameTime() >= j.graceUntil) {
                    j.closePending = false;
                    Roles.setDoors(lvl, null, j.cells, false, false, 6);
                }
                // solitary sentences that are up
                for (UUID id : new ArrayList<>(j.solitary.keySet()))
                    if (!j.inSolitary(id) && s.getPlayerList().getPlayer(id) != null) jails.endSolitary(j, id, s.getPlayerList().getPlayer(id));
                for (UUID id : new ArrayList<>(j.prisoners.keySet())) {
                    var p = s.getPlayerList().getPlayer(id);
                    if (p == null) continue;
                    // prisoners stay in survival, even if they switch modes
                    if (p.gameMode.getGameModeForPlayer() != net.minecraft.world.level.GameType.SURVIVAL && !j.escorts.containsKey(id)) {
                        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                        p.sendSystemMessage(Component.literal("§6[Jail]§r Prisoners stay in survival."));
                    }
                    Long until = j.releaseAt.get(id);
                    if (j.escorts.containsKey(id)) {
                        p.displayClientMessage(Component.literal("§6Sentence served: a guard is coming to let you out."), true);
                        if (game - j.escorts.get(id) > 1200) jails.finishRelease(s, j, id, true); // no guard made it in a minute
                    } else if (until != null && until > 0 && now >= until) {
                        jails.startRelease(s, j, id, false);
                    } else {
                        String what = j.inSolitary(id) ? "§4SOLITARY" + (j.solitary.get(id) == Long.MAX_VALUE ? "" : " " + Jails.timeLeft(j.solitary.get(id) - now))
                                : switch (j.mode) { case "yard" -> "§aYard time"; case "dinner" -> "§eChow time"; case "free" -> "§bFree time"; default -> "§cLockdown"; };
                        p.displayClientMessage(Component.literal(what + (until != null && until > 1 ? "§6 | sentence: " + Jails.timeLeft(until - now) + " left" : "")), true);
                    }
                }
            }
        } catch (Exception ex) {
            BuilderBotMod.LOG.warn("Builder Bot jail tick failed", ex);
        }
    }
}
