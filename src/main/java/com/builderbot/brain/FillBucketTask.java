package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * Fill buckets (water, lava, or any mod's liquid that has a bucket) from a source block nearby.
 * Never takes from near your base, except water pools that refill themselves.
 */
public class FillBucketTask extends Task {
    private final Item filled;
    private final int target;
    private BlockPos source;
    private boolean waiting;

    public FillBucketTask(Item filled, int target) {
        this.filled = filled;
        this.target = target;
    }

    @Nullable
    public static Fluid fluidOf(Item filled) {
        if (filled instanceof BucketItem bi && bi.getFluid() != Fluids.EMPTY) return bi.getFluid();
        return null;
    }

    /** Is there somewhere close by the bot could fill this kind of bucket? */
    public static boolean canFill(BotBrain b, Item filled) {
        Fluid f = fluidOf(filled);
        if (f == null) return false;
        String key = b.bot.getUUID() + ":" + filled;
        long now = b.level().getGameTime();
        Object[] c = CACHE.get(key);
        if (c != null && now - (Long) c[0] < 200) return (Boolean) c[1];
        boolean ok = findSource(b, f, 32, 10) != null;
        CACHE.put(key, new Object[]{now, ok});
        return ok;
    }

    private static final java.util.Map<String, Object[]> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    @Nullable
    static BlockPos findSource(BotBrain b, Fluid fluid, int r, int h) {
        ServerLevel l = b.level();
        BlockPos o = b.bot.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = -h; y <= h; y++) {
                    m.set(o.getX() + x, o.getY() + y, o.getZ() + z);
                    if (!l.isLoaded(m)) continue;
                    FluidState fs = l.getFluidState(m);
                    if (!fs.isSource() || !fs.getType().isSame(fluid)) continue;
                    double d = m.distSqr(o);
                    if (d >= bestD) continue;
                    if (!usable(b, l, m, fluid)) continue;
                    bestD = d;
                    best = m.immutable();
                }
            }
        }
        return best;
    }

    /** Self-refilling water anywhere; any other source only away from bases. */
    private static boolean usable(BotBrain b, ServerLevel l, BlockPos p, Fluid fluid) {
        if (infiniteWater(l, p, fluid)) return com.builderbot.Protection.botMayEdit(l, p, b.bot);
        return !b.nearBase(p, true, Set.of(), 1);
    }

    private static boolean infiniteWater(ServerLevel l, BlockPos p, Fluid fluid) {
        if (!fluid.isSame(Fluids.WATER)) return false;
        int n = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            FluidState fs = l.getFluidState(p.relative(d));
            if (fs.isSource() && fs.getType().isSame(Fluids.WATER)) n++;
        }
        return n >= 2;
    }

    @Override
    public Status tick(BotBrain b) {
        if (b.count(filled) >= target) return Status.DONE;
        Fluid fluid = fluidOf(filled);
        if (fluid == null) return fail(b, BotBrain.name(filled) + " isn't a bucket I can fill");
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) return fail(b, b.lastFailure);
        }
        if (b.count(Items.BUCKET) == 0) {
            if (!b.push(new ObtainTask(Items.BUCKET, Math.min(16, target - b.count(filled))))) return fail(b, b.lastFailure);
            waiting = true;
            return Status.RUNNING;
        }
        ServerLevel l = b.level();
        if (source == null || !l.getFluidState(source).isSource()) {
            source = findSource(b, fluid, 48, 16);
            if (source == null) return fail(b, "there's no " + BotBrain.name(filled).replace(" Bucket", "").toLowerCase()
                    + " I can take near here (I never take it from near your base)");
        }
        int a = b.approach(source, 3.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { source = null; return Status.RUNNING; }
        boolean keep = infiniteWater(l, source, fluid);
        b.remove(Items.BUCKET, 1);
        b.add(new ItemStack(filled));
        b.bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        l.playSound(null, source, fluid.isSame(Fluids.LAVA) ? net.minecraft.sounds.SoundEvents.BUCKET_FILL_LAVA
                : net.minecraft.sounds.SoundEvents.BUCKET_FILL, net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 1.0F);
        if (!keep) { l.setBlock(source, Blocks.AIR.defaultBlockState(), 3); source = null; }
        return Status.RUNNING;
    }

    @Override
    public String describe() {
        return "Fill " + target + " " + BotBrain.name(filled);
    }
}
