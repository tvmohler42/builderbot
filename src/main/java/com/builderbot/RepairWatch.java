package com.builderbot;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Remembers what explosions (creepers, TNT...) blow up near a bot's home, so the bot can put it back. */
@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID)
public class RepairWatch {

    /** Someone broke a block that's part of a learned machine: the bot notices and puts it back (unless told "leave it"). */
    @SubscribeEvent
    public static void onBreak(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        java.util.List<BuilderBotEntity> bots;
        synchronized (BuilderBotEntity.LOADED) { bots = new java.util.ArrayList<>(BuilderBotEntity.LOADED); }
        for (BuilderBotEntity bot : bots) {
            if (!bot.isAlive() || bot.getHomeDim() != level.dimension() && bot.level() != level) continue;
            for (com.builderbot.brain.LearnedMachine m : bot.getMachines().values()) {
                BlockState want = m.blocks().get(pos);
                if (want == null || want.isAir() || com.builderbot.brain.MachineDoctor.isCatalyst(want)) continue;
                bot.getRepairs().put(pos.immutable(), want);
                bot.botBrain().noteBreak(pos.immutable(), m.name(), want, level, event.getPlayer());
                break;
            }
        }
    }

    @SubscribeEvent
    public static void onExplode(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos center = BlockPos.containing(event.getExplosion().getPosition());
        java.util.List<BuilderBotEntity> bots;
        synchronized (BuilderBotEntity.LOADED) { bots = new java.util.ArrayList<>(BuilderBotEntity.LOADED); }
        for (BuilderBotEntity bot : bots) {
            if (!bot.isAlive() || bot.getHomeDim() != level.dimension()) continue;
            int r = BotConfig.BASE_SAFE_RADIUS.get() + 16;
            boolean nearHome = bot.hasHome() && bot.getHome().distSqr(center) <= (double) r * r;
            boolean nearMachine = bot.getMachines().values().stream().anyMatch(m -> m.center().distSqr(center) <= (double) (m.radius() + 8) * (m.radius() + 8));
            if (!nearHome && !nearMachine && Protection.get(level).at(center) == null) continue;
            int n = 0;
            for (BlockPos p : event.getAffectedBlocks()) {
                BlockState st = level.getBlockState(p);
                if (st.isAir() || st.is(Blocks.TNT) || st.is(Blocks.FIRE) || !st.getFluidState().isEmpty()) continue;
                bot.getRepairs().putIfAbsent(p.immutable(), st);
                n++;
            }
            if (n > 0) bot.botBrain().noteDamage(n);
        }
    }
}
