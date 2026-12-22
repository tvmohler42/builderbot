package com.builderbot;

import com.builderbot.brain.Roles;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeSpawnEggItem;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** "Judge Bot", "Guard Bot"...: a spawn egg that hatches a Builder Bot already in character, at its post. */
public class RoleEggItem extends ForgeSpawnEggItem {
    public final Roles.Role role;

    public RoleEggItem(Roles.Role role, int base, int spots, Properties props) {
        super(BuilderBotMod.BOT, base, spots, props);
        this.role = role;
    }

    public static int[] colors(Roles.Role r) {
        return switch (r) {
            case JUDGE -> new int[]{0x1B1B1B, 0xF2F2F2};
            case BAILIFF -> new int[]{0x2B3A67, 0xD4AF37};
            case CLERK -> new int[]{0x5B4636, 0xEDE0C8};
            case REPORTER -> new int[]{0x5B4636, 0x9AA3AD};
            case PROSECUTOR -> new int[]{0x7A1F1F, 0xEDEDED};
            case DEFENSE -> new int[]{0x1F3A7A, 0xEDEDED};
            case LAWYER -> new int[]{0x2E2E2E, 0xC9A227};
            case PLAINTIFF -> new int[]{0x8A8F96, 0x3B3B3B};
            case DEFENDANT -> new int[]{0xE07B00, 0x2E2E2E};
            case WITNESS -> new int[]{0x4F7942, 0xEDE0C8};
            case JUROR -> new int[]{0x6B4F2A, 0xD9C7A3};
            case AUDIENCE -> new int[]{0x9AA3AD, 0xC94F4F};
            case WARDEN -> new int[]{0x2F2F2F, 0xB22222};
            case GUARD -> new int[]{0x1F2F4F, 0xC0C0C0};
            case PATROL -> new int[]{0x3B5323, 0xC0C0C0};
            case DESK_OFFICER -> new int[]{0x1F2F4F, 0xEDE0C8};
            case PRISONER -> new int[]{0xF28C28, 0xFFFFFF};
            case COOK -> new int[]{0xFFFFFF, 0xC94F4F};
            case NURSE -> new int[]{0xFFFFFF, 0x2E8B57};
            case VISITOR -> new int[]{0x7FB3D5, 0xEDEDED};
            case RECEPTIONIST -> new int[]{0xB0476E, 0xEDEDED};
            case PARALEGAL -> new int[]{0x5B6E8C, 0xEDE0C8};
            case CLIENT -> new int[]{0x2E8B57, 0xEDEDED};
        };
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        // the egg's EntityTag is copied onto the new bot by vanilla spawning: role, name and post
        ItemStack st = ctx.getItemInHand();
        BlockPos at = ctx.getLevel().getBlockState(ctx.getClickedPos()).getCollisionShape(ctx.getLevel(), ctx.getClickedPos()).isEmpty()
                ? ctx.getClickedPos() : ctx.getClickedPos().relative(ctx.getClickedFace());
        CompoundTag et = st.getOrCreateTagElement("EntityTag");
        et.putString("Role", role.key());
        if (!et.contains("RoleTarget")) et.putString("RoleTarget", "");
        et.putLong("RolePost", at.asLong());
        if (!st.hasCustomHoverName()) et.putString("CustomName", Component.Serializer.toJson(Component.literal(role.title + " Bot")));
        else et.putString("CustomName", Component.Serializer.toJson(st.getHoverName())); // rename the egg in an anvil: "Tylor Jr"
        et.putBoolean("CustomNameVisible", true);
        return super.useOn(ctx);
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.literal(role.title + " Bot");
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tip, TooltipFlag flag) {
        tip.add(Component.literal("§7Hatches a Builder Bot playing the " + role.title.toLowerCase() + "."));
        tip.add(Component.literal("§8Rename it in an anvil to name the bot."));
    }
}
