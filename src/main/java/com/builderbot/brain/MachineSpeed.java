package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * Speed a learned machine up (or back down): turns up its Rotation Speed Controllers and Creative Motors
 * (doubling, up to 256 RPM). Everything driven by them runs faster. Says if that makes it overstressed.
 */
public final class MachineSpeed {

    /** @param factor 2 = twice as fast, 0.5 = half. Returns what it changed (empty if there's nothing to turn up). */
    public static List<String> change(ServerLevel l, LearnedMachine m, double factor) {
        List<String> done = new ArrayList<>();
        for (BlockPos p : m.blocks().keySet()) {
            var id = ForgeRegistries.BLOCKS.getKey(l.getBlockState(p).getBlock());
            if (id == null) continue;
            String path = id.toString();
            if (!path.equals("create:rotation_speed_controller") && !path.equals("create:creative_motor")) continue;
            BlockEntity be = l.getBlockEntity(p);
            if (be == null) continue;
            CompoundTag t = be.saveWithoutMetadata();
            if (!t.contains("ScrollValue")) continue;
            int old = t.getInt("ScrollValue");
            int sign = old < 0 ? -1 : 1;
            int mag = Math.abs(old) == 0 ? 16 : Math.abs(old);
            int now = sign * Math.max(1, Math.min(256, (int) Math.round(mag * factor)));
            if (now == old) continue;
            t.putInt("ScrollValue", now);
            be.load(t);
            be.setChanged();
            l.sendBlockUpdated(p, l.getBlockState(p), l.getBlockState(p), 3);
            done.add((path.endsWith("motor") ? "creative motor" : "speed controller") + " at " + p.toShortString() + ": " + Math.abs(old) + " -> " + Math.abs(now) + " RPM");
        }
        return done;
    }

    private MachineSpeed() {}
}
