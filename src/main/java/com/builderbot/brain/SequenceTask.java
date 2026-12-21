package com.builderbot.brain;

import java.util.List;
import java.util.function.Supplier;

/** Runs jobs one after another. Each step is decided when its turn comes (null = not needed any more, skip it). */
public class SequenceTask extends Task {
    private final String name;
    private final List<Supplier<Task>> steps;
    private int i = -1, failed;
    private boolean waiting;

    public SequenceTask(String name, List<Supplier<Task>> steps) {
        this.name = name;
        this.steps = steps;
    }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            Boolean r = takeChildResult();
            if (r == null) return Status.RUNNING;
            waiting = false;
            if (!r) {
                failed++;
                if (b.lastFailure != null && !b.lastFailure.isBlank()) b.say(b.lastFailure);
            }
        }
        while (++i < steps.size()) {
            Task t = steps.get(i).get();
            if (t == null) continue;
            if (!b.push(t)) { failed++; if (b.lastFailure != null && !b.lastFailure.isBlank()) b.say(b.lastFailure); continue; }
            waiting = true;
            return Status.RUNNING;
        }
        if (failed > 0 && failed == steps.size()) return fail(b, b.lastFailure);
        return Status.DONE;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public String describe() { return name; }
}
