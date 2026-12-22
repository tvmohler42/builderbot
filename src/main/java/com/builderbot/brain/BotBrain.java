package com.builderbot.brain;

import com.builderbot.BotConfig;
import com.builderbot.BuilderBotEntity;
import com.builderbot.BuilderBotMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class BotBrain {
    public static final int MOVING = 0, ARRIVED = 1, FAILED = -1;
    private static final int MAX_DEPTH = 48;

    /** Not final: when the bot goes through a portal Minecraft makes a new entity, and the brain moves over to it. */
    public BuilderBotEntity bot;
    private ResourceKey<Level> ticketDim;
    private ChunkPos ticketCenter;
    private final Deque<Task> stack = new ArrayDeque<>();
    private UUID boss;
    private WorldScan scan;
    private BlockPos excludeMin, excludeMax;
    public String lastFailure = "";
    /** Burn time left in the bot's built-in furnace. */
    public int fuelBank;
    /** While true (machine upkeep), the bot only uses storage, crafting and nearby mining: no long trips. */
    public boolean localOnly;
    /** Containers it must not take from right now (e.g. the chests it's filling). */
    public final java.util.Set<BlockPos> handsOff = new java.util.HashSet<>();

    /** While set, everything the bot says is also collected here (so the AI can read replies to its commands). */
    public java.util.List<String> capture;
    private String lastMsg = "";
    private int lastMsgTick;

    private BlockPos apTarget;
    private int apTicks, apStill;
    private boolean apFly;

    // ------------------------------------------------------------------ flying (the jetpack)

    private boolean flying;
    private int lastFlyTick, flyBlockedTicks;
    public static final int FLY_FLYING = 0, FLY_ARRIVED = 1, FLY_BLOCKED = 2;

    public boolean mayFly() {
        return BotConfig.ALLOW_FLIGHT.get() && (!bot.survival().on || BotConfig.SURVIVAL_FLIGHT.get());
    }

    public boolean isFlying() { return flying; }

    /**
     * One tick of flying towards {@code dest}: climbs over terrain, cruises above it, then comes down at the spot.
     * Returns FLY_ARRIVED within {@code reach}, FLY_BLOCKED if it can't get down there (a cave, a roof), else FLY_FLYING.
     */
    public int flyTowards(Vec3 dest, double reach) {
        Vec3 pos = bot.position();
        double dist = pos.distanceTo(dest);
        if (dist <= reach) { land(); return FLY_ARRIVED; }
        flying = true;
        lastFlyTick = bot.tickCount;
        bot.setNoGravity(true);
        bot.fallDistance = 0;
        bot.getNavigation().stop();
        double hd = Math.sqrt((dest.x - pos.x) * (dest.x - pos.x) + (dest.z - pos.z) * (dest.z - pos.z));
        // cruise a few blocks over whatever is below and ahead, then drop down once close
        Vec3 flat = hd < 0.01 ? Vec3.ZERO : new Vec3((dest.x - pos.x) / hd, 0, (dest.z - pos.z) / hd);
        int under = level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, net.minecraft.util.Mth.floor(pos.x), net.minecraft.util.Mth.floor(pos.z));
        Vec3 ahead = pos.add(flat.scale(Math.min(6, hd)));
        int underAhead = level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, net.minecraft.util.Mth.floor(ahead.x), net.minecraft.util.Mth.floor(ahead.z));
        double cruise = Math.max(under, underAhead) + 3;
        double wantY = hd > 6 ? Math.max(cruise, Math.min(dest.y + 2, cruise + 20)) : dest.y + 0.2;
        Vec3 aim = new Vec3(dest.x, wantY, dest.z);
        Vec3 dir = aim.subtract(pos);
        dir = dir.lengthSqr() < 1e-4 ? Vec3.ZERO : dir.normalize();
        // something solid right in front: go up over it
        BlockPos front = BlockPos.containing(pos.add(flat.scale(1.2)));
        boolean wall = !level().getBlockState(front).getCollisionShape(level(), front).isEmpty()
                || !level().getBlockState(front.above()).getCollisionShape(level(), front.above()).isEmpty();
        if (wall) dir = new Vec3(flat.x * 0.2, 1, flat.z * 0.2).normalize();
        // trying to come down but there's solid ground in the way (target under a roof or in a cave)
        if (hd <= 6 && dir.y < -0.3) {
            BlockPos below = BlockPos.containing(pos.x, pos.y - 0.6, pos.z);
            if (!level().getBlockState(below).getCollisionShape(level(), below).isEmpty()) {
                if (++flyBlockedTicks > 20) { flyBlockedTicks = 0; land(); return FLY_BLOCKED; }
            } else flyBlockedTicks = 0;
        }
        double speed = Math.min(BotConfig.FLIGHT_SPEED.get(), Math.max(0.15, dist / 6));
        bot.setDeltaMovement(dir.scale(speed));
        bot.hasImpulse = true;
        if (flat.lengthSqr() > 0) {
            float yaw = (float) (Math.atan2(flat.z, flat.x) * 180 / Math.PI) - 90F;
            bot.setYRot(yaw);
            bot.yBodyRot = yaw;
            bot.yHeadRot = yaw;
        }
        if (bot.tickCount % 2 == 0) { // jetpack flames
            level().sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, pos.x, pos.y - 0.1, pos.z, 2, 0.12, 0.02, 0.12, 0.01);
            level().sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE, pos.x, pos.y - 0.3, pos.z, 1, 0.1, 0.05, 0.1, 0.01);
        }
        if (bot.tickCount % 30 == 0)
            level().playSound(null, bot.blockPosition(), net.minecraft.sounds.SoundEvents.FIRECHARGE_USE, net.minecraft.sounds.SoundSource.NEUTRAL, 0.15F, 1.6F);
        return FLY_FLYING;
    }

    /**
     * Swimming properly: mobs crawl through water, so while it's following a path in water it gets a push along the
     * path (about a fast swim), climbs out at the shore, and keeps its head up.
     */
    private void swimTick() {
        if (flying || !bot.isInWater()) return;
        net.minecraft.world.level.pathfinder.Path path = bot.getNavigation().getPath();
        Vec3 v = bot.getDeltaMovement();
        if (path != null && !path.isDone()) {
            Vec3 next = path.getNextEntityPos(bot);
            Vec3 flat = new Vec3(next.x - bot.getX(), 0, next.z - bot.getZ());
            if (flat.lengthSqr() > 0.01) {
                flat = flat.normalize();
                double hx = v.x + flat.x * 0.045, hz = v.z + flat.z * 0.045, h = Math.sqrt(hx * hx + hz * hz);
                if (h > 0.22) { hx = hx / h * 0.22; hz = hz / h * 0.22; }
                double vy = v.y;
                if (next.y > bot.getY() + 0.4 || bot.horizontalCollision) vy = Math.max(vy, 0.3); // up onto the bank
                else if (bot.isUnderWater()) vy = Math.max(vy, 0.04);
                bot.setDeltaMovement(hx, vy, hz);
            }
        } else if (bot.isUnderWater()) {
            bot.setDeltaMovement(v.x, Math.max(v.y, 0.04), v.z);
        }
    }

    private int wetTicks;
    @Nullable private BlockPos dryLand;

    /**
     * Stuck bobbing in water (deep water, no way out it can path)? After a few seconds, head for the nearest dry land:
     * fly there if it can, otherwise swim straight at it. Returns true while it's doing that.
     */
    private boolean waterEscape() {
        if (dryLand != null) {
            Vec3 t = Vec3.atBottomCenterOf(dryLand);
            if (!bot.isInWater() && bot.onGround() || bot.position().distanceToSqr(t) < 2.5 || wetTicks++ > 600) {
                dryLand = null; wetTicks = 0; land();
                return false;
            }
            if (mayFly()) flyTowards(t.add(0, 0.5, 0), 1.2);
            else { bot.getNavigation().moveTo(t.x, t.y, t.z, 1.2); if (bot.horizontalCollision) bot.getJumpControl().jump(); }
            return true;
        }
        boolean stuck = bot.isInWater() && !flying && (stack.isEmpty() || apTarget != null && apStill >= 40);
        wetTicks = stuck ? wetTicks + 1 : 0;
        if (wetTicks < 80) return false;
        wetTicks = 0;
        dryLand = nearestDryLand();
        if (dryLand == null) return false;
        bot.getNavigation().stop();
        return true;
    }

    @Nullable
    private BlockPos nearestDryLand() {
        BlockPos at = bot.blockPosition();
        for (int r = 2; r <= 32; r += 2)
            for (int a = 0; a < 16; a++) {
                double ang = a * Math.PI / 8;
                int x = at.getX() + (int) Math.round(Math.cos(ang) * r), z = at.getZ() + (int) Math.round(Math.sin(ang) * r);
                int y = level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos top = new BlockPos(x, y, z);
                if (!level().getFluidState(top.below()).isEmpty() || !level().getFluidState(top).isEmpty()) continue;
                if (level().getBlockState(top.below()).getCollisionShape(level(), top.below()).isEmpty()) continue;
                if (Math.abs(y - at.getY()) > 8) continue;
                return top;
            }
        return null;
    }

    /** Stop flying and drop gently. */
    public void land() {
        if (!flying) return;
        flying = false;
        bot.setNoGravity(false);
        bot.fallDistance = 0;
        Vec3 v = bot.getDeltaMovement();
        bot.setDeltaMovement(v.x * 0.3, Math.max(v.y, -0.2), v.z * 0.3);
    }
    private Vec3 apLast = Vec3.ZERO;

    public BotBrain(BuilderBotEntity bot) {
        this.bot = bot;
    }

    public void rebind(BuilderBotEntity newBody) {
        this.bot = newBody;
        this.apTarget = null;
        this.scan = null;
    }

    public ServerLevel level() { return (ServerLevel) bot.level(); }
    public SimpleContainer inv() { return bot.getInventory(); }
    public boolean isBusy() { return !stack.isEmpty(); }

    // ------------------------------------------------------------------ job control

    /** Teleporting is allowed by the server config, and not switched off by survival mode. */
    /** Coming to the rescue when you're in danger: teleporting is allowed even in survival mode (rescueTeleport). */
    /** Already away on a resource trip (so don't start another one from inside it). */
    public boolean onTrip() {
        for (Task t : stack) if (t instanceof FarTripTask) return true;
        return false;
    }

    public boolean mayRescueTeleport() {
        return BotConfig.ALLOW_TELEPORT.get() && (!bot.survival().on || BotConfig.SURVIVAL_TELEPORT.get() || BotConfig.SURVIVAL_RESCUE_TELEPORT.get());
    }

    public boolean mayTeleport() {
        return BotConfig.ALLOW_TELEPORT.get(); // teleporting is always on (survival mode no longer turns it off)
    }

    // ------------------------------------------------------------------ asking first ("want me to ...?" / yes / no)

    @Nullable private String proposalKey;
    @Nullable private Runnable proposalYes;
    private long proposalUntil;

    /** Ask the owner something; "yes" runs it, "no" (or 2 minutes of silence) drops it. */
    public void propose(String key, String question, Runnable yes) {
        proposalKey = key;
        proposalYes = yes;
        proposalUntil = level().getGameTime() + 2400;
        say(question + " (yes / no)");
    }

    public boolean hasProposal() {
        if (proposalYes != null && level().getGameTime() > proposalUntil) { proposalYes = null; proposalKey = null; }
        return proposalYes != null;
    }

    public boolean acceptProposal() {
        if (!hasProposal()) return false;
        Runnable r = proposalYes;
        proposalYes = null;
        proposalKey = null;
        r.run();
        return true;
    }

    public boolean declineProposal() {
        if (!hasProposal()) return false;
        bot.survival().declined(proposalKey, level().getGameTime(), proposalKey.equals("base") ? 30 : 15);
        proposalYes = null;
        proposalKey = null;
        cancelPreview();
        say("OK, I won't. Ask me any time.");
        return true;
    }

    public void start(Task root, @Nullable ServerPlayer boss) {
        start(root, boss == null ? null : boss.getUUID());
    }

    public void start(Task root, @Nullable UUID bossId) {
        Roles.stand(bot); // get up off a seat before working
        stop();
        this.boss = bossId;
        this.localOnly = false;
        this.handsOff.clear();
        this.lastFailure = "";
        this.scan = null;
        Planner.invalidate();
        stack.push(root);
    }

    // jobs that got interrupted ("stop", "come here", another job), newest first, so "continue" can pick one up again
    private record PausedJob(java.util.ArrayDeque<Task> stack, BlockPos exMin, BlockPos exMax, UUID boss) {
        Task root() { return stack.peekLast(); }
        String describe() { return root().describe(); }
        /** Builds, machine work, mining trips, sorting...: the jobs worth coming back to (not errands like fetching food). */
        boolean big() {
            Task r = root();
            return !(r instanceof GoToTask || r instanceof FetchTask || r instanceof ShowProblemTask || r instanceof PrepTask
                    || r instanceof SuitTask || r instanceof GearTask);
        }
    }
    private final java.util.List<PausedJob> paused = new java.util.ArrayList<>();

    public boolean hasPausedJob() { return !paused.isEmpty(); }

    // ------------------------------------------------------------------ history, personality, repairs

    /** Write a finished (or failed) job into its history ("what did you do today?"). */
    private void logJob(Task root, boolean ok) {
        if (root instanceof GoToTask || root instanceof ShowProblemTask) return;
        long day = level().getDayTime() / 24000L + 1;
        String when = java.time.LocalTime.now().withNano(0).withSecond(0).toString();
        String line = "Day " + day + " " + when + ": " + (ok ? "" : "couldn't finish: ") + root.describe()
                + (ok ? "" : " (" + lastFailure + ")");
        java.util.List<String> h = bot.getHistory();
        h.add(line);
        while (h.size() > 60) h.remove(0);
        if (ok && root instanceof BuildTask bt) {
            bot.stat("builds", 1);
            int n = bt.placedCount();
            if (n > 0 && n >= bot.getStats().getOrDefault("biggest_build_blocks", 0L)) {
                bot.getStats().put("biggest_build_blocks", (long) n);
                bot.setBiggestBuild(bt.name());
            }
            quip("build_done");
        }
        if (!ok) quip("failed");
        if (root instanceof BuildTask rb && rb.name().equals("repairs") && resumeAfterRepair) { resumeAfterRepair = false; resumeNext = true; }
        if (root instanceof DepositTask && resumeAfterDeposit) { resumeAfterDeposit = false; resumeNext = true; }
        if (root instanceof ChargeTask && resumeAfterCharge) { resumeAfterCharge = false; resumeNext = true; }
    }

    private long lastQuip;

    /** An occasional bit of personality (never more than once a minute; never in quiet mode). */
    public void quip(String event) {
        String mode = bot.getPersonality();
        if (mode.equals("quiet")) return;
        long now = level().getGameTime();
        int gap = mode.equals("chatty") ? 600 : 1800;
        if (now - lastQuip < gap || bot.getRandom().nextFloat() > (mode.equals("chatty") ? 0.9F : 0.5F)) return;
        lastQuip = now;
        String[] lines = switch (event) {
            case "build_done" -> new String[]{"Construction complete. I must say, we work well together.", "Another one built. I'm getting good at this.",
                    "Done! Stand back and admire it."};
            case "failed" -> new String[]{"Well, that wasn't supposed to happen.", "I'll get it next time.", "Not my finest moment."};
            case "stuck" -> new String[]{"I'm beginning to suspect this wall is intentional.", "Who designed this path? Oh. Right."};
            case "hurt" -> new String[]{"My chassis is having some disagreements with reality.", "Ow. That's coming out of my repair budget."};
            case "start" -> new String[]{"Understood. Let's make something useful.", "On it.", "Leave it to me."};
            case "kill" -> new String[]{"Pest control complete.", "That's one less problem."};
            default -> new String[]{};
        };
        if (lines.length > 0) say(lines[bot.getRandom().nextInt(lines.length)]);
    }

    private int pendingDamage;
    private boolean resumeAfterRepair, resumeNext, resumeAfterCharge;
    private boolean saidFlat, saidLow;

    private boolean repairDue() {
        long now = level().getGameTime();
        for (BlockPos p : bot.getRepairs().keySet()) { Long due = repairAt.get(p); if (due == null || now >= due) return true; }
        return false;
    }
    private final java.util.Map<BlockPos, Long> repairAt = new java.util.HashMap<>();
    private final java.util.Map<BlockPos, String> repairMachine = new java.util.HashMap<>();
    private long lastBreakNote;

    /** A machine block got broken: tell the owner and fix it in 10 seconds (unless they say "leave it"). */
    public void noteBreak(BlockPos pos, String machine, net.minecraft.world.level.block.state.BlockState want, ServerLevel l,
                          @Nullable net.minecraft.world.entity.player.Player who) {
        repairAt.put(pos, l.getGameTime() + 200);
        repairMachine.put(pos, machine);
        if (l.getGameTime() - lastBreakNote < 100) return;
        lastBreakNote = l.getGameTime();
        String by = who == null ? "Something" : who.getUUID().equals(bot.getOwner()) ? "You" : who.getGameProfile().getName();
        say(by + " broke a " + want.getBlock().getName().getString() + " at " + pos.toShortString() + " in " + machine
                + ". I'll put it back in 10 seconds (say \"leave it\" if that was on purpose).");
    }

    /** "leave it": the breaks were on purpose. Forget them and update the machines' plans. */
    public int leaveIt() {
        int n = 0;
        for (BlockPos p : new java.util.ArrayList<>(repairAt.keySet())) {
            String m = repairMachine.get(p);
            LearnedMachine lm = m == null ? null : bot.getMachines().get(m);
            if (lm != null) { lm.blocks().remove(p); lm.data().remove(p); }
            bot.getRepairs().remove(p);
            n++;
        }
        repairAt.clear();
        repairMachine.clear();
        return n;
    }

    /** An explosion damaged the base: fix it once things calm down. */
    public void noteDamage(int blocks) {
        pendingDamage += blocks;
    }

    // ------------------------------------------------------------------ handed items

    /** You handed it something: say what it can turn that into (and what comes after), e.g. debris -> scrap -> netherite ingot. */
    public void whatCanIMake(Item item, int count) {
        java.util.List<Item> uses = Planner.usesOf(level(), item);
        String got = "Thanks for the " + count + " " + name(item) + ".";
        if (uses.isEmpty()) { say(got + " I'll keep it safe."); return; }
        java.util.List<String> ideas = new java.util.ArrayList<>();
        for (Item u : uses.subList(0, Math.min(3, uses.size()))) {
            java.util.List<Item> next = Planner.usesOf(level(), u);
            ideas.add(name(u) + (next.isEmpty() ? "" : " (then " + next.stream().limit(2).map(BotBrain::name).collect(java.util.stream.Collectors.joining(" or ")) + ")"));
        }
        Item best = uses.get(0);
        java.util.List<Item> after = Planner.usesOf(level(), best);
        if (!after.isEmpty() && (name(item).toLowerCase().contains("debris") || name(best).toLowerCase().contains("scrap"))) best = after.get(0);
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(best).toString();
        say(got + " I can make " + String.join(", ", ideas) + (uses.size() > 3 ? " and " + (uses.size() - 3) + " more things" : "")
                + ". Say \"craft " + name(best).toLowerCase() + "\" (/bot craft " + id + " 1) and I'll get anything else it needs.");
    }

    // ------------------------------------------------------------------ hologram preview

    private java.util.List<BuildTask.Placement> preview;
    private String previewName;
    private net.minecraft.nbt.CompoundTag previewSource;
    private UUID previewer;
    private long previewUntil;

    /** Show a ghost of a build (glowing outline and dots where blocks will go) for 2 minutes, until "confirm". */
    public void setPreview(String name, java.util.List<BuildTask.Placement> pl, @Nullable net.minecraft.nbt.CompoundTag source, UUID who) {
        preview = pl;
        previewName = name;
        previewSource = source;
        previewer = who;
        previewUntil = level().getGameTime() + 2400;
    }

    public boolean confirmPreview(ServerPlayer p) {
        if (preview == null) return false;
        BuildTask bt = new BuildTask(previewName, preview, this);
        if (previewSource != null) bt.withSource(previewSource);
        BlockPos mn = preview.stream().map(BuildTask.Placement::pos).reduce((a, c) -> new BlockPos(Math.min(a.getX(), c.getX()), Math.min(a.getY(), c.getY()), Math.min(a.getZ(), c.getZ()))).orElse(bot.blockPosition());
        BlockPos mx = preview.stream().map(BuildTask.Placement::pos).reduce((a, c) -> new BlockPos(Math.max(a.getX(), c.getX()), Math.max(a.getY(), c.getY()), Math.max(a.getZ(), c.getZ()))).orElse(bot.blockPosition());
        preview = null;
        start(bt, p);
        setBuildArea(mn, mx);
        say("Building " + previewName + ". " + bt.materialReport(this));
        return true;
    }

    public void cancelPreview() { preview = null; }

    public boolean hasPreview() { return preview != null && level().getGameTime() <= previewUntil; }

    private void showPreview() {
        if (preview == null) return;
        if (level().getGameTime() > previewUntil) { preview = null; return; }
        ServerPlayer p = previewer == null ? null : level().getServer().getPlayerList().getPlayer(previewer);
        if (p == null || p.level() != level()) return;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        java.util.List<BuildTask.Placement> solid = new java.util.ArrayList<>();
        for (BuildTask.Placement pl : preview) {
            if (!pl.state().isAir()) solid.add(pl);
            BlockPos q = pl.pos();
            minX = Math.min(minX, q.getX()); minY = Math.min(minY, q.getY()); minZ = Math.min(minZ, q.getZ());
            maxX = Math.max(maxX, q.getX()); maxY = Math.max(maxY, q.getY()); maxZ = Math.max(maxZ, q.getZ());
        }
        if (minX == Integer.MAX_VALUE) return;
        // outline: the 12 edges of the box
        int sent = 0;
        double x0 = minX, y0 = minY, z0 = minZ, x1 = maxX + 1, y1 = maxY + 1, z1 = maxZ + 1;
        double[][] corners = {{x0, y0, z0}, {x1, y0, z0}, {x0, y1, z0}, {x0, y0, z1}};
        for (double x = x0; x <= x1 && sent < 600; x += 1) for (double[] e : new double[][]{{y0, z0}, {y1, z0}, {y0, z1}, {y1, z1}}) { level().sendParticles(p, net.minecraft.core.particles.ParticleTypes.END_ROD, true, x, e[0], e[1], 1, 0, 0, 0, 0); sent++; }
        for (double y = y0; y <= y1 && sent < 1200; y += 1) for (double[] e : new double[][]{{x0, z0}, {x1, z0}, {x0, z1}, {x1, z1}}) { level().sendParticles(p, net.minecraft.core.particles.ParticleTypes.END_ROD, true, e[0], y, e[1], 1, 0, 0, 0, 0); sent++; }
        for (double z = z0; z <= z1 && sent < 1800; z += 1) for (double[] e : new double[][]{{x0, y0}, {x1, y0}, {x0, y1}, {x1, y1}}) { level().sendParticles(p, net.minecraft.core.particles.ParticleTypes.END_ROD, true, e[0], e[1], z, 1, 0, 0, 0, 0); sent++; }
        // ghost blocks: a green dot where each block goes (a rotating sample for big builds)
        net.minecraft.core.particles.DustParticleOptions green = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.3F, 1.0F, 0.5F), 1.2F);
        if (solid.isEmpty()) return;
        int step = Math.max(1, solid.size() / 500), off = (int) (level().getGameTime() / 10 % step);
        for (int i = off; i < solid.size(); i += step) {
            BlockPos q = solid.get(i).pos();
            level().sendParticles(p, green, true, q.getX() + 0.5, q.getY() + 0.5, q.getZ() + 0.5, 1, 0, 0, 0, 0);
        }
    }

    // ------------------------------------------------------------------ progress bar

    private net.minecraft.server.level.ServerBossEvent bar;

    /** A bar at the top of the screen for its owner (and whoever gave the order) while it works. */
    private boolean sentProgress;

    /** Where a player wants progress: "remote" (on the phone, plus a corner box while holding it), "phone" (phone only), "bar", "off". */
    public static String progressSpot(ServerPlayer p) {
        String m = p.getPersistentData().getString("builderbotProgress");
        return m.isEmpty() ? (BotConfig.SHOW_PROGRESS.get() ? "remote" : "off") : m;
    }

    private void updateBar() {
        if (level().getServer() == null) return;
        java.util.Set<ServerPlayer> watchers = new java.util.HashSet<>();
        for (UUID id : new UUID[]{bot.getOwner(), boss}) {
            if (id == null) continue;
            ServerPlayer p = level().getServer().getPlayerList().getPlayer(id);
            if (p != null) watchers.add(p);
        }
        if (stack.isEmpty()) {
            clearBar();
            if (sentProgress) {
                sentProgress = false;
                for (ServerPlayer p : watchers) sendProgress(p, "", 0F, true, false);
            }
            return;
        }
        Task root = stack.peekLast(), top = stack.peek();
        String text = bot.getName().getString() + ": " + root.describe();
        if (top != root) text += "  >  " + top.describe();
        float prog = 1F;
        if (root instanceof BuildTask bt) prog = bt.progress();
        else if (top instanceof ObtainTask o && o.target() > 0) prog = Math.min(1F, count(o.item) / (float) o.target());
        java.util.Set<ServerPlayer> want = new java.util.HashSet<>();
        for (ServerPlayer p : watchers) {
            String spot = progressSpot(p);
            if (spot.equals("bar")) want.add(p);
            else if (!spot.equals("off") && bot.tickCount % 20 == 0) { sendProgress(p, text, prog, false, spot.equals("remote")); sentProgress = true; }
        }
        if (want.isEmpty()) { clearBar(); return; }
        if (bar == null) {
            bar = new net.minecraft.server.level.ServerBossEvent(Component.literal(text),
                    net.minecraft.world.BossEvent.BossBarColor.BLUE, net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS);
        }
        bar.setName(Component.literal(text.length() > 90 ? text.substring(0, 89) + "..." : text));
        bar.setProgress(prog);
        for (ServerPlayer p : new java.util.ArrayList<>(bar.getPlayers())) if (!want.contains(p)) bar.removePlayer(p);
        for (ServerPlayer p : want) if (!bar.getPlayers().contains(p)) bar.addPlayer(p);
    }

    private void sendProgress(ServerPlayer p, String text, float prog, boolean done, boolean corner) {
        String job = text.startsWith(bot.getName().getString() + ": ") ? text.substring(bot.getName().getString().length() + 2) : text;
        com.builderbot.BotNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                new com.builderbot.BotNetwork.Progress(bot.getUUID(), bot.getName().getString(), job.length() > 190 ? job.substring(0, 189) : job, prog, done, corner));
    }

    public void clearBar() {
        if (bar != null) { bar.removeAllPlayers(); bar = null; }
    }

    // ------------------------------------------------------------------ saved jobs (survive restarts)

    private net.minecraft.nbt.ListTag pendingJobs;

    /** Builds in progress or paused, written down so "continue" still works after the game restarts. */
    public net.minecraft.nbt.ListTag saveJobs() {
        net.minecraft.nbt.ListTag out = new net.minecraft.nbt.ListTag();
        if (stack.peekLast() instanceof BuildTask bt && bt.source() != null) out.add(bt.source().copy());
        for (PausedJob j : paused) if (j.root() instanceof BuildTask bt && bt.source() != null) out.add(bt.source().copy());
        if (pendingJobs != null) for (net.minecraft.nbt.Tag t : pendingJobs) out.add(t.copy());
        return out;
    }

    public void loadJobs(net.minecraft.nbt.ListTag jobs) {
        if (!jobs.isEmpty()) pendingJobs = jobs.copy();
    }

    private void restoreJobs() {
        net.minecraft.nbt.ListTag jobs = pendingJobs;
        pendingJobs = null;
        for (int i = jobs.size() - 1; i >= 0; i--) {
            try {
                BuildTask bt = rebuildJob(jobs.getCompound(i));
                if (bt == null) continue;
                java.util.ArrayDeque<Task> st = new java.util.ArrayDeque<>();
                st.add(bt);
                paused.add(0, new PausedJob(st, null, null, bot.getOwner()));
            } catch (Exception e) {
                BuilderBotMod.LOG.warn("Builder Bot couldn't restore a saved job", e);
            }
        }
        if (!paused.isEmpty()) announceJobs = true;
    }

    private boolean announceJobs;

    @Nullable
    private BuildTask rebuildJob(net.minecraft.nbt.CompoundTag src) throws Exception {
        String kind = src.getString("Kind");
        BlockPos anchor = net.minecraft.nbt.NbtUtils.readBlockPos(src.getCompound("Anchor"));
        net.minecraft.world.level.block.Rotation rot = net.minecraft.world.level.block.Rotation.valueOf(src.getString("Rotation"));
        net.minecraft.world.level.block.Mirror mir = net.minecraft.world.level.block.Mirror.valueOf(src.getString("Mirror"));
        java.util.List<BuildTask.Placement> pl;
        String name;
        if (kind.equals("file")) {
            java.nio.file.Path f = java.nio.file.Path.of(src.getString("File"));
            if (!java.nio.file.Files.isRegularFile(f)) return null;
            pl = com.builderbot.Schematics.load(f, anchor, rot, mir);
            name = f.getFileName().toString();
        } else {
            LearnedMachine m = bot.getMachines().get(src.getString("Machine"));
            if (m == null) return null;
            pl = kind.equals("copy") ? Blueprints.copyAt(m, anchor, rot) : Blueprints.inPlace(m);
            name = kind.equals("copy") ? "a copy of " + m.name() : m.name();
        }
        return new BuildTask(name, pl, this).withSource(src);
    }

    public static net.minecraft.nbt.CompoundTag jobSource(String kind, String fileOrMachine, BlockPos anchor,
                                                           net.minecraft.world.level.block.Rotation rot, net.minecraft.world.level.block.Mirror mir) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putString("Kind", kind);
        t.putString(kind.equals("file") ? "File" : "Machine", fileOrMachine);
        t.put("Anchor", net.minecraft.nbt.NbtUtils.writeBlockPos(anchor));
        t.putString("Rotation", rot.name());
        t.putString("Mirror", mir.name());
        return t;
    }

    /** The job it's doing right now (the bottom of its task stack), or null if idle. */
    @Nullable
    public Task currentJob() { return stack.peekLast(); }

    /** What the job is stuck on or busy with underneath ("Get 12 Oak Planks"), or "" when it's just doing the job. */
    public String blocker() {
        if (stack.size() < 2) return "";
        return stack.peekFirst().describe();
    }

    /** The whole chain, root first: "Get 4 Torch > Get 1 Charcoal > Smelt ..." (for tests and /bot status). */
    public String chain() {
        java.util.List<String> parts = new java.util.ArrayList<>();
        var it = stack.descendingIterator();
        while (it.hasNext()) parts.add(it.next().describe());
        return parts.isEmpty() ? "idle" : String.join(" > ", parts);
    }

    /** The item it's trying to get right now (the deepest "get N of X" step), for a helper to chip in. */
    @Nullable
    public ObtainTask currentObtain() {
        for (Task t : stack) if (t instanceof ObtainTask o) return o;
        return null;
    }

    /** What a plain "continue" would pick up. */
    public String pausedJob() {
        PausedJob j = pick(null);
        return j == null ? "" : j.describe();
    }

    public java.util.List<String> pausedJobs() {
        return paused.stream().map(PausedJob::describe).toList();
    }

    /** "continue" alone: the newest big job (else the newest). "continue iron farm": the one whose name matches best. */
    @Nullable
    private PausedJob pick(@Nullable String query) {
        if (paused.isEmpty()) return null;
        if (query == null || query.isBlank()) {
            for (PausedJob j : paused) if (j.big()) return j;
            return paused.get(0);
        }
        java.util.Set<String> skip = java.util.Set.of("the", "my", "a", "an", "with", "on", "to", "building", "build", "making", "make", "job", "that", "it");
        PausedJob best = null;
        int bestScore = 0;
        for (PausedJob j : paused) {
            String d = j.describe().toLowerCase().replace('_', ' ').replace(".nbt", "");
            int score = 0;
            for (String w : query.toLowerCase().split("[^a-z0-9]+")) {
                if (w.length() < 2 || skip.contains(w)) continue;
                String sw = w.endsWith("s") && w.length() > 3 ? w.substring(0, w.length() - 1) : w;
                if (d.contains(sw)) score += 2;
            }
            if (query.toLowerCase().contains("build") && j.root() instanceof BuildTask) score++;
            if (score > bestScore) { bestScore = score; best = j; }
        }
        return best;
    }

    /** Pick up an interrupted job (null = the newest big one). Returns its description, or null if none matched. */
    @Nullable
    public String resume(@Nullable UUID bossId, @Nullable String query) {
        PausedJob j = pick(query);
        if (j == null) return null;
        paused.remove(j);
        stop(); // anything running now gets paused in its place
        stack.addAll(j.stack());
        excludeMin = j.exMin();
        excludeMax = j.exMax();
        boss = bossId != null ? bossId : j.boss();
        scan = null;
        return j.describe();
    }

    public void stop() {
        if (!stack.isEmpty() && !(stack.peekLast() instanceof GoToTask)) { // remember it
            Task root = stack.peekLast();
            paused.removeIf(j -> j.root() == root);
            paused.add(0, new PausedJob(new java.util.ArrayDeque<>(stack), excludeMin, excludeMax, boss));
            while (paused.size() > 6) paused.remove(paused.size() - 1);
        }
        while (!stack.isEmpty()) stack.pop().onRemoved(this);
        bot.getNavigation().stop();
        bot.setNoGravity(false);
        bot.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        excludeMin = excludeMax = null;
        apTarget = null;
        releaseChunks();
    }

    // ------------------------------------------------------------------ chunk loading

    /** Keep the 3x3 chunks around the bot loaded while it has a job, so it keeps working when you're far away. */
    private void updateChunks() {
        if (!BotConfig.KEEP_CHUNKS_LOADED.get()) return;
        if (stack.isEmpty() && !BotConfig.KEEP_BOT_LOADED.get()) { releaseChunks(); return; }
        ChunkPos cp = bot.chunkPosition();
        ResourceKey<Level> dim = level().dimension();
        if (dim.equals(ticketDim) && cp.equals(ticketCenter)) return;
        releaseChunks();
        forceArea(level(), cp, true);
        ticketDim = dim;
        ticketCenter = cp;
    }

    /** Where its chunk ticket is (saved with the bot, so a restart can clean up the old one). */
    public net.minecraft.nbt.CompoundTag saveTicket() {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        if (ticketDim != null) {
            t.putString("Dim", ticketDim.location().toString());
            t.putLong("Chunk", ticketCenter.toLong());
        }
        return t;
    }

    public void loadTicket(net.minecraft.nbt.CompoundTag t) {
        if (!t.contains("Dim")) return;
        ticketDim = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, new net.minecraft.resources.ResourceLocation(t.getString("Dim")));
        ticketCenter = new ChunkPos(t.getLong("Chunk"));
    }

    public void releaseChunks() {
        if (ticketDim == null) return;
        ServerLevel l = level().getServer().getLevel(ticketDim);
        if (l != null) forceArea(l, ticketCenter, false);
        ticketDim = null;
        ticketCenter = null;
    }

    private void forceArea(ServerLevel l, ChunkPos c, boolean add) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            ForgeChunkManager.forceChunk(l, BuilderBotMod.MODID, bot, c.x + dx, c.z + dz, add, true);
        }
    }

    /** Push a child task. Returns false if the plan got too deep (probably a recipe loop). */
    public boolean push(Task t) {
        if (stack.size() >= MAX_DEPTH) {
            lastFailure = "the recipe chain got too long";
            return false;
        }
        stack.push(t);
        return true;
    }

    private long lastCrashSay;

    /** Never let a surprise in the bot's own thinking take the whole server down: log it, stop that job, carry on. */
    public void tick() {
        try {
            tickInner();
        } catch (Exception e) {
            BuilderBotMod.LOG.error("Builder Bot hit an error (caught, server keeps running)", e);
            try {
                if (level().getGameTime() - lastCrashSay > 1200) {
                    lastCrashSay = level().getGameTime();
                    say("Oops, something went wrong in my head (" + e.getClass().getSimpleName() + "). I stopped what I was doing.");
                }
                stack.clear();
                land();
                bot.getNavigation().stop();
            } catch (Exception ignored) {
            }
        }
    }

    private void tickInner() {
        if (bot.isPiloted()) { // you're driving: no jobs, no wandering (it still keeps its chunks loaded)
            bot.getNavigation().stop();
            // mirror the jetpack state on the server (so servers don't think the suit is "floating" and kick you)
            net.minecraft.world.entity.player.Player pl = bot.pilot();
            if (pl != null) {
                boolean up = BotConfig.ALLOW_FLIGHT.get() && pl.zza > 0 && (pl.getXRot() < -25F || bot.isNoGravity() && !bot.onGround());
                if (up != bot.isNoGravity()) bot.setNoGravity(up);
                bot.fallDistance = 0;
            }
            if (bot.tickCount % 20 == 0) updateChunks();
            return;
        }
        if (bot.tickCount % 10 == 0) { updateBar(); showPreview(); }
        if (pendingJobs != null) restoreJobs();
        Cards.tick(this, stack.isEmpty());
        // a machine block got broken while it's busy: pause the job, fix it, then carry on
        if (bot.tickCount % 40 == 0 && !stack.isEmpty() && !bot.getRepairs().isEmpty() && repairDue()
                && !(stack.peekLast() instanceof BuildTask bt0 && bt0.name().equals("repairs"))) {
            resumeAfterRepair = true;
            stop();
            autoJobs();
            return;
        }
        if (resumeNext) { resumeNext = false; String j = resume(boss, null); if (j != null) say("Back to: " + j + "."); }
        if (bot.tickCount % 100 == 37 && bot.getOwner() != null) {
            ServerPlayer tipFor = level().getServer().getPlayerList().getPlayer(bot.getOwner());
            if (tipFor != null) Tips.check(this, tipFor);
        }
        if (hazardTick()) return;                            // in lava or on fire: get out first
        if (bot.tickCount % 5 == 0 && fleeDanger()) return; // a Warden: run first
        if (bot.tickCount % 20 == 0 && energyTick()) return;
        if (bot.tickCount % 40 == 0) fullInventoryCheck();
        if (combatTick()) return; // fighting first, then back to work
        if (bot.tickCount % 10 == 0) pickUpItems(new AABB(bot.blockPosition()).inflate(1.5), null);
        if (bot.tickCount % 20 == 0) updateChunks();
        swimTick();
        if (waterEscape()) return;
        if (flying && bot.tickCount - lastFlyTick > 3) land();
        if (flying) bot.fallDistance = 0;
        if (!flying && bot.isNoGravity() && (stack.isEmpty() || supportedBelow())) bot.setNoGravity(false);
        if (stack.isEmpty()) {
            if (!bot.getRole().isEmpty()) { // in character for a skit: its role decides what it does
                if (Roles.chaseTick(bot)) return; // a guard flying after an escapee
                if (bot.tickCount % 10 == 0) {
                    try { Roles.tick(bot); } catch (Exception e) { BuilderBotMod.LOG.warn("Builder Bot role tick failed", e); }
                }
                return;
            }
            if (bot.isGuarding()) guardTick();
            if (bot.tickCount % 10 == 0 || flying) stanceTick();
            if (bot.tickCount % 100 == 0) autoJobs();
            return;
        }

        Task top = stack.peek();
        Task.Status s;
        try {
            s = top.tick(this);
        } catch (Exception e) {
            BuilderBotMod.LOG.error("Builder Bot task crashed", e);
            say("Something went wrong (" + e.getClass().getSimpleName() + ": " + e.getMessage() + "). Stopping.");
            stop();
            return;
        }
        if (s == Task.Status.RUNNING) return;

        // the top task may have pushed children before finishing; only pop if it's still on top
        if (stack.peek() == top) stack.pop();
        else stack.remove(top);
        top.onRemoved(this);

        Task parent = stack.peek();
        if (parent != null) {
            parent.childFinished(s == Task.Status.DONE);
        } else {
            logJob(top, s == Task.Status.DONE);
            bot.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            bot.setNoGravity(false);
            excludeMin = excludeMax = null;
            releaseChunks();
            if (s == Task.Status.DONE) {
                if (!top.announcesOwnResult()) say("All done!");
            } else {
                say("I couldn't finish: " + lastFailure);
            }
        }
    }

    private net.minecraft.world.entity.LivingEntity guardTarget;
    private int guardCooldown;

    // ------------------------------------------------------------------ fighting

    private net.minecraft.world.entity.LivingEntity foe;
    private int foeCheck, punchCooldown, chaseTicks, calmTicks;
    private boolean defending;
    @Nullable private BlockPos workSpot;
    private long lastRescueSay;

    /**
     * Hits back at anything that hurts it, and protects its owner from monsters nearby. Never attacks
     * players (it shoves them instead), tamed pets or villagers. Returns true while it's busy fighting.
     */
    private boolean combatTick() {
        if (--foeCheck <= 0) {
            foeCheck = 10;
            if (foe == null || !foe.isAlive() || foe.distanceToSqr(bot) > 24 * 24 && !defending) { foe = pickFoe(); chaseTicks = 0; }
            else if (!defending) { // the owner comes first: switch if they get attacked mid-fight
                net.minecraft.world.entity.LivingEntity g = ownerThreat();
                if (g != null) { foe = g; defending = true; chaseTicks = 0; }
            }
        }
        if (foe != null && !inHoldRange(foe)) foe = null;
        if (foe == null || !foe.isAlive() || ++chaseTicks > 400) {
            foe = null;
            // all clear: after a few calm seconds, go back to where it was working and carry on
            if (workSpot != null && ++calmTicks > 50) {
                BlockPos back = workSpot;
                workSpot = null;
                if (!stack.isEmpty()) {
                    if (bot.blockPosition().distSqr(back) > 16 * 16 && mayTeleport()) teleportNear(back);
                    UUID oid0 = bot.getOwner();
                    ServerPlayer o0 = oid0 == null ? null : level().getServer().getPlayerList().getPlayer(oid0);
                    if (o0 != null && o0.isAlive()) say("You're safe. Back to " + stack.peekLast().describe() + ".");
                }
            }
            return false;
        }
        calmTicks = 0;
        double d2 = bot.distanceToSqr(foe);
        if (defending && chaseTicks == 1) {
            if (workSpot == null && !stack.isEmpty()) workSpot = bot.blockPosition();
            if (level().getGameTime() - lastRescueSay > 400) {
                lastRescueSay = level().getGameTime();
                say(d2 > 24 * 24 ? "Hang on, I'm coming to help!" : "I've got it!");
            }
            // you're in danger: get there NOW (teleport even in survival mode), right between you and it
            if (d2 > 10 * 10 && mayRescueTeleport()) { rescueJump(); d2 = bot.distanceToSqr(foe); }
        }
        boolean canTp = defending ? mayRescueTeleport() : mayTeleport();
        if (d2 > 12 * 12 && !canTp && mayFly() && (defending || chaseTicks > 40)) {
            flyTowards(foe.position(), 3);
            return true;
        }
        if (tactics()) return true;
        bot.getLookControl().setLookAt(foe, 30.0F, 30.0F);
        if (d2 > 3.2 * 3.2) {
            if (chaseTicks % 10 == 1) bot.getNavigation().moveTo(foe, 1.35);
            if ((chaseTicks > 60 || defending && chaseTicks > 20) && d2 > (defending ? 6 * 6 : 20 * 20) && canTp) {
                if (defending) rescueJump(); else teleportNear(foe.blockPosition());
                chaseTicks = 2;
            }
            return true;
        }
        bot.getNavigation().stop();
        if (punchCooldown-- > 0) return true;
        punchCooldown = defending ? 8 : 12; // swings faster when it's protecting you
        ItemStack weapon = ItemStack.EMPTY;
        for (int i = 0; i < inv().getContainerSize(); i++) {
            ItemStack s = inv().getItem(i);
            if (s.getItem() instanceof net.minecraft.world.item.SwordItem || s.getItem() instanceof net.minecraft.world.item.AxeItem) { weapon = s; break; }
        }
        if (!weapon.isEmpty()) showInHand(weapon);
        bot.swing(InteractionHand.MAIN_HAND);
        if (foe instanceof net.minecraft.world.entity.player.Player p) {
            Vec3 away = p.position().subtract(bot.position());
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            p.setDeltaMovement(away.x * 1.6, 0.5, away.z * 1.6);
            p.hurtMarked = true;
            foe = null;
            return true;
        }
        if (bot.doHurtTarget(foe)) {
            if (!foe.isAlive()) { bot.stat("kills", 1); quip("kill"); }
            foe.setDeltaMovement(foe.getDeltaMovement().add(0, 0.45, 0)); // golem-style toss
            foe.hurtMarked = true;
        }
        return true;
    }

    /** Go after this one (raids). Returns true if it was beaten. */
    public boolean attack(net.minecraft.world.entity.LivingEntity e) {
        if (!fightable(e)) return false;
        foe = e;
        chaseTicks = 0;
        foeCheck = 20;
        return !e.isAlive();
    }

    @Nullable
    private net.minecraft.world.entity.LivingEntity pickFoe() {
        net.minecraft.world.entity.LivingEntity guard = ownerThreat();
        if (guard != null) { defending = true; return guard; }
        defending = false;
        net.minecraft.world.entity.LivingEntity hurtBy = bot.getLastHurtByMob();
        if (hurtBy != null && hurtBy.isAlive() && bot.tickCount - bot.getLastHurtByMobTimestamp() < 200 && fightable(hurtBy)) return hurtBy;
        UUID ownerId = bot.getOwner();
        ServerPlayer owner = ownerId == null ? null : level().getServer().getPlayerList().getPlayer(ownerId);
        net.minecraft.world.entity.LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        AABB around = bot.getBoundingBox().inflate(10);
        if (owner != null && owner.level() == level() && owner.distanceToSqr(bot) < 32 * 32) {
            around = around.minmax(owner.getBoundingBox().inflate(10));
            net.minecraft.world.entity.LivingEntity ownerFoe = owner.getLastHurtByMob();
            if (ownerFoe != null && ownerFoe.isAlive() && owner.tickCount - owner.getLastHurtByMobTimestamp() < 200 && fightable(ownerFoe)) return ownerFoe;
        }
        for (net.minecraft.world.entity.Mob m : level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, around)) {
            if (!(m instanceof net.minecraft.world.entity.monster.Enemy) || !fightable(m)) continue;
            boolean threat = m.getTarget() != null && (m.getTarget() == bot || m.getTarget() == owner)
                    || (m.distanceToSqr(bot) < 8 * 8 && !(m instanceof net.minecraft.world.entity.NeutralMob)); // leave endermen and piglins alone unless they start it
            if (!threat || !bot.hasLineOfSight(m)) continue;
            double d = m.distanceToSqr(bot);
            if (d < bestD) { bestD = d; best = m; }
        }
        return best;
    }

    /** Something is hurting or about to hurt its owner, anywhere in this dimension (even if they're far away). */
    @Nullable
    /** Follow / guard: stay near the owner on foot. Hold: stay on the spot. (Only while it has no job.) */
    private void stanceTick() {
        Survival sv = bot.survival();
        if (sv.stance == Survival.Stance.NONE) return;
        if (sv.stance == Survival.Stance.HOLD) {
            if (sv.holdPos != null && bot.blockPosition().distSqr(sv.holdPos) > 9) bot.getNavigation().moveTo(sv.holdPos.getX() + .5, sv.holdPos.getY(), sv.holdPos.getZ() + .5, 1.0);
            return;
        }
        UUID oid = bot.getOwner();
        ServerPlayer o = oid == null ? null : level().getServer().getPlayerList().getPlayer(oid);
        if (o == null || o.level() != level() || o.isSpectator()) return;
        int keep = sv.stance == Survival.Stance.GUARD ? 3 : BotConfig.SURVIVAL_FOLLOW_DISTANCE.get();
        double d = bot.distanceTo(o);
        if (d > 96 && mayTeleport()) { teleportToPlayer(o); return; }
        if (d > 20 && mayFly() || flying && d > keep + 2) { flyTowards(o.position().add(0, 1, 0), keep); return; }
        if (d > keep) bot.getNavigation().moveTo(o, d > 12 ? 1.25 : 1.0);
        else { bot.getNavigation().stop(); bot.getLookControl().setLookAt(o); }
    }

    private net.minecraft.world.entity.LivingEntity ownerThreat() {
        if (!BotConfig.DEFEND_OWNER.get()) return null;
        UUID ownerId = bot.getOwner();
        ServerPlayer owner = ownerId == null ? null : level().getServer().getPlayerList().getPlayer(ownerId);
        if (owner == null || owner.level() != level() || !owner.isAlive() || owner.isCreative() || owner.isSpectator()) return null;
        Survival sv = bot.survival();
        String style = sv.on ? BotConfig.SURVIVAL_COMBAT.get() : "defend";
        if (sv.stance == Survival.Stance.GUARD) style = "aggressive";
        net.minecraft.world.entity.LivingEntity hit = owner.getLastHurtByMob();
        if (hit != null && hit.isAlive() && owner.tickCount - owner.getLastHurtByMobTimestamp() < 200 && fightable(hit)
                && hit.distanceToSqr(owner) < 32 * 32 && inHoldRange(hit)) return hit;
        if (style.equals("passive")) return null;
        net.minecraft.world.entity.LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (net.minecraft.world.entity.Mob m : level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, owner.getBoundingBox().inflate(16))) {
            if (!m.isAlive() || !fightable(m)) continue;
            double d = m.distanceToSqr(owner);
            boolean danger = m.getTarget() == owner                                       // it's after you (skeletons, zombies, angry endermen...)
                    || m instanceof net.minecraft.world.entity.monster.Creeper && d < 7 * 7  // creeper sneaking up
                    || m instanceof net.minecraft.world.entity.monster.Enemy && !(m instanceof net.minecraft.world.entity.NeutralMob)
                       && d < (style.equals("aggressive") ? 12 * 12 : 5 * 5);
            if (danger && d < bestD && inHoldRange(m)) { bestD = d; best = m; }
        }
        return best;
    }

    /** Holding position: only fight things that come close to the spot. */
    private boolean inHoldRange(net.minecraft.world.entity.Entity e) {
        Survival sv = bot.survival();
        return sv.stance != Survival.Stance.HOLD || sv.holdPos == null || e.blockPosition().distSqr(sv.holdPos) < 16 * 16;
    }

    private long lastTacticSay;

    /** Pop in right next to you, on the side facing the threat (between you and it), with a puff of smoke. */
    private void rescueJump() {
        UUID oid = bot.getOwner();
        ServerPlayer o = oid == null ? null : level().getServer().getPlayerList().getPlayer(oid);
        BlockPos target = foe.blockPosition();
        if (o != null && o.level() == level() && o.distanceToSqr(foe) < 16 * 16) {
            Vec3 toward = foe.position().subtract(o.position());
            toward = toward.lengthSqr() < 0.01 ? Vec3.ZERO : toward.normalize().scale(1.5);
            target = BlockPos.containing(o.position().add(toward));
        }
        level().sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL, bot.getX(), bot.getY() + 1, bot.getZ(), 30, 0.3, 0.6, 0.3, 0.2);
        if (!teleportNear(target)) teleportNear(foe.blockPosition());
        level().sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL, bot.getX(), bot.getY() + 1, bot.getZ(), 30, 0.3, 0.6, 0.3, 0.2);
        level().playSound(null, bot.blockPosition(), net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.NEUTRAL, 0.6F, 1.2F);
    }
    private boolean resumeAfterDeposit;

    /** In lava: fly or scramble straight out to the nearest safe ground. On fire on land: head for water if it's close. */
    private boolean hazardTick() {
        if (!bot.isInLava() && !(bot.isOnFire() && !bot.isInWater())) return false;
        if (!bot.isInLava() && bot.tickCount % 10 != 0) return false;
        BlockPos safe = null, at = bot.blockPosition();
        double best = Double.MAX_VALUE;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-6, -2, -6), at.offset(6, 4, 6))) {
            boolean water = bot.isOnFire() && !bot.isInLava() && level().getFluidState(q).is(net.minecraft.tags.FluidTags.WATER);
            boolean ground = bot.isInLava() && level().getFluidState(q).isEmpty() && level().getBlockState(q).isAir()
                    && level().getBlockState(q.above()).isAir() && level().getFluidState(q.below()).isEmpty()
                    && !level().getBlockState(q.below()).getCollisionShape(level(), q.below()).isEmpty();
            if (!water && !ground) continue;
            double d = q.distSqr(at);
            if (d < best) { best = d; safe = q.immutable(); }
        }
        if (safe == null) return bot.isInLava() && escapeUp();
        if (mayFly() && bot.isInLava()) flyTowards(Vec3.atBottomCenterOf(safe).add(0, 0.5, 0), 0.8);
        else { bot.getNavigation().moveTo(safe.getX() + .5, safe.getY(), safe.getZ() + .5, 1.5); bot.getJumpControl().jump(); }
        if (level().getGameTime() - lastTacticSay > 200) { lastTacticSay = level().getGameTime(); say(bot.isInLava() ? "Lava! Getting out!" : "I'm on fire, heading for water!"); }
        return bot.isInLava();
    }

    private boolean escapeUp() {
        if (mayFly()) { flyTowards(bot.position().add(0, 4, 0), 0.5); return true; }
        bot.getJumpControl().jump();
        return true;
    }

    /** Nearly full in the middle of a job: put loose things in storage, then carry on (keeps tools, food, torches and what the job needs). */
    /**
     * Battery: working uses power; when it runs low, pause the job, go charge (a dock, or its own coal), then carry
     * on. At zero it stops and waits. Returns true when it took over this tick.
     */
    private boolean energyTick() {
        if (!com.builderbot.BuilderBotEntity.energyOn() || bot.isCreativeMode()) return false;
        Task root = stack.peekLast();
        boolean charging = root instanceof ChargeTask;
        if (root != null && !charging) bot.useEnergy(BotConfig.ENERGY_WORK.get() * 20);
        int pct = bot.energyPercent();
        if (pct > BotConfig.ENERGY_LOW.get()) { saidLow = false; saidFlat = false; return false; }
        if (charging) return false;
        // low: burn its own coal first if there's no dock to go to
        BlockPos dock = ChargeTask.nearestDock(this);
        if (dock == null && ChargeTask.burnOwnFuel(this)) return false;
        if (dock != null && (root != null || pct <= BotConfig.ENERGY_LOW.get())) {
            UUID b0 = boss;
            String job = root == null ? null : root.describe();
            say("Battery at " + pct + "%: going to charge at the dock (" + (int) Math.sqrt(bot.blockPosition().distSqr(dock)) + " blocks away)"
                    + (job == null ? "." : ", then I'll get back to " + job + "."));
            if (root != null) { stop(); resumeAfterCharge = true; }
            start(new ChargeTask(dock), b0);
            return true;
        }
        if (bot.getEnergy() <= 0) {
            if (root != null) { stop(); }
            if (!saidFlat) { saidFlat = true; say("I'm out of power. Build me a Charging Dock (copper, redstone, iron, a furnace and cobblestone), or hand me coal or redstone, and I'll carry on."); }
            bot.getNavigation().stop();
            return true;
        }
        if (!saidLow && root != null) { saidLow = true; say("My battery is at " + pct + "% and there's no Charging Dock nearby. Build one, or hand me coal or redstone."); }
        return false;
    }

    private void fullInventoryCheck() {
        if (stack.isEmpty() || stack.peekLast() instanceof DepositTask || Cards.freeSlots(this) > 6 || Storage.containers(this).isEmpty()) return;
        Task root0 = stack.peekLast();
        if (root0 instanceof FetchTask || root0 instanceof GiveTask || root0 instanceof GuideTask || root0 instanceof SequenceTask
                || root0 instanceof GoToTask || root0 instanceof RecoverDropsTask || root0 instanceof FarTripTask) return;
        java.util.Set<net.minecraft.world.item.Item> keep = new java.util.HashSet<>(itemsBeingObtained());
        for (Task t : stack) if (t instanceof BuildTask bt) keep.addAll(bt.neededItems(this));
        java.util.Map<net.minecraft.world.item.Item, Integer> loose = new java.util.LinkedHashMap<>();
        for (int i = 0; i < inv().getContainerSize(); i++) {
            ItemStack s = inv().getItem(i);
            if (s.isEmpty() || s.isDamageableItem() || s.is(net.minecraft.world.item.Items.TORCH) || s.isEdible() || keep.contains(s.getItem())) continue;
            loose.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        if (loose.isEmpty()) return;
        say("My inventory's full: dropping things off in storage, then I'll get back to " + stack.peekLast().describe() + ".");
        UUID b0 = boss;
        stop();
        resumeAfterDeposit = true;
        start(new DepositTask(loose), b0);
    }

    /**
     * Fighting the handbook way: back off from a creeper about to blow, hit ghast fireballs back, never take on a
     * Warden, and pull back when badly hurt. Returns true if it did something instead of a normal attack this tick.
     */
    private boolean tactics() {
        // ghast fireballs coming in: knock them back
        for (net.minecraft.world.entity.projectile.LargeFireball fb : level().getEntitiesOfClass(net.minecraft.world.entity.projectile.LargeFireball.class, bot.getBoundingBox().inflate(4.5))) {
            if (fb.getOwner() == bot) continue;
            bot.getLookControl().setLookAt(fb);
            bot.swing(InteractionHand.MAIN_HAND);
            fb.hurt(bot.damageSources().mobAttack(bot), 1.0F);
            return true;
        }
        if (foe instanceof net.minecraft.world.entity.monster.Creeper c && c.getSwelling(1.0F) > 0.15F && bot.distanceToSqr(c) < 5 * 5) {
            Vec3 away = bot.position().subtract(c.position());
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            Vec3 to = bot.position().add(away.scale(6));
            bot.getNavigation().moveTo(to.x, to.y, to.z, 1.5);
            if (level().getGameTime() - lastTacticSay > 200) { lastTacticSay = level().getGameTime(); say("Creeper's about to blow, backing off!"); }
            return true;
        }
        // badly hurt and not shielding you from something right now: pull back to you (or home)
        if (bot.getHealth() < bot.getMaxHealth() * 0.25F && !defending) {
            UUID oid = bot.getOwner();
            ServerPlayer o = oid == null ? null : level().getServer().getPlayerList().getPlayer(oid);
            BlockPos safe = o != null && o.level() == level() ? o.blockPosition() : bot.getHome();
            bot.getNavigation().moveTo(safe.getX() + .5, safe.getY(), safe.getZ() + .5, 1.4);
            if (level().getGameTime() - lastTacticSay > 400) { lastTacticSay = level().getGameTime(); say("I'm badly hurt, pulling back!"); }
            foe = null;
            return true;
        }
        return false;
    }

    /** Never pick a fight with these (the handbook says run). */
    private static boolean tooDangerous(net.minecraft.world.entity.LivingEntity e) {
        return e instanceof net.minecraft.world.entity.monster.warden.Warden
                || e instanceof net.minecraft.world.entity.boss.wither.WitherBoss && e.getHealth() > 100;
    }

    /** Its own fighting power on the same scale as Facts.danger (damage x toughness). */
    private double power() {
        double dmg = bot.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        return dmg * (bot.getHealth() / 20.0) + bot.getArmorValue() * 0.2;
    }

    /** A hostile mob (any mod) so much stronger than it right now that fighting it would just get it knocked out. */
    private boolean outmatched(net.minecraft.world.entity.LivingEntity e) {
        return Facts.temper(e) != Facts.Temper.PASSIVE && Facts.danger(e) > power() * 4 && Facts.danger(e) > 40;
    }

    /** A Warden nearby: get away from it (and warn). */
    private boolean fleeDanger() {
        for (net.minecraft.world.entity.LivingEntity w : level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, bot.getBoundingBox().inflate(14),
                e -> e.isAlive() && (tooDangerous(e) || outmatched(e) && e instanceof net.minecraft.world.entity.Mob m && m.getTarget() == bot))) {
            Vec3 away = bot.position().subtract(w.position());
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            Vec3 to = bot.position().add(away.scale(12));
            if (mayFly()) flyTowards(to.add(0, 3, 0), 1.0);
            else bot.getNavigation().moveTo(to.x, to.y, to.z, 1.5);
            if (level().getGameTime() - lastTacticSay > 300) { lastTacticSay = level().getGameTime(); say("That's a " + w.getName().getString() + "! Too strong to fight, get away from it!"); }
            foe = null;
            return true;
        }
        return false;
    }

    private boolean fightable(net.minecraft.world.entity.LivingEntity e) {
        if (tooDangerous(e)) return false;
        if (e == bot || e instanceof BuilderBotEntity) return false;
        if (e instanceof net.minecraft.world.entity.player.Player p) return !bot.canControl(p) && !p.isCreative() && !p.isSpectator();
        if (e instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame()) return false;
        if (e instanceof net.minecraft.world.entity.npc.AbstractVillager || e instanceof net.minecraft.world.entity.animal.IronGolem) return false;
        return true;
    }

    /** Guard mode (when free): push intruders out of the owner's protected areas and fight monsters in them. */
    private void guardTick() {
        if (bot.tickCount % 10 == 0 || guardTarget == null || !guardTarget.isAlive()) guardTarget = findIntruder();
        if (guardTarget == null) return;
        if (bot.distanceToSqr(guardTarget) > 6.0) {
            if (bot.tickCount % 10 == 0) bot.getNavigation().moveTo(guardTarget, 1.3);
            return;
        }
        bot.getNavigation().stop();
        bot.getLookControl().setLookAt(guardTarget, 30.0F, 30.0F);
        if (guardCooldown-- > 0) return;
        guardCooldown = 15;
        bot.swing(InteractionHand.MAIN_HAND);
        if (guardTarget instanceof net.minecraft.world.entity.player.Player p) {
            // a firm shove toward the way out, no damage
            Vec3 away = p.position().subtract(bot.position());
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            p.setDeltaMovement(away.x * 1.4, 0.45, away.z * 1.4);
            p.hurtMarked = true;
            p.displayClientMessage(Component.literal("[" + bot.getName().getString() + "] Please leave, this area is protected.")
                    .withStyle(ChatFormatting.RED), true);
        } else {
            ItemStack weapon = ItemStack.EMPTY;
            for (int i = 0; i < inv().getContainerSize(); i++) {
                if (inv().getItem(i).getItem() instanceof net.minecraft.world.item.SwordItem) { weapon = inv().getItem(i); break; }
            }
            if (!weapon.isEmpty()) showInHand(weapon);
            bot.doHurtTarget(guardTarget);
        }
    }

    @Nullable
    private net.minecraft.world.entity.LivingEntity findIntruder() {
        UUID owner = bot.getOwner();
        if (owner == null) return null;
        com.builderbot.Protection prot = com.builderbot.Protection.get(level());
        if (prot.areas().stream().noneMatch(a -> a.owner().equals(owner))) return null;
        net.minecraft.world.entity.LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (net.minecraft.world.entity.LivingEntity e : level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                bot.getBoundingBox().inflate(32), x -> x.isAlive() && x != bot)) {
            com.builderbot.Protection.Area a = prot.at(e.blockPosition());
            if (a == null || !a.owner().equals(owner)) continue;
            boolean intruder = e instanceof net.minecraft.world.entity.player.Player p
                    ? !a.allows(p.getUUID()) && !p.hasPermissions(2) && !p.isSpectator() && !p.isCreative()
                    : e instanceof net.minecraft.world.entity.monster.Enemy;
            if (!intruder) continue;
            double d = bot.distanceToSqr(e);
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    /** When idle: look after learned machines and empty farms on their timers. */
    private long lastKeepCheck = -100000, lastRoutineDay = -1;

    private void autoJobs() {
        long now = level().getGameTime();
        UUID oid = bot.getOwner();
        ServerPlayer own = oid == null ? null : level().getServer().getPlayerList().getPlayer(oid);
        // explosion damage near home: put it back
        if (!bot.getRepairs().isEmpty()) {
            ServerLevel homeLevel = level().getServer().getLevel(bot.getHomeDim());
            if (homeLevel != null && homeLevel != level()) { teleportHome(); return; } // repairs are back home: go there first
            java.util.List<BuildTask.Placement> fix = new java.util.ArrayList<>();
            java.util.List<BlockPos> waiting = new java.util.ArrayList<>();
            bot.getRepairs().forEach((p, st) -> {
                Long due = repairAt.get(p);
                if (due != null && level().getGameTime() < due) { waiting.add(p); return; }
                if (!level().isLoaded(p)) level().getChunkSource().addRegionTicket(net.minecraft.server.level.TicketType.PORTAL, new ChunkPos(p), 1, p);
                if (level().getBlockState(p).getBlock() != st.getBlock()) fix.add(new BuildTask.Placement(p, st));
            });
            java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> keep = new java.util.LinkedHashMap<>();
            for (BlockPos p : waiting) keep.put(p, bot.getRepairs().get(p));
            bot.getRepairs().clear();
            bot.getRepairs().putAll(keep);
            fix.forEach(f -> { repairAt.remove(f.pos()); repairMachine.remove(f.pos()); });
            pendingDamage = 0;
            if (!fix.isEmpty()) {
                say("Putting back " + fix.size() + " broken block" + (fix.size() == 1 ? "" : "s") + ".");
                start(new BuildTask("repairs", fix, this), oid);
                return;
            }
        }
        // the job queue: next order
        if (!bot.getQueue().isEmpty()) {
            String next = bot.getQueue().remove(0);
            ServerPlayer who = boss != null ? level().getServer().getPlayerList().getPlayer(boss) : own;
            if (who != null) {
                if (!next.startsWith("buildplaced ")) say("Next on my list: " + next);
                UUID prev = com.builderbot.BotCommands.REMOTE_TARGET.get();
                com.builderbot.BotCommands.REMOTE_TARGET.set(bot.getUUID());
                try {
                    level().getServer().getCommands().performPrefixedCommand(who.createCommandSourceStack(), "bot " + next);
                } finally {
                    com.builderbot.BotCommands.REMOTE_TARGET.set(prev);
                }
                return;
            }
        }
        if (announceJobs && own != null && own.level() == level() && own.distanceToSqr(bot) < 48 * 48) {
            announceJobs = false;
            boss = oid;
            say("Welcome back! I still have an unfinished job: " + pausedJob() + ". Say \"continue\" when you want me to finish it.");
        }
        // morning rounds, once a day
        long day = level().getDayTime() / 24000L, time = level().getDayTime() % 24000L;
        if (bot.isDailyRoutine() && time < 2000 && day != lastRoutineDay) {
            lastRoutineDay = day;
            start(new RoutineTask(), oid);
            return;
        }
        // keep-stocked list, checked every 2 minutes
        if (!bot.getKeepStocked().isEmpty() && now - lastKeepCheck >= 2400 && !Storage.containers(this).isEmpty()) {
            lastKeepCheck = now;
            Map<net.minecraft.world.item.Item, Integer> d = KeepStockTask.deficits(this, bot.getKeepStocked());
            if (!d.isEmpty()) { start(new KeepStockTask(d), oid); return; }
        }
        int care = bot.getAutoCareMinutes();
        if (care > 0 && !bot.getMachines().isEmpty() && now - bot.lastAutoCare >= care * 1200L) {
            bot.lastAutoCare = now;
            start(new MaintainTask(new java.util.ArrayList<>(bot.getMachines().values()), true, true), bot.getOwner());
            return;
        }
        // you look hungry: bring food (at most every 2 minutes)
        UUID ownerId = bot.getOwner();
        ServerPlayer owner = ownerId == null ? null : level().getServer().getPlayerList().getPlayer(ownerId);
        // survival companion mode: its own plan (food, shelter, tools, base, iron, lights...) comes first
        if (bot.survival().on && BotConfig.SURVIVAL_ALLOWED.get() && owner != null) {
            bot.survival().plan(this, owner);
            if (!stack.isEmpty() || hasProposal()) return;
        }
        if (bot.isAutoFood() && !bot.survival().on && owner != null && owner.level() == level() && owner.distanceToSqr(bot) < 64 * 64
                && owner.getFoodData().getFoodLevel() <= 6 && now - bot.lastAutoFood >= 2400) {
            bot.lastAutoFood = now;
            net.minecraft.world.item.Item food = Pantry.pick(this);
            if (food != null) {
                start(new FetchTask(food, 16, false), ownerId);
                say("You look hungry! Bringing you some " + name(food) + ".");
                return;
            }
        }
        int farm = bot.getAutoFarmMinutes();
        if (farm > 0 && (!bot.getRanches().isEmpty() || !bot.getCropFarms().isEmpty()) && now - bot.lastAutoFarm >= farm * 1200L) {
            bot.lastAutoFarm = now;
            start(new TendTask(), ownerId);
            return;
        }
        if (bot.isAutopilot()) {
            // put loose items away (keeps tools, weapons, torches and food handy)
            java.util.Map<net.minecraft.world.item.Item, Integer> loose = new java.util.LinkedHashMap<>();
            for (int i = 0; i < inv().getContainerSize(); i++) {
                ItemStack s = inv().getItem(i);
                if (s.isEmpty() || s.isDamageableItem() || s.is(net.minecraft.world.item.Items.TORCH) || s.isEdible()) continue;
                loose.merge(s.getItem(), s.getCount(), Integer::sum);
            }
            int looseStacks = (int) java.util.stream.IntStream.range(0, inv().getContainerSize())
                    .filter(i -> !inv().getItem(i).isEmpty() && !inv().getItem(i).isDamageableItem()).count();
            if (looseStacks >= 60 && !Storage.containers(this).isEmpty()) { // plenty of room now: tidy up less often
                start(new DepositTask(loose), ownerId);
                return;
            }
            if (bot.survival().stance == Survival.Stance.NONE && level().dimension() == bot.getHomeDim() && bot.blockPosition().distSqr(bot.getHome()) > 48 * 48) {
                start(new GoToTask(bot.getHome()), ownerId);
                return;
            }
        }
        int collect = bot.getAutoCollectMinutes();
        if (collect > 0 && !bot.getFarms().isEmpty() && now - bot.lastAutoCollect >= collect * 1200L) {
            bot.lastAutoCollect = now;
            start(new CollectTask(null), bot.getOwner());
        }
    }

    public String status() {
        String bat = com.builderbot.BuilderBotEntity.energyOn() && !bot.isCreativeMode() ? " Battery: " + bot.energyPercent() + "%." : "";
        if (stack.isEmpty()) return "Idle." + bat + " Inventory: " + inventorySummary();
        return statusChain() + (bat.isEmpty() ? "" : "\n" + bat.trim());
    }

    private String statusChain() {
        StringBuilder sb = new StringBuilder();
        Iterator<Task> it = stack.descendingIterator();
        int depth = 0;
        while (it.hasNext()) {
            if (depth > 0) sb.append("\n").append("  ".repeat(depth)).append("-> ");
            sb.append(it.next().describe());
            depth++;
        }
        return sb.toString();
    }

    /** Items currently being obtained somewhere up the stack (used to avoid recipe loops). */
    public Set<Item> itemsBeingObtained() {
        Set<Item> s = new HashSet<>();
        for (Task t : stack) {
            if (t instanceof ObtainTask o) s.add(o.item);
            else if (t instanceof ExpeditionTask e) s.add(e.item);
            else if (t instanceof HuntTask h) s.add(h.item);
        }
        return s;
    }

    // ------------------------------------------------------------------ world knowledge

    public WorldScan scan() {
        if (scan == null) scan = new WorldScan(level(), bot.blockPosition(), excludeMin, excludeMax, Storage.allowed(bot),
                (p, st) -> safeToDig(p, st) && com.builderbot.Protection.botMayEdit(level(), p, bot)); // only count what it may really take
        return scan;
    }

    public void rescan() { scan = null; }

    public void setBuildArea(BlockPos min, BlockPos max) {
        excludeMin = min;
        excludeMax = max;
        scan = null;
    }

    // ------------------------------------------------------------------ chat

    public void setBoss(@Nullable UUID id) {
        this.boss = id;
    }

    @Nullable
    public ServerPlayer boss() {
        return boss == null ? null : level().getServer().getPlayerList().getPlayer(boss);
    }

    /** Say something even if it was just said (AI replies). */
    public void sayAlways(String msg) {
        lastMsg = "";
        say(msg);
    }

    public void say(String msg) {
        if (capture != null) capture.add(msg);
        if (msg.equals(lastMsg) && bot.tickCount - lastMsgTick < 200) return;
        lastMsg = msg;
        lastMsgTick = bot.tickCount;
        ServerPlayer p = boss();
        if (p != null) p.sendSystemMessage(tagged(bot.getName().getString(), msg));
    }

    /** Say something to the person a delivery is for (and to the boss, if that's someone else). */
    public void tell(@Nullable ServerPlayer who, String msg) {
        if (who != null && (boss == null || !who.getUUID().equals(boss))) who.sendSystemMessage(tagged(bot.getName().getString(), msg));
        say(msg);
    }

    /** Who to deliver to: a named player if given, otherwise whoever gave the order. */
    @Nullable
    public ServerPlayer recipient(@Nullable UUID id) {
        if (id == null) return boss();
        return level().getServer().getPlayerList().getPlayer(id);
    }

    /** "[Name] message", marked (via the invisible insertion tag) so the phone and voice call can pick it up. */
    public static Component tagged(String botName, String msg) {
        return Component.literal("[" + botName + "] ").withStyle(s -> s.withColor(ChatFormatting.GOLD).withInsertion("builderbot"))
                .append(Component.literal(msg).withStyle(ChatFormatting.WHITE));
    }

    public static String name(Item item) {
        return new ItemStack(item).getHoverName().getString();
    }

    // ------------------------------------------------------------------ inventory

    public int count(Item item) {
        int n = 0;
        for (int i = 0; i < inv().getContainerSize(); i++) {
            ItemStack s = inv().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    /** Removes up to n of an item; returns how many were removed. */
    public int remove(Item item, int n) {
        int left = n;
        for (int i = 0; i < inv().getContainerSize() && left > 0; i++) {
            ItemStack s = inv().getItem(i);
            if (s.is(item)) {
                int take = Math.min(left, s.getCount());
                s.shrink(take);
                left -= take;
                if (s.isEmpty()) inv().setItem(i, ItemStack.EMPTY);
            }
        }
        inv().setChanged();
        return n - left;
    }

    /** Adds a stack to the inventory; anything that doesn't fit is dropped at the bot's feet. */
    public void add(ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack rest = stack.copy();
        while (!rest.isEmpty()) { // in proper stacks (64 cobblestone, 16 eggs...), never one oversized pile
            ItemStack part = rest.split(Math.max(1, rest.getMaxStackSize()));
            ItemStack left = inv().addItem(part);
            if (!left.isEmpty()) bot.spawnAtLocation(left);
        }
    }

    public String inventorySummary() {
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (int i = 0; i < inv().getContainerSize(); i++) {
            ItemStack s = inv().getItem(i);
            if (s.isEmpty()) continue;
            if (shown++ > 0) sb.append(", ");
            if (shown > 8) { sb.append("..."); break; }
            sb.append(s.getCount()).append(" ").append(s.getHoverName().getString());
        }
        return shown == 0 ? "empty" : sb.toString();
    }

    public void showInHand(ItemStack stack) {
        ItemStack c = stack.copy();
        c.setCount(1);
        if (!ItemStack.isSameItem(bot.getMainHandItem(), c)) bot.setItemSlot(EquipmentSlot.MAINHAND, c);
    }

    /** Vacuums up dropped items in an area. If {@code skip} is set, items matching it are left alone. */
    public void pickUpItems(AABB box, @Nullable List<Ingredient> skip) {
        for (ItemEntity e : level().getEntitiesOfClass(ItemEntity.class, box)) {
            if (!e.isAlive() || e.hasPickUpDelay()) continue;
            ItemStack s = e.getItem();
            if (skip != null && Machines.matchesAny(skip, s)) continue;
            ItemStack left = inv().addItem(s.copy());
            if (left.isEmpty()) e.discard();
            else e.setItem(left);
        }
    }

    // ------------------------------------------------------------------ tools & mining

    /** The best tool in the inventory for a block (the actual stack, so it can take damage), or EMPTY. */
    public ItemStack bestTool(BlockState state) {
        ItemStack best = ItemStack.EMPTY;
        float bestScore = 1.0F;
        for (int i = 0; i < inv().getContainerSize(); i++) {
            ItemStack s = inv().getItem(i);
            if (s.isEmpty()) continue;
            float score = s.getDestroySpeed(state) + (s.isCorrectToolForDrops(state) ? 100 : 0);
            if (score > bestScore) { bestScore = score; best = s; }
        }
        return best;
    }

    public boolean hasCorrectTool(BlockState state) {
        ItemStack t = bestTool(state);
        return !t.isEmpty() && t.isCorrectToolForDrops(state);
    }

    /**
     * May the bot dig this block to collect resources or to tunnel? Only natural ground, and never
     * anything in a protected area (yours too), near its home, near your chests, or touching
     * something a player built.
     */
    public boolean safeToDig(BlockPos pos, BlockState st) {
        return safeToDig(pos, st, java.util.Set.of(), 2);
    }

    /** @param mine blocks the bot placed itself (torches, plugs), which don't count as someone's build */
    public boolean safeToDig(BlockPos pos, BlockState st, java.util.Set<BlockPos> mine, int builtRadius) {
        if (mine.contains(pos)) return true;
        boolean tree = st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.LEAVES);
        if (!tree && !WorldScan.isNaturalTerrain(st)) return false;
        if (tree && !WorldScan.isNatural(st)) return false;
        return !nearBase(pos, !tree, mine, builtRadius);
    }

    /** True if this spot is part of, or right next to, someone's base. */
    public boolean nearBase(BlockPos pos, boolean useHomeRadius, java.util.Set<BlockPos> mine, int builtRadius) {
        ServerLevel l = level();
        if (com.builderbot.Protection.get(l).at(pos) != null) return true;
        if (useHomeRadius && bot.hasHome() && l.dimension() == bot.getHomeDim()) {
            BlockPos h = bot.getHome();
            int hr = BotConfig.BASE_SAFE_RADIUS.get();
            long dx = pos.getX() - h.getX(), dz = pos.getZ() - h.getZ();
            if (dx * dx + dz * dz <= (long) hr * hr && pos.getY() > h.getY() - 16) return true;
        }
        for (BlockPos c : bot.getChests()) if (c.distSqr(pos) <= 100) return true;
        for (Storage.Zone z : bot.getZones()) {
            if (pos.getX() >= z.min().getX() - 4 && pos.getX() <= z.max().getX() + 4
                    && pos.getY() >= z.min().getY() - 4 && pos.getY() <= z.max().getY() + 4
                    && pos.getZ() >= z.min().getZ() - 4 && pos.getZ() <= z.max().getZ() + 4) return true;
        }
        int r = builtRadius;
        for (BlockPos q : BlockPos.betweenClosed(pos.offset(-r, -r, -r), pos.offset(r, r, r))) {
            if (l.isLoaded(q) && !mine.contains(q) && WorldScan.looksBuilt(l.getBlockState(q))) return true;
        }
        return false;
    }

    /** Ticks needed to break a block, or -1 if it is unbreakable. */
    public int mineTicks(BlockState state, BlockPos pos, ItemStack tool) {
        if (!com.builderbot.Protection.botMayEdit(level(), pos, bot)) return -1; // someone else's protected area
        float hardness = state.getDestroySpeed(level(), pos);
        if (hardness < 0) return -1;
        float speed = tool.isEmpty() ? 1.0F : Math.max(1.0F, tool.getDestroySpeed(state));
        boolean ok = !state.requiresCorrectToolForDrops() || (!tool.isEmpty() && tool.isCorrectToolForDrops(state));
        return Math.max(2, (int) Math.ceil(hardness * (ok ? 30.0F : 100.0F) / speed));
    }

    /** Breaks a block, putting its drops straight into the bot's inventory. */
    public void breakBlock(BlockPos pos, ItemStack tool) {
        bot.useEnergy(BotConfig.ENERGY_ACTION.get());
        bot.stat("blocks_mined", 1);
        ServerLevel l = level();
        BlockState st = l.getBlockState(pos);
        BlockEntity be = l.getBlockEntity(pos);
        List<ItemStack> drops = Block.getDrops(st, l, pos, be, bot, tool);
        l.destroyBlockProgress(bot.getId(), pos, -1);
        l.destroyBlock(pos, false, bot);
        for (ItemStack d : drops) add(d);
        if (!tool.isEmpty() && tool.isDamageableItem() && tool.hurt(1, bot.getRandom(), null)) {
            tool.shrink(1);
            inv().setChanged();
        }
        bot.swing(InteractionHand.MAIN_HAND);
    }

    // ------------------------------------------------------------------ movement

    /**
     * Walk towards a block until within {@code reach}. Returns ARRIVED, MOVING or FAILED.
     * If walking gets stuck and teleporting is allowed, hops next to the target instead.
     */
    private int apFlyStill = 0;
    private double apBest = Double.MAX_VALUE;

    public int approach(BlockPos target, double reach) {
        Vec3 c = Vec3.atCenterOf(target);
        double r2 = reach * reach;
        if (bot.position().distanceToSqr(c) <= r2 || bot.getEyePosition().distanceToSqr(c) <= r2) {
            if (target.equals(apTarget)) {
                bot.getNavigation().stop();
                apTarget = null;
            }
            bot.getLookControl().setLookAt(c);
            return ARRIVED;
        }
        if (!target.equals(apTarget)) {
            apTarget = target.immutable();
            apTicks = 0;
            apStill = 0;
            apLast = bot.position();
            // far away: teleport straight there instead of walking
            apFly = false;
            boolean far = bot.position().distanceToSqr(c) > (double) BotConfig.TELEPORT_DISTANCE.get() * BotConfig.TELEPORT_DISTANCE.get();
            if (mayTeleport() && far && teleportNear(target)) {
                return MOVING; // next tick it's within reach
            }
            apFlyStill = 0; apBest = bot.position().distanceToSqr(c);
            if (far && mayFly()) apFly = true; // fly over instead of a long walk
            else walkTo(target);
        }
        apTicks++;
        if (apFly) {
            int f = flyTowards(c, Math.max(1.5, reach - 0.5));
            if (f == FLY_BLOCKED) { apFly = false; apStill = 0; walkTo(target); } // under a roof: walk the last bit
            if (apTicks % 20 == 0) { // flying but not getting any closer (target sealed in rock): give up quickly
                double dNow = bot.position().distanceToSqr(c);
                if (dNow >= apBest - 0.25) apFlyStill += 20; else { apFlyStill = 0; apBest = dNow; }
            }
            if (apTicks >= 2400 || apFlyStill >= 100) { apTarget = null; apFlyStill = 0; apBest = Double.MAX_VALUE; land(); return FAILED; }
            return MOVING; // arrival is checked at the top next tick
        }
        if (apTicks % 20 == 0) {
            if (bot.position().distanceToSqr(apLast) < 0.5) {
                apStill += 20;
                if (bot.onGround()) bot.getJumpControl().jump(); // a hop often frees it (a lip, a slab, a hole)
            } else apStill = 0;
            apLast = bot.position();
            if (bot.getNavigation().isDone()) walkTo(target);
        }
        if (apStill >= 60 || apTicks >= 400) {
            if (mayTeleport() && teleportNear(target)) { apTarget = null; return MOVING; }
            if (mayFly() && apTicks < 2400) { apFly = true; apStill = 0; apFlyStill = 0; apBest = bot.position().distanceToSqr(c); return MOVING; } // can't walk there: fly
            apTarget = null;
            return FAILED;
        }
        return MOVING;
    }

    private void walkTo(BlockPos t) {
        bot.getNavigation().moveTo(t.getX() + 0.5, t.getY(), t.getZ() + 0.5, 1.0);
    }

    // ------------------------------------------------------------------ problem markers

    private final Map<BlockPos, String> problemSpots = new java.util.LinkedHashMap<>();
    private long problemsUntil;
    private int showIdx;

    /** Mark problem blocks for two minutes (red sparks the owner can see) so "show me" can walk there. */
    public void markProblems(Map<BlockPos, String> spots) {
        problemSpots.clear();
        spots.entrySet().stream().limit(16).forEach(e -> problemSpots.put(e.getKey(), e.getValue()));
        problemsUntil = level().getGameTime() + 2400;
        showIdx = 0;
    }

    public Map<BlockPos, String> problemSpots() {
        if (!problemSpots.isEmpty() && level().getGameTime() > problemsUntil) problemSpots.clear();
        return problemSpots;
    }

    /** The next problem to show the player (cycles through them). */
    @org.jetbrains.annotations.Nullable
    public Map.Entry<BlockPos, String> nextProblem() {
        Map<BlockPos, String> s = problemSpots();
        if (s.isEmpty()) return null;
        problemsUntil = Math.max(problemsUntil, level().getGameTime() + 1200);
        Map.Entry<BlockPos, String> e = new java.util.ArrayList<>(s.entrySet()).get(showIdx % s.size());
        showIdx++;
        return e;
    }

    /** Straight home, even from another dimension (emergency recall). */
    public void teleportHome() {
        BlockPos h = bot.getHome();
        net.minecraft.world.phys.Vec3 to = net.minecraft.world.phys.Vec3.atBottomCenterOf(h);
        ServerLevel home = level().getServer().getLevel(bot.getHomeDim());
        bot.getNavigation().stop();
        if (home != null && home != level()) bot.changeDimension(home, new HopTeleporter(to));
        else bot.teleportTo(to.x, to.y, to.z);
    }

    /** Teleport next to another entity (e.g. the bot it's helping), even in another dimension. */
    public void teleportToPlayerLike(net.minecraft.world.entity.Entity e) {
        if (e.level() != level() && e.level() instanceof ServerLevel sl) {
            bot.getNavigation().stop();
            bot.changeDimension(sl, new HopTeleporter(net.minecraft.world.phys.Vec3.atBottomCenterOf(e.blockPosition())));
            return;
        }
        if (!teleportNear(e.blockPosition())) bot.teleportTo(e.getX(), e.getY(), e.getZ());
    }

    /** Teleport right next to a player, even in another dimension. */
    public void teleportToPlayer(ServerPlayer p) {
        BlockPos at = p.blockPosition();
        if (p.level() != level()) {
            bot.getNavigation().stop();
            bot.changeDimension(p.serverLevel(), new HopTeleporter(net.minecraft.world.phys.Vec3.atBottomCenterOf(at)));
            return;
        }
        if (!teleportNear(at)) bot.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
    }

    public boolean teleportNear(BlockPos t) {
        ServerLevel l = level();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean bestSupported = false;
        for (int dx = -3; dx <= 3; dx++) for (int dy = -2; dy <= 3; dy++) for (int dz = -3; dz <= 3; dz++) {
            BlockPos p = t.offset(dx, dy, dz);
            if (p.equals(t) || !empty(p) || !empty(p.above())) continue;
            boolean sup = !l.getBlockState(p.below()).getCollisionShape(l, p.below()).isEmpty();
            double d = p.distSqr(t) + (sup ? 0 : 6);
            if (d < bestD) { bestD = d; best = p; bestSupported = sup; }
        }
        if (best == null) return false;
        bot.getNavigation().stop();
        bot.teleportTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        bot.setDeltaMovement(Vec3.ZERO);
        bot.setNoGravity(!bestSupported); // hover if there's nothing to stand on (building tall things)
        return true;
    }

    private boolean empty(BlockPos p) {
        return level().getBlockState(p).getCollisionShape(level(), p).isEmpty();
    }

    private boolean supportedBelow() {
        BlockPos b = BlockPos.containing(bot.getX(), bot.getY() - 0.1, bot.getZ());
        return !level().getBlockState(b).getCollisionShape(level(), b).isEmpty();
    }

    /** If the bot is standing where a block is about to go, pop it on top. */
    public void moveOutOf(BlockPos pos) {
        if (bot.getBoundingBox().intersects(new AABB(pos))) {
            bot.teleportTo(bot.getX(), pos.getY() + 1.0, bot.getZ());
        }
    }
}
