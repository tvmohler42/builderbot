package com.builderbot.brain;

import com.builderbot.BuilderBotEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** What the installed upgrade cards do, a little every second. */
public final class Cards {
    private static final Set<Item> JUNK = Set.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.GRAVEL, Items.NETHERRACK,
            Items.TUFF, Items.GRANITE, Items.DIORITE, Items.ROTTEN_FLESH, Items.POISONOUS_POTATO);

    public static void tick(BotBrain b, boolean idle) {
        BuilderBotEntity bot = b.bot;
        if (bot.getCards().isEmpty()) return;
        int t = bot.tickCount;
        if (bot.hasCard("magnet") && t % 10 == 0) b.pickUpItems(bot.getBoundingBox().inflate(8), null);
        if (t % 20 != 0) return;
        ServerPlayer owner = owner(b);
        if (bot.hasCard("restock") && owner != null && owner.distanceToSqr(bot) < 12 * 12) restock(b, owner);
        if (bot.hasCard("feeder") && owner != null && owner.distanceToSqr(bot) < 10 * 10 && t % 100 == 0) feed(b, owner);
        if (bot.hasCard("void") && freeSlots(b) < 30) voidJunk(b);
        if (!idle) return;
        if (bot.hasCard("smelter") && t % 40 == 0) smelt(b);
        if (bot.hasCard("compactor") && t % 100 == 0) compact(b);
        if (bot.hasCard("composter") && t % 200 == 0) compost(b);
        if (bot.hasCard("sorter") && t % 200 == 0) sort(b);
        if (bot.hasCard("deposit") && t % 100 == 0 && freeSlots(b) < 40 && !Storage.containers(b).isEmpty()) deposit(b);
    }

    private static ServerPlayer owner(BotBrain b) {
        UUID id = b.bot.getOwner();
        return id == null ? null : b.level().getServer().getPlayerList().getPlayer(id);
    }

    public static int freeSlots(BotBrain b) {
        int n = 0;
        for (int i = 0; i < b.inv().getContainerSize(); i++) if (b.inv().getItem(i).isEmpty()) n++;
        return n;
    }

    private static boolean wanted(BotBrain b, Item it) {
        return b.bot.getKeepStocked().containsKey(it) || b.bot.getReserved().containsKey(it);
    }

    /** Restock: top up the owner's hotbar stacks that are running low. */
    private static void restock(BotBrain b, ServerPlayer p) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack s = p.getInventory().getItem(slot);
            if (s.isEmpty() || !s.isStackable() || s.getCount() > s.getMaxStackSize() / 4) continue;
            int have = b.count(s.getItem());
            if (have <= 0) continue;
            int give = Math.min(have, s.getMaxStackSize() - s.getCount());
            b.remove(s.getItem(), give);
            s.grow(give);
        }
    }

    /** Feeder: feed the owner when they're hungry, from the bot's food. */
    private static void feed(BotBrain b, ServerPlayer p) {
        if (p.getFoodData().getFoodLevel() > 14) return;
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.isEmpty() || !s.isEdible() || s.is(Items.ROTTEN_FLESH) || s.is(Items.SPIDER_EYE) || s.is(Items.POISONOUS_POTATO)) continue;
            ItemStack one = s.split(1);
            p.eat(p.level(), one);
            b.say("Here, eat something.");
            return;
        }
    }

    /** Void: carrying too much, so delete junk beyond 2 stacks of each. */
    private static void voidJunk(BotBrain b) {
        for (Item j : JUNK) {
            if (wanted(b, j)) continue;
            int extra = b.count(j) - 128;
            if (extra > 0) b.remove(j, extra);
        }
    }

    /** Smelter: smelt ores and cook raw food in its inventory, with its own fuel. */
    private static void smelt(BotBrain b) {
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.isEmpty() || wanted(b, s.getItem())) continue;
            String id = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
            boolean ore = id.startsWith("raw_") || id.endsWith("_ore") || id.startsWith("crushed_raw_");
            boolean food = s.isEdible() && (id.startsWith("raw_") || Set.of("beef", "porkchop", "chicken", "mutton", "rabbit", "cod", "salmon", "potato").contains(id));
            if (!ore && !food) continue;
            Optional<SmeltingRecipe> r = b.level().getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SimpleContainer(s.copyWithCount(1)), b.level());
            if (r.isEmpty()) continue;
            int n = Math.min(8, s.getCount());
            if (!burn(b, n * 200)) return;
            ItemStack out = r.get().getResultItem(b.level().registryAccess()).copy();
            out.setCount(out.getCount() * n);
            s.shrink(n);
            b.add(out);
            b.fuelBank -= n * 200;
            return;
        }
    }

    /** Makes sure there's enough burn time banked, burning coal/charcoal/planks/logs from the inventory. */
    private static boolean burn(BotBrain b, int ticks) {
        while (b.fuelBank < ticks) {
            boolean found = false;
            for (int i = 0; i < b.inv().getContainerSize() && !found; i++) {
                ItemStack s = b.inv().getItem(i);
                if (s.isEmpty() || wanted(b, s.getItem())) continue;
                if (!(s.is(Items.COAL) || s.is(Items.CHARCOAL) || s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(net.minecraft.tags.ItemTags.LOGS_THAT_BURN))) continue;
                int bt = net.minecraftforge.common.ForgeHooks.getBurnTime(s, RecipeType.SMELTING);
                if (bt <= 0) continue;
                s.shrink(1);
                b.fuelBank += bt;
                found = true;
            }
            if (!found) return false;
        }
        return true;
    }

    /** Compactor: 9 nuggets -> ingot, 9 ingots/gems/crops -> block. */
    private static void compact(BotBrain b) {
        Map<Item, Integer> counts = new LinkedHashMap<>();
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (!s.isEmpty()) counts.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        for (Map.Entry<Item, Integer> e : counts.entrySet()) {
            Item it = e.getKey();
            if (e.getValue() < 9 || wanted(b, it) || it instanceof BlockItem) continue;
            String id = BuiltInRegistries.ITEM.getKey(it).getPath();
            if (!(id.contains("nugget") || id.contains("ingot") || id.contains("gem") || it == Items.DIAMOND || it == Items.EMERALD
                    || it == Items.LAPIS_LAZULI || it == Items.REDSTONE || it == Items.COAL || it == Items.WHEAT || it == Items.DRIED_KELP
                    || it == Items.BONE_MEAL || it == Items.SLIME_BALL || it == Items.RAW_IRON || it == Items.RAW_GOLD || it == Items.RAW_COPPER)) continue;
            ItemStack out = nineToOne(b, it);
            if (out.isEmpty()) continue;
            int sets = e.getValue() / 9;
            b.remove(it, sets * 9);
            out.setCount(out.getCount() * sets);
            b.add(out);
        }
    }

    private static ItemStack nineToOne(BotBrain b, Item it) {
        var grid = new net.minecraft.world.inventory.TransientCraftingContainer(new net.minecraft.world.inventory.AbstractContainerMenu(null, -1) {
            @Override public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player p, int i) { return ItemStack.EMPTY; }
            @Override public boolean stillValid(net.minecraft.world.entity.player.Player p) { return false; }
        }, 3, 3);
        for (int i = 0; i < 9; i++) grid.setItem(i, new ItemStack(it));
        Optional<CraftingRecipe> r = b.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, b.level());
        return r.map(x -> x.assemble(grid, b.level().registryAccess())).orElse(ItemStack.EMPTY);
    }

    /** Composter: seeds, saplings, leaves and plants -> bone meal (same odds as a composter). */
    private static void compost(BotBrain b) {
        float level = 0;
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.isEmpty() || s.isEdible() || wanted(b, s.getItem())) continue;
            float chance = ComposterBlock.COMPOSTABLES.getOrDefault(s.getItem(), 0F);
            if (chance <= 0) continue;
            level += chance * s.getCount();
            s.setCount(0);
        }
        int meal = (int) (level / 7);
        if (meal > 0) b.add(new ItemStack(Items.BONE_MEAL, meal));
    }

    /** Sorter: merge partial stacks and sort by item. */
    private static void sort(BotBrain b) {
        SimpleContainer inv = b.inv();
        List<ItemStack> all = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            boolean merged = false;
            for (ItemStack a : all) {
                if (ItemStack.isSameItemSameTags(a, s) && a.getCount() < a.getMaxStackSize()) {
                    int move = Math.min(s.getCount(), a.getMaxStackSize() - a.getCount());
                    a.grow(move);
                    s.shrink(move);
                    if (s.isEmpty()) { merged = true; break; }
                }
            }
            if (!merged && !s.isEmpty()) all.add(s.copy());
            inv.setItem(i, ItemStack.EMPTY);
        }
        all.sort(Comparator.comparing((ItemStack s) -> BuiltInRegistries.ITEM.getKey(s.getItem()).toString()));
        for (int i = 0; i < all.size() && i < inv.getContainerSize(); i++) inv.setItem(i, all.get(i));
    }

    /** Auto-deposit: pockets nearly full, so put loose stuff (not tools, food or torches) in the chests. */
    private static void deposit(BotBrain b) {
        Map<Item, Integer> put = new LinkedHashMap<>();
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.isEmpty() || s.isDamageableItem() || s.isEdible() || s.is(Items.TORCH) || s.getItem() instanceof com.builderbot.UpgradeCardItem) continue;
            put.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        if (!put.isEmpty()) b.start(new DepositTask(put), b.bot.getOwner());
    }

    private Cards() {}
}
