package com.builderbot.brain;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** "How do I make X?": every recipe in the pack, explained in plain words, with what's missing. */
public final class Recipes {
    public static List<String> explain(BotBrain b, Item item) {
        List<String> out = new ArrayList<>();
        String name = BotBrain.name(item);
        List<Planner.Option> opts = Planner.options(b.level(), item);
        if (opts.isEmpty()) {
            var ore = Ores.info(b.level(), item);
            out.add(name + " isn't made with a recipe: it's " + (ore != null ? "mined (best around Y " + ore.bestY() + (ore.nether() ? " in the Nether" : "") + ")" : "found, farmed or dropped by mobs") + ".");
            out.add("Say \"get " + name.toLowerCase() + "\" and I'll go get some.");
            return out;
        }
        // the normal recipe first: "dye a bed white" / "recolor wool" come after the real way to make one
        opts = new ArrayList<>(opts);
        opts.sort(java.util.Comparator.comparingInt(o -> recolor(o, item) ? 1 : 0));
        int shown = 0;
        for (Planner.Option o : opts) {
            if (shown++ >= 2) break;
            Map<String, Integer> ing = new LinkedHashMap<>();
            for (Ingredient g : o.inputs()) {
                ItemStack[] c = g.getItems();
                if (c.length == 0) continue;
                ing.merge(BotBrain.name(c[0].getItem()) + (c.length > 1 ? " (any kind)" : ""), 1, Integer::sum);
            }
            StringBuilder sb = new StringBuilder(shown == 1 ? "To make " : "Or: ");
            sb.append(o.yield()).append(" ").append(name).append(": ");
            sb.append(String.join(", ", ing.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList()));
            for (Planner.FluidNeed f : o.fluids()) sb.append(", ").append(f.mb()).append(" mB from ").append(BotBrain.name(f.bucket()));
            sb.append(" in ").append(station(o)).append(".");
            out.add(sb.toString());
            if (o.recipe() instanceof ShapedRecipe sr && sr.getWidth() <= 3 && sr.getHeight() <= 3) out.addAll(grid(sr));
        }
        if (Planner.costOf(b, item) >= Planner.INF) out.add("I can't make it here yet: " + Planner.whyNot(b, item) + ".");
        else out.add("I can make it: say \"craft " + name.toLowerCase() + "\" (or \"get " + name.toLowerCase() + "\" and I'll gather everything).");
        return out;
    }

    /** Recipes that just recolor/convert another of the same kind of thing (bed + dye -> bed). */
    static boolean recolor(Planner.Option o, Item out) {
        String op = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(out).getPath();
        String suffix = op.contains("_") ? op.substring(op.lastIndexOf('_')) : op;
        for (Ingredient g : o.inputs()) for (ItemStack c : g.getItems()) {
            String ip = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(c.getItem()).getPath();
            if (ip.endsWith(suffix) && !ip.equals(op)) return true;
            if (c.getItem().toString().endsWith("_dye") && o.inputs().size() <= 2) return true;
        }
        return false;
    }

    /** The 3x3 layout with a letter per ingredient. */
    private static List<String> grid(ShapedRecipe r) {
        List<String> rows = new ArrayList<>();
        Map<String, Character> key = new LinkedHashMap<>();
        List<Ingredient> ings = r.getIngredients();
        for (int y = 0; y < r.getHeight(); y++) {
            StringBuilder row = new StringBuilder("  [");
            for (int x = 0; x < r.getWidth(); x++) {
                Ingredient g = ings.get(y * r.getWidth() + x);
                ItemStack[] c = g.getItems();
                if (c.length == 0) { row.append(" . "); continue; }
                String n = BotBrain.name(c[0].getItem());
                char ch = key.computeIfAbsent(n, k -> (char) ('A' + key.size()));
                row.append(' ').append(ch).append(' ');
            }
            rows.add(row.append("]").toString());
        }
        StringBuilder legend = new StringBuilder("  ");
        key.forEach((n, c) -> legend.append(c).append(" = ").append(n).append("   "));
        rows.add(legend.toString().trim().isEmpty() ? "" : legend.toString());
        return rows;
    }

    static String station(Planner.Option o) {
        return switch (o.kind()) {
            case CRAFT -> "a crafting table";
            case SMELT -> o.type().contains("blast") ? "a blast furnace (or furnace)" : o.type().contains("smok") ? "a smoker (or furnace)" : "a furnace";
            case STONECUT -> "a stonecutter";
            case HAND -> "your hands";
            case MACHINE -> machineName(o.type());
        };
    }

    private static String machineName(String type) {
        String t = type.replace("create:", "");
        return switch (t) {
            case "pressing" -> "a Create mechanical press";
            case "compacting" -> "a Create mechanical press over a basin";
            case "mixing" -> "a Create mechanical mixer over a basin";
            case "milling" -> "a Create millstone";
            case "crushing" -> "Create crushing wheels";
            case "cutting" -> "a Create mechanical saw";
            case "splashing" -> "a Create encased fan blowing through water";
            case "haunting" -> "a Create encased fan blowing through soul fire";
            case "deploying" -> "a Create deployer";
            case "filling" -> "a Create spout";
            case "emptying" -> "a Create item drain";
            case "mechanical_crafting" -> "Create mechanical crafters";
            case "sequenced_assembly" -> "a Create sequenced assembly line";
            default -> "a " + type.replace('_', ' ').replace(':', ' ') + " machine";
        };
    }

    private Recipes() {}
}
