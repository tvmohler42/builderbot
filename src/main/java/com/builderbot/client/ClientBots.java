package com.builderbot.client;

import com.builderbot.BotRemoteItem;
import com.builderbot.BuilderBotMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Finds the bot your remote is linked to (remote in hand first, then anywhere in your inventory). */
public final class ClientBots {
    public static final String DEFAULT_NAME = "Builder Bot";

    public record Linked(UUID id, String name) {
        /** True once you've given the bot its own name (then it listens for that name). */
        public boolean named() { return !name.isBlank() && !name.equals(DEFAULT_NAME); }
    }

    @Nullable
    public static Linked linked() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return null;
        Linked l = of(p.getMainHandItem());
        if (l == null) l = of(p.getOffhandItem());
        for (int i = 0; l == null && i < p.getInventory().getContainerSize(); i++) l = of(p.getInventory().getItem(i));
        return l;
    }

    @Nullable
    private static Linked of(ItemStack s) {
        if (s.isEmpty() || !s.is(BuilderBotMod.REMOTE.get())) return null;
        UUID id = BotRemoteItem.linked(s);
        if (id == null) return null;
        String name = s.getTag() != null ? s.getTag().getString("BotName") : "";
        return new Linked(id, name.isEmpty() ? DEFAULT_NAME : name);
    }

    private ClientBots() {}
}
