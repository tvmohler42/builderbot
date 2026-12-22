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

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Owner", owner);
            t.putString("Dim", dim.location().toString());
            if (a != null) t.putLong("A", a.asLong());
            if (b != null) t.putLong("B", b.asLong());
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
            for (Tag x : t.getList("Cells", Tag.TAG_LONG)) j.cells.add(BlockPos.of(((LongTag) x).getAsLong()));
            for (Tag x : t.getList("Prisoners", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) x;
                UUID id = c.getUUID("Id");
                j.prisoners.put(id, c.getString("Name"));
                if (c.getInt("Cell") >= 0) j.cellOf.put(id, c.getInt("Cell"));
                List<net.minecraft.world.item.ItemStack> items = new ArrayList<>();
                for (Tag it : c.getList("Locker", Tag.TAG_COMPOUND)) items.add(net.minecraft.world.item.ItemStack.of((CompoundTag) it));
                if (!items.isEmpty()) j.locker.put(id, items);
            }
            return j;
        }
    }

    private final Map<UUID, Jail> jails = new HashMap<>();

    public static Jails get(MinecraftServer s) {
        return s.overworld().getDataStorage().computeIfAbsent(Jails::load, Jails::new, "builderbot_jails");
    }

    public static Jails load(CompoundTag tag) {
        Jails j = new Jails();
        for (Tag t : tag.getList("Jails", Tag.TAG_COMPOUND)) {
            try { Jail x = Jail.load((CompoundTag) t); j.jails.put(x.owner, x); } catch (Exception ignored) {}
        }
        return j;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        ListTag l = new ListTag();
        for (Jail j : jails.values()) l.add(j.save());
        tag.put("Jails", l);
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

    /** Every jail a player is a prisoner in (so they can release themselves). */
    public List<Jail> holding(UUID player) {
        return jails.values().stream().filter(j -> j.prisoners.containsKey(player)).toList();
    }
}
