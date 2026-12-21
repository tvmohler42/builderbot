package com.builderbot;

import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Death recovery: when a bot's owner respawns, the bot heads to where they died for their things. */
@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID)
public class SurvivalEvents {
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !BotConfig.SURVIVAL_RECOVERY.get()) return;
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Optional<GlobalPos> died = p.getLastDeathLocation();
        if (died.isEmpty()) return;
        List<BuilderBotEntity> bots;
        synchronized (BuilderBotEntity.LOADED) { bots = new ArrayList<>(BuilderBotEntity.LOADED); }
        for (BuilderBotEntity bot : bots) {
            if (!bot.isAlive() || !p.getUUID().equals(bot.getOwner()) || !bot.survival().on) continue;
            GlobalPos g = died.get();
            var brain = bot.botBrain();
            brain.setBoss(p.getUUID());
            if (bot.level().dimension() != g.dimension()) {
                brain.say("You died in " + g.dimension().location().getPath().replace('_', ' ') + " at " + g.pos().toShortString()
                        + ". I can't get there from here, but that's where your things are.");
                return;
            }
            brain.start(new com.builderbot.brain.RecoverDropsTask(g.pos(), g.dimension(), p.getUUID()), p.getUUID());
            brain.say("Oh no! I'm heading to where you died (" + g.pos().toShortString() + ") to get your things.");
            return; // one bot is enough
        }
    }
}
