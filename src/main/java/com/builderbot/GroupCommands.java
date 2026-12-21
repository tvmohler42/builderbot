package com.builderbot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;
import java.util.UUID;

/** With a remote set to "All bots", a /bot command typed in chat goes to every linked bot, not just one. */
@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID)
public class GroupCommands {
    private static final Set<String> PERSONAL = Set.of("remote", "name", "area", "progress", "buildplaced", "selftest", "download", "search", "mods");
    private static boolean running;

    @SubscribeEvent
    public static void onCommand(CommandEvent event) {
        if (running || BotCommands.REMOTE_TARGET.get() != null) return; // the phone already aims its commands
        String input = event.getParseResults().getReader().getString().trim();
        if (input.startsWith("/")) input = input.substring(1);
        if (!input.startsWith("bot ")) return;
        if (!(event.getParseResults().getContext().getSource().getEntity() instanceof ServerPlayer player)) return;
        String cmd = input.substring(4).trim();
        if (cmd.isEmpty() || PERSONAL.contains(cmd.split(" ")[0].toLowerCase())) return;
        ItemStack remote = groupRemote(player);
        if (remote.isEmpty()) return;
        event.setCanceled(true);
        running = true;
        try {
            for (UUID id : BotRemoteItem.bots(remote).keySet()) {
                BotCommands.REMOTE_TARGET.set(id);
                try {
                    player.getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), "bot " + cmd);
                } finally {
                    BotCommands.REMOTE_TARGET.remove();
                }
            }
        } finally {
            running = false;
        }
    }

    /** A remote in "All bots" mode: in your hands first, otherwise anywhere in your inventory. */
    private static ItemStack groupRemote(ServerPlayer p) {
        for (ItemStack s : new ItemStack[]{p.getMainHandItem(), p.getOffhandItem()})
            if (s.getItem() instanceof BotRemoteItem) return BotRemoteItem.isAll(s) ? s : ItemStack.EMPTY; // holding a one-bot remote: just that bot
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.getItem() instanceof BotRemoteItem && BotRemoteItem.isAll(s)) return s;
        }
        return ItemStack.EMPTY;
    }
}
