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

/** Where bots recharge. Takes Forge Energy from cables or generators, or fuel by hand (coal, redstone...). */
public class ChargingDockBlock extends BaseEntityBlock {
    public ChargingDockBlock(Properties props) { super(props); }

    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Nullable @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new ChargingDockBlockEntity(pos, state); }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof ChargingDockBlockEntity dock)) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        int fe = ChargingDockBlockEntity.fuelValue(held);
        if (fe > 0 && dock.storage().getEnergyStored() + fe / 2 <= dock.storage().getMaxEnergyStored()) {
            dock.addFuel(fe);
            if (!player.getAbilities().instabuild) {
                if (held.getItem() == net.minecraft.world.item.Items.LAVA_BUCKET) player.setItemInHand(hand, new ItemStack(net.minecraft.world.item.Items.BUCKET));
                else held.shrink(1);
            }
        }
        player.displayClientMessage(Component.literal("Charging Dock: " + dock.storage().getEnergyStored() + " / " + dock.storage().getMaxEnergyStored()
                + " FE. Feed it coal, charcoal, redstone, blaze rods or lava, or connect a power cable."), true);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) ChargingDockBlockEntity.forget(level, pos);
        super.onRemove(state, level, pos, newState, moved);
    }
}
