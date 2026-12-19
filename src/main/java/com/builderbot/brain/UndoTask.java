package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;

/** Put a machine back the way it was before "improve": remove what was added (keeping any items), rebuild the rest. */
public class UndoTask extends Task {
    private final String name;
    private LearnedMachine before;
    private List<BlockPos> toRemove;
    private int idx;
    private boolean rebuilding;

    public UndoTask(String name) {
        this.name = name.toLowerCase();
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (rebuilding) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            b.bot.getMachines().put(name, before);
            b.bot.getPreviousMachines().remove(name);
            Blueprints.exportSchematic(before);
            b.say("'" + before.name() + "' is back the way it was.");
            return Status.DONE;
        }
        if (toRemove == null) {
            before = b.bot.getPreviousMachines().get(name);
            LearnedMachine now = b.bot.getMachines().get(name);
            if (before == null || now == null) return fail(b, "I haven't changed '" + name + "', so there's nothing to undo");
            toRemove = new ArrayList<>();
            for (BlockPos p : now.blocks().keySet()) if (!before.blocks().containsKey(p)) toRemove.add(p);
        }
        while (idx < toRemove.size() && b.level().getBlockState(toRemove.get(idx)).isAir()) idx++;
        if (idx < toRemove.size()) {
            BlockPos p = toRemove.get(idx);
            int a = b.approach(p, 4.5);
            if (a == BotBrain.MOVING) return Status.RUNNING;
            IItemHandler h = WorldScan.handler(b.level(), p, null);
            if (h != null) { // take out anything stored in it first
                for (int i = 0; i < h.getSlots(); i++) {
                    ItemStack s = h.extractItem(i, 64, false);
                    if (!s.isEmpty()) b.add(s);
                }
            }
            b.breakBlock(p, b.bestTool(b.level().getBlockState(p)));
            idx++;
            return Status.RUNNING;
        }
        if (!b.push(new BuildTask("restoring " + before.name(), Blueprints.inPlace(before), b))) return fail(b, b.lastFailure);
        rebuilding = true;
        return Status.RUNNING;
    }

    @Override
    public String describe() {
        return "Undo changes to '" + name + "'";
    }
}
