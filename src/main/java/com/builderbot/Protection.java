package com.builderbot;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Protected areas ("security"): inside one, only the owner, the players they trust and server ops
 * can break, build, open things, or hurt animals and the owner. Explosions can't break blocks there.
 * Areas are full-height columns and are saved with the world (per dimension).
 */
@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID)
public final class Protection extends SavedData {

    public record Area(String name, BlockPos min, BlockPos max, UUID owner, String ownerName, Set<UUID> trusted) {
        public boolean contains(BlockPos p) {
            return p.getX() >= min.getX() && p.getX() <= max.getX() && p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
        }

        public boolean allows(UUID id) {
            return owner.equals(id) || trusted.contains(id);
        }
    }

    private final List<Area> areas = new ArrayList<>();

    public static Protection get(ServerLevel l) {
        return l.getDataStorage().computeIfAbsent(Protection::load, Protection::new, "builderbot_protection");
    }

    public List<Area> areas() { return areas; }

    public void add(Area a) {
        areas.add(a);
        setDirty();
    }

    public boolean remove(Area a) {
        boolean r = areas.remove(a);
        setDirty();
        return r;
    }

    @Nullable
    public Area at(BlockPos p) {
        for (Area a : areas) if (a.contains(p)) return a;
        return null;
    }

    /** Keep each area's trusted players in step with the owner's bot. */
    public static void syncTrust(MinecraftServer server, UUID owner, Set<UUID> trusted) {
        for (ServerLevel l : server.getAllLevels()) {
            Protection p = get(l);
            boolean changed = false;
            for (int i = 0; i < p.areas.size(); i++) {
                Area a = p.areas.get(i);
                if (a.owner().equals(owner)) {
                    p.areas.set(i, new Area(a.name(), a.min(), a.max(), a.owner(), a.ownerName(), new HashSet<>(trusted)));
                    changed = true;
                }
            }
            if (changed) p.setDirty();
        }
    }

    /** True if this player may NOT touch this spot. */
    public static boolean blocks(Level level, BlockPos pos, @Nullable Player p) {
        if (p == null || !(level instanceof ServerLevel sl) || p.hasPermissions(2)) return false;
        Area a = get(sl).at(pos);
        return a != null && !a.allows(p.getUUID());
    }

