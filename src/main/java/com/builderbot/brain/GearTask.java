package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TridentItem;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Bring specific gear: "minecraft:diamond_sword", or a kind like "sword", "bow", "boots", "pickaxe".
 * Takes the best copy from your armory (then storage) and puts it on you or in your hand.
 */
public class GearTask extends Task {
    private record Want(String label, Predicate<ItemStack> matches) {}
    private record Pick(Want want, @Nullable BlockPos chest, int slot, ItemStack preview, double score) {}

    private final List<Want> wants = new ArrayList<>();
    private final List<String> unknown = new ArrayList<>();
    private List<Pick> picks;
    private final List<String> missing = new ArrayList<>();
    private final List<ItemStack> carrying = new ArrayList<>();
    private int idx;

    private java.util.UUID recipient; // null = whoever gave the order

    public GearTask(String spec, @Nullable java.util.UUID recipient) {
        this(spec);
        this.recipient = recipient;
    }

    public GearTask(String spec) {
        for (String raw : spec.toLowerCase().split(",| and ")) {
            String w = raw.trim().replaceAll("^(my|the|a|an|some) ", "").trim();
            if (w.isEmpty()) continue;
            Want want = parse(w);
            if (want != null) wants.add(want);
            else unknown.add(w);
        }
    }

    @Nullable
    private static Want parse(String w) {
        String k = w.endsWith("s") && !w.equals("boots") && !w.equals("leggings") ? w.substring(0, w.length() - 1) : w;
        switch (k) {
            case "sword": return new Want("sword", s -> s.getItem() instanceof SwordItem);
            case "weapon": return new Want("weapon", s -> s.getItem() instanceof SwordItem || s.getItem() instanceof AxeItem);
            case "bow": return new Want("bow", s -> s.getItem() instanceof BowItem);
            case "crossbow": return new Want("crossbow", s -> s.getItem() instanceof CrossbowItem);
            case "trident": return new Want("trident", s -> s.getItem() instanceof TridentItem);
            case "shield": return new Want("shield", s -> s.getItem() instanceof ShieldItem);
            case "elytra": return new Want("elytra", s -> s.getItem() instanceof ElytraItem);
            case "pickaxe": case "pick": return new Want("pickaxe", s -> s.getItem() instanceof PickaxeItem);
            case "axe": return new Want("axe", s -> s.getItem() instanceof AxeItem);
            case "shovel": return new Want("shovel", s -> s.getItem() instanceof ShovelItem);
            case "hoe": return new Want("hoe", s -> s.getItem() instanceof HoeItem);
            case "helmet": case "hat": return armor("helmet", EquipmentSlot.HEAD);
            case "chestplate": case "chest plate": return armor("chestplate", EquipmentSlot.CHEST);
            case "leggings": case "legging": case "pants": return armor("leggings", EquipmentSlot.LEGS);
            case "boots": case "boot": return armor("boots", EquipmentSlot.FEET);
            default: break;
        }
        ResourceLocation id = ResourceLocation.tryParse(w.contains(":") ? w : "minecraft:" + w.replace(' ', '_'));
        if (id == null) return null;
        Item it = BuiltInRegistries.ITEM.get(id);
        if (it == Items.AIR) return null;
        return new Want(new ItemStack(it).getHoverName().getString(), s -> s.is(it));
    }

    private static Want armor(String label, EquipmentSlot slot) {
        return new Want(label, s -> s.getItem() instanceof ArmorItem a && a.getEquipmentSlot() == slot);
    }

