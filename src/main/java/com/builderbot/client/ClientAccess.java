package com.builderbot.client;

import com.builderbot.BotNetwork;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Client-only entry points (kept separate so the server never loads client classes). */
public final class ClientAccess {

    public static void openRemote(@Nullable UUID target) {
        Minecraft.getInstance().setScreen(new RemoteScreen(target));
    }

    /** Send "/bot <command>" to the server, aimed at the linked bot. */
    public static void send(String command, @Nullable UUID target) {
        BotNetwork.CHANNEL.sendToServer(new BotNetwork.RunCommand(command, target));
    }

    private ClientAccess() {}
}
