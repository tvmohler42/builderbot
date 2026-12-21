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
    private static final java.util.Set<String> YES = java.util.Set.of("yes", "yeah", "yep", "y", "sure", "ok", "okay", "do it", "go ahead", "yes please", "yes do it");
    private static final java.util.Set<String> NO = java.util.Set.of("no", "nope", "n", "no thanks", "not now", "cancel", "nah");

    /** A plain "yes" / "no" typed in chat answers the bot's question (no need to say its name). */
    @SubscribeEvent
    public static void onChat(net.minecraftforge.event.ServerChatEvent event) {
        String msg = event.getRawText().toLowerCase().replaceAll("[^a-z ]", "").trim();
        boolean yes = YES.contains(msg), no = NO.contains(msg);
        String digits = event.getRawText().trim();
        if (digits.matches("[1-9]")) { // picking one of its numbered suggestions
            ServerPlayer p0 = event.getPlayer();
            int n = Integer.parseInt(digits);
            p0.getServer().execute(() -> {
                List<BuilderBotEntity> all;
                synchronized (BuilderBotEntity.LOADED) { all = new ArrayList<>(BuilderBotEntity.LOADED); }
                for (BuilderBotEntity bot : all)
                    if (bot.isAlive() && bot.canControl(p0) && bot.survival().choose(bot.botBrain(), p0, n)) return;
            });
            return;
        }
        if (!yes && !no) return;
        ServerPlayer p = event.getPlayer();
        p.getServer().execute(() -> { // after the chat line shows
            List<BuilderBotEntity> bots;
            synchronized (BuilderBotEntity.LOADED) { bots = new ArrayList<>(BuilderBotEntity.LOADED); }
            bots.sort(java.util.Comparator.comparingDouble(b -> b.level() == p.level() ? b.distanceToSqr(p) : Double.MAX_VALUE));
            for (BuilderBotEntity bot : bots) {
                if (!bot.isAlive() || !bot.canControl(p)) continue;
                var brain = bot.botBrain();
                if (yes) {
                    if (brain.acceptProposal()) return;
                    if (brain.hasPreview() && brain.confirmPreview(p)) return;
                } else {
                    if (brain.declineProposal()) return;
                    if (brain.hasPreview()) { brain.cancelPreview(); brain.say("OK, cancelled."); return; }
                }
            }
        });
    }

    /** Inside the bot you're protected like a suit of armor: the bot takes the hits (and you don't drown, burn or suffocate). */
    @SubscribeEvent
    public static void onPilotHurt(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        try { pilotHurt(event); } catch (Exception e) { BuilderBotMod.LOG.error("Builder Bot: suit protection error", e); }
    }

    private static void pilotHurt(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(p.getVehicle() instanceof BuilderBotEntity bot)) return;
        var src = event.getSource();
        if (src.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return; // /kill, the void
        event.setCanceled(true);
        if (src.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) || src.is(net.minecraft.world.damagesource.DamageTypes.DROWN)
                || src.is(net.minecraft.world.damagesource.DamageTypes.FALL) || src.is(net.minecraft.world.damagesource.DamageTypes.STARVE)) return;
        if (src.getEntity() == bot) return;
        bot.hurt(src, event.getAmount());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        try { respawn(event); } catch (Exception e) { BuilderBotMod.LOG.error("Builder Bot: death recovery error", e); }
    }

    private static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !BotConfig.SURVIVAL_RECOVERY.get()) return;
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (p.serverLevel().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY)) return; // nothing dropped
        Optional<GlobalPos> died = p.getLastDeathLocation();
        if (died.isEmpty()) return;
        List<BuilderBotEntity> bots;
        synchronized (BuilderBotEntity.LOADED) { bots = new ArrayList<>(BuilderBotEntity.LOADED); }
        for (BuilderBotEntity bot : bots) {
            if (!bot.isAlive() || !p.getUUID().equals(bot.getOwner())) continue; // always, not just in survival mode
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
