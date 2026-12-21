package com.builderbot.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.trading.MerchantOffer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Trade with villagers for you: find one nearby selling what you asked for (an item, or an enchanted book like
 * "mending"), get the emeralds and other costs (chests, crafting, mining), walk over and trade.
 */
public class TradeTask extends Task {
    private final String query;
    private final int times;
    private int done, phase, ticks;
    private boolean waiting;
    private AbstractVillager villager;
    private MerchantOffer offer;

    public TradeTask(String query, int times) {
        this.query = query.toLowerCase().trim();
        this.times = Math.max(1, times);
    }

    static String describe(ItemStack s) {
        String n = s.getHoverName().getString();
        if (s.getItem() instanceof EnchantedBookItem) {
            Map<net.minecraft.world.item.enchantment.Enchantment, Integer> en = EnchantmentHelper.getEnchantments(s);
            List<String> parts = new ArrayList<>();
            en.forEach((e, lvl) -> parts.add(e.getFullname(lvl).getString()));
            if (!parts.isEmpty()) n = "Book: " + String.join(", ", parts);
        }
        return (s.getCount() > 1 ? s.getCount() + " " : "") + n;
    }

    private boolean matches(ItemStack result) {
        String hay = (describe(result) + " " + BuiltInRegistries.ITEM.getKey(result.getItem())).toLowerCase().replace('_', ' ');
        for (String w : query.split("\\s+")) if (!w.isBlank() && !hay.contains(w)) return false;
        return true;
    }

    /** Every trade the villagers near the bot offer, for "what can I buy?". */
    public static List<String> nearbyTrades(BotBrain b) {
        List<String> out = new ArrayList<>();
        for (AbstractVillager v : b.level().getEntitiesOfClass(AbstractVillager.class, b.bot.getBoundingBox().inflate(48))) {
            for (MerchantOffer o : v.getOffers()) {
                if (o.isOutOfStock()) continue;
                out.add(describe(o.getResult()) + " for " + describe(o.getCostA()) + (o.getCostB().isEmpty() ? "" : " + " + describe(o.getCostB())));
                if (out.size() >= 30) return out;
            }
        }
        return out;
    }

    @Nullable
    private MerchantOffer find(BotBrain b) {
        MerchantOffer best = null;
        for (AbstractVillager v : b.level().getEntitiesOfClass(AbstractVillager.class, b.bot.getBoundingBox().inflate(48))) {
            for (MerchantOffer o : v.getOffers()) {
                if (o.isOutOfStock() || !matches(o.getResult())) continue;
                if (best == null || o.getCostA().getCount() < best.getCostA().getCount()) { best = o; villager = v; }
            }
        }
        return best;
    }

    @Override
    public Status tick(BotBrain b) {
        if (done >= times) return Status.DONE;
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) return fail(b, "I couldn't get what that trade costs: " + b.lastFailure);
        }
        if (offer == null || villager == null || !villager.isAlive() || offer.isOutOfStock()) {
            offer = find(b);
            if (offer == null) {
                List<String> t = nearbyTrades(b);
                return fail(b, done > 0 ? "that villager is out of stock (got " + done + " so far)"
                        : "no villager near me sells " + query + (t.isEmpty() ? " (there are no villagers near me)" : ". They have: " + String.join("; ", t.subList(0, Math.min(8, t.size())))));
            }
        }
        ItemStack a = offer.getCostA(), c = offer.getCostB();
        if (b.count(a.getItem()) < a.getCount()) {
            if (!b.push(new ObtainTask(a.getItem(), a.getCount() * (times - done)))) return fail(b, b.lastFailure);
            waiting = true;
            return Status.RUNNING;
        }
        if (!c.isEmpty() && b.count(c.getItem()) < c.getCount()) {
            if (!b.push(new ObtainTask(c.getItem(), c.getCount() * (times - done)))) return fail(b, b.lastFailure);
            waiting = true;
            return Status.RUNNING;
        }
        int ap = b.approach(villager.blockPosition(), 2.5);
        if (ap == BotBrain.MOVING && ++ticks < 600) return Status.RUNNING;
        ticks = 0;
        b.remove(a.getItem(), a.getCount());
        if (!c.isEmpty()) b.remove(c.getItem(), c.getCount());
        b.add(offer.getResult().copy());
        offer.increaseUses();
        villager.notifyTrade(offer);
        b.bot.getLookControl().setLookAt(villager);
        done++;
        if (done >= times) b.say("Traded for " + describe(offer.getResult()) + (times > 1 ? " x" + times : "") + ".");
        return Status.RUNNING;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() {
        return "Trade for " + query + " (" + done + "/" + times + ")";
    }
}
