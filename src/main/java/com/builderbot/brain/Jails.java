package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** One jail per player (for skits): the building's box, its cells, and who the prisoners are. */
public class Jails extends SavedData {
    public static final class Jail {
        public final UUID owner;
        public ResourceKey<Level> dim = Level.OVERWORLD;
        @Nullable public BlockPos a, b;
        public final List<BlockPos> cells = new ArrayList<>();
        public final LinkedHashMap<UUID, String> prisoners = new LinkedHashMap<>(); // players, by UUID -> name
        public final Map<UUID, Integer> cellOf = new HashMap<>();
        /** The evidence locker: what was taken off each prisoner, handed back on release. */
        public final Map<UUID, List<net.minecraft.world.item.ItemStack>> locker = new HashMap<>();
        /** Sentence end (epoch ms, 0 = until released), and what to restore on release. */
        public final Map<UUID, Long> releaseAt = new HashMap<>();
        public final Map<UUID, Boolean> wasOp = new HashMap<>();
        public final Map<UUID, String> prevMode = new HashMap<>();
        /** Prisoners an op locked up with /bot jail force: they can't let themselves out. */
        public final Set<UUID> forced = new HashSet<>();
        @Nullable public BlockPos exit;
        /** Areas inside the jail ("yard", "cafeteria", "solitary"...): name -> two corners (second may be unset yet). */
        public final LinkedHashMap<String, BlockPos[]> zones = new LinkedHashMap<>();
        /** What prisoners should be doing: lockdown (in cells), yard, dinner, free. */
        public String mode = "lockdown";
        /** Follow the Minecraft clock: yard by day, meals at noon and dusk, lockdown at night. */
        public boolean schedule = false;
        /** Solitary sentences (epoch ms end; Long.MAX_VALUE = until let out). */
        public final Map<UUID, Long> solitary = new HashMap<>();
        /** After the mode changes, prisoners have a minute to get where they should be (game time; not saved). */
        public long graceUntil = 0;
        public boolean closePending = false;
        /** Being let out by a guard right now (not saved): who -> when it started (game time). */
        public final Map<UUID, Long> escorts = new HashMap<>();

        Jail(UUID owner) { this.owner = owner; }

        public boolean ready() { return a != null && b != null; }

        public AABB box() {
            return new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                    Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
        }

        public boolean inside(Level l, net.minecraft.world.phys.Vec3 v) {
            return ready() && l.dimension().equals(dim) && box().inflate(0.3).contains(v);
        }

        /** The prisoner's own cell (or the middle of the jail if no cells are marked). */
        public BlockPos cellFor(UUID who) {
            if (cells.isEmpty()) { AABB x = box(); return BlockPos.containing(x.getCenter().x, x.minY, x.getCenter().z); }
            int i = cellOf.computeIfAbsent(who, k -> cellOf.size() % cells.size());
            return cells.get(Math.floorMod(i, cells.size()));
        }

        /** An area's box, if both corners are set. */
        @Nullable
        public AABB zone(String name) {
            BlockPos[] ab = zones.get(name);
            if (ab == null || ab[0] == null || ab[1] == null) return null;
            return new AABB(Math.min(ab[0].getX(), ab[1].getX()), Math.min(ab[0].getY(), ab[1].getY()) - 1, Math.min(ab[0].getZ(), ab[1].getZ()),
                    Math.max(ab[0].getX(), ab[1].getX()) + 1, Math.max(ab[0].getY(), ab[1].getY()) + 3, Math.max(ab[0].getZ(), ab[1].getZ()) + 1);
        }

        /** A spot to stand in an area (middle, on its floor). */
        @Nullable
        public BlockPos spotIn(String name) {
            BlockPos[] ab = zones.get(name);
            AABB z = zone(name);
            if (z == null) return null;
            return BlockPos.containing(z.getCenter().x, Math.min(ab[0].getY(), ab[1].getY()), z.getCenter().z);
        }

        public boolean inSolitary(UUID who) {
            Long t = solitary.get(who);
            return t != null && System.currentTimeMillis() < t;
        }

