package com.builderbot;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** An upgrade card for the bot. Sneak + right-click the bot with it to install it. */
public class UpgradeCardItem extends Item {
    public static final String[] TYPES = {"magnet", "deposit", "smelter", "compactor", "void", "feeder", "sorter", "composter", "restock", "speed", "builder"};
    public final String type;

    public UpgradeCardItem(String type, Properties props) {
        super(props.stacksTo(16));
        this.type = type;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getDescriptionId() + ".desc").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("Sneak + right-click your bot to install").withStyle(ChatFormatting.DARK_GRAY));
    }
}
