package com.builderbot.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TieredItem;
import net.minecraftforge.common.Tags;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What the bot knows about any item or mob, read from the game itself (registries, tags, tiers, rarity, food values,
 * fuel values, attributes) so modded things work too. Used for decisions (what to spend, what to save, what to fight)
 * and to answer "what is X?".
 */
public final class Facts {

    // ------------------------------------------------------------------ items

    /** Tool/weapon tier: 0 wood/gold, 1 stone, 2 iron, 3 diamond, 4 netherite (modded tiers fit in), -1 not a tool. */
    public static int tier(Item it) {
        return it instanceof TieredItem t ? t.getTier().getLevel() : -1;
    }

    private static final Set<Item> PRECIOUS = Set.of(Items.DIAMOND, Items.EMERALD, Items.NETHERITE_INGOT, Items.NETHERITE_SCRAP,
            Items.ANCIENT_DEBRIS, Items.NETHER_STAR, Items.BEACON, Items.TOTEM_OF_UNDYING, Items.ELYTRA, Items.DRAGON_EGG,
            Items.HEART_OF_THE_SEA, Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE, Items.TRIDENT, Items.CONDUIT, Items.SHULKER_SHELL,
            Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, Items.ECHO_SHARD, Items.DIAMOND_BLOCK, Items.EMERALD_BLOCK, Items.NETHERITE_BLOCK,
            Items.GOLD_BLOCK, Items.ENCHANTED_BOOK, Items.EXPERIENCE_BOTTLE, Items.DRAGON_BREATH, Items.END_CRYSTAL, Items.WITHER_SKELETON_SKULL);

    /** Worth saving: rare, enchanted, diamond+ gear, gems and precious blocks (never spend these when something cheaper works). */
    public static boolean valuable(ItemStack s) {
        if (s.isEmpty()) return false;
        if (s.isEnchanted() || s.getRarity() != Rarity.COMMON) return true;
        return valuable(s.getItem());
    }

    public static boolean valuable(Item it) {
        if (PRECIOUS.contains(it)) return true;
        ItemStack s = new ItemStack(it);
        if (s.getRarity() != Rarity.COMMON) return true;
        if (tier(it) >= 3) return true;
        if (it instanceof ArmorItem a && a.getDefense() >= 3 && a.getMaterial().getToughness() >= 2) return true; // diamond/netherite-class armor
        if (s.is(Tags.Items.GEMS_DIAMOND) || s.is(Tags.Items.GEMS_EMERALD) || s.is(Tags.Items.INGOTS_NETHERITE) || s.is(Tags.Items.NETHER_STARS)) return true;
        if (s.is(ItemTags.MUSIC_DISCS) || s.is(Tags.Items.ORES_NETHERITE_SCRAP)) return true;
        return BuiltInRegistries.ITEM.getKey(it).getPath().contains("shulker_box");
    }

