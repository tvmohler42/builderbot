package com.builderbot.brain;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Scout the area: look for every kind of structure nearby (one per tick, so the game doesn't freeze) and mark them. */
public class ScoutTask extends Task {
    private final int chunks;
    private List<String> todo;
    private int i;
    private final List<String> found = new ArrayList<>();

    public ScoutTask(int chunks) {
        this.chunks = chunks;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (todo == null) {
            todo = new ArrayList<>(Places.forLevel(b.level()).keySet());
            b.say("Scouting for villages, temples and other structures within about " + chunks * 16 + " blocks...");
        }
        if (i < todo.size()) {
            String name = todo.get(i++);
            BlockPos at = Places.locate(b.level(), name, b.bot.blockPosition(), chunks);
            if (at != null) {
                b.bot.getPlaces().put(name, at);
                found.add(name + " (" + Places.direction(b.bot.blockPosition(), at) + ", at " + at.getX() + " " + at.getZ() + ")");
            }
            return Status.RUNNING;
        }
        b.say(found.isEmpty() ? "I didn't find any structures nearby." : "Found: " + String.join("; ", found)
                + ". Say \"raid the <place>\" anytime.");
        return Status.DONE;
    }

    @Override
    public String describe() {
        return "Scout for structures (" + Math.min(i, todo == null ? 0 : todo.size()) + "/" + (todo == null ? "?" : todo.size()) + ")";
    }
}
