package com.builderbot;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** A 54-slot window onto one page of the bot's big inventory, so a normal double-chest screen can show it. */
public class InventoryPage implements Container {
    public static final int SIZE = 54;
    private final Container all;
    private final int offset;

    public InventoryPage(Container all, int page) {
        this.all = all;
        this.offset = page * SIZE;
    }

    private boolean inRange(int slot) { return slot >= 0 && slot < SIZE && offset + slot < all.getContainerSize(); }

    @Override public int getContainerSize() { return SIZE; }
    @Override public boolean isEmpty() {
        for (int i = 0; i < SIZE; i++) if (!getItem(i).isEmpty()) return false;
        return true;
    }
    @Override public ItemStack getItem(int slot) { return inRange(slot) ? all.getItem(offset + slot) : ItemStack.EMPTY; }
    @Override public ItemStack removeItem(int slot, int amount) { return inRange(slot) ? all.removeItem(offset + slot, amount) : ItemStack.EMPTY; }
    @Override public ItemStack removeItemNoUpdate(int slot) { return inRange(slot) ? all.removeItemNoUpdate(offset + slot) : ItemStack.EMPTY; }
    @Override public void setItem(int slot, ItemStack stack) { if (inRange(slot)) all.setItem(offset + slot, stack); }
    @Override public void setChanged() { all.setChanged(); }
    @Override public boolean stillValid(Player player) { return all.stillValid(player); }
    @Override public void clearContent() { for (int i = 0; i < SIZE; i++) setItem(i, ItemStack.EMPTY); }
}
