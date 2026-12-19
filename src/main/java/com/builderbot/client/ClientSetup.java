package com.builderbot.client;

import com.builderbot.BuilderBotEntity;
import com.builderbot.BuilderBotMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = BuilderBotMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    /** Press to start or end a voice call with your bot (change it in Controls). */
    public static final KeyMapping CALL_KEY = new KeyMapping("key.builderbot.call", InputConstants.KEY_B, "key.categories.builderbot");

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(CALL_KEY);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(BuilderBotMod.BOT.get(), BotRenderer::new);
    }

    /** Player-shaped robot using a 64x64 skin-layout texture. */
    public static class BotRenderer extends HumanoidMobRenderer<BuilderBotEntity, HumanoidModel<BuilderBotEntity>> {
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(BuilderBotMod.MODID, "textures/entity/builder_bot.png");

        public BotRenderer(EntityRendererProvider.Context ctx) {
            super(ctx, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        }

        @Override
        public ResourceLocation getTextureLocation(BuilderBotEntity entity) {
            return TEXTURE;
        }
    }

    private ClientSetup() {}
}
