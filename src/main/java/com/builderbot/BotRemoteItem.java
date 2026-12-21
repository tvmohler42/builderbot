package com.builderbot;

import com.builderbot.brain.Storage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** The bot's phone: right-click to open it. Sneak-right-click a bot to link it to that bot. */
public class BotRemoteItem extends Item {

    public BotRemoteItem(Properties props) {
        super(props.stacksTo(1));
    }

    /** Link a bot to this remote (adds it to the remote's group) and make it the one in charge of one-at-a-time mode. */
    public static void link(ItemStack remote, BuilderBotEntity bot) {
        CompoundTag tag = remote.getOrCreateTag();
        tag.putUUID("Bot", bot.getUUID());
        tag.putString("BotName", bot.getName().getString());
        net.minecraft.nbt.ListTag list = rawList(remote);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            if (e.getUUID("Id").equals(bot.getUUID())) { e.putString("Name", bot.getName().getString()); found = true; }
        }
        if (!found) {
            CompoundTag e = new CompoundTag();
            e.putUUID("Id", bot.getUUID());
            e.putString("Name", bot.getName().getString());
            list.add(e);
        }
        tag.put("Bots", list);
    }

    private static net.minecraft.nbt.ListTag rawList(ItemStack remote) {
        CompoundTag tag = remote.getOrCreateTag();
        net.minecraft.nbt.ListTag list = tag.getList("Bots", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (list.isEmpty() && tag.hasUUID("Bot")) { // remotes from before groups
            CompoundTag e = new CompoundTag();
            e.putUUID("Id", tag.getUUID("Bot"));
            e.putString("Name", tag.getString("BotName"));
            list.add(e);
        }
        return list;
    }

    /** Every bot linked to this remote, in the order they were linked (id -> name). */
    public static java.util.LinkedHashMap<UUID, String> bots(ItemStack remote) {
        java.util.LinkedHashMap<UUID, String> out = new java.util.LinkedHashMap<>();
        if (remote.getTag() == null) return out;
        net.minecraft.nbt.ListTag list = rawList(remote);
        for (int i = 0; i < list.size(); i++) out.put(list.getCompound(i).getUUID("Id"), list.getCompound(i).getString("Name"));
        return out;
    }

    public static boolean isAll(ItemStack remote) {
        return remote.getTag() != null && remote.getTag().getBoolean("All") && bots(remote).size() > 1;
    }

    public static void setAll(ItemStack remote, boolean all) { remote.getOrCreateTag().putBoolean("All", all); }

    public static void setActive(ItemStack remote, UUID id) {
        String n = bots(remote).get(id);
        if (n == null) return;
        remote.getOrCreateTag().putUUID("Bot", id);
        remote.getOrCreateTag().putString("BotName", n);
    }

    /** Unlink a bot. Returns false if it wasn't linked. */
    public static boolean unlink(ItemStack remote, UUID id) {
        net.minecraft.nbt.ListTag list = rawList(remote);
        boolean removed = list.removeIf(t -> ((CompoundTag) t).getUUID("Id").equals(id));
        CompoundTag tag = remote.getOrCreateTag();
        tag.put("Bots", list);
        if (id.equals(linked(remote))) {
            tag.remove("Bot");
            tag.remove("BotName");
            if (!list.isEmpty()) { tag.putUUID("Bot", list.getCompound(0).getUUID("Id")); tag.putString("BotName", list.getCompound(0).getString("Name")); }
        }
        return removed;
    }

    /** The remote a player is using: one in their hands that controls this bot (or any remote in hand). */
    public static ItemStack findRemote(Player p, @Nullable UUID hint) {
        ItemStack fallback = ItemStack.EMPTY;
        for (ItemStack s : new ItemStack[]{p.getMainHandItem(), p.getOffhandItem()}) {
            if (!(s.getItem() instanceof BotRemoteItem)) continue;
            if (hint == null || hint.equals(linked(s)) || bots(s).containsKey(hint)) return s;
            if (fallback.isEmpty()) fallback = s;
        }
        if (hint != null) for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.getItem() instanceof BotRemoteItem && (hint.equals(linked(s)) || bots(s).containsKey(hint))) return s;
        }
        return fallback;
    }

    /** What the remote is set to, for its screen and tooltip. */
    public static String modeText(ItemStack remote) {
        java.util.Map<UUID, String> b = bots(remote);
        if (b.isEmpty()) return "Not linked";
        if (isAll(remote)) return "All bots (" + b.size() + ")";
        String n = remote.getTag().getString("BotName");
        return b.size() > 1 ? "Only " + n + " (1 of " + b.size() + ")" : n;
    }

    @Nullable
    public static UUID linked(ItemStack remote) {
        CompoundTag tag = remote.getTag();
        return tag != null && tag.hasUUID("Bot") ? tag.getUUID("Bot") : null;
    }

    @Nullable
    public static BlockPos corner(ItemStack remote) {
        CompoundTag tag = remote.getTag();
        return tag != null && tag.contains("Corner1") ? BlockPos.of(tag.getLong("Corner1")) : null;
    }

    /** Sneak + right-click a block (close up): first corner, then the opposite corner, of a storage area. */
    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null || !player.isShiftKeyDown()) return InteractionResult.PASS;
        if (ctx.getLevel().isClientSide) return InteractionResult.SUCCESS;
        corner(ctx.getLevel(), player, ctx.getItemInHand(), ctx.getClickedPos());
        return InteractionResult.CONSUME;
    }

    /** How far away you can click a corner (look at a block and sneak + right-click). */
    public static final double REACH = 160.0;

    /** Sneak + right-click while looking at a far-away block sets a corner there; at the sky, cancels. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                net.minecraft.world.phys.HitResult hit = player.pick(REACH, 0.0F, false);
                if (hit instanceof net.minecraft.world.phys.BlockHitResult bhr && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                    corner(level, player, stack, bhr.getBlockPos());
                } else if (corner(stack) != null) {
                    stack.getTag().remove("Corner1");
                    player.sendSystemMessage(Component.literal("[Remote] Area selection cancelled.").withStyle(ChatFormatting.AQUA));
                }
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (level.isClientSide) {
            UUID target = linked(stack);
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.builderbot.client.ClientAccess.openRemote(target));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Nullable
    public static String lastZone(ItemStack remote) {
        CompoundTag tag = remote.getTag();
        return tag != null && tag.contains("LastZone") ? tag.getString("LastZone") : null;
    }

    private static void corner(Level level, Player player, ItemStack stack, BlockPos clicked) {
        BlockPos first = corner(stack);
        if (first == null) {
            stack.getOrCreateTag().putLong("Corner1", clicked.asLong());
            player.sendSystemMessage(Component.literal("[Remote] Corner 1 set at " + clicked.toShortString()
                    + ". Now look at the opposite corner (as far away as you like) and sneak + right-click. Sneak + right-click the sky to cancel.")
                    .withStyle(ChatFormatting.AQUA));
            return;
        }
        stack.getTag().remove("Corner1");
        UUID id = linked(stack);
        BuilderBotEntity bot = null;
        if (id != null && level.getServer() != null) {
            for (ServerLevel l : level.getServer().getAllLevels()) if (l.getEntity(id) instanceof BuilderBotEntity b) bot = b;
        }
        if (bot == null || !bot.canControl(player)) {
            player.sendSystemMessage(Component.literal("[Remote] Your bot isn't loaded right now, so I couldn't save the area.").withStyle(ChatFormatting.RED));
            return;
        }
        int num = bot.getZones().size() + 1;
        while (true) { final String cand = "area" + num; if (bot.getZones().stream().noneMatch(x -> x.name().equals(cand))) break; num++; }
        Storage.Zone z = Storage.Zone.of("area" + num, first, clicked);
        // flat selections (both corners on the floor) get some height, so chests stacked on the floor count
        if (z.max().getY() - z.min().getY() < 3) z = new Storage.Zone(z.name(), z.min(), new BlockPos(z.max().getX(), z.min().getY() + 3, z.max().getZ()));
        int sx = z.max().getX() - z.min().getX() + 1, sy = z.max().getY() - z.min().getY() + 1, sz = z.max().getZ() - z.min().getZ() + 1;
        if (sx > 512 || sz > 512 || sy > 384) {
            player.sendSystemMessage(Component.literal("[Remote] That area is too big (max 512 blocks long or wide). Try again.").withStyle(ChatFormatting.RED));
            return;
        }
        bot.getZones().add(z);
        stack.getOrCreateTag().putString("LastZone", z.name());
        int n = level instanceof ServerLevel sl ? Storage.zoneContainers(sl, List.of(z)).size() : 0;
        bot.botBrain().setBoss(player.getUUID());
        bot.botBrain().say("Storage area '" + z.name() + "' saved (" + sx + " long, " + sz + " wide, " + sy + " tall, " + n + " chests). "
                + "Keep holding the remote and sneak + scroll to make it taller or shorter (sneak + Ctrl + scroll moves the floor). "
                + "Stand in it and say \"call this area <name>\" to rename it.");
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.hasUUID("Bot")) {
            java.util.Map<UUID, String> b = bots(stack);
            if (b.size() > 1) {
                tooltip.add(Component.literal("Linked bots: " + String.join(", ", b.values())).withStyle(ChatFormatting.GREEN));
                tooltip.add(Component.literal("Controls: " + modeText(stack)).withStyle(ChatFormatting.YELLOW));
            } else tooltip.add(Component.literal("Linked to " + tag.getString("BotName")).withStyle(ChatFormatting.GREEN));
            tooltip.add(Component.literal("Right-click another bot to add it, sneak + right-click a bot to unlink it").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            tooltip.add(Component.literal("Not linked: right-click a Builder Bot with this").withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.literal("Right-click to open").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.literal("Sneak + right-click two corners (any distance) to mark a storage area").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.literal("Then sneak + scroll to change its height").withStyle(ChatFormatting.DARK_GRAY));
        if (corner(stack) != null) tooltip.add(Component.literal("Selecting an area: click the opposite corner").withStyle(ChatFormatting.AQUA));
    }
}
