package com.builderbot.brain;

import com.builderbot.BuilderBotEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Roleplay roles for skits: judge, bailiff, lawyers, guards, prisoners... A role gives the bot a title, something to
 * hold, a post to stay at (sitting on a Create seat for desk jobs), and now-and-then lines everyone nearby hears.
 */
public final class Roles {
    public enum Role {
        // courtroom
        JUDGE("Judge", Items.WOODEN_AXE, true, "Order in the court!", "Objection overruled.", "Objection sustained.", "The court will now hear the case of {target}.", "Bailiff, keep the gallery quiet.", "I'll allow it. Carefully."),
        BAILIFF("Bailiff", Items.IRON_SWORD, false, "All rise!", "Quiet in the gallery.", "Please be seated.", "Hands where I can see them."),
        CLERK("Court Clerk", Items.WRITABLE_BOOK, true, "Case number 42, the people versus {target}.", "So noted for the record.", "Please state your name for the record."),
        REPORTER("Court Reporter", Items.WRITABLE_BOOK, true, "*types furiously*", "Could you repeat that, please?"),
        PROSECUTOR("Prosecutor", Items.BOOK, true, "Objection, Your Honor!", "The evidence against {target} is overwhelming.", "No further questions.", "Where were you on the night of the explosion?"),
        DEFENSE("Defense Lawyer", Items.BOOK, true, "Objection! Leading the witness!", "My client is innocent.", "Your Honor, may I approach the bench?", "{target} did nothing wrong."),
        LAWYER("Lawyer", Items.BOOK, true, "We'll see you in court, {target}.", "I bill by the hour, by the way.", "Sign here, here, and here.", "Don't say anything without me."),
        PLAINTIFF("Plaintiff", Items.PAPER, true, "*cough cough*", "I worked at the {target} refinery for years.", "*cough* Those oil fumes did this to me.", "I'm suing {target} for every block they've got!", "*wheeze* Sorry. Where was I?", "They never even gave us masks."),
        DEFENDANT("Defendant", Items.AIR, true, "I want my lawyer.", "I didn't do it!", "This is all a misunderstanding."),
        WITNESS("Witness", Items.AIR, true, "I saw the whole thing.", "I swear to tell the truth.", "It was dark, but I'm pretty sure."),
        JUROR("Juror", Items.AIR, true, "*whispers to the next juror*", "Hmm.", "*takes notes*"),
        AUDIENCE("Spectator", Items.AIR, true, "*gasps*", "*murmurs*", "Whoa."),
        // jail
        WARDEN("Warden", Items.TRIPWIRE_HOOK, false, "Lights out in ten minutes.", "Nobody escapes my jail.", "Cell block A, line up!"),
        GUARD("Guard", Items.IRON_SWORD, false, "Keep moving.", "Back in your cell.", "No funny business.", "Visiting hours are over."),
        PATROL("Perimeter Guard", Items.CROSSBOW, false, "Perimeter clear.", "All quiet out here.", "Checking the fence line."),
        DESK_OFFICER("Desk Officer", Items.PAPER, true, "Name? Crimes? Sign here.", "Empty your pockets.", "Next!"),
        PRISONER("Prisoner", Items.AIR, false, "I'm innocent, I tell you!", "*rattles the bars*", "How long have I been in here?", "Got any bread?"),
        COOK("Cook", Items.BOWL, false, "Soup's on.", "No seconds.", "It's beetroot soup again."),
        NURSE("Nurse", Items.GOLDEN_APPLE, false, "Say ahh.", "You'll live.", "Next patient, please."),
        VISITOR("Visitor", Items.AIR, true, "I brought you a cake.", "Stay strong in there."),
        // law office
        RECEPTIONIST("Receptionist", Items.PAPER, true, "Do you have an appointment?", "Please take a seat, the lawyer will be right with you.", "Law office, how can I help?"),
        PARALEGAL("Paralegal", Items.WRITABLE_BOOK, true, "I found the paperwork on {target}.", "*shuffles papers*", "The filing deadline is tomorrow!"),
        CLIENT("Client", Items.AIR, true, "How much is this going to cost?", "Can we sue {target}?", "I've been waiting for an hour.");

