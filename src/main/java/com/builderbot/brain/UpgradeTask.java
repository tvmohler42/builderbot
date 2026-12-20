package com.builderbot.brain;

import com.builderbot.BuilderBotEntity;
import net.minecraft.world.item.Item;

/** Get the materials for the next armor or strength level (from storage, crafting or mining), then upgrade. */
public class UpgradeTask extends Task {
    private final boolean armor;
    private boolean waiting;

    public UpgradeTask(boolean armor) {
        this.armor = armor;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        BuilderBotEntity bot = b.bot;
        int lv = armor ? bot.getArmorLevel() : bot.getStrengthLevel();
        if (lv >= BuilderBotEntity.MAX_LEVEL) {
            b.say((armor ? "Armor" : "Strength") + " is already maxed out.");
            return Status.DONE;
        }
        Item it = (armor ? BuilderBotEntity.ARMOR_COST_ITEM : BuilderBotEntity.STRENGTH_COST_ITEM)[lv];
        int n = (armor ? BuilderBotEntity.ARMOR_COST_COUNT : BuilderBotEntity.STRENGTH_COST_COUNT)[lv];
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
            if (!ok) return fail(b, "I couldn't get " + n + " " + BotBrain.name(it) + " for the upgrade (" + b.lastFailure + ")");
        }
        if (b.count(it) < n) {
            b.say("Getting " + n + " " + BotBrain.name(it) + " for " + (armor ? "armor" : "strength") + " level " + (lv + 1) + ".");
            if (!b.push(new ObtainTask(it, n))) return fail(b, b.lastFailure);
            waiting = true;
            return Status.RUNNING;
        }
        b.remove(it, n);
        int now = bot.upgrade(armor);
        b.say((armor ? "Armor" : "Strength") + " upgraded to level " + now + "! " + bot.upgradeSummary());
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Upgrade " + (armor ? "armor" : "strength");
    }
}
