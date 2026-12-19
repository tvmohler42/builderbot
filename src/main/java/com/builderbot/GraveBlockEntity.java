package com.builderbot;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

public class GraveBlockEntity extends BlockEntity {
    private final List<ItemStack> items = new ArrayList<>();

    public GraveBlockEntity(BlockPos pos, BlockState state) {
        super(BuilderBotMod.GRAVE_BE.get(), pos, state);
    }

    public void store(List<ItemStack> stacks) {
        for (ItemStack s : stacks) if (!s.isEmpty()) items.add(s.copy());
        setChanged();
    }

    public List<ItemStack> takeAll() {
        List<ItemStack> out = new ArrayList<>(items);
        items.clear();
        setChanged();
        return out;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ListTag list = new ListTag();
        for (ItemStack s : items) list.add(s.save(new CompoundTag()));
        tag.put("Items", list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        items.clear();
        ListTag list = tag.getList("Items", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            ItemStack s = ItemStack.of(list.getCompound(i));
            if (!s.isEmpty()) items.add(s);
        }
    }
}