        public final String title;
        public final Item item;
        public final boolean seated;
        public final String[] lines;

        Role(String title, Item item, boolean seated, String... lines) {
            this.title = title; this.item = item; this.seated = seated; this.lines = lines;
        }

        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    private static final Map<String, Role> ALIASES = new HashMap<>();
    static {
        for (Role r : Role.values()) ALIASES.put(r.key(), r);
        String[][] a = {{"judge", "judge"}, {"bailiff", "bailiff"}, {"clerk", "clerk"}, {"court clerk", "clerk"}, {"stenographer", "reporter"},
                {"court reporter", "reporter"}, {"prosecution", "prosecutor"}, {"da", "prosecutor"}, {"defence", "defense"}, {"defense lawyer", "defense"},
                {"defence lawyer", "defense"}, {"attorney", "lawyer"}, {"suer", "plaintiff"}, {"accused", "defendant"}, {"jury", "juror"},
                {"spectator", "audience"}, {"gallery", "audience"}, {"officer", "guard"}, {"jail guard", "guard"}, {"cell guard", "guard"}, {"perimeter guard", "patrol"}, {"perimeter", "patrol"},
                {"patrol guard", "patrol"}, {"outside guard", "patrol"}, {"feeder", "cook"}, {"lunch lady", "cook"}, {"cop", "guard"}, {"police", "guard"},
                {"front desk", "desk_officer"}, {"desk officer", "desk_officer"}, {"desk", "desk_officer"}, {"inmate", "prisoner"},
                {"doctor", "nurse"}, {"chef", "cook"}, {"secretary", "receptionist"}, {"assistant", "paralegal"}};
        for (String[] x : a) ALIASES.put(x[0], Role.valueOf(x[1].toUpperCase(Locale.ROOT)));
    }

    @Nullable
    public static Role find(String s) {
        s = s.toLowerCase(Locale.ROOT).trim().replaceAll("^(a|an|the)\\s+", "");
        Role r = ALIASES.get(s);
        if (r == null) r = ALIASES.get(s.replace(' ', '_'));
        return r;
    }

    public static String list() {
        return "Courtroom: judge, bailiff, clerk, reporter, prosecutor, defense, plaintiff, defendant, witness, juror, audience. "
                + "Jail: warden, guard, desk officer, prisoner, cook, nurse, visitor. Law office: lawyer, receptionist, paralegal, client.";
    }

    /** Give the bot a role (null = back to normal). target = who the case is against, e.g. "Mace Industries". */
    public static void assign(BuilderBotEntity bot, @Nullable Role r, @Nullable String target) {
        bot.setRole(r == null ? "" : r.key(), target == null ? bot.getRoleTarget() : target);
        BotBrain b = bot.botBrain();
        if (r == null) {
            stand(bot);
            bot.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            return;
        }
        b.stop();
        bot.setPost(bot.blockPosition());
        bot.setItemSlot(EquipmentSlot.MAINHAND, r.item == Items.AIR ? ItemStack.EMPTY : new ItemStack(r.item));
    }

    @Nullable
    public static Role of(BuilderBotEntity bot) {
        String k = bot.getRole();
        if (k == null || k.isEmpty()) return null;
        try { return Role.valueOf(k.toUpperCase(Locale.ROOT)); } catch (Exception e) { return null; }
    }

    public static String title(BuilderBotEntity bot) {
        Role r = of(bot);
        return r == null ? "" : r.title;
    }

    /** A line everyone within 32 blocks hears: "[Judge] Sparky: Order in the court!" */
    public static void speak(BuilderBotEntity bot, String line) {
        if (!(bot.level() instanceof ServerLevel sl)) return;
        Role r = of(bot);
        String target = bot.getRoleTarget();
        line = line.replace("{target}", target == null || target.isBlank() ? "the defendant" : target);
        Component msg = Component.empty()
                .append(Component.literal(r == null ? "" : "[" + r.title + "] ").withStyle(ChatFormatting.GOLD))
                .append(Component.literal(bot.getName().getString() + ": ").withStyle(ChatFormatting.AQUA))
                .append(Component.literal(line).withStyle(line.startsWith("*") ? ChatFormatting.ITALIC : ChatFormatting.WHITE));
        for (ServerPlayer p : sl.players()) if (p.distanceToSqr(bot) < 32 * 32) p.sendSystemMessage(msg);
        bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND); // a little gesture while talking
    }

