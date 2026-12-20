package com.builderbot.brain;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * The bot's portable workshop: when there's no Create machine around for a recipe, it uses its own
 * (it crafts the machine first, then keeps it). Heated recipes need a blaze burner and fuel,
 * superheated ones a blaze cake.
 */
public final class Portable {

    /** The machines the bot must carry to do this recipe itself; null if it can't be done portably. */
    @org.jetbrains.annotations.Nullable
    public static List<Item> tools(Planner.Option o) {
        List<Item> t = new ArrayList<>();
        switch (o.type()) {
            case "create:pressing" -> t.add(item("create:mechanical_press"));
            case "create:compacting" -> { t.add(item("create:mechanical_press")); t.add(item("create:basin")); }
            case "create:mixing" -> { t.add(item("create:mechanical_mixer")); t.add(item("create:basin")); }
            case "create:milling" -> t.add(item("create:millstone"));
            case "create:crushing" -> t.add(item("create:crushing_wheel"));
            case "create:cutting" -> t.add(item("create:mechanical_saw"));
            case "create:splashing" -> t.add(item("create:encased_fan"));
            default -> { return null; }
        }
        String heat = heat(o);
        if (!heat.equals("NONE")) t.add(item("create:blaze_burner"));
        if (t.contains(Items.AIR)) return null;
        return t;
    }

    /** NONE, HEATED or SUPERHEATED. */
    public static String heat(Planner.Option o) {
        Object h = Machines.call(o.recipe(), "getRequiredHeat");
        return h == null ? "NONE" : h.toString().toUpperCase();
    }

    /** Crushing wheels come in pairs. */
    public static int toolCount(Item tool) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(tool);
        return id != null && id.toString().equals("create:crushing_wheel") ? 2 : 1;
    }

    /** What one run of the recipe gives, including chance outputs (Create's own dice roll). */
    @SuppressWarnings("unchecked")
    public static List<ItemStack> roll(Planner.Option o) {
        Object r = Machines.call(o.recipe(), "rollResults");
        if (r instanceof List<?> list && !list.isEmpty()) {
            List<ItemStack> out = new ArrayList<>();
            for (Object x : list) if (x instanceof ItemStack s && !s.isEmpty()) out.add(s.copy());
            if (!out.isEmpty()) return out;
        }
        return List.of(o.result().copy());
    }

    public static Item item(String id) {
        Item it = ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(id));
        return it == null ? Items.AIR : it;
    }

    private Portable() {}
}
