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
    public static void registerLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(RobotModel.LAYER, RobotModel::create);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(BuilderBotMod.BOT.get(), BotRenderer::new);
    }

    /** Player-shaped robot using a 64x64 skin-layout texture. */
    public static class BotRenderer extends HumanoidMobRenderer<BuilderBotEntity, HumanoidModel<BuilderBotEntity>> {
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(BuilderBotMod.MODID, "textures/entity/builder_bot.png");
        private static final java.util.Map<String, ResourceLocation> SKINS = new java.util.HashMap<>();

        public BotRenderer(EntityRendererProvider.Context ctx) {
            super(ctx, new RobotModel(ctx.bakeLayer(RobotModel.LAYER)), 0.5F);
        }

        @Override
        public void render(BuilderBotEntity entity, float yaw, float partial, com.mojang.blaze3d.vertex.PoseStack pose,
                           net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
            // you're inside it in first person: don't draw the suit around your camera
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.player != null && mc.player.getVehicle() == entity && mc.options.getCameraType().isFirstPerson()) return;
            boolean custom = entity.getSkin() != null && entity.getSkin().contains(":");
            var head = getModel().head;
            if (head.hasChild("antenna")) { head.getChild("antenna").visible = !custom; head.getChild("antenna_tip").visible = !custom; }
            super.render(entity, yaw, partial, pose, buffers, light);
        }

        @Override
        public ResourceLocation getTextureLocation(BuilderBotEntity entity) {
            String s = entity.getSkin();
            if (s != null && s.contains(":")) { // a player's skin, or your own PNG
                ResourceLocation custom = CustomSkins.texture(s);
                return custom != null ? custom : TEXTURE;
            }
            if (s == null || s.isEmpty() || s.equals("classic")) return TEXTURE;
            return SKINS.computeIfAbsent(s, k -> new ResourceLocation(BuilderBotMod.MODID, "textures/entity/robot_" + k + ".png"));
        }
    }

    private ClientSetup() {}
}
