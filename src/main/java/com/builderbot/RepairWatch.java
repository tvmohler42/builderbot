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

    @SubscribeEvent
    public static void onExplode(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos center = BlockPos.containing(event.getExplosion().getPosition());
        for (BuilderBotEntity bot : level.getEntitiesOfClass(BuilderBotEntity.class, new net.minecraft.world.phys.AABB(center).inflate(160))) {
            if (!bot.hasHome() || bot.getHomeDim() != level.dimension()) continue;
            int r = BotConfig.BASE_SAFE_RADIUS.get() + 16;
            if (bot.getHome().distSqr(center) > (double) r * r && Protection.get(level).at(center) == null) continue;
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