    /** Bots may only change things in areas their owner is allowed in. */
    public static boolean botMayEdit(ServerLevel l, BlockPos pos, BuilderBotEntity bot) {
        Area a = get(l).at(pos);
        if (a == null) return true;
        UUID o = bot.getOwner();
        return o != null && a.allows(o);
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Area a : areas) {
            CompoundTag e = new CompoundTag();
            e.putString("Name", a.name());
            e.putLong("Min", a.min().asLong());
            e.putLong("Max", a.max().asLong());
            e.putUUID("Owner", a.owner());
            e.putString("OwnerName", a.ownerName());
            ListTag t = new ListTag();
            for (UUID id : a.trusted()) {
                CompoundTag u = new CompoundTag();
                u.putUUID("U", id);
                t.add(u);
            }
            e.put("Trusted", t);
            list.add(e);
        }
        tag.put("Areas", list);
        return tag;
    }

    public static Protection load(CompoundTag tag) {
        Protection p = new Protection();
        ListTag list = tag.getList("Areas", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            Set<UUID> trusted = new HashSet<>();
            ListTag t = e.getList("Trusted", Tag.TAG_COMPOUND);
            for (int j = 0; j < t.size(); j++) trusted.add(t.getCompound(j).getUUID("U"));
            p.areas.add(new Area(e.getString("Name"), BlockPos.of(e.getLong("Min")), BlockPos.of(e.getLong("Max")),
                    e.getUUID("Owner"), e.getString("OwnerName"), trusted));
        }
        return p;
    }

    // ------------------------------------------------------------------ the rules

    private static final Map<UUID, Long> lastWarn = new HashMap<>();

    private static void warn(Player p, Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl)) return;
        Area a = get(sl).at(pos);
        long now = level.getGameTime();
        Long last = lastWarn.get(p.getUUID());
        if (a == null || (last != null && now - last < 40)) return;
        lastWarn.put(p.getUUID(), now);
        p.displayClientMessage(Component.literal("This area is protected by " + a.ownerName() + "'s Builder Bot.")
                .withStyle(ChatFormatting.RED), true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent e) {
        if (e.getLevel() instanceof Level l && blocks(l, e.getPos(), e.getPlayer())) {
            e.setCanceled(true);
            warn(e.getPlayer(), l, e.getPos());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (e.getEntity() instanceof Player p && e.getLevel() instanceof Level l && blocks(l, e.getPos(), p)) {
            e.setCanceled(true);
            warn(p, l, e.getPos());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock e) {
        if (blocks(e.getLevel(), e.getPos(), e.getEntity())) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.FAIL);
            warn(e.getEntity(), e.getLevel(), e.getPos());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseEntity(PlayerInteractEvent.EntityInteract e) {
        Entity t = e.getTarget();
        if (!(t instanceof Player) && blocks(e.getLevel(), t.blockPosition(), e.getEntity())) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.FAIL);
            warn(e.getEntity(), e.getLevel(), t.blockPosition());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent e) {
        Player attacker = e.getEntity();
        Entity t = e.getTarget();
        Level l = attacker.level();
        if (!(l instanceof ServerLevel sl) || attacker.hasPermissions(2)) return;
        Area a = get(sl).at(t.blockPosition());
        if (a == null || a.allows(attacker.getUUID())) return;
        // inside the area, outsiders can't hurt animals, item frames, the bot, or the owner and their friends
        if (!(t instanceof Player) || a.allows(t.getUUID())) {
            e.setCanceled(true);
            warn(attacker, l, t.blockPosition());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBucket(FillBucketEvent e) {
        if (e.getTarget() instanceof BlockHitResult bhr && blocks(e.getLevel(), bhr.getBlockPos(), e.getEntity())) {
            e.setCanceled(true);
            warn(e.getEntity(), e.getLevel(), bhr.getBlockPos());
        }
    }

    /** Creepers and TNT don't break blocks in protected areas. */
    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate e) {
        if (e.getLevel() instanceof ServerLevel sl) {
            Protection p = get(sl);
            if (!p.areas.isEmpty()) e.getAffectedBlocks().removeIf(pos -> p.at(pos) != null);
        }
    }

    // ------------------------------------------------------------------ alerts

    private static final Map<UUID, String> inside = new HashMap<>();

    /** Once a second: tell owners when someone they don't trust walks into their area. */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.getServer().getTickCount() % 20 != 0) return;
        Set<UUID> seen = new HashSet<>();
        for (ServerLevel l : e.getServer().getAllLevels()) {
            Protection p = get(l);
            if (p.areas.isEmpty()) continue;
            for (ServerPlayer pl : l.players()) {
                if (pl.hasPermissions(2) || pl.isSpectator()) continue;
                Area a = p.at(pl.blockPosition());
                if (a == null || a.allows(pl.getUUID())) continue;
                seen.add(pl.getUUID());
                String key = l.dimension().location() + "/" + a.name() + "/" + a.owner();
                if (key.equals(inside.get(pl.getUUID()))) continue;
                inside.put(pl.getUUID(), key);
                pl.displayClientMessage(Component.literal("You've entered " + a.ownerName() + "'s protected area.")
                        .withStyle(ChatFormatting.RED), true);
                ServerPlayer owner = e.getServer().getPlayerList().getPlayer(a.owner());
                if (owner != null) {
                    owner.sendSystemMessage(com.builderbot.brain.BotBrain.tagged("Security",
                            pl.getName().getString() + " just entered your protected area '" + a.name() + "' at "
                                    + pl.blockPosition().toShortString() + "."));
                }
            }
        }
        inside.keySet().retainAll(seen);
    }

    private Protection() {}
}
