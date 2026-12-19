package com.builderbot.brain;

/**
 * One job on the bot's to-do stack. A task can push child tasks (e.g. "build" pushes
 * "get 64 planks", which pushes "chop logs"); when a child finishes, the parent is told
 * whether it worked and carries on from there.
 */
public abstract class Task {
    public enum Status { RUNNING, DONE, FAILED }

    private Boolean childResult;

    public abstract Status tick(BotBrain brain);

    public abstract String describe();

    /** True if this task tells the player its own result, so the brain skips "All done!". */
    public boolean announcesOwnResult() { return false; }

    /** Called when the task leaves the stack (finished, failed or stopped). */
    public void onRemoved(BotBrain brain) {}

    final void childFinished(boolean ok) { childResult = ok; }

    /** Result of the last child task, or null if none finished since the last call. */
    protected final Boolean takeChildResult() {
        Boolean r = childResult;
        childResult = null;
        return r;
    }

    protected final Status fail(BotBrain brain, String why) {
        brain.lastFailure = why;
        return Status.FAILED;
    }
}