        /** Where this prisoner is meant to be right now, for the guards to bring them back to. */
        public BlockPos placeFor(UUID who) {
            if (inSolitary(who)) { BlockPos s = spotIn("solitary"); return s != null ? s : cellFor(who); }
            if (mode.equals("dinner")) { BlockPos s = spotIn("cafeteria"); if (s != null) return s; }
            if (mode.equals("yard")) { BlockPos s = spotIn("yard"); if (s != null) return s; }
            return cellFor(who);
        }

        private boolean nearCell(UUID who, net.minecraft.world.phys.Vec3 v) {
            BlockPos c = cellFor(who);
            double dx = v.x - (c.getX() + 0.5), dz = v.z - (c.getZ() + 0.5);
            return dx * dx + dz * dz <= 3.5 * 3.5 && Math.abs(v.y - c.getY()) <= 2.5;
        }

        /** Is this prisoner where they're allowed to be? (Outside the jail = escaping; inside but wrong place = out of bounds.) */
        public boolean allowed(UUID who, Level l, net.minecraft.world.phys.Vec3 v, long gameTime) {
            if (!inside(l, v)) return false;
            if (inSolitary(who)) { AABB s = zone("solitary"); return s != null ? s.contains(v) : nearCell(who, v); }
            if (gameTime < graceUntil || mode.equals("free")) return true;
            if (nearCell(who, v)) return true;
            if (mode.equals("dinner")) { AABB c = zone("cafeteria"); return c == null || c.contains(v); }
            if (mode.equals("yard")) { AABB y = zone("yard"); return y == null || y.contains(v); }
            return false; // lockdown: in your cell
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Owner", owner);
            t.putString("Dim", dim.location().toString());
            if (a != null) t.putLong("A", a.asLong());
            if (b != null) t.putLong("B", b.asLong());
            if (exit != null) t.putLong("Exit", exit.asLong());
            t.putString("Mode", mode);
            t.putBoolean("Schedule", schedule);
            CompoundTag zs = new CompoundTag();
            zones.forEach((n, ab) -> { long[] v = {ab[0] == null ? Long.MIN_VALUE : ab[0].asLong(), ab[1] == null ? Long.MIN_VALUE : ab[1].asLong()}; zs.putLongArray(n, v); });
            t.put("Zones", zs);
            ListTag c = new ListTag();
            for (BlockPos p : cells) c.add(LongTag.valueOf(p.asLong()));
            t.put("Cells", c);
            ListTag pr = new ListTag();
            prisoners.forEach((id, n) -> {
                CompoundTag x = new CompoundTag();
                x.putUUID("Id", id);
                x.putString("Name", n);
                x.putInt("Cell", cellOf.getOrDefault(id, -1));
                ListTag items = new ListTag();
                for (var st : locker.getOrDefault(id, List.of())) items.add(st.save(new CompoundTag()));
                x.put("Locker", items);
                x.putLong("ReleaseAt", releaseAt.getOrDefault(id, 0L));
                x.putBoolean("WasOp", wasOp.getOrDefault(id, false));
                x.putString("PrevMode", prevMode.getOrDefault(id, ""));
                x.putLong("Solitary", solitary.getOrDefault(id, 0L));
                x.putBoolean("Forced", forced.contains(id));
                pr.add(x);
            });
            t.put("Prisoners", pr);
            return t;
        }

