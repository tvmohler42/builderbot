package com.builderbot.client;

import com.builderbot.BuilderBotEntity;
import com.builderbot.BuilderBotMod;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;

/** The robot: a humanoid body with an antenna (and a glowing tip) on its head. */
public class RobotModel extends HumanoidModel<BuilderBotEntity> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(new ResourceLocation(BuilderBotMod.MODID, "robot"), "main");

    public RobotModel(ModelPart root) {
        super(root);
    }

    public static LayerDefinition create() {
        MeshDefinition mesh = HumanoidModel.createMesh(CubeDeformation.NONE, 0.0F);
        PartDefinition head = mesh.getRoot().getChild("head");
        head.addOrReplaceChild("antenna", CubeListBuilder.create().texOffs(56, 0).addBox(-0.5F, -12.0F, -0.5F, 1.0F, 4.0F, 1.0F), PartPose.ZERO);
        head.addOrReplaceChild("antenna_tip", CubeListBuilder.create().texOffs(56, 8).addBox(-1.0F, -14.0F, -1.0F, 2.0F, 2.0F, 2.0F), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64);
    }
}
