package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Pick the best armor piece for each slot from your armory (or storage), bring it, and put it on you. */
public class SuitTask extends Task {
    private record Pick(BlockPos chest, int slot, ItemStack preview, double score) {}

    private Map<EquipmentSlot, Pick> picks;
    private final java.util.UUID recipient; // null = whoever gave the order

    public SuitTask() { this(null); }

    public SuitTask(@org.jetbrains.annotations.Nullable java.util.UUID recipient) {
        this.recipient = recipient;
    }
    private final List<Pick> toFetch = new ArrayList<>();
    private final List<ItemStack> carrying = new ArrayList<>();
    private int idx;

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (picks == null) {
            List<BlockPos> sources = b.bot.getArmory().isEmpty() ? Storage.containers(b) : b.bot.getArmory();
            picks = new EnumMap<>(EquipmentSlot.class);
            for (BlockPos p : sources) {
                IItemHandler h = WorldScan.handler(b.level(), p, null);
                if (h == null) continue;
                for (int i = 0; i < h.getSlots(); i++) {
                    ItemStack s = h.getStackInSlot(i);
                    if (!(s.getItem() instanceof ArmorItem armor)) continue;
                    double score = armor.getDefense() * 10 + armor.getToughness() * 4 + (s.isEnchanted() ? 5 : 0)
                            + (s.isDamageableItem() ? 3.0 * (1 - s.getDamageValue() / (double) Math.max(1, s.getMaxDamage())) : 3);
                    EquipmentSlot slot = armor.getEquipmentSlot();
                    Pick cur = picks.get(slot);
                    if (cur == null || score > cur.score()) picks.put(slot, new Pick(p, i, s.copy(), score));
                }
            }
            if (picks.isEmpty()) {
                return fail(b, "I didn't find any armor in " + (b.bot.getArmory().isEmpty() ? "storage" : "your armory")
                        + ". Mark your armor chests with /bot armory add (look at each one)");
            }
            toFetch.addAll(picks.values());
            b.say("Getting your best armor...");
        }

        if (idx < toFetch.size()) {
            Pick pk = toFetch.get(idx);
            int a = b.approach(pk.chest(), 3.0);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            IItemHandler h = WorldScan.handler(b.level(), pk.chest(), null);
            if (a == BotBrain.ARRIVED && h != null && ItemStack.isSameItemSameTags(h.getStackInSlot(pk.slot()), pk.preview())) {
                ItemStack got = h.extractItem(pk.slot(), 1, false);
                if (!got.isEmpty()) carrying.add(got);
            }
            idx++;
            return Status.RUNNING;
        }

        ServerPlayer p = b.recipient(recipient);
        if (carrying.isEmpty()) return fail(b, "someone moved the armor before I could grab it");
        if (p == null || p.level() != b.level()) {
            carrying.forEach(b::add);
            b.say("I have your armor in my inventory. Come grab it!");
            return Status.DONE;
        }
        int a = b.approach(p.blockPosition(), 2.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        List<String> worn = new ArrayList<>(), given = new ArrayList<>();
        for (ItemStack s : carrying) {
            EquipmentSlot slot = ((ArmorItem) s.getItem()).getEquipmentSlot();
            if (p.getItemBySlot(slot).isEmpty()) {
                p.setItemSlot(slot, s);
                worn.add(s.getHoverName().getString());
            } else {
                if (!p.getInventory().add(s)) p.drop(s, false);
                given.add(s.getHoverName().getString());
            }
        }
        b.tell(p, "Suited up" + (recipient != null ? ", " + p.getName().getString() : "") + "! " + (worn.isEmpty() ? "" : "Put on: " + String.join(", ", worn) + ". ")
                + (given.isEmpty() ? "" : "You were already wearing something, so these are in your inventory: " + String.join(", ", given) + "."));
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Bring you a suit of armor";
    }
}
