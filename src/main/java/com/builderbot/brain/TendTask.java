package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One round of farm chores: shear sheep, harvest extra animals for meat, breed animals back up
 * to the number you want, harvest ripe crops and replant, then put the produce in storage.
 */
public class TendTask extends Task {
    private static final Item[] ANIMAL_FOODS = {Items.WHEAT, Items.CARROT, Items.POTATO, Items.BEETROOT, Items.WHEAT_SEEDS,
            Items.BEETROOT_SEEDS, Items.MELON_SEEDS, Items.PUMPKIN_SEEDS, Items.DANDELION, Items.HAY_BLOCK};

    private record Job(int kind, Animal animal, BlockPos pos) {}
    private static final int SHEAR = 0, CULL = 1, FEED = 2, HARVEST = 3, PLANT = 4, TILL = 5;

    private List<Fields.Ranch> ranches;
    private List<Fields.CropFarm> fields;
    private int ri, fi;
    private final Deque<Job> jobs = new ArrayDeque<>();
    private boolean waiting, depositing, planned, feedTried;
    private Item feedItem, plantSeed;
    private Map<Item, Integer> startCounts;
    private int bred, culled, sheared, harvested, planted;

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        if (waiting) {
            if (takeChildResult() == null) return Status.RUNNING;
            waiting = false;
        }
        if (depositing) {
            if (takeChildResult() == null) return Status.RUNNING;
            report(b);
            return Status.DONE;
        }
        if (ranches == null) {
            ranches = new ArrayList<>(b.bot.getRanches().values());
            fields = new ArrayList<>(b.bot.getCropFarms().values());
            if (ranches.isEmpty() && fields.isEmpty()) {
                return fail(b, "you don't have any animal or crop farms yet. Look at a spot and say \"make a cow farm\" or \"make a wheat farm\"");
            }
            startCounts = snapshot(b);
            b.localOnly = true;
        }

        if (!jobs.isEmpty()) return doJob(b, jobs.peek());

        ServerLevel l = b.level();
        if (ri < ranches.size()) {
            Fields.Ranch r = ranches.get(ri);
            if (!planned) {
                if (!planRanch(b, l, r)) return Status.RUNNING; // waiting for animal food
                planned = true;
                return Status.RUNNING;
            }
            planned = false;
            feedTried = false;
            ri++;
            return Status.RUNNING;
        }
        if (fi < fields.size()) {
            planField(b, l, fields.get(fi));
            fi++;
            return Status.RUNNING;
        }

