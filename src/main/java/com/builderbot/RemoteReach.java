package com.builderbot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Remotes work from any distance: remembers where every bot last was (saved with the world), and when a command
 * names a bot whose chunks aren't loaded, loads them for a moment, waits for the bot to appear, then runs it.
 */
@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID)
public final class RemoteReach extends SavedData {
    public record Spot(ResourceKey<Level> dim, BlockPos pos, @Nullable UUID owner, String name) {}
    private final Map<UUID, Spot> spots = new HashMap<>();

    public static RemoteReach get(MinecraftServer s) {
        return s.overworld().getDataStorage().computeIfAbsent(RemoteReach::load, RemoteReach::new, "builderbot_whereabouts");
    }

    static RemoteReach load(CompoundTag tag) {
        RemoteReach r = new RemoteReach();
        for (Tag t : tag.getList("Bots", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            try {
                r.spots.put(c.getUUID("Id"), new Spot(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(c.getString("Dim"))),
                        BlockPos.of(c.getLong("Pos")), c.hasUUID("Owner") ? c.getUUID("Owner") : null, c.getString("Name")));
            } catch (Exception ignored) {}
        }
        return r;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag l = new ListTag();
        spots.forEach((id, s) -> {
            CompoundTag c = new CompoundTag();
            c.putUUID("Id", id);
            c.putString("Dim", s.dim().location().toString());
            c.putLong("Pos", s.pos().asLong());
            if (s.owner() != null) c.putUUID("Owner", s.owner());
            c.putString("Name", s.name());
            l.add(c);
        });
        tag.put("Bots", l);
        return tag;
    }

    /** Called by each bot every few seconds. */
    public static void note(BuilderBotEntity b) {
        if (!(b.level() instanceof ServerLevel sl)) return;
        RemoteReach r = get(sl.getServer());
        Spot old = r.spots.get(b.getUUID());
        Spot now = new Spot(sl.dimension(), b.blockPosition(), b.getOwner(), b.getName().getString());
        if (old == null || !old.dim().equals(now.dim()) || old.pos().distSqr(now.pos()) > 64 || !Objects.equals(old.owner(), now.owner())) {
            r.spots.put(b.getUUID(), now);
            r.setDirty();
        }
    }

    public static void forget(MinecraftServer s, UUID id) {
        RemoteReach r = get(s);
        if (r.spots.remove(id) != null) r.setDirty();
    }

    @Nullable public static Spot spot(MinecraftServer s, UUID id) { return get(s).spots.get(id); }

    /** The bots a player owns, wherever they are (loaded or not). */
    public static List<UUID> ownedBy(MinecraftServer s, UUID owner) {
        List<UUID> out = new ArrayList<>();
        get(s).spots.forEach((id, sp) -> { if (owner.equals(sp.owner())) out.add(id); });
        return out;
    }

    // ---------------------------------------------------------------- waking far bots

    private record Pending(UUID player, UUID bot, String command, long until) {}
    private static final List<Pending> PENDING = new ArrayList<>();

    /**
     * The bot isn't loaded: load its chunks and run the command once it shows up. Returns false if we don't know
     * where it is.
     */
    public static boolean wake(ServerPlayer p, UUID bot, String command) {
        Spot sp = spot(p.server, bot);
        if (sp == null) return false;
        ServerLevel l = p.server.getLevel(sp.dim());
        if (l == null) return false;
        l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(sp.pos()), 2, sp.pos());
        PENDING.add(new Pending(p.getUUID(), bot, command, p.server.getTickCount() + 200));
        p.sendSystemMessage(net.minecraft.network.chat.Component.literal("[" + sp.name() + "] Signal received, I'm " + describe(p, sp) + ". On my way!"));
        return true;
    }

    private static String describe(ServerPlayer p, Spot sp) {
        if (!sp.dim().equals(p.level().dimension())) return "in " + sp.dim().location().getPath().replace('_', ' ');
        return (int) Math.sqrt(p.blockPosition().distSqr(sp.pos())) + " blocks away";
    }

    /** Remember the text of each /bot command, so a far bot can be woken up and given that same command. */
    @SubscribeEvent
    public static void onCommand(net.minecraftforge.event.CommandEvent e) {
        String in = e.getParseResults().getReader().getString().trim();
        if (in.startsWith("/")) in = in.substring(1);
        BotCommands.PENDING_COMMAND.set(in.startsWith("bot ") ? in.substring(4).trim() : null);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || PENDING.isEmpty()) return;
        MinecraftServer s = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (s == null) return;
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending pd = it.next();
            ServerPlayer p = s.getPlayerList().getPlayer(pd.player());
            BuilderBotEntity b = null;
            for (ServerLevel l : s.getAllLevels()) if (l.getEntity(pd.bot()) instanceof BuilderBotEntity x && x.isAlive()) b = x;
            if (p == null) { it.remove(); continue; }
            if (b != null) {
                it.remove();
                UUID prev = BotCommands.REMOTE_TARGET.get();
                BotCommands.REMOTE_TARGET.set(b.getUUID());
                try { s.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "bot " + pd.command()); }
                finally { BotCommands.REMOTE_TARGET.set(prev); }
            } else if (s.getTickCount() > pd.until()) {
                it.remove();
                Spot sp = spot(s, pd.bot());
                p.sendSystemMessage(net.minecraft.network.chat.Component.literal("I couldn't reach " + (sp == null ? "that bot" : sp.name())
                        + ". It may have been picked up or removed. Last seen at " + (sp == null ? "?" : sp.pos().toShortString()) + "."));
                forget(s, pd.bot());
            }
        }
    }
}
