package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Feed Create blaze burners that are running low: lava buckets first (they last the longest), then
 * coal, charcoal or logs, from the bot's inventory or your approved storage.
 */
public class FuelBurnerTask extends Task {
    /** Best fuel first. */
    private static final Item[] FUELS = {Items.LAVA_BUCKET, Items.COAL_BLOCK, Items.COAL, Items.CHARCOAL, Items.DRIED_KELP_BLOCK, Items.OAK_LOG};

    private final List<BlockPos> burners;
    private int idx;
    private boolean fetching;
    private int fed;

    public FuelBurnerTask(List<BlockPos> burners) {
        this.burners = new ArrayList<>(burners);
    }

    public int fed() { return fed; }

    /** Burners in this set of blocks that need fuel now. */
    public static List<BlockPos> hungry(ServerLevel l, Iterable<BlockPos> blocks) {
        return hungry(l, blocks, false);
    }

    /** @param topUp also burners that are burning fine (when you asked me to supply the machine) */
    public static List<BlockPos> hungry(ServerLevel l, Iterable<BlockPos> blocks, boolean topUp) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : blocks) {
            BlockState st = l.getBlockState(p);
            if (!isBurner(st)) continue;
            if (topUp ? !heat(st).equals("none") && !heat(st).equals("seething") : needsFuel(l, p)) out.add(p.immutable());
        }
        return out;
    }

    private boolean topUp;
    public FuelBurnerTask topUp() { this.topUp = true; return this; }

    private boolean wants(ServerLevel l, BlockPos p) {
        if (!topUp) return needsFuel(l, p);
        String h = heat(l.getBlockState(p));
        return !h.equals("none") && !h.equals("seething");
    }

    public static boolean isBurner(BlockState st) {
        var id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
        return id != null && id.toString().equals("create:blaze_burner");
    }

    /** Smouldering or fading, or kindled with less than about a minute of fuel left. Empty burners (no blaze) are skipped. */
    public static boolean needsFuel(ServerLevel l, BlockPos p) {
        String heat = heat(l.getBlockState(p));
        if (heat.equals("none") || heat.equals("seething")) return false;
        if (heat.equals("smouldering") || heat.equals("fading")) return true;
        BlockEntity be = l.getBlockEntity(p);
        if (be == null) return false;
        CompoundTag t = be.saveWithoutMetadata();
        return t.contains("burnTimeRemaining") && t.getInt("burnTimeRemaining") < 1200;
    }

    private static String heat(BlockState st) {
        for (Property<?> prop : st.getProperties()) {
            if (prop.getName().equals("blaze")) return st.getValue(prop).toString().toLowerCase();
        }
        return "none";
    }

    @Override
    public Status tick(BotBrain b) {
        ServerLevel l = b.level();
        if (fetching) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            fetching = false;
            if (fuelInHand(b) == null) return fail(b, "the blaze burners need fuel and I couldn't find lava buckets, coal or logs in your storage");
        }
        while (idx < burners.size() && !wants(l, burners.get(idx))) idx++;
        if (idx >= burners.size()) return Status.DONE;

        Item fuel = fuelInHand(b);
        if (fuel == null) {
            Item want = fuelInStorage(b);
            if (want == null) want = Items.COAL; // nothing stored: try making or mining some coal close by
            int n = want == Items.LAVA_BUCKET ? Math.min(burners.size() - idx, 16) : Math.min(16, (burners.size() - idx) * 4);
            if (!b.push(new ObtainTask(want, n))) return fail(b, b.lastFailure);
            fetching = true;
            return Status.RUNNING;
        }

        BlockPos p = burners.get(idx);
        int a = b.approach(p, 3.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { idx++; return Status.RUNNING; }
        BlockEntity be = l.getBlockEntity(p);
        if (be != null && insert(be, new ItemStack(fuel))) {
            if (topUp && fed >= burners.size() * 2) { idx++; } // a couple of rounds each is plenty
            b.remove(fuel, 1);
            if (fuel == Items.LAVA_BUCKET) b.add(new ItemStack(Items.BUCKET));
            b.bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            b.showInHand(new ItemStack(fuel));
            fed++;
        } else {
            idx++; // won't take it right now (full, or that fuel isn't accepted)
        }
        return Status.RUNNING;
    }

    private static Item fuelInHand(BotBrain b) {
        for (Item f : FUELS) if (b.count(f) > 0) return f;
        return null;
    }

    private static Item fuelInStorage(BotBrain b) {
        List<BlockPos> chests = Storage.containers(b);
        for (Item f : FUELS) {
            for (BlockPos c : chests) {
                IItemHandler h = Storage.handler(b, c);
                if (h != null && Storage.contains(h, f)) return f;
            }
        }
        return null;
    }

    /** Create's own fuel logic (BlazeBurnerBlockEntity.tryUpdateFuel), found by reflection so there's no hard dependency. */
    private static boolean insert(BlockEntity be, ItemStack stack) {
        try {
            Method m = be.getClass().getMethod("tryUpdateFuel", ItemStack.class, boolean.class, boolean.class);
            Object r = m.invoke(be, stack, false, false);
            return r instanceof Boolean ok && ok;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public String describe() {
        return "Fuel blaze burners (" + Math.min(idx + 1, burners.size()) + "/" + burners.size() + ")";
    }
}
