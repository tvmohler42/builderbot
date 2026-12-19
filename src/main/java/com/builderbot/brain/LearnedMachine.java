package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything the bot remembers about one of your machines. */
public record LearnedMachine(String name, BlockPos center, int radius, int minY,
                             Map<BlockPos, BlockState> blocks,
                             Map<BlockPos, CompoundTag> data,
                             Map<BlockPos, Set<Item>> inputs,
                             List<BlockPos> outputs,
                             String summary) {

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Name", name);
        t.putLong("Center", center.asLong());
        t.putInt("Radius", radius);
        t.putInt("MinY", minY);
        t.putString("Summary", summary);
        ListTag bl = new ListTag();
        blocks.forEach((p, st) -> {
            CompoundTag e = new CompoundTag();
            e.putLong("P", p.asLong());
            e.put("S", NbtUtils.writeBlockState(st));
            CompoundTag d = data.get(p);
            if (d != null) e.put("D", d);
            bl.add(e);
        });
        t.put("Blocks", bl);
        ListTag in = new ListTag();
        inputs.forEach((p, items) -> {
            CompoundTag e = new CompoundTag();
            e.putLong("P", p.asLong());
            ListTag ids = new ListTag();
            for (Item it : items) ids.add(StringTag.valueOf(BuiltInRegistries.ITEM.getKey(it).toString()));
            e.put("Items", ids);
            in.add(e);
        });
        t.put("Inputs", in);
        t.putLongArray("Outputs", outputs.stream().mapToLong(BlockPos::asLong).toArray());
        return t;
    }

    public static LearnedMachine load(CompoundTag t) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        Map<BlockPos, CompoundTag> data = new LinkedHashMap<>();
        ListTag bl = t.getList("Blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < bl.size(); i++) {
            CompoundTag e = bl.getCompound(i);
            BlockPos p = BlockPos.of(e.getLong("P"));
            blocks.put(p, NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), e.getCompound("S")));
            if (e.contains("D", Tag.TAG_COMPOUND)) data.put(p, e.getCompound("D"));
        }
        int minY = t.contains("MinY") ? t.getInt("MinY")
                : blocks.keySet().stream().mapToInt(BlockPos::getY).min().orElse(BlockPos.of(t.getLong("Center")).getY());
        Map<BlockPos, Set<Item>> inputs = new LinkedHashMap<>();
        ListTag in = t.getList("Inputs", Tag.TAG_COMPOUND);
        for (int i = 0; i < in.size(); i++) {
            CompoundTag e = in.getCompound(i);
            Set<Item> items = new LinkedHashSet<>();
            ListTag ids = e.getList("Items", Tag.TAG_STRING);
            for (int j = 0; j < ids.size(); j++) {
                Item it = BuiltInRegistries.ITEM.get(new ResourceLocation(ids.getString(j)));
                if (it != Items.AIR) items.add(it);
            }
            inputs.put(BlockPos.of(e.getLong("P")), items);
        }
        List<BlockPos> outputs = new ArrayList<>();
        for (long l : t.getLongArray("Outputs")) outputs.add(BlockPos.of(l));
        return new LearnedMachine(t.getString("Name"), BlockPos.of(t.getLong("Center")), t.getInt("Radius"), minY,
                blocks, data, inputs, outputs, t.getString("Summary"));
    }
}
