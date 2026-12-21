package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * After its owner dies: walk to the spot. If a grave mod made a grave, it never opens it (that's yours alone) - it
 * stays there keeping mobs off and shows you the way. Otherwise it picks up the items you dropped and brings back
 * exactly those (each item entity is removed as it's taken, so nothing is duplicated; they sit in its inventory until then).
 */
public class RecoverDropsTask extends Task {
    private static final int RADIUS = 8;

    private final BlockPos spot;
    private final ResourceKey<Level> dim;
    private final UUID owner;
    private final List<ItemStack> bag = new ArrayList<>();
    private int phase, ticks;
    private ItemEntity target;

    public RecoverDropsTask(BlockPos spot, ResourceKey<Level> dim, UUID owner) {
        this.spot = spot.immutable();
        this.dim = dim;
        this.owner = owner;
    }

    @Override
    public Status tick(BotBrain b) {
        ticks++;
        if (b.level().dimension() != dim) {
            b.say("You died in " + dim.location().getPath().replace('_', ' ') + " at " + spot.toShortString() + ". I can't get there from here.");
            return Status.DONE;
        }
        if (phase == 0) { // go there
            int a = b.approach(spot, 3);
            if (a == BotBrain.MOVING && ticks < 20 * 60 * 5) return Status.RUNNING;
            if (a != BotBrain.ARRIVED) { b.say("I couldn't reach the spot where you died (" + spot.toShortString() + ")."); return Status.DONE; }
            BlockPos grave = findGrave(b);
            if (grave != null) {
                b.say("Your grave is here at " + grave.toShortString() + ". Only you can open it, so I'll wait here and keep mobs away. Follow the trail!");
                if (!b.push(new GuideTask(grave, "your grave", owner, false))) return Status.DONE;
                phase = 9;
                return Status.RUNNING;
            }
            phase = 1;
        }
        if (phase == 9) return takeChildResult() == null ? Status.RUNNING : Status.DONE;
        if (phase == 1) { // pick up your things
            if (target == null || !target.isAlive()) {
                target = null;
                double bd = Double.MAX_VALUE;
                for (ItemEntity e : b.level().getEntitiesOfClass(ItemEntity.class, new AABB(spot).inflate(RADIUS), e -> e.isAlive() && e.getAge() < 6000)) {
                    double d = e.distanceToSqr(b.bot);
                    if (d < bd) { bd = d; target = e; }
                }
                if (target == null) { phase = 2; return Status.RUNNING; }
            }
            int a = b.approach(target.blockPosition(), 1.8);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            if (a == BotBrain.ARRIVED && target.isAlive()) {
                // into its inventory (so nothing is lost if the server stops), remembered exactly for the hand-back
                ItemStack got = target.getItem().copy();
                target.discard();
                bag.add(got.copy());
                b.add(got);
            } else if (target != null) target = null;
            return Status.RUNNING;
        }
        // bring it all back
        ServerPlayer p = b.recipient(owner);
        if (bag.isEmpty()) { b.say("I couldn't find any of your things where you died - they may have burned or despawned."); return Status.DONE; }
        if (p == null || p.level() != b.level()) return Status.RUNNING;
        int a = b.approach(p.blockPosition(), 2.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED && ticks < 20 * 60 * 10) return Status.RUNNING;
        int stacks = 0;
        for (ItemStack want : bag) {
            int left = want.getCount();
            for (int i = 0; i < b.inv().getContainerSize() && left > 0; i++) {
                ItemStack s = b.inv().getItem(i);
                if (!ItemStack.isSameItemSameTags(s, want)) continue;
                ItemStack out = s.split(Math.min(left, s.getCount()));
                left -= out.getCount();
                if (!p.getInventory().add(out) && !out.isEmpty()) p.drop(out, false);
            }
            if (left < want.getCount()) stacks++;
        }
        b.inv().setChanged();
        bag.clear();
        b.tell(p, "Got your things back: " + stacks + " stack" + (stacks == 1 ? "" : "s") + ".");
        return Status.DONE;
    }

    @Override
    public void onRemoved(BotBrain b) {
        if (!bag.isEmpty()) b.say("I'm holding your recovered things in my inventory (" + bag.size() + " stacks). Say \"inventory\" to take them.");
        bag.clear();
    }

    private BlockPos findGrave(BotBrain b) {
        for (BlockPos q : BlockPos.betweenClosed(spot.offset(-6, -6, -6), spot.offset(6, 6, 6))) {
            var key = BuiltInRegistries.BLOCK.getKey(b.level().getBlockState(q).getBlock());
            if (key.getPath().contains("grave") && !key.getNamespace().equals("builderbot")) return q.immutable();
        }
        return null;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() { return "getting your things back"; }
}