    /** Can more be made forever (farms, trees, mobs, generators), so it's fine to use freely? */
    public static boolean renewable(Item it) {
        ItemStack s = new ItemStack(it);
        if (s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS) || s.is(ItemTags.SAPLINGS) || s.is(ItemTags.LEAVES) || s.is(ItemTags.WOOL)
                || s.is(Tags.Items.CROPS) || s.is(Tags.Items.SEEDS) || s.is(Tags.Items.COBBLESTONE) || s.is(Tags.Items.STONE)
                || s.is(Tags.Items.STRING) || s.is(Tags.Items.BONES) || s.is(Tags.Items.GUNPOWDER) || s.is(Tags.Items.SLIMEBALLS)
                || s.is(Tags.Items.LEATHER) || s.is(Tags.Items.FEATHERS) || s.is(Tags.Items.ENDER_PEARLS) || s.is(Tags.Items.RODS_BLAZE)
                || s.is(Tags.Items.EGGS) || s.is(Tags.Items.OBSIDIAN)) return true;
        if (it.isEdible()) return true; // food comes from farms and animals
        return Set.of(Items.SUGAR_CANE, Items.BAMBOO, Items.KELP, Items.CACTUS, Items.HONEYCOMB, Items.IRON_INGOT, Items.ROTTEN_FLESH,
                Items.CHARCOAL, Items.BONE_MEAL, Items.SAND, Items.GRAVEL, Items.CLAY_BALL, Items.SNOWBALL, Items.ICE).contains(it);
    }

    @Nullable
    public static FoodProperties food(Item it) {
        return it.getFoodProperties(new ItemStack(it), null);
    }

    /** One line about an item: what it is, tier, food, fuel, value, renewability, how you get it. */
    public static String describe(BotBrain b, Item it) {
        String name = BotBrain.name(it);
        List<String> bits = new ArrayList<>();
        ItemStack s = new ItemStack(it);
        int t = tier(it);
        if (t >= 0) bits.add("a " + tierName(t) + "-tier " + kind(s));
        else if (it instanceof ArmorItem a) bits.add("armor (" + a.getDefense() + " defense)");
        FoodProperties f = food(it);
        if (f != null) bits.add("food: " + f.getNutrition() + " hunger, " + (f.getSaturationModifier() >= 0.6F ? "very filling" : "light") + (f.isMeat() ? ", meat" : ""));
        int burn = Planner.burnTime(it);
        if (burn > 0) bits.add("fuel: smelts " + (burn / 200) + " item" + (burn / 200 == 1 ? "" : "s"));
        bits.add(valuable(it) ? "valuable, worth saving" : renewable(it) ? "renewable, fine to use freely" : "a normal resource");
        var ore = Ores.info(b.level(), it);
        if (ore != null) bits.add("mined" + (ore.nether() ? " in the Nether" : "") + ", best around Y " + ore.bestY());
        else if (!Planner.options(b.level(), it).isEmpty()) bits.add("made with a recipe (\"how do I make " + name.toLowerCase() + "\")");
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(it);
        if (!id.getNamespace().equals("minecraft")) bits.add("from the " + id.getNamespace() + " mod");
        int uses = Planner.usesOf(b.level(), it).size();
        if (uses > 0) bits.add("used in " + uses + " recipe" + (uses == 1 ? "" : "s"));
        return name + ": " + String.join("; ", bits) + ".";
    }

    static String tierName(int t) {
        return switch (t) { case 0 -> "wood/gold"; case 1 -> "stone"; case 2 -> "iron"; case 3 -> "diamond"; case 4 -> "netherite"; default -> "tier " + t; };
    }

    private static String kind(ItemStack s) {
        if (s.canPerformAction(net.minecraftforge.common.ToolActions.PICKAXE_DIG)) return "pickaxe";
        if (s.canPerformAction(net.minecraftforge.common.ToolActions.AXE_DIG)) return "axe";
        if (s.canPerformAction(net.minecraftforge.common.ToolActions.SHOVEL_DIG)) return "shovel";
        if (s.canPerformAction(net.minecraftforge.common.ToolActions.HOE_DIG)) return "hoe";
        if (s.getItem() instanceof net.minecraft.world.item.SwordItem) return "sword";
        return "tool";
    }

    // ------------------------------------------------------------------ mobs

    public enum Temper { HOSTILE, NEUTRAL, PASSIVE }

    /** Hostile, neutral or passive, from what kind of mob it is (works for modded mobs). */
    public static Temper temper(LivingEntity e) {
        if (e instanceof net.minecraft.world.entity.NeutralMob) return Temper.NEUTRAL;
        if (e instanceof net.minecraft.world.entity.monster.Enemy) return Temper.HOSTILE;
        return e.getType().getCategory() == MobCategory.MONSTER ? Temper.HOSTILE : Temper.PASSIVE;
    }

    public static boolean boss(LivingEntity e) {
        return e.getType().is(Tags.EntityTypes.BOSSES);
    }

    /** Rough threat: how hard it hits times how long it lasts (a zombie is about 3, the Warden about 300). */
    public static double danger(LivingEntity e) {
        double dmg = e.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? e.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0;
        if (e instanceof net.minecraft.world.entity.monster.Creeper) dmg = 20;
        if (e instanceof net.minecraft.world.entity.monster.RangedAttackMob && dmg < 4) dmg = 4;
        double d = dmg * (e.getMaxHealth() / 20.0) + (e.getArmorValue() * 0.2);
        return boss(e) ? d * 3 : d;
    }

    /** One line about a mob type: temper, health, damage, where the handbook covers it. */
    public static String describeMob(ServerLevel l, EntityType<?> type) {
        String name = type.getDescription().getString();
        List<String> bits = new ArrayList<>();
        net.minecraft.world.entity.Entity e;
        try { e = type.create(l); } catch (Throwable t) { e = null; }
        if (e instanceof LivingEntity le) {
            Temper t = temper(le);
            bits.add(t == Temper.HOSTILE ? "hostile (attacks you)" : t == Temper.NEUTRAL ? "neutral (only fights back)" : "passive (harmless)");
            bits.add((int) le.getMaxHealth() + " health");
            if (le.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE))
                bits.add("hits for about " + (int) Math.round(le.getAttributeValue(Attributes.ATTACK_DAMAGE)));
            if (boss(le)) bits.add("a boss");
            double d = danger(le);
            bits.add(d > 100 ? "extremely dangerous: avoid" : d > 15 ? "dangerous" : d > 3 ? "a fair fight" : "easy");
            e.discard();
        } else if (e != null) e.discard();
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if (!id.getNamespace().equals("minecraft")) bits.add("from the " + id.getNamespace() + " mod");
        var page = Knowledge.search(id.getPath().replace('_', ' '), 1);
        String tip = page.isEmpty() ? "" : " Handbook: " + page.get(0).text().split("\n")[0];
        return name + ": " + String.join("; ", bits) + "." + tip;
    }

    private Facts() {}
}
