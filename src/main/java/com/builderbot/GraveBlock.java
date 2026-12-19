package com.builderbot;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Where the bot's stuff goes when it gets knocked out. Unbreakable; right-click to take the items. */
public class GraveBlock extends BaseEntityBlock {

    public GraveBlock(Properties props) {
        super(props);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GraveBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof GraveBlockEntity grave) {
            int n = 0;
            for (ItemStack s : grave.takeAll()) {
                n += s.getCount();
                if (!player.getInventory().add(s)) player.drop(s, false);
            }
            level.removeBlock(pos, false);
            player.sendSystemMessage(Component.literal("You took " + n + " items from the bot's grave."));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
