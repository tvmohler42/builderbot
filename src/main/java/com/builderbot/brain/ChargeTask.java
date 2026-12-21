package com.builderbot.brain;

import com.builderbot.BotConfig;
import com.builderbot.ChargingDockBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Go to a Charging Dock and fill the battery (feeding the dock its own coal if the dock is empty). */
public class ChargeTask extends Task {
    private BlockPos dock;
    private int emptyTicks;

    public ChargeTask(BlockPos dock) { this.dock = dock; }

    @Nullable
    public static BlockPos nearestDock(BotBrain b) {
        BlockPos me = b.bot.blockPosition();
        long range = (long) BotConfig.DOCK_RANGE.get() * BotConfig.DOCK_RANGE.get();
        BlockPos best = null;
        long bestD = Long.MAX_VALUE;
        for (BlockPos p : ChargingDockBlockEntity.docks(b.level())) {
            long d = (long) p.distSqr(me);
            if (d > range || d >= bestD) continue;
            if (!(b.level().getBlockEntity(p) instanceof ChargingDockBlockEntity)) continue;
            best = p; bestD = d;
        }
        return best;
    }

    /** No dock around: burn coal/redstone from its own pockets. True if it charged at all. */
    public static boolean burnOwnFuel(BotBrain b) {
        boolean any = false;
        int target = (int) (b.bot.energyMax() * 0.9);
        for (int i = 0; i < b.inv().getContainerSize() && b.bot.getEnergy() < target; i++) {
            ItemStack s = b.inv().getItem(i);
            int fe = ChargingDockBlockEntity.fuelValue(s) / 2; // burning it itself is half as good as a dock
            if (fe <= 0 || s.is(net.minecraft.world.item.Items.LAVA_BUCKET)) continue;
            while (!s.isEmpty() && b.bot.getEnergy() < target) {
                s.shrink(1);
                b.bot.setEnergy(b.bot.getEnergy() + fe);
                any = true;
            }
        }
        if (any) b.say("Topped up my battery with fuel I was carrying: " + b.bot.energyPercent() + "%.");
        return any;
    }

    @Override
    public Status tick(BotBrain b) {
        if (!com.builderbot.BuilderBotEntity.energyOn() || b.bot.energyPercent() >= 95) {
            b.say("Charged: " + b.bot.energyPercent() + "%.");
            return Status.DONE;
        }
        if (!(b.level().getBlockEntity(dock) instanceof ChargingDockBlockEntity d)) {
            BlockPos other = nearestDock(b);
            if (other == null) return burnOwnFuel(b) ? Status.DONE : fail(b, "the Charging Dock is gone");
            dock = other;
            return Status.RUNNING;
        }
        int a = b.approach(dock, 2.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) return burnOwnFuel(b) ? Status.DONE : fail(b, "I can't reach the Charging Dock at " + dock.toShortString());

        int room = b.bot.energyMax() - b.bot.getEnergy();
        int got = d.storage().extractEnergy(Math.min(room, BotConfig.CHARGE_RATE.get()), false);
        if (got > 0) {
            b.bot.setEnergy(b.bot.getEnergy() + got);
            emptyTicks = 0;
            if (b.bot.tickCount % 10 == 0 && b.level() instanceof net.minecraft.server.level.ServerLevel sl)
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, b.bot.getX(), b.bot.getY() + 1, b.bot.getZ(), 4, 0.3, 0.5, 0.3, 0.05);
            return Status.RUNNING;
        }
        // the dock is empty: feed it coal we carry, or wait a bit for its power to come in
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            int fe = ChargingDockBlockEntity.fuelValue(s);
            if (fe > 0 && !s.is(net.minecraft.world.item.Items.LAVA_BUCKET)) { s.shrink(1); d.addFuel(fe); return Status.RUNNING; }
        }
        if (++emptyTicks == 1) b.say("The Charging Dock is empty. Feed it coal or redstone, or connect power, and I'll charge.");
        if (emptyTicks > 1200) return fail(b, "the Charging Dock stayed empty");
        return Status.RUNNING;
    }

    @Override
    public String describe() { return "Charge at the dock (" + dock.toShortString() + ")"; }
}