        static Jail load(CompoundTag t) {
            Jail j = new Jail(t.getUUID("Owner"));
            j.dim = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(t.getString("Dim")));
            if (t.contains("A")) j.a = BlockPos.of(t.getLong("A"));
            if (t.contains("B")) j.b = BlockPos.of(t.getLong("B"));
            if (t.contains("Exit")) j.exit = BlockPos.of(t.getLong("Exit"));
            if (t.contains("Mode")) j.mode = t.getString("Mode");
            j.schedule = t.getBoolean("Schedule");
            CompoundTag zs = t.getCompound("Zones");
            for (String n : zs.getAllKeys()) {
                long[] v = zs.getLongArray(n);
                if (v.length == 2) j.zones.put(n, new BlockPos[]{v[0] == Long.MIN_VALUE ? null : BlockPos.of(v[0]), v[1] == Long.MIN_VALUE ? null : BlockPos.of(v[1])});
            }
            for (Tag x : t.getList("Cells", Tag.TAG_LONG)) j.cells.add(BlockPos.of(((LongTag) x).getAsLong()));
            for (Tag x : t.getList("Prisoners", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) x;
                UUID id = c.getUUID("Id");
                j.prisoners.put(id, c.getString("Name"));
                if (c.getInt("Cell") >= 0) j.cellOf.put(id, c.getInt("Cell"));
                List<net.minecraft.world.item.ItemStack> items = new ArrayList<>();
                for (Tag it : c.getList("Locker", Tag.TAG_COMPOUND)) items.add(net.minecraft.world.item.ItemStack.of((CompoundTag) it));
                if (!items.isEmpty()) j.locker.put(id, items);
                if (c.getLong("ReleaseAt") > 0) j.releaseAt.put(id, c.getLong("ReleaseAt"));
                if (c.getBoolean("WasOp")) j.wasOp.put(id, true);
                if (!c.getString("PrevMode").isEmpty()) j.prevMode.put(id, c.getString("PrevMode"));
                if (c.getLong("Solitary") > 0) j.solitary.put(id, c.getLong("Solitary"));
                if (c.getBoolean("Forced")) j.forced.add(id);
            }
            return j;
        }
    }

    private final Map<UUID, Jail> jails = new HashMap<>();

    public static Jails get(MinecraftServer s) {
        return s.overworld().getDataStorage().computeIfAbsent(Jails::load, Jails::new, "builderbot_jails");
    }

    /** Server rule set by an op: when on, prisoners can't walk out with "/bot jail release me". */
    public boolean strict;

    public static Jails load(CompoundTag tag) {
        Jails j = new Jails();
        j.strict = tag.getBoolean("Strict");
        for (Tag t : tag.getList("Jails", Tag.TAG_COMPOUND)) {
            try { Jail x = Jail.load((CompoundTag) t); j.jails.put(x.owner, x); } catch (Exception ignored) {}
        }
        return j;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        ListTag l = new ListTag();
        for (Jail j : jails.values()) l.add(j.save());
        tag.put("Jails", l);
        tag.putBoolean("Strict", strict);
        return tag;
    }

    public Jail of(UUID owner) { return jails.computeIfAbsent(owner, Jail::new); }
    @Nullable public Jail existing(UUID owner) { Jail j = jails.get(owner); return j != null && j.ready() ? j : null; }
    public void clear(UUID owner) { jails.remove(owner); setDirty(); }
    public void changed() { setDirty(); }

    /** On a cell search, only the food the cook brought may stay; everything else is contraband. */
    public static boolean contraband(net.minecraft.world.item.ItemStack s) {
        return !s.isEmpty() && !s.isEdible();
    }

    /** Lock-up: empty the whole inventory, armor and offhand too, into the evidence locker. */
    public List<net.minecraft.world.item.ItemStack> strip(Jail j, net.minecraft.server.level.ServerPlayer p) { return take(j, p, true); }

    /** Cell search: take anything that isn't food. */
    public List<net.minecraft.world.item.ItemStack> search(Jail j, net.minecraft.server.level.ServerPlayer p) { return take(j, p, false); }

    private List<net.minecraft.world.item.ItemStack> take(Jail j, net.minecraft.server.level.ServerPlayer p, boolean everything) {
        List<net.minecraft.world.item.ItemStack> took = new ArrayList<>();
        var inv = p.getInventory();
        for (var list : List.of(inv.items, inv.offhand, inv.armor))
            for (int i = 0; i < list.size(); i++) {
                var st = list.get(i);
                if (st.isEmpty() || (!everything && !contraband(st))) continue;
                took.add(st.copy());
                list.set(i, net.minecraft.world.item.ItemStack.EMPTY);
            }
        if (!took.isEmpty()) { j.locker.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).addAll(took); setDirty(); }
        p.containerMenu.broadcastChanges();
        return took;
    }

    /** Hand back everything in the locker. */
    public void giveBack(Jail j, UUID who, @Nullable net.minecraft.server.level.ServerPlayer p) {
        if (p == null) return; // stays in the locker until they're online
        var items = j.locker.remove(who);
        if (items == null) return;
        for (var st : items) if (!p.getInventory().add(st)) p.drop(st, false);
        p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6[Jail]§r Your things from the evidence locker are back in your inventory."));
        setDirty();
    }

    public static String summary(List<net.minecraft.world.item.ItemStack> took) {
        Map<String, Integer> n = new LinkedHashMap<>();
        for (var st : took) n.merge(st.getHoverName().getString(), st.getCount(), Integer::sum);
        StringBuilder sb = new StringBuilder();
        n.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : ", ").append(v).append(" ").append(k));
        return sb.toString();
    }

    // ---------------------------------------------------------------- lock-up and release

    /** "10m", "30s", "1h30m", "2 minutes", "90" (minutes) -> milliseconds; 0 = no time limit. */
    public static long parseTime(String s) {
        s = s.toLowerCase(Locale.ROOT).replace(" ", "");
        if (s.isEmpty()) return 0;
        if (s.matches("\\d+")) return Long.parseLong(s) * 60_000L;
        long total = 0;
        var m = java.util.regex.Pattern.compile("(\\d+)(h|hr|hrs|hours?|m|min|mins|minutes?|s|sec|secs|seconds?|d|days?)").matcher(s);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            char u = m.group(2).charAt(0);
            total += n * (u == 'd' ? 86_400_000L : u == 'h' ? 3_600_000L : u == 'm' ? 60_000L : 1_000L);
        }
        return total;
    }

    public static String timeLeft(long ms) {
        long sec = Math.max(0, ms / 1000);
        return sec >= 3600 ? String.format("%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60) : String.format("%d:%02d", sec / 60, sec % 60);
    }

    /** Lock a player up: cell, empty pockets, survival (op status is left alone). timeMs 0 = until released. */
    public List<net.minecraft.world.item.ItemStack> lockUp(Jail j, net.minecraft.server.level.ServerPlayer target, long timeMs) {
        var server = target.server;
        j.prisoners.put(target.getUUID(), target.getGameProfile().getName());
        if (timeMs > 0) j.releaseAt.put(target.getUUID(), System.currentTimeMillis() + timeMs); else j.releaseAt.remove(target.getUUID());
        if (!j.prevMode.containsKey(target.getUUID())) j.prevMode.put(target.getUUID(), target.gameMode.getGameModeForPlayer().getName());
        target.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos cell = j.cellFor(target.getUUID());
        target.teleportTo(server.getLevel(j.dim), cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5, target.getYRot(), target.getXRot());
        var took = strip(j, target);
        setDirty();
        return took;
    }

    /** Begin letting someone out: a guard walks over and opens the cell (or straight away if there's no guard). */
    public void startRelease(MinecraftServer server, Jail j, UUID who, boolean now) {
        if (!j.prisoners.containsKey(who)) return;
        var p = server.getPlayerList().getPlayer(who);
        if (p == null) return; // stays locked up until they're online
        if (!now && Roles.nearestGuard(server, j, p) != null) { j.escorts.putIfAbsent(who, server.overworld().getGameTime()); return; }
        finishRelease(server, j, who, true);
    }

    /** They're out: off the list, things back, op and game mode back. */
    public void finishRelease(MinecraftServer server, Jail j, UUID who, boolean toExit) {
        finishRelease(server, j, who, toExit, server.getPlayerList().getPlayer(who));
    }

    public void finishRelease(MinecraftServer server, Jail j, UUID who, boolean toExit, @Nullable net.minecraft.server.level.ServerPlayer p) {
        String name = j.prisoners.remove(who);
        j.forced.remove(who);
        j.cellOf.remove(who);
        j.releaseAt.remove(who);
        j.escorts.remove(who);
        j.solitary.remove(who);
        if (p != null) {
            giveBack(j, who, p);
            String mode = j.prevMode.remove(who);
            var gt = mode == null ? null : net.minecraft.world.level.GameType.byName(mode, null);
            if (gt != null) p.setGameMode(gt);
            j.wasOp.remove(who); // (op status is never changed by the jail)
            if (toExit && j.exit != null) p.teleportTo(server.getLevel(j.dim), j.exit.getX() + 0.5, j.exit.getY(), j.exit.getZ() + 0.5, p.getYRot(), p.getXRot());
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6[Jail]§r You're free! Your things" + (gt != null ? ", game mode" : "")
                    + (name != null ? "" : "") + " are back to normal."));
        }
        setDirty();
    }

    /** Change what prisoners should be doing: announce it, open or shut the cell doors, give them a minute to move. */
    public void setMode(MinecraftServer server, Jail j, String mode) {
        var lvl = server.getLevel(j.dim);
        if (lvl == null) return;
        j.mode = mode;
        j.graceUntil = lvl.getGameTime() + 1200;
        setDirty();
        String msg = switch (mode) {
            case "yard" -> "Yard time! Cell doors are open. Everybody outside.";
            case "dinner" -> "Chow time! Cell doors are open. Everybody to the cafeteria.";
            case "free" -> "Free time. You can go anywhere inside the walls.";
            default -> "LOCKDOWN! Back to your cells. You have one minute.";
        };
        if (!j.cells.isEmpty()) {
            if (mode.equals("lockdown")) j.closePending = true; // shut the doors when the minute is up
            else { j.closePending = false; Roles.setDoors(lvl, null, j.cells, true, false, 6); }
        }
        // the closest guard shouts it; everyone in and around the jail sees it
        var guard = lvl.getEntitiesOfClass(com.builderbot.BuilderBotEntity.class, j.box().inflate(48),
                b -> b.isAlive() && Objects.equals(b.getOwner(), j.owner) && ("guard".equals(b.getRole()) || "warden".equals(b.getRole()))).stream().findFirst().orElse(null);
        if (guard != null) Roles.speak(guard, msg);
        else for (var p : lvl.players()) if (j.box().inflate(48).contains(p.position()))
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6[Jail]§r " + msg));
        lvl.playSound(null, BlockPos.containing(j.box().getCenter()), net.minecraft.sounds.SoundEvents.BELL_BLOCK, net.minecraft.sounds.SoundSource.BLOCKS, 3, 1);
    }

    /** Send a prisoner to solitary (timeMs 0 = until let out). */
    public void toSolitary(Jail j, net.minecraft.server.level.ServerPlayer p, long timeMs) {
        j.solitary.put(p.getUUID(), timeMs > 0 ? System.currentTimeMillis() + timeMs : Long.MAX_VALUE);
        BlockPos s = j.placeFor(p.getUUID());
        p.teleportTo(p.server.getLevel(j.dim), s.getX() + 0.5, s.getY(), s.getZ() + 0.5, p.getYRot(), p.getXRot());
        setDirty();
    }

    /** Solitary over: back to their normal cell. */
    public void endSolitary(Jail j, UUID who, @Nullable net.minecraft.server.level.ServerPlayer p) {
        j.solitary.remove(who);
        if (p != null) {
            BlockPos c = j.placeFor(who);
            p.teleportTo(p.server.getLevel(j.dim), c.getX() + 0.5, c.getY(), c.getZ() + 0.5, p.getYRot(), p.getXRot());
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6[Jail]§r Solitary's over. Back with everyone else."));
        }
        setDirty();
    }

    /** The schedule: yard by day, lunch at noon, dinner at dusk, lockdown at night. */
    public static String scheduledMode(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        if (t >= 1000 && t < 5000) return "yard";
        if (t >= 5000 && t < 6500) return "dinner"; // lunch
        if (t >= 6500 && t < 11000) return "yard";
        if (t >= 11000 && t < 12500) return "dinner";
        return "lockdown";
    }

    /** Every jail a player is a prisoner in (so they can release themselves). */
    public Collection<Jail> all() { return jails.values(); }

    /** Whether a prisoner may leave with "/bot jail release me": not if strict jail is on, or an op forced them in. */
    public boolean canSelfRelease(UUID player) {
        if (strict) return false;
        for (Jail j : holding(player)) if (j.forced.contains(player)) return false;
        return true;
    }

    public List<Jail> holding(UUID player) {
        return jails.values().stream().filter(j -> j.prisoners.containsKey(player)).toList();
    }
}
