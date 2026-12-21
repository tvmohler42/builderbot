package com.builderbot.brain;

import com.builderbot.BuilderBotEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Buy from another bot's shop: get the price, go to that bot, swap (both sides at once, so nothing gets lost or doubled). */
public class BuyTask extends Task {
    private final UUID sellerId;
    private final String sellerName;
    private final BuilderBotEntity.Listing listing;
    private final int times;
    private int done, ticks;
    private boolean waiting;

    public BuyTask(BuilderBotEntity seller, BuilderBotEntity.Listing listing, int times) {
        this.sellerId = seller.getUUID();
        this.sellerName = seller.getName().getString();
        this.listing = listing;
        this.times = Math.max(1, times);
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (done >= times) { b.say("Bought " + done * listing.count() + " " + BotBrain.name(listing.item()) + " from " + sellerName + "."); return Status.DONE; }
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) return fail(b, "I couldn't get the " + BotBrain.name(listing.price()) + " to pay with: " + b.lastFailure);
        }
        BuilderBotEntity seller = null;
        for (ServerLevel l : b.level().getServer().getAllLevels()) if (l.getEntity(sellerId) instanceof BuilderBotEntity s && s.isAlive()) seller = s;
        if (seller == null) return fail(b, "I can't find " + sellerName + " any more");
        Item price = listing.price();
        int need = listing.priceCount() * (times - done);
        if (b.count(price) < listing.priceCount()) {
            if (!b.push(new ObtainTask(price, need))) return fail(b, b.lastFailure);
            waiting = true;
            return Status.RUNNING;
        }
        if (seller.level() != b.level()) { b.teleportToPlayerLike(seller); return Status.RUNNING; }
        int a = b.approach(seller.blockPosition(), 3.0);
        if (a == BotBrain.MOVING && ++ticks < 600) return Status.RUNNING;
        ticks = 0;
        BotBrain sb = seller.botBrain();
        if (sb.count(listing.item()) < listing.count()) {
            return fail(b, sellerName + " is sold out of " + BotBrain.name(listing.item()) + (done > 0 ? " (bought " + done + " lots first)" : ""));
        }
        // the swap, both halves together
        b.remove(price, listing.priceCount());
        sb.remove(listing.item(), listing.count());
        sb.add(new ItemStack(price, listing.priceCount()));
        b.add(new ItemStack(listing.item(), listing.count()));
        b.bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        seller.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        done++;
        return Status.RUNNING;
    }

    @Override
    public String describe() {
        return "Buy " + BotBrain.name(listing.item()) + " from " + sellerName + " (" + done + "/" + times + ")";
    }
}
