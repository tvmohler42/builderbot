package com.builderbot.brain;

import com.builderbot.BuilderBotEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Named crews ("Construction", "Security"...): a leader and members, per owner. Saved in its own world file
 * (data/builderbot_crews.dat), keyed by bot UUID, so nothing in the bots' own saved data changes.
 */
public class Crews extends SavedData {
    public static final class Crew {
        public final String name;
        public final UUID owner;
        @Nullable public UUID leader;
        public final LinkedHashSet<UUID> members = new LinkedHashSet<>();
        public final Map<UUID, String> names = new HashMap<>(); // last known bot names, for status when unloaded

        Crew(String name, UUID owner) { this.name = name; this.owner = owner; }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Name", name);
            t.putUUID("Owner", owner);
            if (leader != null) t.putUUID("Leader", leader);
            ListTag l = new ListTag();
            for (UUID u : members) {
                CompoundTag m = new CompoundTag();
                m.putUUID("Id", u);
                m.putString("Name", names.getOrDefault(u, "?"));
                l.add(m);
            }
            t.put("Members", l);
            return t;
        }

        static Crew load(CompoundTag t) {
            Crew c = new Crew(t.getString("Name"), t.getUUID("Owner"));
            if (t.hasUUID("Leader")) c.leader = t.getUUID("Leader");
            for (Tag x : t.getList("Members", Tag.TAG_COMPOUND)) {
                CompoundTag m = (CompoundTag) x;
                UUID u = m.getUUID("Id");
                c.members.add(u);
                c.names.put(u, m.getString("Name"));
            }
            return c;
        }
    }

    private final List<Crew> crews = new ArrayList<>();

    public static Crews get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Crews::load, Crews::new, "builderbot_crews");
    }

    public static Crews load(CompoundTag tag) {
        Crews c = new Crews();
        for (Tag t : tag.getList("Crews", Tag.TAG_COMPOUND)) {
            try { c.crews.add(Crew.load((CompoundTag) t)); } catch (Exception ignored) {}
        }
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag l = new ListTag();
        for (Crew c : crews) l.add(c.save());
        tag.put("Crews", l);
        return tag;
    }

    @Nullable
    public Crew find(UUID owner, String name) {
        for (Crew c : crews) if (c.owner.equals(owner) && c.name.equalsIgnoreCase(name)) return c;
        return null;
    }

    public List<Crew> of(UUID owner) {
        return crews.stream().filter(c -> c.owner.equals(owner)).toList();
    }

    /** The crew this bot belongs to (a bot is in at most one crew). */
    @Nullable
    public Crew crewOf(UUID bot) {
        for (Crew c : crews) if (c.members.contains(bot)) return c;
        return null;
    }

    public Crew create(UUID owner, String name) {
        Crew c = find(owner, name);
        if (c != null) return c;
        c = new Crew(name, owner);
        crews.add(c);
        setDirty();
        return c;
    }

    public boolean disband(UUID owner, String name) {
        boolean r = crews.removeIf(c -> c.owner.equals(owner) && c.name.equalsIgnoreCase(name));
        if (r) setDirty();
        return r;
    }

    /** Add a bot (taking it out of any other crew). The first member becomes leader. */
    public void add(Crew c, BuilderBotEntity bot) {
        for (Crew o : crews) if (o != c && o.members.remove(bot.getUUID()) && bot.getUUID().equals(o.leader)) o.leader = o.members.stream().findFirst().orElse(null);
        c.members.add(bot.getUUID());
        c.names.put(bot.getUUID(), bot.getName().getString());
        if (c.leader == null) c.leader = bot.getUUID();
        setDirty();
    }

    public boolean remove(Crew c, UUID bot) {
        boolean r = c.members.remove(bot);
        if (bot.equals(c.leader)) c.leader = c.members.stream().findFirst().orElse(null);
        if (r) setDirty();
        return r;
    }

    public void setLeader(Crew c, BuilderBotEntity bot) {
        if (!c.members.contains(bot.getUUID())) add(c, bot);
        c.leader = bot.getUUID();
        setDirty();
    }

    public void touch() { setDirty(); }

    /** A loaded, living bot by UUID, in any dimension. */
    @Nullable
    public static BuilderBotEntity bot(MinecraftServer server, UUID id) {
        for (ServerLevel l : server.getAllLevels()) {
            Entity e = l.getEntity(id);
            if (e instanceof BuilderBotEntity b && b.isAlive()) return b;
        }
        return null;
    }

    /** The members that are loaded and alive right now (leader first). */
    public static List<BuilderBotEntity> loaded(MinecraftServer server, Crew c) {
        List<BuilderBotEntity> out = new ArrayList<>();
        if (c.leader != null) { var l = bot(server, c.leader); if (l != null) out.add(l); }
        for (UUID u : c.members) {
            if (u.equals(c.leader)) continue;
            var b = bot(server, u);
            if (b != null) out.add(b);
        }
        return out;
    }
}
