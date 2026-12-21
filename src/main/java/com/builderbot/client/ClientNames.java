package com.builderbot.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Player names as the client sees them (only touched on the client). */
final class ClientNames {
    static List<String> online() {
        List<String> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return out;
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) out.add(info.getProfile().getName());
        return out;
    }

    @Nullable
    static String me() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : mc.player.getGameProfile().getName();
    }

    private ClientNames() {}
}
