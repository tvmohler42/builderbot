package com.builderbot;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.Supplier;

/** The phone (buttons or voice) sends "/bot ..." commands to the server through this channel. */
public final class BotNetwork {
    private static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(BuilderBotMod.MODID, "main"), () -> VERSION,
            // Accept a missing channel on the other side, so a player with Builder Bot can still join
            // servers that don't have it (and vanilla clients can join a server that does).
            v -> VERSION.equals(v) || NetworkRegistry.ABSENT.equals(v) || NetworkRegistry.ACCEPTVANILLA.equals(v),
            v -> VERSION.equals(v) || NetworkRegistry.ABSENT.equals(v) || NetworkRegistry.ACCEPTVANILLA.equals(v));

    public static void register() {
        CHANNEL.messageBuilder(RunCommand.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RunCommand::encode)
                .decoder(RunCommand::decode)
                .consumerMainThread(RunCommand::handle)
                .add();
        CHANNEL.messageBuilder(Progress.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Progress::encode)
                .decoder(Progress::decode)
                .consumerMainThread(Progress::handle)
                .add();
    }

    /** What a bot is working on, sent to its owner's remote. */
    public record Progress(UUID bot, String name, String text, float progress, boolean done, boolean corner) {
        void encode(FriendlyByteBuf buf) {
            buf.writeUUID(bot); buf.writeUtf(name, 64); buf.writeUtf(text, 200); buf.writeFloat(progress); buf.writeBoolean(done); buf.writeBoolean(corner);
        }

        static Progress decode(FriendlyByteBuf buf) {
            return new Progress(buf.readUUID(), buf.readUtf(64), buf.readUtf(200), buf.readFloat(), buf.readBoolean(), buf.readBoolean());
        }

        void handle(Supplier<NetworkEvent.Context> ctx) {
            ctx.get().setPacketHandled(true);
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> com.builderbot.client.ClientProgress.update(bot, name, text, progress, done, corner));
        }
    }

    /** Run "/bot <command>" as the player, aimed at the bot their phone is linked to. */
    public record RunCommand(String command, @Nullable UUID target) {
        void encode(FriendlyByteBuf buf) {
            buf.writeUtf(command, 256);
            buf.writeBoolean(target != null);
            if (target != null) buf.writeUUID(target);
        }

        static RunCommand decode(FriendlyByteBuf buf) {
            String cmd = buf.readUtf(256);
            UUID t = buf.readBoolean() ? buf.readUUID() : null;
            return new RunCommand(cmd, t);
        }

        void handle(Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().setPacketHandled(true);
            if (player == null) return;
            String cmd = command.trim();
            if (cmd.startsWith("/")) cmd = cmd.substring(1);
            if (cmd.startsWith("bot ")) cmd = cmd.substring(4);
            if (cmd.isEmpty() || cmd.length() > 200) return;
            // the phone may control a group of bots: in "all" mode every linked bot gets the order
            java.util.List<UUID> to = new java.util.ArrayList<>();
            net.minecraft.world.item.ItemStack remote = target == null ? net.minecraft.world.item.ItemStack.EMPTY : BotRemoteItem.findRemote(player, target);
            String first = cmd.split(" ")[0].toLowerCase();
            if (first.equals("hear")) { String[] w = cmd.substring(4).trim().split(" "); if (w.length > 0 && !w[0].equals("||")) first = w[0].toLowerCase(); }
            boolean personal = first.equals("remote") || first.equals("name") || first.equals("area");
            if (!remote.isEmpty() && BotRemoteItem.isAll(remote) && !personal) to.addAll(BotRemoteItem.bots(remote).keySet());
            else to.add(remote.isEmpty() ? target : BotRemoteItem.linked(remote));
            for (UUID t : to) {
                BotCommands.REMOTE_TARGET.set(t);
                try {
                    player.getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), "bot " + cmd);
                } finally {
                    BotCommands.REMOTE_TARGET.remove();
                }
            }
        }
    }

    private BotNetwork() {}
}
