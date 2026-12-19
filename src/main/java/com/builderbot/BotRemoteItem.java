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

    public static void link(ItemStack remote, BuilderBotEntity bot) {
        CompoundTag tag = remote.getOrCreateTag();
        tag.putUUID("Bot", bot.getUUID());
        tag.putString("BotName", bot.getName().getString());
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

    /** Sneak + right-click a block: first corner, then the opposite corner, of a storage area. */
    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null || !player.isShiftKeyDown()) return InteractionResult.PASS;
        Level level = ctx.getLevel();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        ItemStack stack = ctx.getItemInHand();
        BlockPos clicked = ctx.getClickedPos();
        BlockPos first = corner(stack);
        if (first == null) {
            stack.getOrCreateTag().putLong("Corner1", clicked.asLong());
            player.sendSystemMessage(Component.literal("[Remote] Corner 1 set. Now sneak + right-click the opposite corner (sneak + right-click the air to cancel).")
                    .withStyle(ChatFormatting.AQUA));
            return InteractionResult.CONSUME;
        }
        stack.getTag().remove("Corner1");
        UUID id = linked(stack);
        BuilderBotEntity bot = null;
        if (id != null && level.getServer() != null) {
            for (ServerLevel l : level.getServer().getAllLevels()) if (l.getEntity(id) instanceof BuilderBotEntity b) bot = b;
        }
        if (bot == null || !bot.canControl(player)) {
            player.sendSystemMessage(Component.literal("[Remote] Your bot isn't loaded right now, so I couldn't save the area.").withStyle(ChatFormatting.RED));
            return InteractionResult.CONSUME;
        }
        int num = bot.getZones().size() + 1;
        while (true) { final String cand = "area" + num; if (bot.getZones().stream().noneMatch(x -> x.name().equals(cand))) break; num++; }
        Storage.Zone z = Storage.Zone.of("area" + num, first, clicked);
        int sx = z.max().getX() - z.min().getX() + 1, sy = z.max().getY() - z.min().getY() + 1, sz = z.max().getZ() - z.min().getZ() + 1;
        if (sx > 64 || sy > 64 || sz > 64) {
            player.sendSystemMessage(Component.literal("[Remote] That area is too big (max 64 blocks each way). Try again.").withStyle(ChatFormatting.RED));
            return InteractionResult.CONSUME;
        }
        bot.getZones().add(z);
        int n = level instanceof ServerLevel sl ? Storage.zoneContainers(sl, List.of(z)).size() : 0;
        bot.botBrain().setBoss(player.getUUID());
        bot.botBrain().say("Storage area '" + z.name() + "' saved (" + sx + "x" + sy + "x" + sz + ", " + n + " chests). "
                + "Stand in it and say \"call this area <name>\" to give it a better name."); 
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && corner(stack) != null) {
            if (!level.isClientSide) {
                stack.getTag().remove("Corner1");
                player.sendSystemMessage(Component.literal("[Remote] Area selection cancelled.").withStyle(ChatFormatting.AQUA));
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (level.isClientSide) {
            UUID target = linked(stack);
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.builderbot.client.ClientAccess.openRemote(target));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.hasUUID("Bot")) {
            tooltip.add(Component.literal("Linked to " + tag.getString("BotName")).withStyle(ChatFormatting.GREEN));
        } else {
            tooltip.add(Component.literal("Not linked: right-click a Builder Bot with this").withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.literal("Right-click to open").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.literal("Sneak + right-click two corners to mark a storage area").withStyle(ChatFormatting.DARK_GRAY));
        if (corner(stack) != null) tooltip.add(Component.literal("Selecting an area: click the opposite corner").withStyle(ChatFormatting.AQUA));
    }
}