    /** Better = stronger material, more enchantments, less worn. */
    private static double score(ItemStack s) {
        double v = 0;
        Item it = s.getItem();
        if (it instanceof ArmorItem a) v += a.getDefense() * 10 + a.getToughness() * 4;
        if (it instanceof SwordItem sw) v += sw.getDamage() * 10;
        else if (it instanceof DiggerItem d) v += d.getAttackDamage() * 5;
        if (it instanceof TieredItem t) v += t.getTier().getLevel() * 8 + t.getTier().getSpeed();
        v += s.getAllEnchantments().size() * 6;
        if (s.isDamageableItem()) v += 5.0 * (1 - s.getDamageValue() / (double) Math.max(1, s.getMaxDamage()));
        return v;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (picks == null) {
            if (wants.isEmpty()) return fail(b, "I didn't catch what to bring" + (unknown.isEmpty() ? "" : " (\"" + String.join(", ", unknown) + "\")"));
            Set<BlockPos> sources = new LinkedHashSet<>(b.bot.getArmory());
            sources.addAll(Storage.containers(b));
            picks = new ArrayList<>();
            Set<String> used = new LinkedHashSet<>(); // so "sword and sword" doesn't grab the same one twice
            for (Want w : wants) {
                Pick best = null;
                for (int i = 0; i < b.inv().getContainerSize(); i++) { // already carrying it?
                    ItemStack s = b.inv().getItem(i);
                    if (!s.isEmpty() && w.matches().test(s) && !used.contains("bot" + i) && (best == null || score(s) > best.score())) {
                        best = new Pick(w, null, i, s.copy(), score(s));
                    }
                }
                for (BlockPos p : sources) {
                    IItemHandler h = WorldScan.handler(b.level(), p, null);
                    if (h == null) continue;
                    for (int i = 0; i < h.getSlots(); i++) {
                        ItemStack s = h.getStackInSlot(i);
                        String key = p.asLong() + ":" + i;
                        if (!s.isEmpty() && w.matches().test(s) && !used.contains(key) && (best == null || score(s) > best.score())) {
                            best = new Pick(w, p, i, s.copy(), score(s));
                        }
                    }
                }
                if (best == null) missing.add(w.label());
                else {
                    picks.add(best);
                    used.add(best.chest() == null ? "bot" + best.slot() : best.chest().asLong() + ":" + best.slot());
                }
            }
            if (picks.isEmpty()) {
                return fail(b, "you don't have a " + String.join(" or ", missing) + " in your armory or storage. Say \"make a "
                        + missing.get(0) + "\" if you'd like me to craft one");
            }
        }

        if (idx < picks.size()) {
            Pick pk = picks.get(idx);
            if (pk.chest() == null) { // from the bot's own pockets
                ItemStack s = b.inv().getItem(pk.slot());
                if (ItemStack.isSameItemSameTags(s, pk.preview())) carrying.add(b.inv().removeItem(pk.slot(), 1));
                idx++;
                return Status.RUNNING;
            }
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

        if (carrying.isEmpty()) return fail(b, "someone moved it before I could grab it");
        ServerPlayer p = b.recipient(recipient);
        if (p == null || p.level() != b.level()) {
            carrying.forEach(b::add);
            b.say("I've got it in my inventory. Come grab it!");
            return Status.DONE;
        }
        int a = b.approach(p.blockPosition(), 2.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;

        List<String> done = new ArrayList<>();
        for (ItemStack s : carrying) {
            String name = s.getHoverName().getString();
            if (s.getItem() instanceof ArmorItem armor && p.getItemBySlot(armor.getEquipmentSlot()).isEmpty()) {
                p.setItemSlot(armor.getEquipmentSlot(), s);
                done.add(name + " (wearing it)");
            } else if (s.getItem() instanceof ElytraItem && p.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
                p.setItemSlot(EquipmentSlot.CHEST, s);
                done.add(name + " (wearing it)");
            } else if (s.getItem() instanceof ShieldItem && p.getOffhandItem().isEmpty()) {
                p.setItemInHand(InteractionHand.OFF_HAND, s);
                done.add(name + " (off-hand)");
            } else if (!(s.getItem() instanceof ArmorItem) && p.getMainHandItem().isEmpty()) {
                p.setItemInHand(InteractionHand.MAIN_HAND, s);
                done.add(name + " (in your hand)");
            } else {
                if (!p.getInventory().add(s)) p.drop(s, false);
                done.add(name);
            }
        }
        b.tell(p, "Here you go" + (recipient != null ? ", " + p.getName().getString() : "") + ": " + String.join(", ", done) + "."
                + (missing.isEmpty() ? "" : " I couldn't find a " + String.join(" or ", missing) + "."));
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Bring you your " + String.join(", ", wants.stream().map(Want::label).toList());
    }
}
