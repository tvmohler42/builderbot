package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraftforge.items.IItemHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Raid a structure (fortress, bastion, temple, outpost...): find it, teleport there, clear out the monsters,
 * empty its loot chests, come home and put the loot in your chests. Retreats if it gets badly hurt.
 */
public class RaidTask extends Task {
    private final String place;
    private int phase, ticks, quiet, kills;
    private boolean waiting;
    private BlockPos target, origin;
    private BoundingBox box;
    private final Map<Item, Integer> loot = new LinkedHashMap<>();

    public RaidTask(String place) {
        this.place = place;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        ServerLevel l = b.level();
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (phase == 9) return Status.DONE;
        }
        switch (phase) {
            case 0 -> { // find it
                if (l.dimension() != Places.dimensionOf(place)) {
                    return fail(b, "the " + place + " is in " + (Places.dimensionOf(place) == net.minecraft.world.level.Level.NETHER ? "the Nether" : "another dimension")
                            + ". Take me there first (or go through a portal with me), then say \"raid the " + place + "\" again");
                }
                origin = b.bot.blockPosition();
                b.say("Looking for the nearest " + place + "...");
                target = Places.locate(l, place, origin, 64);
                if (target == null) return fail(b, "I couldn't find a " + place + " within about 1000 blocks");
                b.say("Found a " + place + " " + Places.direction(origin, target) + " away. Heading there to clear it out.");
                l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(target), 3, target);
                phase = 1;
            }
            case 1 -> { // wait for it to load, then work out its size and land somewhere safe inside
                l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(target), 3, target);
                if (!l.hasChunk(target.getX() >> 4, target.getZ() >> 4)) { if (++ticks > 200) return fail(b, "the " + place + " wouldn't load"); return Status.RUNNING; }
                Structure st = Places.structure(l, place);
                StructureStart start = st == null ? null : l.structureManager().getStructureAt(target, st);
                box = start != null && start.isValid() ? start.getBoundingBox() : new BoundingBox(target).inflatedBy(24);
                BlockPos land = landingSpot(l);
                if (land == null) return fail(b, "I couldn't find a safe spot to land at the " + place);
                b.bot.getNavigation().stop();
                b.bot.teleportTo(land.getX() + 0.5, land.getY(), land.getZ() + 0.5);
                ticks = 0;
                phase = 2;
            }
            case 2 -> { // fight
                l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(b.bot.blockPosition()), 2, b.bot.blockPosition());
                if (b.bot.getHealth() < b.bot.getMaxHealth() * 0.25F) {
                    b.bot.teleportTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
                    return fail(b, "it got too dangerous at the " + place + " (beat " + kills + " monsters first). Upgrade my armor and try again");
                }
                if (++ticks % 20 == 0) {
                    Mob next = null;
                    double best = Double.MAX_VALUE;
                    for (Mob m : l.getEntitiesOfClass(Mob.class, net.minecraft.world.phys.AABB.of(box).inflate(8))) {
                        if (!(m instanceof Enemy) || !m.isAlive()) continue;
                        double d = m.distanceToSqr(b.bot);
                        if (d < best) { best = d; next = m; }
                    }
                    if (next == null) quiet += 20;
                    else { quiet = 0; if (b.attack(next)) kills++; }
                }
                if (quiet >= 200 || ticks > 6000) { phase = 3; b.say("The " + place + " is clear (" + kills + " monsters). Grabbing the loot."); }
            }
            case 3 -> { // loot every chest in it
                int taken = 0;
                for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
                    for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                        if (!l.hasChunk(cx, cz)) continue;
                        for (BlockEntity be : l.getChunk(cx, cz).getBlockEntities().values()) {
                            if (!box.isInside(be.getBlockPos())) continue;
                            if (!(be instanceof RandomizableContainerBlockEntity rc)) continue;
                            rc.unpackLootTable(null);
                            IItemHandler h = WorldScan.handler(l, be.getBlockPos(), null);
                            if (h == null) continue;
                            for (int i = 0; i < h.getSlots(); i++) {
                                ItemStack s = h.extractItem(i, 64, false);
                                if (s.isEmpty()) continue;
                                loot.merge(s.getItem(), s.getCount(), Integer::sum);
                                taken += s.getCount();
                                b.add(s);
                            }
                        }
                    }
                }
                b.bot.teleportTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
                b.bot.stat("raids", 1);
                String top = loot.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(6)
                        .map(e -> e.getValue() + " " + BotBrain.name(e.getKey())).collect(java.util.stream.Collectors.joining(", "));
                b.say("Back from the " + place + "! Beat " + kills + " monsters and brought " + (taken == 0 ? "no loot (the chests were already empty)" : taken + " items: " + top) + ".");
                phase = 9;
                if (!loot.isEmpty() && !Storage.containers(b).isEmpty() && b.push(new DepositTask(loot))) { waiting = true; return Status.RUNNING; }
                return Status.DONE;
            }
            default -> { return Status.DONE; }
        }
        return Status.RUNNING;
    }

    /** Open, solid-floored spot inside the structure, nearest its middle. */
    private BlockPos landingSpot(ServerLevel l) {
        BlockPos c = box.getCenter();
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (int x = box.minX(); x <= box.maxX(); x += 2) {
            for (int z = box.minZ(); z <= box.maxZ(); z += 2) {
                for (int y = box.minY(); y <= box.maxY() + 2; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!l.isLoaded(p)) continue;
                    if (!l.getBlockState(p).isAir() || !l.getBlockState(p.above()).isAir()) continue;
                    var floor = l.getBlockState(p.below());
                    if (floor.getCollisionShape(l, p.below()).isEmpty() || !floor.getFluidState().isEmpty()) continue;
                    double d = p.distSqr(c);
                    if (d < bd) { bd = d; best = p; }
                }
            }
        }
        return best;
    }

    @Override
    public String describe() {
        return "Raid the " + place + (phase == 2 ? " (" + kills + " beaten)" : phase == 3 ? " (looting)" : "");
    }
}