        // put produce away (keep a few seeds and some animal food for next time)
        Map<Item, Integer> gained = new LinkedHashMap<>();
        Map<Item, Integer> now = snapshot(b);
        now.forEach((it, n) -> {
            int extra = n - startCounts.getOrDefault(it, 0);
            if (isSeedOrFeed(it)) extra = n - 32;
            if (extra > 0) gained.put(it, extra);
        });
        if (gained.isEmpty()) { report(b); return Status.DONE; }
        if (!b.push(new DepositTask(gained))) { report(b); return Status.DONE; }
        depositing = true;
        return Status.RUNNING;
    }

    private boolean isSeedOrFeed(Item it) {
        for (Fields.CropFarm f : fields) if (f.seed() == it) return true;
        for (Item f : ANIMAL_FOODS) if (f == it) return true;
        return false;
    }

    // ------------------------------------------------------------------ animals

    /** Queue jobs for one ranch. Returns false if it first needs to fetch animal food. */
    private boolean planRanch(BotBrain b, ServerLevel l, Fields.Ranch r) {
        EntityType<?> type = r.type();
        if (type == null) return true;
        AABB box = r.box();
        List<Animal> animals = l.getEntitiesOfClass(Animal.class, box, a -> a.getType() == type && a.isAlive());
        List<Animal> adults = animals.stream().filter(a -> !a.isBaby()).toList();

        if (b.count(Items.SHEARS) > 0) {
            for (Animal a : adults) if (a instanceof Sheep s && s.readyForShearing()) jobs.add(new Job(SHEAR, a, null));
        }

        int extra = adults.size() - r.keep();
        for (int i = 0; i < extra; i++) jobs.add(new Job(CULL, adults.get(i), null));

        if (animals.size() < r.keep() && adults.size() >= 2) {
            List<Animal> ready = adults.stream().filter(a -> a.canFallInLove() && a.getAge() == 0).toList();
            int pairs = Math.min(ready.size() / 2, (r.keep() - animals.size() + 1) / 2);
            if (pairs > 0) {
                Animal sample = ready.get(0);
                if (feedItem == null || !sample.isFood(new ItemStack(feedItem))) {
                    feedItem = null;
                    for (Item f : ANIMAL_FOODS) if (sample.isFood(new ItemStack(f))) { feedItem = f; if (b.count(f) >= 2) break; }
                }
                if (feedItem != null && b.count(feedItem) < pairs * 2 && !feedTried) {
                    feedTried = true;
                    if (b.push(new ObtainTask(feedItem, pairs * 2))) {
                        waiting = true;
                        jobs.clear();
                        return false; // come back once we have food
                    }
                }
                if (feedItem != null) for (int i = 0; i < pairs * 2 && i < ready.size(); i++) jobs.add(new Job(FEED, ready.get(i), null));
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ crops

    private void planField(BotBrain b, ServerLevel l, Fields.CropFarm f) {
        plantSeed = f.seed();
        for (BlockPos p : f.plots()) {
            BlockState ground = l.getBlockState(p);
            BlockState crop = l.getBlockState(p.above());
            if (!ground.is(Blocks.FARMLAND)) {
                if (ground.is(BlockTags.DIRT) && crop.isAir()) jobs.add(new Job(TILL, null, p));
                else continue;
            }
            if (crop.getBlock() instanceof CropBlock cb && cb.isMaxAge(crop)) jobs.add(new Job(HARVEST, null, p));
            else if (crop.isAir()) jobs.add(new Job(PLANT, null, p));
        }
    }

    // ------------------------------------------------------------------ doing the jobs

    private Status doJob(BotBrain b, Job j) {
        ServerLevel l = b.level();
        if (j.animal() != null && !j.animal().isAlive()) { jobs.poll(); return Status.RUNNING; }
        BlockPos target = j.animal() != null ? j.animal().blockPosition() : j.pos();
        int a = b.approach(target, j.animal() != null ? 2.5 : 4.5);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        jobs.poll();
        if (a == BotBrain.FAILED) return Status.RUNNING;
        b.bot.swing(InteractionHand.MAIN_HAND);

        switch (j.kind()) {
            case SHEAR -> {
                if (j.animal() instanceof Sheep s && s.readyForShearing()) {
                    s.shear(SoundSource.NEUTRAL);
                    sheared++;
                    damage(b, Items.SHEARS);
                    b.pickUpItems(new AABB(s.blockPosition()).inflate(3), null);
                }
            }
            case CULL -> {
                BlockPos at = j.animal().blockPosition();
                j.animal().hurt(b.bot.damageSources().mobAttack(b.bot), 1000.0F);
                culled++;
                b.pickUpItems(new AABB(at).inflate(3), null);
            }
            case FEED -> {
                Animal an = j.animal();
                if (feedItem != null && b.count(feedItem) > 0 && an.canFallInLove()) {
                    b.showInHand(new ItemStack(feedItem));
                    b.remove(feedItem, 1);
                    an.setInLove(null);
                    bred++;
                }
            }
            case HARVEST -> {
                BlockPos up = j.pos().above();
                BlockState crop = l.getBlockState(up);
                if (crop.getBlock() instanceof CropBlock cb && cb.isMaxAge(crop)) {
                    b.breakBlock(up, ItemStack.EMPTY);
                    harvested++;
                    replant(b, l, j.pos());
                }
            }
            case PLANT -> replant(b, l, j.pos());
            case TILL -> {
                l.setBlock(j.pos(), Blocks.FARMLAND.defaultBlockState(), 3);
                replant(b, l, j.pos());
            }
            default -> { }
        }
        return Status.RUNNING;
    }

    private void replant(BotBrain b, ServerLevel l, BlockPos ground) {
        if (plantSeed instanceof BlockItem bi && b.count(plantSeed) > 0 && l.getBlockState(ground.above()).isAir()
                && l.getBlockState(ground).is(Blocks.FARMLAND)) {
            l.setBlock(ground.above(), bi.getBlock().defaultBlockState(), 3);
            b.remove(plantSeed, 1);
            planted++;
        }
    }

    private static void damage(BotBrain b, Item tool) {
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (s.is(tool)) {
                if (s.hurt(1, b.bot.getRandom(), null)) s.shrink(1);
                return;
            }
        }
    }

    private static Map<Item, Integer> snapshot(BotBrain b) {
        Map<Item, Integer> m = new HashMap<>();
        for (int i = 0; i < b.inv().getContainerSize(); i++) {
            ItemStack s = b.inv().getItem(i);
            if (!s.isEmpty()) m.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        return m;
    }

    private void report(BotBrain b) {
        List<String> parts = new ArrayList<>();
        if (bred > 0) parts.add("fed " + bred + " animals to breed");
        if (culled > 0) parts.add("harvested " + culled + " animals for meat");
        if (sheared > 0) parts.add("sheared " + sheared + " sheep");
        if (harvested > 0) parts.add("harvested " + harvested + " crops");
        if (planted > 0) parts.add("planted " + planted);
        b.say(parts.isEmpty() ? "The farms are fine. Nothing needed doing." : "Farm chores done: " + String.join(", ", parts) + ". Produce is in storage.");
    }

    @Override
    public void onRemoved(BotBrain b) {
        b.localOnly = false;
    }

    @Override
    public String describe() {
        return "Tend the farms";
    }
}
