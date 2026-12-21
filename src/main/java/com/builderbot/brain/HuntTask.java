package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Hunt mobs for their drops (endermen for pearls, spiders for string...). */
public class HuntTask extends Task {
    private static final Map<Item, EntityType<?>> PREY = Map.ofEntries(
            Map.entry(Items.ENDER_PEARL, EntityType.ENDERMAN),
            Map.entry(Items.STRING, EntityType.SPIDER),
            Map.entry(Items.BONE, EntityType.SKELETON),
            Map.entry(Items.ROTTEN_FLESH, EntityType.ZOMBIE),
            Map.entry(Items.LEATHER, EntityType.COW),
            Map.entry(Items.BEEF, EntityType.COW),
            Map.entry(Items.PORKCHOP, EntityType.PIG),
            Map.entry(Items.FEATHER, EntityType.CHICKEN),
            Map.entry(Items.CHICKEN, EntityType.CHICKEN),
            Map.entry(Items.MUTTON, EntityType.SHEEP),
            Map.entry(Items.WHITE_WOOL, EntityType.SHEEP));
    private static final int RANGE = 48;

    public final Item item;
    private final int target;
    private final EntityType<?> type;

    private LivingEntity prey;
    private BlockPos lootPos;
    private int lootTicks, idle, chase, cooldown;

    public HuntTask(Item item, int target, EntityType<?> type) {
        this.item = item;
        this.target = target;
        this.type = type;
    }

    @Nullable
    public static EntityType<?> preyFor(Item item) {
        return PREY.get(item);
    }

    public static boolean nearby(BotBrain b, EntityType<?> type) {
        return nearest(b, type) != null;
    }

    /**
     * Animals that probably belong to someone: named, leashed, tamed, or standing near fences or walls (penned in).
     * Monsters are never "owned". Animals in this bot's own ranches are left for the farm chores.
     */
    public static boolean looksOwned(BotBrain b, LivingEntity e) {
        if (!(e instanceof net.minecraft.world.entity.animal.Animal a)) return false;
        if (a.hasCustomName() || a.isLeashed()) return true;
        if (a instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame()) return true;
        for (Fields.Ranch r : b.bot.getRanches().values()) if (r.box().contains(a.position())) return true;
        BlockPos p = a.blockPosition();
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-4, -1, -4), p.offset(4, 1, 4))) {
            var st = b.level().getBlockState(q);
            if (st.is(net.minecraft.tags.BlockTags.FENCES) || st.is(net.minecraft.tags.BlockTags.WALLS)
                    || st.is(net.minecraft.tags.BlockTags.FENCE_GATES)) return true;
        }
        return false;
    }

    public static boolean hasSword(BotBrain b) {
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            if (b.inv().getItem(i).getItem() instanceof SwordItem) return true;
        }
        return false;
    }

    /** Pack a sword: iron if it can, stone otherwise. */
    public static List<PrepTask.Need> needs() {
        return List.of(
                new PrepTask.Need(Items.IRON_SWORD, 1, false, HuntTask::hasSword),
                new PrepTask.Need(Items.STONE_SWORD, 1, false, HuntTask::hasSword));
    }

    @Nullable
    private static LivingEntity nearest(BotBrain b, EntityType<?> type) {
        List<LivingEntity> l = b.level().getEntitiesOfClass(LivingEntity.class,
                b.bot.getBoundingBox().inflate(RANGE), e -> e.getType() == type && e.isAlive() && !looksOwned(b, e));
        // wild animals: always leave at least two so they can breed back (and never take babies)
        if (!l.isEmpty() && l.get(0) instanceof net.minecraft.world.entity.animal.Animal) {
            l.removeIf(LivingEntity::isBaby);
            if (l.size() <= 2) return null;
        }
        return l.stream().min(Comparator.comparingDouble(b.bot::distanceToSqr)).orElse(null);
    }

    @Override
    public Status tick(BotBrain b) {
        if (b.count(item) >= target) return Status.DONE;
        if (b.bot.getHealth() < 12.0F) return fail(b, "I got hurt badly, so I stopped hunting");

        if (prey != null && !prey.isAlive()) {
            lootPos = prey.blockPosition();
            lootTicks = 60;
            prey = null;
        }
        if (lootTicks > 0) {
            lootTicks--;
            b.approach(lootPos, 1.5);
            b.pickUpItems(new AABB(lootPos).inflate(4), null);
            return Status.RUNNING;
        }

        if (prey == null) {
            prey = nearest(b, type);
            chase = 0;
            if (prey == null) {
                if (++idle > 2400) return fail(b, "I couldn't find any more " + type.getDescription().getString() + " around here");
                if (idle % 200 == 1) { // wander to look for some
                    double a = b.bot.getRandom().nextDouble() * Math.PI * 2;
                    b.bot.getNavigation().moveTo(b.bot.getX() + Math.cos(a) * 16, b.bot.getY(), b.bot.getZ() + Math.sin(a) * 16, 1.0);
                }
                return Status.RUNNING;
            }
            idle = 0;
        }

        if (b.bot.distanceToSqr(prey) > 2.6 * 2.6) {
            if (b.bot.tickCount % 10 == 0) b.bot.getNavigation().moveTo(prey, 1.2);
            if (++chase > 200 && b.mayTeleport()) { // can't path to it: hop over
                b.bot.teleportTo(prey.getX(), prey.getY(), prey.getZ());
                chase = 0;
            }
            return Status.RUNNING;
        }

        b.bot.getNavigation().stop();
        b.bot.getLookControl().setLookAt(prey, 30.0F, 30.0F);
        if (cooldown-- > 0) return Status.RUNNING;
        ItemStack weapon = bestWeapon(b);
        if (!weapon.isEmpty()) b.showInHand(weapon);
        b.bot.swing(InteractionHand.MAIN_HAND);
        b.bot.doHurtTarget(prey);
        if (!weapon.isEmpty() && weapon.isDamageableItem() && weapon.hurt(1, b.bot.getRandom(), null)) weapon.shrink(1);
        cooldown = 12;
        return Status.RUNNING;
    }

    private static ItemStack bestWeapon(BotBrain b) {
        ItemStack best = ItemStack.EMPTY;
        float bestDmg = 0;
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.getItem() instanceof SwordItem sw && sw.getDamage() > bestDmg) {
                bestDmg = sw.getDamage();
                best = s;
            }
        }
        return best;
    }

    @Override
    public String describe() {
        return "Hunt " + type.getDescription().getString() + " for " + BotBrain.name(item) + " (" + target + ")";
    }
}
