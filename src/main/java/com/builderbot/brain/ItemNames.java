package com.builderbot.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Item names in plain words ("diamonds", "oak planks", "andesite alloy") to item ids. Safe on servers and clients. */
public final class ItemNames {
    private static final Map<String, String> ALIASES = new HashMap<>();
    static {
        ALIASES.put("pearl", "minecraft:ender_pearl");
        ALIASES.put("ender pearl", "minecraft:ender_pearl");
        ALIASES.put("netherite", "minecraft:netherite_ingot");
        ALIASES.put("iron", "minecraft:iron_ingot");
        ALIASES.put("gold", "minecraft:gold_ingot");
        ALIASES.put("copper", "minecraft:copper_ingot");
        ALIASES.put("wool", "minecraft:white_wool");
        ALIASES.put("wood", "minecraft:oak_log");
        ALIASES.put("log", "minecraft:oak_log");
        ALIASES.put("plank", "minecraft:oak_planks");
        ALIASES.put("stone", "minecraft:cobblestone");
        ALIASES.put("debris", "minecraft:ancient_debris");
        ALIASES.put("ancient debris", "minecraft:ancient_debris");
        ALIASES.put("zinc", "create:zinc_ingot");
        ALIASES.put("brass", "create:brass_ingot");
        ALIASES.put("redstone", "minecraft:redstone");
        ALIASES.put("lapis", "minecraft:lapis_lazuli");
        ALIASES.put("emerald", "minecraft:emerald");
        ALIASES.put("food", "minecraft:bread");
    }

    private record Named(String id, String name, Set<String> words, boolean vanilla) {}
    private static List<Named> items;

    /** Turns "diamonds", "ender pearl", "andesite alloy" or "minecraft:diamond" into an item id. */
    @Nullable
    public static String resolveItem(String text) {
        String phrase = text.toLowerCase().trim();
        if (phrase.isEmpty()) return null;
        if (phrase.contains(":")) {
            ResourceLocation rl = ResourceLocation.tryParse(phrase);
            return rl != null && BuiltInRegistries.ITEM.get(rl) != Items.AIR ? rl.toString() : null;
        }
        phrase = phrase.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        String single = singular(phrase);
        if (ALIASES.containsKey(phrase)) return ALIASES.get(phrase);
        if (ALIASES.containsKey(single)) return ALIASES.get(single);
        ResourceLocation direct = ResourceLocation.tryParse("minecraft:" + single.replace(' ', '_'));
        if (direct != null && BuiltInRegistries.ITEM.get(direct) != Items.AIR) return direct.toString();

        if (items == null) buildIndex();
        Set<String> said = new HashSet<>();
        Set<String> saidSingle = new HashSet<>();
        for (String w : phrase.split(" ")) { said.add(w); said.add(singular(w)); saidSingle.add(singular(w)); }

        Named best = null;
        int bestScore = 0;
        for (Named n : items) {
            int score = 0;
            if (n.name().equals(phrase) || n.name().equals(single)) score = 1000;               // "diamond"
            else if (said.containsAll(n.words())) score = 500 + n.words().size() * 10;         // all of the name was said
            else if (n.words().containsAll(saidSingle)) score = 200 - n.words().size();        // "alloy" -> Andesite Alloy
            if (score > 0 && n.vanilla()) score += 5;
            if (score > bestScore) { bestScore = score; best = n; }
        }
        return best == null ? null : best.id();
    }

    private static void buildIndex() {
        List<Named> list = new ArrayList<>();
        for (Item it : BuiltInRegistries.ITEM) {
            if (it == Items.AIR) continue;
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(it);
            String name = new ItemStack(it).getHoverName().getString().toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
            if (name.isEmpty()) continue;
            Set<String> words = new HashSet<>();
            for (String w : name.split(" ")) words.add(singular(w));
            list.add(new Named(id.toString(), name, words, id.getNamespace().equals("minecraft")));
        }
        items = list;
    }

    private static String singular(String s) {
        String[] parts = s.split(" ");
        String last = parts[parts.length - 1];
        if (last.endsWith("ies") && last.length() > 4) last = last.substring(0, last.length() - 3) + "y";
        else if (last.endsWith("ches") || last.endsWith("shes") || last.endsWith("xes")) last = last.substring(0, last.length() - 2);
        else if (last.endsWith("s") && !last.endsWith("ss") && last.length() > 3) last = last.substring(0, last.length() - 1);
        parts[parts.length - 1] = last;
        return String.join(" ", parts);
    }

    private ItemNames() {}
}
