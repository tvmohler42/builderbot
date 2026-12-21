package com.builderbot.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Handbook tips at the right moment (first trip to the Nether, a creeper sneaking up...), each one once per player. */
public final class Tips {
    private static final String KEY = "builderbotTips";

    public static boolean enabled(ServerPlayer p) { return !p.getPersistentData().getBoolean("builderbotTipsOff"); }

    public static void setEnabled(ServerPlayer p, boolean on) { p.getPersistentData().putBoolean("builderbotTipsOff", !on); }

    /** Checked every few seconds for the owner. */
    public static void check(BotBrain b, ServerPlayer p) {
        if (!enabled(p)) return;
        if (p.level().dimension() == Level.NETHER) give(b, p, "Nether: Getting there");
        else if (p.level().dimension() == Level.END) give(b, p, "End: The Ender Dragon");
        if (!p.level().getEntitiesOfClass(Creeper.class, new AABB(p.blockPosition()).inflate(10)).isEmpty()) give(b, p, "Combat: Creepers");
        if (p.isUnderWater()) give(b, p, "Ocean: Breathing and swimming");
        if (p.level().dimension() == Level.OVERWORLD && p.getY() < -30) give(b, p, "Combat: Warden");
        if (p.level().dimension() == Level.OVERWORLD && p.getY() < 10 && p.getY() > -30) give(b, p, "Survival: Ore heights");
        if (has(p, Items.DIAMOND)) give(b, p, "Enchanting: Enchanting table");
        if (has(p, Items.BLAZE_ROD)) give(b, p, "Brewing: Brewing basics");
        if (has(p, Items.ANCIENT_DEBRIS) || has(p, Items.NETHERITE_SCRAP)) give(b, p, "Nether: Netherite");
        if (has(p, Items.ENDER_PEARL) && (has(p, Items.BLAZE_POWDER) || has(p, Items.BLAZE_ROD))) give(b, p, "End: Finding the stronghold");
        Item alloy = BuiltInRegistries.ITEM.get(new net.minecraft.resources.ResourceLocation("create", "andesite_alloy"));
        if (alloy != Items.AIR && has(p, alloy)) give(b, p, "Create: Getting started");
        if (p.getHealth() <= 6) give(b, p, "Survival: Food");
    }

    private static boolean has(ServerPlayer p, Item it) {
        for (ItemStack s : p.getInventory().items) if (s.is(it)) return true;
        return false;
    }

    private static void give(BotBrain b, ServerPlayer p, String fullTitle) {
        CompoundTag data = p.getPersistentData();
        String seen = data.getString(KEY);
        if (("|" + seen + "|").contains("|" + fullTitle + "|")) return;
        for (Knowledge.Entry e : Knowledge.ENTRIES) {
            if (!(e.chapter() + ": " + e.title()).equals(fullTitle)) continue;
            data.putString(KEY, seen.isEmpty() ? fullTitle : seen + "|" + fullTitle);
            String first = e.text().split("\n")[0];
            b.tell(p, "Tip (" + e.title() + "): " + first + " (\"teach me " + e.chapter().toLowerCase() + "\" for more; \"tips off\" to stop tips)");
            return;
        }
    }

    private Tips() {}
}