    // ---------------------------------------------------------------- staying in character

    /** Called every second for a bot with a role and no job. */
    public static void tick(BuilderBotEntity bot) {
        Role r = of(bot);
        if (r == null) return;
        // keep holding its prop
        if (r.item != Items.AIR && !bot.getMainHandItem().is(r.item)) bot.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(r.item));
        // look at whoever is closest and talking to it
        Player near = bot.level().getNearestPlayer(bot, 12);
        if (near != null) bot.getLookControl().setLookAt(near, 30, 30);
        // jail jobs
        Jails.Jail jail = bot.getOwner() == null || bot.level().getServer() == null ? null : Jails.get(bot.level().getServer()).existing(bot.getOwner());
        if (jail != null) {
            if ((r == Role.GUARD || r == Role.WARDEN) && letOut(bot, jail)) return;
            if ((r == Role.GUARD || r == Role.WARDEN) && catchEscapees(bot, jail)) return;
            if ((r == Role.GUARD || r == Role.WARDEN || r == Role.DESK_OFFICER) && searchPrisoners(bot, jail)) return;
            if (r == Role.PATROL && patrol(bot, jail)) return;
            if (r == Role.COOK && feedPrisoners(bot, jail)) return;
        }
        if (r == Role.PATROL && fightMobs(bot)) return;
        // desk jobs sit on the nearest Create seat; everyone else stays at their post
        if (!bot.isPassenger()) {
            BlockPos seat = r.seated ? nearestSeat(bot, 6) : null;
            BlockPos goal = seat != null ? seat : bot.getPost();
            if (goal != null && bot.blockPosition().distSqr(goal) > (seat != null ? 0.5 : 4)) {
                bot.getNavigation().moveTo(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5, 0.8);
                if (seat != null && bot.blockPosition().distSqr(seat) <= 4) sitDown(bot, seat);
            }
        }
        // now and then, a line in character
        if (!bot.isRoleQuiet() && r.lines.length > 0 && near != null && bot.getRandom().nextInt(75) == 0)
            speak(bot, r.lines[bot.getRandom().nextInt(r.lines.length)]);
    }

    @Nullable
    public static BlockPos nearestSeat(BuilderBotEntity bot, int radius) {
        BlockPos me = bot.blockPosition(), best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(me.offset(-radius, -2, -radius), me.offset(radius, 2, radius))) {
            if (!isSeat(bot.level().getBlockState(p))) continue;
            if (!bot.level().getEntitiesOfClass(net.minecraft.world.entity.Entity.class, new net.minecraft.world.phys.AABB(p).inflate(0.1),
                    e -> e.getType().toString().contains("seat") && !e.getPassengers().isEmpty()).isEmpty()) continue; // taken
            double d = p.distSqr(me);
            if (d < bestD) { bestD = d; best = p.immutable(); }
        }
        return best;
    }

    static boolean isSeat(BlockState s) {
        var key = BuiltInRegistries.BLOCK.getKey(s.getBlock());
        return key.getPath().endsWith("_seat") || key.getPath().equals("seat") || key.getPath().endsWith("_chair");
    }

    /** Sit on a Create seat (Create's own sitDown, found at runtime so the mod still works without Create). */
    public static boolean sitDown(BuilderBotEntity bot, BlockPos seat) {
        for (String cls : new String[]{"com.simibubi.create.content.contraptions.actors.seat.SeatBlock"}) {
            try {
                Class<?> c = Class.forName(cls);
                c.getMethod("sitDown", net.minecraft.world.level.Level.class, BlockPos.class, net.minecraft.world.entity.Entity.class)
                        .invoke(null, bot.level(), seat, bot);
                return bot.isPassenger();
            } catch (Throwable ignored) {}
        }
        return false;
    }

    public static void stand(BuilderBotEntity bot) {
        if (bot.isPassenger() && !(bot.getVehicle() instanceof Player)) bot.stopRiding();
    }

    // ---------------------------------------------------------------- jail

    /** Who's locked up: prisoner players who are online, plus this owner's prisoner bots. */
    static List<net.minecraft.world.entity.LivingEntity> prisoners(BuilderBotEntity bot, Jails.Jail jail) {
        List<net.minecraft.world.entity.LivingEntity> out = new ArrayList<>();
        var server = bot.level().getServer();
        for (UUID id : jail.prisoners.keySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && !p.isSpectator() && p.isAlive()) out.add(p);
        }
        for (var e : bot.level().getEntitiesOfClass(BuilderBotEntity.class, jail.box().inflate(96),
                x -> x != bot && x.isAlive() && "prisoner".equals(x.getRole()) && Objects.equals(x.getOwner(), bot.getOwner()))) out.add(e);
        return out;
    }

    private static final Map<UUID, Long> SHOUTED = new HashMap<>();

    /** A prisoner got out: run them down and put them back in their cell. */
    static boolean catchEscapees(BuilderBotEntity bot, Jails.Jail jail) {
        net.minecraft.world.entity.LivingEntity runner = null;
        double best = 96 * 96;
        long gt = bot.level().getGameTime();
        for (var p : prisoners(bot, jail)) {
            if (inPlace(jail, p, gt)) continue;
            if (p.level() != bot.level()) {
                if (shoutOnce(p.getUUID(), bot)) speak(bot, "Prisoner " + p.getName().getString() + " has escaped to another dimension! Sound the alarm!");
                continue;
            }
            double d = p.distanceToSqr(bot);
            if (d < best) { best = d; runner = p; }
        }
        if (runner == null) return false;
        stand(bot);
        if (shoutOnce(runner.getUUID(), bot)) speak(bot, jail.inside(runner.level(), runner.position())
                ? runner.getName().getString() + "! You're not supposed to be there. " + (jail.inSolitary(runner.getUUID()) ? "Back to solitary."
                    : jail.mode.equals("dinner") ? "It's chow time, cafeteria. Now." : jail.mode.equals("yard") ? "Yard time. Outside." : "Lockdown! Back to your cell.")
                : "Hey! " + runner.getName().getString() + " is escaping! Stop right there!");
        if (best > 2.5 * 2.5) {
            CHASE.put(bot.getUUID(), runner.getUUID()); // fly after them, every tick (chaseTick)
            return true;
        }
        capture(bot, jail, runner);
        return true;
    }

    /** Who each guard is chasing right now. */
    private static final Map<UUID, UUID> CHASE = new HashMap<>();

    /** Every tick while chasing: fly straight at the escapee (over walls and water), grab them when close. */
    public static boolean chaseTick(BuilderBotEntity bot) {
        UUID who = CHASE.get(bot.getUUID());
        if (who == null) return false;
        var server = bot.level().getServer();
        Jails.Jail jail = bot.getOwner() == null ? null : Jails.get(server).existing(bot.getOwner());
        net.minecraft.world.entity.LivingEntity runner = server.getPlayerList().getPlayer(who);
        if (runner == null && bot.level() instanceof ServerLevel sl && sl.getEntity(who) instanceof net.minecraft.world.entity.LivingEntity le) runner = le;
        boolean stillPrisoner = jail != null && runner != null && (jail.prisoners.containsKey(who) || (runner instanceof BuilderBotEntity rb && "prisoner".equals(rb.getRole())));
        if (!stillPrisoner || !runner.isAlive() || runner.level() != bot.level() || inPlace(jail, runner, bot.level().getGameTime()) || bot.distanceToSqr(runner) > 160 * 160) {
            CHASE.remove(bot.getUUID());
            bot.botBrain().land();
            return false;
        }
        if (bot.distanceToSqr(runner) <= 2.5 * 2.5) {
            CHASE.remove(bot.getUUID());
            bot.botBrain().land();
            capture(bot, jail, runner);
            return true;
        }
        int f = bot.botBrain().flyTowards(runner.position().add(0, 0.5, 0), 2.0);
        if (f == BotBrain.FLY_BLOCKED) bot.getNavigation().moveTo(runner, 1.35); // they ducked under a roof: run the last bit
        return true;
    }

    /** Grab an escapee and put them back in their cell. */
    /** Players follow the schedule (cell / yard / cafeteria / solitary); prisoner bots just mustn't leave the jail. */
    static boolean inPlace(Jails.Jail jail, net.minecraft.world.entity.LivingEntity p, long gameTime) {
        if (p instanceof BuilderBotEntity) return jail.inside(p.level(), p.position());
        return jail.allowed(p.getUUID(), p.level(), p.position(), gameTime);
    }

    static void capture(BuilderBotEntity bot, Jails.Jail jail, net.minecraft.world.entity.LivingEntity runner) {
        BlockPos cell = runner instanceof BuilderBotEntity pb && pb.getPost() != null && jail.inside(bot.level(), net.minecraft.world.phys.Vec3.atBottomCenterOf(pb.getPost()))
                ? pb.getPost() : jail.placeFor(runner.getUUID());
        String where = runner instanceof BuilderBotEntity || cell.equals(jail.cellFor(runner.getUUID())) ? "Back in your cell."
                : jail.inSolitary(runner.getUUID()) ? "Back to solitary." : jail.mode.equals("dinner") ? "Cafeteria. Eat." : "Out to the yard.";
        if (runner instanceof ServerPlayer sp) sp.teleportTo((net.minecraft.server.level.ServerLevel) bot.level(), cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5, sp.getYRot(), sp.getXRot());
        else runner.teleportTo(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
        speak(bot, (jail.inside(runner.level(), runner.position()) ? "Come on, " : "Nice try, ") + runner.getName().getString() + ". " + where);
        SHOUTED.remove(runner.getUUID());
    }

    /** The guard (of this jail's owner) closest to a prisoner, if any is loaded nearby. */
    @Nullable
    public static BuilderBotEntity nearestGuard(net.minecraft.server.MinecraftServer server, Jails.Jail jail, ServerPlayer p) {
        var lvl = server.getLevel(jail.dim);
        if (lvl == null || p.level() != lvl) return null;
        BuilderBotEntity best = null;
        for (var b : lvl.getEntitiesOfClass(BuilderBotEntity.class, jail.box().inflate(48),
                x -> x.isAlive() && Objects.equals(x.getOwner(), jail.owner) && ("guard".equals(x.getRole()) || "warden".equals(x.getRole()))))
            if (best == null || b.distanceToSqr(p) < best.distanceToSqr(p)) best = b;
        return best;
    }

    /** Sentence over (or released): walk to the cell, open it, tell them they're free. */
    static boolean letOut(BuilderBotEntity bot, Jails.Jail jail) {
        if (jail.escorts.isEmpty()) return false;
        var server = bot.level().getServer();
        for (UUID id : new ArrayList<>(jail.escorts.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || nearestGuard(server, jail, p) != bot) continue; // the closest guard handles it
            stand(bot);
            BlockPos cell = jail.cellFor(id);
            if (bot.blockPosition().distSqr(cell) > 2.5 * 2.5 && bot.distanceToSqr(p) > 3 * 3) {
                bot.getNavigation().moveTo(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5, 1.1);
                return true;
            }
            int opened = openCell(bot, cell, p.blockPosition());
            speak(bot, "Time's up, " + p.getName().getString() + ". " + (opened > 0 ? "Door's open, you're free to go." : "You're free to go."));
            Jails.get(server).finishRelease(server, jail, id, opened == 0); // no door to open: walk them to the exit
            return true;
        }
        return false;
    }

    /** Doors to shut again later: where, and when (game time). */
    public static final List<Object[]> TO_CLOSE = new ArrayList<>();

    /** Open the doors, trapdoors and gates around a cell. Returns how many. */
    static int openCell(BuilderBotEntity bot, BlockPos cell, BlockPos prisoner) { return openDoors(bot.level(), bot, List.of(cell, prisoner), true); }

    /** Open (or close) the doors, trapdoors and gates around some spots. autoClose = shut them again in 15 s. */
    public static int openDoors(net.minecraft.world.level.Level lvl, @Nullable net.minecraft.world.entity.Entity who, List<BlockPos> spots, boolean autoClose) {
        return setDoors(lvl, who, spots, true, autoClose);
    }

    public static int setDoors(net.minecraft.world.level.Level lvl, @Nullable net.minecraft.world.entity.Entity who, List<BlockPos> spots, boolean open, boolean autoClose) {
        return setDoors(lvl, who, spots, open, autoClose, 3);
    }

    public static int setDoors(net.minecraft.world.level.Level lvl, @Nullable net.minecraft.world.entity.Entity who, List<BlockPos> spots, boolean open, boolean autoClose, int r) {
        int n = 0;
        var done = new HashSet<BlockPos>();
        for (BlockPos centre : spots)
            for (BlockPos q : BlockPos.betweenClosed(centre.offset(-r, -1, -r), centre.offset(r, 2, r))) {
                if (q.distManhattan(centre) > r + 2) continue;
                BlockState st = lvl.getBlockState(q);
                if (!st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN) || done.contains(q)) continue;
                if (st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN) == open) continue;
                BlockPos at = q.immutable();
                if (st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock door) {
                    if (st.getValue(net.minecraft.world.level.block.DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) continue;
                    door.setOpen(who, lvl, st, at, open);
                } else {
                    lvl.setBlock(at, st.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, open), 10);
                    lvl.playSound(null, at, open ? net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_OPEN : net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_CLOSE, net.minecraft.sounds.SoundSource.BLOCKS, 1, 1);
                }
                done.add(at);
                if (open && autoClose) TO_CLOSE.add(new Object[]{lvl.dimension(), at, lvl.getGameTime() + 300});
                n++;
            }
        return n;
    }

    /** Shut cell doors that were opened 15 seconds ago. */
    public static void closeDoors(net.minecraft.server.MinecraftServer server) {
        if (TO_CLOSE.isEmpty()) return;
        var it = TO_CLOSE.iterator();
        while (it.hasNext()) {
            Object[] d = it.next();
            var lvl = server.getLevel((net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>) d[0]);
            if (lvl == null) { it.remove(); continue; }
            if (lvl.getGameTime() < (long) d[2]) continue;
            it.remove();
            BlockPos at = (BlockPos) d[1];
            BlockState st = lvl.getBlockState(at);
            if (!st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)) continue;
            if (st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock door) door.setOpen(null, lvl, st, at, false);
            else lvl.setBlock(at, st.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, false), 10);
        }
    }

    private static final Map<UUID, Long> SEARCHED = new HashMap<>();

    /** Every 30 seconds, check each prisoner in the jail for things to escape with, and confiscate them. */
    static boolean searchPrisoners(BuilderBotEntity bot, Jails.Jail jail) {
        long now = bot.level().getGameTime();
        var jails = Jails.get(bot.level().getServer());
        for (var e : prisoners(bot, jail)) {
            if (!(e instanceof ServerPlayer p) || p.level() != bot.level() || !jail.inside(p.level(), p.position())) continue;
            if (now - SEARCHED.getOrDefault(p.getUUID(), -99999L) < 600) continue;
            boolean dirty = false;
            for (var list : List.of(p.getInventory().items, p.getInventory().offhand, p.getInventory().armor))
                for (var st : list) if (Jails.contraband(st)) { dirty = true; break; }
            if (!dirty) { SEARCHED.put(p.getUUID(), now); continue; }
            if (bot.distanceToSqr(p) > 3.5 * 3.5) { stand(bot); bot.getNavigation().moveTo(p, 1.1); return true; } // through the bars is close enough
            SEARCHED.put(p.getUUID(), now);
            var took = jails.search(jail, p);
            speak(bot, "Cell search! Confiscated from " + p.getName().getString() + ": " + Jails.summary(took) + ".");
            return true;
        }
        return false;
    }

    private static boolean shoutOnce(UUID who, BuilderBotEntity bot) {
        long now = bot.level().getGameTime();
        Long last = SHOUTED.get(who);
        if (last != null && now - last < 600) return false;
        SHOUTED.put(who, now);
        return true;
    }

    private static final Map<UUID, Integer> LAP = new HashMap<>();

    /** Walk laps around the outside of the jail, fighting off mobs. */
    static boolean patrol(BuilderBotEntity bot, Jails.Jail jail) {
        stand(bot);
        if (fightMobs(bot)) return true;
        net.minecraft.world.phys.AABB x = jail.box().inflate(3, 0, 3);
        int[][] c = {{(int) x.minX, (int) x.minZ}, {(int) x.maxX, (int) x.minZ}, {(int) x.maxX, (int) x.maxZ}, {(int) x.minX, (int) x.maxZ}};
        int i = LAP.getOrDefault(bot.getUUID(), nearestCorner(bot, c));
        int y = bot.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c[i][0], c[i][1]);
        BlockPos goal = new BlockPos(c[i][0], y, c[i][1]);
        double hx = bot.getX() - (goal.getX() + 0.5), hz = bot.getZ() - (goal.getZ() + 0.5);
        if (hx * hx + hz * hz < 3 * 3 || (bot.getNavigation().isDone() && bot.getRandom().nextInt(3) == 0)) i = (i + 1) % 4; // corner reached (or can't get closer): next one
        LAP.put(bot.getUUID(), i);
        bot.getNavigation().moveTo(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5, 0.9);
        if (!bot.isRoleQuiet() && bot.getRandom().nextInt(150) == 0) speak(bot, Role.PATROL.lines[bot.getRandom().nextInt(Role.PATROL.lines.length)]);
        return true;
    }

    private static int nearestCorner(BuilderBotEntity bot, int[][] c) {
        int best = 0; double bd = Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) { double d = Math.pow(bot.getX() - c[i][0], 2) + Math.pow(bot.getZ() - c[i][1], 2); if (d < bd) { bd = d; best = i; } }
        return best;
    }

    /** Attack hostile mobs nearby. */
    static boolean fightMobs(BuilderBotEntity bot) {
        var mob = bot.level().getNearestEntity(net.minecraft.world.entity.monster.Monster.class,
                net.minecraft.world.entity.ai.targeting.TargetingConditions.forCombat().range(12), bot, bot.getX(), bot.getY(), bot.getZ(),
                bot.getBoundingBox().inflate(12, 4, 12));
        if (mob == null) return false;
        stand(bot);
        if (bot.distanceToSqr(mob) > 2.8 * 2.8) bot.getNavigation().moveTo(mob, 1.2);
        else { bot.getLookControl().setLookAt(mob); bot.swing(net.minecraft.world.InteractionHand.MAIN_HAND); bot.doHurtTarget(mob); }
        return true;
    }

    private static final Map<UUID, Long> FED = new HashMap<>();

    /** Bring food to hungry prisoners in their cells. */
    static boolean feedPrisoners(BuilderBotEntity bot, Jails.Jail jail) {
        ServerPlayer hungry = null;
        long now = bot.level().getGameTime();
        for (var p : prisoners(bot, jail)) {
            if (!(p instanceof ServerPlayer sp) || sp.level() != bot.level()) continue;
            if (sp.getFoodData().getFoodLevel() >= 16 || now - FED.getOrDefault(sp.getUUID(), -99999L) < 1200) continue;
            if (hungry == null || sp.getFoodData().getFoodLevel() < hungry.getFoodData().getFoodLevel()) hungry = sp;
        }
        if (hungry == null) return false;
        stand(bot);
        int slot = foodSlot(bot);
        if (slot < 0) {
            if (now - FED.getOrDefault(bot.getUUID(), -99999L) > 2400) {
                FED.put(bot.getUUID(), now);
                speak(bot, "I'm out of food for the prisoners. Fetching some.");
                bot.botBrain().start(new FetchTask(Items.BREAD, 16, false).noAi(), bot.getOwner());
            }
            return true;
        }
        if (bot.distanceToSqr(hungry) > 3.5 * 3.5) { bot.getNavigation().moveTo(hungry, 1.0); return true; }
        ItemStack food = bot.botBrain().inv().getItem(slot).split(Math.min(3, bot.botBrain().inv().getItem(slot).getCount()));
        String what = food.getHoverName().getString();
        if (!hungry.getInventory().add(food)) hungry.drop(food, false);
        FED.put(hungry.getUUID(), now);
        speak(bot, "Chow time, " + hungry.getName().getString() + ". Here's some " + what + ".");
        return true;
    }

    private static int foodSlot(BuilderBotEntity bot) {
        var inv = bot.botBrain().inv();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEdible() && !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE) && !s.is(Items.POISONOUS_POTATO) && !s.is(Items.PUFFERFISH)) return i;
        }
        return -1;
    }
}
