package com.builderbot.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Custom looks for the bot: any player's skin ("player:Notch"), or a skin PNG from
 * config/builderbot/skins/&lt;name&gt;.png ("file:mybot"). Standard 64x64 player skin layout.
 */
public final class CustomSkins {
    private static final Map<String, GameProfile> PROFILES = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> ASKED = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> FILES = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> FILE_FAILED = new ConcurrentHashMap<>();

    public static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve("builderbot").resolve("skins");
    }

    /** Texture for a custom skin id, or null while it's loading / if it can't be found. */
    @Nullable
    public static ResourceLocation texture(String skin) {
        if (skin.startsWith("player:")) return playerSkin(skin.substring(7));
        if (skin.startsWith("file:")) return fileSkin(skin.substring(5));
        return null;
    }

    @Nullable
    private static ResourceLocation playerSkin(String name) {
        String key = name.toLowerCase();
        GameProfile gp = PROFILES.get(key);
        if (gp == null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) { // online right now: we already have their textures
                var info = mc.getConnection().getPlayerInfo(name);
                if (info != null) { PROFILES.put(key, info.getProfile()); return info.getSkinLocation(); }
            }
            if (ASKED.putIfAbsent(key, true) == null) {
                SkullBlockEntity.updateGameprofile(new GameProfile(null, name), filled -> { if (filled != null) PROFILES.put(key, filled); });
            }
            return null;
        }
        return Minecraft.getInstance().getSkinManager().getInsecureSkinLocation(gp);
    }

    @Nullable
    private static ResourceLocation fileSkin(String name) {
        String key = name.toLowerCase().replaceAll("[^a-z0-9_\\-]", "");
        ResourceLocation rl = FILES.get(key);
        if (rl != null || FILE_FAILED.containsKey(key)) return rl;
        Path f = folder().resolve(key + ".png");
        try {
            if (!Files.isRegularFile(f)) { FILE_FAILED.put(key, true); return null; }
            try (InputStream in = Files.newInputStream(f)) {
                NativeImage img = NativeImage.read(in);
                ResourceLocation id = Minecraft.getInstance().getTextureManager().register("builderbot_skin_" + key, new DynamicTexture(img));
                FILES.put(key, id);
                return id;
            }
        } catch (Exception e) {
            FILE_FAILED.put(key, true);
            return null;
        }
    }

    private CustomSkins() {}
}
