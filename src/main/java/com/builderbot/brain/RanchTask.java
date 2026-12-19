package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Build a fenced pen, lead some animals of the chosen kind into it, and remember it as a ranch. */
public class RanchTask extends Task {
    private static final int HALF = 4; // fence ring is 9x9, inside is 7x7

    private final String name;
    private final EntityType<?> type;
    private final int keep;
    private final BlockPos center;

    private int phase = 0;
    private boolean waiting;
    private final List<BlockPos> fences = new ArrayList<>();
    private BlockPos inMin, inMax;
    private Animal leading;
    private int brought, searchTicks;

    public RanchTask(String name, EntityType<?> type, int keep, BlockPos center) {
        this.name = name;
        this.type = type;
        this.keep = keep;
        this.center = center.immutable();
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) return fail(b, "I couldn't build the pen: " + b.lastFailure);
        }
        ServerLevel l = b.level();
        switch (phase) {
            case 0 -> { // plan and build the fence
                List<BuildTask.Placement> pen = new ArrayList<>();
                int gy = groundAt(l, center).getY() + 1;
                for (int dx = -HALF; dx <= HALF; dx++) for (int dz = -HALF; dz <= HALF; dz++) {
                    if (Math.abs(dx) != HALF && Math.abs(dz) != HALF) continue;
                    BlockPos p = groundAt(l, center.offset(dx, 0, dz)).above();
                    BlockState st = (dx == 0 && dz == HALF)
                            ? Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH)
                            : Blocks.OAK_FENCE.defaultBlockState();
                    pen.add(new BuildTask.Placement(p, st));
                    fences.add(p);
                }
                inMin = new BlockPos(center.getX() - HALF + 1, gy, center.getZ() - HALF + 1);
                inMax = new BlockPos(center.getX() + HALF - 1, gy, center.getZ() + HALF - 1);
                b.say("Building a pen for " + type.getDescription().getString() + "s...");
                phase = 1;
                if (b.push(new BuildTask(name + " pen", pen, b))) waiting = true;
            }
            case 1 -> { // let the fences connect to each other
                for (BlockPos p : fences) {
                    BlockState st = l.getBlockState(p);
                    BlockState fixed = Block.updateFromNeighbourShapes(st, l, p);
                    if (fixed != st) l.setBlock(p, fixed, 3);
                }
                phase = 2;
            }
            case 2 -> { // lead animals in
                AABB inside = new AABB(inMin.getX(), inMin.getY() - 1, inMin.getZ(), inMax.getX() + 1, inMin.getY() + 3, inMax.getZ() + 1);
                int already = l.getEntitiesOfClass(Animal.class, inside, a -> a.getType() == type).size();
                int want = Math.max(2, Math.min(keep, 4));
                if (already >= want || brought >= want) { phase = 3; return Status.RUNNING; }

                if (leading == null || !leading.isAlive()) {
                    leading = l.getEntitiesOfClass(Animal.class, b.bot.getBoundingBox().inflate(48),
                                    a -> a.getType() == type && !a.isBaby() && !a.isLeashed() && !inside.contains(a.position())
                                            && !HuntTask.looksOwned(b, a))
                            .stream().min(Comparator.comparingDouble(b.bot::distanceToSqr)).orElse(null);
                    if (leading == null) {
                        if (++searchTicks > 200) { phase = 3; return Status.RUNNING; }
                        return Status.RUNNING;
                    }
                }
                if (!leading.isLeashed()) {
                    int a = b.approach(leading.blockPosition(), 2.5);
                    if (a == BotBrain.FAILED) { leading = null; return Status.RUNNING; }
                    if (a == BotBrain.ARRIVED) leading.setLeashedTo(b.bot, true);
                    return Status.RUNNING;
                }
                BlockPos mid = new BlockPos((inMin.getX() + inMax.getX()) / 2, inMin.getY(), inMax.getZ() + 2); // just outside the gate
                int a = b.approach(mid, 3.0);
                if (a == BotBrain.MOVING) return Status.RUNNING;
                leading.dropLeash(true, false);
                leading.teleportTo((inMin.getX() + inMax.getX()) / 2.0 + 0.5, inMin.getY(), (inMin.getZ() + inMax.getZ()) / 2.0 + 0.5);
                leading = null;
                brought++;
            }
            default -> {
                ResourceLocation id = EntityType.getKey(type);
                b.bot.getRanches().put(name.toLowerCase(), new Fields.Ranch(name, id, inMin, inMax, keep));
                int inPen = l.getEntitiesOfClass(Animal.class, new Fields.Ranch(name, id, inMin, inMax, keep).box(), x -> x.getType() == type).size();
                b.say("The " + name + " ranch is ready with " + inPen + " " + type.getDescription().getString() + (inPen == 1 ? "" : "s") + ". "
                        + (inPen < 2 ? "I couldn't find enough nearby. Bring two into the pen so I can breed them. " : "")
                        + "I'll keep about " + keep + ". Say \"tend the farms\" or set /bot autofarm <minutes>.");
                return Status.DONE;
            }
        }
        return Status.RUNNING;
    }

    /** Top solid block near this column (the ground). */
    static BlockPos groundAt(ServerLevel l, BlockPos near) {
        for (int dy = 3; dy >= -5; dy--) {
            BlockPos p = near.offset(0, dy, 0);
            BlockState st = l.getBlockState(p);
            BlockState up = l.getBlockState(p.above());
            if (!st.getCollisionShape(l, p).isEmpty() && (up.isAir() || up.canBeReplaced())) return p;
        }
        return near.below();
    }

    @Override
    public void onRemoved(BotBrain b) {
        if (leading != null && leading.isLeashed()) leading.dropLeash(true, false);
    }

    @Override
    public String describe() {
        return "Set up the " + name + " ranch";
    }
}
